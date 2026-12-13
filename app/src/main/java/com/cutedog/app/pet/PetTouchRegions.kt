package com.cutedog.app.pet

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

// The wire codes in pet_touch_regions.gz are 1 through 4 in this order, 0 is empty.
internal enum class PetPart(val strokeIntent: String) {
    BODY("touch_body"), HEAD("touch_head"), PAW("touch_paw"), TAIL("touch_tail");

    // "摸摸" on the torso should not be routed through the menu's head-pat action.
    fun tapIntent(tapAction: String): String =
        if (this == BODY && tapAction != "pet") tapAction else strokeIntent
}

/** In authored 512 × 512 coordinates, right and bottom exclusive. */
internal data class PartBounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** View-local. Touches and secondary motion share the exact frame's surface, even on posture bridges. */
internal class PetTouchRegions(input: InputStream) {
    private val masks: Array<ByteArray>
    private val clips: Map<String, IntArray>
    private val side: Int
    private val cells: ByteArray
    private var displayed = -1
    private val extents = arrayOfNulls<PartBounds>(PetPart.entries.size)
    private val left = IntArray(extents.size)
    private val right = IntArray(extents.size)
    private val top = IntArray(extents.size)
    private val bottom = IntArray(extents.size)

    init {
        DataInputStream(GZIPInputStream(input).buffered()).use { data ->
            require(data.readInt() == 0x43445431)
            side = data.readUnsignedByte()
            cells = ByteArray(side * side)
            masks = Array(data.readUnsignedShort()) { ByteArray(data.readUnsignedShort()).also(data::readFully) }
            clips = buildMap {
                repeat(data.readUnsignedShort()) {
                    put(data.readUTF(), IntArray(data.readUnsignedShort()) { data.readUnsignedShort() })
                }
            }
        }
    }

    // Expand one grid only. Repeated bounds queries and subsequent finger events are O(1).
    private fun select(clip: String?, frame: Int): Boolean {
        val index = clips[clip]?.getOrNull(frame) ?: return false
        if (displayed == index) return true
        left.fill(side); top.fill(side); right.fill(0); bottom.fill(0)
        var start = 0
        for (byte in masks[index]) {
            val code = byte.toInt() and 255
            val value = code ushr 5
            val end = start + (code and 31) + 1
            cells.fill(value.toByte(), start, end)
            if (value != 0) {
                val p = value - 1
                val firstRow = start / side
                val lastRow = (end - 1) / side
                left[p] = minOf(left[p], if (firstRow == lastRow) start % side else 0)
                right[p] = maxOf(right[p], if (firstRow == lastRow) (end - 1) % side + 1 else side)
                top[p] = minOf(top[p], firstRow)
                bottom[p] = lastRow + 1
            }
            start = end
        }
        require(start == cells.size)
        val unit = 512f / side
        for (p in extents.indices) {
            extents[p] = if (right[p] == 0) null
                else PartBounds(left[p] * unit, top[p] * unit, right[p] * unit, bottom[p] * unit)
        }
        displayed = index
        return true
    }

    fun bounds(clip: String?, frame: Int, part: PetPart): PartBounds? =
        if (select(clip, frame)) extents[part.ordinal] else null

    fun at(clip: String?, frame: Int, u: Float, v: Float): PetPart? {
        if (u !in 0f..<1f || v !in 0f..<1f || !select(clip, frame)) return null
        return part((u * side).toInt(), (v * side).toInt())
    }

    private fun part(x: Int, y: Int): PetPart? = PetPart.entries.getOrNull(cells[y * side + x] - 1)

    /** Caller has verified pixel alpha. Restore thin fur at a grid boundary, never an excluded prop. */
    fun onCoat(clip: String?, frame: Int, u: Float, v: Float): PetPart? {
        if (u !in 0f..<1f || v !in 0f..<1f || !select(clip, frame)) return null
        val x = u * side
        val y = v * side
        part(x.toInt(), y.toInt())?.let { return it }
        if (clip == "play_ball" || clip == "treat") return null
        var best = 1.25f // One cell and half a cell on the perpendicular axis, squared.
        var found: PetPart? = null
        for (row in maxOf(0, y.toInt() - 1)..minOf(side - 1, y.toInt() + 1)) {
            for (col in maxOf(0, x.toInt() - 1)..minOf(side - 1, x.toInt() + 1)) {
                val candidate = part(col, row) ?: continue
                val dx = col + .5f - x
                val dy = row + .5f - y
                val distance = dx * dx + dy * dy
                if (distance < best) {
                    best = distance
                    found = candidate
                }
            }
        }
        return found
    }
}
