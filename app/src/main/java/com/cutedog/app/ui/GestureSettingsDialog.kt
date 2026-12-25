package com.cutedog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutedog.app.pet.OverlayService
import com.cutedog.app.pet.PetPress
import com.cutedog.app.pet.PetSettings
import kotlin.math.roundToInt

@Composable
internal fun GestureSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PetSettings(context) }
    var tap by rememberSaveable { mutableStateOf(prefs.tapAction) }
    var petting by rememberSaveable { mutableStateOf(prefs.pettingEnabled) }
    var hold by rememberSaveable { mutableFloatStateOf(prefs.dragHoldMs.toFloat()) }
    var x by rememberSaveable { mutableFloatStateOf(prefs.defaultX) }
    var y by rememberSaveable { mutableFloatStateOf(prefs.defaultY) }
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.94f).padding(14.dp), shape = RoundedCornerShape(28.dp), color = colors.background) {
            Column(Modifier.milkBackground().arrive(Unit).padding(vertical = 14.dp)) {
                Text("用你习惯的方式互动", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SoftCard(Modifier.fillMaxWidth()) {
                        Text("轻点身上的动作", style = MaterialTheme.typography.titleMedium)
                        Text("头、爪和尾巴各有反应。这里选择轻点躯干时的动作。双击打开互动菜单。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        GestureOptions(tap, listOf("pet" to "摸摸", "wave" to "打招呼", "cuddle" to "抱抱")) { tap = it }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("识别轻抚动作", modifier = Modifier.weight(1f))
                            CreamSwitch(petting, { petting = it })
                        }
                        Text("长按多久开始拖动", style = MaterialTheme.typography.titleMedium)
                        Text("${hold.toInt()} 毫秒后可以拖动。" + if (prefs.locked) "请先在外观中解除位置锁定。" else "",
                            style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                        Slider(hold, { hold = it.roundToInt().toFloat() },
                            valueRange = PetPress.MIN_HOLD.toFloat()..PetPress.MAX_HOLD.toFloat(),
                            steps = (PetPress.MAX_HOLD - PetPress.MIN_HOLD) / PetPress.HOLD_STEP - 1,
                            modifier = Modifier.semantics { contentDescription = "长按拖动等待时间" })
                    }
                    SoftCard(Modifier.fillMaxWidth()) {
                        Text("默认出现位置", style = MaterialTheme.typography.titleMedium)
                        Text("轻点示意图放下爪印，或用滑块微调。", style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            BoxWithConstraints(Modifier.width(88.dp).height(152.dp)
                                .background(Brush.linearGradient(listOf(colors.tertiaryContainer, colors.surfaceVariant)),
                                    RoundedCornerShape(18.dp))
                                .pointerInput(Unit) {
                                    detectTapGestures {
                                        val radius = 17.dp.toPx()
                                        x = ((it.x - radius) / (size.width - 2 * radius).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        y = ((it.y - radius) / (size.height - 2 * radius).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                    }
                                }) {
                                PawMark(Modifier.offset((maxWidth - 34.dp) * x, (maxHeight - 34.dp) * y).size(34.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text("屏幕横向 · ${(x * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                                Slider(x, { x = it }, valueRange = 0f..1f, modifier = Modifier.semantics { contentDescription = "默认位置横向" })
                                Text("屏幕纵向 · ${(y * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                                Slider(y, { y = it }, valueRange = 0f..1f, modifier = Modifier.semantics { contentDescription = "默认位置纵向" })
                            }
                        }
                        TextButton(onClick = { x = prefs.xFraction; y = prefs.yFraction }) { Text("使用小狗当前的位置") }
                        CreamButton(onClick = { prefs.defaultX = x; prefs.defaultY = y; OverlayService.resetPosition(context); context.message("已恢复到默认位置。") }, modifier = Modifier.fillMaxWidth()) { Text("立即恢复默认位置") }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = {
                        prefs.tapAction = tap
                        prefs.pettingEnabled = petting
                        prefs.dragHoldMs = hold.toInt()
                        prefs.defaultX = x
                        prefs.defaultY = y
                        context.message("互动方式已保存。")
                        onDismiss()
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).coffeeButton(), shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
                        Text("保存设置")
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureOptions(current: String, options: List<Pair<String, String>>, choose: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (value, title) -> CreamChip(current == value, { choose(value) }, label = { Text(title) }) } }
}
