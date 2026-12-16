package com.musiccoach.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.max

/**
 * 44100Hz 单声道 PCM。缓冲满一个分析窗后按跳步回调，停止时释放 AudioRecord。
 */
class MicrophoneCapture(
    context: Context,
    private val onFrame: (FloatArray) -> Unit,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sampleRate = PitchMath.SAMPLE_RATE
    private val ringSize = 4096
    private val hop = 1024
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            preferBuiltInMic()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            preferBuiltInMic()
        }
    }

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var recorder: AudioRecord? = null

    fun start(): Boolean {
        if (running) return true
        val created = createRecorder() ?: return false
        recorder = created
        preferBuiltInMic()
        registerRouteCallback()
        running = true
        val worker = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            readLoop(created)
        }, "MusicCoachMic")
        thread = worker
        try {
            created.startRecording()
        } catch (error: Exception) {
            Log.e(TAG, "startRecording failed", error)
            running = false
            unregisterRouteCallback()
            created.release()
            recorder = null
            return false
        }
        if (created.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            Log.e(TAG, "recorder did not enter RECORDSTATE_RECORDING")
            running = false
            unregisterRouteCallback()
            created.release()
            recorder = null
            return false
        }
        worker.start()
        preferBuiltInMic()
        Log.i(TAG, "capture started rate=$sampleRate")
        return true
    }

    fun stop() {
        running = false
        unregisterRouteCallback()
        val current = recorder
        try {
            current?.stop()
        } catch (_: Exception) {
        }
        thread?.join(400)
        thread = null
        try {
            current?.release()
        } catch (error: Exception) {
            Log.w(TAG, "release AudioRecord", error)
        }
        if (recorder === current) recorder = null
        Log.i(TAG, "capture stopped")
    }

    private fun readLoop(record: AudioRecord) {
        val shorts = ShortArray(hop)
        val ring = FloatArray(ringSize)
        val analysis = FloatArray(ringSize)
        var write = 0
        var filled = 0
        var sinceHop = 0
        while (running) {
            val count = record.read(shorts, 0, shorts.size)
            if (!running) break
            if (count <= 0) {
                if (count < 0) Log.e(TAG, "AudioRecord.read error $count")
                continue
            }
            for (i in 0 until count) {
                ring[write] = shorts[i] / 32768f
                write = (write + 1) and (ringSize - 1)
                if (filled < ringSize) filled++
                sinceHop++
            }
            if (filled >= ringSize && sinceHop >= hop) {
                sinceHop -= hop
                var position = write
                for (i in 0 until ringSize) {
                    analysis[i] = ring[position]
                    position = (position + 1) and (ringSize - 1)
                }
                onFrame(analysis)
            }
        }
    }

    private fun createRecorder(): AudioRecord? {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(sampleRate, channel, encoding)
        if (minimum <= 0) {
            Log.e(TAG, "getMinBufferSize failed: $minimum")
            return null
        }
        val bufferBytes = max(minimum, sampleRate / 4 * 2)
        val format = AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelMask(channel)
            .build()
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
        )
        val builtin = builtInMic()
        for (source in sources) {
            val record = try {
                AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
            } catch (error: SecurityException) {
                Log.e(TAG, "RECORD_AUDIO missing", error)
                return null
            } catch (error: Exception) {
                Log.w(TAG, "source $source unavailable", error)
                continue
            }
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                if (builtin != null) {
                    val pinned = record.setPreferredDevice(builtin)
                    Log.i(TAG, "prefer built-in mic id=${builtin.id} pinned=$pinned source=$source")
                } else {
                    Log.w(TAG, "built-in mic not listed, using source=$source")
                }
                Log.i(TAG, "AudioRecord source=$source buffer=$bufferBytes")
                return record
            }
            record.release()
        }
        Log.e(TAG, "no AudioRecord source initialized")
        return null
    }

    private var callbackRegistered = false

    private fun registerRouteCallback() {
        val manager = audioManager ?: return
        if (callbackRegistered) return
        manager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        callbackRegistered = true
    }

    private fun unregisterRouteCallback() {
        val manager = audioManager ?: return
        if (!callbackRegistered) return
        manager.unregisterAudioDeviceCallback(deviceCallback)
        callbackRegistered = false
    }

    private fun preferBuiltInMic() {
        val record = recorder ?: return
        val builtin = builtInMic()
        if (builtin == null) {
            Log.w(TAG, "built-in mic unavailable while recording")
            return
        }
        val pinned = record.setPreferredDevice(builtin)
        Log.i(TAG, "reassert built-in mic id=${builtin.id} pinned=$pinned")
    }

    private fun builtInMic(): AudioDeviceInfo? {
        val devices = audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: return null
        return devices.firstOrNull { it.isSource && it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
    }

    private companion object {
        const val TAG = "MusicCoachMic"
    }
}
