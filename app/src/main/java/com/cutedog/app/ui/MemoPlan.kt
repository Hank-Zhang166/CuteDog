package com.cutedog.app.ui

import com.cutedog.app.data.Reminder
import com.cutedog.app.reminder.ReminderDraftParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal fun Long.memoDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

internal data class MemoPlan(val today: LocalDate, val total: Int, val done: Int, val visible: List<Reminder>)

internal fun memoPlan(
    items: List<Reminder>, now: Long, filter: Int, query: String, category: String?,
    date: LocalDate?, priority: Boolean, zone: ZoneId = ZoneId.systemDefault()
): MemoPlan {
    val today = now.memoDate(zone)
    val term = query.trim()
    var total = 0
    var done = 0
    val subset = items.filter { item ->
        val day = item.dueAt.memoDate(zone)
        if (day == today) {
            total++
            if (item.completed) done++
        }
        val accepts = when (filter) {
            1 -> !item.completed && day == today
            2 -> !item.completed && item.dueAt > now
            3 -> !item.completed && item.dueAt < now
            4 -> item.completed
            else -> !item.completed
        }
        accepts && (category == null || item.category == category) && (date == null || date == day) &&
            (term.isEmpty() || item.title.contains(term, true) || item.details.contains(term, true) ||
                item.category.contains(term, true))
    }
    val order = if (priority) compareByDescending<Reminder> { it.priority }.thenBy { it.dueAt }
        else compareBy<Reminder> { it.dueAt }.thenByDescending { it.priority }
    return MemoPlan(today, total, done, subset.sortedWith(order.thenBy { it.id }))
}

// Never silently replace an expired or ambiguous date with a one-hour alarm.
private val writtenTime = Regex("""今天|今晚|今早|明天|明早|明晚|后天|下周|周[一二三四五六日天]|上午|下午|早上|晚上|中午|\d月|\d[-/]\d|[\d一二两三四五六七八九十]\s*[点时:：]|\d\s*分[钟后]""")
internal fun quickMemo(raw: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Reminder? {
    val text = raw.trim()
    if (text.isEmpty() || text.length > 200) return null
    val draft = ReminderDraftParser.parse(text, now, zone)
    if (draft == null && writtenTime.containsMatchIn(text)) return null
    return Reminder(title = draft?.title ?: text, dueAt = draft?.dueAt ?: ((now / 60000 + 60) * 60000),
        priority = 2, timeZoneId = zone.id)
}
