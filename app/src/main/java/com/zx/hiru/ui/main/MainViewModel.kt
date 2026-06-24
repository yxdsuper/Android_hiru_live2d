package com.zx.hiru.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zx.hiru.audio.AudioCapturer
import com.zx.hiru.audio.AudioPlayer
import com.zx.hiru.data.local.JwtManager
import com.zx.hiru.data.ws.WsClient
import com.zx.hiru.domain.model.ChatState
import com.zx.hiru.domain.usecase.BleInteractionUseCase
import com.zx.hiru.domain.usecase.ConfigUseCase
import com.zx.hiru.domain.usecase.MotionUseCase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 主页 ViewModel（WS 驱动版）
 *
 * 流程：连接 WS → 采集音频上行 → 收到 reply → 播放 TTS → 恢复采集
 * P2 阶段将增加 KWS 唤醒、打断、计时器
 */
class MainViewModel(
    private val configUseCase: ConfigUseCase,
    private val motionUseCase: MotionUseCase,
    private val bleInteractionUseCase: BleInteractionUseCase
) : ViewModel() {

    companion object {
        private const val TAG = "MainViewModel"
        // 后端地址（与 BackendApi 一致）
        private const val WS_BASE_URL = "http://192.168.31.101:8222"
    }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _chatState = MutableStateFlow<ChatState>(ChatState.Idle)
    val chatState: StateFlow<ChatState> = _chatState.asStateFlow()

    private var wsClient: WsClient? = null
    private var audioCapturer: AudioCapturer? = null
    private var audioPlayer: AudioPlayer? = null

    init {
        checkConfigAndStart()
    }

    private fun checkConfigAndStart() {
        // WS 架构下配置在后端，本地只需 JWT 有效
        val hasToken = JwtManager.isTokenValid()
        _uiState.update { it.copy(needsConfig = !hasToken) }
    }

    /**
     * 连接 WebSocket 并开始监听
     */
    fun startListening() {
        val state = _uiState.value
        if (state.isListening || state.isProcessing || state.isSpeaking || state.needsConfig) return

        if (wsClient == null) {
            initWsClient()
        }

        // 连接 WS（如果未连接）
        wsClient?.let { client ->
            // 开始音频采集
            startAudioCapture()
            _uiState.update { it.copy(isListening = true, error = null) }
        }
    }

    private fun initWsClient() {
        wsClient = WsClient(WS_BASE_URL, object : WsClient.WsClientListener {
            override fun onConnected() {
                _uiState.update { it.copy(error = null) }
            }

            override fun onDisconnected(code: Int, reason: String) {
                _uiState.update { it.copy(isListening = false, error = "连接断开: $reason") }
                stopAudioCapture()
                // 自动重连由 WsClient 内部处理
            }

            override fun onReply(text: String, emotion: String, intensity: Double, emotionDuration: Int, viseme: List<Int>) {
                handleReply(text, emotion, intensity, emotionDuration, viseme)
            }

            override fun onError(message: String) {
                _uiState.update { it.copy(error = message, isProcessing = false) }
                _chatState.value = ChatState.Error(message)
                // 恢复监听
                viewModelScope.launch {
                    delay(1000)
                    startListening()
                }
            }

            override fun onAudioData(data: ByteArray) {
                // 首个音频到达时懒创建播放器（音频先于 reply 下发）
                ensureAudioPlayer()
                audioPlayer?.feedAudio(data)
            }

            override fun onAudioDone() {
                // 音频发送完毕，标记流结束，播放完队列后自动停止
                audioPlayer?.endOfStream()
            }
        })
        wsClient?.connect()
    }

    /**
     * 处理 LLM 回复（仅驱动 Live2D 表情和状态，音频由 ensureAudioPlayer 播放）
     */
    private fun handleReply(text: String, emotion: String, intensity: Double, emotionDuration: Int, viseme: List<Int>) {
        _chatState.value = ChatState.Responding(
            com.zx.hiru.domain.model.ChatResponse(
                text = text,
                tone = emotion,
                action = emotion,
                vibration = null,
                isValid = true,
                memory = null
            )
        )

        // 触发 Live2D 表情动作
        motionUseCase.playEmotionMotion(emotion)

        // BLE 联动
        if (bleInteractionUseCase.isConnected()) {
            bleInteractionUseCase(emotion, null)
        }
    }

    /**
     * 懒创建音频播放器：首个 TTS 音频到达时调用
     */
    private fun ensureAudioPlayer() {
        if (audioPlayer != null && audioPlayer?.isPlaying() == true) return

        // 收到音频说明已进入回复阶段，停止采集
        stopAudioCapture()
        _uiState.update { it.copy(isListening = false, isProcessing = true) }

        audioPlayer = AudioPlayer(object : AudioPlayer.AudioPlayerCallback {
            override fun onPlayStart() {
                _uiState.update { it.copy(isSpeaking = true) }
            }

            override fun onPlayComplete() {
                _uiState.update { it.copy(isSpeaking = false, isProcessing = false) }
                _chatState.value = ChatState.Idle
                // 恢复监听
                viewModelScope.launch {
                    delay(300)
                    startListening()
                }
            }

            override fun onViseme(visemeIndex: Int) {
                // TODO: 驱动 Live2D 口型
            }
        })
        audioPlayer?.start()
    }

    /**
     * 开始音频采集并上行
     *
     * VAD 逻辑：
     * - onSpeechStart: 发送 audio_start，通知后端开始累积音频
     * - onPcmData: 持续发送 PCM 分片
     * - onSpeechEnd: 发送 audio_end，触发后端 ASR→LLM→TTS
     */
    private fun startAudioCapture() {
        audioCapturer = AudioCapturer(object : AudioCapturer.AudioCaptureCallback {
            override fun onPcmData(pcm: ByteArray) {
                // AudioCapturer 只在说话期间才回调此方法
                wsClient?.sendAudio(pcm)
            }

            override fun onSpeechStart() {
                wsClient?.sendAudioStart()
                _chatState.value = ChatState.Thinking
                motionUseCase.startThinkingMotion()
            }

            override fun onSpeechEnd() {
                wsClient?.sendAudioEnd()
                stopAudioCapture()
                _uiState.update { it.copy(isListening = false, isProcessing = true) }
            }
        })
        audioCapturer?.start()
    }

    /**
     * 停止音频采集
     */
    private fun stopAudioCapture() {
        audioCapturer?.stop()
        audioCapturer = null
    }

    /**
     * 打断（语音/BLE 触发）
     */
    fun interrupt() {
        wsClient?.sendAbort()
        audioPlayer?.stop()
        audioPlayer = null
        stopAudioCapture()
        _uiState.update { it.copy(isSpeaking = false, isProcessing = false, isListening = false) }
        motionUseCase.stopThinkingMotion()
        viewModelScope.launch {
            delay(200)
            startListening()
        }
    }

    fun onConfigUpdated() {
        _uiState.update { it.copy(needsConfig = false) }
        startListening()
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    override fun onCleared() {
        super.onCleared()
        stopAudioCapture()
        audioPlayer?.stop()
        wsClient?.disconnect()
    }
}
