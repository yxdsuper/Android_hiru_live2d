package com.example.toycup.model

/**
 * 设备状态
 */
data class DeviceState(
    val isRunning: Boolean = false,
    val batteryPercent: Int = 100,
    val errorCode: Int = 0
)