package com.zx.hiru.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.zx.live2d.LAppLive2DManager
import com.zx.live2d.LipSyncManager
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 音频播放器
 *
 * 接收 PCM 16kHz 音频分片，通过 AudioTrack 播放
 * 支持口型同步回调（viseme 时间戳）
 *
 * 播放结束判定：调用 endOfStream() 后且队列播放完毕才结束，
 * 避免启动后队列尚未喂入数据就误判结束。
 */
class AudioPlayer(
    private val callback: AudioPlayerCallback? = null
) {

    companion object {
        private const val TAG = "AudioPlayer"
        private const val SAMPLE_RATE = 16000
        // 20ms 一帧：16000Hz * 0.02s * 2字节 = 640 字节
        private const val FRAME_BYTES = 640
    }

    interface AudioPlayerCallback {
        fun onPlayStart()
        fun onPlayComplete()
        fun onViseme(visemeIndex: Int)
    }

    private var audioTrack: AudioTrack? = null
    @Volatile private var isPlaying = false
    @Volatile private var endOfStream = false
    private val audioQueue = ConcurrentLinkedQueue<ByteArray>()
    private var playThread: Thread? = null

    fun start() {
        if (isPlaying) return

        val bufferSize = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    // 使用语音通话路由：与采集端 VOICE_COMMUNICATION 同路径，
                    // 系统 AEC 才能拿到播放流作为参考信号，抵消扬声器回声，避免自我打断
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack?.play()
        isPlaying = true
        endOfStream = false
        callback?.onPlayStart()

        // 启用口型同步
        LipSyncManager.getInstance().enable()
        try {
            val mgr = LAppLive2DManager.getInstance()
            mgr.setLipSyncEnabled(true)
            Log.i(TAG, "LipSync enabled, models=${mgr.models.size}")
        } catch (e: Exception) {
            Log.e(TAG, "setLipSyncEnabled failed: ${e.message}")
        }

        playThread = Thread {
            var hasPlayedData = false
            while (isPlaying) {
                val chunk = audioQueue.poll()
                if (chunk != null) {
                    // 按 20ms 小帧逐帧播放，每帧更新口型音量，
                    // 使嘴型颗粒度跟随声音节奏（MODE_STREAM 下 write 阻塞与播放同步）
                    var offset = 0
                    while (offset < chunk.size && isPlaying) {
                        val frameLen = minOf(FRAME_BYTES, chunk.size - offset)
                        // 写入前更新该帧音量驱动口型
                        val vol = calculateVolume(chunk, offset, frameLen)
                        LipSyncManager.getInstance().setVolume(vol)
                        audioTrack?.write(chunk, offset, frameLen)
                        offset += frameLen
                    }
                    hasPlayedData = true
                } else {
                    // 队列空：只有在收到流结束信号后才退出
                    if (endOfStream) {
                        break
                    }
                    // 否则等待更多音频数据到达
                    try {
                        Thread.sleep(20)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
            isPlaying = false
            // 关闭口型同步
            LipSyncManager.getInstance().disable()
            try {
                LAppLive2DManager.getInstance().setLipSyncEnabled(false)
            } catch (_: Exception) {}
            try {
                // 等待 AudioTrack 缓冲区数据播放完毕
                if (hasPlayedData) {
                    audioTrack?.stop()
                }
            } catch (_: Exception) {}
            audioTrack?.release()
            audioTrack = null
            callback?.onPlayComplete()
            Log.i(TAG, "Audio playback completed")
        }.also { it.start() }

        Log.i(TAG, "Audio player started")
    }

    /**
     * 计算 PCM 16bit 单声道音频帧的归一化 RMS 音量（0-1）
     * @param pcm 音频数据
     * @param offset 起始字节偏移
     * @param length 帧长度（字节）
     */
    private fun calculateVolume(pcm: ByteArray, offset: Int, length: Int): Float {
        if (length < 2) return 0f
        var sum = 0.0
        val sampleCount = length / 2
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            // 小端 16bit
            val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val s = sample.toShort().toInt()
            sum += (s * s).toDouble()
            i += 2
        }
        val rms = kotlin.math.sqrt(sum / sampleCount)
        // 32768 满量程归一化
        return (rms / 32768.0).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 喂入音频分片
     */
    fun feedAudio(pcm: ByteArray) {
        if (pcm.isNotEmpty()) {
            audioQueue.add(pcm)
        }
    }

    /**
     * 标记音频流结束，队列播放完毕后自动停止
     */
    fun endOfStream() {
        endOfStream = true
        Log.i(TAG, "End of stream marked")
    }

    fun stop() {
        isPlaying = false
        endOfStream = true
        audioQueue.clear()
        try {
            playThread?.join(500)
        } catch (_: Exception) {}
        playThread = null
        Log.i(TAG, "Audio player stopped")
    }

    fun isPlaying(): Boolean = isPlaying
}
