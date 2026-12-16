package com.musiccoach.audio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 只决定坐标窗口跟不跟。相对当前稳定音一次跳过数个半音时，先保持原音高；
 * 新音高连续出现一小段时间后才跟着走。轨迹本身仍记录实测音高。
 */
class PitchStabilizer {
    private var stable: Float? = null
    private var stableAtMs = 0L
    private var candidate: Float? = null
    private var candidateAtMs = 0L
    private var candidateCount = 0
    private val median = FloatArray(3)
    private var medianCount = 0

    fun clear() {
        stable = null
        stableAtMs = 0L
        candidate = null
        candidateAtMs = 0L
        candidateCount = 0
        medianCount = 0
    }

    fun update(midi: Float?, nowMs: Long): Float? {
        if (midi == null || midi < MIN_MIDI || midi > MAX_MIDI) {
            return holdThroughGap(nowMs)
        }
        val current = stable
        if (current == null) {
            return bootstrap(midi, nowMs)
        }
        if (abs(midi - current) <= JUMP_SEMITONES) {
            candidate = null
            candidateCount = 0
            val smoothed = pushMedian(midi)
            stable = smoothed
            stableAtMs = nowMs
            return smoothed
        }
        val pending = candidate
        if (pending == null || abs(midi - pending) > CLUSTER_SEMITONES) {
            candidate = midi
            candidateAtMs = nowMs
            candidateCount = 1
            return current
        }
        candidateCount++
        candidate = midi
        if (candidateCount >= MIN_CANDIDATE_FRAMES && nowMs - candidateAtMs >= ACCEPT_JUMP_MS) {
            resetMedian(midi)
            stable = midi
            stableAtMs = nowMs
            candidate = null
            candidateCount = 0
            return midi
        }
        return current
    }

    private fun bootstrap(midi: Float, nowMs: Long): Float? {
        val smoothed = pushMedian(midi)
        if (medianCount < 2) return null
        stable = smoothed
        stableAtMs = nowMs
        return smoothed
    }

    private fun holdThroughGap(nowMs: Long): Float? {
        val current = stable ?: return null
        if (nowMs - stableAtMs <= HOLD_GAP_MS) return current
        clear()
        return null
    }

    private fun pushMedian(midi: Float): Float {
        if (medianCount < median.size) {
            median[medianCount] = midi
            medianCount++
        } else {
            median[0] = median[1]
            median[1] = median[2]
            median[2] = midi
        }
        return when (medianCount) {
            1 -> midi
            2 -> (median[0] + median[1]) * 0.5f
            else -> median3(median[0], median[1], median[2])
        }
    }

    private fun resetMedian(midi: Float) {
        median[0] = midi
        medianCount = 1
    }

    companion object {
        const val JUMP_SEMITONES = 4f
        const val CLUSTER_SEMITONES = 2.5f
        const val ACCEPT_JUMP_MS = 160L
        const val MIN_CANDIDATE_FRAMES = 5
        const val HOLD_GAP_MS = 100L
        private const val MIN_MIDI = 20.4f
        private const val MAX_MIDI = 108.6f

        private fun median3(a: Float, b: Float, c: Float): Float {
            return max(min(a, b), min(max(a, b), c))
        }
    }
}
