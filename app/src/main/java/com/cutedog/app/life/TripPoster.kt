package com.cutedog.app.life

import android.graphics.*
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Layout from the itinerary itself. No screen capture, hidden LazyColumn rows or giant bitmap. */
internal suspend fun renderTripPng(
    store: TripStore, rows: List<TripStop>, photos: Boolean, output: OutputStream,
    singleDay: Boolean = false, progress: suspend (Float) -> Unit = {}
) = withContext(Dispatchers.IO) {
    require(rows.isNotEmpty() && rows.all { it.trip == rows.first().trip })
    val sorted = rows.sortedWith(compareBy<TripStop>({ it.date }, { it.start == null }, { it.start }, { it.id }))
    val book = TravelPoster(store, photos)
    book.arrange(sorted, if (singleDay) null else store.plans().firstOrNull { it.name == sorted.first().trip })
    book.write(output, progress)
}

private const val WIDTH = 1080
private const val BAND = 960
private val ink = 0xFF432D25.toInt()
private val coffee = 0xFF745547.toInt()
private val teal = 0xFF245E59.toInt()
private val copper = 0xFFA64B2B.toInt()
private val paper = 0xFFFFF8ED.toInt()
private val white = 0xFFFFFEFA.toInt()

private class TravelPoster(private val store: TripStore, private val photos: Boolean) {
    private data class Piece(val top: Int, val bottom: Int, val paint: Canvas.() -> Unit)
    private val pieces = mutableListOf<Piece>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var height = 0
    private fun fill(tint: Int) = p.apply {
        shader = null
        style = Paint.Style.FILL
        color = tint
    }
    private fun Canvas.card(l: Int, t: Int, r: Int, b: Int, radius: Float, color: Int) {
        drawRoundRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), radius, radius, fill(color))
    }
    private fun type(size: Int, tint: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size.toFloat()
        color = tint
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textLocale = Locale.SIMPLIFIED_CHINESE
    }
    private fun at(start: Int, end: Int, draw: Canvas.() -> Unit) { pieces += Piece(start, end, draw) }
    private fun paragraph(text: String, left: Int, top: Int, width: Int, size: Int, tint: Int, bold: Boolean = false): Int {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, type(size, tint, bold), width)
            .setLineSpacing(0f, 1.12f).setIncludePad(true).build()
        at(top, top + layout.height) {
            save()
            translate(left.toFloat(), top.toFloat())
            layout.draw(this)
            restore()
        }
        return top + layout.height
    }

    suspend fun arrange(rows: List<TripStop>, plan: TripPlan?) {
        val days = rows.groupBy { it.date }
        val fmt = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.CHINA)
        val range = listOf(plan?.start ?: rows.first().date, plan?.end ?: rows.last().date).distinct().joinToString("   —   ") { it.format(fmt) }
        val top = paragraph(rows.first().trip, 76, 131, 662, 62, ink, true)
        val cover = maxOf(top + 114, 350)
        pieces.add(0, Piece(0, cover + 6) {
            val area = RectF(32f, 32f, 1048f, cover.toFloat())
            drawRoundRect(area, 52f, 52f, fill(white).apply {
                shader = LinearGradient(32f, 20f, 960f, 355f, 0xFFFFE3BC.toInt(), 0xFFB5DCD0.toInt(), Shader.TileMode.CLAMP)
            })
            drawText("旅 行 手 账", 78f, 106f, type(31, teal, true))
            drawText("·    ${days.size} 天有安排    /    ${rows.size} 站", 289f, 106f, type(30, teal))
            drawText(range, 78f, cover - 54f, type(32, coffee, true))
            save()
            translate(740f, cover * .5f - 113f)
            coast()
            restore()
        })
        var y = cover + 48
        val header = DateTimeFormatter.ofPattern("M 月 d 日  EEEE", Locale.CHINA)
        days.forEach { (date, stops) ->
            val index = (date.toEpochDay() - (plan?.start ?: rows.first().date).toEpochDay()).toInt()
            val start = y
            at(y, y + 91) {
                card(47, start, 221, start + 70, 35f, teal)
                drawText("DAY " + (index + 1).toString().padStart(2, '0'), 134f, start + 47f,
                    type(if (index < 999) 31 else 25, white, true).apply { textAlign = Paint.Align.CENTER })
                drawText(date.format(header), 250f, start + 50f, type(42, ink, true))
                drawText("共 ${stops.size} 站", 1024f, start + 47f, type(31, coffee).apply { textAlign = Paint.Align.RIGHT })
            }
            y += 100
            stops.forEachIndexed { number, stop ->
                currentCoroutineContext().ensureActive()
                y = drawStop(stop, number + 1, y)
            }
            y += 24
        }
        val foot = y
        at(y, y + 94) {
            drawRect(52f, foot.toFloat(), 1028f, foot + 2f, fill(0xFFE6D7CA.toInt()))
            drawText("糯米的旅行手账", 54f, foot + 58f, type(29, coffee, true))
            drawText("一路好心情", 1026f, foot + 58f, type(29, teal).apply { textAlign = Paint.Align.RIGHT })
        }
        height = y + 94
    }

    private fun Canvas.coast() {
        drawCircle(158f, 100f, 110f, fill(white).apply {
            shader = RadialGradient(158f, 100f, 110f, 0xFFFFEEAA.toInt(), 0x00FFEEAA, Shader.TileMode.CLAMP)
        })
        drawCircle(162f, 95f, 62f, fill(white).apply {
            shader = LinearGradient(0f, 33f, 0f, 156f, 0xFFFFEC9C.toInt(), 0xFFFA9158.toInt(), Shader.TileMode.CLAMP)
        })
        drawPath(Path().apply {
            moveTo(9f, 150f)
            quadTo(88f, 85f, 166f, 142f)
            quadTo(224f, 79f, 275f, 150f)
            close()
        }, fill(0xFF7EA08B.toInt()))
        drawPath(Path().apply {
            moveTo(6f, 147f); lineTo(276f, 147f)
            cubicTo(247f, 223f, 61f, 246f, 6f, 147f)
        }, fill(white).apply {
            shader = LinearGradient(0f, 147f, 0f, 210f, 0xFF76B3AC.toInt(), 0xFF276C6C.toInt(), Shader.TileMode.CLAMP)
        })
        repeat(4) { i ->
            drawRoundRect(144f + 6 * i, 156f + 12 * i, 221f - 10 * i, 160f + 12 * i, 2f, 2f, fill(0xBDFFF1D4.toInt()))
        }
        drawPath(Path().apply { moveTo(86f, 67f); lineTo(86f, 159f); lineTo(26f, 159f); close() }, fill(white))
        drawPath(Path().apply { moveTo(92f, 94f); lineTo(92f, 159f); lineTo(130f, 159f); close() }, fill(0xFFED9558.toInt()))
        drawPath(Path().apply { moveTo(27f, 165f); lineTo(132f, 165f); lineTo(113f, 182f); lineTo(45f, 182f); close() }, fill(coffee))
        for ((x,y) in listOf(45f to 50f, 82f to 24f)) {
            drawPath(Path().apply { moveTo(x-17,y); quadTo(x-5,y-2,x,y+8); quadTo(x+5,y-2,x+17,y) },
                fill(coffee).apply { style = Paint.Style.STROKE; strokeWidth = 3f })
        }
    }

    private fun drawStop(item: TripStop, number: Int, top: Int): Int {
        val layer = pieces.size
        val x = 183
        val width = 832
        var y = top + 28
        val clock = "${number.toString().padStart(2, '0')} · ${item.category.label}"
        val timeStyle = type(35, teal, true)
        val timeWidth = timeStyle.measureText(clock).roundToInt()
        at(y, y + 56) { drawText(clock, x.toFloat(), top + 66f, timeStyle) }
        val transport = item.transport
        val alongside = transport.isNotBlank() && type(31, coffee).measureText(transport) < width - timeWidth - 100
        if (alongside) {
            val left = x + timeWidth + 34
            at(y, y + 56) {
                drawCircle(left.toFloat(), top + 54f, 4f, fill(0xFFCD9D73.toInt()))
                drawText(transport, left + 28f, top + 65f, type(31, coffee))
            }
        }
        y += 62
        y = paragraph(item.place, x, y, width, 44, ink, true)
        if (item.subplaces.isNotEmpty()) {
            y = paragraph(item.subplaces.joinToString("  →  "), x, y + 13, width, 34, teal)
        }
        if (!alongside && transport.isNotBlank()) {
            y = paragraph("交通  ·  $transport", x, y + 12, width, 32, teal)
        }
        if (item.notes.isNotBlank()) {
            val noteY = y + 21
            y = paragraph(item.notes, x + 24, noteY, width - 24, 34, coffee)
            val noteEnd = y
            at(noteY, noteEnd) { card(x, noteY + 5, x + 6, noteEnd - 4, 3f, 0xFFE8A875.toInt()) }
        }
        if (photos) {
            val gap = 14
            val cell = (width - gap * (TRIP_PHOTO_COLUMNS - 1)) / TRIP_PHOTO_COLUMNS
            for (group in item.photos.chunked(TRIP_PHOTO_COLUMNS)) {
                val start = y + 20
                group.forEachIndexed { index, token ->
                    y = maxOf(y, drawPhoto(token, x + index * (cell + gap), start, cell))
                }
            }
        }
        val bottom = y + 35
        val after = bottom + 28
        pieces.add(layer, Piece(top, after) {
            val timeStyle = type(32, teal, true).apply { textAlign = Paint.Align.CENTER }
            drawText(item.start?.format(TripStop.clockFormat) ?: "待定", 75f, top + 48f, timeStyle)
            drawText(item.end?.format(TripStop.clockFormat) ?: "待定", 75f, bottom - 17f, timeStyle)
            if (item.crossesMidnight) drawText("次日", 75f, bottom - 57f, type(25, copper)
                .apply { textAlign = Paint.Align.CENTER })
            val lineEnd = bottom - if (item.crossesMidnight) 95f else 67f
            drawRect(73f, top + 74f, 77f, lineEnd, fill(0xFFBBD4C9.toInt()))
            drawCircle(75f, top + 74f, 8f, fill(teal))
            drawCircle(75f, lineEnd, 8f, fill(teal))
            drawCircle(75f, lineEnd, 4f, fill(paper))
            card(145, top + 7, 1050, bottom + 7, 40f, 0x11000000)
            card(145, top, 1050, bottom, 40f, white)
        })
        return after
    }

    // Reserve the tallest attachment in each row. Scale strips together, retaining
    // the entire image and rounding shared boundaries only once to prevent seams.
    private fun drawPhoto(token: String, x: Int, start: Int, width: Int): Int {
        val strips = store.strips(token)
        require(strips.isNotEmpty())
        val scale = width.toDouble() / strips.first().first
        val end = start + (strips.sumOf { it.second } * scale).roundToInt().coerceAtLeast(1)
        var sourceY = 0
        for ((index, dimensions) in strips.withIndex()) {
            val top = start + (sourceY * scale).roundToInt()
            sourceY += dimensions.second
            val bottom = if (index == strips.lastIndex) end else start + (sourceY * scale).roundToInt()
            if (bottom <= top) continue
            at(top, bottom) {
                val image = checkNotNull(store.image(token, index, false))
                save()
                try {
                    if (top < start + 14 || bottom > end - 14) {
                        clipPath(Path().apply {
                            addRoundRect(x.toFloat(), start.toFloat(), (x + width).toFloat(), end.toFloat(),
                                14f, 14f, Path.Direction.CW)
                        })
                    }
                    drawBitmap(image, null, Rect(x, top, x + width, bottom), fill(white))
                } finally {
                    restore()
                    image.recycle()
                }
            }
        }
        return end
    }

    suspend fun write(output: OutputStream, progress: suspend (Float) -> Unit) {
        val pixels = IntArray(WIDTH)
        val sheet = Bitmap.createBitmap(WIDTH, BAND, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(sheet)
            StripPng(output, WIDTH, height).use { png ->
                val context = currentCoroutineContext()
                val ordered = pieces.withIndex().sortedBy { it.value.top }
                val active = mutableListOf<IndexedValue<Piece>>()
                var next = 0
                for (y in 0 until height step BAND) {
                    context.ensureActive()
                    val count = minOf(BAND, height - y)
                    sheet.eraseColor(paper)
                    canvas.save()
                    canvas.translate(0f, -y.toFloat())
                    active.removeAll { it.value.bottom <= y }
                    while (next < ordered.size && ordered[next].value.top < y + count) active += ordered[next++]
                    // Preserve painter order even when adjacent pieces cross a tile boundary.
                    active.sortBy { it.index }
                    for (piece in active) piece.value.paint(canvas)
                    canvas.restore()
                    for (line in 0 until count) {
                        if (line % 64 == 0) context.ensureActive()
                        sheet.getPixels(pixels, 0, WIDTH, 0, line, WIDTH, 1)
                        png.row(pixels)
                    }
                    progress((y + count).toFloat() / height)
                }
                png.finish()
            }
        } finally { sheet.recycle() }
    }
}
