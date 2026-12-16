package com.musiccoach.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class AudioCoreTest {
    @Test
    fun pitchAxisLabelUsesNearestNoteAndCents() {
        assertEquals("A4", PitchMath.pitchLabel(69f))
        assertEquals("A4 +12", PitchMath.pitchLabel(69.12f))
        assertEquals("A4 -25", PitchMath.pitchLabel(68.75f))
    }

    @Test
    fun briefViolentPitchJumpsStayOnThePreviousNote() {
        val stabilizer = PitchStabilizer()
        var time = 0L
        assertNull(stabilizer.update(48f, time))
        time += 25
        val locked = stabilizer.update(48.1f, time)
        assertNotNull(locked)
        assertEquals(48.05f, locked!!, 0.02f)

        time += 25
        assertEquals(48.05f, stabilizer.update(60.4f, time)!!, 0.2f)
        time += 25
        assertEquals(48.05f, stabilizer.update(72f, time)!!, 0.2f)
        time += 25
        val back = stabilizer.update(48.2f, time)!!
        assertTrue("returned $back", abs(back - 48.2f) < 0.4f)
    }

    @Test
    fun sustainedPitchChangeIsAcceptedAfterAShortHold() {
        val stabilizer = PitchStabilizer()
        var time = 0L
        stabilizer.update(48f, time)
        time += 25
        stabilizer.update(48f, time)
        repeat(PitchStabilizer.MIN_CANDIDATE_FRAMES) {
            time += 40
            stabilizer.update(55f, time)
        }
        val accepted = stabilizer.update(55.1f, time + PitchStabilizer.ACCEPT_JUMP_MS)
        assertNotNull(accepted)
        assertEquals(55.1f, accepted!!, 0.05f)
    }

    @Test
    fun stickyCenterHoldsWithinTwoSemitonesThenSnapsAndClamps() {
        assertEquals(2.0, PitchMath.STICKY_SEMITONES.toDouble(), 0.0)
        assertEquals(69L, PitchMath.stickyCenter(69, 69.5f).toLong())
        assertEquals(69L, PitchMath.stickyCenter(69, 68.4f).toLong())
        assertEquals(69L, PitchMath.stickyCenter(69, 69.8f).toLong())
        assertEquals(69L, PitchMath.stickyCenter(69, 68.1f).toLong())
        assertEquals(69L, PitchMath.stickyCenter(69, 71f).toLong())
        assertEquals(69L, PitchMath.stickyCenter(69, 67f).toLong())
        assertEquals(71L, PitchMath.stickyCenter(69, 71.1f).toLong())
        assertEquals(67L, PitchMath.stickyCenter(69, 66.9f).toLong())
        assertEquals(72L, PitchMath.stickyCenter(69, 71.6f).toLong())
        assertEquals(66L, PitchMath.stickyCenter(69, 66.4f).toLong())
        assertEquals(40L, PitchMath.stickyCenter(30, 40.2f).toLong())
        assertEquals(PitchMath.CENTER_MIN.toLong(), PitchMath.stickyCenter(40, 21.2f).toLong())
        assertEquals(PitchMath.CENTER_MAX.toLong(), PitchMath.stickyCenter(100, 107.8f).toLong())
    }

    @Test
    fun noteNamesCoverPianoEnds() {
        assertEquals("A0", PitchMath.noteName(21))
        assertEquals("C4", PitchMath.noteName(60))
        assertEquals("A4", PitchMath.noteName(69))
        assertEquals("A#4", PitchMath.noteName(70))
        assertEquals("C8", PitchMath.noteName(108))
        assertEquals(440.0, PitchMath.frequencyHz(69), 0.001)
    }

    @Test
    fun fftRoundTrip() {
        val fft = ComplexFft(16)
        val real = DoubleArray(16) { if (it == 3) 1.0 else 0.0 }
        val imag = DoubleArray(16)
        val original = real.copyOf()
        fft.transform(real, imag, inverse = false)
        fft.transform(real, imag, inverse = true)
        for (i in real.indices) {
            assertEquals(original[i], real[i], 1e-9)
            assertEquals(0.0, imag[i], 1e-9)
        }
    }

    @Test
    fun detectsEqualTemperamentSines() {
        val detector = YinPitchDetector()
        assertHz(detector, 440.0)
        assertHz(detector, 261.6256)
        assertHz(detector, 880.0)
        assertHz(detector, 110.0)
        assertHz(detector, 27.5)
        assertHz(detector, 4186.009)
    }

    @Test
    fun silenceAndNoiseDoNotDraw() {
        val detector = YinPitchDetector()
        assertNull(detector.detect(FloatArray(4096)))
        val hiss = FloatArray(4096) { index -> ((index * 17 % 9) - 4) / 9000f }
        assertNull(detector.detect(hiss))
    }

    @Test
    fun operationWindowIsThirteenSemitonesAndPitchScaleShowsTwentyFour() {
        assertEquals(24, PitchMath.PITCH_COUNT)
        assertEquals(12, PitchMath.PITCH_BELOW)
        assertEquals(33, PitchMath.CENTER_MIN)
        assertEquals(97, PitchMath.CENTER_MAX)
        assertEquals(6, PitchMath.OPERATION_RADIUS)
        assertEquals(13, PitchMath.OPERATION_RADIUS * 2 + 1)
        assertEquals(27, PitchMath.OPERATION_CENTER_MIN)
        assertEquals(102, PitchMath.OPERATION_CENTER_MAX)
        assertEquals(PitchMath.MIDI_A0, PitchMath.OPERATION_CENTER_MIN - PitchMath.OPERATION_RADIUS)
        assertEquals(PitchMath.MIDI_C8, PitchMath.OPERATION_CENTER_MAX + PitchMath.OPERATION_RADIUS)
        assertEquals("B2", PitchMath.noteName(PitchMath.OPERATION_DEFAULT_CENTER - PitchMath.OPERATION_RADIUS))
        assertEquals("B3", PitchMath.noteName(PitchMath.OPERATION_DEFAULT_CENTER + PitchMath.OPERATION_RADIUS))
        assertEquals(2.0, PitchMath.STICKY_SEMITONES.toDouble(), 0.0)
    }

    @Test
    fun heldKeyboardToneDecaysThenKeepsHarmonics() {
        for (midi in intArrayOf(21, 69, 108)) {
            val voice = KeyboardSynth.SustainVoice(midi)
            val attack = ShortArray(4096)
            voice.render(attack)
            val attackPeak = peakOf(attack)
            assertTrue("attack peak $midi $attackPeak", attackPeak in 2500..20000)
            val skip = ShortArray(KeyboardSynth.SAMPLE_RATE * 2)
            voice.render(skip)
            val held = ShortArray(4096)
            voice.render(held)
            val heldRms = rmsOf(held)
            assertTrue("held rms $midi $heldRms", heldRms > 400.0)
        }

        val midi = 69
        val earlyVoice = KeyboardSynth.SustainVoice(midi)
        val skipAttack = ShortArray(900)
        earlyVoice.render(skipAttack)
        val early = ShortArray(4096)
        earlyVoice.render(early)
        val lateVoice = KeyboardSynth.SustainVoice(midi)
        val skipToSustain = ShortArray(KeyboardSynth.SAMPLE_RATE * 2)
        lateVoice.render(skipToSustain)
        val late = ShortArray(4096)
        lateVoice.render(late)
        val fundamental = PitchMath.frequencyHz(midi)
        val second = fundamental * 2.0 * sqrt(1.0 + 0.0006 * 4.0)
        val earlyRatio = toneEnergy(early, second) / toneEnergy(early, fundamental)
        val lateRatio = toneEnergy(late, second) / toneEnergy(late, fundamental)
        assertTrue("late harmonic $lateRatio", lateRatio > 0.02)
        assertTrue("brightness early=$earlyRatio late=$lateRatio", earlyRatio > lateRatio)
    }

    @Test
    fun tapReleaseIsShorterThanOneHundredEightyMilliseconds() {
        assertEquals(180_000_000L, KEYBOARD_TAP_MAX_NS)
        assertTrue(isKeyboardTap(0L))
        assertTrue(isKeyboardTap(179_000_000L))
        assertTrue(!isKeyboardTap(180_000_000L))
        assertTrue(!isKeyboardTap(400_000_000L))
        assertTrue(!isKeyboardTap(-1L))
    }

    @Test
    fun keyboardToneIsShortDecayingAndInRange() {
        for (midi in intArrayOf(21, 69, 108)) {
            val pcm = KeyboardSynth.render(midi)
            val seconds = pcm.size / KeyboardSynth.SAMPLE_RATE.toDouble()
            assertTrue("duration $seconds", seconds in 0.40..0.80)
            var peak = 0
            var early = 0.0
            var late = 0.0
            val earlyEnd = minOf(2000, pcm.size)
            val lateStart = (pcm.size * 0.75).toInt()
            for (i in pcm.indices) {
                val value = pcm[i].toInt()
                peak = maxOf(peak, abs(value))
                val energy = value.toDouble() * value
                if (i < earlyEnd) early += energy
                if (i >= lateStart) late += energy
            }
            assertTrue("peak $peak", peak in 6000..16000)
            val earlyRms = sqrt(early / earlyEnd)
            val lateRms = sqrt(late / (pcm.size - lateStart).coerceAtLeast(1))
            assertTrue("decay early=$earlyRms late=$lateRms", earlyRms > lateRms * 1.4)
        }
    }

    private fun peakOf(pcm: ShortArray): Int {
        var peak = 0
        for (sample in pcm) peak = maxOf(peak, abs(sample.toInt()))
        return peak
    }

    private fun rmsOf(pcm: ShortArray): Double {
        var energy = 0.0
        for (sample in pcm) energy += sample.toDouble() * sample
        return sqrt(energy / pcm.size.coerceAtLeast(1))
    }

    private fun toneEnergy(pcm: ShortArray, frequency: Double): Double {
        var sine = 0.0
        var cosine = 0.0
        for (i in pcm.indices) {
            val sample = pcm[i].toDouble()
            val angle = 2.0 * PI * frequency * i / KeyboardSynth.SAMPLE_RATE
            sine += sample * kotlin.math.sin(angle)
            cosine += sample * cos(angle)
        }
        return sine * sine + cosine * cosine
    }

    private fun assertHz(detector: YinPitchDetector, frequency: Double) {
        val frame = FloatArray(4096) { index ->
            (0.22 * sin(2.0 * PI * frequency * index / PitchMath.SAMPLE_RATE)).toFloat()
        }
        val estimate = detector.detect(frame)
        assertNotNull("missing $frequency", estimate)
        assertEquals(frequency, estimate!!.frequencyHz.toDouble(), 1.5)
    }
}
