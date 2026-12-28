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
    val growth = remember { GrowthStore(context.applicationContext) }
    val petLauncher = rememberPetLauncher()
    var growthSnapshot by remember { mutableStateOf(growth.snapshot()) }
    var clearGrowth by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(growth) {
        val preferences = context.applicationContext.getSharedPreferences("pet_growth", 0)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> growthSnapshot = growth.snapshot() }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var voiceStatus by remember { mutableStateOf("") }
    val millis = key(revision) { currentMinute() }
    val now = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val today = now.toLocalDate()
    val colors = MaterialTheme.colorScheme
    val pending = remember(reminders) { reminders.filterNot { it.completed } }
    val hints = homeOverview(now, revision) + (LifeSection.MEMO to memoHint(pending, now))
    val focus = remember(pending, now) {
        val cutOff = today.plusDays(2).atStartOfDay(now.zone).toInstant().toEpochMilli()
        // Mix the nearest scheduled items with overdue work so a backlog cannot bury today's plans.
        val overdue = pending.filter { it.dueAt < millis }
            .sortedWith(compareByDescending<Reminder> { it.priority }.thenByDescending { it.dueAt })
        val next = pending.filter { it.dueAt in millis until cutOff }
            .sortedWith(compareBy<Reminder> { it.dueAt }.thenByDescending { it.priority })
        (overdue.take(1) + next + overdue.drop(1)).take(4)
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
        HomeTools(pending.size, hints, onTool)
        Column(Modifier.fillMaxWidth().testTag("home_focus"), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("近期提醒", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Button(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp).coffeeButton(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary),
                    shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
                    MemoGlyph(MemoIcon.ADD, 17.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("记一件事")
                }
            }
            val highlighted = hints.filterValues { it.detail != null }
            highlighted.forEach { (section, hint) ->
                Row(Modifier.fillMaxWidth().creamCard(19.dp).testTag("focus_" + section.key)
                    .clickable { onTool(section) }.padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    LifeObject(section, 38.dp)
                    Text(hint.detail.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(hint.label, style = MaterialTheme.typography.labelLarge,
                        color = if (hint.urgent) colors.error else colors.secondary)
                    MemoGlyph(MemoIcon.NEXT, 18.dp, colors.primary)
                }
            }
            focus.forEach { item ->
                ReminderRow(item, { onEdit(item) }, { onComplete(item) }, showDate = true, now = millis)
            }
            if (focus.isEmpty() && highlighted.isEmpty()) {
                Row(Modifier.fillMaxWidth().creamCard(19.dp).clickable { onTool(LifeSection.MEMO) }
                    .padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MemoGlyph(MemoIcon.CALENDAR, 23.dp, colors.tertiary)
                    Text(if (pending.isEmpty()) "今明两天暂无待办" else "下一件 · ${formatTime(pending.minOf { it.dueAt })}",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    MemoGlyph(MemoIcon.NEXT, 18.dp, colors.primary)
                }
            }
            if (pending.size > focus.size && focus.isNotEmpty()) {
                TextButton(onClick = { onTool(LifeSection.MEMO) }, modifier = Modifier.align(Alignment.End)) {
                    Text("查看全部 ${pending.size} 件待办")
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
        Column(Modifier.fillMaxWidth().testTag("growth_card").creamCard(24.dp)
            .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surface.copy(alpha = .18f))))
            .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PawMark(Modifier.size(46.dp))
                Column {
                    Text("我们的日常", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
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
        Spacer(Modifier.height(8.dp))
    }
    if (clearGrowth) AlertDialog(onDismissRequest = { clearGrowth = false }, title = { Text("从今天重新记录相伴时光？") }, text = { Text("这会重置相伴天数与互动纪念。备忘事项、聊天、长期记忆和设置都会保留，所有玩具仍可使用。") }, confirmButton = { TextButton(onClick = { growthSnapshot = growth.clear(); clearGrowth = false }, modifier = Modifier.testTag("growth_reset_confirm")) { Text("重新记录") } }, dismissButton = { TextButton(onClick = { clearGrowth = false }) { Text("保留纪念") } })
}
