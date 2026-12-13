package com.cutedog.app.life

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.creamCard

private val bags = ChoiceBook(listOf(
    ChoiceGroup("上班", listOf("手机", "钥匙", "工牌", "耳机", "水杯")),
    ChoiceGroup("旅行", listOf("身份证", "充电器", "换洗衣物", "洗漱包", "雨伞", "耳机")),
    ChoiceGroup("健身", listOf("运动服", "运动鞋", "水杯", "毛巾", "耳机"))
))

@Composable
internal fun ChecklistPage() = ChoicePage(food = false, examples = bags)

@Composable
internal fun PackPanel(group: ChoiceGroup, onEdit: () -> Unit, update: (ChoiceGroup) -> Unit) {
    val total = group.items.size
    val done = group.packed.size
    val left = total - done
    val c = MaterialTheme.colorScheme
    val progress by animateFloatAsState(if (total == 0) 0f else done.toFloat() / total, tween(320), label = "打包进度")
    var previous by rememberSaveable(group.items) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(done) { if (done > 0) previous = null }
    Column(Modifier.fillMaxWidth().creamCard().background(
        Brush.linearGradient(listOf(c.surface, c.primaryContainer))
    ).padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("已装好 $done / $total 件", style = MaterialTheme.typography.labelLarge, color = c.secondary)
                Text(when {
                    total == 0 -> "准备出发"
                    left == 0 -> "都带齐啦！"
                    else -> "还差 $left 件"
                }, style = MaterialTheme.typography.titleLarge)
                Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(c.primary.copy(.12f))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(c.primary, c.tertiary))))
                }
            }
            Spacer(Modifier.width(14.dp))
            Suitcase(progress)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onEdit) { Text("编辑清单") }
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
    Box(Modifier.size(98.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / 100
            val leather = Color(0xFF75402A)
            fun p(x: Int, y: Int) = Offset(s*x, s*y)
            fun wh(x: Int, y: Int) = Size(s*x, s*y)
            fun r(n: Int) = CornerRadius(s*n)
            drawOval(leather.copy(.15f), p(6,80), wh(88,11))
            drawRoundRect(leather, p(37,18), wh(26,20), r(6), style = Stroke(5*s))
            for (x in listOf(20, 72)) drawRoundRect(leather, p(x,74), wh(8,12), r(3))
            drawRoundRect(leather, p(8,29), wh(84,51), r(10))
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFDEAA), Color(0xFFC58347))),
                p(8,26), wh(84,51), r(10))
            drawRoundRect(Color.White.copy(.58f), p(10,28), wh(80,46), r(8), style = Stroke(s))
            drawLine(leather.copy(.46f), p(8,48), p(92,48), s*1.5f)
            for (x in listOf(21,70)) {
                drawRoundRect(leather, p(x,26), wh(9,52), r(2))
                drawRoundRect(Color(0xFFFFCF7A), p(x-1,44), wh(11,10), r(2), style = Stroke(s*2))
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
