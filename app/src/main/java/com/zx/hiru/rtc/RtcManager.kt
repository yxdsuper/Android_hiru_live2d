package com.zx.hiru.rtc

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.util.Log
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.AudioOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.Track
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * LiveKit RTC 连接管理器
 * - 连接房间、发布/订阅音频 Track
 * - DataChannel 收发：表情标签、打断信令、状态同步
 * - 本地 VAD 检测 + 打断处理
 */
class RtcManager(private val context: Context) {

    companion object {
        private const val TAG = "RtcManager"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        val BUFFER_SIZE: Int = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
    }

    // 预分配重采样缓冲区（避免音频回调线程 GC 抖动）
    // 兼容 20ms @ 48kHz 立体声的大帧数据（约 1920 samples），2048 留有余量
    private val resampleSrc = ShortArray(2048)
    private val resampleDst = ShortArray(640)   // 20ms @ 16k = 320 samples，640 是安全的
    private val resampleOut = ByteArray(1280)   // 640 samples * 2 bytes

    /**
     * 高性能重采样：零内存分配，支持立体声混音 + 降采样平均（抗混叠）。
     * 输入：任意采样率 16bit PCM ByteArray（小端）
     * 输出：16kHz 单声道 16bit PCM ByteArray（小端），复用预分配数组
     */
    private fun downsampleTo16kFast(data: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val sampleCount = data.size / 2
        // 防御性：帧数据异常大或空时丢弃，防止 crash
        if (sampleCount == 0 || sampleCount > resampleSrc.size) {
            Log.w(TAG, "Audio frame too large or empty: $sampleCount samples")
            return ByteArray(0)
        }

        // 1. ByteArray → ShortArray（小端），写入预分配缓冲
        for (i in 0 until sampleCount) {
            resampleSrc[i] = ((data[i * 2 + 1].toInt() shl 8) or (data[i * 2].toInt() and 0xFF)).toShort()
        }

        val step = sampleRate / SAMPLE_RATE  // e.g. 48000/16000 = 3
        if (step <= 1 && channels == 1) {
            // 已经是 16k mono，直接转
            val outLen = sampleCount
            for (i in 0 until outLen) {
                val s = resampleSrc[i]
                resampleOut[i * 2] = (s.toInt() and 0xFF).toByte()
                resampleOut[i * 2 + 1] = (s.toInt() shr 8 and 0xFF).toByte()
            }
            return resampleOut.copyOfRange(0, outLen * 2)
        }

        // 2. 降采样 + 立体声混音（取 step 个采样的平均值，低通滤波抗混叠）
        var outIdx = 0
        var srcIdx = 0
        val maxOut = resampleDst.size
        while (srcIdx + step * channels <= sampleCount && outIdx < maxOut) {
            var sum = 0
            for (k in 0 until step) {
                val base = srcIdx + k * channels
                val s = if (channels == 2 && base + 1 < sampleCount) {
                    (resampleSrc[base].toInt() + resampleSrc[base + 1].toInt()) / 2
                } else {
                    resampleSrc[base].toInt()
                }
                sum += s
            }
            resampleDst[outIdx++] = (sum / step).toShort()
            srcIdx += step * channels
        }

        // 3. ShortArray → ByteArray（小端），写入预分配输出
        for (i in 0 until outIdx) {
            val s = resampleDst[i]
            resampleOut[i * 2] = (s.toInt() and 0xFF).toByte()
            resampleOut[i * 2 + 1] = (s.toInt() shr 8 and 0xFF).toByte()
        }
        // copyOfRange 是唯一分配，下游 Channel 消费后即回收
        return resampleOut.copyOfRange(0, outIdx * 2)
    }

    private var room: Room? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 状态流
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    // 事件流（供 ViewModel 消费）
    private val _events = MutableSharedFlow<RtcEvent>()
    val events: SharedFlow<RtcEvent> = _events.asSharedFlow()

    // 本地 VAD 回调：接收 WebRTC APM（AEC/NS/AGC）处理后的麦克风 PCM
    // 这是关键——VAD 用的是消过回声的干净音频，播放 TTS 时不会被回声误触发打断
    private var vadCallback: VadCallback? = null
    @Volatile private var isRecording = false

    /**
     * 设置本地 VAD 回调（必须在 connect 之前调用）
     */
    fun setVadCallback(callback: VadCallback) {
        this.vadCallback = callback
    }

    /**
     * 连接 LiveKit 房间
     * @param url LiveKit 服务器地址
     * @param token 访问令牌（由服务端生成）
     */
    suspend fun connect(url: String, token: String) {
        try {
            _connectionState.value = ConnectionState.Connecting

            // 通过 LiveKitOverrides 注入麦克风采样回调：
            // setSamplesReadyCallback 给出的是 WebRTC APM 处理后（AEC/NS/AGC）的 PCM，
            // 直接喂给本地 VAD，实现"豆包式"低延迟且无回声误触发的打断。
            // 注意：LiveKit 默认录音采样率 48kHz，VAD/Silero 期望 16kHz，需重采样。
            val overrides = LiveKitOverrides(
                audioOptions = AudioOptions(
                    javaAudioDeviceModuleCustomizer = { builder ->
                        builder.setSamplesReadyCallback { audioSamples ->
                            if (isRecording && vadCallback != null) {
                                val pcm16k = downsampleTo16kFast(
                                    audioSamples.data,
                                    audioSamples.sampleRate,
                                    audioSamples.channelCount
                                )
                                if (pcm16k.isNotEmpty()) {
                                    vadCallback!!.onAudioFrame(pcm16k)
                                }
                            }
                        }
                    }
                )
            )

            room = LiveKit.create(context, overrides = overrides)

            // 连接房间
            room?.connect(url, token)

            // 发布本地 mic（开启 AEC + 降噪）
            publishMicrophone()

            // 监听房间事件
            observeRoomEvents()

            _connectionState.value = ConnectionState.Connected
            Log.i(TAG, "RTC connected to room")

        } catch (e: Exception) {
            Log.e(TAG, "RTC connect failed", e)
            _connectionState.value = ConnectionState.Error(e.message ?: "unknown")
        }
    }

    /**
     * 发布麦克风音频 Track。
     * LiveKit 默认启用 WebRTC APM（AEC/NS/AGC），以远程播放轨为参考做回声消除。
     */
    private suspend fun publishMicrophone() {
        Log.i(TAG, "publishMicrophone: calling setMicrophoneEnabled(true)")
        room?.localParticipant?.setMicrophoneEnabled(true)
        Log.i(TAG, "Microphone published with AEC/NS/AGC")
    }

    /**
     * 监听房间事件：Track 订阅、DataChannel 接收、连接状态变化
     */
    private fun observeRoomEvents() {
        val currentRoom = room ?: return
        scope.launch {
            currentRoom.events.collect { event ->
                when (event) {
                    is RoomEvent.TrackSubscribed -> {
                        if (event.track.kind == Track.Kind.AUDIO) {
                            Log.i(TAG, "Remote audio track subscribed")
                            // TTS 音频轨道，交给 AudioTrack 播放
                            handleRemoteAudio(event.track)
                        }
                    }
                    is RoomEvent.DataReceived -> {
                        // DataChannel 接收消息
                        val data = event.data
                        handleDataPacket(data)
                    }
                    is RoomEvent.Disconnected -> {
                        _connectionState.value = ConnectionState.Disconnected
                        Log.i(TAG, "RTC disconnected")
                    }
                    else -> { /* ignore */ }
                }
            }
        }
    }

    /**
     * 处理远程音频 Track：驱动 AudioTrack 播放 + 唇形同步
     */
    private fun handleRemoteAudio(track: Track) {
        // LiveKit SDK 会自动把远程音频送到系统音频输出
        // 这里只需要通知 UI 层开始播放（驱动唇形动画）
        scope.launch {
            _events.emit(RtcEvent.TtsStarted)
        }
    }

    /**
     * 处理 DataChannel 数据包
     */
    private fun handleDataPacket(data: ByteArray) {
        try {
            val json = String(data, Charsets.UTF_8)
            val msg = org.json.JSONObject(json)
            val type = msg.optString("type", "")

            when (type) {
                "emotion" -> {
                    val emotion = msg.optString("emotion", "happy")
                    scope.launch { _events.emit(RtcEvent.EmotionReceived(emotion)) }
                }
                "reply_chunk" -> {
                    val text = msg.optString("text", "")
                    scope.launch { _events.emit(RtcEvent.ReplyChunk(text)) }
                }
                "reply_done" -> {
                    scope.launch { _events.emit(RtcEvent.TtsCompleted) }
                }
                "idle" -> {
                    scope.launch { _events.emit(RtcEvent.Idle) }
                }
                else -> Log.d(TAG, "Unknown data packet type: $type")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse data packet", e)
        }
    }

    /**
     * 发送打断信令（本地 VAD 检测到用户说话时调用）
     */
    suspend fun sendInterrupt() {
        val payload = """{"type":"interrupt"}""".toByteArray()
        room?.localParticipant?.publishData(payload)
        Log.i(TAG, "Interrupt signal sent")
    }

    /**
     * 发送音频开始信令（VAD 检测到语音起始）
     */
    suspend fun sendAudioStart() {
        val payload = """{"type":"audio_start"}""".toByteArray()
        room?.localParticipant?.publishData(payload)
    }

    /**
     * 发送音频结束信令（VAD 检测到语音结束）
     */
    suspend fun sendAudioEnd() {
        val payload = """{"type":"audio_end"}""".toByteArray()
        room?.localParticipant?.publishData(payload)
    }

    /**
     * 断开连接并释放资源（suspend，调用方可等待完成后再重连）
     */
    suspend fun disconnect() {
        // 先通知后端离开房间
        try {
            val payload = """{"type":"leave"}""".toByteArray()
            room?.localParticipant?.publishData(payload)
            Log.i(TAG, "Leave signal sent")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to send leave signal", e)
        }

        stopVadProcessing()
        room?.disconnect()
        room = null
        _connectionState.value = ConnectionState.Disconnected
        Log.i(TAG, "RTC disconnected and released")
    }

    /**
     * 释放所有资源（Activity 销毁时调用）
     * RtcMainViewModel.onCleared 通过 disconnectRtc() 已调 disconnect()，
     * 这里只需 cancel scope 防止泄漏。
     */
    fun release() {
        scope.cancel()
    }

    // ============ 业务层 VAD 旁路处理（与 LiveKit 音频轨道完全独立） ============

    /**
     * 启动 VAD 旁路处理。
     * LiveKit 音频轨道在 publishMicrophone() 时已持续推送，不受此方法影响。
     * 本方法仅开启 setSamplesReadyCallback 到 Silero/能量 VAD 的旁路推理开关。
     */
    fun startVadProcessing(vadCallback: VadCallback) {
        this.vadCallback = vadCallback
        isRecording = true
        Log.i(TAG, "VAD processing started (using AEC-processed audio)")
    }

    fun stopVadProcessing() {
        isRecording = false
        Log.i(TAG, "VAD processing stopped")
    }

    // ============ 状态定义 ============

    sealed class ConnectionState {
        object Disconnected : ConnectionState()
        object Connecting : ConnectionState()
        object Connected : ConnectionState()
        data class Error(val message: String) : ConnectionState()
    }

    sealed class RtcEvent {
        data class EmotionReceived(val emotion: String) : RtcEvent()
        data class ReplyChunk(val text: String) : RtcEvent()
        object TtsStarted : RtcEvent()
        object TtsCompleted : RtcEvent()
        object Idle : RtcEvent()
    }

    interface VadCallback {
        fun onAudioFrame(pcmData: ByteArray)
    }
}
