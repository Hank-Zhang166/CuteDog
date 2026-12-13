package com.cutedog.app.pet.animation

import java.io.DataInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Only rigid facial movement on validated close poses. No background or silhouette flow. */
internal class CoatMotion(stream: InputStream, manifest: ClipManifest, manifestBytes: ByteArray) {
    class Step(val x: Float, val y: Float, val roll: Float)
    private val tracks = mutableMapOf<String, Array<Step>>()

    init {
        DataInputStream(GZIPInputStream(stream).buffered()).use { input ->
            require(input.readInt() == 0x43444d32)
            val digest = ByteArray(32).also(input::readFully)
            require(digest.contentEquals(MessageDigest.getInstance("SHA-256").digest(manifestBytes)))
            repeat(input.readUnsignedShort()) {
                val id = input.readUTF()
                val clip = manifest.clips.getValue(id)
                val count = input.readUnsignedShort()
                require(count == clip.frames.size && !clip.travelEnabled && id !in tracks)
                tracks[id] = Array(count) {
                    val x = input.readShort() / 256f
                    val y = input.readShort() / 256f
                    val roll = input.readShort() / 100000f
                    require(x*x + y*y <= 145f && kotlin.math.abs(roll) <= .09f)
                    Step(x, y, roll)
                }
            }
            require(input.read() == -1)
        }
    }

    operator fun get(id: String, frame: Int): Step? = tracks[id]?.getOrNull(frame)
}
