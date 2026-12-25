package com.cutedog.app.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutedog.app.daily.DailyQuote
import com.cutedog.app.data.Reminder
import com.cutedog.app.pet.behavior.GrowthStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(
    reminders: List<Reminder>, quote: DailyQuote?, onAdd: () -> Unit, onTool: (LifeSection) -> Unit,
    onChat: () -> Unit, onPetSettings: () -> Unit, onEdit: (Reminder) -> Unit, onComplete: (Reminder) -> Unit, onFavorite: () -> Unit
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
    val today = LocalDate.now()
    val colors = MaterialTheme.colorScheme
    val todayTasks = reminders.filter { !it.completed && Instant.ofEpochMilli(it.dueAt).atZone(ZoneId.systemDefault()).toLocalDate() == today }.sortedBy { it.dueAt }
    Column(Modifier.fillMaxSize().testTag("home_screen").verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(onClick = onPetSettings, modifier = Modifier.testTag("home_pet_settings").creamCard(24.dp)) {
                    Icon(painterResource(R.drawable.ic_notification), "桌宠显示层级与权限",
                        tint = colors.primary, modifier = Modifier.size(25.dp))
                }
                Column {
                    Text(when (java.time.LocalTime.now().hour) {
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
        HomeTools(reminders.count { !it.completed }, onTool)
        if (!petLauncher.allowed || petLauncher.needsUsage) {
            FilledTonalButton(onClick = if (petLauncher.needsUsage) onPetSettings else petLauncher.start,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("home_grant_overlay"),
                shape = RoundedCornerShape(18.dp)) {
                PawMark(Modifier.size(21.dp))
                Spacer(Modifier.width(8.dp))
                Text(when {
                    petLauncher.needsUsage -> "设置桌宠，让小狗在桌面等你"
                    petLauncher.aboveApps -> "开启悬浮窗，让小狗随时陪你"
                    else -> "开启悬浮窗，让小狗住到桌面上"
                })
            }
        }
        if (quote != null) {
            LattePanel(quote.text, "一日一暖", Modifier.arrive(quote.id, 50)) {
                val heart by animateFloatAsState(if (quote.favorite && !LocalQuietMotion.current) 1.08f else 1f,
                    tween(220), label = "珍藏")
                TextButton(onClick = onFavorite, modifier = Modifier.testTag("daily_favorite"),
                    contentPadding = PaddingValues(horizontal = 3.dp)) {
                    Text(if (quote.favorite) "♥ 已珍藏" else "♡ 珍藏", Modifier.graphicsLayer { scaleX = heart; scaleY = heart })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onAdd, modifier = Modifier.weight(1f).heightIn(min = 52.dp).coffeeButton(),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onPrimary),
                shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { Text("＋ 记一件事") }
            TextButton(onClick = onChat, modifier = Modifier.weight(1f).heightIn(min = 52.dp).creamCard(18.dp),
                shape = RoundedCornerShape(18.dp)) { Text("聊一会儿") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SectionTitle("今日小事 · ${todayTasks.size}", "全部事项") { onTool(LifeSection.MEMO) }
            if (todayTasks.isEmpty()) {
                Row(Modifier.fillMaxWidth().creamCard(21.dp).clickable(onClickLabel = "新建备忘录", onClick = onAdd)
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LifeObject(LifeSection.MEMO, 64.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("今天的留白，也很好。", style = MaterialTheme.typography.titleMedium)
                        Text("点这里记下第一件小事", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    MemoGlyph(MemoIcon.ADD, 22.dp, colors.primary)
                }
            }
            else todayTasks.take(4).forEach { item -> ReminderRow(item, { onEdit(item) }, { onComplete(item) }) }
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
        Text("C U T E D O G  ·  陪伴每一个普通日子", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(8.dp))
    }
    if (clearGrowth) AlertDialog(onDismissRequest = { clearGrowth = false }, title = { Text("从今天重新记录相伴时光？") }, text = { Text("这会重置相伴天数与互动纪念。备忘事项、聊天、长期记忆和设置都会保留，所有玩具仍可使用。") }, confirmButton = { TextButton(onClick = { growthSnapshot = growth.clear(); clearGrowth = false }, modifier = Modifier.testTag("growth_reset_confirm")) { Text("重新记录") } }, dismissButton = { TextButton(onClick = { clearGrowth = false }) { Text("保留纪念") } })
}
