package com.zx.hiru.ble

import com.zx.hiru.ble.model.BleDeviceState
import com.zx.hiru.ble.model.SensorData

/**
 * BLE 帧解析器
 */
object BleFrameParser {
    const val FRAME_HEADER: Byte = 0xAA.toByte()
    const val FRAME_TAIL: Byte = 0xBB.toByte()
    const val MAX_DATA_LENGTH = 239

    /**
     * 打包指令帧
     * 最大单帧244 字节，数据域最大239 字节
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
     * 打包指令帧（单字节指令）
     */
    fun pack(cmd: Int, value: Int): ByteArray {
        return pack(cmd, byteArrayOf(value.toByte()))
    }

    fun pack(cmd: Int): ByteArray {
        return pack(cmd, byteArrayOf())
    }

    /**
     * 解析设备状态上�?(0x82)
     * 固定 4 字节:
     * byte 0: 运行状�?(0=停机 1=运行 2=暂停 3=异常)
     * byte 1: 电量百分�?0-100
     * bytes 2-3: 故障�?(little-endian)
     */
    fun parseDeviceState(data: ByteArray): BleDeviceState {
        require(data.size == 4) { "Device state must be 4 bytes" }
        val running = data[0].toInt() != 0
        val battery = data[1].toInt() and 0xFF
        val errorCode = (data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)
        return BleDeviceState(running, battery, errorCode)
    }

    /**
     * 解析传感器数据上�?(0x83) - 虚拟飞机�?     * 固定 8 字节:
     * bytes 0-1: 收缩频率 (little-endian) �?分钟 0-1000
     * bytes 2-3: 平均力度 (x10) 0-1000 �?0.0-100.0
     * bytes 4-5: 峰值力�?(x10) 0-1000 �?0.0-100.0
     * bytes 6-7: 累计收缩计数 (little-endian)
     */
    fun parseSensorData(data: ByteArray): SensorData {
        require(data.size == 8) { "Sensor data must be 8 bytes" }
        val freq = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
        val avgInt = (data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)
        val peakInt = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val count = (data[6].toInt() and 0xFF) or ((data[7].toInt() and 0xFF) shl 8)
        return SensorData(
            contractionFreq = freq,
            avgIntensity = avgInt / 10f,
            peakIntensity = peakInt / 10f,
            contractionCount = count
        )
    }

    /**
     * 解析通用应答 (0x81)
     * @return 状态码 0=成功
     */
    fun parseGeneralAck(data: ByteArray): Int {
        require(data.size == 1) { "General ack must be 1 byte" }
        return data[0].toInt() and 0xFF
    }
}
