package com.cutedog.app.life

import android.content.Context
import com.cutedog.app.data.Reminder
import com.cutedog.app.data.ReminderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal enum class QuestionKind(val page: String) {
    TASKS("memo"), PACKING("checklist"), COUPLE("anniversary"), COUNTDOWN("anniversary"), CYCLE("cycle"), DEPARTURE("trip")
}

internal data class LocalQuestion(
    val kind: QuestionKind, val day: LocalDate? = null, val keyword: String = ""
) : VoiceAction {
    override val page = kind.page
}

private val tasks = Regex(
    "(?:查看|看看|查一下|查查)?(?:我(?:的)?)?($DAY)?(?:我的?|的)?(?:还?有(?:什么|啥|哪些|多少|几条|没有)?|哪些|什么)?" +
        "(?:待办(?:事项)?|提醒|备忘录|事情要做|事要做)(?:还有哪些|有什么|有哪些|有几条|还有几条|还有什么|没完成|吗|呢|呀)?"
)
private val packing = Regex(
    "(?:看看|查一下|查查)?(?:我的)?(.{0,12}?)的?清单(?:里|上)?(?:我)?(?:还差什么|差什么|还缺什么|都带齐了吗|" +
        "(?:还有|有)?(?:哪些|什么|啥|多少|几样|几件)?(?:东西)?没(?:带齐?|装好?|勾选|准备好?)|准备好了吗|还剩什么)(?:呢|呀|啊|吗)?"
)
private val couple = Regex("(?:我[们俩]|咱[们俩])?(?:已经)?(?:在一起|恋爱)(?:已经|一共|有|了)?(?:多少天|几天|多久)了?[呢呀啊嘛]?")
private val countdown = Regex("(?:离|距离|还有多久到)?(.{0,24}?)(生日|纪念日)(?:还有|还差|还剩)?(?:多少天|几天|多久|是哪天|是几月几号)[呢呀啊]?")
private val lastCycle = Regex("(?:我(?:的)?)?(?:上次|上一次|最近一次|这次)?(?:经期|例假|月经|大姨妈)(?:是)?(?:从)?(?:什么时候|哪天|几号)(?:开始|来|来的|开始的)?[呢呀啊]?")

internal fun parseLocalQuestion(text: String, today: LocalDate): LocalQuestion? {
    if (text.length > 100) return null
    departureQuestion.matchEntire(text)?.let {
        val day = it.groupValues[1].ifEmpty { it.groupValues[2] }
        return LocalQuestion(QuestionKind.DEPARTURE, if (day.isEmpty()) null else resolveDay(day, today))
    }
    if (couple.matches(text)) return LocalQuestion(QuestionKind.COUPLE)
    if (lastCycle.matches(text)) return LocalQuestion(QuestionKind.CYCLE)
    countdown.matchEntire(text)?.let {
        return LocalQuestion(QuestionKind.COUNTDOWN, keyword = it.groupValues[1].removeSuffix("的") + it.groupValues[2])
    }
    packing.matchEntire(text)?.let {
        return LocalQuestion(QuestionKind.PACKING, keyword = it.groupValues[1])
    }
    tasks.matchEntire(text)?.let {
        val day = it.groupValues[1]
        return LocalQuestion(QuestionKind.TASKS, if (day.isEmpty()) null else resolveDay(day, today) ?: return null)
    }
    return null
}

/** Never synthesize the screen text implicitly. Only a short, allow-listed summary may be opted into. */
internal data class LocalAnswer(
    val text: String,
    val speech: String,
    private val summary: String? = null,
    val saved: Boolean = true,
    val dish: String? = null
) {
    fun narration(readDaily: Boolean): String = if (readDaily && summary != null) summary else speech
}

internal fun LocalTime.spokenClock() = if (minute == 0) "${hour}点" else "${hour}点${minute}分"
internal fun String.speechLabel() = lineSequence().first().trim().take(32).trimEnd { it.isHighSurrogate() }

internal fun mealAt(hour: Int) = when (hour) {
    in 5..10 -> "早餐"
    in 11..20 -> "正餐"
    else -> "夜宵"
}

internal fun ChoiceVoice.drawMeal(book: ChoiceBook, slot: String): Pair<LocalAnswer, ChoiceBook?> {
    require(op == ChoiceOp.DRAW && page == "food")
    val name = target(book, slot)
    val group = book.groups.find { it.name == name }
    if (group == null || group.items.isEmpty()) {
        val hint = "${name}还没有启用的菜，先去「今天吃什么」挑几道吧！"
        return LocalAnswer(hint, hint) to null
    }
    val result = group.draw()
    val line = "我帮你在候选菜单里抽了一签，今天吃${result.draws.last()}！"
    return LocalAnswer(line, line, dish = result.draws.last()) to book.copy(selected = name).update(result)
}

internal fun LocalQuestion.answerPacking(book: ChoiceBook): LocalAnswer {
    val hint = "我帮你核对过清单啦，看看屏幕上的勾选情况吧。"
    val name = ChoiceVoice(ChoiceOp.OPEN, keyword).target(book, "")
    val bag = book.groups.find { it.name == name }
        ?: return LocalAnswer("这张清单还没建好呢。", hint, "没找到这张清单呢。")
    if (bag.items.isEmpty()) return LocalAnswer("${name}清单还是空的，先加几样东西吧。", hint, "这张清单还是空的哦。")
    val pending = bag.items - bag.packed
    if (pending.isEmpty()) return LocalAnswer("${name}清单里的 ${bag.items.size} 样东西都勾好啦！",
        hint, "清单里的${bag.items.size}样东西都勾好啦！")
    return LocalAnswer("${name}清单还有 ${pending.size} 样没勾。${pending.take(8).joinToString("、")}${if (pending.size > 8) "等" else ""}。",
        hint, "清单里一共${bag.items.size}样东西，还有${pending.size}样没勾哦。")
}

internal fun LocalQuestion.answerDates(marks: List<DateMark>, today: LocalDate): String {
    if (kind == QuestionKind.COUPLE) {
        val first = marks.filter { it.kind == DateKind.COUPLE && !it.date.isAfter(today) }.minByOrNull { it.date }
            ?: return "我还找不到在一起的日子，先去纪念日记一下吧。"
        return "今天是你们在一起的第 ${first.togetherDays(today)} 天啦！"
    }
    val label = if (keyword.endsWith("生日")) "生日" else "纪念日"
    val who = keyword.removeSuffix(label)
    val date = marks.filter {
        (label == "生日") == (it.kind == DateKind.BIRTHDAY) && who in it.title
    }.minByOrNull { it.next(today) } ?: return "还没有找到这个日子，去纪念日里看看吧。"
    val title = date.title.speechLabel().ifBlank { date.kind.label }
    val days = date.countdown(today)
    return if (days == 0L) "就是今天，$title！" else "$title 在 ${date.next(today).shortDay()}，还有 $days 天。"
}

internal fun LocalQuestion.answerTasks(rows: List<Reminder>, now: ZonedDateTime): LocalAnswer {
    val hint = "备忘录我翻过啦，结果放在陪伴里了。"
    val pending = rows.filter {
        !it.completed && (day == null || Instant.ofEpochMilli(it.dueAt).atZone(now.zone).toLocalDate() == day)
    }
    val label = day?.shortDay() ?: "目前"
    if (pending.isEmpty()) return LocalAnswer("${label}没有未完成的待办啦！", hint, "${label}没有待办要忙啦！")
    val format = DateTimeFormatter.ofPattern(if (day == null) "M月d日 HH:mm" else "HH:mm")
    val text = "${label}还有 ${pending.size} 条待办。\n" + pending.take(5).joinToString("\n") {
        "${Instant.ofEpochMilli(it.dueAt).atZone(now.zone).format(format)}  ${it.title.take(120)}"
    } + if (pending.size > 5) "\n剩下的在备忘录里哦。" else ""
    val first = pending.first()
    val at = Instant.ofEpochMilli(first.dueAt).atZone(now.zone)
    val stamp = if (day == null) at.toLocalDate().shortDay() else ""
    return LocalAnswer(text, hint, "${label}还有${pending.size}条待办。第一条，$stamp${at.toLocalTime().spokenClock()}，${first.title.speechLabel()}。")
}

internal fun cycleResult(recent: CycleRecord?) = LocalAnswer(
    if (recent == null) "还没有开始日期的记录哦。"
    else "最近记录的开始日期是 ${recent.start.year}年${recent.start.shortDay()}。",
    "悄悄写在陪伴里啦，今天也要照顾好自己哦。"
)

internal fun ItemVoice.itemResult(match: ItemSpot?) = LocalAnswer(
    if (match == null) "没找到「$name」的位置，再换个名字试试吧。" else "找到啦！${match.name}在${match.place}。",
    "我翻过收纳记录啦，结果在屏幕上哦。"
)

private val itemQuestion = Regex("放|收|藏|我的|找找|找一下|护照|钥匙|证件|身份证|银行卡|耳机|充电器|眼镜|手机|钱包|雨伞")

internal fun VoiceAction.isQuestion() = this is LocalQuestion || this is TripQuery ||
    (this is ItemVoice && place == null) || (this is ChoiceVoice && op == ChoiceOp.DRAW)

internal fun VoiceAction.answer(context: Context, input: String, now: ZonedDateTime): LocalAnswer? {
    val today = now.toLocalDate()
    return when (this) {
        is TripQuery -> answer(TripStore.get(context).list(), now)
        is ItemVoice -> {
            val rows = ItemSpot.search(ItemStore.get(context).list(), name)
            // Bare “X 在哪里” could be geography. Do not hijack unknown place names.
            if (rows.isEmpty() && !itemQuestion.containsMatchIn(input)) return null
            val match = rows.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: rows.firstOrNull()
            itemResult(match)
        }
        is LocalQuestion -> when (kind) {
            QuestionKind.DEPARTURE -> departureOverview(context, now, day)
            QuestionKind.PACKING -> {
                val saved = context.getSharedPreferences("daily_choices", Context.MODE_PRIVATE).getString("bags", null)
                val book = saved?.let { ChoiceBook.decode(it) } ?: packingIdeas
                val name = ChoiceVoice(ChoiceOp.OPEN, keyword).target(book, "")
                answerPacking(book).withLocations(book.groups.find { it.name == name }, ItemStore.get(context).list())
            }
            QuestionKind.TASKS -> answerTasks(ReminderRepository(context).list(), now)
            QuestionKind.COUPLE, QuestionKind.COUNTDOWN -> {
                val result = answerDates(DateBook(context).marks, today)
                LocalAnswer(result, "纪念日我帮你查过啦，看看陪伴里的消息吧。", result)
            }
            QuestionKind.CYCLE -> cycleResult(DateBook(context).cycles.firstOrNull())
        }
        else -> error("Only local lookups have a stored answer")
    }
}

/** Recheck the menu between loading and committing. All UI saves run on the main thread. */
internal suspend fun ChoiceVoice.drawOnce(context: Context, now: ZonedDateTime): LocalAnswer {
    val prefs = context.getSharedPreferences("daily_choices", Context.MODE_PRIVATE)
    val slot = mealAt(now.hour)
    repeat(3) {
        val original = prefs.getString("menus", null)
        val (result, next) = drawMeal(loadMenu(original, slot), slot)
        val updated = next?.encode()
        val done = withContext(Dispatchers.Main.immediate) {
            if (prefs.getString("menus", null) != original) false
            else {
                if (updated != null) prefs.edit().putString("menus", updated).apply()
                true
            }
        }
        if (done) return result
    }
    return LocalAnswer("菜单刚刚有变动，请再抽一次。", "菜单刚刚有变动，请再抽一次。")
}
