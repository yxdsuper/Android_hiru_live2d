package com.zx.hiru.domain.usecase

import com.zx.hiru.ble.BleRepository

/**
 * BLE 互动用例
 * 协调 AI 情感 -> BLE 振动联动
 */
class BleInteractionUseCase(
    private val bleRepository: BleRepository
) {

    /**
     * 根据 AI 情感触发振动
     * @param emotion 情感标签
     * @param explicitIntensity 显式指定强度 (null 表示按情感映射)
     */
    operator fun invoke(emotion: String, explicitIntensity: Int?): Boolean {
        return bleRepository.triggerVibration(emotion, explicitIntensity)
    }

    /**
     * 是否已连接设备
     */
    fun isConnected(): Boolean {
        return bleRepository.connectedState.value
    }
}