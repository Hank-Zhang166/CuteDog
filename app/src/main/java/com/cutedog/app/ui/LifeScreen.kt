package com.cutedog.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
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
internal fun HomeTools(
    hints: Map<LifeSection, HomeHint>, open: (LifeSection) -> Unit, quick: (LifeSection) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("home_tools")) {
        val ratio = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = when {
            maxWidth >= 592.dp * ratio -> 3
            maxWidth >= 278.dp && ratio <= 1.65f -> 2
            else -> 1
        }
        val gap = 11.dp
        val cell = (maxWidth - gap * (columns - 1)) / columns
        val side = (cell * .315f).coerceIn(40.dp, 72.dp)
        val compact = cell < 178.dp * ratio
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in LifeSection.entries.filterNot { it == LifeSection.TRIP }.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (entry in row) {
                        LifeTile(entry, side, compact, hints[entry], Modifier.weight(1f).fillMaxHeight(),
                            { open(entry) }, { quick(entry) })
                    }
                }
            }
        }
    }
}

@Composable
private fun LifeTile(
    entry: LifeSection, side: Dp, compact: Boolean, hint: HomeHint?, modifier: Modifier,
    open: () -> Unit, quick: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < .35f
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !LocalQuietMotion.current) .965f else 1f,
        spring(dampingRatio = .65f, stiffness = 720f), label = "轻按日常")
    val action = when (entry) {
        LifeSection.MEMO -> "记待办"
        LifeSection.CYCLE -> "记今天"
        LifeSection.ANNIVERSARY -> "记日子"
        LifeSection.ITEMS -> "记位置"
        LifeSection.CHECKLIST -> "加物品"
        LifeSection.FOOD -> "抽一签"
        LifeSection.TRIP -> return
    }
    Column(modifier.arrive(entry, entry.ordinal * 20)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .creamCard(23.dp)
        .drawWithCache {
            val wash = Brush.radialGradient(listOf(entry.tint.copy(alpha = if (dark) .21f else .65f), Color.Transparent),
                Offset(size.width * .17f, size.height * .17f), size.width * .96f)
            onDrawBehind { drawRect(wash) }
        }) {
        Row(Modifier.fillMaxWidth().weight(1f).testTag("life_" + entry.key)
            .clickable(interactionSource = source, indication = LocalIndication.current,
                onClickLabel = "打开" + entry.title, onClick = open)
            .padding(start = if (compact) 6.dp else 10.dp, end = 7.dp, top = 10.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            LifeObject(entry, side)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.title, style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
                val caption = if (entry == LifeSection.ANNIVERSARY && hint?.detail != null)
                    "${hint.label} · ${hint.detail}" else hint?.label.orEmpty()
                Text(caption, color = if (hint?.urgent == true) c.error else c.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("hint_" + entry.key))
            }
        }
        val draw = entry == LifeSection.FOOD
        // A separate touch target avoids entering the full page when adding a single record.
        Button(onClick = quick, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
            .heightIn(min = 48.dp).testTag("quick_" + entry.key),
            colors = ButtonDefaults.buttonColors(containerColor = if (draw) c.primary
                else lerp(c.surfaceBright, entry.tint, if (dark) .14f else .42f),
                contentColor = if (draw) c.onPrimary else c.primary),
            shape = RoundedCornerShape(15.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp)) {
            if (!draw) {
                MemoGlyph(MemoIcon.ADD, 15.dp, c.primary)
                Spacer(Modifier.width(4.dp))
            }
            Text(action, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(6.dp))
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
        LifeSection.TRIP to "新建旅行计划，叫厦门之行，明天到后天\n给厦门之行添加一站，明天中午十二点，午餐，沙茶面馆\n记个行程，明天下午两点到三点半，坐地铁去植物园，备注西门入园\n下一站去哪？"
    )
    AlertDialog(onDismissRequest = close, title = { Text("试着这样说") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("按住小狗不动 1 秒，看到麦克风后说话，松手发送。也可直接按住麦克风。改动记录前请核对。")
                Text("桌面连续操作", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                Text("「明天下午三点提醒我去拿快递，顺便把雨衣加入旅行清单」\n按住核对卡或小狗接着说「第一条改成四点半」。核对后说「确认保存」或「取消」。",
                    style = MaterialTheme.typography.bodyMedium)
                Text("「明天我要去重庆玩三天，早上八点出发，提醒我带身份证、充电宝和雨伞」\n一次核对旅行、出发站点、行李清单和提醒。出发前还可以问「明天出门还有什么没准备好？」",
                    style = MaterialTheme.typography.bodyMedium)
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
