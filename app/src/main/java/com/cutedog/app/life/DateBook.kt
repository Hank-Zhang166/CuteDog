package com.cutedog.app.life

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit.DAYS
import java.util.UUID

internal data class CycleRecord(
    val start: LocalDate, val end: LocalDate? = null, val feeling: String = "",
    val id: String = UUID.randomUUID().toString()
) {
    fun includes(day: LocalDate) = day >= start && (end == null || day <= end)
    fun days(today: LocalDate) = DAYS.between(start, end ?: today) + 1

    fun error(today: LocalDate, others: List<CycleRecord>): String? = when {
        start > today || (end != null && end > today) -> "只能记录今天或更早的日期"
        end != null && end < start -> "结束日期应在开始日期当天或之后"
        others.any { it.id != id && (it.includes(start) || includes(it.start)) } -> "和已有记录重叠了，请调整日期"
        else -> null
    }
}

internal enum class DateKind(val label: String) {
    COUPLE("在一起"), BIRTHDAY("生日"), ANNIVERSARY("纪念日")
}

internal data class DateMark(
    val date: LocalDate, val kind: DateKind = DateKind.COUPLE, val title: String = "",
    val letter: String = "", val remind: Boolean = false, val id: String = UUID.randomUUID().toString()
) {
    // Recompute from the original date so a leap birthday returns to Feb 29 in leap years.
    fun next(today: LocalDate): LocalDate {
        if (date >= today) return date
        val thisYear = date.withYear(today.year)
        return if (thisYear >= today) thisYear else date.withYear(today.year + 1)
    }

    fun countdown(today: LocalDate) = DAYS.between(today, next(today))
    fun togetherDays(today: LocalDate) = DAYS.between(date, today) + 1
}

internal data class DatePlan(val cycle: Boolean, val anniversary: Boolean, val quiet: Boolean, val next: LocalDate?)

internal fun datePlan(now: LocalDateTime, cycles: List<CycleRecord>, marks: List<DateMark>): DatePlan {
    val today = now.toLocalDate()
    val active = cycles.any { it.end == null && it.includes(today) }
    val dates = marks.filter { it.remind }
    val first = if (now.hour < 9) today else today.plusDays(1)
    return DatePlan(active, dates.any { it.next(today) == today }, now.hour !in 9..20,
        if (active) first else dates.minOfOrNull { it.next(first) })
}

/** Separate from the memo repository, exports and conversational context. */
internal class DateBook(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("private_dates", Context.MODE_PRIVATE)

    private fun <T> read(key: String, parse: (JSONObject) -> T): List<T> {
        val rows = JSONArray(prefs.getString(key, "[]"))
        return List(rows.length()) { parse(rows.getJSONObject(it)) }
    }

    var cycles: List<CycleRecord>
        get() = read("cycles") {
            CycleRecord(LocalDate.parse(it.getString("start")),
                it.optString("end").takeIf(String::isNotEmpty)?.let(LocalDate::parse),
                it.optString("feeling"), it.getString("id"))
        }.sortedByDescending { it.start }
        set(value) {
            val data = JSONArray(value.map {
                JSONObject().put("id", it.id).put("start", it.start.toString())
                    .put("end", it.end?.toString().orEmpty()).put("feeling", it.feeling)
            })
            prefs.edit().putString("cycles", data.toString()).apply()
            DateReminders.schedule(app)
        }

    var marks: List<DateMark>
        get() = read("marks") {
            DateMark(LocalDate.parse(it.getString("date")), DateKind.valueOf(it.getString("kind")),
                it.getString("title"), it.optString("letter"), it.optBoolean("remind"), it.getString("id"))
        }
        set(value) {
            val data = JSONArray(value.map {
                JSONObject().put("id", it.id).put("date", it.date.toString()).put("kind", it.kind.name)
                    .put("title", it.title).put("letter", it.letter).put("remind", it.remind)
            })
            prefs.edit().putString("marks", data.toString()).apply()
            DateReminders.schedule(app)
        }

    var gentleReminder: Boolean
        get() = prefs.getBoolean("gentle", false)
        set(value) {
            prefs.edit().putBoolean("gentle", value).apply()
            DateReminders.schedule(app)
        }

    fun lastSent(key: String): String? = prefs.getString("last_$key", null)
    fun markSent(key: String, today: LocalDate) {
        prefs.edit().putString("last_$key", today.toString()).apply()
    }
}
