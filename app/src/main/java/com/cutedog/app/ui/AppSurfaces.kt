package com.cutedog.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Keep the light stationary behind the scrolling content. */
@Composable
internal fun Modifier.milkBackground(): Modifier {
    val c = MaterialTheme.colorScheme
    val night = c.surface.luminance() < .35f
    return drawWithCache {
        val paper = Brush.linearGradient(listOf(c.surfaceBright, c.background, c.surfaceContainerHighest))
        val warm = Brush.radialGradient(listOf(Color(0xFFFFB96D).copy(alpha = if (night) .07f else .22f),
            Color.Transparent), Offset(size.width, size.height * .13f), size.minDimension.coerceAtLeast(1f))
        val light = Color.White.copy(alpha = if (night) .025f else .40f)
        val glass = Brush.linearGradient(0f to light, .16f to Color.Transparent, .28f to light,
            .38f to Color.Transparent, .43f to light, .57f to Color.Transparent,
            start = Offset.Zero, end = Offset(size.width, size.height * .48f))
        onDrawBehind {
            drawRect(paper)
            drawRect(warm)
            drawRect(glass)
        }
    }
}

/** Only animate the incoming layer so outgoing dialogs, cameras and microphones close immediately. */
@Composable
internal fun Modifier.arrive(page: Any?, delay: Int = 0): Modifier {
    if (LocalQuietMotion.current) return this
    val progress = remember(page) { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f, tween(250, delay, LinearOutSlowInEasing))
    }
    return graphicsLayer {
        translationY = 12.dp.toPx() * (1f - progress.value)
        alpha = .68f + progress.value * .32f
    }
}

internal fun navTag(index: Int) = if (index == 1) "life_trip" else "nav_$index"

@Composable
internal fun BottomTabs(labels: List<String>, active: Int, choose: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val quiet = LocalQuietMotion.current
    val slide by animateFloatAsState(active.toFloat(), if (quiet) snap() else
        spring(dampingRatio = .86f, stiffness = 650f), label = "当前页面")
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 7.dp)
        .creamCard(32.dp).padding(5.dp)) {
        Box(Modifier.matchParentSize().graphicsLayer {
            translationX = (slide - (labels.size - 1) / 2f) * size.width / labels.size
        }, contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / labels.size).coffeeButton(28.dp))
        }
        Row(Modifier.selectableGroup().fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                val selected = active == index
                val ink by animateColorAsState(if (selected) c.onPrimary else c.onSurfaceVariant,
                    tween(if (quiet) 0 else 160), label = "导航文字")
                val zoom by animateFloatAsState(if (selected && !quiet) 1.08f else 1f, label = "导航图标")
                Column(Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).testTag(navTag(index))
                    .selectable(selected, role = Role.Tab, onClick = { choose(index) })
                    .heightIn(min = 58.dp).padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.graphicsLayer { scaleX = zoom; scaleY = zoom }) { NavGlyph(index, selected, ink) }
                    Spacer(Modifier.height(3.dp))
                    Text(label, color = ink, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
