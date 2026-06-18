package com.zx.hiru.ble

import com.zx.hiru.ble.model.BleDeviceState
import com.zx.hiru.ble.model.SensorData
import kotlinx.coroutines.flow.StateFlow

/**
 * BLE 数据仓库接口
 */
interface BleRepository {
    /**
     * 连接状态 Flow
     */
    val connectedState: StateFlow<Boolean>

    /**
     * 当前设备状态 Flow
     */
    val deviceState: StateFlow<BleDeviceState>

    /**
     * 当前传感器数据 Flow
     */
    val sensorData: StateFlow<SensorData>

    /**
     * 开始扫描
     */
    fun startScan()

    /**
     * 停止扫描
     */
    fun stopScan()

    /**
     * 连接设备
     */
    suspend fun connect(address: String): Result<Unit>

    /**
     * 断开连接
     */
    fun disconnect()

    /**
     * 触发振动根据情感
     */
    fun triggerVibration(emotion: String, explicitIntensity: Int?): Boolean
}