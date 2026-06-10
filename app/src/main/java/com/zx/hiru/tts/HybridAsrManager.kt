package com.zx.hiru.tts

import android.content.Context
import android.util.Log
import com.zx.hiru.config.RuntimeConfigRepository

/**
 * ASR 统一门面
 * 根据配置选择离线 (Vosk) 或在线 (火山引擎)
 */
class HybridAsrManager private constructor() {

    companion object {
        private const val TAG = "HybridAsrManager"

        @Volatile
        private var instance: HybridAsrManager? = null

        fun getInstance(): HybridAsrManager =
            instance ?: synchronized(this) {
                instance ?: HybridAsrManager().also { instance = it }
            }
    }

    private var initialized = false
    private var context: Context? = null
    private var useLocal = true  // 默认走离线

    /**
     * 初始化（app 启动时调用一次）
     */
    fun init(context: Context) {
        if (initialized) return
        this.context = context.applicationContext
        val ctx = this.context ?: return

        val config = RuntimeConfigRepository().load()
        useLocal = config.asrEngine == "local"

        if (useLocal) {
            LocalAsrManager.getInstance().setContext(ctx)
        } else {
            AsrManager.getInstance().setContext(ctx)
        }
        initialized = true
        Log.i(TAG, "ASR engine: ${if (useLocal) "Local (Vosk)" else "Online (Volcengine)"}")
    }

    /**
     * 重新加载配置（用户在设置页切换引擎后调用）
     */
    fun reload() {
        if (!initialized) return
        val config = RuntimeConfigRepository().load()
        val newUseLocal = config.asrEngine == "local"
        if (newUseLocal != useLocal) {
            // 引擎切换
            release()
            useLocal = newUseLocal
            if (useLocal) {
                LocalAsrManager.getInstance().setContext(context!!)
            } else {
                AsrManager.getInstance().setContext(context!!)
            }
            Log.i(TAG, "ASR engine switched to: ${if (useLocal) "Local" else "Online"}")
        }
    }

    /**
     * 开始识别
     */
    fun startRecognition(callback: AsrManager.AsrCallback) {
        if (!initialized) {
            callback.onError(-1, "ASR not initialized")
            return
        }
        if (useLocal) {
            // 初始化本地模型（首次会慢一些）
            LocalAsrManager.getInstance().init(callback, onReady = {
                LocalAsrManager.getInstance().startRecognition()
            })
        } else {
            AsrManager.getInstance().startRecognition(callback)
        }
    }

    /**
     * 停止识别
     */
    fun stopRecognition() {
        if (!initialized) return
        if (useLocal) {
            LocalAsrManager.getInstance().stopRecognition()
        } else {
            AsrManager.getInstance().stopRecognition()
        }
    }

    /**
     * 释放资源
     */
    fun release() {
        if (!initialized) return
        try {
            LocalAsrManager.getInstance().release()
        } catch (_: Exception) {}
        try {
            AsrManager.getInstance().release()
        } catch (_: Exception) {}
    }

    /**
     * 彻底释放（app 退出时）
     */
    fun releaseAll() {
        release()
        LocalAsrManager.getInstance().releaseAll()
        initialized = false
    }

    fun isUsingLocal(): Boolean = useLocal
}
