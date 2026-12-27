package com.cutedog.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.cutedog.app.life.TripStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.cutedog.app.life.nextScheduledStop
import java.time.ZonedDateTime

@Composable
internal fun TravelTile(open: () -> Unit) {
    val context = LocalContext.current
    val tip by produceState("排好每一天，收好路线截图", context) {
        value = withContext(Dispatchers.IO) {
            val now = ZonedDateTime.now()
            val stops = try { TripStore.get(context).list() }
                catch (_: android.database.SQLException) { return@withContext "打开查看旅行计划" }
            val next = stops.nextScheduledStop(now)
                ?: stops.firstOrNull { it.start == null && it.date >= now.toLocalDate() }
            when {
                next != null -> "${next.date.monthValue} 月 ${next.date.dayOfMonth} 日  ·  ${next.place}"
                stops.isNotEmpty() -> "翻翻足迹，计划下一程"
                else -> "排好每一天，收好路线截图"
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val pale = colors.surface.luminance() > .35f
    Row(Modifier.fillMaxWidth().creamCard(22.dp).testTag("life_trip").clickable(onClick = open)
        .background(Brush.horizontalGradient(listOf(LifeSection.TRIP.tint.copy(if (pale) .66f else .21f), Color.Transparent,
            Color(0xFFDFAC71).copy(if (pale) .22f else .1f))))
        .padding(horizontal = 13.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        TravelSuitcase(69.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("旅行计划", style = MaterialTheme.typography.titleMedium)
            Text(tip, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Canvas(Modifier.width(1.dp).height(52.dp)) {
            drawLine(colors.primary.copy(alpha = .35f), Offset.Zero, Offset(0f, size.height),
                1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        }
        MemoGlyph(MemoIcon.NEXT, 21.dp, colors.primary)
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
