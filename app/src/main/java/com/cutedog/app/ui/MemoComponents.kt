package com.cutedog.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cutedog.app.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class MemoIcon { CALENDAR, ADD, FIND, FILTER, CLOCK, MORE, TICK, ARROW, CLOSE, FLAG, NEXT }

@Composable
internal fun MemoGlyph(icon: MemoIcon, size: Dp = 21.dp, tint: Color = LocalContentColor.current) {
    Canvas(Modifier.size(size)) {
        val unit = this.size.width / 24f
        fun point(x: Int, y: Int) = Offset(x * unit, y * unit)
        fun line(x: Int, y: Int, a: Int, b: Int) =
            drawLine(tint, point(x, y), point(a, b), 2 * unit, StrokeCap.Round)
        val stroke = Stroke(width = 1.9f * unit, cap = StrokeCap.Round)
        when (icon) {
            MemoIcon.CALENDAR -> {
                drawRoundRect(tint, point(3,5), Size(unit*18,unit*16), CornerRadius(unit*4), style = stroke)
                line(8,3,8,7); line(16,3,16,7); line(3,10,21,10)
                for (x in 8..16 step 4) drawCircle(tint, 1.2f*unit, point(x,15))
            }
            MemoIcon.ADD -> { line(5,12,19,12); line(12,5,12,19) }
            MemoIcon.FIND -> { drawCircle(tint, 7*unit, point(10,10), style = stroke); line(15,15,21,21) }
            MemoIcon.FILTER -> {
                line(3,7,6,7); line(12,7,21,7); line(3,17,12,17); line(18,17,21,17)
                drawCircle(tint, 3*unit, point(9,7),style=stroke); drawCircle(tint, 3*unit, point(15,17),style=stroke)
            }
            MemoIcon.CLOCK -> { drawCircle(tint, 9*unit, style = stroke); line(12,7,12,12); line(12,12,16,14) }
            MemoIcon.MORE -> for (x in 5..19 step 7) drawCircle(tint, 1.7f*unit, point(x,12))
            MemoIcon.TICK -> { line(5,12,10,17); line(10,17,19,7) }
            MemoIcon.ARROW -> { line(12,20,12,4); line(5,11,12,4); line(19,11,12,4) }
            MemoIcon.CLOSE -> { line(6,6,18,18); line(6,18,18,6) }
            MemoIcon.NEXT -> { line(9,6,15,12); line(15,12,9,18) }
            MemoIcon.FLAG -> {
                line(5,4,5,21)
                drawPath(Path().apply {
                    moveTo(5*unit,4*unit); lineTo(20*unit,4*unit); lineTo(17*unit,9*unit)
                    lineTo(20*unit,14*unit); lineTo(5*unit,14*unit); close()
                },tint)
            }
        }
    }
}

@Composable
internal fun LattePanel(title: String, caption: String, modifier: Modifier = Modifier,
                        footer: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < .35f
    val tint = if (dark) Color(0xFF754932) else Color(0xFFE9B779)
    BoxWithConstraints(modifier.fillMaxWidth().creamCard(25.dp)
        .background(Brush.linearGradient(listOf(c.surface, c.primaryContainer, tint)))) {
        val cup = (maxWidth * .39f).coerceIn(88.dp, 154.dp)
        Canvas(Modifier.matchParentSize()) {
            val sun = Color.White.copy(alpha = if (dark) .06f else .32f)
            drawRect(Brush.linearGradient(0f to Color.Transparent, .23f to sun, .40f to Color.Transparent,
                .45f to sun, .53f to Color.Transparent, 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(size.width, size.height * .63f)))
            val center = Offset(size.width - cup.toPx() * .52f, size.height * .59f)
            drawCircle(Brush.radialGradient(listOf(Color(0x44683A1E), Color.Transparent), center, cup.toPx() * .60f),
                cup.toPx() * .60f, center)
            drawCircle(sun, cup.toPx() * .59f, center, style = Stroke(1.dp.toPx()))
        }
        Column(Modifier.padding(start = 20.dp, end = cup + 8.dp, top = 18.dp, bottom = 17.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(caption, style = MaterialTheme.typography.labelLarge, color = c.secondary)
            Text(title, style = MaterialTheme.typography.titleLarge, color = c.onSurface)
            footer()
        }
        Image(painterResource(R.drawable.paw_latte), contentDescription = null,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(cup).arrive(caption, 90))
    }
}

@Composable
internal fun DailyProgress(date: LocalDate, total: Int, done: Int) {
    val p by animateFloatAsState(if (total == 0) 0f else done.toFloat()/total, tween(400), label = "今日进度")
    val remaining = total - done
    val wording = when {
        total == 0 -> "今天暂时没安排"
        remaining == 0 -> "今天都完成啦"
        else -> "今天还有 $remaining 件事"
    }
    LattePanel(wording, date.format(DateTimeFormatter.ofPattern("M月d日  ·  EEEE", Locale.CHINESE))) {
        val c = MaterialTheme.colorScheme
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(c.primary.copy(alpha = .14f))) {
            Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(c.primary, c.tertiary))))
        }
        Text(if (total == 0) "随手记下第一件事" else "已完成 $done / $total",
            style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
    }
}
