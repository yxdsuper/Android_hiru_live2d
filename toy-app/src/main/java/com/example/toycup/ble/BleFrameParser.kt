package com.example.toycup.ble

import com.example.toycup.model.DeviceState
import com.example.toycup.model.SensorData

/**
 * BLE 帧打包/解包 (和 Hiru 使用相同协议)
 */
object BleFrameParser {
    const val FRAME_HEADER: Byte = 0xAA.toByte()
    const val FRAME_TAIL: Byte = 0xBB.toByte()
    const val MAX_DATA_LENGTH = 239

    /**
     * 打包指令帧
     */
    fun pack(cmd: Int, data: ByteArray): ByteArray {
        val len = data.size
        require(len <= MAX_DATA_LENGTH) { "Data too long: $len > $MAX_DATA_LENGTH" }

        val frame = ByteArray(1 + 1 + 1 + len + 1 + 1)
        var offset = 0
        frame[offset++] = FRAME_HEADER
        frame[offset++] = cmd.toByte()
        frame[offset++] = len.toByte()
        data.copyInto(frame, offset)
        offset += len
        val crc = Crc8.calculate(frame.copyOfRange(0, offset))
        frame[offset++] = crc.toByte()
        frame[offset++] = FRAME_TAIL
        return frame
    }

    /**
     * 打包空指令
     */
    fun pack(cmd: Int): ByteArray {
        return pack(cmd, byteArrayOf())
    }

    /**
     * 打包单字节指令
     */
    fun pack(cmd: Int, value: Int): ByteArray {
        return pack(cmd, byteArrayOf(value.toByte()))
    }

    /**
     * 打包设备状态上报 (0x82)
     */
    fun packDeviceState(state: DeviceState): ByteArray {
        val data = byteArrayOf(
            (if (state.isRunning) 1 else 0).toByte(),
            state.batteryPercent.toByte(),
            (state.errorCode and 0xFF).toByte(),
            ((state.errorCode shr 8) and 0xFF).toByte()
        )
        return pack(0x82, data)
    }

    /**
     * 打包传感器数据上报 (0x83)
     */
    fun packSensorData(data: SensorData): ByteArray {
        val freq = data.contractionFreq
        val avg = (data.avgIntensity * 10).toInt()
        val peak = (data.peakIntensity * 10).toInt()
        val count = data.contractionCount
        val dataBytes = byteArrayOf(
            (freq and 0xFF).toByte(),
            ((freq shr 8) and 0xFF).toByte(),
            (avg and 0xFF).toByte(),
            ((avg shr 8) and 0xFF).toByte(),
            (peak and 0xFF).toByte(),
            ((peak shr 8) and 0xFF).toByte(),
            (count and 0xFF).toByte(),
            ((count shr 8) and 0xFF).toByte()
        )
        return pack(0x83, dataBytes)
    }
}