package com.cutedog.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.platform.LocalDensity
import com.cutedog.app.life.TripStop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import java.time.format.DateTimeFormatter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TravelTile(overview: Overview, open: () -> Unit) {
    val trip = overview.trip ?: return
    var expanded by rememberSaveable(trip.name) { mutableStateOf(false) }
    val preview = remember { BringIntoViewRequester() }
    val previewHeight = with(LocalDensity.current) { 280.dp.toPx() }
    LaunchedEffect(expanded) {
        if (expanded) {
            // Show the first few stops even if the user tapped just above the bottom bar.
            withFrameNanos { }
            preview.bringIntoView(Rect(0f, 0f, 1f, previewHeight))
        }
    }
    val colors = MaterialTheme.colorScheme
    val pale = colors.surface.luminance() > .35f
    val day = DateTimeFormatter.ofPattern(if (trip.start.year == trip.end.year) "M月d日" else "yyyy年M月d日")
    val dates = trip.start.format(day) + if (trip.end == trip.start) "" else " – " + trip.end.format(day)
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(preview).creamCard(22.dp)
        .background(Brush.horizontalGradient(listOf(LifeSection.TRIP.tint.copy(if (pale) .60f else .16f),
            Color.Transparent, Color(0xFFDFAC71).copy(if (pale) .16f else .1f))))) {
        Row(Modifier.fillMaxWidth().testTag("home_trip")
            .clickable(onClickLabel = if (expanded) "收起行程" else "展开行程") { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TravelSuitcase(59.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("最近旅行 · $dates", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(trip.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val hint = overview.hints[LifeSection.TRIP]
                if (hint != null && overview.stops.isNotEmpty()) {
                    Text(hint.label, Modifier.testTag("hint_trip"), style = MaterialTheme.typography.bodySmall,
                        color = if (hint.urgent) colors.primary else colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Box(Modifier.rotate(if (expanded) -90f else 90f)) { MemoGlyph(MemoIcon.NEXT, 17.dp, colors.primary) }
        }
        if (expanded) {
            Column(Modifier.fillMaxWidth().testTag("trip_details").padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (overview.stops.isEmpty()) Text("这趟旅行还没有安排站点。", style = MaterialTheme.typography.bodyMedium)
                for ((date, rows) in overview.stops.groupBy { it.date }) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Text(date.format(day), style = MaterialTheme.typography.titleSmall, color = colors.primary)
                    for (stop in rows) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stop.start?.format(TripStop.clockFormat) ?: "待定",
                                    style = MaterialTheme.typography.labelLarge)
                                stop.end?.let {
                                    Text((if (stop.crossesMidnight) "次日 " else "") + it.format(TripStop.clockFormat),
                                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(stop.place, style = MaterialTheme.typography.titleSmall)
                                Text(listOf(stop.category.label, stop.transport).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium, color = colors.secondary)
                                if (stop.subplaces.isNotEmpty()) Text(stop.subplaces.joinToString(" → "), style = MaterialTheme.typography.bodyMedium)
                                if (stop.notes.isNotBlank()) Text(stop.notes, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                TextButton(onClick = open, modifier = Modifier.align(Alignment.End)) {
                    Text("打开旅行计划")
                    MemoGlyph(MemoIcon.NEXT, 16.dp, colors.primary)
                }
            }
        }
    }
}

/** Hand luggage with a brass clasp, two leather belts and a tiny mountain postcard. */
@Composable
internal fun TravelSuitcase(side: Dp) {
    Canvas(Modifier.size(side)) {
        scale(size.minDimension / 100, pivot = Offset.Zero) {
            fun box(x: Float, y: Float, w: Float, h: Float, radius: Float, vararg inks: Long) {
                val colors = inks.map { Color(it) }
                drawRoundRect(Brush.linearGradient(colors, Offset(x,y), Offset(x + w * .55f, y + h)),
                    Offset(x,y), Size(w,h), CornerRadius(radius))
            }
            val shadow = Offset(50f, 86f)
            scale(1f, .19f, shadow) {
                drawCircle(Brush.radialGradient(listOf(Color(0x77623A24), Color.Transparent), shadow, 48f), 48f, shadow)
            }
            rotate(-9f, Offset(50f, 50f)) {
                drawRoundRect(Color(0xFF694128), Offset(37f, 14f), Size(27f, 24f), CornerRadius(7f),
                    style = Stroke(6f))
                box(33f, 10f, 34f, 8f, 4f, 0xFFD9955A, 0xFF5B3522)
                box(11f, 29f, 79f, 55f, 12f, 0xFFE1A35E, 0xFF774228, 0xFF553223)
                box(9f, 24f, 79f, 55f, 12f, 0xFFFFD99C, 0xFFDA8A47, 0xFFAB562A)
                box(11f, 26f, 75f, 50f, 10f, 0xFFFFDBA0, 0xFFF0AF64, 0xFFD17E3C)
                drawLine(Color(0x88763D24), Offset(10f,45f), Offset(87f,45f), 1.6f)
                for (x in listOf(22f, 65f)) {
                    box(x, 24f, 10f, 55f, 2f, 0xFF915334, 0xFF814128, 0xFF623529)
                    box(x, 26f, 2f, 50f, 1f, 0xFFFFCF96, 0xFF9C5F3D)
                    box(x-2, 39f, 14f, 11f, 3f, 0xFFFFF7C4, 0xFFFFCE74, 0xFF986732)
                    box(x+1, 42f, 8f, 5f, 1f, 0xFF71432C, 0xFFAF693A)
                    drawCircle(Color(0xFFFFD893), 1.8f, Offset(x+5, 71f))
                }
                rotate(18f, Offset(50f,59f)) {
                    box(37f, 49f, 24f, 19f, 2f, 0xFFFFFFFF, 0xFFFEF0CB)
                    drawRect(Color(0xFF9CD2C6), Offset(39f, 51f), Size(20f, 14f))
                    drawCircle(Color(0xFFFFEB97), 3f, Offset(54f,55f))
                    drawPath(Path().apply { moveTo(39f,65f); lineTo(46f,55f); lineTo(52f,61f)
                        lineTo(55f,58f); lineTo(59f,65f); close() }, Color(0xFF396757))
                }
            }
        }
    }
}
