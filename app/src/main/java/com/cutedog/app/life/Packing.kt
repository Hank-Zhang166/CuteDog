package com.cutedog.app.life

import com.cutedog.app.ui.CreamChip

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.creamCard
import kotlin.math.sin

@Composable
internal fun ChecklistPage(voice: VoiceAction? = null) =
    ChoicePage(food = false, examples = packingIdeas, voice = voice as? ChoiceVoice)

@Composable
internal fun PackPanel(
    group: ChoiceGroup, onlyPending: Boolean, onFilter: () -> Unit, onEdit: () -> Unit, update: (ChoiceGroup) -> Unit
) {
    val total = group.items.size
    val done = group.packed.size
    val left = total - done
    val c = MaterialTheme.colorScheme
    val progress by animateFloatAsState(if (total == 0) 0f else done.toFloat() / total, tween(320), label = "打包进度")
    var previous by rememberSaveable(group.items) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(done) { if (done > 0) previous = null }
    Column(Modifier.fillMaxWidth().creamCard(26.dp).background(
        Brush.linearGradient(listOf(c.surfaceBright, c.surfaceContainerLow, c.primaryContainer))
    ).drawBehind {
        val center = Offset(size.width - 63.dp.toPx(), 61.dp.toPx())
        val radius = 102.dp.toPx()
        drawCircle(Brush.radialGradient(listOf(Color(0x557CBC97), Color.Transparent), center, radius), radius, center)
        drawCircle(Color.White.copy(.35f), 51.dp.toPx(), center,
            style = Stroke(1.3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
    }.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("已装好 $done / $total 件", style = MaterialTheme.typography.labelLarge, color = c.secondary)
                AnimatedContent(left, label = "还需打包") { remaining ->
                    Text(when {
                        total == 0 -> "准备出发"
                        remaining == 0 -> "都带齐啦！"
                        else -> "还差 $remaining 件"
                    }, style = MaterialTheme.typography.titleLarge)
                }
                Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(c.primary.copy(.12f))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(c.primary, Color(0xFF4C856A)))))
                }
            }
            Spacer(Modifier.width(14.dp))
            Suitcase(progress)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onEdit) { Text("编辑清单") }
            CreamChip(onlyPending, onFilter, label = { Text(if (onlyPending) "显示全部" else "只看未装") },
                shape = CircleShape)
            val undo = previous?.takeIf { done == 0 && group.items.containsAll(it) }
            TextButton(enabled = done > 0 || undo != null, onClick = {
                previous = if (undo == null) ArrayList(group.packed) else null
                update(group.copy(packed = undo?.toSet().orEmpty()))
            }) { Text(if (undo != null) "撤销重置" else "一键重置") }
        }
    }
}

@Composable
private fun Suitcase(progress: Float) {
    val swing = remember { Animatable(1f) }
    LaunchedEffect(progress >= .999f) {
        if (progress >= .999f) {
            swing.snapTo(0f)
            swing.animateTo(1f, tween(620))
        }
    }
    Box(Modifier.size(98.dp).graphicsLayer {
        rotationZ = (sin(swing.value * Math.PI * 4) * (1 - swing.value) * 10).toFloat()
        translationY = (-sin(swing.value * Math.PI) * 5.dp.toPx()).toFloat()
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / 100
            val leather = Color(0xFF75402A)
            fun p(x: Int, y: Int) = Offset(s*x, s*y)
            fun wh(x: Int, y: Int) = Size(s*x, s*y)
            fun r(n: Int) = CornerRadius(s*n)
            drawOval(Brush.radialGradient(listOf(leather.copy(.32f), Color.Transparent), p(50,85), 46*s),
                p(6,80), wh(88,11))
            drawRoundRect(leather, p(37,18), wh(26,20), r(6), style = Stroke(5*s))
            for (x in listOf(20, 72)) drawRoundRect(leather, p(x,74), wh(8,12), r(3))
            drawRoundRect(leather, p(8,29), wh(84,51), r(10))
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFE9C4), Color(0xFFEFB676), Color(0xFFBA763C)),
                p(16,25), p(75,76)),
                p(8,26), wh(84,51), r(10))
            drawRoundRect(Color.White.copy(.58f), p(10,28), wh(80,46), r(8), style = Stroke(s))
            drawLine(leather.copy(.46f), p(8,48), p(92,48), s*1.5f)
            for (x in listOf(21,70)) {
                drawRoundRect(leather, p(x,26), wh(9,52), r(2))
                drawLine(Color.White.copy(.33f), p(x+2,30), p(x+2,72), .9f*s,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(2*s, 2*s)))
                drawRoundRect(Color(0xFFFFCF7A), p(x-1,44), wh(11,10), r(2), style = Stroke(s*2))
                for (y in listOf(31, 72)) drawCircle(Color(0xFFFFDA91), s*1.6f, p(x+5, y))
            }
            // The small luggage seal fills in step with the checklist.
            drawCircle(Color(0xFFFFF6E1), 15*s, p(50,51))
            drawArc(Color(0xFF48806C), -90f, 360f*progress, false, p(36,37), wh(28,28),
                style = Stroke(2.6f*s, cap = StrokeCap.Round))
            if (progress >= .999f) {
                drawLine(leather, p(43,51), p(48,56), s*3, StrokeCap.Round)
                drawLine(leather, p(48,56), p(57,46), s*3, StrokeCap.Round)
            } else {
                drawOval(leather, p(45,51), wh(10,7))
                for ((x,y) in listOf(43 to 50, 47 to 46, 53 to 46, 57 to 50)) drawCircle(leather, 2*s, p(x,y))
            }
        }
    }
}
