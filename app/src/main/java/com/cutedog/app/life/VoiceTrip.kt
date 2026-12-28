package com.cutedog.app.life

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime

private const val PLAN = "(?:旅行计划|旅游计划|旅行行程|旅游行程|行程安排|行程表|行程单|行程)"
private const val TRIP_NUM = """[零〇一二两三四五六七八九十\d]{1,3}"""
private const val TRIP_DAY = """$DAY|${TRIP_NUM}[号日](?!线)"""
private val planPrefix = Regex(
    """^(?:(?:新建|创建|安排|添加|新增|加|记录|记下|记)(?:一下)?(?:一?[个条段站份])?(?:新的?)?|加入|加到|给|往)?(?:我的?|的)?""" +
        """$PLAN(?:里|中)?(?:(?:加上|添加|新增|加)(?:一?[站条个])?|是)?[,:、。]*"""
)
private val planSuffix = Regex("""[,。]?(?:请|帮我)?(?:加到|加入|写进|记到|放进)(?:我的)?$PLAN(?:里|中)?$""")
private val planQuestion = Regex(
    """(?:查一下|看一下|查查|查看|看看|告诉我|说说|念一下)?(?:我(?:们)?的?)?($TRIP_DAY)?(?:的)?(?:我(?:们)?的?)?""" +
        """(?:(?:还有|有|都有哪些|还有哪些|有哪些|都有什么|还有什么|有什么|什么|还有几站|有几站|的|有啥|还有啥)?$PLAN""" +
        """(?:是什么|怎么安排的?|有什么|是怎样的|有哪些|还有哪些|有几站|吗)?|(?:要|安排了)?去哪里?儿?(?:玩)?|去什么地方)(?:啊|呀|呢|嘛|吧)?"""
)
private val nextQuestion = Regex("""(?:我(?:们)?的?)?下一站(?:是|要|该)?(?:去|到)?(?:哪里?|哪儿|什么地方)(?:啊|呀|呢)?""")
private val questionAboutDay = Regex("""(?:我(?:们)?的?)?$PLAN(?:里|中)?($TRIP_DAY)(?:的)?(?:还?有(?:什么|啥|哪些|几站)(?:安排|景点|地方)?|去哪里?儿?|怎么安排的?)(?:呀|啊|呢)?""")
private val dayWord = Regex(TRIP_DAY)
private val monthDay = Regex("""(${TRIP_NUM})[号日]""")
private val tripClock = Regex("""($PERIOD)?($TRIP_NUM)(?::(\d{1,2})(?!\d)|[点时](半|一刻|三刻|${TRIP_NUM}分|\d{2})?)(?:钟|整)?""")
private val commute = Regex(
    """(?:乘坐|搭乘|坐|乘|搭|换乘)?(?:地铁(?:[零一二三四五六七八九十\d]+号线)?|公交(?:车)?(?:\d+路)?|出租车|高铁|飞机|轮渡|火车|大巴|打车|步行|走路|骑车|骑行|骑单车|自驾|开车)"""
)
private val noteWord = Regex("""(?:[，,。;、])?(?:备注|注意事项|补充说明|记得)[:为是]?""")
private val toPlace = Regex("""^(?:我(?:们)?|要|准备|计划|去|到|游览|参观|逛逛|前往|地点是?|店名是?|在|打卡|从|再|然后|[:，,。;、])+""")

private fun planDate(word: String, today: LocalDate): LocalDate? {
    val short = monthDay.matchEntire(word) ?: return resolveDay(word, today)
    val day = spokenNumber(short.groupValues[1]) ?: return null
    val month = YearMonth.from(today).plusMonths(if (day < today.dayOfMonth) 1 else 0)
    return if (month.isValidDay(day)) month.atDay(day) else null
}

private val archivePrefix = Regex(
    """^(?:新建|创建|建立|新增)(?:一?[个份趟])?(?:旅行计划|旅游计划|旅行档案|行程档案|旅行|行程)[,:、。]*(?:名字(?:是|叫)|命名为|叫做?|名为)?[,:、。]*"""
)
private val planOnly = Regex(PLAN)
private val namedStop = Regex(
    """^(?:给|往|向|为|在)(?:我的)?(?:旅行计划|旅行档案)?[,:、。]*(.{1,40}?)(?:里|中)?[,:、。]*(?:添加|新增|加|安排)(?:一站(?:行程)?|一条行程|一个站点)[,:、。]*(.*)$"""
)
private val explicitKind = Regex("""^(?:分类(?:是|为)?|类别(?:是|为)?)?[,:、。]*(游玩|早午晚饭|早餐|午餐|晚餐|早饭|午饭|晚饭|通勤|住宿)[,:、。]*""")
private val tripRange = Regex("""($TRIP_DAY)(?:到|至|—|~|-)($TRIP_DAY)""")

private fun String.travelName() = trim(',', ':', '、', '。', '“', '”', '「', '」', '《', '》', '"', ' ')

private fun archiveProposal(line: String, today: LocalDate): TripPlanDraft? {
    val prefix = archivePrefix.find(line) ?: return null
    val raw = line.drop(prefix.value.length).removeSuffix("吧")
    val range = tripRange.find(raw)
    val name = (if (range == null) raw else raw.removeRange(range.range)).travelName()
    // Keep a normal dated/timed stop in the existing stop editor.
    if (name.length > 40 || tripClock.containsMatchIn(name) || dayWord.containsMatchIn(name) ||
        name.startsWith("去") || name.startsWith("到") || name.startsWith("加一站") ||
        name.endsWith("吗") || name.contains(',')) return null
    val from = range?.let { planDate(it.groupValues[1], today) }
    val to = if (range != null && from != null) {
        val word = range.groupValues[2]
        val candidate = if (monthDay.matches(word)) planDate(word, from) else planDate(word, today)
        when {
            candidate == null -> null
            candidate >= from -> candidate
            "月" in word && "年" !in word -> candidate.plusYears(1).takeIf { it >= from }
            else -> null
        }
    } else null
    return TripPlanDraft(name, from, to)
}

/** Only an explicit itinerary request can propose a stop. All fields stay editable until Save. */
internal fun parseTripVoice(text: String, today: LocalDate): VoiceAction? {
    val line = text.replace(Regex("""(?<![A-Za-z])\s+|\s+(?![A-Za-z])"""), "")
    val question = line.replace(",", "")
    if (nextQuestion.matches(question)) return TripQuery()
    questionAboutDay.matchEntire(question)?.let {
        return TripQuery(planDate(it.groupValues[1], today) ?: return null)
    }
    planQuestion.matchEntire(question)?.let {
        val word = it.groupValues[1]
        if (word.isEmpty() && !Regex(PLAN).containsMatchIn(question)) return null
        val day = if (word.isEmpty()) today else planDate(word, today) ?: return null
        return TripQuery(day)
    }
    archiveProposal(line, today)?.let { return it }
    val named = namedStop.matchEntire(line)?.takeUnless { planOnly.matches(it.groupValues[1]) }
    val trip = named?.groupValues?.get(1)?.travelName().orEmpty()
    val body = when {
        named != null -> named.groupValues[2]
        planPrefix.containsMatchIn(line) -> line.replaceFirst(planPrefix, "")
        planSuffix.containsMatchIn(line) -> line.removePrefix("把").replace(planSuffix, "")
        else -> return null
    }
    if (body.isEmpty() && trip.isBlank()) return OpenPage("trip")
    if (body.endsWith("吗") || body.startsWith("怎么") || body.startsWith("不")) return null
    val parts = body.split(noteWord, limit = 2)
    var destination = parts.first()
    val day = dayWord.find(destination)?.value
    val date = day?.let { planDate(it, today) }
    if (day != null && date != null) destination = destination.replaceFirst(day, "")
    val clocks = tripClock.findAll(destination).take(2).toList()
    val first = clocks.firstOrNull()
    val last = clocks.getOrNull(1)
    val inferred = when {
        day?.contains("晚") == true -> "晚上"
        day?.contains("早") == true -> "早上"
        else -> ""
    }
    val start = first?.toClock(inferred)
    val range = first != null && last != null &&
        destination.substring(first.range.last + 1, last.range.first) in listOf("到", "至", "-", "—", "~")
    val end = if (range && start != null) last?.toClock(if (start.hour >= 12) "下午" else "") else null
    if (first != null && start != null) {
        val stop = if (last != null && end != null) last.range.last else first.range.last
        destination = destination.removeRange(first.range.first..stop)
    }
    val transport = commute.find(destination)?.value.orEmpty()
    if (transport.isNotEmpty()) destination = destination.replaceFirst(transport, "")
    val cleaned = destination.replaceFirst(toPlace, "").trim(',', '。', ';', '、').removeSuffix("吧")
    val kind = explicitKind.find(cleaned)
    val category = when (kind?.groupValues?.get(1)) {
        null -> null
        "游玩" -> TripKind.VISIT
        "通勤" -> TripKind.TRANSIT
        "住宿" -> TripKind.STAY
        else -> TripKind.FOOD
    }
    val place = if (kind == null) cleaned else cleaned.drop(kind.value.length).replaceFirst(toPlace, "")
    return TripDraft(place, date, start, end, transport, parts.getOrNull(1).orEmpty(), trip, category)
}

private fun MatchResult.toClock(fallback: String): LocalTime? {
    val (period, hour, digital, minutes) = destructured
    val h = resolveHour(spokenNumber(hour), period.ifEmpty { fallback }) ?: return null
    val m = spokenMinute(digital.ifEmpty { minutes })?.takeIf { it in 0..59 } ?: return null
    return LocalTime.of(h, m)
}

internal fun List<TripStop>.nextScheduledStop(now: ZonedDateTime): TripStop? = firstOrNull {
    it.start != null && (it.date > now.toLocalDate() ||
        it.date == now.toLocalDate() && it.start >= now.toLocalTime().withSecond(0).withNano(0))
}

internal fun TripQuery.answer(stops: List<TripStop>, now: ZonedDateTime): LocalAnswer {
    val hint = "我翻过行程本啦，安排写在陪伴里了。"
    if (day == null) {
        val next = stops.nextScheduledStop(now)
            ?: return LocalAnswer("暂时没有排好时间的下一站。要不要记个行程呀？", hint, "还没有排好时间的下一站呢。")
        return LocalAnswer("下一站去${next.place}！${next.date.shortDay()} ${next.timeText}${next.routeHint()}。",
            hint, "下一站，${next.date.shortDay()}${next.spokenStop()}")
    }
    val onDay = stops.filter { it.date == day }
    if (onDay.isEmpty()) return LocalAnswer("${day.shortDay()}还没有安排行程呢。", hint, "${day.shortDay()}还没有安排行程呢。")
    val text = "${day.shortDay()}安排了 ${onDay.size} 站。\n" +
        onDay.take(5).joinToString("\n") { "${it.timeText}  ${it.place}${it.routeHint()}" } +
        if (onDay.size > 5) "\n还有 ${onDay.size - 5} 站，点「查看指令」看完整路线。" else ""
    return LocalAnswer(text, hint, "${day.shortDay()}有${onDay.size}站。第一站，${onDay.first().spokenStop()}")
}

private fun TripStop.spokenStop() = "${start?.spokenClock().orEmpty()}去${place.speechLabel()}！"
private fun TripStop.routeHint() = transport.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()
internal fun LocalDate.shortDay() = "${monthValue}月${dayOfMonth}日"
