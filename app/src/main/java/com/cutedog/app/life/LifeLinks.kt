package com.cutedog.app.life

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shared by the travel page and the voice parser. Checklist names have a 12-character limit. */
internal fun tripListName(name: String): String {
    val text = name.trim()
    if (text.length <= 12) return text
    val prefix = text.take(7).trimEnd { it.isHighSurrogate() }
    val suffix = (text.hashCode() and 0xffff).toString(16).padStart(4, '0')
    return "$prefix·$suffix"
}

/** Build a suggestion only; the user decides which rows to add to the named checklist. */
internal fun TripPlan.packingIdeasFor(stops: List<TripStop>): List<String> = buildList {
    val route = stops.filter { it.trip == name && it.date in start..end }
    val itinerary = route.joinToString(" ") { it.place + " " + it.transport + " " + it.subplaces.joinToString(" ") }
    addAll(listOf("身份证", "手机", "充电宝", "数据线", "纸巾", "雨伞"))
    if (dayCount > 1 || route.any { it.category == TripKind.STAY }) {
        addAll(listOf("充电器", "洗漱包", "换洗衣物", "睡衣", "收纳袋"))
    }
    if (dayCount >= 4) addAll(listOf("备用鞋袜", "洗衣袋"))
    if (listOf("自驾", "租车", "开车").any(itinerary::contains)) add("驾驶证")
    if (listOf("海边", "沙滩", "海滩", "游泳", "温泉").any(itinerary::contains))
        addAll(listOf("泳衣", "拖鞋", "防水袋"))
    if (listOf("徒步", "登山", "爬山", "骑行").any(itinerary::contains))
        addAll(listOf("水杯", "运动鞋", "防晒霜"))
    if (listOf("航班", "高铁", "飞机", "机场", "火车").any(itinerary::contains))
        addAll(listOf("耳机", "眼罩"))
}

private val stationClock = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)

internal fun TripStop.reminderDraft(now: ZonedDateTime): MemoVoice {
    val event = start?.let { date.atTime(it).atZone(now.zone) }
    // An unscheduled or overdue stop needs an explicit time. Never silently move it to tomorrow.
    val alarm = event?.let {
        sequenceOf(30L, 10L, 0L).map(it::minusMinutes).firstOrNull { time -> time > now }
    }
    val whenText = event?.format(stationClock) ?: "${date.monthValue}月${date.dayOfMonth}日"
    return MemoVoice("「$trip」$whenText · $place", alarm?.toInstant()?.toEpochMilli(),
        event?.toInstant()?.toEpochMilli(), linked = true)
}

internal fun DateMark.reminderDraft(now: ZonedDateTime): MemoVoice {
    val day = next(now.toLocalDate())
    val due = sequenceOf(3L, 1L, 0L).map {
        day.minusDays(it).atTime(9, 0).atZone(now.zone)
    }.firstOrNull { it > now } ?: now.withSecond(0).withNano(0).plusMinutes(15).takeIf { it.toLocalDate() <= day }
    val event = "${day.monthValue}月${day.dayOfMonth}日"
    return MemoVoice("为${event}的「$title」做准备", due?.toInstant()?.toEpochMilli(), linked = true)
}

/** Keep dates, symptoms and the reason for this reminder out of the public title and details. */
internal fun careReminderDraft(now: ZonedDateTime): MemoVoice {
    val tonight = now.toLocalDate().atTime(20, 0).atZone(now.zone)
    val due = if (tonight > now) tonight else now.toLocalDate().plusDays(1).atTime(9, 0).atZone(now.zone)
    return MemoVoice("今天记得照顾好自己", due.toInstant().toEpochMilli(), linked = true)
}

internal fun mealStop(dish: String, meal: String, plan: TripPlan?, today: LocalDate): TripStop = TripStop(
    trip = plan?.name.orEmpty(),
    date = if (plan == null) today else today.coerceIn(plan.start, plan.end),
    place = dish,
    category = TripKind.FOOD,
    start = when (meal) {
        "早餐" -> LocalTime.of(8, 0)
        "夜宵" -> LocalTime.of(21, 0)
        else -> LocalTime.NOON
    }
)
