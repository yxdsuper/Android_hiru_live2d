package com.zx.hiru.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zx.hiru.data.service.AsrService
import com.zx.hiru.data.service.TtsService
import com.zx.hiru.domain.model.ChatState
import com.zx.hiru.domain.usecase.BleInteractionUseCase
import com.zx.hiru.domain.usecase.ChatUseCase
import com.zx.hiru.domain.usecase.ConfigUseCase
import com.zx.hiru.domain.usecase.MotionUseCase
import com.zx.hiru.tts.EmotionMapper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 主页 ViewModel
 */
class MainViewModel(
    private val chatUseCase: ChatUseCase,
    private val configUseCase: ConfigUseCase,
    private val motionUseCase: MotionUseCase,
    private val bleInteractionUseCase: BleInteractionUseCase,
    private val asrService: AsrService,
    private val ttsService: TtsService
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _chatState = MutableStateFlow<ChatState>(ChatState.Idle)
    val chatState: StateFlow<ChatState> = _chatState.asStateFlow()

    private var currentAiResponse: String = ""
    private var lastFinalText: String = ""
    private var lastFinalAt: Long = 0L

    init {
        checkConfigAndStart()
    }

    private fun checkConfigAndStart() {
        val isComplete = configUseCase.isConfigComplete()
        _uiState.update { it.copy(needsConfig = !isComplete) }
    }

    fun startListening() {
        val state = _uiState.value
        if (state.isListening || state.isProcessing || state.isSpeaking || state.needsConfig) return

        _uiState.update { it.copy(isListening = true, error = null) }
        asrService.startRecognition(object : AsrService.AsrCallback {
            override fun onResult(text: String, isFinal: Boolean) {
                if (!isFinal) return

                val finalText = text.trim()
                if (finalText.length < 2 || isDuplicateFinalText(finalText)) {
                    asrService.stopRecognition()
                    _uiState.update { it.copy(isListening = false) }
                    viewModelScope.launch {
                        delay(300)
                        startListening()
                    }
                    return
                }

                asrService.stopRecognition()
                _uiState.update { it.copy(isListening = false) }
                processUserInput(finalText)
            }

            override fun onError(code: Int, message: String) {
                asrService.stopRecognition()
                _uiState.update { it.copy(isListening = false, error = "ASR: $message") }
                viewModelScope.launch {
                    delay(300)
                    startListening()
                }
            }
        })
    }

    private fun isDuplicateFinalText(text: String): Boolean {
        val now = System.currentTimeMillis()
        val duplicated = text == lastFinalText && now - lastFinalAt < 1500
        lastFinalText = text
        lastFinalAt = now
        return duplicated
    }

    private fun processUserInput(text: String) {
        _uiState.update { it.copy(isProcessing = true) }

        viewModelScope.launch {
            chatUseCase.execute(text).collect { state ->
                _chatState.value = state

                when (state) {
                    is ChatState.Thinking -> motionUseCase.startThinkingMotion()
                    is ChatState.Responding -> {
                        asrService.stopRecognition()
                        motionUseCase.stopThinkingMotion()
                        currentAiResponse = state.response.text
                        state.response.action?.let { motionUseCase.playEmotionMotion(it) }
                        bleInteractionUseCase(state.response.action ?: state.response.tone ?: "", state.response.vibration)
                        speak(state.response.text, state.response.tone)
                    }
                    is ChatState.Filtered -> {
                        _uiState.update { it.copy(isProcessing = false) }
                        startListening()
                    }
                    is ChatState.Error -> {
                        _uiState.update { it.copy(isProcessing = false, error = state.message) }
                        startListening()
                    }
                    else -> {}
                }
            }
        }
    }

    private fun speak(text: String, tone: String?) {
        asrService.stopRecognition()
        val emotion = EmotionMapper.mapToTtsEmotion(tone)
        ttsService.speak(text, emotion, object : TtsService.TtsCallback {
            override fun onPlayStart() {
                _uiState.update { it.copy(isSpeaking = true) }
            }

            override fun onPlayComplete() {
                _uiState.update { it.copy(isSpeaking = false, isProcessing = false) }
                viewModelScope.launch {
                    delay(300)
                    startListening()
                }
            }

            override fun onError(code: Int, message: String) {
                _uiState.update { it.copy(isSpeaking = false, isProcessing = false, error = "TTS: $message") }
                viewModelScope.launch {
                    delay(300)
                    startListening()
                }
            }
        })
    }

    fun onConfigUpdated() {
        asrService.reload()
        _uiState.update { it.copy(needsConfig = false) }
        startListening()
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
