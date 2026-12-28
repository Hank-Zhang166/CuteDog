package com.cutedog.app.life

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.MemoGlyph
import com.cutedog.app.ui.MemoIcon
import com.cutedog.app.ui.coffeeButton
import com.cutedog.app.ui.creamCard
import java.time.LocalTime
import kotlin.math.sin

@Composable
internal fun FoodPage(voice: VoiceAction? = null) {
    val selected = mealAt(LocalTime.now().hour)
    ChoicePage(food = true, examples = ChoiceBook(mealIdeas, selected), voice = voice as? ChoiceVoice)
}

@Composable
internal fun InactiveDish(
    name: String, first: Boolean, last: Boolean, highlighted: Boolean,
    modifier: Modifier, enable: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < .35f
    val ink = if (dark) Color(0xFFB9B6B2) else Color(0xFF686664)
    val paper = if (dark) Color(0xFF343331) else Color(0xFFF0EFEC)
    val top = if (first) 19.dp else 0.dp
    val end = if (last) 19.dp else 0.dp
    Column(modifier.background(if (highlighted) c.tertiaryContainer else paper, RoundedCornerShape(top, top, end, end))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 16.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(7.dp).background(ink.copy(.32f), CircleShape))
            Text(name, Modifier.weight(1f).padding(vertical = 9.dp), color = ink, style = MaterialTheme.typography.bodyLarge)
            FilledTonalButton(onClick = enable, modifier = Modifier
                .testTag("meal_enable_$name").semantics { contentDescription = "启用$name" },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = c.primaryContainer, contentColor = c.onPrimaryContainer)) {
                MemoGlyph(MemoIcon.ADD, 16.dp)
                Spacer(Modifier.width(4.dp))
                Text("启用")
            }
        }
        if (!last) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = ink.copy(.1f))
    }
}

@Composable
internal fun FoodPanel(group: ChoiceGroup, onTrip: (String) -> Unit, pick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val result = group.draws.lastOrNull()
    val count = group.items.size
    val bounce = remember { Animatable(1f) }
    val progress by animateFloatAsState(group.draws.size.toFloat() / count.coerceAtLeast(1),
        tween(400), label = "菜单轮次")
    LaunchedEffect(result) {
        bounce.snapTo(if (result == null) .7f else 0f)
        bounce.animateTo(1f, tween(if (result == null) 450 else 640))
    }
    Column(Modifier.fillMaxWidth().creamCard(26.dp)
        .background(Brush.linearGradient(listOf(c.surfaceBright, c.surfaceContainerLow, c.tertiaryContainer)))
        .drawBehind {
            val center = Offset(size.width - 68.dp.toPx(), 68.dp.toPx())
            val radius = 92.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(Color(0x55F4A25D), Color.Transparent), center, radius), radius, center)
            drawCircle(Color.White.copy(.34f), 55.dp.toPx(), center, style = Stroke(1.dp.toPx()))
        }
        .padding(horizontal = 18.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(if (result == null) "${group.name}  ·  $count 个选择" else "糯米选中了",
                    color = c.secondary, style = MaterialTheme.typography.labelLarge)
                AnimatedContent(result, transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()).togetherWith(fadeOut(tween(110)))
                }, label = "今日美食") {
                    Text(it ?: if (count == 0) "等你来加菜" else "让我挑一挑",
                        style = MaterialTheme.typography.titleLarge)
                }
                if (count > 1) {
                    Text(if (result == null) "一轮里的菜不重样" else "本轮已抽 ${group.draws.size} / $count",
                        color = c.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(c.outlineVariant)) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight()
                            .background(Brush.horizontalGradient(listOf(c.primary, c.tertiary))))
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            NoodleBowl { bounce.value }
        }
        if (result != null) {
            TextButton(onClick = { onTrip(result) }, modifier = Modifier.testTag("draw_trip")) {
                MemoGlyph(MemoIcon.CALENDAR, 17.dp)
                Spacer(Modifier.width(6.dp))
                Text("把这道美食加到旅行")
            }
        }
        if (count > 0) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = pick,
                enabled = count > 1 || result == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).coffeeButton(),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = c.onPrimary,
                    disabledContainerColor = Color.Transparent, disabledContentColor = c.onPrimary)
            ) {
                Text(when {
                    result == null -> "让糯米抽一个"
                    count == 1 -> "菜单里只有这一道"
                    else -> "换一个"
                })
            }
        }
    }
}

/** Warm ceramic, two chopsticks, a sprig of greens and rising steam. */
@Composable
private fun NoodleBowl(progress: () -> Float) {
    val steam = MaterialTheme.colorScheme.secondary.copy(.6f)
    Canvas(Modifier.size(100.dp)) {
        val s = size.width / 100
        val cocoa = Color(0xFF693520)
        val cream = Color(0xFFFFF3DF)
        val t = progress()
        val hop = sin(t * Math.PI).toFloat()
        fun p(x: Int, y: Int) = Offset(x*s,y*s)
        fun wh(x: Int, y: Int) = Size(x*s,y*s)
        drawOval(Brush.radialGradient(listOf(cocoa.copy(.28f), Color.Transparent), p(50,86), 38*s),
            p(10,80),wh(80,12))
        drawCircle(Brush.radialGradient(listOf(cream.copy(.95f), Color.Transparent), p(36,30), 46*s),
            46*s, p(36,30))
        rotate(sin(t * Math.PI * 3).toFloat() * 12f * hop) {
            for (x in 26..50 step 12) {
                val origin = 34*s - hop*7*s
                val path = Path().apply {
                    moveTo(x*s, origin)
                    cubicTo((x+10)*s,origin-8*s,(x-8)*s,origin-12*s,x*s,origin-20*s)
                }
                drawPath(path, steam, style = Stroke(2.6f*s, cap = StrokeCap.Round))
            }
            drawLine(cocoa,p(58,50),p(76,10),3*s,StrokeCap.Round)
            drawLine(cocoa,p(62,50),p(89,17),3*s,StrokeCap.Round)
            drawRoundRect(cocoa,p(36,73),wh(28,12),CornerRadius(4*s))
            drawArc(Brush.linearGradient(listOf(Color(0xFFFFE8C1),Color(0xFFF7B164),Color(0xFFB45628)), p(16,48),p(72,80)),
                0f,180f,true,p(9,16),wh(82,66))
            drawArc(cream.copy(.68f),5f,168f,false,p(12,19),wh(76,58),style = Stroke(1.2f*s))
            drawOval(cream.copy(.6f),p(17,53),wh(11,4))
            drawOval(cream,p(9,36),wh(82,19))
            drawOval(Color(0xFFA3461F),p(13,39),wh(74,13))
            for (x in 35..66 step 6)
                drawArc(Color(0xFFFFD488),175f,190f,false,p(x,40),wh(13,14),style = Stroke(3*s))
            drawOval(cream,p(22,36),wh(23,15))
            drawCircle(Color(0xFFFFAD32),5*s,p(33,43))
            drawOval(Color(0xFF6A9758),p(62,37),wh(15,10))
            drawOval(Color(0xFF416B48),p(70,32),wh(9,13))
            drawCircle(cocoa,2*s,p(36,63))
            drawCircle(cocoa,2*s,p(64,63))
            drawArc(cocoa,10f,160f,false,p(44,58),wh(12,11),style = Stroke(s*2, cap = StrokeCap.Round))
            for (x in listOf(22,69)) drawOval(Color(0xFFFB9F79),p(x,65),wh(9,4))
        }
    }
}
