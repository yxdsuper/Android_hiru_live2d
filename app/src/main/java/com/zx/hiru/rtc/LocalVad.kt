package com.zx.hiru.rtc

import android.util.Log
import kotlin.math.sqrt

/**
 * 本地 VAD（语音活动检测）。
 *
 * 优先使用 Silero 神经网络 VAD（可区分人声/键盘/敲击等噪音）；
 * 若模型不可用，回退到能量+过零率法。
 * 配合 LiveKit WebRTC AEC/NS/AGC 使用（音频已净化）。
 *
 * @param sileroVad 可选的 Silero VAD 实例；为 null 或不可用时走能量法
 */
class LocalVad(
    private val callback: VadCallback,
    private val sileroVad: SileroVad? = null
) {

    companion object {
        private const val TAG = "LocalVad"
        const val SAMPLE_RATE = 16000

        // Silero 推理窗口：512 采样（32ms）
        private const val SILERO_WINDOW = SileroVad.WINDOW_SIZE
        private const val SILERO_BYTES = SILERO_WINDOW * 2
        private const val SPEECH_PROB_ON = 0.5f      // 人声概率阈值（起始）
        private const val SPEECH_PROB_OFF = 0.35f    // 人声概率阈值（结束，带迟滞）
        private const val MIN_SPEECH_WINDOWS = 3     // 连续3窗(~96ms)确认说话
        private const val SILENCE_WINDOWS = 16       // 静音16窗(~512ms)判定结束

        // ===== 能量法回退参数 =====
        const val FRAME_MS = 20
        const val FRAME_SIZE = SAMPLE_RATE * FRAME_MS / 1000  // 320 samples
        const val BYTES_PER_FRAME = FRAME_SIZE * 2            // 640 bytes
        private const val MIN_SPEECH_FRAMES = 2              // 40ms，快速触发不丢字
        private const val SILENCE_FRAMES = 20               // 400ms 静音判定结束
        private const val NOISE_FLOOR_INIT = 30.0
        private const val SPEECH_MULTIPLIER = 1.8
        private const val ABS_MIN_ENERGY = 40.0             // 低阈值，正常说话音量即可触发
        private const val ZCR_MIN = 0.02
        private const val ZCR_MAX = 0.5
    }

    private val useSilero: Boolean = sileroVad?.isAvailable == true

    private var speechFrames = 0
    private var silenceFrames = 0
    private var isSpeaking = false
    private var noiseFloor = NOISE_FLOOR_INIT

    private var buffer = ByteArray(0)
    private val frameBytes = if (useSilero) SILERO_BYTES else BYTES_PER_FRAME
    private var feedCount = 0
    private var energyDiagCount = 0

    init {
        Log.i(TAG, "LocalVad mode: ${if (useSilero) "Silero NN" else "Energy+ZCR fallback"}")
    }

    interface VadCallback {
        fun onSpeechStart()
        fun onSpeechEnd()
        fun onVolume(volume: Float)  // 0.0 ~ 1.0，用于 UI 声波动画
    }

    /** 喂入 PCM 音频数据（16bit, mono, 16kHz） */
    fun feed(pcmData: ByteArray) {
        buffer += pcmData
        // 诊断：打印累积缓冲区大小，确认是否能凑够 frameBytes
        if (buffer.size >= frameBytes) {
            Log.i(TAG, "VAD frame ready: buffer=${buffer.size} >= frameBytes=$frameBytes")
        }
        while (buffer.size >= frameBytes) {
            val frame = buffer.copyOfRange(0, frameBytes)
            buffer = buffer.copyOfRange(frameBytes, buffer.size)
            if (useSilero) processSilero(frame) else processEnergy(frame)
        }
    }

    // ===== Silero 神经网络路径 =====
    private fun processSilero(frame: ByteArray) {
        val samples = FloatArray(SILERO_WINDOW)
        var rms = 0.0
        var i = 0
        var j = 0
        while (i < frame.size - 1) {
            val s = ((frame[i + 1].toInt() shl 8) or (frame[i].toInt() and 0xFF)).toShort().toInt()
            samples[j++] = s / 32768f
            rms += s.toDouble() * s
            i += 2
        }
        // UI 音量
        val volume = (sqrt(rms / SILERO_WINDOW) / 5000.0).coerceIn(0.0, 1.0).toFloat()
        callback.onVolume(volume)

        val prob = sileroVad?.predict(samples) ?: -1f

        // 诊断日志：每 30 帧打一次 prob，定位 VAD 不触发的原因
        feedCount = (feedCount + 1) % 30
        if (feedCount == 0) {
            Log.i(TAG, "Silero prob=$prob (energy=${"%.0f".format(sqrt(rms/SILERO_WINDOW))})")
        }

        if (prob < 0.01f) {
            // Silero prob 极低（模型未正常工作或静音）：用能量+ZCR 兜底
            decideByEnergy(frame)
            return
        }

        val isVoice = if (isSpeaking) prob > SPEECH_PROB_OFF else prob > SPEECH_PROB_ON

        if (isVoice) {
            speechFrames++
            silenceFrames = 0
            if (!isSpeaking && speechFrames >= MIN_SPEECH_WINDOWS) {
                isSpeaking = true
                Log.i(TAG, "VAD: speech start (prob=%.2f)".format(prob))
                callback.onSpeechStart()
            }
        } else {
            silenceFrames++
            if (isSpeaking && silenceFrames >= SILENCE_WINDOWS) {
                isSpeaking = false
                speechFrames = 0
                Log.i(TAG, "VAD: speech end")
                callback.onSpeechEnd()
            } else if (!isSpeaking) {
                speechFrames = 0
            }
        }
    }

    /** 能量+ZCR 判定（Silero 兜底，复用能量法的状态机） */
    private fun decideByEnergy(frame: ByteArray) {
        val energy = calculateRms(frame)
        val threshold = maxOf(ABS_MIN_ENERGY, noiseFloor * SPEECH_MULTIPLIER)
        val zcr = calculateZcr(frame)
        val isVoice = energy > threshold && zcr in ZCR_MIN..ZCR_MAX

        // 诊断：每 30 帧打一次
        energyDiagCount = (energyDiagCount + 1) % 30
        if (energyDiagCount == 0) {
            Log.i(TAG, "energy VAD: energy=%.0f threshold=%.0f zcr=%.3f voice=$isVoice speaking=$isSpeaking".format(energy, threshold, zcr))
        }

        // 预滚缓存由后端环形缓冲处理，客户端无需缓存

        if (isVoice) {
            speechFrames++
            silenceFrames = 0
            if (!isSpeaking && speechFrames >= MIN_SPEECH_FRAMES) {
                isSpeaking = true
                Log.i(TAG, "VAD: speech start (fallback energy=%.1f, zcr=%.3f)".format(energy, zcr))
                callback.onSpeechStart()
            }
        } else {
            silenceFrames++
            if (isSpeaking && silenceFrames >= SILENCE_FRAMES) {
                isSpeaking = false
                speechFrames = 0
                Log.i(TAG, "VAD: speech end")
                callback.onSpeechEnd()
            } else if (!isSpeaking) {
                speechFrames = 0
            }
            if (!isSpeaking) {
                noiseFloor = (noiseFloor * 0.95 + energy * 0.05).coerceIn(100.0, 3000.0)
            }
        }
    }

    // ===== 能量+过零率回退路径 =====
    private fun processEnergy(frame: ByteArray) {
        val energy = calculateRms(frame)
        val threshold = maxOf(ABS_MIN_ENERGY, noiseFloor * SPEECH_MULTIPLIER)
        val zcr = calculateZcr(frame)
        val isVoice = energy > threshold && zcr in ZCR_MIN..ZCR_MAX

        val volume = (energy / 5000.0).coerceIn(0.0, 1.0).toFloat()
        callback.onVolume(volume)

        if (isVoice) {
            speechFrames++
            silenceFrames = 0
            if (!isSpeaking && speechFrames >= MIN_SPEECH_FRAMES) {
                isSpeaking = true
                Log.i(TAG, "VAD: speech start (energy=%.1f, thr=%.1f, zcr=%.3f)".format(energy, threshold, zcr))
                callback.onSpeechStart()
            }
        } else {
            silenceFrames++
            if (isSpeaking && silenceFrames >= SILENCE_FRAMES) {
                isSpeaking = false
                speechFrames = 0
                Log.i(TAG, "VAD: speech end")
                callback.onSpeechEnd()
            } else if (!isSpeaking) {
                speechFrames = 0
            }
            if (!isSpeaking) {
                noiseFloor = (noiseFloor * 0.95 + energy * 0.05).coerceIn(100.0, 3000.0)
            }
        }
    }

    private fun calculateRms(frame: ByteArray): Double {
        var sum = 0.0
        var i = 0
        while (i < frame.size - 1) {
            val sample = ((frame[i + 1].toInt() shl 8) or (frame[i].toInt() and 0xFF)).toShort()
            sum += sample * sample
            i += 2
        }
        return sqrt(sum / (frame.size / 2))
    }

    private fun calculateZcr(frame: ByteArray): Double {
        var crossings = 0
        var prev = 0
        var i = 0
        val n = frame.size / 2
        while (i < frame.size - 1) {
            val sample = ((frame[i + 1].toInt() shl 8) or (frame[i].toInt() and 0xFF)).toShort().toInt()
            val sign = if (sample >= 0) 1 else -1
            if (i > 0 && sign != prev) crossings++
            prev = sign
            i += 2
        }
        return if (n > 1) crossings.toDouble() / (n - 1) else 0.0
    }

    /** 重置状态（新一轮对话） */
    fun reset() {
        noiseFloor = NOISE_FLOOR_INIT
        speechFrames = 0
        silenceFrames = 0
        isSpeaking = false
        buffer = ByteArray(0)
        sileroVad?.reset()
    }
}
