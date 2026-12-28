package com.cutedog.app.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cutedog.app.R
import com.cutedog.app.daily.*
import com.cutedog.app.pet.*
import com.cutedog.app.voice.doubao.DoubaoSettings
import com.cutedog.app.voice.showRealtimeMicrophoneConsent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SettingPart(val title: String, val hint: String) {
    LOOK("外观与位置", "名字、大小、活动范围"),
    FEEDBACK("手势与反馈", "触摸、振动、音效"),
    VOICE("语音与指令", "麦克风、模型服务"),
    ACCESS("权限与提醒", "悬浮窗、通知、精确闹钟"),
    DAILY("每日问候", "时间、勿扰、珍藏"),
    DATA("隐私与帮助", "使用说明、新手引导")
}

@Composable
private fun SettingsIndex(select: (SettingPart) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().creamCard(22.dp).padding(vertical = 4.dp)) {
        SettingPart.entries.forEachIndexed { index, part ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp),
                color = colors.outlineVariant.copy(alpha = .75f))
            Row(Modifier.fillMaxWidth().testTag("settings_" + part.name.lowercase())
                .clickable(role = Role.Button) { select(part) }.padding(horizontal = 16.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(39.dp).background(Brush.linearGradient(listOf(colors.surfaceBright,
                    if (index % 2 == 0) colors.tertiaryContainer else colors.secondaryContainer)),
                    RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalContentColor provides colors.primary) {
                        when (part) {
                            SettingPart.LOOK -> PawMark(Modifier.size(28.dp))
                            SettingPart.FEEDBACK -> MemoGlyph(MemoIcon.FILTER, 22.dp)
                            SettingPart.VOICE -> Icon(painterResource(R.drawable.ic_pet_microphone), null, Modifier.size(22.dp))
                            SettingPart.ACCESS -> MemoGlyph(MemoIcon.CLOCK, 22.dp)
                            SettingPart.DAILY -> MemoGlyph(MemoIcon.CALENDAR, 22.dp)
                            SettingPart.DATA -> NavGlyph(1, false)
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(part.title, style = MaterialTheme.typography.titleMedium)
                    Text(part.hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                MemoGlyph(MemoIcon.NEXT, 19.dp, colors.primary)
            }
        }
    }
}

@Composable
internal fun SettingsScreen(onNotificationPermission: () -> Unit, openGreeting: Boolean, greetingOpened: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PetSettings(context.applicationContext) }
    val daily = remember { DailySettings(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(prefs.name) }
    var size by remember { mutableFloatStateOf(prefs.size.toFloat()) }
    var opacity by remember { mutableFloatStateOf(prefs.opacity) }
    var activity by remember { mutableStateOf(prefs.activity) }
    var locked by remember { mutableStateOf(prefs.locked) }
    var boot by remember { mutableStateOf(prefs.boot) }
    var reduced by remember { mutableStateOf(prefs.reducedMotion) }
    var haptics by remember { mutableStateOf(prefs.haptics) }
    var sound by remember { mutableStateOf(prefs.soundEnabled) }
    var volume by remember { mutableFloatStateOf(prefs.soundVolume) }
    var dailyEnabled by remember { mutableStateOf(daily.enabled) }
    var hour by rememberSaveable { mutableIntStateOf(daily.hour) }
    var quietStart by rememberSaveable { mutableIntStateOf(daily.quietStart) }
    var quietEnd by rememberSaveable { mutableIntStateOf(daily.quietEnd) }
    var section by rememberSaveable { mutableStateOf<SettingPart?>(null) }
    var historyVisible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openGreeting) {
        if (openGreeting) {
            section = SettingPart.DAILY
            historyVisible = true
            greetingOpened()
        }
    }
    var aiSettings by remember { mutableStateOf(false) }
    var microphoneSetup by remember { mutableStateOf(false) }
    var voiceExamples by rememberSaveable { mutableStateOf(false) }
    var helpVisible by remember { mutableStateOf(false) }
    var policyVisible by remember { mutableStateOf(false) }
    var regionsVisible by rememberSaveable { mutableStateOf(false) }
    var gesturesVisible by rememberSaveable { mutableStateOf(false) }
    var introductionVisible by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var permissionRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) permissionRevision++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (introductionVisible) {
        BackHandler { introductionVisible = false }
        OnboardingScreen { introductionVisible = false }
        return
    }
    val petLauncher = rememberPetLauncher(onNotificationPermission)
    val overlay = petLauncher.allowed
    val startOverlay = petLauncher.start
    val notifications = remember(permissionRevision) { context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
    val precise = remember(permissionRevision) { Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }
    fun finishMicrophoneSetup() {
        if (DoubaoSettings(context).microphoneUploadAccepted) startOverlay()
        else showRealtimeMicrophoneConsent(context) { accepted -> if (accepted) startOverlay() }
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) finishMicrophoneSetup()
        else context.message("请在系统设置中允许使用麦克风。")
    }
    fun prepareMicrophone() {
        if (!DoubaoSettings(context).hasVoiceKey) {
            microphoneSetup = true
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            finishMicrophoneSetup()
        } else {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    fun saveName() {
        if (name.isBlank()) {
            context.message("名字不能为空。")
            return
        }
        name = name.trim()
        prefs.name = name
        focus.clearFocus()
        context.message("以后就叫我${name}啦。")
    }
    val menuScroll = rememberScrollState()
    fun backToMenu() {
        focus.clearFocus()
        section = null
    }
    BackHandler(enabled = section != null) { backToMenu() }
    Column(Modifier.fillMaxSize().testTag("pet_settings_screen")) {
        val active = section
        if (active == null) {
            Column(Modifier.fillMaxSize().verticalScroll(menuScroll).padding(horizontal = 18.dp, vertical = 16.dp)
                .arrive("settings_menu"), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("我的小狗", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
                        Text(if (overlay) "${prefs.name} · 可在应用上方显示" else "${prefs.name} · 悬浮窗未开启",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    Box(Modifier.size(58.dp).background(Brush.linearGradient(listOf(colors.surfaceBright, colors.tertiaryContainer)),
                        RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) { PawMark(Modifier.size(44.dp)) }
                }
                Button(onClick = ::prepareMicrophone,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp).coffeeButton(22.dp)
                        .testTag("pet_microphone"),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
                    Icon(painterResource(R.drawable.ic_pet_microphone), null, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("启用桌宠麦克风", style = MaterialTheme.typography.titleMedium)
                        Text("按住小狗 1 秒说话", style = MaterialTheme.typography.bodySmall,
                            color = colors.onPrimary.copy(alpha = .85f))
                    }
                }
                Column(Modifier.fillMaxWidth().creamCard(22.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FilledTonalButton(onClick = startOverlay,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                            .testTag("pet_start"),
                        shape = RoundedCornerShape(18.dp)) {
                        Text(when {
                            !overlay -> "授权悬浮窗并召唤"
                            else -> "召唤小狗"
                        })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { OverlayService.hide(context) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("临时隐藏") }
                        TextButton(onClick = {
                            when {
                                Settings.canDrawOverlays(context) -> OverlayService.startFromActivity(context)
                                else -> startOverlay()
                            }
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("恢复显示") }
                        TextButton(onClick = { OverlayService.stop(context); context.message("桌宠已停止。备忘提醒仍会保留。") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("停止桌宠") }
                    }
                }
                SettingsIndex { section = it }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::backToMenu, modifier = Modifier.testTag("settings_back")
                    .semantics { contentDescription = "返回小狗设置" }) {
                    Box(Modifier.rotate(180f)) { MemoGlyph(MemoIcon.NEXT, 24.dp, colors.primary) }
                }
                Text(active.title, style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() })
            }
            key(active) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp).arrive(active)) {
                    when (active) {
                        SettingPart.LOOK -> SoftCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CreamField(name, { name = it.take(16) }, label = { Text("小狗的名字") },
                                    modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(16.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { saveName() }))
                                FilledTonalButton(onClick = ::saveName, contentPadding = PaddingValues(horizontal = 14.dp),
                                    shape = RoundedCornerShape(16.dp)) { Text("保存") }
                            }
                            SliderLabel("显示大小", "${size.toInt()} dp")
                            Slider(size, { size = it }, valueRange = 96f..220f, onValueChangeFinished = { prefs.size = size.toInt() })
                            SliderLabel("不透明度", "${(opacity * 100).toInt()}%")
                            Slider(opacity, { opacity = it }, valueRange = .3f..1f, onValueChangeFinished = { prefs.opacity = opacity })
                            Text("活动节奏", style = MaterialTheme.typography.titleMedium)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("quiet" to "安静", "balanced" to "平衡", "lively" to "活泼").forEach { (value, label) -> CreamChip(activity == value, { activity = value; prefs.activity = value }, label = { Text(label) }) }
                            }
                            HorizontalDivider(color = colors.outlineVariant)
                            SettingSwitch("锁定位置", "锁定后不再通过拖动改变位置。", locked) { locked = it; prefs.locked = it }
                            SettingSwitch("开机后恢复陪伴", "受系统限制时，可从通知或应用内恢复。", boot) { boot = it; prefs.boot = it }
                            CreamButton(onClick = { regionsVisible = true }, modifier = Modifier.fillMaxWidth().testTag("pet_regions")) { Text("活动范围与避让区域") }
                        }
                        SettingPart.FEEDBACK -> SoftCard(Modifier.fillMaxWidth()) {
                            SettingSwitch("减少动态效果", "降低自主动作强度，减少视觉干扰。", reduced) { reduced = it; prefs.reducedMotion = it }
                            SettingSwitch("轻触振动", "仅用于你主动与小狗互动时。", haptics) { haptics = it; prefs.haptics = it }
                            SettingSwitch("互动音效", "静音、勿扰与休息时不主动发声。", sound) { sound = it; prefs.soundEnabled = it }
                            if (sound) {
                                SliderLabel("音效音量", "${(volume / .7f * 100).toInt()}%")
                                Slider(volume, { volume = it }, valueRange = 0f.. .7f, onValueChangeFinished = { prefs.soundVolume = volume })
                            }
                            CreamButton(onClick = { gesturesVisible = true }, modifier = Modifier.fillMaxWidth().testTag("pet_gestures")) { Text("手势与默认位置") }
                            TextButton(onClick = { helpVisible = true }) { Text("查看互动方式") }
                        }
                        SettingPart.VOICE -> SoftCard(Modifier.fillMaxWidth()) {
                            Text("原地按住小狗 1 秒，看到麦克风再说话。也可以直接按住菜单里的麦克风。",
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            Text("“明天九点提醒我，明晚五点开会”", style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.fillMaxWidth().background(colors.surfaceContainer, RoundedCornerShape(16.dp)).padding(14.dp))
                            Text("本次语音由豆包听写。修改记录前会打开对应页面，核对后再保存。",
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                TextButton(onClick = { voiceExamples = true }) { Text("指令示例") }
                                TextButton(onClick = { aiSettings = true }) { Text("模型服务设置") }
                            }
                        }
                        SettingPart.ACCESS -> SoftCard(Modifier.fillMaxWidth()) {
                            PermissionRow("悬浮窗", overlay, "桌宠显示需要此权限。") {
                                if (overlay) context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                                else startOverlay()
                            }
                            PermissionRow("通知", notifications, "到期提醒通过系统通知送达。") {
                                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) onNotificationPermission()
                                else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                            }
                            PermissionRow("精确闹钟", precise, "未授权时采用可能延迟的非精确提醒。") {
                                if (Build.VERSION.SDK_INT >= 31) context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                                else context.message("此系统版本不需要单独授权精确闹钟。")
                            }
                            Text("部分手机会限制后台与自启动。可在系统的应用电池设置中按需放宽限制。系统强行停止应用后，需要重新打开应用才能恢复提醒。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }) { Text("打开系统应用设置") }
                        }
                        SettingPart.DAILY -> SoftCard(Modifier.fillMaxWidth()) {
                            SettingSwitch("开启问候", "每天最多一次，勿扰时段内不打扰。", dailyEnabled, modifier = Modifier.testTag("daily_enabled")) { dailyEnabled = it; daily.enabled = it; scope.launch { withContext(Dispatchers.IO) { DailyScheduler(context).schedule() } } }
                            HourField("问候时间", hour, Modifier.fillMaxWidth().testTag("daily_hour")) { hour = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                HourField("勿扰开始", quietStart, Modifier.weight(1f).testTag("daily_quiet_start")) { quietStart = it }
                                HourField("勿扰结束", quietEnd, Modifier.weight(1f).testTag("daily_quiet_end")) { quietEnd = it }
                            }
                            Text("按整点设置。开始与结束相同表示不设勿扰时段。每日问候可能随系统节电而延后。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(modifier = Modifier.testTag("daily_save_time"), onClick = {
                                daily.hour = hour
                                daily.quietStart = quietStart
                                daily.quietEnd = quietEnd
                                scope.launch { withContext(Dispatchers.IO) { DailyScheduler(context).schedule() } }
                                context.message("问候时间已保存。")
                            }) { Text("保存问候时间") }
                            CreamButton(onClick = { historyVisible = true }, modifier = Modifier.fillMaxWidth().testTag("daily_history")) { Text("翻看历史与珍藏") }
                        }
                        SettingPart.DATA -> SoftCard(Modifier.fillMaxWidth()) {
                            Text("日常工具可以离线使用。语音指令留在本机聊天记录中，后续聊天会跳过这些指令。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            TextButton(onClick = { policyVisible = true }) { Text("隐私与使用说明") }
                            TextButton(onClick = { introductionVisible = true }) { Text("重新看看新手引导") }
                        }
                    }
                }
            }
        }
    }
    if (voiceExamples) VoiceExamples { voiceExamples = false }
    if (microphoneSetup) DoubaoSettingsDialog(onDismiss = {
        microphoneSetup = false
        if (DoubaoSettings(context).hasVoiceKey) prepareMicrophone()
    })
    if (regionsVisible) PetRegionEditor { regionsVisible = false }
    if (gesturesVisible) GestureSettingsDialog { gesturesVisible = false }
    if (historyVisible) QuoteHistoryDialog { historyVisible = false }
    if (aiSettings) AiSettingsDialog { aiSettings = false }
    if (helpVisible) SettingsHelp("和小狗相处的小方法", "知道啦", { helpVisible = false },
        "召唤小狗" to "允许悬浮窗后，打开桌宠小助手会自动召唤小狗。轻点贴边的脑袋就能叫它回来。",
        "轻点和移动" to "轻点腿，小狗会抬起那只爪子。按住 0.2 秒后拖动，贴边时也能拖动。移到边缘继续向外轻推就能贴边。",
        "双击打开菜单" to "点喂食或投球，小狗会自己吃零食、跳起来接球。菜单里可关闭 10 秒自动贴边。点菜单外收起，点提醒旁的勾选框完成待办。",
        "说出日常指令" to "按住小狗不动 1 秒，看到麦克风再说话，松手发送。豆包听写本次语音，修改记录前请核对并保存。")
    if (policyVisible) SettingsHelp("你的数据，由你决定", "知道了", { policyVisible = false },
        "本机记录" to "无需登录。七项日常工具可离线使用。应用不会读取通讯录、位置、其他应用的内容或屏幕。备忘录备份不含其他六项记录。",
        "语音与指令" to "按住说话时，录音实时发送给豆包听写。抽菜时，仅把抽中的菜名和播报短句交给豆包朗读，不会上传候选菜单。「朗读日常查询结果」默认关闭。主动开启后，豆包可朗读行程、待办、清单或纪念日的简短回答。经期与物品位置详情只显示在本机。修改日常记录前会打开草稿供你确认。指令保存在本机聊天记录里，后续对话不会再发送这些指令。",
        "联网聊天" to "消息和近期上下文会发给你设置的服务商。长期记忆默认关闭，开启后会随请求发送。服务商可能收费，并按其隐私政策处理数据。",
        "清理与备份" to "密钥通过 Android Keystore 加密。你可以删除聊天、记忆或密钥。本机删除不会撤回已发送的数据。卸载或清除数据会删除本机记录，请先备份。",
        "提醒送达" to "强行停止、通知权限、节电限制或关机都可能影响提醒。重要事项请保留独立提醒渠道。")
}

@Composable
private fun SettingsHelp(title: String, action: String, close: () -> Unit, vararg topics: Pair<String, String>) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            topics.forEach { (topic, body) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(topic, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(body, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text(action) } })
}

@Composable
private fun SliderLabel(title: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(value, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp))
        }
    }
}

@Composable
private fun SettingSwitch(title: String, detail: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        CreamSwitch(checked, onChange, modifier)
    }
}

@Composable
private fun PermissionRow(title: String, allowed: Boolean, detail: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        TextButton(onClick = action) { Text(if (allowed) "已开启" else "去设置", color = if (allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun QuoteHistoryDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { lazy { DailyRepository(context.applicationContext) } }
    val scope = rememberCoroutineScope()
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var quotes by remember { mutableStateOf<List<DailyQuote>>(emptyList()) }
    var revision by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(favoritesOnly, revision) {
        quotes = withContext(Dispatchers.IO) {
            val book = repository.value
            if (favoritesOnly) book.favorites() else {
                book.today()
                book.history()
            }
        }
        loaded = true
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight(.9f).padding(horizontal = 14.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(22.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("把温柔收藏起来", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); TextButton(onClick = onDismiss) { Text("关闭") } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CreamChip(!favoritesOnly, { favoritesOnly = false }, label = { Text("历史") }); CreamChip(favoritesOnly, { favoritesOnly = true }, label = { Text("珍藏") }) }
                LazyColumn(Modifier.weight(1f).testTag("daily_history_list"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!loaded) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    else if (quotes.isEmpty()) item { EmptyNote("温柔会慢慢积攒", "在历史里，点一下喜欢的问候就能珍藏。") }
                    items(quotes, key = { "${it.id}-${it.date}" }) { quote -> SoftCard(Modifier.fillMaxWidth().padding(horizontal = 5.dp)) {
                        Text(quote.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(quote.text, style = MaterialTheme.typography.bodyLarge)
                        TextButton(modifier = Modifier.testTag("favorite_${quote.date}"), onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { repository.value.toggleFavorite(quote.id) }
                                revision++
                            }
                        }) { Text(if (quote.favorite) "已珍藏 ♥" else "珍藏 ♡") }
                    } }
                }
            }
        }
    }
}
