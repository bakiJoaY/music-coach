package com.musiccoach.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import com.musiccoach.audio.KeyboardTonePlayer
import com.musiccoach.audio.MicrophoneCapture
import com.musiccoach.audio.PitchEstimate
import com.musiccoach.audio.PitchMath
import com.musiccoach.audio.PitchStabilizer
import com.musiccoach.audio.YinPitchDetector

data class PitchSample(val timeMs: Long, val midi: Float)

class PitchFrame(
    val samples: List<PitchSample> = emptyList(),
    val nowMs: Long = 0L,
    val currentMidi: Float? = null,
)

class CoachSession(context: Context) {
    private val appContext = context.applicationContext
    var pitch by mutableStateOf(PitchFrame(), policy = neverEqualPolicy())
        private set

    var micError by mutableStateOf<String?>(null)
        private set

    /** 给坐标窗口跟随用。短暂的剧烈跳动不会改变它，轨迹仍使用实测音高。 */
    var followMidi by mutableStateOf<Float?>(null)
        private set

    var listening by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val detector = YinPitchDetector()
    private val player = KeyboardTonePlayer()
    private val history = ArrayDeque<PitchSample>(8192)
    private val startedAt = System.nanoTime()
    private var pausedAtRaw = 0L
    private var pausedAccum = 0L

    private var capture: MicrophoneCapture? = null
    private var epoch = 0
    private var running = false

    private val stabilizer = PitchStabilizer()
    private var lastPitchLogMs = 0L

    fun start(keepHistory: Boolean = false) {
        if (running) return
        micError = null
        if (!keepHistory) {
            pausedAccum = 0L
            pausedAtRaw = 0L
            history.clear()
            stabilizer.clear()
            followMidi = null
            pitch = PitchFrame(nowMs = nowMs())
        } else if (pausedAtRaw != 0L) {
            pausedAccum += rawNow() - pausedAtRaw
            pausedAtRaw = 0L
        }
        val token = ++epoch
        val mic = MicrophoneCapture(appContext) { frame ->
            val estimate = detector.detect(frame)
            main.post {
                if (token != epoch) return@post
                publish(estimate)
            }
        }
        if (!mic.start()) {
            micError = "无法打开麦克风"
            Log.e(TAG, "microphone failed to start")
            return
        }
        capture = mic
        running = true
        listening = true
        Log.i(TAG, "session listening")
    }

    fun pauseListening() {
        if (!running && !listening) return
        if (pausedAtRaw == 0L) pausedAtRaw = rawNow()
        epoch++
        capture?.stop()
        capture = null
        running = false
        listening = false
        Log.i(TAG, "session paused")
    }

    fun resumeListening() {
        start(keepHistory = true)
    }

    fun stop() {
        player.release()
        if (!running && capture == null) return
        epoch++
        running = false
        capture?.stop()
        capture = null
        listening = false
        pausedAtRaw = 0L
        pausedAccum = 0L
        stabilizer.clear()
        followMidi = null
        history.clear()
        pitch = PitchFrame(nowMs = nowMs())
        Log.i(TAG, "session stopped")
    }

    fun close() {
        stop()
        player.release()
    }

    fun noteDown(midi: Int) {
        player.start(midi)
    }

    /** 手指在音名上松开。短按改播一次性短音，按住则停止持续音。 */
    fun noteUp(midi: Int) {
        player.finishPress(midi)
    }

    /** 滑出或手势取消：停止，不补短音。 */
    fun noteCancel(midi: Int) {
        player.stop(midi)
    }

    private fun publish(estimate: PitchEstimate?) {
        val now = nowMs()
        val midi = rawMidi(estimate)
        followMidi = stabilizer.update(midi, now)
        if (midi != null) {
            history.addLast(PitchSample(now, midi))
        }
        pitch = PitchFrame(history.toList(), now, midi)
        if (now - lastPitchLogMs >= 1000L) {
            lastPitchLogMs = now
            if (estimate == null || midi == null) {
                Log.d(PITCH_TAG, "pitch=none")
            } else {
                Log.d(
                    PITCH_TAG,
                    "pitch=${estimate.frequencyHz}Hz midi=$midi conf=${estimate.confidence}",
                )
            }
        }
    }

    private fun rawMidi(estimate: PitchEstimate?): Float? {
        if (estimate == null) return null
        val midi = PitchMath.midiFromHz(estimate.frequencyHz.toDouble()).toFloat()
        if (midi < 20.4f || midi > 108.6f) return null
        return midi
    }

    private companion object {
        const val TAG = "MusicCoach"
        const val PITCH_TAG = "MusicCoachPitch"
    }

    private fun rawNow(): Long = (System.nanoTime() - startedAt) / 1_000_000L

    private fun nowMs(): Long {
        val elapsed = if (pausedAtRaw != 0L) pausedAtRaw else rawNow()
        return elapsed - pausedAccum
    }
}
