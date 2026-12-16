package com.musiccoach.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.util.Locale

/** 按下短于这个时间就松开，视为点一下。 */
internal const val KEYBOARD_TAP_MAX_NS = 180_000_000L

internal fun isKeyboardTap(heldNs: Long): Boolean = heldNs in 0 until KEYBOARD_TAP_MAX_NS

/**
 * 按住期间用流式 AudioTrack 循环写入键盘持续音。同一时间只响一个音。
 * 在音名上松开时，按住达到 [KEYBOARD_TAP_MAX_NS] 就停掉持续音；更短的点按改为播放
 * [KeyboardSynth.render] 的一次性短音，不与持续音叠在一起。
 * 滑出或取消走 [stop]，只停止，不补短音。
 * [stop] 只结束正在响的那个音，避免松开旧音把新音停掉。
 */
class KeyboardTonePlayer {
    private val lock = Any()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var generation = 0
    private var mode = Mode.IDLE
    private var activeMidi = NONE
    private var sustainStartedNs = 0L
    private var track: AudioTrack? = null
    private var worker: Thread? = null

    fun start(midi: Int) {
        val note = midi.coerceIn(PitchMath.MIDI_A0, PitchMath.MIDI_C8)
        synchronized(lock) {
            if (mode == Mode.SUSTAIN && activeMidi == note && track != null && worker?.isAlive == true) {
                return
            }
            val startedAt = System.nanoTime()
            haltLocked()
            val voice = KeyboardSynth.SustainVoice(note)
            val audioTrack = createTrack() ?: return
            val prime = ShortArray(PRIME_SAMPLES)
            voice.render(prime)
            val accepted = try {
                audioTrack.setVolume(0.75f)
                writeAvailable(audioTrack, prime)
            } catch (error: Exception) {
                Log.e(TAG, "prime failed", error)
                releaseTrack(audioTrack)
                return
            }
            if (accepted <= 0) {
                Log.e(TAG, "prime write $accepted")
                releaseTrack(audioTrack)
                return
            }
            try {
                audioTrack.play()
            } catch (error: Exception) {
                Log.e(TAG, "play failed", error)
                releaseTrack(audioTrack)
                return
            }
            val pending = if (accepted < prime.size) {
                prime.copyOfRange(accepted, prime.size)
            } else {
                ShortArray(0)
            }
            val token = generation
            activeMidi = note
            mode = Mode.SUSTAIN
            sustainStartedNs = startedAt
            track = audioTrack
            val thread = Thread {
                runWriter(audioTrack, voice, token, pending)
            }
            thread.name = "MusicCoachTone"
            thread.isDaemon = true
            worker = thread
            thread.start()
            val frequency = PitchMath.frequencyHz(note)
            Log.i(TAG, "start midi=$note f=${String.format(Locale.US, "%.2f", frequency)}Hz")
        }
    }

    /**
     * 手指在音名上松开。短按改播一次性短音；按住则停止持续音。
     * 若 [midi] 已经不是当前音，什么都不做。
     */
    fun finishPress(midi: Int) {
        val note = midi.coerceIn(PitchMath.MIDI_A0, PitchMath.MIDI_C8)
        synchronized(lock) {
            if (mode != Mode.SUSTAIN || activeMidi != note) return
            val heldNs = System.nanoTime() - sustainStartedNs
            if (isKeyboardTap(heldNs)) {
                Log.i(TAG, "tap midi=$note heldMs=${heldNs / 1_000_000L}")
                startStrikeLocked(note)
            } else {
                Log.i(TAG, "stop midi=$note heldMs=${heldNs / 1_000_000L}")
                haltLocked()
            }
        }
    }

    fun stop(midi: Int) {
        val note = midi.coerceIn(PitchMath.MIDI_A0, PitchMath.MIDI_C8)
        synchronized(lock) {
            if (activeMidi != note) return
            Log.i(TAG, "stop midi=$note")
            haltLocked()
        }
    }

    fun release() {
        synchronized(lock) {
            if (activeMidi == NONE && track == null && worker == null) return
            haltLocked()
        }
    }

    private fun startStrikeLocked(note: Int) {
        haltLocked()
        val audioTrack = createTrack() ?: return
        val token = generation
        activeMidi = note
        mode = Mode.STRIKE
        track = audioTrack
        val thread = Thread {
            runStrike(audioTrack, note, token)
        }
        thread.name = "MusicCoachTone"
        thread.isDaemon = true
        worker = thread
        thread.start()
        val frequency = PitchMath.frequencyHz(note)
        Log.i(TAG, "strike midi=$note f=${String.format(Locale.US, "%.2f", frequency)}Hz")
    }

    private fun runStrike(audioTrack: AudioTrack, note: Int, token: Int) {
        val shouldRelease = try {
            playStrike(audioTrack, note, token)
        } catch (error: Exception) {
            Log.e(TAG, "strike failed", error)
            token == generation
        }
        if (!shouldRelease) return
        mainHandler.post {
            synchronized(lock) {
                if (token == generation) haltLocked()
            }
        }
    }

    private fun playStrike(audioTrack: AudioTrack, note: Int, token: Int): Boolean {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {
        }
        if (token != generation) return false
        val pcm = KeyboardSynth.render(note)
        if (token != generation) return false
        try {
            audioTrack.setVolume(0.75f)
        } catch (error: Exception) {
            Log.e(TAG, "strike volume failed", error)
            return token == generation
        }
        val primed = try {
            writeAvailable(audioTrack, pcm)
        } catch (error: Exception) {
            Log.e(TAG, "strike prime failed", error)
            return token == generation
        }
        if (primed <= 0) {
            Log.e(TAG, "strike prime $primed")
            return token == generation
        }
        if (token != generation) return false
        val playNs = try {
            audioTrack.play()
            System.nanoTime()
        } catch (error: Exception) {
            Log.e(TAG, "strike play failed", error)
            return token == generation
        }
        if (primed < pcm.size && !writeFully(audioTrack, pcm, token, primed)) {
            return token == generation
        }
        val deadlineNs = playNs +
            pcm.size * 1_000_000_000L / KeyboardSynth.SAMPLE_RATE +
            STRIKE_DRAIN_NS
        return sleepUntil(deadlineNs, token)
    }

    private fun sleepUntil(deadlineNs: Long, token: Int): Boolean {
        while (token == generation) {
            val leftNs = deadlineNs - System.nanoTime()
            if (leftNs <= 0L) return true
            try {
                Thread.sleep(minOf(leftNs / 1_000_000L, 20L).coerceAtLeast(1L))
            } catch (_: InterruptedException) {
                if (token != generation) return false
            }
        }
        return false
    }

    private fun runWriter(
        audioTrack: AudioTrack,
        voice: KeyboardSynth.SustainVoice,
        token: Int,
        pending: ShortArray,
    ) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {
        }
        val chunk = ShortArray(CHUNK_SAMPLES)
        try {
            if (pending.isNotEmpty() && !writeFully(audioTrack, pending, token)) return
            while (token == generation) {
                voice.render(chunk)
                if (!writeFully(audioTrack, chunk, token)) return
            }
        } catch (error: Exception) {
            Log.e(TAG, "tone writer failed", error)
        }
    }

    private fun writeFully(
        audioTrack: AudioTrack,
        data: ShortArray,
        token: Int,
        start: Int = 0,
    ): Boolean {
        var offset = start
        while (offset < data.size && token == generation) {
            val wrote = try {
                audioTrack.write(data, offset, data.size - offset, AudioTrack.WRITE_NON_BLOCKING)
            } catch (_: Exception) {
                return false
            }
            if (wrote < 0) return false
            if (wrote == 0) {
                try {
                    Thread.sleep(4)
                } catch (_: InterruptedException) {
                    return false
                }
                continue
            }
            offset += wrote
        }
        return token == generation && offset == data.size
    }

    private fun haltLocked() {
        generation++
        activeMidi = NONE
        mode = Mode.IDLE
        sustainStartedNs = 0L
        val currentTrack = track
        val currentWorker = worker
        track = null
        worker = null
        if (currentWorker != null && currentWorker !== Thread.currentThread()) {
            currentWorker.interrupt()
            try {
                currentWorker.join(50)
            } catch (_: InterruptedException) {
            }
        }
        if (currentTrack != null) releaseTrack(currentTrack)
    }

    private fun createTrack(): AudioTrack? {
        val minBytes = AudioTrack.getMinBufferSize(
            KeyboardSynth.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBytes <= 0) {
            Log.e(TAG, "unsupported buffer $minBytes")
            return null
        }
        val bufferBytes = maxOf(minBytes, PRIME_SAMPLES * 2 * 4)
        return try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(KeyboardSynth.SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufferBytes)
                .build()
        } catch (error: Exception) {
            Log.e(TAG, "create AudioTrack failed", error)
            null
        }
    }

    private fun writeAvailable(audioTrack: AudioTrack, data: ShortArray): Int {
        var offset = 0
        while (offset < data.size) {
            val wrote = audioTrack.write(data, offset, data.size - offset, AudioTrack.WRITE_NON_BLOCKING)
            if (wrote < 0) return wrote
            if (wrote == 0) break
            offset += wrote
        }
        return offset
    }

    private fun releaseTrack(audioTrack: AudioTrack) {
        try {
            audioTrack.pause()
        } catch (_: Exception) {
        }
        try {
            audioTrack.flush()
        } catch (_: Exception) {
        }
        try {
            audioTrack.stop()
        } catch (_: Exception) {
        }
        try {
            audioTrack.release()
        } catch (error: Exception) {
            Log.w(TAG, "release AudioTrack", error)
        }
    }

    private enum class Mode {
        IDLE,
        SUSTAIN,
        STRIKE,
    }

    private companion object {
        const val TAG = "MusicCoachTone"
        const val NONE = -1
        const val PRIME_SAMPLES = 256
        const val CHUNK_SAMPLES = 512
        const val STRIKE_DRAIN_NS = 250_000_000L
    }
}
