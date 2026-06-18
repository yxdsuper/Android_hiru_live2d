package com.zx.hiru.ble.model

/**
 * BLE 传感器数据 (虚拟飞机杯)
 */
data class SensorData(
    val contractionFreq: Int,    // 收缩频率 次/分钟
    val avgIntensity: Float,    // 平均力度 0-100.0
    val peakIntensity: Float,   // 峰值力度 0-100.0
    val contractionCount: Int   // 累计收缩次数
) {
    companion object {
        fun empty(): SensorData = SensorData(0, 0f, 0f, 0)
    }
}