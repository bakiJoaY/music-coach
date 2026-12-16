package com.musiccoach.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 Kotlin 键盘音色。基频按十二平均律，叠 1–4 次泛音，
 * 各泛音指数衰减速度不同，并加轻微非谐和与短促击键噪声。
 * [render] 是大约 0.64 秒的一次性短音。
 * [SustainVoice] 用同一套泛音，亮度衰减后停在可持续电平，供按住期间循环写入。
 */
object KeyboardSynth {
    const val SAMPLE_RATE = 44100
    const val DURATION_SEC = 0.64
    private const val INHARMONICITY = 0.0006
    private const val PEAK = 0.30

    private val partialAmps = doubleArrayOf(1.0, 0.56, 0.33, 0.18)
    private val partialTaus = doubleArrayOf(0.48, 0.22, 0.11, 0.055)
    private val sustainFloors = doubleArrayOf(0.78, 0.55, 0.34, 0.20)

    fun render(midi: Int): ShortArray {
        val note = midi.coerceIn(PitchMath.MIDI_A0, PitchMath.MIDI_C8)
        val fundamental = PitchMath.frequencyHz(note)
        val count = (SAMPLE_RATE * DURATION_SEC).toInt()
        val mixed = DoubleArray(count)
        val attackSamples = (SAMPLE_RATE * 0.0035).toInt().coerceAtLeast(1)
        val tauScale = (1.0 - 0.42 * ((note - PitchMath.MIDI_A0) / 87.0)).coerceAtLeast(0.55)

        for (partial in 1..4) {
            val frequency = fundamental * partial * sqrt(1.0 + INHARMONICITY * partial * partial)
            if (frequency >= SAMPLE_RATE * 0.48) continue
            val tau = partialTaus[partial - 1] * tauScale
            val decay = exp(-1.0 / (SAMPLE_RATE * tau))
            val step = 2.0 * PI * frequency / SAMPLE_RATE
            var envelope = 1.0
            var phase = 0.35 * partial
            val amplitude = partialAmps[partial - 1]
            for (i in 0 until count) {
                val attack = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                mixed[i] += sin(phase) * amplitude * envelope * attack
                envelope *= decay
                phase += step
            }
        }

        addHammer(mixed, note)

        val release = (SAMPLE_RATE * 0.018).toInt().coerceAtLeast(1)
        var peak = 1e-9
        for (i in 0 until count) {
            if (i >= count - release) {
                mixed[i] *= (count - i).toDouble() / release
            }
            val magnitude = kotlin.math.abs(mixed[i])
            if (magnitude > peak) peak = magnitude
        }

        val scale = PEAK / peak * Short.MAX_VALUE
        return ShortArray(count) { index ->
            (mixed[index] * scale).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    private fun addHammer(mixed: DoubleArray, midi: Int) {
        val noiseCount = (SAMPLE_RATE * 0.012).toInt().coerceAtMost(mixed.size)
        var seed = midi * 9973 + 17
        var low = 0.0
        for (i in 0 until noiseCount) {
            seed = seed * 1103515245 + 12345
            val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            low += 0.18 * (noise - low)
            val remaining = 1.0 - i.toDouble() / noiseCount
            mixed[i] += low * remaining * remaining * 0.28
        }
    }

    /**
     * 按住时连续出声。泛音从击键亮度衰减到 [sustainFloors]，之后保持，不回到纯正弦。
     */
    class SustainVoice(midi: Int) {
        private val note = midi.coerceIn(PitchMath.MIDI_A0, PitchMath.MIDI_C8)
        private val attackSamples = (SAMPLE_RATE * 0.0035).toInt().coerceAtLeast(1)
        private val noiseCount = (SAMPLE_RATE * 0.012).toInt()
        private val oscillators: Array<Oscillator>
        private val scale: Double
        private var index = 0
        private var seed = note * 9973 + 17
        private var low = 0.0

        init {
            val fundamental = PitchMath.frequencyHz(note)
            val tauScale = (1.0 - 0.42 * ((note - PitchMath.MIDI_A0) / 87.0)).coerceAtLeast(0.55)
            val built = ArrayList<Oscillator>(4)
            for (partial in 1..4) {
                val frequency = fundamental * partial * sqrt(1.0 + INHARMONICITY * partial * partial)
                if (frequency >= SAMPLE_RATE * 0.48) continue
                val tau = partialTaus[partial - 1] * tauScale
                built += Oscillator(
                    amplitude = partialAmps[partial - 1],
                    floor = sustainFloors[partial - 1],
                    step = 2.0 * PI * frequency / SAMPLE_RATE,
                    decay = exp(-1.0 / (SAMPLE_RATE * tau)),
                    phase = 0.35 * partial,
                )
            }
            oscillators = built.toTypedArray()
            val headroom = oscillators.sumOf { it.amplitude } + HAMMER_GAIN
            scale = PEAK / headroom.coerceAtLeast(1e-4) * Short.MAX_VALUE
        }

        fun render(destination: ShortArray) {
            for (i in destination.indices) {
                val sample = nextSample()
                destination[i] = (sample * scale).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }

        private fun nextSample(): Double {
            val n = index++
            val attack = if (n < attackSamples) n.toDouble() / attackSamples else 1.0
            var mixed = 0.0
            for (oscillator in oscillators) {
                val level = oscillator.floor + (1.0 - oscillator.floor) * oscillator.envelope
                mixed += sin(oscillator.phase) * oscillator.amplitude * level * attack
                oscillator.envelope *= oscillator.decay
                oscillator.phase += oscillator.step
                if (oscillator.phase >= TWO_PI) oscillator.phase -= TWO_PI
            }
            if (n < noiseCount) {
                seed = seed * 1103515245 + 12345
                val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
                low += 0.18 * (noise - low)
                val remaining = 1.0 - n.toDouble() / noiseCount
                mixed += low * remaining * remaining * HAMMER_GAIN
            }
            return mixed
        }

        private class Oscillator(
            val amplitude: Double,
            val floor: Double,
            val step: Double,
            val decay: Double,
            var phase: Double,
        ) {
            var envelope: Double = 1.0
        }
    }

    private const val HAMMER_GAIN = 0.28
    private const val TWO_PI = 2.0 * PI
}
