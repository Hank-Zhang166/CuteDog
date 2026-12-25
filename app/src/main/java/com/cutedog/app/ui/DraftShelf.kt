package com.cutedog.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class DraftSample(val title: String, val detail: String)

/** The examples never enter the user's list, search results or backups. */
@Composable
internal fun DraftShelf(
    page: String,
    samples: List<DraftSample>,
    initiallyOpen: Boolean,
    onPick: (Int) -> Unit
) {
    val c = MaterialTheme.colorScheme
    var open by rememberSaveable(initiallyOpen) { mutableStateOf(initiallyOpen) }
    val angle by animateFloatAsState(if (open) 90f else 0f, label = "展开示例")
    val position = rememberScrollState()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(page + "_examples")
            .clip(RoundedCornerShape(14.dp))
            .semantics { stateDescription = if (open) "已展开" else "已收起" }
            .clickable(role = Role.Button) { open = !open }.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("常用示例", style = MaterialTheme.typography.titleMedium)
            Text(if (open) "点选后可修改" else "共 ${samples.size} 个", modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
            Box(Modifier.size(28.dp).background(c.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer { rotationZ = angle }) { MemoGlyph(MemoIcon.NEXT, 16.dp, c.primary) }
            }
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top)) {
            Row(Modifier.horizontalScroll(position).padding(start = 3.dp, end = 3.dp, top = 3.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                samples.forEachIndexed { index, sample ->
                    val accent = when (index % 4) {
                        0 -> Color(0xFFDE9A56)
                        1 -> Color(0xFF8DA691)
                        2 -> Color(0xFFD78B7E)
                        else -> Color(0xFF8C98B3)
                    }
                    val interactions = remember { MutableInteractionSource() }
                    val pressed by interactions.collectIsPressedAsState()
                    val scale by animateFloatAsState(if (pressed) .955f else 1f,
                        spring(dampingRatio = .72f, stiffness = 650f), label = "按下示例")
                    Column(Modifier.widthIn(min = 122.dp, max = 176.dp)
                        .testTag(page + "_example_" + index)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .creamCard(16.dp)
                        .background(Brush.linearGradient(listOf(accent.copy(alpha = .23f), Color.Transparent)))
                        .clickable(interactions, LocalIndication.current, role = Role.Button,
                            onClickLabel = "用示例新建草稿") { onPick(index) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.width(4.dp).height(14.dp).background(accent, CircleShape))
                            Text(sample.title, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(sample.detail, style = MaterialTheme.typography.labelSmall,
                            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
