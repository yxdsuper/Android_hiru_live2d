package com.zx.hiru.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * 音频采集器（含简单能量阈值 VAD）
 *
 * 只在检测到说话期间通过 onPcmData 回调返回 PCM 数据：
 * - 静音待机：不回调 onPcmData，不产生数据
 * - 检测到声音：回调 onSpeechStart → 持续 onPcmData → 静音超时 onSpeechEnd
 */
class AudioCapturer(
    private val callback: AudioCaptureCallback
) {

    companion object {
        private const val TAG = "AudioCapturer"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

        // VAD 参数
        private const val ENERGY_THRESHOLD = 1500.0      // RMS 能量阈值，低于此值视为静音
        private const val SILENCE_DURATION_MS = 800      // 静音持续多久后判定说完话
        private const val MIN_SPEECH_DURATION_MS = 300   // 最短说话时长，短于此视为噪音忽略
        private const val MAX_SPEECH_DURATION_MS = 10000 // 最大说话时长，超过强制结束
    }

    interface AudioCaptureCallback {
        fun onPcmData(pcm: ByteArray)
        fun onSpeechStart()
        fun onSpeechEnd()
    }

    private var audioRecord: AudioRecord? = null
    @Volatile private var isCapturing = false
    private var captureThread: Thread? = null

    fun start() {
        if (isCapturing) {
            Log.w(TAG, "Already capturing")
            return
        }

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = maxOf(minBufferSize, 3200)

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord init failed")
                return
            }

            audioRecord?.startRecording()
            isCapturing = true

            captureThread = thread(start = true, name = "AudioCapture") {
                val buffer = ByteArray(3200) // 100ms at 16kHz 16bit mono
                var hasSpeechStarted = false
                var speechStartTime = 0L
                var lastVoiceTime = 0L

                while (isCapturing) {
                    val read = audioRecord?.read(buffer, 0, buffer.size) ?: -1
                    if (read <= 0) continue

                    val chunk = buffer.copyOf(read)
                    val energy = calculateRms(chunk)

                    if (energy > ENERGY_THRESHOLD) {
                        // 检测到声音
                        if (!hasSpeechStarted) {
                            hasSpeechStarted = true
                            speechStartTime = System.currentTimeMillis()
                            lastVoiceTime = speechStartTime
                            Log.i(TAG, "VAD: speech started (energy=%.1f)".format(energy))
                            callback.onSpeechStart()
                        }
                        callback.onPcmData(chunk)
                        lastVoiceTime = System.currentTimeMillis()
                    } else if (hasSpeechStarted) {
                        // 说话已开始，静音期间也发送（让 ASR 有完整上下文）
                        callback.onPcmData(chunk)

                        val now = System.currentTimeMillis()
                        val silenceDuration = now - lastVoiceTime
                        val speechDuration = lastVoiceTime - speechStartTime

                        // 超过最大说话时长，强制结束
                        if (now - speechStartTime >= MAX_SPEECH_DURATION_MS) {
                            Log.i(TAG, "VAD: max speech duration reached, forcing end")
                            callback.onSpeechEnd()
                            hasSpeechStarted = false
                        } else if (silenceDuration >= SILENCE_DURATION_MS) {
                            if (speechDuration >= MIN_SPEECH_DURATION_MS) {
                                Log.i(TAG, "VAD: speech ended (silence=%dms, speech=%dms)".format(silenceDuration, speechDuration))
                                callback.onSpeechEnd()
                                hasSpeechStarted = false
                            } else {
                                Log.d(TAG, "VAD: speech too short (%dms), ignoring".format(speechDuration))
                                hasSpeechStarted = false
                            }
                        }
                    }
                    // 静音且未开始说话：什么都不做，不回调 onPcmData
                }
            }

            Log.i(TAG, "Audio capture started (with VAD, threshold=%.1f)".format(ENERGY_THRESHOLD))
        } catch (e: SecurityException) {
            Log.e(TAG, "No RECORD_AUDIO permission", e)
        } catch (e: Exception) {
            Log.e(TAG, "Start capture failed", e)
        }
    }

    fun stop() {
        isCapturing = false
        try {
            captureThread?.join(500)
        } catch (_: Exception) {}
        captureThread = null

        try {
            audioRecord?.stop()
        } catch (_: Exception) {}
        audioRecord?.release()
        audioRecord = null
        Log.i(TAG, "Audio capture stopped")
    }

    fun isCapturing(): Boolean = isCapturing

    /**
     * 计算 PCM 16bit 数据的 RMS 能量
     */
    private fun calculateRms(pcm: ByteArray): Double {
        if (pcm.size < 2) return 0.0
        var sum = 0.0
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = ((pcm[i + 1].toInt() and 0xFF) shl 8) or (pcm[i].toInt() and 0xFF)
            val signed = if (sample > 32767) sample - 65536 else sample
            sum += signed.toDouble() * signed.toDouble()
            i += 2
        }
        val count = pcm.size / 2
        return sqrt(sum / count)
    }
}
