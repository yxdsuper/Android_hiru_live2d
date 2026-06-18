package com.zx.hiru.data.service.impl

import android.content.Context
import com.zx.hiru.data.service.AsrService
import com.zx.hiru.tts.AsrManager
import com.zx.hiru.tts.HybridAsrManager

class AsrServiceImpl(
    context: Context
) : AsrService {

    private val appContext = context.applicationContext
    private val hybridAsr = HybridAsrManager.getInstance()

    init {
        hybridAsr.init(appContext)
    }

    override fun startRecognition(callback: AsrService.AsrCallback) {
        hybridAsr.startRecognition(object : AsrManager.AsrCallback {
            override fun onResult(text: String, isFinal: Boolean) {
                callback.onResult(text, isFinal)
            }

            override fun onError(errorCode: Int, errorMessage: String) {
                callback.onError(errorCode, errorMessage)
            }
        })
    }

    override fun stopRecognition() {
        hybridAsr.stopRecognition()
    }

    override fun reload() {
        hybridAsr.reload()
    }

    override fun release() {
        hybridAsr.release()
    }
}
