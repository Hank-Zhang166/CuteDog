package com.cutedog.app.life

import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class MemoVoice(
    val title: String,
    val dueAt: Long?,
    val eventAt: Long? = null,
    val needsTime: Boolean = false
) : VoiceAction {
    override val page = "memo"
}

/** A clock before 提醒我 is the alarm. A second clock belongs to the task itself. */
internal fun parseMemoVoice(text: String, now: ZonedDateTime): MemoVoice? {
    val line = text.trimSpeech()
    if (line.endsWith("吗") || line.endsWith("么") || line.endsWith("？") || line.endsWith("?")) return null
    val verb = memoVerb.find(line) ?: return null
    val before = line.substring(0, verb.range.first).trimSpeech()
    val after = line.substring(verb.range.last + 1).trimSpeech()

    // Accept only a time or date before the imperative, never reported speech or a negation.
    val alarm = when {
        before.isEmpty() -> readTime(after, now)
        dayPrefix.matches(before) -> readTime(before + after, now)
        else -> readTime(before, now)?.takeIf { it.rest.isEmpty() }?.copy(rest = after) ?: return null
    }
    if (alarm?.at == null) {
        val original = listOf(before, after).filter(String::isNotBlank).joinToString(" ")
        return MemoVoice(original, null, needsTime = "提醒" in verb.value || before.isNotEmpty() || alarm != null)
    }
    val due = alarm.at
    val event = readTime(alarm.rest.removePrefix("我").trimSpeech(), now, due.toLocalDate())
    val dueAt = due.toInstant().toEpochMilli()
    if (event?.at == null || !event.at.isAfter(due)) return MemoVoice(alarm.rest, dueAt)
    val at = event.at
    // Keep an absolute date in the persisted title. “明晚” will be “今晚” when the alarm rings.
    val stamp = at.format(if (at.year == now.year) eventStamp else yearStamp)
    return MemoVoice("$stamp ${event.rest}".trim(), dueAt, at.toInstant().toEpochMilli())
}

private fun String.trimSpeech() = trim { it.isWhitespace() || it in "，,。.!！：:、" }

private val memoVerb = Regex(
    """(?:记得|请|帮我|给我)?(?:提醒(?:一下我|我(?:一下)?)(?!的)|""" +
        """(?:添加|新增|新建|创建|设置|设|加|记[下录]?|写下)(?:一?[个条项份])?(?:备忘录?|待办(?:事项)?|提醒)|""" +
        """记一下|记下来(?!的)|记下(?!来的|的))"""
)
private const val NUM = """[零〇一二两三四五六七八九十\d]{1,3}"""
private const val WEEKDAY = """(?:下下|下|本|这)?(?:个)?(?:周|星期|礼拜)[一二三四五六日天1-7]"""
private const val CALENDAR = """(?:[零〇一二三四五六七八九\d]{4}年)?${NUM}月${NUM}[日号]|\d{4}[-/]\d{1,2}[-/]\d{1,2}"""
private const val DAY = """今天|明天|大?后天|[今明](?:早上?|晚上?)|$WEEKDAY|$CALENDAR"""
private const val PERIOD = """凌晨|早上|上午|中午|下午|晚上|傍晚|早|晚"""
private val dayPrefix = Regex("""(?:在|于)?(?:(?:$DAY)(?:\s*(?:$PERIOD))?|$PERIOD)""")
private val clock = Regex(
    """^(?:要在|在|于|到)?\s*($DAY)?[\s，,]*($PERIOD)?\s*""" +
        """($NUM)\s*(?:[:：]\s*(\d{1,2})(?!\d)|[点时]\s*""" +
        """(半|一刻|三刻|$NUM\s*分|\d{2}|[一二三四五]?十[一二三四五六七八九]?|[零〇][一二三四五六七八九])?)""" +
        """(?:钟|整)?(?:的时候)?"""
)
private val delay = Regex("""^(?:在|过)?(半|$NUM)\s*(分钟|个?小时|天)(?:以|之)?后""")
private val calendarFields = Regex("""(?:([零〇一二三四五六七八九\d]{4})[年/-])?($NUM)[月/-]($NUM)[日号]?""")
private val eventStamp = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
private val yearStamp = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm", Locale.CHINA)

private data class SpokenTime(val at: ZonedDateTime?, val rest: String)

private fun readTime(text: String, now: ZonedDateTime, defaultDate: LocalDate = now.toLocalDate()): SpokenTime? {
    delay.find(text)?.let { match ->
        val (amount, unit) = match.destructured
        val n = spokenNumber(amount)?.toLong()
        val time = when {
            amount == "半" && unit.endsWith("小时") -> now.plusMinutes(30)
            n == null || n <= 0 -> null
            unit == "分钟" -> now.plusMinutes(n)
            unit == "天" -> now.plusDays(n)
            else -> now.plusHours(n)
        }
        return SpokenTime(time, text.drop(match.value.length).trimSpeech())
    }
    val match = clock.find(text) ?: return null
    val (day, period, hours, digital, minutes) = match.destructured
    val rest = text.drop(match.value.length).trimSpeech()
    val date = if (day.isEmpty()) defaultDate else resolveDay(day, now.toLocalDate())
    val implied = when {
        "早" in day -> "早上"
        "晚" in day -> "晚上"
        else -> ""
    }
    val hour = resolveHour(spokenNumber(hours), period.ifEmpty { implied })
    val minute = when (val value = digital.ifEmpty { minutes }) {
        "" -> 0
        "半" -> 30
        "一刻" -> 15
        "三刻" -> 45
        else -> spokenNumber(value.removeSuffix("分").trim())
    }
    if (date == null || hour == null || minute == null || minute !in 0..59 ||
        (implied.isNotEmpty() && period.isNotEmpty() && period != implied)
    ) return SpokenTime(null, rest)
    val wall = date.atTime(hour, minute)
    if (now.zone.rules.getValidOffsets(wall).size != 1) return SpokenTime(null, rest)
    return SpokenTime(wall.atZone(now.zone).takeIf { it.isAfter(now) }, rest)
}

private fun resolveDay(day: String, today: LocalDate): LocalDate? {
    calendarFields.matchEntire(day)?.let { match ->
        val (year, month, date) = match.destructured
        return try {
            LocalDate.of(spokenNumber(year) ?: today.year, spokenNumber(month) ?: return null, spokenNumber(date) ?: return null)
        } catch (_: DateTimeException) { null }
    }
    val days = when {
        day.startsWith("今") -> 0
        day.startsWith("明") -> 1
        day == "后天" -> 2
        day == "大后天" -> 3
        else -> {
            val weekday = if (day.last() in "日天") 7 else spokenNumber(day.takeLast(1)) ?: return null
            val delta = weekday - today.dayOfWeek.value
            when {
                day.startsWith("下下") -> delta + 14
                day.startsWith("下") -> delta + 7
                day.startsWith("本") || day.startsWith("这") -> delta
                else -> (delta + 7) % 7
            }
        }
    }
    return today.plusDays(days.toLong())
}

private fun resolveHour(hour: Int?, period: String): Int? {
    if (hour == null || hour !in 0..23) return null
    return when (period) {
        "下午", "晚上", "傍晚", "晚" -> when (hour) {
            in 1..11 -> hour + 12
            12 -> if (period == "下午") 12 else null
            in 13..23 -> hour
            else -> null
        }
        "中午" -> when (hour) { 1, 2 -> hour + 12; in 11..14 -> hour; else -> null }
        "凌晨" -> if (hour == 12) 0 else hour.takeIf { it <= 11 }
        "上午", "早上", "早" -> hour.takeIf { it in 1..12 }
        else -> hour
    }
}
