package com.zx.hiru.rtc

import android.util.Log

/**
 * LLM 输出解析器：解析 emotion#content 格式
 * 实时流式分片解析，支持表情标签在文本前或嵌入文本中
 */
class EmotionParser(private val callback: EmotionCallback) {

    companion object {
        private const val TAG = "EmotionParser"
        private val VALID_EMOTIONS = setOf(
            "funny", "sad", "happy", "surprise", "thinking", "neutral"
        )
    }

    private var currentEmotion: String? = null
    private val textBuffer = StringBuilder()
    private var hasParsedEmotion = false

    interface EmotionCallback {
        fun onEmotion(emotion: String)
        fun onText(text: String)
    }

    /**
     * 喂入 LLM 流式分片文本，实时解析
     * @param chunk LLM 输出的一个分片（可能包含完整或部分 emotion#content）
     */
    fun feed(chunk: String) {
        textBuffer.append(chunk)
        val fullText = textBuffer.toString()

        // 尝试解析 emotion# 前缀
        if (!hasParsedEmotion && fullText.contains("#")) {
            val hashIndex = fullText.indexOf("#")
            val possibleEmotion = fullText.substring(0, hashIndex).trim()

            if (possibleEmotion.isNotEmpty() && VALID_EMOTIONS.contains(possibleEmotion.lowercase())) {
                currentEmotion = possibleEmotion.lowercase()
                hasParsedEmotion = true
                callback.onEmotion(currentEmotion!!)
                Log.i(TAG, "Emotion parsed: $currentEmotion")

                // 剩余的播报文本
                val remaining = fullText.substring(hashIndex + 1)
                if (remaining.isNotEmpty()) {
                    textBuffer.clear()
                    textBuffer.append(remaining)
                    callback.onText(remaining)
                } else {
                    textBuffer.clear()
                }
                return
            }
        }

        // 已解析过 emotion，后续内容直接作为播报文本
        if (hasParsedEmotion) {
            callback.onText(chunk)
        }
    }

    /**
     * 重置解析器（新一轮对话）
     */
    fun reset() {
        currentEmotion = null
        textBuffer.clear()
        hasParsedEmotion = false
    }

    /**
     * 获取当前表情（未解析时返回默认）
     */
    fun getCurrentEmotion(): String = currentEmotion ?: "neutral"
}
