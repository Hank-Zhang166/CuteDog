package com.cutedog.app.life

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.SectionTitle
import com.cutedog.app.ui.SoftCard
import com.cutedog.app.ui.creamCard
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun CyclePage() {
    val context = LocalContext.current
    val book = remember { DateBook(context) }
    var records by remember { mutableStateOf(book.cycles) }
    var gentle by remember { mutableStateOf(book.gentleReminder) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val today = dateToday()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today)) }
    var selected by rememberSaveable { mutableStateOf(today) }
    val active = records.firstOrNull { it.end == null }
    val ended = records.firstOrNull { it.end == today }
    val colors = MaterialTheme.colorScheme

    fun replace(entry: CycleRecord, remove: Boolean = false) {
        val rest = records.filterNot { it.id == entry.id }
        records = if (remove) rest else (rest + entry).sortedByDescending { it.start }
        book.cycles = records
        month = YearMonth.from(entry.start)
        editing = null
    }
    fun open(day: LocalDate) {
        selected = day
        editing = records.firstOrNull { it.includes(day) }?.id.orEmpty()
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            SoftCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(today.format(dayLabel) + "  ·  仅存本机", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium)
                        Text(when {
                            active != null -> "经期第 ${active.days(today)} 天"
                            ended != null -> "今天已结束"
                            else -> "今天感觉如何？"
                        }, style = MaterialTheme.typography.headlineMedium)
                        val recent = records.firstOrNull()
                        Text(when {
                            active != null -> "${active.start.format(dayLabel)} 开始"
                            recent != null -> "上次 ${recent.start.format(dayLabel)} 开始，共 ${recent.days(today)} 天"
                            else -> "从一次简单的记录开始"
                        }, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    DateIllustration(letter = false)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    DateButton(when {
                        active != null -> "今天结束"
                        ended != null -> "修改今天的记录"
                        else -> "今天开始"
                    }, Modifier.weight(1f)) {
                        when {
                            active != null && active.start <= today -> replace(active.copy(end = today))
                            active != null -> editing = active.id
                            ended != null -> editing = ended.id
                            else -> replace(CycleRecord(today))
                        }
                    }
                    if (active != null) OutlinedButton({ editing = active.id }) { Text("记感受") }
                }
            }
        }
        item {
            SoftCard(Modifier.fillMaxWidth()) {
                CycleCalendar(today, month, records, { month = it }, ::open)
                HorizontalDivider(color = colors.outlineVariant)
                DateReminderSwitch("私密问候", "记录期间每天上午 9 点左右提醒\n只显示「今天记得照顾好自己」",
                    gentle) { gentle = it; book.gentleReminder = it }
            }
        }
        item {
            SectionTitle("以往记录", "＋ 补记") {
                val yesterday = today.minusDays(1)
                open(active?.start?.minusDays(1) ?: yesterday)
            }
            if (records.isEmpty()) Text("点日历上的日期就能补记。", style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
        }
        items(records, key = { it.id }) { record ->
            Row(Modifier.fillMaxWidth().creamCard().clickable { editing = record.id }.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${record.start.format(dateLabel)} – " +
                        (record.end?.format(if (record.end.year == record.start.year) dayLabel else dateLabel) ?: "至今"),
                        style = MaterialTheme.typography.titleMedium)
                    if (record.feeling.isNotBlank()) Text(record.feeling, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                }
                Text("${record.days(today)} 天  ›", color = colors.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    editing?.let { id ->
        val original = records.firstOrNull { it.id == id }
        CycleEditor(today, original, selected, records, { editing = null }, { replace(it) }, { replace(it, true) })
    }
}

@Composable
private fun CycleCalendar(
    today: LocalDate, month: YearMonth, records: List<CycleRecord>,
    changeMonth: (YearMonth) -> Unit, open: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val current = YearMonth.from(today)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ changeMonth(month.minusMonths(1)) }, enabled = month > YearMonth.of(1900, 1),
            modifier = Modifier.semantics { contentDescription = "上个月" }) {
            Text("‹", style = MaterialTheme.typography.headlineMedium)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            TextButton({ changeMonth(current) }) {
                Text("${month.year} 年 ${month.monthValue} 月", style = MaterialTheme.typography.titleMedium)
            }
        }
        IconButton({ changeMonth(month.plusMonths(1)) }, enabled = month < current,
            modifier = Modifier.semantics { contentDescription = "下个月" }) {
            Text("›", style = MaterialTheme.typography.headlineMedium)
        }
    }
    Column {
        Row {
            "一二三四五六日".forEach { day ->
                Box(Modifier.weight(1f).height(26.dp), contentAlignment = Alignment.Center) {
                    Text(day.toString(), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        repeat((offset + month.lengthOfMonth() + 6) / 7) { row ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    val number = row * 7 + column - offset + 1
                    Box(Modifier.weight(1f).heightIn(min = 41.dp), contentAlignment = Alignment.Center) {
                        if (number in 1..month.lengthOfMonth()) {
                            val day = month.atDay(number)
                            val marked = day <= today && records.any { it.includes(day) }
                            val tile = Modifier.sizeIn(maxWidth = 44.dp).fillMaxWidth().aspectRatio(1f)
                                .padding(2.dp).clip(CircleShape)
                                .background(if (marked) colors.primary else Color.Transparent)
                                .then(if (day == today) Modifier.border(2.dp, colors.tertiary, CircleShape) else Modifier)
                                .clickable(enabled = day <= today) { open(day) }
                                .semantics {
                                    contentDescription = day.format(dateLabel) + if (marked) "，已记录" else ""
                                }
                            Box(tile, contentAlignment = Alignment.Center) {
                                Text("$number", style = MaterialTheme.typography.labelLarge, color = when {
                                    marked -> colors.onPrimary
                                    day > today -> colors.onSurface.copy(alpha = .35f)
                                    else -> colors.onSurface
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    Text("实心为已记录日期，点日期可补记或编辑。", style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant)
}

@Composable
private fun CycleEditor(
    today: LocalDate, original: CycleRecord?, selected: LocalDate, records: List<CycleRecord>,
    close: () -> Unit, save: (CycleRecord) -> Unit, delete: (CycleRecord) -> Unit
) {
    val entry = remember { original ?: CycleRecord(selected, selected.takeIf { it < today }) }
    var start by rememberSaveable { mutableStateOf(entry.start) }
    var end by rememberSaveable { mutableStateOf(entry.end ?: today) }
    var ongoing by rememberSaveable { mutableStateOf(entry.end == null) }
    var feeling by rememberSaveable { mutableStateOf(entry.feeling) }
    val draft = entry.copy(start = start, end = end.takeUnless { ongoing }, feeling = feeling.trim())
    val error = draft.error(today, records)
    DateSheet(if (original == null) "补记一次" else "这一次的记录", close,
        { if (error == null) save(draft) }, original?.let { { delete(it) } }, error) {
        DayPicker("开始日期", start, today) { start = it; if (end < it) end = it }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("仍在进行中", Modifier.weight(1f))
            Switch(ongoing, { ongoing = it })
        }
        if (!ongoing) DayPicker("结束日期", end, today) { end = it }
        OutlinedTextField(feeling, { feeling = it.take(180) }, Modifier.fillMaxWidth(),
            label = { Text("身体感受（选填）") }, minLines = 2, maxLines = 4)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("很轻松", "有点累", "腹痛", "腰酸").forEach { word ->
                val parts = feeling.split("、")
                FilterChip(word in parts, {
                    val words = if (word in parts) parts - word else parts + word
                    val text = words.filter(String::isNotBlank).joinToString("、")
                    if (text.length <= 180) feeling = text
                }, { Text(word) })
            }
        }
    }
}
