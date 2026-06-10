package com.zx.hiru.config

import com.zx.hiru.cache.CacheKeys
import com.zx.hiru.cache.CacheManager

class RuntimeConfigRepository(
    private val storage: Storage = SharedPrefsStorage
) {
    interface Storage {
        fun getString(key: String): String
        fun putString(key: String, value: String)
    }

    fun load(): RuntimeApiConfig {
        val defaults = RuntimeApiConfig()
        return RuntimeApiConfig(
            asrEngine = storage.getString(CacheKeys.ASR_ENGINE).ifEmpty { defaults.asrEngine },
            ai = RuntimeApiConfig.Ai(
                baseUrl = storage.getString(CacheKeys.AI_BASE_URL).ifEmpty { defaults.ai.baseUrl },
                apiKey = storage.getString(CacheKeys.AI_API_KEY).ifEmpty { defaults.ai.apiKey },
                model = storage.getString(CacheKeys.AI_MODEL).ifEmpty { defaults.ai.model },
                timeoutMs = storage.getString(CacheKeys.AI_TIMEOUT_MS).ifEmpty { defaults.ai.timeoutMs },
                systemPrompt = storage.getString(CacheKeys.AI_SYSTEM_PROMPT).ifEmpty { defaults.ai.systemPrompt }
            ),
            asr = RuntimeApiConfig.Asr(
                appId = storage.getString(CacheKeys.ASR_APP_ID).ifEmpty { defaults.asr.appId },
                token = storage.getString(CacheKeys.ASR_TOKEN).ifEmpty { defaults.asr.token },
                address = storage.getString(CacheKeys.ASR_ADDRESS).ifEmpty { defaults.asr.address },
                uri = storage.getString(CacheKeys.ASR_URI).ifEmpty { defaults.asr.uri },
                resourceId = storage.getString(CacheKeys.ASR_RESOURCE_ID).ifEmpty { defaults.asr.resourceId }
            ),
            tts = RuntimeApiConfig.Tts(
                appId = storage.getString(CacheKeys.TTS_APP_ID).ifEmpty { defaults.tts.appId },
                token = storage.getString(CacheKeys.TTS_TOKEN).ifEmpty { defaults.tts.token },
                address = storage.getString(CacheKeys.TTS_ADDRESS).ifEmpty { defaults.tts.address },
                uri = storage.getString(CacheKeys.TTS_URI).ifEmpty { defaults.tts.uri },
                resourceId = storage.getString(CacheKeys.TTS_RESOURCE_ID).ifEmpty { defaults.tts.resourceId }
            )
        )
    }

    fun save(config: RuntimeApiConfig) {
        storage.putString(CacheKeys.ASR_ENGINE, config.asrEngine)
        storage.putString(CacheKeys.AI_BASE_URL, config.ai.baseUrl)
        storage.putString(CacheKeys.AI_API_KEY, config.ai.apiKey)
        storage.putString(CacheKeys.AI_MODEL, config.ai.model)
        storage.putString(CacheKeys.AI_TIMEOUT_MS, config.ai.timeoutMs)
        storage.putString(CacheKeys.AI_SYSTEM_PROMPT, config.ai.systemPrompt)

        storage.putString(CacheKeys.ASR_APP_ID, config.asr.appId)
        storage.putString(CacheKeys.ASR_TOKEN, config.asr.token)
        storage.putString(CacheKeys.ASR_ADDRESS, config.asr.address)
        storage.putString(CacheKeys.ASR_URI, config.asr.uri)
        storage.putString(CacheKeys.ASR_RESOURCE_ID, config.asr.resourceId)

        storage.putString(CacheKeys.TTS_APP_ID, config.tts.appId)
        storage.putString(CacheKeys.TTS_TOKEN, config.tts.token)
        storage.putString(CacheKeys.TTS_ADDRESS, config.tts.address)
        storage.putString(CacheKeys.TTS_URI, config.tts.uri)
        storage.putString(CacheKeys.TTS_RESOURCE_ID, config.tts.resourceId)
    }

    private object SharedPrefsStorage : Storage {
        override fun getString(key: String): String = CacheManager.getUserInfo(key)

        override fun putString(key: String, value: String) {
            CacheManager.saveUserInfo(key, value)
        }
    }
}
