package com.zx.hiru.rtc

/**
 * 无内存分配的环形音频缓冲区。
 *
 * 预分配固定大小 ByteArray，通过读写指针循环写入/读取。
 * 避免在音频处理路径上做 ByteArray += 拼接和 copyOfRange，消除 GC 抖动。
 *
 * 线程安全：仅限单写单读场景（生产者-消费者），不适用于多线程并发。
 */
class RingAudioBuffer(private val capacity: Int) {

    private val buffer = ByteArray(capacity)
    private var writePos = 0
    private var readPos = 0
    private var available = 0  // 可读字节数

    /** 写入数据，超出容量时丢弃最旧的数据 */
    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size) {
        var remaining = length
        var src = offset
        while (remaining > 0) {
            val writeLen = minOf(remaining, capacity - writePos)
            System.arraycopy(data, src, buffer, writePos, writeLen)
            writePos = (writePos + writeLen) % capacity
            src += writeLen
            remaining -= writeLen
        }

        // 更新可读量
        available += length
        if (available > capacity) {
            // 超出容量，丢弃最旧数据
            val overflow = available - capacity
            readPos = (readPos + overflow) % capacity
            available = capacity
        }
    }

    /** 尝试读取指定长度数据到 dest，返回实际读取的字节数 */
    fun read(dest: ByteArray, destOffset: Int = 0, length: Int): Int {
        val readLen = minOf(length, available)
        var remaining = readLen
        var dst = destOffset
        while (remaining > 0) {
            val copyLen = minOf(remaining, capacity - readPos)
            System.arraycopy(buffer, readPos, dest, dst, copyLen)
            readPos = (readPos + copyLen) % capacity
            dst += copyLen
            remaining -= copyLen
        }
        available -= readLen
        return readLen
    }

    /** 当前可读字节数 */
    fun availableBytes(): Int = available

    /** 清空缓冲区 */
    fun clear() {
        writePos = 0
        readPos = 0
        available = 0
    }
}
