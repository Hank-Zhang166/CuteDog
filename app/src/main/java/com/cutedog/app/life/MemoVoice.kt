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
    val needsTime: Boolean = false,
    val linked: Boolean = false,
    // Draft-only provenance. Ordinary alarms (even identical ones) never follow a trip edit.
    val departure: TripDraft? = null,
    val fixedAlarm: Boolean = false
) : VoiceAction {
    override val page = "memo"
}

/** The time attached to 提醒我 is the alarm, even when the event was spoken first. */
internal fun parseMemoVoice(text: String, now: ZonedDateTime): MemoVoice? {
    val line = text.trimSpeech().replace(spaces, " ")
    if (line.endsWith("吗") || line.endsWith("么") || line.endsWith("？") || line.endsWith("?")) return null
    val first = memoVerb.find(line) ?: return null
    // “记个备忘录，明晚五点开会，明早九点提醒我” has both a setup verb and an alarm.
    val verb = if (first.range.first == 0 && "提醒" !in first.value)
        first.next()?.takeIf { "提醒" in it.value } ?: first else first
    val before = line.substring(if (first == verb) 0 else first.range.last + 1, verb.range.first).trimSpeech()
    val after = line.substring(verb.range.last + 1).trimSpeech()

    if ("提醒" in verb.value && before.isNotEmpty()) {
        eventFirst(before, after, now)?.let { return it }
    }
    val standalone = before.isNotEmpty() && !dayPrefix.matches(before)
    val alarmText = if (standalone) before else before + after
    val alarm = readTime(alarmText, now)
    if (standalone && alarm?.rest != "") return null
    val task = if (standalone) after else alarm?.rest.orEmpty()
    val event = readTime(task.removePrefix("我").trimSpeech(), now, alarm?.at?.toLocalDate() ?: now.toLocalDate(),
        alarm = alarm?.at)
    // A later phrase can specify the missing day or day part on the alarm.
    val due = if (event?.at != null && event.rest.isNotEmpty()) {
        readTime(alarmText, now, event.at.toLocalDate(), event = event.at)?.at
    } else alarm?.at
    if (due == null) {
        val original = listOf(before, after).filter(String::isNotBlank).joinToString(" ")
        return MemoVoice(original, null, needsTime = "提醒" in verb.value || before.isNotEmpty() || alarm != null)
    }
    if (event?.at == null || !event.at.isAfter(due)) return MemoVoice(task, due.toInstant().toEpochMilli())
    return eventDraft(event.rest, due, event.at, now)
}

private fun eventFirst(before: String, after: String, now: ZonedDateTime): MemoVoice? {
    val phrase = before.replaceFirst(eventLead, "").trimSpeech()
    val start = clock.find(phrase) ?: return null
    val rest = phrase.drop(start.value.length).trimSpeech()
    // Require an event and a separate time expression, not just a mention of “提醒我”.
    val tail = alarmAtEnd.find(rest)
    val alarmText = tail?.value?.trimSpeech() ?: after.takeIf(alarmAtEnd::matches) ?: return null
    val body = rest.take(tail?.range?.first ?: rest.length).trimSpeech()
    val task = body.replaceFirst(requestLead, "").trimSpeech()
    if (task.isBlank() || negated.containsMatchIn(body)) return null
    val detail = if (tail == null) "" else after.replaceFirst(particle, "")
    val title = if (detail.isBlank()) task else "$task，$detail"
    // An explicit day on either clock can supply the missing day on the other one.
    val alarmDay = clock.matchEntire(alarmText)?.groupValues?.get(1).orEmpty()
    val base = if (alarmDay.isEmpty()) now.toLocalDate() else resolveDay(alarmDay, now.toLocalDate())
    val event = base?.let { readTime(start.value, now, it)?.at }
        ?: return MemoVoice("$before $after".trim(), null, needsTime = true)
    val lead = advance.matchEntire(alarmText)
    val due = if (lead != null) {
        val (amount, unit) = lead.destructured
        offset(event, amount, unit, -1)?.takeIf { it.isAfter(now) }
    } else {
        readTime(alarmText, now, event.toLocalDate(), event)?.at
    }
    return eventDraft(title, due, event, now)
}

internal fun eventDraft(title: String, due: ZonedDateTime?, at: ZonedDateTime, now: ZonedDateTime): MemoVoice {
    // Keep an absolute date in the persisted title. “明晚” will be “今晚” when the alarm rings.
    val stamp = at.format(if (at.year == now.year) eventStamp else yearStamp)
    return MemoVoice("$stamp $title".trim(), due?.toInstant()?.toEpochMilli(), at.toInstant().toEpochMilli(), due == null)
}

private fun String.trimSpeech() = trim { it.isWhitespace() || it in "，,。.!！：:、；;" }
private val spaces = Regex("""\s+""")
private val eventLead = Regex("""^我?(?:要|得|需要|准备|计划)?""")
private val requestLead = Regex("""(?:请你|麻烦你?|记得|帮我|给我|然后|到时候|[\s,，。;；、]+(?:你|请|再|就|要)?)++$""")
private val negated = Regex("""(?:不要|不必|不用|无需|别|取消|不想|不需要|不许|禁止)\s*(?:再|给我|帮我|在|于|提前|到)?\s*$""")
private val particle = Regex("""^(?:一下)?[哦啊呀吧哈啦呢]*$""")

private val memoVerb = Regex(
    """(?:记得|请|帮我|给我)?(?:提醒(?:一下我|我(?:一下)?)(?!的)|""" +
        """(?:添加|新增|新建|创建|设置|设|加|记[下录]?|写下)(?:一?[个条项份])?(?:备忘录?|待办(?:事项)?|提醒)|""" +
        """记一下|记下来(?!的)|记下(?!来的|的))"""
)
private const val NUM = """[零〇一二两三四五六七八九十\d]{1,3}"""
private const val WEEKDAY = """(?:下下|下|本|这)?(?:个)?(?:周|星期|礼拜)[一二三四五六日天1-7]"""
private const val CALENDAR = """(?:[零〇一二三四五六七八九\d]{4}年)?${NUM}月${NUM}[日号]|\d{4}[-/]\d{1,2}[-/]\d{1,2}"""
internal const val DAY = """今天|明天|大?后天|[今明](?:早上?|晚上?)|$WEEKDAY|$CALENDAR"""
internal const val PERIOD = """凌晨|早上|上午|中午|下午|晚上|傍晚|早|晚"""
private val dayPrefix = Regex("""(?:在|于)?(?:(?:$DAY)(?:\s*(?:$PERIOD))?|$PERIOD)""")
private const val CLOCK =
    """(?:要在|在|于|到)?\s*(?:($DAY)[\s，,]*(?:我)?(?:要在|在|于|要|得)?\s*)?($PERIOD)?\s*""" +
        """($NUM)\s*(?:[:：]\s*(\d{1,2})(?!\d)|[点时]\s*""" +
        """(半|一刻|三刻|$NUM\s*分|\d{2}|[一二三四五]?十[一二三四五六七八九]?|[零〇][一二三四五六七八九])?)""" +
        """(?:钟|整)?(?:的时候)?"""
private const val AMOUNT = """(半|$NUM)\s*(分钟|个?小时|天)"""
private const val DELAY = """(?:在|过)?$AMOUNT(?:以|之)?后"""
private const val ADVANCE = """提前\s*$AMOUNT"""
private val clock = Regex("^$CLOCK")
private val delay = Regex("^$DELAY")
private val advance = Regex(ADVANCE)
private val alarmAtEnd = Regex("(?:$CLOCK|$DELAY|$ADVANCE)$")
private val calendarFields = Regex("""(?:([零〇一二三四五六七八九\d]{4})[年/-])?($NUM)[月/-]($NUM)[日号]?""")
private val eventStamp = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
private val yearStamp = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm", Locale.CHINA)

private data class SpokenTime(val at: ZonedDateTime?, val rest: String)

private fun offset(origin: ZonedDateTime, amount: String, unit: String, direction: Long): ZonedDateTime? {
    if (amount == "半" && unit.endsWith("小时")) return origin.plusMinutes(30 * direction)
    val n = (spokenNumber(amount)?.takeIf { it > 0 } ?: return null) * direction
    return when (unit) {
        "分钟" -> origin.plusMinutes(n)
        "天" -> origin.plusDays(n)
        else -> origin.plusHours(n)
    }
}

private fun readTime(
    text: String, now: ZonedDateTime, defaultDate: LocalDate = now.toLocalDate(),
    event: ZonedDateTime? = null, alarm: ZonedDateTime? = null,
): SpokenTime? {
    delay.find(text)?.let { match ->
        val (amount, unit) = match.destructured
        return SpokenTime(offset(now, amount, unit, 1), text.drop(match.value.length).trimSpeech())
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
    val minute = spokenMinute(digital.ifEmpty { minutes })
    if (date == null || hour == null || minute == null || minute !in 0..59 ||
        (implied.isNotEmpty() && period.isNotEmpty() && period != implied)
    ) return SpokenTime(null, rest)
    // “下午五点开会，四点提醒我” shares 下午. “九点提醒我” still means 09:00.
    // Explicit day parts and zero-padded 24-hour times always win.
    val local = date.atTime(hour, minute)
    val bare = period.isEmpty() && implied.isEmpty() && hour in 1..11 && hours.first() !in "0零〇"
    val shareAfternoon = when {
        !bare -> false
        event != null && date == event.toLocalDate() -> local.plusHours(12).isBefore(event.toLocalDateTime())
        alarm != null && date == alarm.toLocalDate() && alarm.hour >= 12 -> local.plusHours(12).isAfter(alarm.toLocalDateTime())
        else -> false
    }
    val wall = if (shareAfternoon) local.plusHours(12) else local
    if (now.zone.rules.getValidOffsets(wall).size != 1) return SpokenTime(null, rest)
    return SpokenTime(wall.atZone(now.zone).takeIf { it.isAfter(now) }, rest)
}

internal fun spokenMinute(value: String) = when (value) {
    "" -> 0
    "半" -> 30
    "一刻" -> 15
    "三刻" -> 45
    else -> spokenNumber(value.removeSuffix("分").trim())
}

internal fun resolveDay(day: String, today: LocalDate): LocalDate? {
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

internal fun resolveHour(hour: Int?, period: String): Int? {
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
