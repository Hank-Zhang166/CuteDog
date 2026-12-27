package com.cutedog.app.life

import java.io.Closeable
import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs

/** A non-interlaced RGB PNG, one opaque scanline at a time. The caller owns the output. */
internal class StripPng(output: OutputStream, private val width: Int, private val height: Int) : Closeable {
    private val out = DataOutputStream(output)
    private val crc = CRC32()
    private val compressed = ByteArray(32 * 1024)
    private val previous: IntArray
    private val sub: ByteArray
    private val up: ByteArray
    private var used = 0
    private var rows = 0
    private var closed = false

    init {
        require(width in 1..(Int.MAX_VALUE - 1) / 3 && height > 0) { "Invalid PNG dimensions" }
        previous = IntArray(width)
        sub = ByteArray(1 + width * 3).apply { this[0] = 1 }
        up = ByteArray(sub.size).apply { this[0] = 2 }
        out.write(byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))
        val header = ByteBuffer.allocate(13).putInt(width).putInt(height)
            .put(8).put(2).put(0).put(0).put(0).array()
        chunk(IHDR, header, header.size)
    }

    // Allocate native state only after all constructor writes succeed.
    private val compressor = Deflater()

    /** The same pixel buffer may be refilled immediately after this call. Alpha is ignored. */
    fun row(argb: IntArray) {
        check(!closed && rows < height) { "PNG cannot accept another row" }
        require(argb.size == width) { "Wrong PNG row width" }
        var left = 0
        var offset = 1
        var subCost = 0L
        var upCost = 0L
        for (x in argb.indices) {
            val pixel = argb[x]
            val above = previous[x]
            previous[x] = pixel
            for (shift in 16 downTo 0 step 8) {
                val channel = pixel ushr shift
                // PNG residuals wrap modulo 256. Score them as signed bytes.
                val horizontal = (channel - (left ushr shift)).toByte()
                val vertical = (channel - (above ushr shift)).toByte()
                subCost += abs(horizontal.toInt())
                upCost += abs(vertical.toInt())
                sub[offset] = horizontal
                up[offset++] = vertical
            }
            left = pixel
        }
        compressor.setInput(if (subCost <= upCost) sub else up)
        while (!compressor.needsInput()) drain(finishing = false)
        rows++
    }

    /** Complete the only zlib stream and emit IEND. A partial image must never look complete. */
    fun finish() {
        check(!closed) { "PNG encoder is closed" }
        try {
            check(rows == height) { "Incomplete PNG" }
            compressor.finish()
            while (!compressor.finished()) drain(finishing = true)
            if (used > 0) chunk(IDAT, compressed, used)
            chunk(IEND, compressed, 0)
            out.flush()
        } finally {
            close()
        }
    }

    private fun drain(finishing: Boolean) {
        val count = compressor.deflate(compressed, used, compressed.size - used)
        check(count > 0 || if (finishing) compressor.finished() else compressor.needsInput()) {
            "PNG compressor made no progress"
        }
        used += count
        if (used == compressed.size) {
            chunk(IDAT, compressed, used)
            used = 0
        }
    }

    private fun chunk(type: ByteArray, bytes: ByteArray, length: Int) {
        crc.reset()
        crc.update(type)
        crc.update(bytes, 0, length)
        out.writeInt(length)
        out.write(type)
        out.write(bytes, 0, length)
        out.writeInt(crc.value.toInt())
    }

    /** Abort on an exception without attempting more writes or closing the caller's stream. */
    override fun close() {
        if (!closed) {
            closed = true
            compressor.end()
        }
    }

    private companion object {
        val IHDR = "IHDR".toByteArray(Charsets.US_ASCII)
        val IDAT = "IDAT".toByteArray(Charsets.US_ASCII)
        val IEND = "IEND".toByteArray(Charsets.US_ASCII)
    }
}
