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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

internal enum class LifeSection(val key: String, val title: String, val tint: Color) {
    MEMO("memo", "备忘录", Color(0xFFF1CE98)),
    CYCLE("cycle", "经期记录", Color(0xFFF6BDB9)),
    ANNIVERSARY("anniversary", "纪念日", Color(0xFFF3BB95)),
    ITEMS("items", "东西放哪了", Color(0xFFD5BEA3)),
    CHECKLIST("checklist", "出门清单", Color(0xFFC0CFAC)),
    FOOD("food", "今天吃什么", Color(0xFFF6D587)),
    TRIP("trip", "旅行计划", Color(0xFFB3D7CA))
}

@Composable
internal fun LifeBackButton(back: () -> Unit) {
    IconButton(onClick = back, modifier = Modifier.testTag("life_back")
        .semantics { contentDescription = "返回首页" }) {
        Box(Modifier.rotate(180f)) { MemoGlyph(MemoIcon.NEXT, 24.dp, MaterialTheme.colorScheme.primary) }
    }
}

@Composable
internal fun LifeScreen(
    section: LifeSection, back: () -> Unit,
    review: VoiceReview? = null,
    memo: @Composable (() -> Unit) -> Unit
) {
    BackHandler(onBack = back)
    if (section == LifeSection.MEMO) {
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
                    LifeSection.TRIP -> TripPage(review?.action)
                    LifeSection.MEMO -> Unit
                }
                }
            }
        }
    }
}

@Composable
internal fun HomeVoiceControls(onStatus: (String) -> Unit) {
    var help by rememberSaveable { mutableStateOf(false) }
    var setup by rememberSaveable { mutableStateOf(false) }
    if (help) VoiceExamples { help = false }
    if (setup) DoubaoSettingsDialog { setup = false }
    Row(Modifier.creamCard(28.dp).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { help = true }, modifier = Modifier.testTag("voice_examples"),
            contentPadding = PaddingValues(horizontal = 9.dp)) { Text("语音指令") }
        VoiceInputButton(true, onStart = { onStatus("") }, onText = onStatus,
            onStatus = onStatus, onSetup = { setup = true })
    }
}

@Composable
internal fun HomeTools(pending: Int, hints: Map<LifeSection, HomeHint>, open: (LifeSection) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("home_tools")) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = if (maxWidth >= 300.dp * fontScale) 3 else 2
        val gap = 9.dp
        val cell = (maxWidth - gap * (columns - 1)) / columns
        val icon = (cell * .50f).coerceIn(42.dp, 68.dp)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in LifeSection.entries.filterNot { it == LifeSection.TRIP }.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (entry in row) {
                        LifeTile(entry, icon, pending, hints[entry], Modifier.weight(1f).fillMaxHeight()) { open(entry) }
                    }
                }
            }
            TravelTile(hints[LifeSection.TRIP]) { open(LifeSection.TRIP) }
        }
    }
}

@Composable
private fun LifeTile(entry: LifeSection, side: Dp, pending: Int, hint: HomeHint?, modifier: Modifier, open: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < .35f
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !LocalQuietMotion.current) .954f else 1f,
        spring(dampingRatio = .65f, stiffness = 720f), label = "轻按日常")
    Column(modifier.arrive(entry, entry.ordinal * 26)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .creamCard(22.dp).testTag("life_" + entry.key)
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
        }.padding(horizontal = 5.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            LifeObject(entry, side)
            if (entry == LifeSection.MEMO && pending > 0) {
                Box(Modifier.align(Alignment.TopEnd).padding(end = 3.dp)
                    .background(c.primary, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp)
                    .semantics { contentDescription = "还有 $pending 件待办" }) {
                    Text(if (pending > 99) "99+" else pending.toString(), style = MaterialTheme.typography.labelSmall, color = c.onPrimary)
                }
            }
        }
        Text(entry.title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 3.dp))
        Text(hint?.label.orEmpty(), color = if (hint?.urgent == true) c.error else c.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("hint_" + entry.key).padding(top = 2.dp))
    }
}

@Composable
internal fun VoiceExamples(close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val examples = listOf(
        LifeSection.MEMO to "明晚五点开会，明天九点提醒我",
        LifeSection.CYCLE to "记录今天经期开始，有点腰酸",
        LifeSection.ANNIVERSARY to "记一下妈妈的生日是六月八号",
        LifeSection.ITEMS to "记住护照放在衣柜第二层\n护照放哪了",
        LifeSection.CHECKLIST to "把护照加入旅行清单\n勾选旅行清单里的雨伞",
        LifeSection.FOOD to "把牛肉面加入正餐\n今天中午我吃什么嘛？",
        LifeSection.TRIP to "记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园\n下一站去哪？"
    )
    AlertDialog(onDismissRequest = close, title = { Text("试着这样说") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("按住小狗不动 0.5 秒，看到麦克风后说话，松手发送。也可直接按住麦克风。改动记录前请核对。")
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
    if (entry == LifeSection.TRIP) return TravelSuitcase(side)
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
