package com.cutedog.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import com.cutedog.app.R
import com.cutedog.app.life.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class LifeSection(val key: String, val title: String, val hint: String, val tint: Color) {
    MEMO("memo", "备忘录", "随手记一件事", Color(0xFFF1CE98)),
    CYCLE("cycle", "经期记录", "记录日期和感受", Color(0xFFF6BDB9)),
    ANNIVERSARY("anniversary", "纪念日", "给特别的日子留封信", Color(0xFFF3BB95)),
    ITEMS("items", "东西放哪了", "拍张照，记住位置", Color(0xFFD5BEA3)),
    CHECKLIST("checklist", "出门清单", "打包前勾一勾", Color(0xFFC0CFAC)),
    FOOD("food", "今天吃什么", "让糯米抽一个", Color(0xFFF6D587))
}

@Composable
internal fun LifeBackButton(back: () -> Unit) {
    IconButton(onClick = back, modifier = Modifier.testTag("life_back")
        .semantics { contentDescription = "返回日常" }) {
        Box(Modifier.rotate(180f)) { MemoGlyph(MemoIcon.NEXT, 24.dp, MaterialTheme.colorScheme.primary) }
    }
}

@Composable
internal fun LifeScreen(
    section: LifeSection?, pending: Int, open: (LifeSection?) -> Unit,
    review: VoiceReview? = null,
    memo: @Composable (() -> Unit) -> Unit
) {
    val back: () -> Unit = { open(null) }
    BackHandler(enabled = section != null, onBack = back)
    if (section == null) {
        LifeHub(pending, open)
    } else if (section == LifeSection.MEMO) {
        memo(back)
    } else {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LifeBackButton(back)
                Text(section.title, style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).padding(start = 6.dp))
                LifeObject(section, 46.dp)
            }
            key(review?.id) {
                Box(Modifier.weight(1f).fillMaxWidth().testTag("page_" + section.key)) {
                when (section) {
                    LifeSection.CYCLE -> CyclePage(review?.action)
                    LifeSection.ANNIVERSARY -> AnniversaryPage(review?.action)
                    LifeSection.ITEMS -> ItemPage(review?.action)
                    LifeSection.CHECKLIST -> ChecklistPage(review?.action)
                    LifeSection.FOOD -> FoodPage(review?.action)
                    LifeSection.MEMO -> Unit
                }
                }
            }
        }
    }
}

@Composable
private fun LifeHub(pending: Int, open: (LifeSection) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var help by rememberSaveable { mutableStateOf(false) }
    var setup by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    if (help) VoiceExamples { help = false }
    if (setup) DoubaoSettingsDialog { setup = false }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("life_hub")) {
        val columns = if (maxWidth >= 580.dp) 3 else 2
        val rows = LifeSection.entries.size / columns
        val icon = ((maxHeight - 108.dp) / rows - 88.dp).coerceIn(72.dp, 135.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("日常", style = MaterialTheme.typography.headlineLarge)
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("M 月 d 日  EEEE", Locale.CHINESE)),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                Row(Modifier.creamCard(28.dp).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { help = true }, modifier = Modifier.testTag("voice_examples")) {
                        Text("语音指令")
                    }
                    VoiceInputButton(true, onStart = { status = "" }, onText = { status = it },
                        onStatus = { status = it }, onSetup = { setup = true })
                }
            }
            if (status.isNotBlank()) Text(status, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
            for (row in LifeSection.entries.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    for (entry in row) {
                        LifeTile(entry, icon, pending, Modifier.weight(1f).fillMaxHeight()) { open(entry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LifeTile(entry: LifeSection, side: Dp, pending: Int, modifier: Modifier, open: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < .35f
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !LocalQuietMotion.current) .954f else 1f,
        spring(dampingRatio = .65f, stiffness = 720f), label = "轻按日常")
    Column(modifier.arrive(entry, entry.ordinal * 26)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .creamCard(26.dp).testTag("life_" + entry.key)
        .clickable(interactionSource = source, indication = LocalIndication.current, onClick = open)
        .drawWithCache {
            val ink = entry.tint.copy(alpha = if (dark) .23f else .68f)
            val wash = Brush.radialGradient(listOf(ink, Color.Transparent),
                Offset(size.width * .83f, size.height * .24f), size.width * .95f)
            val rim = Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .12f else .72f),
                Color.Transparent, entry.tint.copy(alpha = .08f)))
            val center = Offset(size.width * .49f, side.toPx() * .55f + 10.dp.toPx())
            val radius = side.toPx() * .51f
            onDrawBehind {
                drawRect(wash)
                drawCircle(rim, radius, center)
                drawCircle(rim, radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        }.padding(horizontal = 15.dp, vertical = 12.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            LifeObject(entry, side)
            Box(Modifier.align(Alignment.TopEnd).size(23.dp)
                .background(c.surface.copy(alpha = .74f), CircleShape), contentAlignment = Alignment.Center) {
                MemoGlyph(MemoIcon.NEXT, 14.dp, c.primary)
            }
        }
        Text(entry.title, style = MaterialTheme.typography.titleMedium)
        Text(if (entry == LifeSection.MEMO && pending > 0) "还有 $pending 件待办" else entry.hint,
            style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
internal fun VoiceExamples(close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val examples = listOf(
        LifeSection.MEMO to "明天九点提醒我，明晚五点开会",
        LifeSection.CYCLE to "记录今天经期开始，有点腰酸",
        LifeSection.ANNIVERSARY to "记一下妈妈的生日是六月八号",
        LifeSection.ITEMS to "记住护照放在衣柜第二层\n护照放哪了",
        LifeSection.CHECKLIST to "把护照加入旅行清单\n勾选旅行清单里的雨伞",
        LifeSection.FOOD to "把牛肉面加入正餐\n帮我抽个早餐"
    )
    AlertDialog(onDismissRequest = close, title = { Text("试着这样说") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("在日常、陪伴或桌宠菜单按住麦克风，说完松手。需要改动记录时，先核对再保存。")
                examples.forEach { (section, phrase) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LifeObject(section, 38.dp)
                        Column {
                            Text(section.title, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                            Text(phrase, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Text("语音会发给豆包听写。指令保存在本机聊天记录里，后续对话会跳过这些指令。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("知道了") } })
}

/** The six clay miniatures share one transparent 3 by 2 atlas. */
@Composable
internal fun LifeObject(entry: LifeSection, side: Dp) {
    val atlas = ImageBitmap.imageResource(R.drawable.life_icons)
    Canvas(Modifier.size(side)) {
        val cell = atlas.width / 3
        val n = size.minDimension.toInt()
        val pivot = Offset(size.width * .5f, size.height * .88f)
        withTransform({ scale(1f, .19f, pivot) }) {
            drawCircle(Brush.radialGradient(listOf(Color(0x556E442D), Color.Transparent), pivot, n * .43f),
                n * .43f, pivot)
        }
        drawImage(atlas, srcOffset = IntOffset(entry.ordinal % 3 * cell, entry.ordinal / 3 * cell),
            srcSize = IntSize(cell, cell), dstSize = IntSize(n, n), filterQuality = FilterQuality.Medium)
    }
}
