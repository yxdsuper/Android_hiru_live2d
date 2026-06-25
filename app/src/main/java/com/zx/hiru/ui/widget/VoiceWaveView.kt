package com.zx.hiru.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.sin

/**
 * 语音声波动画 View（类似豆包语音的跳动柱状条）
 *
 * - 监听态：根据实时音量 [amplitude] 跳动
 * - 说话态：持续做正弦波动画
 * - 空闲态：柱子收缩为最小高度
 */
class VoiceWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val BAR_COUNT = 5          // 柱子数量
        private const val MIN_HEIGHT_RATIO = 0.15f // 最小高度占比
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val barRect = RectF()

    // 每根柱子当前高度比例 [0,1]
    private val levels = FloatArray(BAR_COUNT) { MIN_HEIGHT_RATIO }
    // 目标高度比例，由音量驱动
    private val targets = FloatArray(BAR_COUNT) { MIN_HEIGHT_RATIO }

    // 0 空闲 / 1 监听 / 2 说话
    var mode: Int = 0
        set(value) {
            field = value
            if (value == 0) {
                for (i in targets.indices) targets[i] = MIN_HEIGHT_RATIO
            }
            ensureAnimating(value != 0)
            invalidate()
        }

    // 实时音量 [0,1]，监听态使用
    var amplitude: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
        }

    private var waveAnimator: ValueAnimator? = null
    private var phase = 0f

    fun setBarColor(color: Int) {
        paint.color = color
        invalidate()
    }

    private fun ensureAnimating(start: Boolean) {
        if (start) {
            if (waveAnimator?.isRunning == true) return
            waveAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    updateLevels()
                    invalidate()
                }
                start()
            }
        } else {
            waveAnimator?.cancel()
            waveAnimator = null
        }
    }

    private fun updateLevels() {
        for (i in 0 until BAR_COUNT) {
            when (mode) {
                1 -> {
                    // 监听态：以音量为基准，叠加轻微相位波动
                    val wave = (sin(phase + i * 0.9f) * 0.15f + 0.85f)
                    targets[i] = max(MIN_HEIGHT_RATIO, amplitude * wave)
                }
                2 -> {
                    // 说话态：持续正弦波动
                    val wave = (sin(phase * 1.6f + i * 0.7f) * 0.5f + 0.5f)
                    targets[i] = max(MIN_HEIGHT_RATIO, wave)
                }
                else -> targets[i] = MIN_HEIGHT_RATIO
            }
            // 平滑过渡
            levels[i] += (targets[i] - levels[i]) * 0.35f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val gap = w / (BAR_COUNT * 2f + 1f)
        val barWidth = gap
        val radius = barWidth / 2f

        for (i in 0 until BAR_COUNT) {
            val barHeight = max(h * MIN_HEIGHT_RATIO, h * levels[i])
            val left = gap + i * (barWidth + gap)
            val top = (h - barHeight) / 2f
            barRect.set(left, top, left + barWidth, top + barHeight)
            canvas.drawRoundRect(barRect, radius, radius, paint)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        waveAnimator?.cancel()
        waveAnimator = null
    }
}
