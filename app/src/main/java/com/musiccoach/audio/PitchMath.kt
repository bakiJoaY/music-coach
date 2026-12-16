package com.musiccoach.audio

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

object PitchMath {
    const val MIDI_A0 = 21
    const val MIDI_C8 = 108
    const val PITCH_COUNT = 24
    const val PITCH_BELOW = 12
    const val OPERATION_RADIUS = 6
    const val DEFAULT_CENTER = 69
    const val CENTER_MIN = MIDI_A0 + PITCH_BELOW
    const val CENTER_MAX = MIDI_C8 - (PITCH_COUNT - 1 - PITCH_BELOW)
    const val OPERATION_CENTER_MIN = MIDI_A0 + OPERATION_RADIUS
    const val OPERATION_CENTER_MAX = MIDI_C8 - OPERATION_RADIUS
    const val OPERATION_DEFAULT_CENTER = 53
    const val STICKY_SEMITONES = 2f
    const val TRACE_WINDOW_MS = 15_000L
    const val LIVE_RETURN_MS = 2_000L
    const val SAMPLE_RATE = 44100

    val rangeLabelMidis: IntArray = intArrayOf(21, 24, 36, 48, 60, 72, 84, 96, 108)

    private val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun noteName(midi: Int): String {
        val pitchClass = Math.floorMod(midi, 12)
        val octave = midi / 12 - 1
        return names[pitchClass] + octave
    }

    fun isNatural(midi: Int): Boolean {
        return when (Math.floorMod(midi, 12)) {
            0, 2, 4, 5, 7, 9, 11 -> true
            else -> false
        }
    }

    fun isC(midi: Int): Boolean = Math.floorMod(midi, 12) == 0

    fun frequencyHz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    fun midiFromHz(hz: Double): Double = 69.0 + 12.0 * log2(hz / 440.0)

    fun pitchLabel(midi: Float): String {
        val nearest = midi.roundToInt()
        val cents = ((midi - nearest) * 100f).roundToInt()
        val name = noteName(nearest.coerceIn(MIDI_A0, MIDI_C8))
        return when {
            cents > 0 -> "$name +$cents"
            cents < 0 -> "$name $cents"
            else -> name
        }
    }

    fun stickyCenter(currentCenter: Int, pitchMidi: Float): Int {
        if (abs(pitchMidi - currentCenter) <= STICKY_SEMITONES) return currentCenter
        return pitchMidi.roundToInt().coerceIn(CENTER_MIN, CENTER_MAX)
    }

    fun nearestOctaveC(centerMidi: Int): Int {
        var best = 24
        var bestDistance = Int.MAX_VALUE
        var midi = 24
        while (midi <= MIDI_C8) {
            val distance = abs(midi - centerMidi)
            if (distance < bestDistance) {
                bestDistance = distance
                best = midi
            }
            midi += 12
        }
        return best
    }
}
