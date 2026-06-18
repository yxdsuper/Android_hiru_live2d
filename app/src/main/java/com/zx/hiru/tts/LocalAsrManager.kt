package com.zx.hiru.tts

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 离线 ASR - 基于 Vosk 中文模型
 */
class LocalAsrManager private constructor() {

    companion object {
        private const val TAG = "LocalAsrManager"
        private const val MODEL_DIR = "vosk-model-small-cn-0.22"
        private val DEFAULT_GRAMMAR = listOf(
            "你好",
            "小日",
            "Hiru",
            "早上好",
            "晚上好",
            "开心",
            "难过",
            "生气",
            "唱歌",
            "跳舞",
            "陪我聊天",
            "你是谁",
            "我想你",
            "停止",
            "再见",
            "[unk]"
        )

        @Volatile
        private var instance: LocalAsrManager? = null

        fun getInstance(): LocalAsrManager =
            instance ?: synchronized(this) {
                instance ?: LocalAsrManager().also { instance = it }
            }
    }

    private var context: Context? = null
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var callback: AsrManager.AsrCallback? = null
    private val isReady = AtomicBoolean(false)
    private val isListening = AtomicBoolean(false)
    private val isInitializing = AtomicBoolean(false)
    private var partialText = ""

    fun setContext(context: Context) {
        this.context = context.applicationContext
    }

    fun init(callback: AsrManager.AsrCallback, onReady: () -> Unit) {
        this.callback = callback
        if (isReady.get() && model != null) {
            onReady()
            return
        }
        if (!isInitializing.compareAndSet(false, true)) {
            Log.i(TAG, "Vosk model is initializing")
            return
        }

        val ctx = context ?: run {
            isInitializing.set(false)
            callback.onError(-1, "Context is null")
            return
        }

        try {
            StorageService.unpack(ctx, MODEL_DIR, "model",
                { unpackedModel: Model? ->
                    try {
                        if (unpackedModel == null) {
                            callback.onError(-2, "Unpack model failed: model is null")
                            return@unpack
                        }
                        model = unpackedModel
                        isReady.set(true)
                        Log.i(TAG, "Vosk model ready")
                        onReady()
                    } catch (e: Exception) {
                        Log.e(TAG, "Init model failed", e)
                        callback.onError(-3, "Init model failed: ${e.message}")
                    } finally {
                        isInitializing.set(false)
                    }
                },
                { exception: IOException? ->
                    isInitializing.set(false)
                    Log.e(TAG, "Storage service unpack failed", exception)
                    callback.onError(-4, "Unpack model failed: ${exception?.message}")
                }
            )
        } catch (e: Exception) {
            isInitializing.set(false)
            Log.e(TAG, "Storage service unpack crashed", e)
            callback.onError(-8, "Unpack crashed: ${e.message}")
        }
    }

    fun startRecognition() {
        if (!isReady.get() || model == null) {
            callback?.onError(-5, "Model not ready")
            return
        }
        if (!isListening.compareAndSet(false, true)) {
            Log.w(TAG, "Already listening")
            return
        }
        try {
            val grammarJson = JSONArray(DEFAULT_GRAMMAR).toString()
            val rec = Recognizer(model, 16000.0f, grammarJson)
            speechService = SpeechService(rec, 16000.0f)
            partialText = ""
            speechService?.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {
                    val text = hypothesis?.let { parseText(it) }.orEmpty()
                    if (text.isNotEmpty()) {
                        partialText = text
                        callback?.onResult(text, false)
                    }
                }

                override fun onResult(hypothesis: String?) {
                    finishRecognitionWith(hypothesis?.let { parseText(it) }.orEmpty())
                }

                override fun onFinalResult(hypothesis: String?) {
                    val text = hypothesis?.let { parseText(it) }.orEmpty()
                    finishRecognitionWith(text.ifEmpty { partialText })
                }

                override fun onError(exception: Exception?) {
                    isListening.set(false)
                    Log.e(TAG, "Recognition error", exception)
                    callback?.onError(-6, "Recognition error: ${exception?.message}")
                }

                override fun onTimeout() {
                    Log.i(TAG, "Recognition timeout")
                    finishRecognitionWith(partialText)
                }
            })
            Log.i(TAG, "Local ASR started")
        } catch (e: Exception) {
            isListening.set(false)
            Log.e(TAG, "Start recognition failed", e)
            callback?.onError(-7, "Start failed: ${e.message}")
        }
    }

    fun stopRecognition() {
        try {
            speechService?.stop()
            isListening.set(false)
            Log.i(TAG, "Local ASR stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Stop recognition failed", e)
        }
    }

    fun release() {
        try {
            speechService?.shutdown()
        } catch (_: Exception) {}
        speechService = null
        isListening.set(false)
    }

    fun releaseAll() {
        release()
        try {
            model?.close()
        } catch (_: Exception) {}
        model = null
        isReady.set(false)
        isInitializing.set(false)
    }

    private fun finishRecognitionWith(text: String) {
        val cleaned = text.trim()
        isListening.set(false)
        partialText = ""
        if (cleaned.isNotEmpty()) {
            callback?.onResult(cleaned, true)
        }
    }

    private fun parseText(json: String): String {
        return try {
            val obj = JSONObject(json)
            obj.optString("text", obj.optString("partial", "")).trim()
        } catch (e: Exception) {
            ""
        }
    }
}
