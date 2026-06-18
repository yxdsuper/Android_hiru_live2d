package com.zx.hiru.domain.model

/**
 * 对话响应模型
 *
 * 注意：这是领域层的模型，请使用 AiResponse.SystemBackContent 转换
 */
data class ChatResponse(
    val text: String,
    val tone: String?,
    val action: String?,
    val vibration: Int?,  // 显式指定振动强度 0-100，如果null则根据tone/emotion映射
    val isValid: Boolean = true,
    val memory: String? = null
)

/**
 * 将 AiResponse.SystemBackContent 转换为 ChatResponse
 */
fun com.zx.hiru.ai.AiResponse.SystemBackContent.toChatResponse(): ChatResponse {
    return ChatResponse(
        text = text ?: "",
        tone = tone,
        action = action,
        vibration = vibration,
        isValid = is_valid,
        memory = memory
    )
}