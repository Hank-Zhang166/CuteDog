package com.cutedog.app.life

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cutedog.app.pet.PetSettings
import com.cutedog.app.ui.SoftCard
import com.cutedog.app.ui.creamCard
import java.time.LocalDate

@Composable
internal fun AnniversaryPage() {
    val context = LocalContext.current
    val dogName = remember { PetSettings(context).name }
    val book = remember { DateBook(context) }
    val today = dateToday()
    var dates by remember { mutableStateOf(book.marks) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val sorted = remember(dates, today) { dates.sortedBy { it.next(today) } }
    val colors = MaterialTheme.colorScheme

    fun replace(mark: DateMark, remove: Boolean = false) {
        val rest = dates.filterNot { it.id == mark.id }
        dates = if (remove) rest else rest + mark
        book.marks = dates
        editing = null
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            if (dates.isEmpty()) {
                SoftCard(Modifier.fillMaxWidth()) {
                    DateIllustration(letter = true, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("把重要的日子交给$dogName", style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("记下在一起的第一天、生日或每年的纪念日。还可以写一封信，让${dogName}在那天捎给她。",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    DateButton("＋ 记一个日子", Modifier.fillMaxWidth()) { editing = "" }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${dates.size} 个日子", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant)
                    DateButton("＋ 新建") { editing = "" }
                }
            }
        }
        items(sorted, key = { it.id }) { mark ->
            DateCard(mark, today, dogName) { editing = mark.id }
        }
        if (dates.isNotEmpty()) item {
            Text("仅保存在本机，点卡片可修改或删除。", style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
        }
    }
    editing?.let { id ->
        AnniversaryEditor(dates.firstOrNull { it.id == id }, today, dogName,
            { editing = null }, { replace(it) }, { replace(it, remove = true) })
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
            Column(Modifier.width(65.dp).background(colors.surfaceVariant, RoundedCornerShape(14.dp)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().background(colors.primary, RoundedCornerShape(14.dp, 14.dp, 0.dp, 0.dp))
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
    }
}

@Composable
private fun AnniversaryEditor(
    original: DateMark?, today: LocalDate, dogName: String, close: () -> Unit,
    save: (DateMark) -> Unit, delete: (DateMark) -> Unit
) {
    val mark = remember { original ?: DateMark(today) }
    var name by rememberSaveable { mutableStateOf(mark.title) }
    var kind by rememberSaveable { mutableStateOf(mark.kind) }
    var day by rememberSaveable { mutableStateOf(mark.date) }
    var letter by rememberSaveable { mutableStateOf(mark.letter) }
    var remind by rememberSaveable { mutableStateOf(mark.remind) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    DateSheet(if (original == null) "记一个日子" else "编辑日子", close,
        {
            if (name.isBlank()) error = "给这个日子起个名字吧"
            else save(mark.copy(date = day, title = name.trim(), kind = kind, letter = letter.trim(), remind = remind))
        }, original?.let { { delete(it) } }, error) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateKind.entries.forEach { type ->
                FilterChip(kind == type, { kind = type }, { Text(type.label) })
            }
        }
        OutlinedTextField(name, { name = it.take(40); error = null }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("名称") }, placeholder = {
                Text(when (kind) {
                    DateKind.COUPLE -> "我们在一起了"
                    DateKind.BIRTHDAY -> "她的生日"
                    DateKind.ANNIVERSARY -> "第一次旅行"
                })
            })
        DayPicker("日期", day) { day = it }
        if (day.monthValue == 2 && day.dayOfMonth == 29)
            Text("平年在 2 月 28 日庆祝。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(letter, { letter = it.take(600) }, Modifier.fillMaxWidth(),
            label = { Text("让${dogName}捎句话（选填）") }, minLines = 2, maxLines = 5,
            placeholder = { Text("写给那天的她…") })
        DateReminderSwitch("每年当天提醒", "上午 9 点左右提醒，信的内容只在这里显示。", remind) { remind = it }
    }
}
