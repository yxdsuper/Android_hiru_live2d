package com.zx.hiru.rtc

import android.util.Log
import kotlin.math.sqrt

/**
 * 业务层 VAD：纯能量 + 过零率法。
 *
 * 与 WebRTC APM 内置 VAD、Silero 神经网络均为独立模块：
 * - APM 内置 VAD：8kHz，编码层静音抑制（节省上行码率），不参与业务信令
 * - Silero VAD：神经网络旁路（RtcMainViewModel 外层串联），当前模型未就绪时 fallback 到本模块
 * - 本模块：16kHz 能量 + ZCR 判定，只输出 speech_start/end，不控制 LiveKit 音频轨道
 */
class LocalVad(private val callback: VadCallback) {

    companion object {
        private const val TAG = "LocalVad"
        const val SAMPLE_RATE = 16000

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

    private var speechFrames = 0
    private var silenceFrames = 0
    private var isSpeaking = false
    private var noiseFloor = NOISE_FLOOR_INIT

    private var buffer = ByteArray(0)
    private var feedCount = 0

    init {
        Log.i(TAG, "LocalVad initialized (Energy+ZCR)")
    }

    interface VadCallback {
        fun onSpeechStart()
        fun onSpeechEnd()
        fun onVolume(volume: Float)  // 0.0 ~ 1.0，用于 UI 声波动画
    }

    /** 喂入 PCM 音频数据（16bit, mono, 16kHz） */
    fun feed(pcmData: ByteArray) {
        buffer += pcmData
        while (buffer.size >= BYTES_PER_FRAME) {
            val frame = buffer.copyOfRange(0, BYTES_PER_FRAME)
            buffer = buffer.copyOfRange(BYTES_PER_FRAME, buffer.size)
            processFrame(frame)
        }
    }

    private fun processFrame(frame: ByteArray) {
        val energy = calculateRms(frame)
        val threshold = maxOf(ABS_MIN_ENERGY, noiseFloor * SPEECH_MULTIPLIER)
        val zcr = calculateZcr(frame)
        val isVoice = energy > threshold && zcr in ZCR_MIN..ZCR_MAX

        val volume = (energy / 5000.0).coerceIn(0.0, 1.0).toFloat()
        callback.onVolume(volume)

        // 诊断：每 30 帧打一次
        feedCount = (feedCount + 1) % 30
        if (feedCount == 0) {
            Log.i(TAG, "energy VAD: energy=%.0f threshold=%.0f zcr=%.3f voice=$isVoice speaking=$isSpeaking".format(energy, threshold, zcr))
        }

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
    }
}
