package com.example.toycup.ble

/**
 * CRC8 校验 (同 Hiru 协议)
 * 多项式: 0x31, 初始值: 0x00
 */
object Crc8 {
    private val crcTable = ByteArray(256)

    init {
        for (i in 0..255) {
            var crc = i
            for (j in 0..7) {
                crc = if ((crc and 0x80) != 0) {
                    (crc shl 1) xor 0x31
                } else {
                    crc shl 1
                }
                crc = crc and 0xFF
            }
            crcTable[i] = crc.toByte()
        }
    }

    fun calculate(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crcTable[(crc xor b.toInt()) and 0xFF].toInt()
        }
        return crc and 0xFF
    }
}
