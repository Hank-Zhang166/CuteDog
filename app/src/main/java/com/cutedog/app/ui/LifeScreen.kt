package com.cutedog.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
            Box(Modifier.weight(1f).fillMaxWidth().testTag("page_" + section.key)) {
                when (section) {
                    LifeSection.CYCLE -> CyclePage()
                    LifeSection.ANNIVERSARY -> AnniversaryPage()
                    LifeSection.ITEMS -> ItemPage()
                    LifeSection.CHECKLIST -> ChecklistPage()
                    LifeSection.FOOD -> FoodPage()
                    LifeSection.MEMO -> Unit
                }
            }
        }
    }
}

@Composable
private fun LifeHub(pending: Int, open: (LifeSection) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().testTag("life_hub")) {
        val columns = if (maxWidth >= 580.dp) 3 else 2
        val rows = LifeSection.entries.size / columns
        val icon = ((maxHeight - 98.dp) / rows - 94.dp).coerceIn(68.dp, 126.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("日常", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                Text(LocalDate.now().format(DateTimeFormatter.ofPattern("M 月 d 日  EEEE", Locale.CHINESE)),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            for (row in LifeSection.entries.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    for (entry in row) {
                        val tint = entry.tint.copy(alpha = if (colors.surface.luminance() < .35f) .17f else .42f)
                        Column(Modifier.weight(1f).fillMaxHeight().creamCard(24.dp)
                            .background(Brush.linearGradient(listOf(Color.Transparent, tint)))
                            .testTag("life_" + entry.key).clickable { open(entry) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                LifeObject(entry, icon)
                                Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp)) {
                                    MemoGlyph(MemoIcon.NEXT, 16.dp, colors.primary.copy(alpha = .62f))
                                }
                            }
                            Text(entry.title, style = MaterialTheme.typography.titleMedium)
                            Text(if (entry == LifeSection.MEMO && pending > 0) "还有 $pending 件待办" else entry.hint,
                                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The six clay miniatures share one transparent 3 by 2 atlas. */
@Composable
private fun LifeObject(entry: LifeSection, side: Dp) {
    val atlas = ImageBitmap.imageResource(R.drawable.life_icons)
    Canvas(Modifier.size(side)) {
        val cell = atlas.width / 3
        val n = size.minDimension.toInt()
        val pivot = Offset(size.width * .5f, size.height * .88f)
        drawOval(Brush.radialGradient(listOf(Color(0x276E442D), Color.Transparent), pivot, size.width * .39f),
            Offset(size.width * .1f, size.height * .8f), androidx.compose.ui.geometry.Size(size.width * .8f, size.height * .16f))
        drawImage(atlas, srcOffset = IntOffset(entry.ordinal % 3 * cell, entry.ordinal / 3 * cell),
            srcSize = IntSize(cell, cell), dstSize = IntSize(n, n), filterQuality = FilterQuality.Medium)
    }
}
