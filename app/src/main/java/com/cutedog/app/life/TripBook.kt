package com.cutedog.app.life

import java.io.Serializable
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal const val TRIP_PHOTO_COLUMNS = 3

/** A spoken plan is a proposal. Opening one never mutates the itinerary. */
internal data class TripDraft(
    val place: String,
    val date: LocalDate? = null,
    val start: LocalTime? = null,
    val end: LocalTime? = null,
    val transport: String = "",
    val notes: String = "",
    val trip: String = "",
    val category: TripKind? = null
) : VoiceAction {
    override val page = "trip"
}

internal data class TripPlanDraft(
    val name: String, val start: LocalDate? = null, val end: LocalDate? = null
) : VoiceAction {
    override val page = "trip"
}

/** An explicitly named stop must never silently fall back to the nearest plan. */
internal fun TripDraft.missingTarget(selected: String, names: List<String>): Boolean =
    trip.isNotBlank() && selected.trim() !in names

internal data class TripQuery(val day: LocalDate? = null) : VoiceAction {
    override val page = "trip"
}

internal data class TripPlan(val name: String, val start: LocalDate, val end: LocalDate) : Serializable {
    init { require(name.isNotBlank() && name.length <= 40 && start <= end) }
    val dayCount get() = (end.toEpochDay() - start.toEpochDay() + 1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    fun dayIndex(date: LocalDate) = (date.toEpochDay() - start.toEpochDay()).coerceIn(0L, dayCount - 1L).toInt()
}

internal fun List<TripPlan>.nearestPlan(today: LocalDate): TripPlan? =
    filter { today in it.start..it.end }.maxByOrNull { it.start }
        ?: filter { it.start > today }.minByOrNull { it.start }
        ?: maxByOrNull { it.end }

internal enum class TripKind(val label: String) {
    VISIT("游玩"), FOOD("早午晚饭"), TRANSIT("通勤"), STAY("住宿");

    companion object {
        // Only used for older entries or a new voice proposal. A saved choice always wins.
        fun suggest(place: String) = when {
            listOf("住宿", "民宿", "酒店", "旅馆", "宾馆", "青旅", "客栈", "入住", "退房").any(place::contains) -> STAY
            listOf("早餐", "午餐", "晚餐", "早饭", "午饭", "晚饭", "夜宵", "餐厅", "面馆", "咖啡", "火锅", "沙茶面", "饭店", "小吃").any(place::contains) -> FOOD
            listOf("航班", "坐车", "火车站", "机场", "动车", "高铁", "转车", "地铁站", "航站楼", "通勤").any(place::contains) -> TRANSIT
            else -> VISIT
        }
    }
}

internal data class TripStop(
    val id: Long = 0,
    val trip: String,
    val date: LocalDate,
    val place: String,
    val start: LocalTime? = null,
    val end: LocalTime? = null,
    val transport: String = "",
    val notes: String = "",
    val photos: List<String> = emptyList(),
    val category: TripKind = TripKind.suggest(place),
    val subplaces: List<String> = emptyList()
) : Serializable {
    fun validated(): TripStop {
        val row = copy(trip = trip.trim(), place = place.trim(), transport = transport.trim(), notes = notes.trim(),
            subplaces = subplaces.map { it.trim() }.filter { it.isNotEmpty() },
            start = start?.truncatedTo(ChronoUnit.MINUTES), end = end?.truncatedTo(ChronoUnit.MINUTES))
        require(row.id >= 0 && row.trip.length in 1..40 && row.place.length in 1..120)
        require(row.transport.length <= 100 && row.notes.length <= 2_000)
        require(row.end == null || (row.start != null && row.start != row.end))
        require(row.subplaces.size <= MAX_SUBPLACES && row.subplaces.all { it.length <= 120 })
        require(row.category == TripKind.VISIT || row.subplaces.isEmpty())
        require(photos.size <= MAX_PHOTOS && photos.distinct().size == photos.size)
        return row
    }

    val crossesMidnight get() = start != null && end != null && end < start
    val timeText: String get() = buildString {
        append(start?.format(clockFormat) ?: "时间待定")
        if (end != null) {
            append(" – ")
            if (crossesMidnight) append("次日 ")
            append(end.format(clockFormat))
        }
    }

    companion object {
        const val MAX_PHOTOS = 12
        const val MAX_SUBPLACES = 50
        val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    }
}

internal fun TripDraft.asStop(tripName: String, day: LocalDate) = TripStop(
    trip = trip.ifBlank { tripName }, date = date ?: day, place = place,
    start = start, end = end, transport = transport, notes = notes,
    category = category ?: TripKind.suggest(place)
)

/** Prefer today's route, then the next trip, then the most recent past trip. */
internal fun List<TripStop>.nearestTo(day: LocalDate): TripStop? =
    firstOrNull { !it.date.isBefore(day) } ?: lastOrNull()

internal fun TripStop.inProgress(now: ZonedDateTime): Boolean {
    if (start == null || end == null) return false
    val time = now.toLocalDateTime()
    return date.atTime(start) <= time && date.plusDays(if (crossesMidnight) 1L else 0L).atTime(end) > time
}

/** Rows returned by TripStore are chronological, with undated times last on each day. */
internal fun List<TripStop>.homeStop(now: ZonedDateTime): TripStop? =
    firstOrNull { it.inProgress(now) } ?: firstOrNull {
        it.date > now.toLocalDate() || it.date == now.toLocalDate() &&
            (it.start == null || it.start >= now.toLocalTime().withSecond(0).withNano(0))
    }
