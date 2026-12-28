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
    val trip: String = ""
) : VoiceAction {
    override val page = "trip"
}

internal data class TripQuery(val day: LocalDate? = null) : VoiceAction {
    override val page = "trip"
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
    val photos: List<String> = emptyList()
) : Serializable {
    fun validated(): TripStop {
        val row = copy(trip = trip.trim(), place = place.trim(), transport = transport.trim(), notes = notes.trim(),
            start = start?.truncatedTo(ChronoUnit.MINUTES), end = end?.truncatedTo(ChronoUnit.MINUTES))
        require(row.id >= 0 && row.trip.length in 1..40 && row.place.length in 1..120)
        require(row.transport.length <= 100 && row.notes.length <= 2_000)
        require(row.end == null || (row.start != null && row.start != row.end))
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
        val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    }
}

internal fun TripDraft.asStop(tripName: String, day: LocalDate) = TripStop(
    trip = trip.ifBlank { tripName }, date = date ?: day, place = place,
    start = start, end = end, transport = transport, notes = notes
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
