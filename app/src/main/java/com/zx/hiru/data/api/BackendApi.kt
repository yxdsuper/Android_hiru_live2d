package com.zx.hiru.data.api

import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 后端 API 客户端
 *
 * 基于 OkHttp 实现，提供移动端认证相关接口：
 * - 发送验证码
 * - 邮箱+验证码登录
 * - 登出
 */
object BackendApi {

    private const val TAG = "BackendApi"

    /** 模拟器访问宿主机后端的默认地址 */
    private const val BASE_URL = "http://192.168.31.101:8222"

    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // ==================== 请求/响应模型 ====================

    @Serializable
    private data class SendCodeRequest(val email: String)

    @Serializable
    private data class LoginRequest(val email: String, val code: String)

    @Serializable
    private data class ApiResponse(
        val code: Int = -1,
        val message: String = "",
        val data: LoginData? = null
    )

    @Serializable
    private data class LoginData(
        val token: String = ""
    )

    // ==================== API 方法 ====================

    /**
     * 发送验证码
     *
     * @param email 用户邮箱
     * @return 成功返回 true，失败抛出异常
     */
    fun sendCode(email: String): Boolean {
        val body = json.encodeToString(SendCodeRequest.serializer(), SendCodeRequest(email))
        val request = buildRequest("$BASE_URL/api/mobile/auth/send-code", body)
        val response = executeRequest("sendCode", request, body)
        val apiResp = parseResponse("sendCode", response)
        if (apiResp.code != 0) {
            throw ApiException(apiResp.message.ifEmpty { "发送验证码失败" })
        }
        return true
    }

    /**
     * 邮箱+验证码登录
     *
     * @param email 用户邮箱
     * @param code 验证码
     * @return 登录成功后的 JWT Token
     */
    fun login(email: String, code: String): String {
        val body = json.encodeToString(LoginRequest.serializer(), LoginRequest(email, code))
        val request = buildRequest("$BASE_URL/api/mobile/auth/login", body)
        val response = executeRequest("login", request, body)
        val apiResp = parseResponse("login", response)
        if (apiResp.code != 0) {
            throw ApiException(apiResp.message.ifEmpty { "登录失败" })
        }
        val token = apiResp.data?.token
        if (token.isNullOrBlank()) {
            throw ApiException("登录响应缺少 token")
        }
        Log.i(TAG, "[login] success, token length=${token.length}")
        return token
    }

    /**
     * 登出
     *
     * @param token 当前 JWT Token
     * @return 成功返回 true，失败抛出异常
     */
    fun logout(token: String): Boolean {
        val request = Request.Builder()
            .url("$BASE_URL/api/mobile/auth/logout")
            .post("{}".toRequestBody(jsonMediaType))
            .addHeader("Authorization", "Bearer $token")
            .build()

        httpClient.newCall(request).execute().use { response ->
            Log.i(TAG, "[logout] ${request.method} ${request.url} -> ${response.code}")
            if (!response.isSuccessful) {
                throw ApiException("网络错误: ${response.code}")
            }
            return true
        }
    }

    // ==================== RTC Token API ====================

    @Serializable
    private data class RtcTokenRequest(val room_name: String)

    @Serializable
    private data class RtcTokenResponse(
        val code: Int = -1,
        val message: String = "",
        val data: RtcTokenData? = null
    )

    @Serializable
    private data class RtcTokenData(
        val token: String = "",
        val url: String = ""
    )

    /**
     * 获取 LiveKit RTC 连接 Token
     *
     * @param authToken 用户 JWT Token（登录后获取）
     * @param roomName 房间名称（如用户ID）
     * @return Pair<livekitUrl, livekitToken>
     */
    fun getRtcToken(authToken: String, roomName: String): Pair<String, String> {
        val body = json.encodeToString(RtcTokenRequest.serializer(), RtcTokenRequest(roomName))
        val request = Request.Builder()
            .url("$BASE_URL/rtc/token")
            .post(body.toRequestBody(jsonMediaType))
            .addHeader("Authorization", "Bearer $authToken")
            .build()

        val response = executeRequest("getRtcToken", request, body)
        response.use {
            if (!response.isSuccessful) {
                throw ApiException("获取 RTC Token 失败: ${response.code}")
            }

            val respBody = response.body?.string() ?: throw ApiException("空响应")
            Log.d(TAG, "[getRtcToken] <<< body: $respBody")

            val apiResp = json.decodeFromString(RtcTokenResponse.serializer(), respBody)
            if (apiResp.code != 0) {
                throw ApiException(apiResp.message.ifEmpty { "获取 RTC Token 失败" })
            }

            val token = apiResp.data?.token ?: throw ApiException("RTC Token 为空")
            val url = apiResp.data?.url ?: throw ApiException("RTC URL 为空")

            Log.i(TAG, "[getRtcToken] success, url=$url, token length=${token.length}")
            return Pair(url, token)
        }
    }

    // ==================== 内部工具 ====================

    private fun buildRequest(url: String, jsonBody: String): Request {
        return Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(jsonMediaType))
            .build()
    }

    /** 执行请求并记录日志 */
    private fun executeRequest(tag: String, request: Request, reqBody: String): okhttp3.Response {
        Log.i(TAG, "[$tag] >>> ${request.method} ${request.url}")
        Log.d(TAG, "[$tag] >>> body: $reqBody")

        val response = httpClient.newCall(request).execute()
        Log.i(TAG, "[$tag] <<< ${response.code} ${response.message}")
        return response
    }

    /** 解析响应并记录日志 */
    private fun parseResponse(tag: String, response: okhttp3.Response): ApiResponse {
        response.use { resp ->
            if (!resp.isSuccessful) {
                Log.e(TAG, "[$tag] HTTP error: ${resp.code}")
                throw ApiException("网络错误: ${resp.code}")
            }
            val respBody = resp.body?.string().orEmpty()
            Log.d(TAG, "[$tag] <<< body: $respBody")
            return json.decodeFromString(ApiResponse.serializer(), respBody)
        }
    }
}

/**
 * API 异常
 */
class ApiException(message: String) : Exception(message)
