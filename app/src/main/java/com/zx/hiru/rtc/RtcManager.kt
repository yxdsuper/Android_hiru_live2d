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

        /**
         * 将任意采样率/声道的 16bit PCM 重采样为 16kHz 单声道。
         * 用 ByteBuffer（小端）读取，支持 48k→16k、立体声→单声道。
         */
        fun downsampleTo16k(data: ByteArray, sampleRate: Int, channels: Int): ByteArray {
            if (data.size < 4) return ByteArray(0)
            val byteBuf = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val shortBuf = byteBuf.asShortBuffer()
            val totalSamples = shortBuf.remaining()
            val srcSamples = ShortArray(totalSamples)
            shortBuf.get(srcSamples)

            // 立体声→单声道
            val mono = if (channels == 2 && totalSamples >= 2) {
                ShortArray(totalSamples / 2) { j ->
                    ((srcSamples[j * 2].toInt() + srcSamples[j * 2 + 1].toInt()) / 2).toShort()
                }
            } else {
                srcSamples
            }

            // 降采样到 16k
            val factor = sampleRate / SAMPLE_RATE
            val output = if (factor > 1 && mono.size >= factor) {
                val outLen = mono.size / factor
                ShortArray(outLen) { j -> mono[j * factor] }
            } else {
                mono
            }

            // 转回 byte[]（小端）
            val out = java.nio.ByteBuffer.allocate(output.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            out.asShortBuffer().put(output)
            return out.array()
        }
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
    private var isRecording = false
    private var diagCounter = 0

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
                                // 诊断：检查原始数据是否有效（每 50 帧打一次）
                                if (diagCounter == 0) {
                                    val d = audioSamples.data
                                    var maxVal = 0
                                    var i = 0
                                    while (i < d.size - 1 && i < 100) {
                                        val s = ((d[i + 1].toInt() shl 8) or (d[i].toInt() and 0xFF)).toShort().toInt()
                                        if (kotlin.math.abs(s) > maxVal) maxVal = kotlin.math.abs(s)
                                        i += 2
                                    }
                                    Log.i(TAG, "raw audio: sr=${audioSamples.sampleRate} ch=${audioSamples.channelCount} len=${d.size} maxSample=$maxVal")
                                }

                                val pcm16k = downsampleTo16k(
                                    audioSamples.data,
                                    audioSamples.sampleRate,
                                    audioSamples.channelCount
                                )
                                // 诊断：检查降采样后数据（同一次 diagCounter==0 时打印）
                                if (diagCounter == 0 && pcm16k.isNotEmpty()) {
                                    var maxDs = 0
                                    var di = 0
                                    while (di < pcm16k.size - 1) {
                                        val s = ((pcm16k[di + 1].toInt() shl 8) or (pcm16k[di].toInt() and 0xFF)).toShort().toInt()
                                        if (kotlin.math.abs(s) > maxDs) maxDs = kotlin.math.abs(s)
                                        di += 2
                                    }
                                    Log.i(TAG, "downsampled: len=${pcm16k.size} maxSample=$maxDs")
                                }
                                diagCounter = (diagCounter + 1) % 50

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
     * 断开连接并释放资源
     */
    fun disconnect() {
        scope.launch {
            // 先通知后端离开房间
            try {
                val payload = """{"type":"leave"}""".toByteArray()
                room?.localParticipant?.publishData(payload)
                Log.i(TAG, "Leave signal sent")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to send leave signal", e)
            }

            stopLocalRecording()
            room?.disconnect()
            room = null
            _connectionState.value = ConnectionState.Disconnected
            Log.i(TAG, "RTC disconnected and released")
        }
    }

    /**
     * 释放所有资源（Activity 销毁时调用）
     */
    fun release() {
        disconnect()
        scope.cancel()
    }

    // ============ 本地 VAD（使用 AEC 处理后的音频） ============

    /**
     * 启动本地 VAD：开启采样开关。
     * 实际音频帧通过 LiveKitOverrides 的 setSamplesReadyCallback 推送（已 AEC/NS/AGC）。
     */
    fun startLocalRecording(vadCallback: VadCallback) {
        this.vadCallback = vadCallback
        isRecording = true
        Log.i(TAG, "Local VAD started (using AEC-processed audio)")
    }

    fun stopLocalRecording() {
        isRecording = false
        Log.i(TAG, "Local VAD stopped")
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
