package com.zx.hiru.domain.usecase

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.zx.live2d.LAppDefine
import com.zx.live2d.LAppLive2DManager

/**
 * 动作 UseCase
 *
 * 管理 Live2D 动作触发
 *
 * 注意：此 UseCase 依赖 live2d 模块的 LAppLive2DManager，属于基础设施依赖
 * LAppLive2DManager 是单例，必须在 GL Surface 创建后才能使用
 */
class MotionUseCase {
    companion object {
        private const val TAG = "MotionUseCase"
        private const val THINKING_MOTION_INDEX = 0
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isThinkingMotionPlaying = false
    private var isIdleMotionPlaying = false

    /**
     * Live2D 是否已就绪
     * 需要 CubismFramework 已初始化 + 模型已加载完成
     */
    private val isLive2DReady: Boolean
        get() = try {
            val manager = LAppLive2DManager.getInstance()
            manager.loadState == LAppLive2DManager.LoadState.READY && manager.modelNum > 0
        } catch (e: Exception) {
            false
        }

    /**
     * 开始思考动作（循环播放）
     */
    fun startThinkingMotion() {
        if (isThinkingMotionPlaying) return
        isIdleMotionPlaying = false  // 停止待机循环
        isThinkingMotionPlaying = true
        playThinkingMotionLoop()
    }

    /**
     * 停止思考动作，并衔接待机动作避免姿势复位（闪）
     */
    fun stopThinkingMotion() {
        isThinkingMotionPlaying = false
        startIdleMotion()
    }

    /**
     * 开始待机动作（循环播放），用于说话/空闲时保持自然姿态，
     * 避免动作空窗导致模型瞬间复位到默认姿势。
     */
    fun startIdleMotion() {
        if (isIdleMotionPlaying) return
        isIdleMotionPlaying = true
        playIdleMotionLoop()
    }

    /**
     * 停止待机动作
     */
    fun stopIdleMotion() {
        isIdleMotionPlaying = false
    }

    private fun playIdleMotionLoop() {
        if (!isIdleMotionPlaying) return
        try {
            if (!isLive2DReady) {
                mainHandler.postDelayed({ playIdleMotionLoop() }, 100)
                return
            }
            val model = LAppLive2DManager.getInstance().models.firstOrNull() ?: return
            if (model.modelSetting.getMotionCount(LAppDefine.MotionGroup.IDLE.id) == 0) {
                isIdleMotionPlaying = false
                return
            }
            model.startMotion(
                LAppDefine.MotionGroup.IDLE.id,
                0,
                LAppDefine.Priority.IDLE.priority,
                { _ ->
                    if (isIdleMotionPlaying) {
                        mainHandler.post { playIdleMotionLoop() }
                    }
                },
                null
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play idle motion: ${e.message}")
            if (isIdleMotionPlaying) {
                mainHandler.postDelayed({ playIdleMotionLoop() }, 100)
            }
        }
    }

    /**
     * 播放情绪表情
     *
     * 后端返回的 emotion（funny/sad/happy/surprise/thinking）映射到模型的 Expression。
     * 仅切换表情，不播放 TapBody 肢体动作——因为部分模型的肢体动作含嘴部关键帧，
     * 会覆盖说话时的口型同步。
     */
    fun playEmotionMotion(action: String) {
        try {
            if (!isLive2DReady) return
            val manager = LAppLive2DManager.getInstance()
            val model = manager.models.firstOrNull() ?: return

            // 设置表情（Expression 不含嘴部开合，不影响口型同步）
            val expressionName = emotionExpressionMap[action]
            if (expressionName != null && model.expressions.containsKey(expressionName)) {
                model.setExpression(expressionName)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play emotion: ${e.message}")
        }
    }

    private fun playThinkingMotionLoop() {
        if (!isThinkingMotionPlaying) return

        try {
            if (!isLive2DReady) {
                mainHandler.postDelayed({ playThinkingMotionLoop() }, 100)
                return
            }

            val manager = LAppLive2DManager.getInstance()
            val models = manager.models
            if (models.isEmpty()) {
                mainHandler.postDelayed({ playThinkingMotionLoop() }, 100)
                return
            }

            val model = models[0]
            if (model.modelSetting.getMotionCount(LAppDefine.MotionGroup.TAP_BODY.id) == 0) {
                return
            }

            model.startMotion(
                LAppDefine.MotionGroup.TAP_BODY.id,
                THINKING_MOTION_INDEX,
                LAppDefine.Priority.NORMAL.priority,
                { _ ->
                    if (isThinkingMotionPlaying) {
                        mainHandler.post { playThinkingMotionLoop() }
                    }
                },
                null
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play thinking motion: ${e.message}")
            if (isThinkingMotionPlaying) {
                mainHandler.postDelayed({ playThinkingMotionLoop() }, 100)
            }
        }
    }

    /**
     * 后端 emotion → 模型表情名映射
     * 后端 LLM 仅返回：funny / sad / happy / surprise / thinking
     * 模型可用表情：expression1 ~ expression5
     */
    private val emotionExpressionMap = mapOf(
        "happy" to "expression1",
        "sad" to "expression2",
        "surprise" to "expression3",
        "thinking" to "expression4",
        "funny" to "expression5"
    )
}
