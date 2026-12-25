package com.cutedog.app.ui

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutedog.app.pet.PetSettings
import kotlin.math.hypot

internal data class PetRegion(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun asRect() = RectF(left, top, right, bottom)
    fun encode() = "$left,$top,$right,$bottom"
    companion object {
        fun from(value: RectF) = PetRegion(value.left, value.top, value.right, value.bottom)
        fun decode(value: String): PetRegion { val p = value.split(',').map(String::toFloat); return PetRegion(p[0], p[1], p[2], p[3]) }
    }
}

/** Pure constrained geometry shared by dragging and accessible sliders. */
internal fun moveRegion(region: PetRegion, dx: Float, dy: Float, corner: Int): PetRegion {
    val minimum = .08f
    return when (corner) {
        0 -> region.copy(left = (region.left + dx).coerceIn(0f, region.right - minimum), top = (region.top + dy).coerceIn(0f, region.bottom - minimum))
        1 -> region.copy(right = (region.right + dx).coerceIn(region.left + minimum, 1f), top = (region.top + dy).coerceIn(0f, region.bottom - minimum))
        2 -> region.copy(right = (region.right + dx).coerceIn(region.left + minimum, 1f), bottom = (region.bottom + dy).coerceIn(region.top + minimum, 1f))
        3 -> region.copy(left = (region.left + dx).coerceIn(0f, region.right - minimum), bottom = (region.bottom + dy).coerceIn(region.top + minimum, 1f))
        else -> { val x = dx.coerceIn(-region.left, 1 - region.right); val y = dy.coerceIn(-region.top, 1 - region.bottom); region.copy(left = region.left + x, right = region.right + x, top = region.top + y, bottom = region.bottom + y) }
    }
}

@Composable
internal fun PetRegionEditor(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PetSettings(context) }
    var activeValue by rememberSaveable { mutableStateOf(PetRegion.from(prefs.activityRect).encode()) }
    var forbiddenValue by rememberSaveable { mutableStateOf(prefs.forbiddenRects.joinToString(";") { PetRegion.from(it).encode() }) }
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var confined by rememberSaveable { mutableStateOf(prefs.confinement == "region") }
    var error by remember { mutableStateOf<String?>(null) }
    val active = PetRegion.decode(activeValue)
    val forbidden = if (forbiddenValue.isBlank()) emptyList() else forbiddenValue.split(';').map(PetRegion::decode)
    val chosen = forbidden.getOrNull(selected) ?: active
    fun update(region: PetRegion) {
        error = null
        if (selected < 0) activeValue = region.encode()
        else forbiddenValue = forbidden.toMutableList().also { it[selected] = region }.joinToString(";") { it.encode() }
    }
    val currentRegion by rememberUpdatedState(chosen)
    val currentUpdate by rememberUpdatedState<(PetRegion) -> Unit>({ update(it) })
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .35f
    val green = if (dark) Color(0xFFA4D9BB) else Color(0xFF346C52)
    val red = if (dark) Color(0xFFFFA498) else Color(0xFFAA472F)
    val ink = if (selected < 0) green else red
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.95f).padding(12.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.milkBackground().arrive(Unit).padding(18.dp)) {
                Text("给小狗留一块天地", style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("拖动选中区域移动，拉四角缩放。红色区域会被避开。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("只在绿色区域内活动", modifier = Modifier.weight(1f)); CreamSwitch(confined, { confined = it }) }
                    Column(Modifier.fillMaxWidth().creamCard(22.dp).padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text((if (selected < 0) "活动区域" else "避让 ${selected + 1}") +
                            "   ·   宽 ${((chosen.right - chosen.left) * 100).toInt()}%   高 ${((chosen.bottom - chosen.top) * 100).toInt()}%",
                            color = ink, style = MaterialTheme.typography.labelLarge)
                        Canvas(Modifier.width(172.dp).height(264.dp).background(colors.surfaceContainerHighest, RoundedCornerShape(20.dp))
                            .padding(10.dp).semantics { contentDescription = "活动范围示意图。可通过下方滑块调整边界。" }.pointerInput(selected) {
                            var corner = -1
                            detectDragGestures(onDragStart = { start ->
                                val chosen = currentRegion
                                val corners = listOf(Offset(chosen.left * size.width, chosen.top * size.height), Offset(chosen.right * size.width, chosen.top * size.height), Offset(chosen.right * size.width, chosen.bottom * size.height), Offset(chosen.left * size.width, chosen.bottom * size.height))
                                corner = corners.indices.minByOrNull { hypot((corners[it].x - start.x).toDouble(), (corners[it].y - start.y).toDouble()) } ?: -1
                                if (corner >= 0 && (corners[corner] - start).getDistance() > 34.dp.toPx()) corner = -1
                            }, onDrag = { change, drag -> change.consume(); currentUpdate(moveRegion(currentRegion, drag.x / size.width, drag.y / size.height, corner)) })
                        }) {
                            drawRoundRect(Brush.linearGradient(listOf(colors.surfaceBright, colors.tertiaryContainer)),
                                cornerRadius = CornerRadius(12.dp.toPx()))
                            repeat(5) { col ->
                                repeat(9) { row ->
                                    drawCircle(colors.outline.copy(alpha = .32f), 1.5.dp.toPx(),
                                        Offset((col + .5f) * size.width / 5, (row + .5f) * size.height / 9))
                                }
                            }
                            fun paint(region: PetRegion, color: Color, focus: Boolean) {
                                val origin = Offset(region.left * size.width, region.top * size.height)
                                val extent = Size((region.right - region.left) * size.width, (region.bottom - region.top) * size.height)
                                val radius = CornerRadius(8.dp.toPx())
                                drawRoundRect(Brush.linearGradient(
                                    listOf(color.copy(alpha = .18f), color.copy(alpha = if (focus) .50f else .28f)),
                                    origin, origin + Offset(extent.width, extent.height)), origin, extent, radius)
                                drawRoundRect(color, origin, extent, radius, style = Stroke(if (focus) 2.dp.toPx() else 1.dp.toPx()))
                                if (focus) listOf(origin, Offset(origin.x + extent.width, origin.y), origin + Offset(extent.width, extent.height), Offset(origin.x, origin.y + extent.height)).forEach {
                                    drawCircle(colors.surface, 8.dp.toPx(), it)
                                    drawCircle(color, 5.5.dp.toPx(), it)
                                }
                            }
                            if (selected >= 0) paint(active, green, false)
                            forbidden.forEachIndexed { index, region -> if (selected != index) paint(region, red, false) }
                            paint(chosen, ink, true)
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        CreamChip(selected < 0, { selected = -1 }, label = { Text("活动区域") })
                        forbidden.forEachIndexed { index, _ -> CreamChip(selected == index, { selected = index }, label = { Text("避让 ${index + 1}") }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CreamButton(onClick = { error = null; forbiddenValue = (forbidden + PetRegion(.3f, .35f, .7f, .55f)).joinToString(";") { it.encode() }; selected = forbidden.size }, enabled = forbidden.size < 8) { Text("＋ 避让区域") }
                        if (selected >= 0) TextButton(onClick = { error = null; forbiddenValue = forbidden.filterIndexed { index, _ -> index != selected }.joinToString(";") { it.encode() }; selected = -1 }) { Text("删除所选") }
                    }
                    RegionSlider("左边界", chosen.left, 0f..(chosen.right - .08f)) { update(chosen.copy(left = it)) }
                    RegionSlider("右边界", chosen.right, (chosen.left + .08f)..1f) { update(chosen.copy(right = it)) }
                    RegionSlider("上边界", chosen.top, 0f..(chosen.bottom - .08f)) { update(chosen.copy(top = it)) }
                    RegionSlider("下边界", chosen.bottom, (chosen.top + .08f)..1f) { update(chosen.copy(bottom = it)) }
                    Text("范围随屏幕尺寸调整，自动避让状态栏与导航区域。桌面图标位置需自行标记。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                error?.let { Text(it, color = colors.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = {
                        try {
                            require(forbidden.none { it.left <= active.left && it.top <= active.top && it.right >= active.right && it.bottom >= active.bottom }) { "避让区域不能覆盖整个活动区域，请留一点活动空间。" }
                            prefs.activityRect = active.asRect(); prefs.forbiddenRects = forbidden.map { it.asRect() }; prefs.confinement = if (confined) "region" else "screen"
                            context.message("活动范围已保存。"); onDismiss()
                        } catch (e: Exception) { error = e.message ?: "无法保存活动范围。" }
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).coffeeButton(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary),
                        shape = RoundedCornerShape(18.dp)) { Text("保存范围") }
                }
            }
        }
    }
}

@Composable
private fun RegionSlider(label: String, value: Float, bounds: ClosedFloatingPointRange<Float>, update: (Float) -> Unit) {
    Column { Text("$label · ${(value * 100).toInt()}%", style = MaterialTheme.typography.labelLarge); Slider(value.coerceIn(bounds.start, bounds.endInclusive), update, valueRange = bounds, modifier = Modifier.semantics { contentDescription = label }) }
}
