package com.zx.hiru.ble

import android.bluetooth.le.ScanCallback
import com.zx.hiru.ble.model.BleDeviceState
import com.zx.hiru.ble.model.SensorData

/**
 * BLE 连接管理接口
 */
interface BleManager {
    /**
     * 开始扫描设备
     */
    fun startScan(callback: (List<android.bluetooth.le.ScanResult>) -> Unit)

    /**
     * 停止扫描
     */
    fun stopScan()

    /**
     * 连接设备
     */
    fun connect(address: String, onConnected: () -> Unit, onDisconnected: () -> Unit, onError: (String) -> Unit)

    /**
     * 断开连接
     */
    fun disconnect()

    /**
     * 是否已连接
     */
    fun isConnected(): Boolean

    /**
     * 发送启动指令
     */
    fun sendStart(): Boolean

    /**
     * 发送停止指令
     */
    fun sendStop(): Boolean

    /**
     * 设置振动档位
     */
    fun sendVibrationLevel(level: Int): Boolean

    /**
     * 设置瞬时振动强度
     */
    fun sendVibrationIntensity(intensity: Int): Boolean

    /**
     * 设置上报间隔
     */
    fun sendReportInterval(seconds: Int): Boolean

    /**
     * 注册传感器数据回调
     */
    fun registerSensorCallback(callback: (BleDeviceState, SensorData) -> Unit)

    /**
     * 注销传感器数据回调
     */
    fun unregisterSensorCallback()
}