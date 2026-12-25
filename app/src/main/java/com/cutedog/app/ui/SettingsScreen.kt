package com.cutedog.app.ui

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cutedog.app.daily.*
import com.cutedog.app.pet.*
import com.cutedog.app.voice.doubao.DoubaoSettings
import com.cutedog.app.voice.showRealtimeMicrophoneConsent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class SettingPart(val label: String) {
    PET("桌宠"), VOICE("语音"), LOOK("外观"), FEEDBACK("反馈"), ACCESS("权限"), DAILY("问候"), DATA("隐私")
}

/** Measure the actual cards so jumping still works with larger type and an expanded audio slider. */
@Composable
private fun SettingsLayout(content: @Composable ColumnScope.((SettingPart) -> Modifier) -> Unit) {
    val scroll = rememberScrollState()
    val tabs = rememberScrollState()
    val offsets = remember { mutableStateMapOf<SettingPart, Int>() }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val quiet = LocalQuietMotion.current
    val colors = MaterialTheme.colorScheme
    val current by remember {
        derivedStateOf {
            if (scroll.value > 0 && !scroll.canScrollForward) SettingPart.DATA
            else SettingPart.entries.lastOrNull { (offsets[it] ?: Int.MAX_VALUE) <= scroll.value + 1 } ?: SettingPart.PET
        }
    }
    Column(Modifier.fillMaxSize().testTag("pet_settings_screen")) {
        BoxWithConstraints(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth()
            .creamCard(24.dp).padding(4.dp)) {
            val width = maxOf(maxWidth / SettingPart.entries.size, 46.dp, with(LocalDensity.current) { 34.sp.toDp() })
            val x = with(LocalDensity.current) { ((width * (current.ordinal + .5f) - maxWidth / 2).roundToPx()) }
            LaunchedEffect(x, tabs.maxValue) {
                val target = x.coerceIn(0, tabs.maxValue)
                if (quiet) tabs.scrollTo(target) else tabs.animateScrollTo(target, tween(150))
            }
            Row(Modifier.horizontalScroll(tabs).selectableGroup()) {
                SettingPart.entries.forEach { part ->
                    val active = part == current
                    Box(Modifier.width(width).heightIn(min = 44.dp)
                        .then(if (active) Modifier.coffeeButton(21.dp) else Modifier.clip(RoundedCornerShape(21.dp)))
                        .testTag("settings_" + part.name.lowercase())
                        .selectable(active, role = Role.Tab, onClick = {
                            focus.clearFocus()
                            val target = offsets[part] ?: return@selectable
                            scope.launch {
                                if (quiet) scroll.scrollTo(target) else scroll.animateScrollTo(target, tween(270))
                            }
                        }), contentAlignment = Alignment.Center) {
                        Text(part.label, style = MaterialTheme.typography.labelLarge,
                            color = if (active) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).verticalScroll(scroll)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                content { part ->
                    Modifier.fillMaxWidth().onGloballyPositioned {
                        offsets[part] = it.positionInParent().y.roundToInt()
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsScreen(onNotificationPermission: () -> Unit, onRefresh: () -> Unit) {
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
    var historyVisible by remember { mutableStateOf(false) }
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
    if (introductionVisible) { OnboardingScreen { introductionVisible = false }; return }
    val petLauncher = rememberPetLauncher(onNotificationPermission)
    val overlay = petLauncher.allowed
    val startOverlay = petLauncher.start
    fun requestUsage() {
        if (!DesktopVisibility.openSettings(context)) {
            context.message("请在系统设置里搜索「使用情况访问」，为 CuteDog 开启权限。")
        }
    }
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
    SettingsLayout { section ->
        Row(section(SettingPart.PET), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("我的小狗", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
                Text(when {
                    petLauncher.needsUsage -> "还需要开启桌面识别"
                    !overlay -> "还需要开启悬浮窗权限"
                    petLauncher.aboveApps -> "可以陪你一起使用其他应用"
                    else -> "召唤后，回到手机桌面就能互动"
                },
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Box(Modifier.size(58.dp).background(Brush.linearGradient(listOf(colors.surfaceBright, colors.tertiaryContainer)),
                RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) { PawMark(Modifier.size(44.dp)) }
        }
        SoftCard(Modifier.fillMaxWidth()) {
            Text("显示层级", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            LayerChoices(petLauncher.aboveApps) { choice ->
                focus.clearFocus()
                petLauncher.setLayer(choice)
            }
            Text(when {
                petLauncher.aboveApps -> "切换到其他应用时，小狗也会留在屏幕上。只需悬浮窗权限。"
                petLauncher.needsUsage -> "打开应用时，小狗会自动收起。除了悬浮窗权限，还需开启使用情况访问来识别桌面。授权前小狗会先隐藏。"
                else -> "打开应用时自动收起，回到桌面再出现。桌面识别已开启。"
            }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Button(onClick = { if (petLauncher.needsUsage) requestUsage() else startOverlay() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).coffeeButton()
                    .testTag(if (petLauncher.needsUsage) "pet_usage_access" else "pet_start"),
                shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
                Text(when {
                    petLauncher.needsUsage -> "开启使用情况访问"
                    !overlay -> "授权悬浮窗并召唤"
                    else -> "召唤小狗"
                })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { OverlayService.hide(context) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("临时隐藏") }
                TextButton(onClick = {
                    when {
                        petLauncher.needsUsage -> context.message("请先开启使用情况访问，或选择始终悬浮。")
                        Settings.canDrawOverlays(context) -> OverlayService.startFromActivity(context)
                        else -> startOverlay()
                    }
                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("恢复显示") }
                TextButton(onClick = { OverlayService.stop(context); context.message("桌宠已停止。备忘提醒仍会保留。") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("停止桌宠") }
            }
        }
        SoftCard(section(SettingPart.VOICE)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("语音与指令", style = MaterialTheme.typography.titleLarge)
                    Text("按住麦克风，说完松手。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                LifeObject(LifeSection.MEMO, 52.dp)
            }
            Text("“明天九点提醒我，明晚五点开会”", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().background(colors.surfaceContainer, RoundedCornerShape(16.dp)).padding(14.dp))
            Text("本次语音由豆包听写。修改记录前会打开对应页面，核对后再保存。",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            FilledTonalButton(onClick = ::prepareMicrophone, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) { Text("启用桌宠麦克风") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { voiceExamples = true }) { Text("指令示例") }
                TextButton(onClick = { aiSettings = true }) { Text("模型服务设置") }
            }
        }
        SoftCard(section(SettingPart.LOOK)) {
            Text("外观与互动", style = MaterialTheme.typography.titleLarge)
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
        SoftCard(section(SettingPart.FEEDBACK)) {
            Text("手势与反馈", style = MaterialTheme.typography.titleLarge)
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
        SoftCard(section(SettingPart.ACCESS)) {
            Text("桌宠与提醒权限", style = MaterialTheme.typography.titleLarge)
            PermissionRow("悬浮窗", overlay, "桌宠显示需要此权限。") {
                if (overlay) context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                else startOverlay()
            }
            if (!petLauncher.aboveApps || petLauncher.desktopAccess) {
                PermissionRow("使用情况访问", petLauncher.desktopAccess,
                    if (petLauncher.aboveApps) "始终悬浮无需此权限，可在系统设置中关闭。" else "仅用于判断你是否回到手机桌面。",
                    ::requestUsage)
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
        SoftCard(section(SettingPart.DAILY)) {
            Text("每日问候", style = MaterialTheme.typography.titleLarge)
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
        SoftCard(section(SettingPart.DATA)) {
            Text("数据与隐私", style = MaterialTheme.typography.titleLarge)
            Text("日常工具可以离线使用。语音指令留在本机聊天记录中，后续聊天会跳过这些指令。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            TextButton(onClick = { policyVisible = true }) { Text("隐私与使用说明") }
            TextButton(onClick = { introductionVisible = true }) { Text("重新看看新手引导") }
        }
        Text("CuteDog · 用温柔陪伴日常\nAndroid 原生 · 本地优先", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(12.dp))
    }
    if (voiceExamples) VoiceExamples { voiceExamples = false }
    if (microphoneSetup) DoubaoSettingsDialog(onDismiss = {
        microphoneSetup = false
        if (DoubaoSettings(context).hasVoiceKey) prepareMicrophone()
    })
    if (regionsVisible) PetRegionEditor { regionsVisible = false }
    if (gesturesVisible) GestureSettingsDialog { gesturesVisible = false }
    if (historyVisible) QuoteHistoryDialog { historyVisible = false; onRefresh() }
    if (aiSettings) AiSettingsDialog { aiSettings = false }
    if (helpVisible) SettingsHelp("和小狗相处的小方法", "知道啦", { helpVisible = false },
        "召唤小狗" to "设置好显示层级和权限后，点桌面上的 CuteDog 图标就能召唤。选择「只在桌面」时，回到手机桌面就能见到它。",
        "轻点和移动" to "轻点头、腿或尾巴，看看小狗的回应。长按后拖动就能移动。按多久才开始拖动，可以在「手势与默认位置」里调整。",
        "双击打开菜单" to "喂食、玩球或按住麦克风说话。点菜单外就能收起。点小狗旁的提醒勾选框，可以完成待办。",
        "说出日常指令" to "在首页、陪伴或桌宠菜单按住麦克风，松手发送。豆包听写本次语音，应用打开对应页面。修改记录前请核对并保存。")
    if (policyVisible) SettingsHelp("你的数据，由你决定", "知道了", { policyVisible = false },
        "本机记录" to "无需登录。六项日常工具可离线使用。应用不会读取通讯录、位置、其他应用的内容或屏幕。备忘录备份不含其他五项记录。",
        "桌面识别" to "选择「只在桌面」时，使用情况访问权限用于在本机判断前台是否为手机桌面。选择「始终悬浮」无需这项权限，已授权时也可以在系统设置里关闭。",
        "语音与指令" to "按住说话时，录音实时发送给豆包听写。修改日常记录前会打开草稿供你确认。指令保存在本机聊天记录里，后续对话不会再发送这些指令。",
        "联网聊天" to "消息和近期上下文会发给你设置的服务商。长期记忆默认关闭，开启后会随请求发送。服务商可能收费，并按其隐私政策处理数据。",
        "清理与备份" to "密钥通过 Android Keystore 加密。你可以删除聊天、记忆或密钥。本机删除不会撤回已发送的数据。卸载或清除数据会删除本机记录，请先备份。",
        "提醒送达" to "强行停止、通知权限、节电限制或关机都可能影响提醒。重要事项请保留独立提醒渠道。")
}

@Composable
private fun LayerChoices(aboveApps: Boolean, choose: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val duration = if (LocalQuietMotion.current) 0 else 170
    val shape = RoundedCornerShape(17.dp)
    Row(Modifier.fillMaxWidth().selectableGroup().background(c.surfaceVariant, RoundedCornerShape(21.dp))
        .padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false, true).forEach { always ->
            val selected = always == aboveApps
            val ink by animateColorAsState(if (selected) c.onPrimary else c.onSurfaceVariant,
                tween(duration), label = "层级图标颜色")
            val lift by animateFloatAsState(if (selected) 1f else 0f, tween(duration), label = "层级卡片")
            Column(Modifier.weight(1f)
                .then(if (selected) Modifier.coffeeButton(17.dp) else Modifier.clip(shape))
                .testTag(if (always) "pet_layer_always" else "pet_layer_desktop")
                .selectable(selected, role = Role.RadioButton, onClick = { choose(always) })
                .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(42.dp, 33.dp), contentAlignment = Alignment.Center) {
                    if (always) Box(Modifier.size(31.dp, 24.dp).graphicsLayer {
                        translationX = 5.dp.toPx()
                        translationY = 3.dp.toPx()
                        rotationZ = 8f + 5f * lift
                    }.background(ink.copy(alpha = .19f), RoundedCornerShape(7.dp)))
                    Box(Modifier.size(34.dp, 29.dp).graphicsLayer {
                        translationX = if (always) -3.dp.toPx() else 0f
                        translationY = -2.dp.toPx() * lift
                    }.background(Brush.linearGradient(listOf(ink.copy(alpha = .25f), ink.copy(alpha = .08f))),
                        RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        NavGlyph(if (always) 2 else 0, selected, ink)
                    }
                }
                Text(if (always) "始终悬浮" else "只在桌面", style = MaterialTheme.typography.titleMedium,
                    color = if (selected) c.onPrimary else c.onSurfaceVariant)
            }
        }
    }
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
    val repository = remember { DailyRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var favoritesOnly by remember { mutableStateOf(false) }
    var quotes by remember { mutableStateOf<List<DailyQuote>>(emptyList()) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(favoritesOnly, revision) { quotes = withContext(Dispatchers.IO) { if (favoritesOnly) repository.favorites() else repository.history() } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight(.9f).padding(horizontal = 14.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(22.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("把温柔收藏起来", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)); TextButton(onClick = onDismiss) { Text("关闭") } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { CreamChip(!favoritesOnly, { favoritesOnly = false }, label = { Text("历史") }); CreamChip(favoritesOnly, { favoritesOnly = true }, label = { Text("珍藏") }) }
                LazyColumn(Modifier.weight(1f).testTag("daily_history_list"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (quotes.isEmpty()) item { EmptyNote("温柔会慢慢积攒", "每天打开应用看一句，也可以把喜欢的话珍藏起来。") }
                    items(quotes, key = { "${it.id}-${it.date}" }) { quote -> SoftCard(Modifier.fillMaxWidth().padding(horizontal = 5.dp)) {
                        Text(quote.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(quote.text, style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { repository.toggleFavorite(quote.id) }; revision++ } }) { Text(if (quote.favorite) "已珍藏 ♥" else "珍藏 ♡") }
                    } }
                }
            }
        }
    }
}
