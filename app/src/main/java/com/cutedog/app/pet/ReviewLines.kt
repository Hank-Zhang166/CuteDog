package com.cutedog.app.pet

import com.cutedog.app.life.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What is shown here must be exactly what the user is about to save. */
internal data class ReviewLine(val title: String, val main: String, val detail: String)

private val alarmStamp = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
private fun LocalDate.stamp() = if (year == LocalDate.now().year) shortDay() else "${year}年${shortDay()}"

internal fun VoiceAction.line(): ReviewLine = when (this) {
    is MemoVoice -> ReviewLine("备忘录", title.ifBlank { "待补充事项" },
        dueAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(alarmStamp) + " 提醒" }
            ?: "请补充提醒时间")
    is CycleVoice -> ReviewLine("经期记录", if (ending) "记录结束" else "记录开始",
        listOfNotNull(day?.stamp() ?: "日期待确认", feeling.ifBlank { null }).joinToString(" · "))
    is AnniversaryVoice -> ReviewLine("纪念日", title.ifBlank { kind.label },
        listOf(kind.label, day?.stamp() ?: "请补充日期").joinToString(" · "))
    is ItemVoice -> ReviewLine("物品位置", name, place.orEmpty())
    is ChoiceVoice -> ReviewLine(if (page == "food") "添加美食" else op.title,
        items.ifBlank { group }, if (page == "food") "菜单 · $group" else "出门清单 · $group")
    is TripPlanDraft -> ReviewLine("新建旅行", name.ifBlank { "请补充旅行名称" },
        "${start?.stamp() ?: "出发日待定"} — ${end?.stamp() ?: "结束日待定"}")
    is TripDraft -> ReviewLine("旅行节点", place.ifBlank { "请补充地点" },
        listOfNotNull(
            listOfNotNull(trip.ifBlank { "我的旅行" }, (category ?: TripKind.suggest(place)).label).joinToString(" · "),
            listOfNotNull(date?.stamp(), start?.toString()?.let { it + (end?.let { t -> "–$t" } ?: "") })
                .joinToString(" ").ifBlank { null },
            transport.ifBlank { null }, notes.ifBlank { null }
        ).joinToString("\n"))
    else -> error("Not a writable command")
}

internal fun List<VoiceAction>.reviewTitle(): String {
    val one = singleOrNull() ?: return "一起确认 · ${size} 条"
    return when (one) {
        is MemoVoice -> "确认语音备忘录"
        is TripDraft -> "确认语音行程"
        is TripPlanDraft -> "确认语音旅行"
        is ChoiceVoice -> one.line().title
        else -> "确认" + one.line().title
    }
}

internal fun List<VoiceAction>.reviewHint(): String = when {
    any { it is MemoVoice && it.dueAt == null } -> "按住补充时间，如「改成明早九点」"
    size > 1 -> "可以说「第二条改成明早九点」或「删掉第二条」"
    firstOrNull() is MemoVoice -> "可以说「改成下午四点半」或「提前半小时」"
    else -> "按住说修改内容，也可以说「确认保存」"
}
