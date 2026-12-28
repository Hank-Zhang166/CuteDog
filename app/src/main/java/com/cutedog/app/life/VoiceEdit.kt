package com.cutedog.app.life

import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

internal const val VOICE_NUM = """[零〇一二两三四五六七八九十\d]{1,3}"""
private val moment = Regex(
    """(?:在|到)?($DAY)?,?($PERIOD)?($VOICE_NUM)(?::(\d{1,2})|[点时](半|一刻|三刻|${VOICE_NUM}分?)?)(?:钟|整)?"""
)
private val dateOnly = Regex(DAY)
private val shift = Regex("""(提前|推迟|延后|往前|往后)(半|$VOICE_NUM)(分钟|个?小时|天)(?:提醒我?)?""")

/** A bare clock change keeps the draft's day and afternoon, explicit 04:30 still means morning. */
internal fun spokenMoment(words: String, now: ZonedDateTime, base: ZonedDateTime?): ZonedDateTime? {
    val (day, period, rawHour, digital, spoken) = moment.matchEntire(words)?.destructured ?: return null
    val date = if (day.isEmpty()) base?.toLocalDate() ?: now.toLocalDate()
        else resolveDay(day, now.toLocalDate()) ?: return null
    val part = period.ifBlank {
        when {
            "晚" in day -> "晚上"
            "早" in day -> "早上"
            else -> ""
        }
    }
    var hour = resolveHour(spokenNumber(rawHour), part) ?: return null
    if (part.isEmpty() && day.isEmpty() && (base?.hour ?: 0) >= 12 &&
        hour in 1..11 && rawHour.first() !in "零〇0") hour += 12
    val minute = spokenMinute(digital.ifEmpty { spoken })?.takeIf { it in 0..59 } ?: return null
    val local = date.atTime(hour, minute)
    if (now.zone.rules.getValidOffsets(local).size != 1) return null
    return local.atZone(now.zone)
}

internal object VoiceEdit {
    private const val target = "(?:第$VOICE_NUM[条项个]|最后一[条项个]|刚才那[条项个]|刚刚那[条项个])"
    private val remove = Regex("""(?:把|将)?(?:删除|删掉|去掉|取消|移除)($target)|(?:把|将)?($target)(?:删除|删掉|去掉|取消|不要了)""")
    private val change = Regex(
        """^(?:把|将)?($target)?,?(?:的)?(?:提醒时间|时间|提醒|地点|位置|内容|标题|日期)?""" +
            """(?:改成|改为|换成|换为|改到|换到|修改为|调整到|调整为|修改成|改|换),?(.+)$"""
    )
    private val timing = Regex("""(?:把|将)?($target)?,?(?:的)?(?:提醒时间|时间|提醒)?(.+)""")
    private val planDates = Regex("""($DAY)(?:到|至)($DAY)""")
    private val stamp = Regex("""^(?:\d{4}年)?\d{1,2}月\d{1,2}日 \d{2}:\d{2} """)
    private val newItems = Regex("""(?:再加上?|再来)(?:一个|一份)?(.+)""")

    fun parse(text: String, now: ZonedDateTime, current: List<VoiceAction>): BatchInput? {
        if (current.isEmpty()) return null
        fun clarify(message: String) = BatchInput(current, "clarify", message)
        fun index(token: String): Int? = when {
            token.isBlank() -> if (current.size == 1) 0 else null
            token.startsWith("第") -> spokenNumber(token.drop(1).dropLast(1))?.minus(1)?.takeIf { it in current.indices }
            else -> current.lastIndex
        }
        remove.matchEntire(text)?.let {
            val i = index(it.groupValues[1] + it.groupValues[2]) ?: return clarify("没有这条草稿，请核对序号。")
            if (current.size == 1) return BatchInput(current, "cancel")
            return BatchInput(current.filterIndexed { n, _ -> n != i })
        }
        newItems.matchEntire(text)?.let {
            val previous = current.last() as? ChoiceVoice
            val more = it.groupValues[1]
            if (previous?.op == ChoiceOp.ADD && more.length <= 36 && parseVoiceAction(more, now) == null &&
                "提醒" !in more && !more.startsWith("一条")) {
                return BatchInput(current.dropLast(1) + previous.copy(items = previous.items + "、" + more))
            }
        }
        val edit = change.matchEntire(text)
        val (target, value) = (edit ?: timing.matchEntire(text))?.destructured ?: return null
        val clock = shift.matches(value) || moment.matches(value) || dateOnly.matches(value)
        if (edit == null && !clock) return null
        val i = index(target) ?: if (target.isEmpty() && clock) {
            current.indices.singleOrNull { current[it] is MemoVoice } ?: return clarify("请说要修改第几条。")
        } else return clarify("请核对要修改的条目序号。")
        val old = current[i]
        val replacement = if (edit != null && !clock) parseVoiceAction(value, now) else null
        val changed = when {
            replacement != null -> replacement.takeUnless { it.isQuestion() || it is OpenPage ||
                it is ChoiceVoice && it.op == ChoiceOp.OPEN }
            clock -> retime(old, value, now)
            else -> rename(old, value, now)
        } ?: return clarify("未修改，请核对日期、时间或重说完整指令。")
        val result = current.toMutableList()
        result[i] = changed
        if (old is TripPlanDraft && changed is TripPlanDraft) {
            val from = old.start
            val to = changed.start
            val delta = if (from != null && to != null) ChronoUnit.DAYS.between(from, to) else 0L
            for ((n, row) in current.withIndex()) {
                if (row is TripDraft && row.trip == old.name) {
                    result[n] = row.copy(trip = changed.name, date = row.date?.plusDays(delta) ?: changed.start)
                } else if (row is ChoiceVoice && row.page == "checklist" && row.group == tripListName(old.name)) {
                    result[n] = row.copy(group = tripListName(changed.name))
                }
            }
        }
        // Only the alarm created with this departure follows it. Keep an explicit clock/date
        // pinned, but preserve a relative lead (e.g. “提前半小时”) across subsequent changes.
        for ((n, row) in current.withIndex()) {
            if (row !is MemoVoice) continue
            val before = row.departure ?: continue
            val after = result.getOrNull(current.indexOf(before)) as? TripDraft ?: continue
            if (before == after) continue
            val from = before.date?.atTime(before.start ?: continue)?.atZone(now.zone) ?: continue
            val local = after.date?.atTime(after.start ?: return clarify("请补充新的出发时间。"))
                ?: return clarify("请补充新的出发日期。")
            if (now.zone.rules.getValidOffsets(local).size != 1) return clarify("请核对当地出发时间。")
            val to = local.atZone(now.zone)
            val alarm = row.dueAt?.let { Instant.ofEpochMilli(it).atZone(now.zone) }
            val due = if (row.fixedAlarm || alarm == null) alarm else to.minus(Duration.between(alarm, from))
            if (due != null && (due <= now || due > to))
                return clarify("出发时间与第 ${n + 1} 条提醒冲突，请先调整提醒。")
            val updated = if (row.eventAt == null) row.copy(dueAt = due?.toInstant()?.toEpochMilli())
                else eventDraft(row.title.replaceFirst(stamp, ""), due, to, now)
            result[n] = updated.copy(departure = after, fixedAlarm = row.fixedAlarm)
        }
        return BatchInput(result)
    }

    private fun retime(old: VoiceAction, words: String, now: ZonedDateTime): VoiceAction? {
        val day = dateOnly.matchEntire(words)?.let { resolveDay(words, now.toLocalDate()) }
        fun newTime(base: ZonedDateTime?): ZonedDateTime? {
            if (day != null) return base?.toLocalTime()?.atDate(day)?.atZone(now.zone)
            val (operation, raw, unit) = shift.matchEntire(words)?.destructured ?: return spokenMoment(words, now, base)
            if (base == null) return null
            val sign = if (operation == "提前" || operation == "往前") -1L else 1L
            if (raw == "半") return if (unit.endsWith("小时")) base.plusMinutes(30L * sign) else null
            val count = (spokenNumber(raw)?.takeIf { it > 0 } ?: return null) * sign
            return when (unit) {
                "天" -> base.plusDays(count)
                "分钟" -> base.plusMinutes(count)
                else -> base.plusHours(count)
            }
        }
        return when (old) {
            is MemoVoice -> {
                val base = old.dueAt?.let { Instant.ofEpochMilli(it).atZone(now.zone) }
                val at = newTime(base)?.takeIf { it > now } ?: return null
                val due = at.toInstant().toEpochMilli()
                if (old.eventAt != null && due > old.eventAt) return null
                old.copy(dueAt = due, needsTime = false,
                    fixedAlarm = old.fixedAlarm || (old.departure != null && !shift.matches(words)))
            }
            is TripDraft -> {
                if (day != null) return old.copy(date = day)
                val date = old.date ?: return null
                val base = old.start?.atDate(date)?.atZone(now.zone)
                val at = newTime(base) ?: return null
                val end = old.end?.let { it.plus(Duration.between(base ?: return null, at)) }
                old.copy(date = if (base == null && !dateOnly.containsMatchIn(words)) date else at.toLocalDate(),
                    start = at.toLocalTime(), end = end)
            }
            is CycleVoice -> day?.let { old.copy(day = it) }
            is AnniversaryVoice -> day?.let { old.copy(day = it) }
            is TripPlanDraft -> day?.let {
                val duration = if (old.start != null && old.end != null) ChronoUnit.DAYS.between(old.start, old.end) else 0
                old.copy(start = it, end = it.plusDays(duration))
            }
            else -> null
        }
    }

    private fun rename(old: VoiceAction, value: String, now: ZonedDateTime): VoiceAction? {
        if (value.isBlank() || value.contains(Regex("提醒我|点半|分钟|^不要|^不用|^别"))) return null
        return when (old) {
            is MemoVoice -> old.copy(title = stamp.find(old.title)?.value.orEmpty() + value)
            is TripDraft -> old.copy(place = value.removePrefix("去"))
            is ItemVoice -> old.copy(place = value.removePrefix("放在"))
            is ChoiceVoice -> if (old.op == ChoiceOp.CREATE) old.copy(group = value) else
                old.takeIf { it.op == ChoiceOp.ADD }?.copy(items = value)
            is CycleVoice -> old.copy(feeling = value)
            is AnniversaryVoice -> old.copy(title = value)
            is TripPlanDraft -> {
                val (a, b) = planDates.matchEntire(value)?.destructured ?: return old.copy(name = value)
                val first = resolveDay(a, now.toLocalDate()) ?: return null
                val last = resolveDay(b, now.toLocalDate())?.takeIf { it >= first } ?: return null
                old.copy(start = first, end = last)
            }
            else -> null
        }
    }
}
