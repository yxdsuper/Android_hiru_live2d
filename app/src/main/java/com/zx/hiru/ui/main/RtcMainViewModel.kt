package com.zx.hiru.ui.main

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zx.hiru.data.local.JwtManager
import com.zx.hiru.domain.model.ChatState
import com.zx.hiru.domain.usecase.ConfigUseCase
import com.zx.hiru.domain.usecase.MotionUseCase
import com.zx.hiru.rtc.EmotionParser
import com.zx.hiru.rtc.LocalVad
import com.zx.hiru.rtc.RtcManager
import com.zx.hiru.rtc.SileroVad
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
 * 彻底替换 WebSocket，所有通信走 LiveKit RTC 单链路
 */
class RtcMainViewModel(
    application: Application,
    private val configUseCase: ConfigUseCase,
    private val motionUseCase: MotionUseCase
) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "RtcMainViewModel"
        private const val LIVEKIT_URL = "ws://192.168.31.101:7880"
    }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _chatState = MutableStateFlow<ChatState>(ChatState.Idle)
    val chatState: StateFlow<ChatState> = _chatState.asStateFlow()

    private val _micVolume = MutableStateFlow(0f)
    val micVolume: StateFlow<Float> = _micVolume.asStateFlow()

    // RTC 核心组件
    private val rtcManager = RtcManager(application.applicationContext)
    // Silero 神经网络 VAD（区分人声/噪音，模型缺失时 LocalVad 自动回退能量法）
    private val sileroVad = SileroVad(application.applicationContext)
    private val localVad = LocalVad(object : LocalVad.VadCallback {
        override fun onSpeechStart() {
            onVadSpeechStart()
        }
        override fun onSpeechEnd() {
            onVadSpeechEnd()
        }
        override fun onVolume(volume: Float) {
            _micVolume.value = volume
        }
    }, sileroVad)
    private val emotionParser = EmotionParser(object : EmotionParser.EmotionCallback {
        override fun onEmotion(emotion: String) {
            onEmotionReceived(emotion)
        }
        override fun onText(text: String) {
            // 流式文本用于 TTS，这里不需要额外处理
        }
    })

    private var isRecording = false
    private var isSpeaking = false
    private var isConnected = false

    init {
        // 仅检查配置；实际连接在 startListening() 中（需录音权限就绪后）
        viewModelScope.launch {
            val hasConfig = checkAndLoadConfig()
            if (!hasConfig) {
                _uiState.update { it.copy(needsConfig = true) }
            }
        }
    }

    /**
     * 开始监听：权限就绪后调用，连接 RTC 并启动 VAD。
     * 重复调用安全（已连接则忽略）。
     */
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

    /**
     * 配置更新后重连（设置页保存后调用）
     */
    fun onConfigUpdated() {
        viewModelScope.launch {
            // 先断开旧连接
            rtcManager.disconnect()
            isConnected = false
            isRecording = false
            // 重新加载配置并连接
            if (!checkAndLoadConfig()) {
                _uiState.update { it.copy(needsConfig = true) }
                return@launch
            }
            _uiState.update { it.copy(needsConfig = false) }
            connectRtc()
        }
    }

    /**
     * 连接 LiveKit RTC
     * 流程：先连后端 HTTP 获取 Token → 再连 LiveKit 房间
     */
    private fun connectRtc() {
        viewModelScope.launch {
            try {
                // Step 1: 从后端获取 LiveKit Token 和地址
                val (livekitUrl, token) = fetchLiveKitToken()
                Log.i(TAG, "RTC token fetched, url=$livekitUrl")

                // Step 2: 连接 LiveKit 房间
                rtcManager.connect(livekitUrl, token)

                // Step 3: 监听 RTC 事件
                observeRtcEvents()

                // Step 4: 开始本地 VAD 采集（用于打断检测）
                startVadRecording()

                isConnected = true
                _uiState.update { it.copy(isListening = true) }
                Log.i(TAG, "RTC connected and VAD started")

            } catch (e: Exception) {
                Log.e(TAG, "RTC connect failed", e)
                isConnected = false
                _uiState.update { it.copy(error = "RTC连接失败: ${e.message}") }
            }
        }
    }

    /**
     * 监听 RTC 事件流
     */
    private fun observeRtcEvents() {
        viewModelScope.launch {
            rtcManager.events.collect { event ->
                when (event) {
                    is RtcManager.RtcEvent.EmotionReceived -> {
                        motionUseCase.playEmotionMotion(event.emotion)
                    }
                    is RtcManager.RtcEvent.TtsStarted -> {
                        isSpeaking = true
                        _uiState.update { it.copy(isSpeaking = true, isProcessing = false) }
                        motionUseCase.stopThinkingMotion()
                    }
                    is RtcManager.RtcEvent.TtsCompleted,
                    is RtcManager.RtcEvent.Idle -> {
                        isSpeaking = false
                        _chatState.value = ChatState.Idle
                        _uiState.update { it.copy(isSpeaking = false, isProcessing = false, isListening = true) }
                        motionUseCase.stopThinkingMotion()
                        motionUseCase.startIdleMotion()
                    }
                    else -> { /* ignore */ }
                }
            }
        }
    }

    /**
     * VAD 检测到语音起始
     */
    private fun onVadSpeechStart() {
        viewModelScope.launch {
            // 如果正在播放，发送打断信令
            if (isSpeaking) {
                Log.i(TAG, "Barge-in: interrupting playback")
                rtcManager.sendInterrupt()
                isSpeaking = false
                _uiState.update { it.copy(isSpeaking = false) }
            }
            rtcManager.sendAudioStart()
            _chatState.value = ChatState.Thinking
            motionUseCase.startThinkingMotion()
            _uiState.update { it.copy(isListening = true) }
        }
    }

    /**
     * VAD 检测到语音结束
     */
    private fun onVadSpeechEnd() {
        viewModelScope.launch {
            rtcManager.sendAudioEnd()
            _uiState.update { it.copy(isListening = false, isProcessing = true) }
        }
    }

    /**
     * 收到情绪标签
     */
    private fun onEmotionReceived(emotion: String) {
        viewModelScope.launch {
            motionUseCase.playEmotionMotion(emotion)
        }
    }

    /**
     * 启动本地 VAD 录音（用于打断检测）
     */
    private fun startVadRecording() {
        if (isRecording) return
        isRecording = true
        rtcManager.startLocalRecording(object : RtcManager.VadCallback {
            override fun onAudioFrame(pcmData: ByteArray) {
                localVad.feed(pcmData)
            }
        })
    }

    /**
     * 用户点击停止按钮
     */
    fun interrupt() {
        viewModelScope.launch {
            rtcManager.sendInterrupt()
            isSpeaking = false
            _uiState.update { it.copy(isSpeaking = false, isProcessing = false, isListening = true) }
            motionUseCase.stopThinkingMotion()
            motionUseCase.startIdleMotion()
        }
    }

    /**
     * 清除错误提示
     */
    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    /**
     * 检查并加载配置
     */
    private fun checkAndLoadConfig(): Boolean {
        val has = configUseCase.isConfigComplete()
        if (has) {
            configUseCase.loadConfig()
        }
        return has
    }

    /**
     * 从后端获取 LiveKit 连接 Token
     */
    private suspend fun fetchLiveKitToken(): Pair<String, String> {
        val authToken = JwtManager.getToken()
        if (authToken.isBlank()) throw IllegalStateException("未登录，无法获取 RTC Token")
        val userId = JwtManager.getClaims()?.userId?.ifBlank { "anonymous" } ?: "anonymous"
        // 网络请求切到 IO 线程，避免 NetworkOnMainThreadException
        return withContext(Dispatchers.IO) {
            com.zx.hiru.data.api.BackendApi.getRtcToken(authToken, "hiru-room-$userId")
        }
    }

    override fun onCleared() {
        super.onCleared()
        rtcManager.release()
        localVad.reset()
        sileroVad.close()
        Log.i(TAG, "RtcMainViewModel cleared")
    }
}
