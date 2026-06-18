package com.zx.hiru.ble.model

/**
 * BLE 设备状态
 */
data class BleDeviceState(
    val isRunning: Boolean,      // 是否正在运行
    val batteryPercent: Int,    // 电量百分比 0-100
    val errorCode: Int          // 0 表示无故障
) {
    companion object {
        fun empty(): BleDeviceState = BleDeviceState(false, 0, 0)
    }
}