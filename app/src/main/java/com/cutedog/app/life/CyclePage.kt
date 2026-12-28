package com.cutedog.app.life

import com.cutedog.app.ui.CreamButton

import com.cutedog.app.ui.CreamChip

import com.cutedog.app.ui.CreamField

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.SectionTitle
import com.cutedog.app.ui.CreamSwitch
import com.cutedog.app.ui.SoftCard
import com.cutedog.app.ui.creamCard
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun CyclePage(voice: VoiceAction? = null) {
    val context = LocalContext.current
    val book = remember { DateBook(context) }
    val desktopRevision by DesktopUpdates.revision.collectAsState()
    var records by remember(desktopRevision) { mutableStateOf(book.cycles) }
    var gentle by remember { mutableStateOf(book.gentleReminder) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var review by rememberSaveable { mutableStateOf(voice as? CycleVoice) }
    val today = dateToday()
    var month by rememberSaveable { mutableStateOf(YearMonth.from(today)) }
    var selected by rememberSaveable { mutableStateOf(today) }
    val active = records.firstOrNull { it.end == null }
    val ended = records.firstOrNull { it.end == today }
    val colors = MaterialTheme.colorScheme

    fun replace(entry: CycleRecord, remove: Boolean = false) {
        val rest = book.cycles.filterNot { it.id == entry.id }
        records = if (remove) rest else (rest + entry).sortedByDescending { it.start }
        book.cycles = records
        month = YearMonth.from(entry.start)
        review = null
        editing = null
    }
    fun open(day: LocalDate) {
        selected = day
        editing = records.firstOrNull { it.includes(day) }?.id.orEmpty()
    }

    LazyColumn(Modifier.fillMaxSize().testTag("cycle_list"), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            DatePaper(letter = false, active = active != null, heading = {
                Text(today.format(dayLabel) + "  ·  仅存本机", color = colors.secondary,
                    style = MaterialTheme.typography.labelLarge)
                val headline = when {
                    active != null -> "经期第 ${active.days(today)} 天"
                    ended != null -> "今天已结束"
                    else -> "今天感觉如何？"
                }
                AnimatedContent(headline, transitionSpec = {
                    (slideInVertically { it / 3 } + fadeIn()).togetherWith(fadeOut(tween(100)))
                }, label = "记录状态") {
                    Text(it, style = MaterialTheme.typography.headlineMedium)
                }
                val recent = records.firstOrNull()
                Text(when {
                    active != null -> "${active.start.format(dayLabel)} 开始"
                    recent != null -> "上次 ${recent.start.format(dayLabel)} 开始，共 ${recent.days(today)} 天"
                    else -> "从今天开始，或在日历上补记"
                }, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                (active ?: ended)?.feeling?.takeIf { it.isNotBlank() }?.let {
                    Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                }
            }) {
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
                    if (active != null) CreamButton({ editing = active.id }) { Text("记感受") }
                }
            }
        }
        item {
            SoftCard(Modifier.fillMaxWidth()) {
                CycleCalendar(today, month, records, { month = it }, ::open)
                HorizontalDivider(color = colors.outlineVariant)
                DateReminderSwitch("私密问候", "记录期间每天上午 9 点左右提醒\n只显示「今天记得照顾好自己」",
                    gentle) { gentle = it; book.gentleReminder = it }
                LinkedReminder("另设一次私密提醒", "cycle_remind", ::careReminderDraft)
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
            Row(Modifier.animateItem().fillMaxWidth().creamCard().clickable { editing = record.id }.padding(16.dp),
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
    if (editing != null || review != null) {
        val original = when {
            review == null -> records.firstOrNull { it.id == editing }
            review?.day == null && review?.ending == true -> active
            else -> review?.day?.let { day -> records.firstOrNull { it.includes(day) } }
        }
        CycleEditor(today, original, selected, records, review,
            { editing = null; review = null }, { replace(it) }, { replace(it, true) })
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
    AnimatedContent(month, transitionSpec = {
        val direction = if (targetState > initialState) 1 else -1
        (slideInHorizontally(tween(240)) { direction * it / 5 } + fadeIn(tween(180)))
            .togetherWith(slideOutHorizontally(tween(160)) { -direction * it / 5 } + fadeOut(tween(130)))
    }, label = "切换月份") { visible ->
        CalendarGrid(today, visible, records, open)
    }
    Text("实心为已记录日期，点日期可补记或编辑。", style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant)
}

@Composable
private fun CalendarGrid(today: LocalDate, month: YearMonth, records: List<CycleRecord>, open: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = Brush.verticalGradient(listOf(lerp(colors.primary, Color.White, .14f), colors.primary))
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
                                .then(when {
                                    marked -> Modifier.background(ink)
                                    day == today -> Modifier.background(colors.tertiaryContainer)
                                    else -> Modifier
                                })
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
}

@Composable
internal fun CycleEditor(
    today: LocalDate, original: CycleRecord?, selected: LocalDate, records: List<CycleRecord>,
    review: CycleVoice?,
    close: () -> Unit, save: (CycleRecord) -> Unit, delete: (CycleRecord) -> Unit
) {
    val entry = remember { review?.draft(original, today) ?: original ?: CycleRecord(selected, selected.takeIf { it < today }) }
    var start by rememberSaveable { mutableStateOf(entry.start) }
    var end by rememberSaveable { mutableStateOf(entry.end ?: today) }
    var ongoing by rememberSaveable { mutableStateOf(entry.end == null) }
    var feeling by rememberSaveable { mutableStateOf(entry.feeling) }
    var needsStart by rememberSaveable { mutableStateOf(review != null && original == null && (review.ending || review.day == null)) }
    var needsEnd by rememberSaveable { mutableStateOf(review?.ending == true && review.day == null) }
    val draft = entry.copy(start = start, end = end.takeUnless { ongoing }, feeling = feeling.trim())
    val error = when {
        needsStart -> "请选择这次的开始日期"
        needsEnd && !ongoing -> "请选择这次的结束日期"
        feeling.length > 180 -> "感受请控制在 180 字以内"
        else -> draft.error(today, records)
    }
    val title = when {
        review != null -> "确认经期记录"
        original == null -> "补记一次"
        else -> "这一次的记录"
    }
    DateSheet(title, close, { if (error == null) save(draft) },
        original?.takeIf { review == null }?.let { { delete(it) } }, error) {
        if (review != null && original != null) {
            Text("这一天已有记录，保存会更新这次记录。", style = MaterialTheme.typography.bodyMedium)
        }
        DayPicker("开始日期", start, today, awaitingChoice = needsStart) {
            needsStart = false
            start = it
            if (end < it) end = it
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("仍在进行中", Modifier.weight(1f))
            CreamSwitch(ongoing, { ongoing = it })
        }
        AnimatedVisibility(!ongoing) {
            DayPicker("结束日期", end, today, awaitingChoice = needsEnd) { end = it; needsEnd = false }
        }
        CreamField(feeling, { feeling = it.take(180) }, Modifier.fillMaxWidth(),
            label = { Text("身体感受（选填）") }, minLines = 2, maxLines = 4)
        FeelingChoices(feeling) { feeling = it }
    }
}

private val feelings = mapOf(
    "身体" to listOf("很轻松", "有点累", "腹痛", "腰酸", "头痛", "腹胀", "怕冷", "犯困"),
    "心情" to listOf("平静", "开心", "烦躁", "敏感", "低落", "想独处", "想抱抱", "想吃甜的"),
    "日常" to listOf("睡得好", "没睡好", "胃口好", "没胃口", "散了步", "热敷", "早睡", "休息了")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeelingChoices(feeling: String, update: (String) -> Unit) {
    val parts = feeling.split("、").filter(String::isNotBlank)
    var group by rememberSaveable { mutableStateOf(feelings.keys.first()) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        feelings.keys.forEachIndexed { index, name ->
            SegmentedButton(group == name, { group = name },
                shape = SegmentedButtonDefaults.itemShape(index, feelings.size)) { Text(name) }
        }
    }
    AnimatedContent(group, label = "感受选词") { visible ->
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            feelings.getValue(visible).forEach { word ->
                val selected = word in parts
                val candidate = if (selected) parts - word else parts + word
                val text = candidate.joinToString("、")
                CreamChip(selected, { update(text) }, { Text(word) }, enabled = text.length <= 180)
            }
        }
    }
}
