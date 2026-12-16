package com.musiccoach.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class PitchEstimate(
    val frequencyHz: Float,
    val confidence: Float,
)

/**
 * YIN 基频检测。差分函数用 FFT 自相关计算，避免在音频线程上做 O(N²) 循环。
 * 只接受 A0–C8 内、且置信度足够的结果。
 */
class YinPitchDetector(
    private val sampleRate: Int = PitchMath.SAMPLE_RATE,
    private val threshold: Double = 0.20,
    private val rmsFloor: Double = 0.010,
) {
    private val window = 2048
    private val analysisSize = window * 2
    private val fftSize = 8192
    private val minTau = 6
    private val maxTau = 1800
    private val fft = ComplexFft(fftSize)

    private val work = DoubleArray(analysisSize)
    private val prefix = DoubleArray(analysisSize + 1)
    private val diff = DoubleArray(maxTau + 3)
    private val cmnd = DoubleArray(maxTau + 3)
    private val reA = DoubleArray(fftSize)
    private val imA = DoubleArray(fftSize)
    private val reB = DoubleArray(fftSize)
    private val imB = DoubleArray(fftSize)

    fun detect(frame: FloatArray): PitchEstimate? {
        if (frame.size < analysisSize) return null

        var mean = 0.0
        for (i in 0 until analysisSize) mean += frame[i]
        mean /= analysisSize

        var energy = 0.0
        for (i in 0 until analysisSize) {
            val value = frame[i] - mean
            work[i] = value
            energy += value * value
        }
        val rms = sqrt(energy / analysisSize)
        if (rms < rmsFloor) return null

        prefix[0] = 0.0
        for (i in 0 until analysisSize) {
            prefix[i + 1] = prefix[i] + work[i] * work[i]
        }

        reA.fill(0.0)
        imA.fill(0.0)
        reB.fill(0.0)
        imB.fill(0.0)
        for (i in 0 until window) reA[i] = work[i]
        for (i in 0 until analysisSize) reB[i] = work[i]
        fft.transform(reA, imA, inverse = false)
        fft.transform(reB, imB, inverse = false)
        for (i in 0 until fftSize) {
            val aRe = reA[i]
            val aIm = -imA[i]
            val bRe = reB[i]
            val bIm = imB[i]
            reA[i] = aRe * bRe - aIm * bIm
            imA[i] = aRe * bIm + aIm * bRe
        }
        fft.transform(reA, imA, inverse = true)

        val sumA = prefix[window]
        val last = maxTau + 1
        diff[0] = 0.0
        for (tau in 1..last) {
            val sumB = prefix[window + tau] - prefix[tau]
            val correlation = reA[tau]
            val value = sumA + sumB - 2.0 * correlation
            diff[tau] = if (value > 0.0) value else 0.0
        }

        cmnd[0] = 1.0
        var running = 0.0
        for (tau in 1..last) {
            running += diff[tau]
            cmnd[tau] = if (running <= 1e-12) 1.0 else diff[tau] * tau / running
        }

        var tau = minTau
        var found = -1
        while (tau <= maxTau) {
            if (cmnd[tau] < threshold) {
                while (tau + 1 <= maxTau && cmnd[tau + 1] < cmnd[tau]) tau++
                found = tau
                break
            }
            tau++
        }
        if (found < 1) return null

        val betterTau = parabolic(diff, found)
        if (betterTau <= 1.0) return null
        val frequency = sampleRate / betterTau
        if (!frequency.isFinite()) return null

        val midi = PitchMath.midiFromHz(frequency)
        if (midi < 20.4 || midi > 108.6) return null

        val confidence = (1.0 - cmnd[found]).toFloat().coerceIn(0f, 1f)
        if (confidence < 0.80f) return null
        return PitchEstimate(frequency.toFloat(), confidence)
    }

    private fun parabolic(values: DoubleArray, tau: Int): Double {
        val s0 = values[tau - 1]
        val s1 = values[tau]
        val s2 = values[tau + 1]
        val denom = 2.0 * s1 - s2 - s0
        if (kotlin.math.abs(denom) < 1e-12) return tau.toDouble()
        val shift = (s2 - s0) / (2.0 * denom)
        return tau + shift.coerceIn(-1.0, 1.0)
    }
}

internal class ComplexFft(private val n: Int) {
    init {
        require(n > 0 && n and (n - 1) == 0)
    }

    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val swapRe = re[i]
                re[i] = re[j]
                re[j] = swapRe
                val swapIm = im[i]
                im[i] = im[j]
                im[j] = swapIm
            }
        }

        var len = 2
        while (len <= n) {
            val angle = 2.0 * PI / len * if (inverse) 1.0 else -1.0
            val wLenRe = cos(angle)
            val wLenIm = sin(angle)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                val half = len shr 1
                for (k in 0 until half) {
                    val even = i + k
                    val odd = even + half
                    val vRe = re[odd] * wRe - im[odd] * wIm
                    val vIm = re[odd] * wIm + im[odd] * wRe
                    re[odd] = re[even] - vRe
                    im[odd] = im[even] - vIm
                    re[even] += vRe
                    im[even] += vIm
                    val nextRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }

        if (inverse) {
            val scale = 1.0 / n
            for (i in 0 until n) {
                re[i] *= scale
                im[i] *= scale
            }
        }
    }
}
