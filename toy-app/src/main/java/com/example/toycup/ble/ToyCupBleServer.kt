package com.example.toycup.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import com.example.toycup.model.DeviceState
import com.example.toycup.model.SensorData
import java.util.UUID

class ToyCupBleServer(
    private val context: Context
) {

    companion object {
        // Same UUIDs as protocol spec
        val SERVICE_UUID: UUID = UUID.fromString("0000FFB0-0000-1000-8000-00805F9B34FB")
        val WRITE_CHAR_UUID: UUID = UUID.fromString("0000FFB1-0000-1000-8000-00805F9B34FB")
        val NOTIFY_CHAR_UUID: UUID = UUID.fromString("0000FFB2-0000-1000-8000-00805F9B34FB")
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
    private var advertiser = bluetoothAdapter?.bluetoothLeAdvertiser

    private var bluetoothGattServer: android.bluetooth.BluetoothGattServer? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null

    // Protocol commands
    private object Commands {
        const val CMD_START: Int = 0x01
        const val CMD_STOP: Int = 0x02
        const val CMD_RESTART: Int = 0x03
        const val CMD_READ_STATUS: Int = 0x04
        const val CMD_CLEAR_CACHE: Int = 0x06
        const val CMD_SET_REPORT_INTERVAL: Int = 0x07
        const val CMD_SET_VIBRATION_LEVEL: Int = 0x10
        const val CMD_SET_VIBRATION_INSTANT: Int = 0x12

        const val RESP_ACK: Int = 0x81
        const val RESP_STATUS: Int = 0x82
        const val RESP_DATA: Int = 0x83
        const val RESP_HEARTBEAT: Int = 0x84

        const val ACK_SUCCESS: Int = 0x00
    }

    private var currentDeviceState = DeviceState(
        isRunning = false,
        batteryPercent = 100,
        errorCode = 0
    )

    private var currentSensorData = SensorData(
        contractionFreq = 0,
        avgIntensity = 0f,
        peakIntensity = 0f,
        contractionCount = 0
    )

    private var currentVibrationLevel = 0
    private var reportIntervalSeconds = 2

    private var connectedDevice: BluetoothDevice? = null
    private var isAdvertising = false

    /**
     * 开始广播
     */
    fun startAdvertise() {
        if (bluetoothAdapter == null) return
        if (!bluetoothAdapter.isEnabled) return
        if (isAdvertising) return

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true)
            .build()

        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .setIncludeDeviceName(true)
            .build()

        advertiser?.startAdvertising(settings, data, advertiseCallback)
        isAdvertising = true

        // Open GATT server
        bluetoothGattServer = bluetoothManager.openGattServer(context, gattServerCallback)
        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        // Write characteristic: APP -> Device
        writeChar = BluetoothGattCharacteristic(
            WRITE_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE
        )
        service.addCharacteristic(writeChar!!)

        // Notify characteristic: Device -> APP
        notifyChar = BluetoothGattCharacteristic(
            NOTIFY_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        service.addCharacteristic(notifyChar!!)

        bluetoothGattServer?.addService(service)
    }

    /**
     * 停止广播
     */
    fun stopAdvertise() {
        isAdvertising = false
        advertiser?.stopAdvertising(advertiseCallback)
        connectedDevice?.let { bluetoothGattServer?.cancelConnection(it) }
        bluetoothGattServer?.close()
        connectedDevice = null
        bluetoothGattServer = null
    }

    /**
     * 是否正在广播
     */
    fun isAdvertising(): Boolean = isAdvertising

    /**
     * 更新传感器数据 (虚拟模拟)
     */
    fun updateSensorData(sensorData: SensorData) {
        currentSensorData = sensorData
        notifyCurrentData()
    }

    /**
     * 更新设备状态
     */
    fun updateDeviceState(deviceState: DeviceState) {
        currentDeviceState = deviceState
        notifyCurrentStatus()
    }

    private fun notifyCurrentStatus() {
        val device = connectedDevice ?: return
        val char = notifyChar ?: return
        val frame = BleFrameParser.packDeviceState(currentDeviceState)
        char.value = frame
        bluetoothGattServer?.notifyCharacteristicChanged(device, char, true)
    }

    private fun notifyCurrentData() {
        val device = connectedDevice ?: return
        val char = notifyChar ?: return
        val frame = BleFrameParser.packSensorData(currentSensorData)
        char.value = frame
        bluetoothGattServer?.notifyCharacteristicChanged(device, char, true)
    }

    private fun sendAck(device: BluetoothDevice, status: Int) {
        val char = notifyChar ?: return
        val frame = BleFrameParser.pack(Commands.RESP_ACK, status)
        char.value = frame
        bluetoothGattServer?.notifyCharacteristicChanged(device, char, true)
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            super.onStartFailure(errorCode)
            // Log error
        }

        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            super.onStartSuccess(settingsInEffect)
        }
    }

    private val gattServerCallback = object : android.bluetooth.BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice?, status: Int, newState: Int) {
            super.onConnectionStateChange(device, status, newState)
            if (newState == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
                connectedDevice = device
            } else if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) {
                connectedDevice = null
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice?,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic?,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            super.onCharacteristicWriteRequest(
                device,
                requestId,
                characteristic,
                preparedWrite,
                responseNeeded,
                offset,
                value
            )
            if (characteristic?.uuid != WRITE_CHAR_UUID || value == null) {
                return
            }

            // Process incoming frame
            processIncomingFrame(value) { ackStatus ->
                device?.let { sendAck(it, ackStatus) }
            }
            bluetoothGattServer?.sendResponse(device, requestId, android.bluetooth.BluetoothGatt.GATT_SUCCESS, 0, null)
        }
    }

    private fun processIncomingFrame(frame: ByteArray, onAck: (Int) -> Unit) {
        if (frame.size < 5) return // Minimum frame size: 1+1+1+1+1=5

        // Check frame header/tail
        if (frame[0] != BleFrameParser.FRAME_HEADER) return
        if (frame[frame.lastIndex] != BleFrameParser.FRAME_TAIL) return

        val cmd = frame[1].toInt() and 0xFF
        val len = frame[2].toInt() and 0xFF

        // Check CRC
        val calculatedCrc = Crc8.calculate(frame.copyOfRange(0, 3 + len))
        val expectedCrc = frame[3 + len].toInt() and 0xFF
        if (calculatedCrc != expectedCrc) return

        val data = frame.copyOfRange(3, 3 + len)

        when (cmd) {
            Commands.CMD_START -> {
                currentDeviceState = currentDeviceState.copy(isRunning = true)
                // Reset counter on start
                currentSensorData = currentSensorData.copy(contractionCount = 0)
                onAck(Commands.ACK_SUCCESS)
                notifyCurrentStatus()
                notifyCurrentData()
            }
            Commands.CMD_STOP -> {
                currentDeviceState = currentDeviceState.copy(isRunning = false)
                onAck(Commands.ACK_SUCCESS)
                notifyCurrentStatus()
            }
            Commands.CMD_CLEAR_CACHE -> {
                currentSensorData = currentSensorData.copy(contractionCount = 0)
                onAck(Commands.ACK_SUCCESS)
            }
            Commands.CMD_SET_REPORT_INTERVAL -> {
                if (data.isNotEmpty()) {
                    reportIntervalSeconds = data[0].toInt() and 0xFF
                    onAck(Commands.ACK_SUCCESS)
                }
            }
            Commands.CMD_SET_VIBRATION_LEVEL -> {
                if (data.isNotEmpty()) {
                    currentVibrationLevel = data[0].toInt() and 0xFF
                    // Hardware would set motor speed here
                    onAck(Commands.ACK_SUCCESS)
                }
            }
            Commands.CMD_SET_VIBRATION_INSTANT -> {
                if (data.isNotEmpty()) {
                    val intensity = data[0].toInt() and 0xFF
                    // Hardware would do instant vibration here
                    onAck(Commands.ACK_SUCCESS)
                    // For simulation: update simulated intensity
                    currentSensorData = currentSensorData.copy(
                        avgIntensity = intensity.toFloat(),
                        peakIntensity = intensity.toFloat()
                    )
                    notifyCurrentData()
                }
            }
            Commands.CMD_READ_STATUS -> {
                onAck(Commands.ACK_SUCCESS)
                notifyCurrentStatus()
            }
        }
    }
}