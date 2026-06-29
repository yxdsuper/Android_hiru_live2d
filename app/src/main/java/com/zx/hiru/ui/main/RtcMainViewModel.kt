package com.zx.hiru.ui.main

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zx.hiru.data.local.JwtManager
import com.zx.hiru.domain.model.ChatState
import com.zx.hiru.domain.usecase.ConfigUseCase
import com.zx.hiru.domain.usecase.MotionUseCase
import com.zx.hiru.rtc.LocalVad
import com.zx.hiru.rtc.RingAudioBuffer
import com.zx.hiru.rtc.RtcManager
import com.zx.hiru.rtc.SileroVad
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * RTC 架构主 ViewModel（LiveKit 版）
 *
 * 设计原则：
 * - 状态单一数据源：isSpeaking/isListening 等全部来自 _uiState
 * - 双 VAD 智能仲裁：Silero 高置信度优先，低置信度区间 LocalVad 辅助确认
 * - 防抖保护：150ms 确认，配合 6 帧连续人声阈值，过滤瞬时脉冲同时保持低延迟
 * - 性能隔离：音频回调线程零分配，Silero 推理 + 环形缓冲区在后台线程
 * - 协程生命周期：events collect / VAD 回调用 Job 管控，断开时主动 cancel
 */
class RtcMainViewModel(
    application: Application,
    private val configUseCase: ConfigUseCase,
    private val motionUseCase: MotionUseCase
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "RtcMainViewModel"

        // 环形缓冲区容量（约 1.5 秒音频，16k mono 16bit）
        private const val SILERO_BUFFER_CAPACITY = 30720
        // Silero 推理帧大小（512 采样 = 1024 字节）
        private const val SILERO_FRAME_BYTES = 1024

        // 连续人声确认帧数（4帧 ≈ 128ms，平衡响应速度与抗脉冲）
        private const val SILERO_MIN_SPEECH_FRAMES = 4
        // 静音判定帧数（12帧 ≈ 384ms，轻微停顿不结束语音）
        private const val SILERO_SILENCE_FRAMES = 12

        // 防抖延迟（100ms，配合帧数阈值，总延迟 228ms < PreRoll 500ms）
        private const val SPEECH_START_DEBOUNCE_MS = 100L

        // Silero 概率阈值
        private const val SILERO_PROB_HIGH = 0.7f      // 高置信人声
        private const val SILERO_PROB_MODEL_FAIL = 0.01f // 模型失效
    }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _chatState = MutableStateFlow<ChatState>(ChatState.Idle)
    val chatState: StateFlow<ChatState> = _chatState.asStateFlow()

    private val _micVolume = MutableStateFlow(0f)
    val micVolume: StateFlow<Float> = _micVolume.asStateFlow()

    // ===== RTC 核心组件 =====
    private val rtcManager = RtcManager(application.applicationContext)

    // localVad：能量+ZCR，与 Silero 协同（不再被 sileroActive 硬屏蔽）
    private val localVad = LocalVad(object : LocalVad.VadCallback {
        override fun onSpeechStart() {
            onLocalVadSpeechStart()
        }
        override fun onSpeechEnd() {
            onLocalVadSpeechEnd()
        }
        override fun onVolume(volume: Float) {
            _micVolume.value = volume
        }
    })

    // Silero VAD：神经网络旁路
    private val sileroVad = SileroVad(application.applicationContext)

    // ===== 生产者-消费者：音频帧通道 =====
    private var audioFrameChannel = Channel<ByteArray>(capacity = 50)

    // ===== VAD 仲裁状态（跨线程访问，必须 @Volatile 保证可见性） =====
    @Volatile private var isVadSpeaking = false        // 最终判定的人声状态
    @Volatile private var isSpeechStartSent = false    // 已发送 speechStart（防抖后）
    @Volatile private var sileroActive = false         // Silero 在做有效推理（非模型失效）
    @Volatile private var localVadTriggered = false    // localVad 当前是否检测到人声

    // Silero 状态（后台线程）
    private val ringBuffer = RingAudioBuffer(SILERO_BUFFER_CAPACITY)
    private val frameBuf = ByteArray(SILERO_FRAME_BYTES)  // 预分配，避免每帧 new
    private var sileroSpeechFrames = 0
    private var sileroSilenceFrames = 0
    private val floatCache = FloatArray(SileroVad.WINDOW_SIZE)

    // ===== 协程 Job 管控 =====
    private var eventsJob: Job? = null
    private var vadDebounceJob: Job? = null
    private var vadProcessorJob: Job? = null

    private var isConnected = false

    init {
        viewModelScope.launch {
            val hasConfig = checkAndLoadConfig()
            if (!hasConfig) {
                _uiState.update { it.copy(needsConfig = true) }
            }
        }
    }

    // ==================== 公共 API ====================

    fun startListening() {
        if (isConnected) {
            Log.i(TAG, "startListening skipped: already connected")
            return
        }
        viewModelScope.launch {
            if (!checkAndLoadConfig()) {
                _uiState.update { it.copy(needsConfig = true) }
                return@launch
            }
            connectRtc()
        }
    }

    fun onConfigUpdated() {
        viewModelScope.launch {
            disconnectRtc()
            if (!checkAndLoadConfig()) {
                _uiState.update { it.copy(needsConfig = true) }
                return@launch
            }
            _uiState.update { it.copy(needsConfig = false) }
            connectRtc()
        }
    }

    fun interrupt() {
        viewModelScope.launch {
            rtcManager.sendInterrupt()
            _uiState.update { it.copy(isSpeaking = false, isProcessing = false, isListening = true) }
            motionUseCase.stopThinkingMotion()
            motionUseCase.startIdleMotion()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    // ==================== 连接管理 ====================

    private suspend fun connectRtc() {
        try {
            val (livekitUrl, token) = fetchLiveKitToken()
            Log.i(TAG, "RTC token fetched, url=$livekitUrl")

            rtcManager.connect(livekitUrl, token)

            eventsJob = viewModelScope.launch {
                rtcManager.events.collect { event ->
                    when (event) {
                        is RtcManager.RtcEvent.EmotionReceived -> {
                            motionUseCase.playEmotionMotion(event.emotion)
                        }
                        is RtcManager.RtcEvent.ReplyChunk -> {
                            _uiState.update { it.copy(subtitleText = it.subtitleText + event.text) }
                        }
                        is RtcManager.RtcEvent.TtsStarted -> {
                            _uiState.update { it.copy(isSpeaking = true, isProcessing = false) }
                            motionUseCase.stopThinkingMotion()
                        }
                        is RtcManager.RtcEvent.TtsCompleted,
                        is RtcManager.RtcEvent.Idle -> {
                            _chatState.value = ChatState.Idle
                            _uiState.update {
                                it.copy(isSpeaking = false, isProcessing = false, isListening = true)
                            }
                            motionUseCase.stopThinkingMotion()
                            motionUseCase.startIdleMotion()
                        }
                        else -> { /* ignore */ }
                    }
                }
            }

            startVadProcessor()

            rtcManager.startVadProcessing(object : RtcManager.VadCallback {
                override fun onAudioFrame(pcmData: ByteArray) {
                    onAudioFrameProducer(pcmData)
                }
            })

            isConnected = true
            _uiState.update { it.copy(isListening = true) }
            Log.i(TAG, "RTC connected and VAD started")

        } catch (e: Exception) {
            Log.e(TAG, "RTC connect failed", e)
            isConnected = false
            _uiState.update { it.copy(error = "RTC连接失败: ${e.message}") }
        }
    }

    private suspend fun disconnectRtc() {
        eventsJob?.cancel()
        eventsJob = null
        vadDebounceJob?.cancel()
        vadDebounceJob = null
        vadProcessorJob?.cancel()
        vadProcessorJob = null
        audioFrameChannel.close()
        rtcManager.disconnect()
        isConnected = false
        resetVadState()
        audioFrameChannel = Channel(capacity = 50)
    }

    // ==================== 生产者：音频回调线程（零分配） ====================

    private fun onAudioFrameProducer(pcmData: ByteArray) {
        // localVad 已禁用（纯能量法无法区分人声和敲桌子，导致误打断）
        // VAD 完全由 Silero 神经网络负责
        // localVad.feed(pcmData)
        _micVolume.value = 0f  // 音量条暂不更新

        // 非阻塞发送，满了丢弃，绝不阻塞音频线程
        audioFrameChannel.trySend(pcmData)
    }

    // ==================== 消费者：后台线程 Silero 推理 ====================

    private fun startVadProcessor() {
        vadProcessorJob = viewModelScope.launch(Dispatchers.Default) {
            for (pcmData in audioFrameChannel) {
                try {
                    processAudioFrameLogic(pcmData)
                } catch (e: Exception) {
                    Log.e(TAG, "VAD processing error", e)
                }
            }
        }
    }

    /**
     * Silero 处理：环形缓冲区写入 + 推理 + 状态机，全部后台线程，零 ByteArray 拼接。
     */
    private fun processAudioFrameLogic(pcmData: ByteArray) {
        if (!sileroVad.isAvailable) return

        // 写入环形缓冲区（无内存分配）
        ringBuffer.write(pcmData)

        while (ringBuffer.availableBytes() >= SILERO_FRAME_BYTES) {
            ringBuffer.read(frameBuf, 0, SILERO_FRAME_BYTES)

            val prob = sileroVad.predict(pcm16ToFloat(frameBuf))

            when {
                prob >= SILERO_PROB_HIGH -> {
                    sileroSpeechFrames++
                    sileroSilenceFrames = 0
                    sileroActive = true
                    if (!isVadSpeaking && sileroSpeechFrames >= SILERO_MIN_SPEECH_FRAMES) {
                        isVadSpeaking = true
                        onSileroSpeechStart()
                    }
                }
                prob < SILERO_PROB_MODEL_FAIL -> {
                    // 模型失效：只在首次发现时重置状态，后续帧不干预 localVad
                    if (sileroActive) {
                        sileroActive = false
                        sileroSpeechFrames = 0
                        if (isVadSpeaking) {
                            isVadSpeaking = false
                            onVadSpeechEndInternal()
                        }
                    }
                    // sileroActive 已为 false 时，完全交给 localVad，不再碰 isVadSpeaking
                }
                else -> {
                    // 0.01~0.7：模型正常但置信不足（小声/远场）
                    // 保持 sileroActive=true，但不自动触发 speechStart
                    // localVad 在此区间可以辅助触发（见 onLocalVadSpeechStart）
                    sileroActive = true
                    sileroSilenceFrames++
                    if (isVadSpeaking && sileroSilenceFrames >= SILERO_SILENCE_FRAMES) {
                        isVadSpeaking = false
                        sileroSpeechFrames = 0
                        onVadSpeechEndInternal()
                    } else if (!isVadSpeaking) {
                        sileroSpeechFrames = 0
                    }
                }
            }
        }
    }

    /** PCM16 → FloatArray，写入复用缓存 */
    private fun pcm16ToFloat(pcm: ByteArray): FloatArray {
        val n = pcm.size / 2
        for (i in 0 until n) {
            val s = ((pcm[i * 2 + 1].toInt() shl 8) or (pcm[i * 2].toInt() and 0xFF)).toShort().toInt()
            floatCache[i] = s / 32768f
        }
        return floatCache
    }

    // ==================== 双 VAD 智能仲裁 ====================

    /**
     * Silero 高置信度触发 speechStart（后台线程调用）。
     */
    private fun onSileroSpeechStart() {
        onVadSpeechStartInternal()
    }

    /**
     * LocalVad 触发 speechStart（音频线程调用）。
     * 智能仲裁：
     * - Silero 模型不可用或失效（sileroActive=false）：localVad 完全接管
     * - Silero 正常工作（sileroActive=true）：localVad 不干预，由 Silero 决策
     *   （Silero 能区分人声和敲桌子，localVad 纯能量法会误触发）
     */
    private fun onLocalVadSpeechStart() {
        localVadTriggered = true
        if (isVadSpeaking) return  // 已在说话中，不重复触发

        // Silero 正常工作时，localVad 不干预（Silero 更准，能过滤敲桌子）
        if (sileroActive && sileroVad.isAvailable) return

        // 仅 Silero 不可用或失效时，localVad 接管
        isVadSpeaking = true
        onVadSpeechStartInternal()
    }

    private fun onLocalVadSpeechEnd() {
        localVadTriggered = false
        // localVad 结束不直接触发全局结束，由 Silero 静音判定为准
        // 仅在 Silero 失效时 localVad 主导结束
        if (!sileroActive && isVadSpeaking) {
            isVadSpeaking = false
            onVadSpeechEndInternal()
        }
    }

    // ==================== VAD 事件（含防抖） ====================

    private fun onVadSpeechStartInternal() {
        if (isSpeechStartSent) return

        vadDebounceJob?.cancel()
        vadDebounceJob = viewModelScope.launch {
            delay(SPEECH_START_DEBOUNCE_MS)
            if (isVadSpeaking && !isSpeechStartSent) {
                isSpeechStartSent = true
                executeSpeechStart()
            }
        }
    }

    private fun onVadSpeechEndInternal() {
        vadDebounceJob?.cancel()
        vadDebounceJob = null

        if (!isSpeechStartSent) {
            // 防抖期内结束，瞬时脉冲，丢弃
            return
        }

        isSpeechStartSent = false

        viewModelScope.launch {
            rtcManager.sendAudioEnd()
            _uiState.update { it.copy(isListening = false, isProcessing = true) }
        }
    }

    private fun executeSpeechStart() {
        viewModelScope.launch {
            _uiState.update { it.copy(subtitleText = "") }
            if (_uiState.value.isSpeaking) {
                Log.i(TAG, "Barge-in: interrupting playback")
                rtcManager.sendInterrupt()
                _uiState.update { it.copy(isSpeaking = false) }
            }
            rtcManager.sendAudioStart()
            _chatState.value = ChatState.Thinking
            motionUseCase.startThinkingMotion()
            _uiState.update { it.copy(isListening = true) }
        }
    }

    private fun resetVadState() {
        isVadSpeaking = false
        isSpeechStartSent = false
        sileroActive = false
        localVadTriggered = false
        ringBuffer.clear()
        sileroSpeechFrames = 0
        sileroSilenceFrames = 0
        localVad.reset()
    }

    // ==================== 工具方法 ====================

    private fun checkAndLoadConfig(): Boolean {
        val has = configUseCase.isConfigComplete()
        if (has) configUseCase.loadConfig()
        return has
    }

    private suspend fun fetchLiveKitToken(): Pair<String, String> {
        val authToken = JwtManager.getToken()
        if (authToken.isBlank()) throw IllegalStateException("未登录，无法获取 RTC Token")
        val userId = JwtManager.getClaims()?.userId?.ifBlank { "anonymous" } ?: "anonymous"
        return withContext(Dispatchers.IO) {
            com.zx.hiru.data.api.BackendApi.getRtcToken(authToken, "hiru-room-$userId")
        }
    }

    override fun onCleared() {
        super.onCleared()
        viewModelScope.launch {
            disconnectRtc()
            sileroVad.close()
        }
        rtcManager.release()
        Log.i(TAG, "RtcMainViewModel cleared")
    }
}
