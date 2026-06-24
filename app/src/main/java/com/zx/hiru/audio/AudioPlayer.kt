package com.zx.hiru.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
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
                    .setUsage(AudioAttributes.USAGE_MEDIA)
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

        playThread = Thread {
            var hasPlayedData = false
            while (isPlaying) {
                val chunk = audioQueue.poll()
                if (chunk != null) {
                    audioTrack?.write(chunk, 0, chunk.size)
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
