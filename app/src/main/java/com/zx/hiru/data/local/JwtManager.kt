package com.zx.hiru.data.local

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.util.Base64

/**
 * JWT Token 管理器
 *
 * 基于 SharedPreferences 存储 JWT Token，并提供有效性校验与 Claims 解析。
 * 使用前必须先调用 init() 方法进行初始化。
 */
object JwtManager {

    private const val PREFS_NAME = "hiru_auth"
    private const val KEY_JWT_TOKEN = "jwt_token"

    private var sharedPreferences: SharedPreferences? = null

    /**
     * 初始化 JwtManager
     *
     * @param context Application 或 Activity 的 Context
     */
    fun init(context: Context) {
        sharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun requirePrefs(): SharedPreferences {
        return sharedPreferences
            ?: throw IllegalStateException("JwtManager 未初始化，请先调用 init() 方法")
    }

    /**
     * 保存 JWT Token
     */
    fun saveToken(token: String) {
        requirePrefs().edit().putString(KEY_JWT_TOKEN, token).apply()
    }

    /**
     * 获取 JWT Token
     *
     * @return 存储的 Token，不存在则返回空字符串
     */
    fun getToken(): String {
        return requirePrefs().getString(KEY_JWT_TOKEN, "") ?: ""
    }

    /**
     * 清除 JWT Token
     */
    fun clearToken() {
        requirePrefs().edit().remove(KEY_JWT_TOKEN).apply()
    }

    /**
     * 解码 JWT Payload（第二段）
     *
     * @return 解析后的 JSONObject，若格式异常则返回 null
     */
    private fun decodePayload(): JSONObject? {
        val token = getToken()
        if (token.isBlank()) return null

        val parts = token.split(".")
        if (parts.size < 2) return null

        return try {
            val payloadBytes = Base64.getUrlDecoder().decode(parts[1])
            JSONObject(String(payloadBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 校验 JWT Token 是否有效
     *
     * 解码 Payload 并检查 exp 是否大于当前时间（秒级）。
     *
     * @return true 表示 Token 存在且未过期
     */
    fun isTokenValid(): Boolean {
        val payload = decodePayload() ?: return false

        return try {
            val exp = payload.optLong("exp", 0L)
            if (exp == 0L) return false
            val currentTimeSeconds = System.currentTimeMillis() / 1000
            exp > currentTimeSeconds
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 从 JWT Payload 中提取用户信息
     *
     * @return JwtClaims 包含 userId 和 email，解析失败则返回 null
     */
    fun getClaims(): JwtClaims? {
        val payload = decodePayload() ?: return null

        return try {
            val userId = payload.optString("user_id", payload.optString("userId", ""))
            val email = payload.optString("email", "")
            JwtClaims(userId = userId, email = email)
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * JWT Claims 数据
 */
data class JwtClaims(
    val userId: String,
    val email: String
)
