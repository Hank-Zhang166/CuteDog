package com.cutedog.app.life

import com.cutedog.app.ui.CreamChip

import com.cutedog.app.ui.CreamField

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutedog.app.pet.PetSettings
import com.cutedog.app.ui.creamCard
import java.time.LocalDate

internal data class DateTemplate(val kind: DateKind, val title: String, val letter: String)

private val templates = listOf(
    DateTemplate(DateKind.COUPLE, "在一起的第一天", "从那天起，每次遇到好玩的事，我都想先讲给你听。"),
    DateTemplate(DateKind.BIRTHDAY, "生日快乐", "新的一岁，祝你睡得香、有空发呆，还有很多人陪你吃蛋糕。"),
    DateTemplate(DateKind.ANNIVERSARY, "初次见面", "如果能回到初见那天，我会早点走过去，和你打个招呼。"),
    DateTemplate(DateKind.ANNIVERSARY, "第一次旅行", "翻翻那次旅行的照片吧。下次也一起去看没见过的风景。"),
    DateTemplate(DateKind.ANNIVERSARY, "毕业纪念日", "那年拍完毕业照的我们，一定很想听听今天的故事。"),
    DateTemplate(DateKind.ANNIVERSARY, "毛孩子到家", "小小的爪印一路踩进了家里，还在心里占了个窝。")
)

@Composable
internal fun AnniversaryPage(voice: VoiceAction? = null) {
    val context = LocalContext.current
    val dogName = remember { PetSettings(context).name }
    val book = remember { DateBook(context) }
    val today = dateToday()
    val desktopRevision by DesktopUpdates.revision.collectAsState()
    var dates by remember(desktopRevision) { mutableStateOf(book.marks) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var review by rememberSaveable { mutableStateOf(voice as? AnniversaryVoice) }
    var templateIndex by rememberSaveable { mutableIntStateOf(-1) }
    var showTemplates by rememberSaveable { mutableStateOf(false) }
    val template = templates.getOrNull(templateIndex)
    val sorted = remember(dates, today) { dates.sortedBy { it.next(today) } }
    val colors = MaterialTheme.colorScheme

    fun close() {
        templateIndex = -1
        review = null
        editing = null
    }

    fun replace(mark: DateMark, remove: Boolean = false) {
        val rest = book.marks.filterNot { it.id == mark.id }
        dates = if (remove) rest else rest + mark
        book.marks = dates
        showTemplates = false
        close()
    }

    LazyColumn(Modifier.fillMaxSize().testTag("anniversary_list"), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            if (dates.isEmpty()) {
                DatePaper(letter = true, heading = {
                    Text("今天  ·  " + today.format(dayLabel), style = MaterialTheme.typography.labelLarge,
                        color = colors.secondary)
                    Text("把重要的日子交给$dogName", style = MaterialTheme.typography.titleLarge)
                    Text("写一封信，等生日或纪念日那天打开。",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }) {
                    DateButton("＋ 记一个日子", Modifier.fillMaxWidth()) { editing = "" }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${dates.size} 个日子", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant)
                    TextButton({ showTemplates = !showTemplates }) {
                        Text(if (showTemplates) "收起模板" else "用模板")
                    }
                    DateButton("＋ 新建") { editing = "" }
                }
            }
            AnimatedVisibility(dates.isEmpty() || showTemplates) {
                TemplateShelf { templateIndex = it }
            }
        }
        items(sorted, key = { it.id }) { mark ->
            Box(Modifier.animateItem()) { DateCard(mark, today, dogName) { editing = mark.id } }
        }
        item(key = "companion") { com.cutedog.app.ui.CompanionMilestone() }
        if (dates.isNotEmpty()) item {
            Text("仅保存在本机，点卡片可修改或删除。", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
    }
    if (editing != null || review != null || template != null) {
        val original = if (review == null) dates.firstOrNull { it.id == editing } else
            dates.firstOrNull { it.date == review?.day && it.title == review?.title && it.kind == review?.kind }
        AnniversaryEditor(original, today, dogName, review, template,
            ::close, { replace(it) }, { replace(it, remove = true) })
    }
}

@Composable
private fun TemplateShelf(pick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("从模板开始", style = MaterialTheme.typography.titleLarge)
        Text("点一张卡片，选好日期再保存。寄语可以改写。", color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        BoxWithConstraints {
            val columns = when {
                maxWidth >= 520.dp -> 3
                maxWidth >= 268.dp -> 2
                else -> 1
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                templates.indices.chunked(columns).forEach { row ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (i in row) {
                            val template = templates[i]
                            Column(Modifier.weight(1f).fillMaxHeight().creamCard(18.dp)
                                .clickable(onClickLabel = "使用模板") { pick(i) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(template.kind.label, Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelMedium, color = colors.secondary)
                                    DateIllustration(letter = i % 2 == 0, modifier = Modifier.size(28.dp))
                                }
                                Text(template.title, style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DateCard(mark: DateMark, today: LocalDate, dogName: String, edit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val next = mark.next(today)
    val days = mark.countdown(today)
    val isToday = days == 0L
    val ongoing = mark.kind == DateKind.COUPLE && mark.date <= today
    Column(Modifier.fillMaxWidth().creamCard().clickable(onClick = edit).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // Two-tone paper calendar, anchored to the upcoming occurrence.
            Column(Modifier.width(65.dp).shadow(4.dp, RoundedCornerShape(14.dp), spotColor = colors.primary)
                .background(Brush.verticalGradient(listOf(colors.surfaceBright, colors.surfaceVariant))),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(
                    listOf(lerp(colors.primary, Color.White, .16f), colors.primary)))
                    .padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                    Text("${next.monthValue} 月", color = colors.onPrimary, style = MaterialTheme.typography.labelMedium)
                }
                Text(next.dayOfMonth.toString(), Modifier.padding(vertical = 5.dp),
                    style = MaterialTheme.typography.headlineMedium)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(mark.title, style = MaterialTheme.typography.titleLarge)
                Text(when {
                    ongoing -> "在一起第 ${mark.togetherDays(today)} 天"
                    isToday -> "就是今天"
                    else -> "还有 $days 天"
                }, color = colors.primary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Text(when {
                    ongoing && isToday && mark.date == today -> "今天是第一天"
                    ongoing && isToday -> "今天是第 ${today.year - mark.date.year} 个周年"
                    ongoing -> "距离下个周年还有 $days 天"
                    else -> mark.kind.label + "  ·  " + next.format(dateLabel)
                }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (isToday) {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(
                listOf(colors.surfaceContainerHigh, colors.primaryContainer)), RoundedCornerShape(16.dp))
                .padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${dogName}捎来的信", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        color = colors.primary)
                    DateIllustration(letter = true, modifier = Modifier.size(44.dp))
                }
                Text(mark.letter.ifBlank {
                    if (mark.kind == DateKind.BIRTHDAY) "生日快乐呀！今天的第一份抱抱，给你！"
                    else "又多了一个值得记住的日子，陪你一起摇摇尾巴！"
                }, style = MaterialTheme.typography.bodyLarge)
            }
        } else if (mark.letter.isNotBlank() || mark.remind) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (mark.letter.isNotBlank()) DateIllustration(letter = true, modifier = Modifier.size(30.dp))
                Text(listOfNotNull("信已收好，当天打开".takeIf { mark.letter.isNotBlank() },
                    "当天提醒".takeIf { mark.remind }).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        LinkedReminder("提前设个提醒", "mark_remind_${mark.id}", mark::reminderDraft)
    }
}

@Composable
internal fun AnniversaryEditor(
    original: DateMark?, today: LocalDate, dogName: String, review: AnniversaryVoice?,
    template: DateTemplate?, close: () -> Unit,
    save: (DateMark) -> Unit, delete: (DateMark) -> Unit
) {
    val mark = remember {
        original ?: review?.let { DateMark(it.day ?: today, it.kind, it.title) }
            ?: template?.let { DateMark(today, it.kind, it.title, it.letter) } ?: DateMark(today)
    }
    var name by rememberSaveable { mutableStateOf(mark.title) }
    var kind by rememberSaveable { mutableStateOf(mark.kind) }
    var day by rememberSaveable { mutableStateOf(mark.date) }
    var letter by rememberSaveable { mutableStateOf(mark.letter) }
    var remind by rememberSaveable { mutableStateOf(mark.remind) }
    var needsDate by rememberSaveable { mutableStateOf(template != null || (review != null && review.day == null)) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val heading = when {
        review != null -> "确认纪念日"
        template != null -> "用模板记一个日子"
        original == null -> "记一个日子"
        else -> "编辑日子"
    }
    DateSheet(heading, close,
        {
            if (name.isBlank()) error = "给这个日子起个名字吧"
            else if (needsDate) error = "请选择日期"
            else save(mark.copy(date = day, title = name.trim(), kind = kind, letter = letter.trim(), remind = remind))
        }, original?.takeIf { review == null }?.let { { delete(it) } },
        error ?: if (needsDate && review != null) "没听清完整日期，请点选日期" else null) {
        if (review != null && original != null) {
            Text("这个日子已记录，保存会更新原来的记录。", style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateKind.entries.forEach { type ->
                CreamChip(kind == type, { kind = type }, { Text(type.label) })
            }
        }
        CreamField(name, { name = it.take(40); error = null }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("名称") }, placeholder = {
                Text(when (kind) {
                    DateKind.COUPLE -> "我们在一起了"
                    DateKind.BIRTHDAY -> "她的生日"
                    DateKind.ANNIVERSARY -> "第一次旅行"
                })
            })
        DayPicker("日期", day, awaitingChoice = needsDate) { day = it; needsDate = false; error = null }
        if (!needsDate && day.monthValue == 2 && day.dayOfMonth == 29)
            Text("平年在 2 月 28 日庆祝。", style = MaterialTheme.typography.bodySmall)
        CreamField(letter, { letter = it.take(600) }, Modifier.fillMaxWidth(),
            label = { Text("让${dogName}捎句话（选填）") }, minLines = 2, maxLines = 5,
            placeholder = { Text("写给那天的她…") })
        DateReminderSwitch("每年当天提醒", "上午 9 点左右提醒，信的内容只在这里显示。", remind) { remind = it }
    }
}
