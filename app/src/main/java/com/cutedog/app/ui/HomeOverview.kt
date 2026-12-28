package com.cutedog.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cutedog.app.data.Reminder
import com.cutedog.app.life.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZonedDateTime

/** Per-tile text and optional high-priority detail. Nothing leaves the foreground UI. */
internal data class HomeHint(val label: String, val detail: String? = null, val urgent: Boolean = false)

internal data class Overview(
    val hints: Map<LifeSection, HomeHint> = emptyMap(),
    val dates: List<DateMark> = emptyList(),
    val trip: TripPlan? = null,
    val stops: List<TripStop> = emptyList()
)

internal fun nearestReminders(reminders: List<Reminder>, now: Long): List<Reminder> =
    reminders.asSequence().filterNot { it.completed }
        .sortedWith(compareBy<Reminder> { kotlin.math.abs(it.dueAt - now) }
            .thenByDescending { it.priority }.thenBy { it.dueAt }.thenBy { it.id })
        .take(5).toList().sortedBy { it.dueAt }

internal fun upcomingMarks(marks: List<DateMark>, today: LocalDate): List<DateMark> {
    val through = today.plusMonths(1)
    return marks.filter { it.next(today) in today..through }.sortedBy { it.next(today) }
}

internal fun memoHint(pending: List<Reminder>, now: ZonedDateTime): HomeHint {
    val millis = now.toInstant().toEpochMilli()
    val past = pending.count { it.dueAt < millis }
    val today = pending.count { it.dueAt.memoDate(now.zone) == now.toLocalDate() }
    return when {
        past > 0 -> HomeHint("$past 件已逾期", urgent = true)
        today > 0 -> HomeHint("今天 $today 件", urgent = true)
        pending.isNotEmpty() -> HomeHint("${pending.size} 件待办")
        else -> HomeHint("暂无待办")
    }
}

internal fun anniversaryHint(marks: List<DateMark>, now: ZonedDateTime): HomeHint {
    val today = now.toLocalDate()
    val mark = marks.minByOrNull { it.next(today) } ?: return HomeHint("记个日子")
    val days = mark.countdown(today)
    val sameDay = marks.count { it.next(today) == mark.next(today) }
    val label = when (days) {
        0L -> "就是今天"
        1L -> "就在明天"
        else -> "还有 $days 天"
    }
    val title = mark.title.ifBlank { mark.kind.label } + if (sameDay > 1) " 等 $sameDay 个日子" else ""
    return HomeHint(label, title.takeIf { mark.next(today) <= today.plusMonths(1) }, days <= 1)
}

internal fun packingHint(group: ChoiceGroup?): HomeHint {
    if (group == null || group.items.isEmpty()) return HomeHint("出门前核对")
    val left = group.items.size - group.packed.size
    return when {
        left == 0 -> HomeHint("已全部备齐")
        group.packed.isEmpty() -> HomeHint("共 $left 样")
        else -> HomeHint("还差 $left 样", "${group.name}清单", true)
    }
}

internal fun travelHint(stops: List<TripStop>, now: ZonedDateTime): HomeHint {
    val today = now.toLocalDate()
    val next = stops.homeStop(now)
        ?: return HomeHint(if (stops.isEmpty()) "规划下一程" else "下一程待安排")
    val current = next.inProgress(now)
    val date = when (next.date) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        else -> "${next.date.monthValue}月${next.date.dayOfMonth}日"
    }
    val label = if (current) "进行中" else "$date ${next.start?.format(TripStop.clockFormat) ?: "时间待定"}"
    val route = if (next.transport.isBlank()) "" else " · ${next.transport}"
    return HomeHint("$label  ·  ${next.place}$route", urgent = current || next.date == today)
}

// An unreadable record in one tool must never suppress reminders from the other tools.
private fun readOverview(context: Context, now: ZonedDateTime): Overview {
    val choices = context.getSharedPreferences("daily_choices", Context.MODE_PRIVATE)
    val dates = DateBook(context)
    var marks = emptyList<DateMark>()
    var selected: TripPlan? = null
    var stops = emptyList<TripStop>()
    val hints = buildMap<LifeSection, HomeHint> {
        fun read(section: LifeSection, hint: () -> HomeHint) {
            put(section, try { hint() } catch (_: Exception) { HomeHint("打开查看") })
        }
        read(LifeSection.CYCLE) {
            val active = dates.gentleReminder && dates.cycles.any { it.end == null && it.includes(now.toLocalDate()) }
            HomeHint(if (active) "照顾好自己" else "私密记录", urgent = active)
        }
        read(LifeSection.ANNIVERSARY) {
            val all = dates.marks
            marks = upcomingMarks(all, now.toLocalDate())
            anniversaryHint(all, now)
        }
        read(LifeSection.ITEMS) {
            val count = ItemStore.get(context).count()
            HomeHint(if (count == 0L) "记下位置" else "已记 $count 件")
        }
        read(LifeSection.CHECKLIST) {
            // Starter lists are examples until the user picks or changes one.
            packingHint(choices.getString("bags", null)?.let { ChoiceBook.decode(it).current })
        }
        read(LifeSection.FOOD) {
            val slot = mealAt(now.hour)
            val menu = loadMenu(choices.getString("menus", null), slot).groups.first { it.name == slot }
            HomeHint(if (menu.items.isEmpty()) "添加$slot" else "$slot ${menu.items.size} 选 1")
        }
        read(LifeSection.TRIP) {
            val store = TripStore.get(context)
            val plan = store.plans().nearestPlan(now.toLocalDate())
            selected = plan
            stops = if (plan == null) emptyList() else store.list().filter { it.trip == plan.name }
                .sortedWith(compareBy<TripStop> { it.date }.thenBy { it.start ?: java.time.LocalTime.MAX }.thenBy { it.id })
            travelHint(stops, now)
        }
    }
    return Overview(hints, marks, selected, stops)
}

@Composable
internal fun homeOverview(now: ZonedDateTime, revision: Int): Overview {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var change by remember { mutableIntStateOf(0) }
    DisposableEffect(app) {
        val choices = app.getSharedPreferences("daily_choices", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> change++ }
        val dates = app.getSharedPreferences("private_dates", Context.MODE_PRIVATE)
        choices.registerOnSharedPreferenceChangeListener(listener)
        dates.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            choices.unregisterOnSharedPreferenceChangeListener(listener)
            dates.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    val hints by produceState(Overview(), now, revision, change) {
        // The host increments revision on every resume. Do not poll storage in the background.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            value = withContext(Dispatchers.IO) { readOverview(app, now) }
        }
    }
    return hints
}
