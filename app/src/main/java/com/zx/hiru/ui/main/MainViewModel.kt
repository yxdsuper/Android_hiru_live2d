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

    // 麦克风实时音量（0~1），用于 UI 声波动画
    private val _micVolume = MutableStateFlow(0f)
    val micVolume: StateFlow<Float> = _micVolume.asStateFlow()

    private var wsClient: WsClient? = null
    private var audioCapturer: AudioCapturer? = null
    private var audioPlayer: AudioPlayer? = null
    private var sentFrameCount = 0  // 诊断：每轮上行音频帧数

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
        android.util.Log.i(TAG, "startListening called: listening=${state.isListening} processing=${state.isProcessing} speaking=${state.isSpeaking} needsConfig=${state.needsConfig}")
        if (state.isListening || state.isProcessing || state.isSpeaking || state.needsConfig) {
            android.util.Log.w(TAG, "startListening blocked by state guard")
            return
        }

        if (wsClient == null) {
            initWsClient()
        }

        // 连接 WS（如果未连接）
        wsClient?.let { client ->
            // 开始音频采集
            startAudioCapture()
            _uiState.update { it.copy(isListening = true, error = null) }
            android.util.Log.i(TAG, "startListening: audio capture started")
        }
    }

    /**
     * 强制恢复监听：清掉所有瞬时状态并确保采集器在运行。
     * 采集器全程常驻（不 stop/start 折腾），避免竞态与麦克风争抢。
     */
    private fun forceRestartListening() {
        viewModelScope.launch {
            delay(150)
            if (_uiState.value.needsConfig) return@launch
            if (wsClient == null) initWsClient()
            // 确保采集器在跑（常驻，已存在则不重建）
            startAudioCapture()
            // 退出打断模式，恢复正常监听灵敏度
            audioCapturer?.interruptMode = false
            _uiState.update {
                it.copy(isListening = true, isProcessing = false, isSpeaking = false, error = null)
            }
            android.util.Log.i(TAG, "forceRestartListening: listening resumed")
        }
    }

    private fun initWsClient() {
        wsClient = WsClient(WS_BASE_URL, object : WsClient.WsClientListener {
            override fun onConnected() {
                _uiState.update { it.copy(error = null) }
                // 重连成功后确保采集恢复（断连时已停采集）
                if (audioCapturer == null && !_uiState.value.needsConfig) {
                    startAudioCapture()
                    _uiState.update { it.copy(isListening = true) }
                }
            }

            override fun onDisconnected(code: Int, reason: String) {
                _uiState.update { it.copy(isListening = false, error = "连接断开: $reason") }
                stopAudioCapture()
                // 自动重连由 WsClient 内部处理
            }

            override fun onReply(text: String, emotion: String, intensity: Double, emotionDuration: Int, viseme: List<Int>) {
                handleReply(text, emotion, intensity, emotionDuration, viseme)
            }

            override fun onEmotion(emotion: String) {
                // 情绪先于音频到达，立即切表情，让数字人在开口前就有对应表情
                motionUseCase.stopThinkingMotion()
                motionUseCase.playEmotionMotion(emotion)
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

            override fun onIdle() {
                // 本轮无有效语音输入（ASR 为空），强制恢复监听，避免卡死
                android.util.Log.i(TAG, "onIdle received, resuming listening")
                _chatState.value = ChatState.Idle
                motionUseCase.stopThinkingMotion()
                forceRestartListening()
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

        // 表情已由 onEmotion 提前触发，这里不再重复切换

        // BLE 联动
        if (bleInteractionUseCase.isConnected()) {
            bleInteractionUseCase(emotion, null)
        }
    }

    /**
     * 懒创建音频播放器：首个 TTS 音频到达时调用
     * 播放期间保持麦克风采集，以支持打断（barge-in）
     */
    private fun ensureAudioPlayer() {
        if (audioPlayer != null && audioPlayer?.isPlaying() == true) return

        // 停止思考动作循环，避免其嘴部关键帧覆盖口型同步
        motionUseCase.stopThinkingMotion()
        // 播放期间保持采集开启，以便用户随时打断
        if (audioCapturer == null) {
            startAudioCapture()
        }
        _uiState.update { it.copy(isListening = false, isProcessing = true) }

        audioPlayer = AudioPlayer(object : AudioPlayer.AudioPlayerCallback {
            override fun onPlayStart() {
                _uiState.update { it.copy(isSpeaking = true, isProcessing = false) }
                // 进入打断模式：采集用更高阈值，避免扬声器回声自我打断
                audioCapturer?.interruptMode = true
            }

            override fun onPlayComplete() {
                _uiState.update { it.copy(isSpeaking = false, isProcessing = false, isListening = true) }
                _chatState.value = ChatState.Idle
                // 退出打断模式，恢复正常监听灵敏度
                audioCapturer?.interruptMode = false
                // 采集已持续开启，无需重启；仅确保采集器存在
                if (audioCapturer == null) startAudioCapture()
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
        // 防重入：已有采集器在跑则不重建，避免多个 AudioRecord 争抢麦克风
        if (audioCapturer != null) {
            android.util.Log.w(TAG, "startAudioCapture skipped: capturer already running")
            return
        }
        audioCapturer = AudioCapturer(object : AudioCapturer.AudioCaptureCallback {
            override fun onPcmData(pcm: ByteArray) {
                // AudioCapturer 只在说话期间才回调此方法
                val ok = wsClient?.sendAudio(pcm) ?: false
                sentFrameCount++
                if (!ok) android.util.Log.w(TAG, "sendAudio failed (ws not open?)")
            }

            override fun onSpeechStart() {
                sentFrameCount = 0
                android.util.Log.i(TAG, "onSpeechStart (interruptMode=${audioCapturer?.interruptMode}, playing=${audioPlayer?.isPlaying()})")
                // 若正在播放，说明用户打断（barge-in）：停止当前播放并通知后端中止
                if (audioPlayer?.isPlaying() == true) {
                    android.util.Log.i(TAG, "Barge-in detected, interrupting playback")
                    wsClient?.sendAbort()
                    audioPlayer?.stop()
                    audioPlayer = null
                    // 已停止播放，关闭打断模式，恢复正常灵敏度采集用户后续语音
                    audioCapturer?.interruptMode = false
                    _uiState.update { it.copy(isSpeaking = false) }
                }
                wsClient?.sendAudioStart()
                _chatState.value = ChatState.Thinking
                motionUseCase.startThinkingMotion()
                _uiState.update { it.copy(isListening = true) }
            }

            override fun onSpeechEnd() {
                android.util.Log.i(TAG, "onSpeechEnd, sentFrames=$sentFrameCount")
                wsClient?.sendAudioEnd()
                // 保持采集开启以支持后续打断，仅更新状态
                _uiState.update { it.copy(isListening = false, isProcessing = true) }
            }

            override fun onVolume(level: Float) {
                _micVolume.value = level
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
