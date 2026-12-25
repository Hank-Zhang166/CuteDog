package com.cutedog.app.ui

import android.app.DatePickerDialog
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.data.Reminder
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINESE)
private val dayFormat = DateTimeFormatter.ofPattern("M月d日", Locale.CHINESE)

private class MemoExample(val sample: DraftSample, val alarm: (ZonedDateTime) -> ZonedDateTime)

private fun tomorrow(title: String, hour: Int, minute: Int = 0): MemoExample {
    val time = LocalTime.of(hour, minute)
    return MemoExample(DraftSample(title, "明天 " + time.format(timeFormat))) {
        it.toLocalDate().plusDays(1).atTime(time).atZone(it.zone)
    }
}

private val memoExamples = listOf(
    MemoExample(DraftSample("起身喝水", "30 分钟后")) { it.plusMinutes(30) },
    tomorrow("取快递", 16, 30),
    MemoExample(DraftSample("晾衣服", "1 小时后")) { it.plusHours(1) },
    tomorrow("带好门禁卡", 8, 15),
    tomorrow("交报告", 10),
    tomorrow("买牛奶和鸡蛋", 18),
    tomorrow("给家里打电话", 20, 30),
    MemoExample(DraftSample("休息眼睛", "20 分钟后")) { it.plusMinutes(20) }
)
private val memoSamples = memoExamples.map { it.sample }

private fun dayLabel(date: LocalDate, today: LocalDate) = when (date) {
    today -> "今天"
    today.plusDays(1) -> "明天"
    today.plusDays(2) -> "后天"
    today.minusDays(1) -> "昨天"
    else -> if (date.year == today.year) date.format(dayFormat) else date.toString()
}

@Composable
private fun currentMinute(): Long {
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            value = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun RemindersScreen(
    reminders: List<Reminder>, onAdd: () -> Unit, onEdit: (Reminder) -> Unit,
    onComplete: (Reminder) -> Unit, onChanged: () -> Unit,
    text: String, onText: (String) -> Unit, saving: Boolean,
    onQuickSave: (Reminder) -> Unit, onExpand: (String, Long?) -> Unit,
    createdId: Long, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val c = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    var search by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var prioritySort by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDate by rememberSaveable { mutableStateOf<String?>(null) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var backups by rememberSaveable { mutableStateOf(false) }
    var missed by rememberSaveable { mutableStateOf(false) }
    var searchFocus by remember { mutableStateOf(false) }
    val now = currentMinute()
    fun hideIme() { focus.clearFocus(force = true); keyboard?.hide() }
    fun reset() {
        filter = 0; category = null; selectedDate = null; prioritySort = false
        search = ""; showFilters = false; hideIme()
    }
    val categories = remember(reminders) { reminders.map { it.category }.distinct().sorted() }
    LaunchedEffect(categories) { if (category !in categories) category = null }
    val plan = remember(reminders, now, filter, search, category, selectedDate, prioritySort) {
        memoPlan(reminders, now, filter, search, category, selectedDate?.let(LocalDate::parse), prioritySort)
    }
    var observedId by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(createdId, reminders) {
        if (createdId != 0L && createdId != observedId && reminders.any { it.id == createdId }) {
            observedId = createdId
            if (plan.visible.none { it.id == createdId }) reset()
            list.scrollToItem(0)
        }
    }
    val filtered = category != null || selectedDate != null || prioritySort
    Column(Modifier.fillMaxSize().testTag("reminders_screen")) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            LifeBackButton(onBack)
            Text("备忘录", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                hideIme()
                val day = selectedDate?.let(LocalDate::parse) ?: plan.today
                DatePickerDialog(context, { _, y, m, d ->
                    selectedDate = LocalDate.of(y, m + 1, d).toString()
                    if (filter in 1..3) filter = 0
                }, day.year, day.monthValue - 1, day.dayOfMonth).show()
            }, modifier = Modifier.creamCard(24.dp).semantics { contentDescription = "按日期查找" }) {
                MemoGlyph(MemoIcon.CALENDAR, tint = c.primary)
            }
            Button(onClick = onAdd, modifier = Modifier.testTag("reminder_new").coffeeButton(24.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = c.onPrimary)) {
                MemoGlyph(MemoIcon.ADD, 19.dp)
                Spacer(Modifier.width(3.dp)); Text("新建")
            }
        }
        LazyColumn(Modifier.weight(1f).testTag("reminders_list"), state = list,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item("progress") {
                AnimatedVisibility(!searchFocus && search.isEmpty()) { DailyProgress(plan.today, plan.total, plan.done) }
            }
            item("find") {
                val focusColor by animateColorAsState(if (searchFocus) c.secondary else Color.Transparent,
                    label = "备忘搜索焦点")
                Row(Modifier.fillMaxWidth().creamCard(18.dp).border(1.5.dp, focusColor, RoundedCornerShape(18.dp))
                    .padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    MemoGlyph(MemoIcon.FIND, 19.dp, c.onSurfaceVariant)
                    BasicTextField(search, { search = it.take(200) },
                        modifier = Modifier.weight(1f).padding(horizontal = 9.dp).onFocusChanged { searchFocus = it.isFocused }
                            .testTag("reminder_search").semantics { contentDescription = "搜索备忘录" },
                        singleLine = true, cursorBrush = SolidColor(c.primary),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { hideIme() }),
                        decorationBox = { input ->
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                                if (search.isEmpty()) Text("搜索备忘录", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                input()
                            }
                        })
                    if (search.isNotEmpty()) IconButton({ search = "" }, Modifier.semantics { contentDescription = "清除搜索" }) {
                        MemoGlyph(MemoIcon.CLOSE, 17.dp)
                    }
                    VerticalDivider(Modifier.height(19.dp), color = c.outlineVariant)
                    IconButton({ hideIme(); showFilters = !showFilters }, modifier = Modifier.testTag("memo_filters")
                        .semantics { contentDescription = "分类和排序"; stateDescription = if (showFilters) "已展开" else "已收起" }) {
                        MemoGlyph(MemoIcon.FILTER, tint = if (filtered || showFilters) c.tertiary else c.onSurface)
                    }
                }
            }
            item("filters") {
                Column {
                    AnimatedVisibility(showFilters) {
                        Column {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CreamChip(category == null, { category = null }, label = { Text("所有分类") })
                                categories.forEach { value -> CreamChip(category == value, { category = value }, label = { Text(value) }) }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CreamChip(!prioritySort, { prioritySort = false }, label = { Text("时间从早到晚") })
                                CreamChip(prioritySort, { prioritySort = true }, label = { Text("重要优先") })
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf("待办", "今天", "即将", "逾期", "完成").forEachIndexed { i, label ->
                            val selected = filter == i
                            val bg by animateColorAsState(if (selected) c.primary else Color.Transparent, label = "筛选背景")
                            Box(Modifier.heightIn(min = 46.dp).testTag("reminder_filter_$i").clip(CircleShape)
                                .semantics { this.selected = selected }.clickable(role = Role.Tab) {
                                    hideIme(); filter = i
                                    if (i in 1..3) selectedDate = null
                                }.padding(vertical = 4.dp).background(bg, CircleShape).padding(horizontal = 13.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) c.onPrimary else c.onSurfaceVariant)
                            }
                        }
                    }
                    if (filtered || search.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        val summary = listOfNotNull(selectedDate, category, if (prioritySort) "重要优先" else null,
                            "${plan.visible.size} 件").joinToString(" · ")
                        Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = c.secondary)
                        TextButton({ reset() }) { Text("清除筛选") }
                    }
                }
            }
            if (filter == 0 && !filtered && search.isBlank() && !searchFocus && text.isBlank()) item("examples") {
                DraftShelf("memo", memoSamples, initiallyOpen = reminders.isEmpty()) { index ->
                    if (!saving) {
                        hideIme()
                        val example = memoExamples[index]
                        onExpand(example.sample.title, example.alarm(ZonedDateTime.now()).toInstant().toEpochMilli())
                    }
                }
            }
            if (plan.visible.isEmpty() && (reminders.isNotEmpty() || filter != 0 || filtered || search.isNotBlank())) item("empty") {
                EmptyNote(if (search.isNotEmpty() || filtered) "没找到符合条件的事项" else "这里还很清爽",
                    if (search.isNotEmpty() || filtered) "试试其他关键词，或清除筛选。" else "在下方记一件事，比如「明天下午三点取快递」。")
            }
            itemsIndexed(plan.visible, key = { _, item -> item.id }) { i, item ->
                val date = item.dueAt.memoDate()
                val previous = plan.visible.getOrNull(i - 1)
                Column(Modifier.animateItem(fadeInSpec = tween(170), fadeOutSpec = tween(150))) {
                    if (prioritySort && previous?.priority != item.priority) {
                        GroupTitle(when (item.priority) { 3 -> "重要"; 2 -> "普通"; else -> "低优先级" })
                    } else if (!prioritySort && previous?.dueAt?.memoDate() != date) {
                        GroupTitle(dayLabel(date, plan.today))
                    }
                    ReminderRow(item, { hideIme(); onEdit(item) }, { hideIme(); onComplete(item) }, prioritySort, now)
                }
            }
            item("history") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { backups = true }, modifier = Modifier.testTag("reminder_backup")) { Text("备份") }
                    TextButton(onClick = { missed = true }, modifier = Modifier.testTag("reminder_delivery")) { Text("提醒记录") }
                }
            }
        }
        QuickNote(text, onText, saving, now, onAdd, onQuickSave, onExpand)
    }
    if (backups) ReminderBackupDialog({ backups = false }, onChanged)
    if (missed) ReminderDeliveryDialog(onDismiss = { missed = false }, onEdit = { missed = false; onEdit(it) }, onChanged = onChanged)
}

@Composable
private fun GroupTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 3.dp, bottom = 8.dp))
}

@Composable
private fun QuickNote(
    text: String, onText: (String) -> Unit, saving: Boolean, now: Long,
    onAdd: () -> Unit, onSave: (Reminder) -> Unit, onExpand: (String, Long?) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val draft = remember(text, now) { quickMemo(text, now) }
    fun expand() {
        focus.clearFocus()
        if (text.isBlank()) onAdd() else onExpand(draft?.title ?: text.trim(), draft?.dueAt)
    }
    fun submit() {
        if (saving || text.isBlank()) return
        if (draft == null || draft.dueAt <= System.currentTimeMillis()) expand()
        else { focus.clearFocus(); onSave(draft) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 9.dp).creamCard(26.dp)) {
        AnimatedVisibility(text.isNotBlank()) {
            TextButton({ expand() }, enabled = !saving, contentPadding = PaddingValues(horizontal = 16.dp)) {
                MemoGlyph(MemoIcon.CLOCK, 17.dp)
                Spacer(Modifier.width(6.dp))
                Text(if (draft == null) "请确认提醒时间" else formatTime(draft.dueAt) + " 提醒")
                MemoGlyph(MemoIcon.NEXT, 16.dp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ expand() }, enabled = !saving, modifier = Modifier.semantics { contentDescription = "打开详细编辑" }) {
                MemoGlyph(MemoIcon.ADD, 23.dp, colors.primary)
            }
            BasicTextField(text, { onText(it.take(200)) }, singleLine = true, enabled = !saving,
                modifier = Modifier.weight(1f).testTag("memo_quick_text").semantics { contentDescription = "快速记录" },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                decorationBox = { input ->
                    Box(Modifier.heightIn(min = 54.dp), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text("随手记，试试「明早9点开会」", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        input()
                    }
                })
            val enabled = !saving && text.isNotBlank()
            IconButton({ submit() }, enabled = enabled, modifier = Modifier.size(43.dp).testTag("memo_quick_save")
                .semantics { contentDescription = if (draft == null) "确认时间" else "快速保存" }
                .then(if (enabled) Modifier.coffeeButton(22.dp) else Modifier.background(colors.primaryContainer, CircleShape))) {
                if (saving) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                else MemoGlyph(MemoIcon.ARROW, tint = if (enabled) colors.onPrimary else colors.primary)
            }
        }
    }
}

@Composable
internal fun ReminderRow(item: Reminder, onClick: () -> Unit, onComplete: () -> Unit,
                         showDate: Boolean = false, now: Long = currentMinute()) {
    val c = MaterialTheme.colorScheme
    val overdue = !item.completed && item.dueAt < now
    val date = Instant.ofEpochMilli(item.dueAt).atZone(ZoneId.systemDefault())
    val time = (if (showDate) dayLabel(date.toLocalDate(), now.memoDate()) + " " else "") + date.format(timeFormat)
    val ink = if (item.completed) c.onSurfaceVariant else c.onSurface
    val dueSoon = !item.completed && item.dueAt - now in 1L..3_600_000L
    val badge = when {
        overdue -> "已逾期"
        dueSoon -> "${(item.dueAt - now + 59_999L) / 60_000L} 分钟后"
        else -> null
    }
    Row(Modifier.fillMaxWidth().testTag("reminder_${item.id}").creamCard(19.dp)
        .clickable(onClick = onClick).padding(start = 3.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).testTag("reminder_complete_${item.id}").clip(CircleShape)
            .semantics { contentDescription = (if (item.completed) "撤销完成：" else "完成：") + item.title }
            .toggleable(item.completed, role = Role.Checkbox) { onComplete() }, contentAlignment = Alignment.Center) {
            CheckMark(item.completed)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (badge != null) Text(badge,
                Modifier.background(if (overdue) c.errorContainer else c.tertiaryContainer, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                color = if (overdue) c.onErrorContainer else c.onTertiaryContainer)
            Text(item.title, style = MaterialTheme.typography.titleMedium, color = ink,
                textDecoration = if (item.completed) TextDecoration.LineThrough else null)
            if (item.details.isNotBlank()) Text(item.details, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val color = if (overdue) c.error else c.onSurfaceVariant
                MemoGlyph(MemoIcon.CLOCK, 14.dp, color)
                Spacer(Modifier.width(4.dp))
                Text(time, style = MaterialTheme.typography.labelSmall, color = color)
                Text("  ·  " + item.category + if (item.repeat != "none") " · ${repeatLabel(item.repeat)}" else "",
                    style = MaterialTheme.typography.labelSmall, color = c.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (item.priority == 3) Box(Modifier.padding(start = 5.dp).semantics { contentDescription = "重要" }) {
            MemoGlyph(MemoIcon.FLAG, 18.dp, c.tertiary)
        }
        MemoGlyph(MemoIcon.NEXT, 18.dp, c.outline)
    }
}

internal fun repeatLabel(value: String) = when (value) { "daily" -> "每天"; "weekly" -> "每周"; "monthly" -> "每月"; else -> "不重复" }
