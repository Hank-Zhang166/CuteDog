package com.cutedog.app.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.cutedog.app.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.data.Reminder
import com.cutedog.app.life.*
import com.cutedog.app.pet.behavior.GrowthStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(
    reminders: List<Reminder>, revision: Int, onAdd: () -> Unit, onTool: (LifeSection) -> Unit,
    onPetSettings: () -> Unit, onEdit: (Reminder) -> Unit, onComplete: (Reminder) -> Unit
) {
    val context = LocalContext.current
    // Opening Home still establishes the first day, even if the user never opens Anniversaries.
    LaunchedEffect(context) { GrowthStore(context.applicationContext).snapshot() }
    val petLauncher = rememberPetLauncher()
    var voiceStatus by remember { mutableStateOf("") }
    val millis = key(revision) { currentMinute() }
    val now = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val today = now.toLocalDate()
    val colors = MaterialTheme.colorScheme
    val pending = remember(reminders) { reminders.filterNot { it.completed } }
    var quick by rememberSaveable { mutableStateOf<LifeSection?>(null) }
    var localRevision by remember { mutableIntStateOf(0) }
    val overview = homeOverview(now, revision + localRevision)
    val hints = overview.hints + (LifeSection.MEMO to memoHint(pending, now))
    val focus = remember(pending, millis) { nearestReminders(pending, millis) }
    quick?.let { selected ->
        HomeQuickEntry(selected, now, open = { quick = null; onTool(selected) }) {
            quick = null
            localRevision++
        }
    }
    Column(Modifier.fillMaxSize().testTag("home_screen").verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(onClick = onPetSettings, modifier = Modifier.testTag("home_pet_settings").creamCard(24.dp)) {
                    Icon(painterResource(R.drawable.ic_notification), "桌宠设置与悬浮窗权限",
                        tint = colors.primary, modifier = Modifier.size(25.dp))
                }
                Column {
                    Text(when (now.hour) {
                        in 5..10 -> "早上好"
                        in 11..13 -> "中午好"
                        in 14..17 -> "下午好"
                        else -> "晚上好"
                    }, style = MaterialTheme.typography.titleLarge)
                    Text(today.format(DateTimeFormatter.ofPattern("M月d日 · EEEE", Locale.CHINESE)),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            HomeVoiceControls { voiceStatus = it }
        }
        if (voiceStatus.isNotBlank()) Text(voiceStatus, color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        HomeTools(hints, onTool) { if (it == LifeSection.MEMO) onAdd() else quick = it }
        if (overview.trip != null) {
            TravelTile(overview) { onTool(LifeSection.TRIP) }
        }
        Column(Modifier.fillMaxWidth().testTag("home_focus"), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            OverviewHeading("最近待办", if (pending.size > 5) "共 ${pending.size} 件" else "全部待办") {
                onTool(LifeSection.MEMO)
            }
            focus.forEach { item ->
                ReminderRow(item, { onEdit(item) }, { onComplete(item) }, showDate = true, now = millis)
            }
            if (focus.isEmpty()) {
                Row(Modifier.fillMaxWidth().creamCard(19.dp).clickable(onClick = onAdd)
                    .padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MemoGlyph(MemoIcon.CALENDAR, 23.dp, colors.tertiary)
                    Text("暂无待办，记一件事",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    MemoGlyph(MemoIcon.NEXT, 18.dp, colors.primary)
                }
            }
        }
        Column(Modifier.fillMaxWidth().testTag("home_dates"), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            OverviewHeading("近一个月的纪念日", "全部日子") { onTool(LifeSection.ANNIVERSARY) }
            if (overview.dates.isEmpty()) {
                Row(Modifier.fillMaxWidth().creamCard(19.dp).clickable { quick = LifeSection.ANNIVERSARY }
                    .padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LifeObject(LifeSection.ANNIVERSARY, 33.dp)
                    Text("暂无纪念日，记个日子", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    MemoGlyph(MemoIcon.ADD, 18.dp, colors.primary)
                }
            }
            overview.dates.forEach { mark ->
                val days = mark.countdown(today)
                Row(Modifier.fillMaxWidth().creamCard(19.dp).clickable { onTool(LifeSection.ANNIVERSARY) }
                    .padding(13.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LifeObject(LifeSection.ANNIVERSARY, 42.dp)
                    Column(Modifier.weight(1f)) {
                        Text(mark.title.ifBlank { mark.kind.label }, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(mark.next(today).format(DateTimeFormatter.ofPattern("M月d日 · EEEE", Locale.CHINESE)),
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Text(when (days) { 0L -> "今天"; 1L -> "明天"; else -> "还有 $days 天" },
                        style = MaterialTheme.typography.titleSmall, color = colors.primary)
                }
            }
        }
        if (!petLauncher.allowed) {
            FilledTonalButton(onClick = petLauncher.start,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("home_grant_overlay"),
                shape = RoundedCornerShape(18.dp)) {
                PawMark(Modifier.size(21.dp))
                Spacer(Modifier.width(8.dp))
                Text("开启悬浮窗，让小狗随时陪你")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompanionMilestone() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val growth = remember { GrowthStore(context.applicationContext) }
    var growthSnapshot by remember { mutableStateOf(growth.snapshot()) }
    var clearGrowth by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(growth) {
        val preferences = context.applicationContext.getSharedPreferences("pet_growth", 0)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> growthSnapshot = growth.snapshot() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column(Modifier.fillMaxWidth().testTag("growth_card").creamCard(24.dp)
        .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surface.copy(alpha = .18f))))
        .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PawMark(Modifier.size(46.dp))
            Column {
                Text("和小狗的纪念日", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                Text("相伴第 ${growthSnapshot.daysTogether.toLong() + 1} 天", style = MaterialTheme.typography.titleLarge, color = colors.primary)
            }
        }
        Text("${growthSnapshot.interactions} 次温柔互动", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("growth_interactions").semantics { contentDescription = "互动纪念，${growthSnapshot.interactions} 次互动"; liveRegion = LiveRegionMode.Polite })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            growthSnapshot.milestones.forEach { milestone ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) { Text(milestone, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
            }
        }
        TextButton(onClick = { clearGrowth = true }, modifier = Modifier.testTag("growth_reset")) { Text("重新记录相伴时光") }
    }
    if (clearGrowth) AlertDialog(onDismissRequest = { clearGrowth = false }, title = { Text("从今天重新记录相伴时光？") }, text = { Text("这会重置相伴天数与互动纪念。备忘事项、聊天、长期记忆和设置都会保留，所有玩具仍可使用。") }, confirmButton = { TextButton(onClick = { growthSnapshot = growth.clear(); clearGrowth = false }, modifier = Modifier.testTag("growth_reset_confirm")) { Text("重新记录") } }, dismissButton = { TextButton(onClick = { clearGrowth = false }) { Text("保留纪念") } })
}

@Composable
private fun OverviewHeading(title: String, link: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = open) {
            Text(link)
            MemoGlyph(MemoIcon.NEXT, 17.dp, MaterialTheme.colorScheme.primary)
        }
    }
}
