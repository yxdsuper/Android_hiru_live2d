package com.example.toycup.model

/**
 * 传感器数据 (虚拟)
 */
data class SensorData(
    val contractionFreq: Int = 0,    // 收缩频率 次/分钟
    val avgIntensity: Float = 0f,  // 平均力度 0-100
    val peakIntensity: Float = 0f,  // 峰值力度 0-100
    val contractionCount: Int = 0   // 累计收缩次数
)