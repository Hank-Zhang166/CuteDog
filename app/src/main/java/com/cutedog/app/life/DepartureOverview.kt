package com.cutedog.app.life

import android.content.Context
import java.time.LocalDate
import java.time.ZonedDateTime

internal val departureQuestion = Regex(
    """(?:看看|查一下|帮我看看|帮我检查一下)?(今天|明天|后天)?(?:我|我们)?(今天|明天|后天)?(?:要|准备)?""" +
        """(?:出发|出门|出去玩|去旅行|旅行|去旅游|出行)(?:前|了)?(?:还有什么没准备好|还有什么没带|还缺什么|需要带什么|要带什么|准备好了吗|有什么没带|还有什么要准备的)(?:啊|呀|呢|嘛)?"""
)

/** Locations enrich only the local answer. They must never become narration. */
internal fun LocalAnswer.withLocations(bag: ChoiceGroup?, spots: List<ItemSpot>): LocalAnswer {
    if (bag == null) return this
    val byName = spots.groupBy { it.name.trim() }
    val clues = (bag.items - bag.packed).mapNotNull { item ->
        byName[item.trim()]?.singleOrNull()?.let { "${it.name}在${it.place}" }
    }.take(5)
    return if (clues.isEmpty()) this else copy(text = text + "\n" + clues.joinToString("，") + "。")
}

internal fun departureOverview(context: Context, now: ZonedDateTime, requested: LocalDate?): LocalAnswer {
    val store = TripStore.get(context)
    val data = context.getSharedPreferences("daily_choices", 0).getString("bags", null)
    val book = data?.let { ChoiceBook.decode(it) }
    val day = requested ?: now.toLocalDate()
    val plans = store.plans().filter { it.end >= day && (requested == null || it.start <= day) }
    val plan = plans.nearestPlan(day)
    val bag = if (plan != null) book?.groups?.find { it.name == tripListName(plan.name) } else book?.current
    val next = if (plan == null) null else store.list().filter { it.trip == plan.name && it.date >= day &&
        (requested == null || it.date == day) }.nextScheduledStop(now)
    val heading = listOfNotNull(plan?.name, next?.let { "${it.date.shortDay()} ${it.timeText} · ${it.place}" })
        .joinToString("  ")
    val result = if (bag != null && book != null) {
        LocalQuestion(QuestionKind.PACKING, keyword = bag.name).answerPacking(book)
            .withLocations(bag, ItemStore.get(context).list())
    } else LocalAnswer(
        if (plan != null) "这趟旅行还没有行李清单，可以从旅行计划里生成。" else "还没有保存出门清单哦。",
        "还没找到对应的清单呢。"
    )
    return if (heading.isBlank()) result else result.copy(text = heading + "\n" + result.text)
}
