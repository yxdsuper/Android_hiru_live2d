package com.zx.hiru.ble.impl

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.zx.hiru.ble.BleFrameParser
import com.zx.hiru.ble.BleManager
import com.zx.hiru.ble.Crc8
import com.zx.hiru.ble.model.BleDeviceState
import com.zx.hiru.ble.model.SensorData

class BleManagerImpl(
    private val context: Context
) : BleManager {

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
    private val scanner = bluetoothAdapter?.bluetoothLeScanner
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentGatt: BluetoothGatt? = null
    private var isConnected = false
    private var scanCallback: ((List<ScanResult>) -> Unit)? = null
    private var sensorCallback: ((BleDeviceState, SensorData) -> Unit)? = null

    // Service & Characteristic UUIDs (from protocol spec)
    companion object {
        const val SERVICE_UUID = "0000FFB0-0000-1000-8000-00805F9B34FB"
        const val WRITE_CHAR_UUID = "0000FFB1-0000-1000-8000-00805F9B34FB"  // APP -> Device
        const val NOTIFY_CHAR_UUID = "0000FFB2-0000-1000-8000-00805F9B34FB" // Device -> APP
    }

    private var writeChar: android.bluetooth.BluetoothGattCharacteristic? = null
    private var notifyChar: android.bluetooth.BluetoothGattCharacteristic? = null

    // Accumulate incoming data buffer
    private val receiveBuffer = mutableListOf<Byte>()

    // Omission: Protocol constants from BleFrameParser
    private object Commands {
        const val CMD_START: Int = 0x01
        const val CMD_STOP: Int = 0x02
        const val CMD_RESTART: Int = 0x03
        const val CMD_READ_STATUS: Int = 0x04
        const val CMD_CLEAR_CACHE: Int = 0x06
        const val CMD_SET_REPORT_INTERVAL: Int = 0x07
        const val CMD_SET_VIBRATION_LEVEL: Int = 0x10
        const val CMD_SET_VIBRATION_MODE: Int = 0x11
        const val CMD_SET_VIBRATION_INSTANT: Int = 0x12

        const val RESP_ACK: Int = 0x81
        const val RESP_STATUS: Int = 0x82
        const val RESP_DATA: Int = 0x83
        const val RESP_HEARTBEAT: Int = 0x84
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt?, status: Int, newState: Int) {
            super.onConnectionStateChange(gatt, status, newState)
            if (newState == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
                isConnected = true
                gatt?.discoverServices()
            } else if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) {
                isConnected = false
                currentGatt?.close()
                currentGatt = null
                writeChar = null
                notifyChar = null
                receiveBuffer.clear()
                mainHandler.post {
                    onDisconnected?.invoke()
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt?, status: Int) {
            super.onServicesDiscovered(gatt, status)
            if (status == android.bluetooth.BluetoothGatt.GATT_SUCCESS) {
                val service = gatt?.getService(java.util.UUID.fromString(SERVICE_UUID))
                writeChar = service?.getCharacteristic(java.util.UUID.fromString(WRITE_CHAR_UUID))
                notifyChar = service?.getCharacteristic(java.util.UUID.fromString(NOTIFY_CHAR_UUID))
                notifyChar?.let { char ->
                    gatt?.setCharacteristicNotification(char, true)
                }
                mainHandler.post {
                    onConnected?.invoke()
                }
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt?,
            characteristic: android.bluetooth.BluetoothGattCharacteristic?
        ) {
            super.onCharacteristicChanged(gatt, characteristic)
            val data = characteristic?.value ?: return
            processIncomingData(data)
        }
    }

    private fun processIncomingData(data: ByteArray) {
        receiveBuffer.addAll(data.toList())

        // Look for complete frames
        while (receiveBuffer.size >= 6) { // min frame: header(1) + cmd(1) + len(1) + crc(1) + tail(1) = 5
            // Check frame header
            if (receiveBuffer[0] != BleFrameParser.FRAME_HEADER) {
                // sync: drop until we find header
                receiveBuffer.removeAt(0)
                continue
            }

            val cmd = receiveBuffer[1].toInt() and 0xFF
            val len = receiveBuffer[2].toInt() and 0xFF

            val totalFrameLen = 1 + 1 + 1 + len + 1 + 1 // header + cmd + len + data + crc + tail
            if (receiveBuffer.size < totalFrameLen) {
                // wait for more data
                break
            }

            // Extract frame
            val frame = receiveBuffer.subList(0, totalFrameLen).toByteArray()
            // Check tail
            if (frame[totalFrameLen - 1] != BleFrameParser.FRAME_TAIL) {
                receiveBuffer.removeAt(0)
                continue
            }

            // Verify CRC
            val calculatedCrc = Crc8.calculate(frame.copyOfRange(0, 1 + 1 + 1 + len))
            val expectedCrc = frame[totalFrameLen - 2].toInt() and 0xFF
            if (calculatedCrc != expectedCrc) {
                // drop bad frame
                repeat(totalFrameLen) { receiveBuffer.removeAt(0) }
                continue
            }

            // Process frame
            val dataField = frame.copyOfRange(3, 3 + len)
            when (cmd) {
                Commands.RESP_ACK -> {
                    // General acknowledgment, just log for now
                }
                Commands.RESP_STATUS -> {
                    val state = BleFrameParser.parseDeviceState(dataField)
                    sensorCallback?.let { cb ->
                        val currentSensor = getCurrentSensorData()
                        mainHandler.post {
                            cb(state, currentSensor)
                        }
                    }
                }
                Commands.RESP_DATA -> {
                    val sensor = BleFrameParser.parseSensorData(dataField)
                    sensorCallback?.let { cb ->
                        val currentState = getCurrentDeviceState()
                        mainHandler.post {
                            cb(currentState, sensor)
                        }
                    }
                }
                Commands.RESP_HEARTBEAT -> {
                    // Heartbeat, do nothing (connection tracked by BLE stack)
                }
            }

            // Remove processed frame from buffer
            repeat(totalFrameLen) { receiveBuffer.removeAt(0) }
        }
    }

    private fun getCurrentDeviceState(): BleDeviceState {
        // If we haven't received status yet, return empty
        return BleDeviceState.empty()
    }

    private fun getCurrentSensorData(): SensorData {
        return SensorData.empty()
    }

    private var onConnected: (() -> Unit)? = null
    private var onDisconnected: (() -> Unit)? = null

    override fun startScan(callback: (List<ScanResult>) -> Unit) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            callback(emptyList())
            return
        }
        this.scanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner?.startScan(null, settings, object : android.bluetooth.le.ScanCallback() {
            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                callback(results)
            }
        })
    }

    override fun stopScan() {
        scanner?.stopScan(object : android.bluetooth.le.ScanCallback() {})
        scanCallback = null
    }

    override fun connect(address: String, onConnected: () -> Unit, onDisconnected: () -> Unit, onError: (String) -> Unit) {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            onError("Bluetooth is not enabled")
            return
        }
        disconnect()
        this.onConnected = onConnected
        this.onDisconnected = onDisconnected
        val device = bluetoothAdapter.getRemoteDevice(address)
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            onError("Bluetooth connect permission required")
            return
        }
        currentGatt = device.connectGatt(context, false, gattCallback)
    }

    override fun disconnect() {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        currentGatt?.disconnect()
        currentGatt?.close()
        currentGatt = null
        isConnected = false
        writeChar = null
        notifyChar = null
        receiveBuffer.clear()
    }

    override fun isConnected(): Boolean {
        return isConnected && currentGatt != null
    }

    override fun sendStart(): Boolean {
        return sendCommand(BleFrameParser.pack(Commands.CMD_START))
    }

    override fun sendStop(): Boolean {
        return sendCommand(BleFrameParser.pack(Commands.CMD_STOP))
    }

    override fun sendVibrationLevel(level: Int): Boolean {
        val clamped = level.coerceIn(0, 9)
        return sendCommand(BleFrameParser.pack(Commands.CMD_SET_VIBRATION_LEVEL, clamped))
    }

    override fun sendVibrationIntensity(intensity: Int): Boolean {
        val clamped = intensity.coerceIn(0, 100)
        return sendCommand(BleFrameParser.pack(Commands.CMD_SET_VIBRATION_INSTANT, clamped))
    }

    override fun sendReportInterval(seconds: Int): Boolean {
        val clamped = seconds.coerceIn(1, 255)
        return sendCommand(BleFrameParser.pack(Commands.CMD_SET_REPORT_INTERVAL, clamped))
    }

    private fun sendCommand(frame: ByteArray): Boolean {
        val gatt = currentGatt ?: return false
        val char = writeChar ?: return false
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        char.value = frame
        return gatt.writeCharacteristic(char)
    }

    override fun registerSensorCallback(callback: (BleDeviceState, SensorData) -> Unit) {
        this.sensorCallback = callback
    }

    override fun unregisterSensorCallback() {
        this.sensorCallback = null
    }
}
