package com.zx.hiru.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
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

        // VAD 参数（自适应：阈值 = max(绝对下限, 底噪×倍数)，自动适应AGC与环境）
        private const val ENERGY_THRESHOLD = 400.0       // 普通监听绝对下限
        private const val SILENCE_DURATION_MS = 500      // 静音持续多久后判定说完话
        private const val MIN_SPEECH_DURATION_MS = 100   // 最短说话时长，短于此视为噪音忽略（单字约100-200ms）
        private const val MAX_SPEECH_DURATION_MS = 10000 // 最大说话时长，超过强制结束
        private const val FRAME_MS = 100                 // 每帧时长(ms)：3200字节 / (16000Hz*2字节)
        private const val SPEECH_NOISE_MULT = 2.5        // 普通监听：能量超过底噪倍数即判定说话

        // 打断模式参数（播放时使用，已启用通话模式硬件AEC消除回声）
        private const val INTERRUPT_ENERGY_THRESHOLD = 350.0  // 打断绝对下限
        private const val INTERRUPT_MIN_FRAMES = 2            // 连续N帧强语音才判定为真打断(~200ms)
        private const val SPEECH_NOISE_MULT_INTERRUPT = 1.8  // 打断倍数（AEC已消回声，无需过高）
    }

    interface AudioCaptureCallback {
        fun onPcmData(pcm: ByteArray)
        fun onSpeechStart()
        fun onSpeechEnd()
        // 实时音量回调（归一化 0~1），用于 UI 声波动画
        fun onVolume(level: Float) {}
    }

    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    @Volatile private var isCapturing = false
    // 打断模式：播放期间开启，使用更高阈值+连续帧判定，避免扬声器回声自我打断
    @Volatile var interruptMode = false
        set(value) {
            // 进入打断模式瞬间，记录当前(播放前)的干净底噪作为基准，
            // 播放期间冻结底噪更新，避免残余回声污染抬高阈值导致打不断
            if (value && !field) frozenNoiseFloor = lastNoiseFloor
            field = value
        }
    @Volatile private var lastNoiseFloor = 300.0   // 最近一次底噪快照（供打断模式冻结使用）
    @Volatile private var frozenNoiseFloor = 300.0 // 进入打断模式时冻结的底噪基准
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
                // VOICE_COMMUNICATION 启用系统回声消除(AEC)/噪声抑制，
                // 降低播放时麦克风录到扬声器声音造成的打断误触发
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord init failed")
                return
            }

            // 启用软件回声消除与噪声抑制（设备支持时），进一步降低自我打断误触发
            val sessionId = audioRecord?.audioSessionId ?: 0
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                    Log.i(TAG, "AEC available, enabled=${aec?.enabled}")
                } else {
                    Log.w(TAG, "AEC NOT available on this device")
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                    Log.i(TAG, "NS available, enabled=${ns?.enabled}")
                } else {
                    Log.w(TAG, "NS NOT available on this device")
                }
            } catch (e: Exception) {
                Log.w(TAG, "AEC/NS init failed: ${e.message}")
            }

            audioRecord?.startRecording()
            isCapturing = true

            captureThread = thread(start = true, name = "AudioCapture") {
                val buffer = ByteArray(3200) // 100ms at 16kHz 16bit mono
                var hasSpeechStarted = false
                var speechStartTime = 0L
                var lastVoiceTime = 0L
                var voiceFrameCount = 0   // 语音帧计数，用于判定有效说话（单字也能识别）
                var pendingFrames = 0     // 未正式开始前连续强语音帧计数（打断门控）
                var noiseFloor = 300.0    // 自适应环境底噪（随静音帧缓慢更新）
                // 预缓冲：保存判定开始前的强语音帧，确认说话后补发，避免丢开头（打断短句尤其重要）
                val preBuffer = ArrayList<ByteArray>(8)

                while (isCapturing) {
                    val read = audioRecord?.read(buffer, 0, buffer.size) ?: -1
                    if (read <= 0) continue

                    val chunk = buffer.copyOf(read)
                    val energy = calculateRms(chunk)

                    // 实时音量回调（用于 UI 声波动画），以阈值的若干倍做归一化
                    callback.onVolume((energy / (ENERGY_THRESHOLD * 4)).toFloat().coerceIn(0f, 1f))

                    // 自适应阈值：以环境底噪的倍数作为说话判定门限。
                    // 打断模式用冻结的(播放前)干净底噪，避免回声污染抬高阈值。
                    val multiplier = if (interruptMode) SPEECH_NOISE_MULT_INTERRUPT else SPEECH_NOISE_MULT
                    val absoluteMin = if (interruptMode) INTERRUPT_ENERGY_THRESHOLD else ENERGY_THRESHOLD
                    val baseNoise = if (interruptMode) frozenNoiseFloor else noiseFloor
                    val startThreshold = maxOf(absoluteMin, baseNoise * multiplier)
                    val minStartFrames = if (interruptMode) INTERRUPT_MIN_FRAMES else 1

                    if (energy > 200) {
                        Log.d(TAG, "energy=%.1f noiseFloor=%.1f thr=%.1f (interrupt=%b)".format(energy, baseNoise, startThreshold, interruptMode))
                    }

                    if (energy > startThreshold) {
                        // 检测到声音
                        if (!hasSpeechStarted) {
                            pendingFrames++
                            preBuffer.add(chunk)  // 缓存pending帧，确认后补发，避免丢开头
                            // 需连续达到 minStartFrames 帧才正式开始说话
                            if (pendingFrames >= minStartFrames) {
                                hasSpeechStarted = true
                                speechStartTime = System.currentTimeMillis()
                                lastVoiceTime = speechStartTime
                                voiceFrameCount = pendingFrames
                                pendingFrames = 0
                                Log.i(TAG, "VAD: speech started (energy=%.1f, interrupt=%b)".format(energy, interruptMode))
                                callback.onSpeechStart()
                                // 补发预缓冲的所有帧（含触发帧），保证开头不丢
                                for (f in preBuffer) callback.onPcmData(f)
                                preBuffer.clear()
                            }
                        } else {
                            voiceFrameCount++
                            callback.onPcmData(chunk)
                            lastVoiceTime = System.currentTimeMillis()
                        }
                    } else if (hasSpeechStarted) {
                        // 说话已开始，静音期间也发送（让 ASR 有完整上下文）
                        callback.onPcmData(chunk)

                        val now = System.currentTimeMillis()
                        val silenceDuration = now - lastVoiceTime
                        // 有效说话时长：以语音帧数估算（每帧约 100ms），避免单字时长被低估
                        val speechDuration = voiceFrameCount * FRAME_MS

                        // 超过最大说话时长，强制结束
                        if (now - speechStartTime >= MAX_SPEECH_DURATION_MS) {
                            Log.i(TAG, "VAD: max speech duration reached, forcing end")
                            callback.onSpeechEnd()
                            hasSpeechStarted = false
                        } else if (silenceDuration >= SILENCE_DURATION_MS) {
                            if (speechDuration >= MIN_SPEECH_DURATION_MS) {
                                Log.i(TAG, "VAD: speech ended (silence=%dms, speech=%dms, frames=%d)".format(silenceDuration, speechDuration, voiceFrameCount))
                                callback.onSpeechEnd()
                                hasSpeechStarted = false
                            } else {
                                Log.d(TAG, "VAD: speech too short (%dms), ignoring".format(speechDuration))
                                hasSpeechStarted = false
                            }
                        }
                    } else {
                        // 静音且未开始说话：重置预计数和预缓冲，要求"连续"强语音帧
                        pendingFrames = 0
                        preBuffer.clear()
                        // 仅非打断模式更新底噪（打断模式冻结，避免回声污染）；
                        // 用指数滑动平均缓慢追踪环境底噪，使阈值随环境/AGC 自适应。
                        if (!interruptMode) {
                            noiseFloor = (noiseFloor * 0.95 + energy * 0.05).coerceIn(150.0, 3000.0)
                            lastNoiseFloor = noiseFloor
                        }
                    }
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
            aec?.release()
        } catch (_: Exception) {}
        aec = null
        try {
            ns?.release()
        } catch (_: Exception) {}
        ns = null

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
