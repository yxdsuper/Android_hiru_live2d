package com.zx.hiru.tts

import android.content.Context
import android.util.Log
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
 * 无需联网，无调用费用，适合长时间挂机监听
 *
 * 首次初始化时会从 assets 复制模型到 filesDir（约 50MB），之后启动直接加载本地模型
 */
class LocalAsrManager private constructor() {

    companion object {
        private const val TAG = "LocalAsrManager"
        private const val MODEL_DIR = "vosk-model-small-cn-0.22"  // 小型中文模型，约 50MB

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
    private var partialText = ""

    /**
     * 设置上下文，必须在 init 前调用
     */
    fun setContext(context: Context) {
        this.context = context.applicationContext
    }

    /**
     * 初始化模型（首次会解压模型文件，耗时较长，建议在后台线程调用）
     */
    fun init(callback: AsrManager.AsrCallback, onReady: () -> Unit) {
        this.callback = callback
        val ctx = context ?: run {
            callback.onError(-1, "Context is null")
            return
        }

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
                }
            },
            { exception: IOException? ->
                Log.e(TAG, "Storage service unpack failed", exception)
                callback.onError(-4, "Unpack model failed: ${exception?.message}")
            }
        )
    }

    /**
     * 开始识别（使用麦克风）
     */
    fun startRecognition() {
        if (!isReady.get() || model == null) {
            callback?.onError(-5, "Model not ready")
            return
        }
        if (isListening.get()) {
            Log.w(TAG, "Already listening")
            return
        }
        try {
            val rec = Recognizer(model, 16000.0f)
            speechService = SpeechService(rec, 16000.0f)
            speechService?.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String?) {
                    hypothesis?.let {
                        val text = parseText(it)
                        if (text.isNotEmpty()) {
                            partialText = text
                            callback?.onResult(text, false)
                        }
                    }
                }

                override fun onResult(hypothesis: String?) {
                    hypothesis?.let {
                        val text = parseText(it)
                        if (text.isNotEmpty()) {
                            callback?.onResult(text, true)
                        }
                    }
                }

                override fun onFinalResult(hypothesis: String?) {
                    hypothesis?.let {
                        val text = parseText(it)
                        if (text.isNotEmpty()) {
                            callback?.onResult(text, true)
                        } else if (partialText.isNotEmpty()) {
                            callback?.onResult(partialText, true)
                        }
                    }
                }

                override fun onError(exception: Exception?) {
                    Log.e(TAG, "Recognition error", exception)
                    callback?.onError(-6, "Recognition error: ${exception?.message}")
                }

                override fun onTimeout() {
                    Log.i(TAG, "Recognition timeout")
                    // VAD 超时，提交已有部分结果
                    if (partialText.isNotEmpty()) {
                        callback?.onResult(partialText, true)
                        partialText = ""
                    }
                }
            })
            isListening.set(true)
            partialText = ""
            Log.i(TAG, "Local ASR started")
        } catch (e: Exception) {
            Log.e(TAG, "Start recognition failed", e)
            callback?.onError(-7, "Start failed: ${e.message}")
        }
    }

    /**
     * 停止识别
     */
    fun stopRecognition() {
        try {
            speechService?.stop()
            isListening.set(false)
            Log.i(TAG, "Local ASR stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Stop recognition failed", e)
        }
    }

    /**
     * 释放资源
     */
    fun release() {
        try {
            speechService?.shutdown()
        } catch (_: Exception) {}
        speechService = null
        isListening.set(false)
        // 注意：model 不释放，因为后续还要用
    }

    /**
     * 彻底释放（app 退出时调用）
     */
    fun releaseAll() {
        release()
        try {
            model?.close()
        } catch (_: Exception) {}
        model = null
        isReady.set(false)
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
