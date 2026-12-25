package com.cutedog.app.life

import java.time.DateTimeException
import java.time.LocalDate

internal data class CycleVoice(val day: LocalDate?, val ending: Boolean, val feeling: String) : VoiceAction {
    override val page = "cycle"

    fun draft(original: CycleRecord?, today: LocalDate): CycleRecord {
        val date = day ?: today
        val entry = original ?: CycleRecord(date)
        val note = listOf(entry.feeling, feeling).filter(String::isNotBlank).distinct().joinToString("、")
        return entry.copy(end = if (ending) date else entry.end, feeling = note)
    }
}

internal data class AnniversaryVoice(val day: LocalDate?, val kind: DateKind, val title: String) : VoiceAction {
    override val page = "anniversary"
}

private val recordVerb = Regex("^(?:记录|记住|记下|记上|记(?!得)|新建|添加|新增|保存|设置|补记)(?:一下|一个|一条|个|下)?")
private val assignVerb = Regex("(?:记为|记成|设为|设置为|设成|标记为|定为)")
private const val CYCLE = "(?:经期|生理期|月经|例假|大姨妈|姨妈)"
private val arrived = Regex("来($CYCLE)了")
private val cyclePhrase = Regex(
    "^(?:是|的)?(?:我的?)?$CYCLE(开始|来了|来啦|第一天|结束|走了|完了|感受)(?:了|啦|于)?(.*)$"
)
private val cycleVerbFirst = Regex("^(开始|结束)(?:我的)?$CYCLE(?:记录)?$")
private val dates = Regex(
    """前天|昨天|昨晚|今天|今早|今晚|明天|后天|""" +
        """(?:(\d{4}|[零〇一二三四五六七八九]{4}|今|去|明|前)(?:年|[-/.]))?""" +
        """([零〇一二两三四五六七八九十\d]{1,3})(?:月|[-/.])([零〇一二两三四五六七八九十\d]{1,3})[日号]?"""
)

/** Only a current, explicit utterance can seed these editors. The date book stays on the device. */
internal fun parseDateVoice(text: String, today: LocalDate): VoiceAction? {
    if (text.length > 240 || text.contains("提醒我") || text.endsWith("吗") || text.endsWith("怎么办")) return null
    val verb = recordVerb.find(text)
    val assignment = text.startsWith("把") && assignVerb.containsMatchIn(text)
    val body = text.removePrefix(verb?.value.orEmpty()).let { if (assignment) it.drop(1) else it }
    val token = dates.find(body)
    if (token?.next() != null) return null
    val day = token?.let { spokenDay(it, today) }
    val rest = if (token == null) body else body.removeRange(token.range)
    cycleVerbFirst.matchEntire(rest)?.let {
        return CycleVoice(if (token == null) today else day, it.groupValues[1] == "结束", "")
    }
    val cycle = cyclePhrase.matchEntire(arrived.replace(rest) { it.groupValues[1] + "来了" })
    if (cycle != null) {
        val (_, event, note) = cycle.groupValues
        // A standalone "大姨妈来了" is enough. Longer descriptions require an explicit recording verb.
        if (verb == null && (note.isNotEmpty() || event == "感受")) return null
        return CycleVoice(if (token == null) today else day, event in setOf("结束", "走了", "完了"), note)
    }
    if (verb == null && !assignment) return null
    if ("放在" in rest || "收在" in rest || "生日礼物" in rest || "生日蛋糕" in rest) return null
    val title = rest.replace(assignVerb, "").removePrefix("是").removeSuffix("是")
        .removeSuffix("在").removeSuffix("为").removePrefix("纪念日").removePrefix("叫")
    val kind = when {
        "生日" in rest -> DateKind.BIRTHDAY
        "在一起" in rest || "恋爱纪念日" in rest -> DateKind.COUPLE
        "纪念日" in rest -> DateKind.ANNIVERSARY
        else -> return null
    }
    return AnniversaryVoice(day, kind, title.take(40))
}

private fun spokenDay(token: MatchResult, today: LocalDate): LocalDate? {
    when (token.value) {
        "前天" -> return today.minusDays(2)
        "昨天", "昨晚" -> return today.minusDays(1)
        "今天", "今早", "今晚" -> return today
        "明天" -> return today.plusDays(1)
        "后天" -> return today.plusDays(2)
    }
    val (_, y, m, d) = token.groupValues
    val year = when (y) {
        "", "今" -> today.year
        "去" -> today.year - 1
        "前" -> today.year - 2
        "明" -> today.year + 1
        else -> spokenNumber(y) ?: return null
    }
    if (year !in 1900..2100) return null
    val month = spokenNumber(m) ?: return null
    val day = spokenNumber(d) ?: return null
    return try {
        LocalDate.of(year, month, day)
    } catch (_: DateTimeException) {
        null // Prompt for an explicit selection instead of silently rolling an invalid date forward.
    }
}

/** Chinese or Arabic calendar and clock fields, including digit-by-digit years. */
internal fun spokenNumber(raw: String): Int? {
    val digits = raw.replace('〇', '零').replace('两', '二').map {
        val n = "零一二三四五六七八九".indexOf(it)
        if (n < 0) it else '0' + n
    }.joinToString("")
    val parts = digits.split("十")
    if (parts.size == 1) return digits.toIntOrNull()
    if (parts.size != 2 || parts.any { it.length > 1 }) return null
    val tens = parts[0].ifEmpty { "1" }.toIntOrNull() ?: return null
    val ones = parts[1].ifEmpty { "0" }.toIntOrNull() ?: return null
    return (tens * 10 + ones).takeIf { tens > 0 }
}
