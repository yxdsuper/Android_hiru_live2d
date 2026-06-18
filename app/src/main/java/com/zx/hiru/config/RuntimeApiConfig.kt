package com.zx.hiru.config

data class RuntimeApiConfig(
    val asrEngine: String = "local",  // "local"=离线Vosk, "online"=火山引擎
    val ai: Ai = Ai(),
    val asr: Asr = Asr(),
    val tts: Tts = Tts()
) {
    data class Ai(
        val baseUrl: String = "https://ark.cn-beijing.volces.com/api/v3",
        val apiKey: String = "6c071f12-4117-4778-b8ff-f3c2c8fc8fa7",
        val model: String = "doubao-seed-2-0-mini-260428",
        val timeoutMs: String = "",
        val systemPrompt: String = ""
    )

    data class Asr(
        val appId: String = "7591213285",
        val token: String = "PqJjuZZzu5j1_RTJ_nqGrxVW8gqlUshQ",
        val address: String = "wss://openspeech.bytedance.com",
        val uri: String = "/api/v3/sauc/bigmodel_async",
        val resourceId: String = "volc.bigasr.sauc.duration"
    )

    data class Tts(
        val appId: String = "7591213285",
        val token: String = "PqJjuZZzu5j1_RTJ_nqGrxVW8gqlUshQ",
        val address: String = "wss://openspeech.bytedance.com",
        val uri: String = "/api/v3/tts/bidirection",
        val resourceId: String = "seed-tts-2.0"
    )

    fun isComplete(): Boolean {
        val aiComplete = ai.baseUrl.isNotBlank() &&
            ai.apiKey.isNotBlank() &&
            ai.model.isNotBlank()
        val ttsComplete = tts.appId.isNotBlank() &&
            tts.token.isNotBlank() &&
            tts.address.isNotBlank() &&
            tts.uri.isNotBlank() &&
            tts.resourceId.isNotBlank()
        val asrComplete = when (asrEngine) {
            "local" -> true
            "online" -> asr.appId.isNotBlank() &&
                asr.token.isNotBlank() &&
                asr.address.isNotBlank() &&
                asr.uri.isNotBlank() &&
                asr.resourceId.isNotBlank()
            else -> false
        }
        return aiComplete && asrComplete && ttsComplete
    }
}
