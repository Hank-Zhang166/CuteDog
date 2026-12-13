package com.cutedog.app.life

import java.text.Normalizer
import java.util.Locale

internal data class ItemSpot(
    val id: String, val name: String, val place: String, val hasPhoto: Boolean, val updated: Long
) {
    private val keywords = normalize("$name $place")

    companion object {
        private val spaces = Regex("""\s+""")
        private fun normalize(s: String) =
            Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

        fun search(rows: List<ItemSpot>, query: String): List<ItemSpot> {
            if (query.isBlank()) return rows
            val words = normalize(query.trim()).split(spaces)
            return rows.filter { row -> words.all { it in row.keywords } }
        }
    }
}

// BitmapFactory rounds samples down to powers of two. Bound the decoded pixels, not just file size.
internal fun itemSample(width: Int, height: Int, limit: Int): Int {
    require(width in 1..65535 && height in 1..65535 && limit > 0)
    var sample = 1
    while (maxOf(width, height) > sample * limit) sample *= 2
    return sample
}
