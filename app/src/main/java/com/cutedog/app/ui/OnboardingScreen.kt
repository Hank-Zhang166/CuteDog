package com.cutedog.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cutedog.app.pet.PetSettings

/** No permission request or remote connection happens during introduction. */
@Composable
internal fun OnboardingScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PetSettings(context.applicationContext) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var quiet by rememberSaveable { mutableStateOf(prefs.activity == "quiet") }
    var reduced by rememberSaveable { mutableStateOf(prefs.reducedMotion) }
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }
    val headings = listOf("你好，我是${prefs.name}", "记住小事，腾出心情", "把陪伴带到屏幕上", "你来决定，记住什么", "我们慢慢来")
    val descriptions = listOf(
        "一只住在手机里的萨摩耶。你可以轻轻摸摸我，也可以只是让我安静地陪一会儿。",
        "点首页的「备忘录」就能打字记录。连接豆包后，按住麦克风说一句，松手就会打开草稿。核对后点保存。",
        "我默认只在手机桌面出现，打开其他应用时就躲起来。在「小狗」里开启悬浮窗和使用情况访问，让我能认出桌面。也可以选「始终悬浮」，只需悬浮窗权限。",
        "聊天需要连接你选择的模型服务。普通聊天会携带近期对话，长期记忆默认关闭。",
        "选一个舒服的节奏。以后想调整，随时去「小狗」里看看。"
    )
    Surface(Modifier.fillMaxSize().testTag("onboarding"), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().milkBackground(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 20.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PawMark(Modifier.size(42.dp))
                        Text("CuteDog", style = MaterialTheme.typography.titleMedium, color = colors.primary)
                    }
                    TextButton(onClick = onFinish, modifier = Modifier.testTag("onboarding_skip")) { Text("稍后了解") }
                }
                Column(Modifier.weight(1f).verticalScroll(scroll).arrive(step),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Text(headings[step], style = MaterialTheme.typography.headlineLarge, modifier = Modifier.fillMaxWidth().semantics { heading() })
                    Text(descriptions[step], style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
                    when (step) {
                        0 -> SoftCard(Modifier.fillMaxWidth().arrive(step, 60)) {
                            Row(Modifier.fillMaxWidth().background(Brush.linearGradient(
                                listOf(colors.surfaceBright, colors.tertiaryContainer)), RoundedCornerShape(20.dp))
                                .padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                                listOf(LifeSection.MEMO, LifeSection.ANNIVERSARY, LifeSection.FOOD).forEach {
                                    LifeObject(it, 60.dp)
                                }
                            }
                            Text("第一次见面", style = MaterialTheme.typography.titleMedium)
                            Text("备忘录、纪念日、今天吃什么……六个小工具都在首页最上方，没有网络也能用。想让我住到桌面上，去「小狗」里设置就好。",
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        1 -> IntroCard(LifeSection.MEMO, "试着这样说", "“明天九点提醒我，明晚五点开会。”",
                            "明天 09:00 提醒，17:00 开会。需要通知时再授权。")
                        2 -> IntroCard(LifeSection.CHECKLIST, "双击小狗打开菜单", "可以玩球、喂食或按住麦克风说话。点菜单外就能收起。",
                            "想移动我，稍按一下再拖。通知和应用里都可以隐藏或停止桌宠。")
                        3 -> IntroCard(LifeSection.ITEMS, "语音指令保存在本机", "按住说话时，豆包会实时听写本次语音。",
                            "识别出的指令留在本机聊天记录里，后续对话会跳过这些指令。")
                        4 -> {
                            SoftCard(Modifier.fillMaxWidth()) {
                                OnboardingToggle("更安静地陪伴", "减少主动走动，适合专注和休息。", quiet) { quiet = it; prefs.activity = if (it) "quiet" else "balanced" }
                                HorizontalDivider(color = colors.outlineVariant)
                                OnboardingToggle("减少动态效果", "降低动作强度，给眼睛更多休息。", reduced) { reduced = it; prefs.reducedMotion = it }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(headings.size) { index ->
                        val ink by animateColorAsState(if (index <= step) colors.primary else colors.secondaryContainer,
                            tween(if (LocalQuietMotion.current) 0 else 180), label = "引导进度")
                        Spacer(Modifier.weight(1f).height(6.dp).background(ink, RoundedCornerShape(5.dp)))
                    }
                    Text("${step + 1} / 5", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp))
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (step > 0) CreamButton(onClick = { step-- }, modifier = Modifier.heightIn(min = 52.dp)) { Text("上一步") }
                    Button(onClick = { if (step == 4) onFinish() else step++ },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("onboarding_next").coffeeButton(),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
                        Text(if (step == 4) "开始陪伴" else "继续")
                    }
                }
            }
        }
    }
}

@Composable
private fun IntroCard(section: LifeSection, title: String, note: String, detail: String) {
    SoftCard(Modifier.fillMaxWidth().arrive(section, 60)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LifeObject(section, 58.dp)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Text(note, style = MaterialTheme.typography.bodyLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OnboardingToggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        CreamSwitch(checked, onChange)
    }
}
