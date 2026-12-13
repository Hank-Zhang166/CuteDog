package com.cutedog.app.life

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.coffeeButton
import com.cutedog.app.ui.creamCard
import java.time.LocalTime
import kotlin.math.sin

private val menus = listOf(
    ChoiceGroup("早餐", listOf("豆浆油条", "鲜肉小馄饨", "鸡蛋三明治", "小笼包")),
    ChoiceGroup("正餐", listOf("番茄牛腩饭", "菌菇鸡汤面", "麻辣香锅", "寿司", "水饺")),
    ChoiceGroup("夜宵", listOf("烤串", "皮蛋瘦肉粥", "小龙虾", "关东煮"))
)

@Composable
internal fun FoodPage() {
    val selected = when (LocalTime.now().hour) {
        in 5..10 -> "早餐"
        in 11..20 -> "正餐"
        else -> "夜宵"
    }
    ChoicePage(food = true, examples = ChoiceBook(menus, selected))
}

@Composable
internal fun FoodPanel(group: ChoiceGroup, pick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val result = group.draws.lastOrNull()
    val count = group.items.size
    val bounce = remember { Animatable(1f) }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(turn) {
        if (turn > 0) {
            bounce.snapTo(0f)
            bounce.animateTo(1f, tween(590))
        }
    }
    Column(Modifier.fillMaxWidth().creamCard()
        .background(Brush.linearGradient(listOf(c.surface, c.tertiaryContainer)))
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
            }
            Spacer(Modifier.width(12.dp))
            NoodleBowl { bounce.value }
        }
        if (count > 0) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { pick(); turn++ },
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
        drawOval(cocoa.copy(.16f),p(10,80),wh(80,12))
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
            drawArc(Brush.linearGradient(listOf(Color(0xFFFFDC9D),Color(0xFFB55729)), p(16,48),p(72,80)),
                0f,180f,true,p(9,16),wh(82,66))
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
