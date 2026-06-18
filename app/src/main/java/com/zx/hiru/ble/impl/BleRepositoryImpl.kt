package com.zx.hiru.ble.impl

import com.zx.hiru.ble.BleManager
import com.zx.hiru.ble.BleRepository
import com.zx.hiru.ble.model.BleDeviceState
import com.zx.hiru.ble.model.SensorData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class BleRepositoryImpl(
    private val bleManager: BleManager
) : BleRepository {

    private val _connectedState = MutableStateFlow(false)
    override val connectedState: StateFlow<Boolean> = _connectedState.asStateFlow()

    private val _deviceState = MutableStateFlow(BleDeviceState.empty())
    override val deviceState: StateFlow<BleDeviceState> = _deviceState.asStateFlow()

    private val _sensorData = MutableStateFlow(SensorData.empty())
    override val sensorData: StateFlow<SensorData> = _sensorData.asStateFlow()

    init {
        bleManager.registerSensorCallback { state, sensor ->
            _deviceState.update { state }
            _sensorData.update { sensor }
        }
    }

    override fun startScan() {
        bleManager.startScan { }
    }

    override fun stopScan() {
        bleManager.stopScan()
    }

    override suspend fun connect(address: String): Result<Unit> = suspendCancellableCoroutine { cont ->
        bleManager.connect(address,
            onConnected = {
                _connectedState.update { true }
                // After connected, send start command and set default report interval 2s
                bleManager.sendStart()
                bleManager.sendReportInterval(2)
                if (cont.isActive) {
                    cont.resume(Result.success(Unit))
                }
            },
            onDisconnected = {
                _connectedState.update { false }
                _deviceState.update { BleDeviceState.empty() }
                _sensorData.update { SensorData.empty() }
            },
            onError = { err ->
                _connectedState.update { false }
                if (cont.isActive) {
                    cont.resume(Result.failure(Exception(err)))
                }
            }
        )
    }

    override fun disconnect() {
        bleManager.disconnect()
        _connectedState.update { false }
        _deviceState.update { BleDeviceState.empty() }
        _sensorData.update { SensorData.empty() }
    }

    // Emotion to intensity mapping
    private fun emotionToIntensity(emotion: String): Int {
        return when (emotion.lowercase()) {
            "happy", "excited" -> (70..90).random()
            "surprised", "amazed" -> (60..80).random()
            "angry" -> (40..60).random()
            "sad" -> (20..40).random()
            "neutral", "calm" -> (30..50).random()
            else -> 50 // default medium
        }
    }

    override fun triggerVibration(emotion: String, explicitIntensity: Int?): Boolean {
        if (!bleManager.isConnected()) return false
        val intensity = explicitIntensity ?: emotionToIntensity(emotion)
        return bleManager.sendVibrationIntensity(intensity)
    }
}