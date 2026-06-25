package com.zx.hiru.data.ws

import android.util.Log
import com.zx.hiru.data.local.JwtManager
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * WebSocket 客户端
 *
 * 连接后端 /api/mobile/ws/chat，负责：
 * - 上行：JSON 控制码 + 二进制 PCM 音频分片
 * - 下行：JSON 回复 + 二进制 TTS 音频分片
 * - 心跳：前台30s，后台25s
 * - 重连：短时抖动3s内自动重连保留上下文
 */
class WsClient(
    private val serverUrl: String,
    private val listener: WsClientListener
) {

    companion object {
        private const val TAG = "WsClient"
        private const val HEARTBEAT_INTERVAL_MS = 30_000L
    }

    interface WsClientListener {
        fun onConnected()
        fun onDisconnected(code: Int, reason: String)
        fun onReply(text: String, emotion: String, intensity: Double, emotionDuration: Int, viseme: List<Int>)
        fun onEmotion(emotion: String)
        fun onError(message: String)
        fun onAudioData(data: ByteArray)
        fun onAudioDone()
        fun onIdle()
    }

    private val httpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.SECONDS) // WebSocket 不超时
        .pingInterval(HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var isManualClose = false
    private var reconnectAttempts = 0

    fun connect() {
        isManualClose = false
        val token = JwtManager.getToken() ?: run {
            listener.onError("未登录")
            return
        }

        val request = Request.Builder()
            .url("$serverUrl/api/mobile/ws/chat")
            .addHeader("Authorization", "Bearer $token")
            .build()

        Log.i(TAG, "Connecting to ${request.url}")
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "WebSocket connected")
                reconnectAttempts = 0
                listener.onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleTextMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                listener.onAudioData(bytes.toByteArray())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "WebSocket closing: $code $reason")
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "WebSocket closed: $code $reason")
                listener.onDisconnected(code, reason)
                if (!isManualClose) {
                    scheduleReconnect()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WebSocket failure: ${t.message}")
                listener.onError("连接失败: ${t.message}")
                if (!isManualClose) {
                    scheduleReconnect()
                }
            }
        })
    }

    fun disconnect() {
        isManualClose = true
        webSocket?.close(1000, "client disconnect")
        webSocket = null
    }

    fun sendText(message: String): Boolean {
        return webSocket?.send(message) ?: false
    }

    fun sendAudio(pcmData: ByteArray): Boolean {
        return webSocket?.send(ByteString.of(*pcmData)) ?: false
    }

    fun sendAbort() {
        sendText("""{"type":"abort"}""")
        Log.i(TAG, "Sent abort")
    }

    fun sendAudioStart() {
        sendText("""{"type":"audio_start"}""")
        Log.i(TAG, "Sent audio_start")
    }

    fun sendAudioEnd() {
        sendText("""{"type":"audio_end"}""")
        Log.i(TAG, "Sent audio_end")
    }

    fun sendIdleTalk(history: String) {
        sendText("""{"type":"idle_talk","history":"$history"}""")
        Log.i(TAG, "Sent idle_talk")
    }

    private fun handleTextMessage(text: String) {
        try {
            val json = org.json.JSONObject(text)
            when (json.optString("type")) {
                "reply" -> {
                    val visemeArr = json.optJSONArray("viseme")
                    val viseme = mutableListOf<Int>()
                    if (visemeArr != null) {
                        for (i in 0 until visemeArr.length()) {
                            viseme.add(visemeArr.optInt(i))
                        }
                    }
                    listener.onReply(
                        json.optString("text"),
                        json.optString("emotion"),
                        json.optDouble("intensity"),
                        json.optInt("emotion_duration"),
                        viseme
                    )
                }
                "error" -> {
                    listener.onError(json.optString("msg", "未知错误"))
                }
                "emotion" -> {
                    listener.onEmotion(json.optString("emotion", "happy"))
                }
                "audio_done" -> {
                    listener.onAudioDone()
                }
                "idle" -> {
                    listener.onIdle()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Parse message failed: ${e.message}", e)
        }
    }

    private fun scheduleReconnect() {
        reconnectAttempts++
        val delay = if (reconnectAttempts <= 3) 3000L else 10000L
        Log.i(TAG, "Reconnecting in ${delay}ms (attempt $reconnectAttempts)")

        Thread {
            try {
                Thread.sleep(delay)
                if (!isManualClose) {
                    connect()
                }
            } catch (e: InterruptedException) {
                // 忽略
            }
        }.start()
    }
}
