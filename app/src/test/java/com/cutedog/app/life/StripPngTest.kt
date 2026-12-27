package com.cutedog.app.life

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class StripPngTest {
    private class Sink : ByteArrayOutputStream() {
        var wasClosed = false
        override fun close() { wasClosed = true }
    }

    @Test fun streamsFullChunksAndRoundTripsPixelsAcrossReusedRows() {
        val width = 321
        val height = 303
        val sink = Sink()
        val pixels = IntArray(width)
        val random = Random(42)
        StripPng(sink, width, height).use { png ->
            repeat(height) { y ->
                if (y % 2 == 0) for (x in pixels.indices) pixels[x] = random.nextInt() or 0xff000000.toInt()
                png.row(pixels)
            }
            assertTrue("Encoded bytes must be written before finish", sink.size() > 32 * 1024)
            png.finish()
        }
        assertFalse(sink.wasClosed)
        val input = DataInputStream(sink.toByteArray().inputStream())
        assertEquals(0x89504E470D0A1A0AuL.toLong(), input.readLong())
        val payload = ByteArrayOutputStream()
        val chunks = mutableListOf<Int>()
        var ended = false
        while (!ended) {
            val size = input.readInt()
            val type = ByteArray(4).also(input::readFully)
            val data = ByteArray(size).also(input::readFully)
            val crc = CRC32().apply { update(type); update(data) }
            assertEquals(crc.value.toInt(), input.readInt())
            when (String(type, Charsets.US_ASCII)) {
                "IHDR" -> {
                    assertEquals(13, size)
                    val header = DataInputStream(data.inputStream())
                    assertEquals(width, header.readInt())
                    assertEquals(height, header.readInt())
                    assertEquals(listOf(8, 2, 0, 0, 0), List(5) { header.readUnsignedByte() })
                }
                "IDAT" -> { chunks.add(size); payload.write(data) }
                "IEND" -> { assertEquals(0, size); ended = true }
                else -> fail("Unexpected chunk")
            }
        }
        assertEquals(-1, input.read())
        assertTrue(chunks.size > 1 && chunks.dropLast(1).all { it == 32 * 1024 })
        assertTrue(chunks.last() in 1..32 * 1024)
        val expected = Random(42)
        val decoded = ByteArray(width * 3)
        val filters = mutableSetOf<Int>()
        InflaterInputStream(payload.toByteArray().inputStream()).use { stream ->
            repeat(height) { y ->
                val filter = stream.read()
                filters.add(filter)
                for (i in decoded.indices) {
                    val predictor = if (filter == 2) decoded[i].toInt() else if (i < 3) 0 else decoded[i - 3].toInt()
                    decoded[i] = (stream.read() + predictor).toByte()
                }
                for (x in pixels.indices) {
                    if (y % 2 == 0) pixels[x] = expected.nextInt()
                    for (c in 0..2) assertEquals((pixels[x] ushr (16 - c * 8)).toByte(), decoded[3 * x + c])
                }
            }
            assertEquals(-1, stream.read())
        }
        assertEquals(setOf(1, 2), filters)
    }

    @Test fun handlesVeryTallSinglePixelColumnsWithSmallOutput() {
        val sink = Sink()
        StripPng(sink, 1, 100_000).use { png ->
            val row = intArrayOf(0xffeadac5.toInt())
            repeat(100_000) { png.row(row) }
            png.finish()
            assertThrows(IllegalStateException::class.java) { png.row(row) }
        }
        assertTrue(sink.size() < 2048)
        assertFalse(sink.wasClosed)
    }

    @Test fun rejectsMalformedDimensionsAndRowsWithoutCompletingAnIncompleteImage() {
        val sink = Sink()
        assertThrows(IllegalArgumentException::class.java) { StripPng(sink, Int.MAX_VALUE, 1) }
        assertThrows(IllegalArgumentException::class.java) { StripPng(sink, 1, 0) }
        StripPng(sink, 1, 2).use { png ->
            assertThrows(IllegalArgumentException::class.java) { png.row(intArrayOf(1, 2)) }
            png.row(intArrayOf(-1))
            assertThrows(IllegalStateException::class.java) { png.finish() }
        }
        assertEquals(33, sink.size())
        assertFalse(sink.wasClosed)
    }

    @Test fun outputFailureDoesNotCloseCallerStreamOrAttemptFurtherWrites() {
        val sink = object : ByteArrayOutputStream() {
            override fun write(bytes: ByteArray, off: Int, len: Int) {
                if (size() >= 33) throw IOException("disk full")
                super.write(bytes, off, len)
            }
            override fun close() = fail("Caller stream must stay open")
        }
        val png = StripPng(sink, 1, 1)
        assertThrows(IOException::class.java) {
            png.use { it.row(intArrayOf(-1)); it.finish() }
        }
        assertThrows(IllegalStateException::class.java) { png.finish() }
    }
}
