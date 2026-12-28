package com.simplecut.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A silent WAV file, used to start an audio track later than the beginning of the video. */
object Silence {
    private const val RATE = 44_100

    fun write(file: File, ms: Long) {
        val data = (ms * RATE / 1000).toInt() * 2 // 16-bit mono
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        header.putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(data)
        file.outputStream().use { out ->
            out.write(header.array())
            val zeros = ByteArray(8192)
            var left = data
            while (left > 0) {
                val n = minOf(left, zeros.size)
                out.write(zeros, 0, n)
                left -= n
            }
        }
    }
}
