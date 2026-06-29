package com.zx.hiru.rtc

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Silero VAD 神经网络语音活动检测。
 *
 * 用 ONNX Runtime 本地推理，区分人声与噪音（键盘、敲击、环境噪音等），
 * 无需手调能量/过零率阈值。模型文件：assets/silero_vad.onnx（约 1.8MB）。
 *
 * 输入：16kHz 单声道，512 采样/帧（32ms）。
 * 输出：is_speech 概率 0~1。
 */
class SileroVad(context: Context) {

    companion object {
        private const val TAG = "SileroVad"
        const val SAMPLE_RATE = 16000
        const val WINDOW_SIZE = 512        // Silero v5 固定窗口（16kHz）
        private const val MODEL_FILE = "silero_vad.onnx"
        // state 张量形状：[2, 1, 128]
        private const val STATE_DIM = 128
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null

    // 循环状态张量（LSTM hidden/cell state）
    private var state = FloatArray(2 * 1 * STATE_DIM)
    private val srArray = longArrayOf(SAMPLE_RATE.toLong())

    var isAvailable = false
        private set
    private var diagLogged = false

    init {
        try {
            val modelBytes = context.assets.open(MODEL_FILE).use { it.readBytes() }
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
            }
            session = env.createSession(modelBytes, opts)
            isAvailable = true
            // 诊断：打印输入输出名称
            Log.i(TAG, "Silero VAD model loaded")
            Log.i(TAG, "  inputs: ${session!!.inputNames}")
            Log.i(TAG, "  outputs: ${session!!.outputNames}")
        } catch (e: Exception) {
            isAvailable = false
            Log.e(TAG, "Failed to load Silero VAD model: ${e.message}", e)
        }
    }

    /**
     * 对一帧 512 采样的 PCM（float, -1~1）推理，返回 is_speech 概率。
     * 失败或模型不可用时返回 -1。
     */
    fun predict(samples: FloatArray): Float {
        val s = session ?: return -1f
        if (samples.size != WINDOW_SIZE) return -1f
        try {
            val input = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(samples), longArrayOf(1, WINDOW_SIZE.toLong())
            )
            val stateTensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(state), longArrayOf(2, 1, STATE_DIM.toLong())
            )
            val srTensor = OnnxTensor.createTensor(
                env, LongBuffer.wrap(srArray), longArrayOf(1)
            )

            val inputs = mapOf(
                "input" to input,
                "state" to stateTensor,
                "sr" to srTensor
            )

            s.run(inputs).use { result ->
                // 首次诊断：打印输出详情
                if (!diagLogged) {
                    diagLogged = true
                    val outNames = s.outputNames.toList()
                    Log.i(TAG, "session outputNames: $outNames")
                    for (i in 0 until result.size()) {
                        val v = result[i].value
                        val name = outNames.getOrElse(i) { "?" }
                        Log.i(TAG, "  result[$i]: name=$name class=${v?.javaClass?.simpleName} value=$v")
                    }
                }

                // 用名称取输出，避免顺序问题
                val outputIdx = s.outputNames.toList().indexOf("output").let { if (it >= 0) it else 0 }
                val outputTensor = result[outputIdx]
                @Suppress("UNCHECKED_CAST")
                val outputVal = outputTensor.value
                val prob = when (outputVal) {
                    is Array<*> -> {
                        when (val inner = outputVal[0]) {
                            is FloatArray -> inner[0]
                            is Array<*> -> (inner[0] as FloatArray)[0]
                            else -> -1f
                        }
                    }
                    is FloatArray -> outputVal[0]
                    else -> -1f
                }

                // 更新循环状态：用名称取 stateN
                val stateIdx = s.outputNames.toList().indexOf("stateN").let { if (it >= 0) it else 1 }
                val stateNOut = result[stateIdx]
                @Suppress("UNCHECKED_CAST")
                val stateVal = stateNOut.value
                when (stateVal) {
                    is Array<*> -> {
                        var idx = 0
                        for (a in 0 until 2) {
                            val layer = stateVal[a] as Array<*>
                            for (b in 0 until 1) {
                                val row = layer[b] as FloatArray
                                for (c in 0 until STATE_DIM) {
                                    if (idx < state.size) state[idx++] = row[c]
                                }
                            }
                        }
                    }
                    is FloatArray -> {
                        System.arraycopy(stateVal, 0, state, 0, minOf(stateVal.size, state.size))
                    }
                }

                // 只关闭输入张量，输出张量由 result.use 自动关闭
                input.close()
                stateTensor.close()
                srTensor.close()
                return prob
            }
        } catch (e: Exception) {
            Log.w(TAG, "VAD predict failed: ${e.message}")
            return -1f
        }
    }

    /** 重置循环状态（新一轮对话开始时调用） */
    fun reset() {
        state = FloatArray(2 * 1 * STATE_DIM)
    }

    fun close() {
        try {
            session?.close()
        } catch (_: Exception) {
        }
    }
}
