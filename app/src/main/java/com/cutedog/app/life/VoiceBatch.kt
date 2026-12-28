package com.cutedog.app.life

import java.text.Normalizer
import java.time.ZonedDateTime

/** A final transcript can propose a whole set of edits. Nothing is written here. */
internal data class BatchInput(
    val actions: List<VoiceAction>,
    val command: String = "review",
    val hint: String = ""
)

internal object VoiceBatch {
    private const val LIMIT = 8
    private val polite = Regex("""^(?:(?:糯米|小狗|麻烦你?|请你?|帮我|给我|能不能帮我)[ ,]*)+""")
    private val quoted = Regex("""^(?:比如|例如|如果|我说|假设|学我说|你说|不要|不用|别|“|"|「|怎么|如何|为什么)""")
    private val confirm = Regex("""(?:好[的啦]?,?)?(?:全部|一[起并]|都)?(?:确认(?:保存|添加|创建)?|保存|确定|确认一下|就这样)(?:吧|了|啦|好)?""")
    private val cancel = Regex("""(?:全部|都)?(?:取消(?:全部|保存|这次|这些|操作)?|算了|不用了|不保存|别记了|不要了|放弃(?:保存)?)(?:吧|了)?""")
    private val boundary = Regex(
        """[。;\n]+|[,、]?(?:然后|另外|顺便|同时|接着|再帮我|还要|还有个事)[, ]*|""" +
            """再(?=把|将|记|给|提醒|往|建|新建|添加|来一条|加(?!入|油|班)|勾选|创建|改|删)|[,、]"""
    )
    private val nextAction = Regex(
        """^(?:记[住下录个一]|把|将|新建|创建|添加|新增|勾选|取消勾选|重置|删掉|去掉|改成|换成|第.{1,3}[条项个]|""" +
            """(?:给|往|向|在).{1,40}?(?:清单|菜单|正餐|一站|一条行程)|""" +
            """[^,、。;]{1,18}?(?:放在|放到|收在|藏在)|[^,、。;]{0,26}?提醒(?:我|一下我))"""
    )
    private val newEntry = Regex("""^(?:加|来)(?:一[条项个])?(?!入|到|清单)""")
    private val negated = Regex("""^(?:不要|不用|不需要|别|取消(?!勾选)|算了|不想|别记了)""")

    /** Return null for ordinary dialogue, queries and navigation. Invalid edits preserve the previous draft. */
    fun parse(
        text: String,
        now: ZonedDateTime = ZonedDateTime.now(),
        current: List<VoiceAction> = emptyList()
    ): BatchInput? {
        fun clarify(message: String) = BatchInput(current, "clarify", message)
        if (text.length > 512 || current.size > LIMIT)
            return clarify("这段话有点长，分几次说吧，一次最多 $LIMIT 条。")
        val line = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .replace(Regex("""(?<![A-Za-z])[ \t]+|[ \t]+(?![A-Za-z])"""), "")
            .clean().replaceFirst(polite, "")
        if (current.isNotEmpty()) {
            if (confirm.matches(line)) return BatchInput(current, "confirm")
            if (cancel.matches(line)) return BatchInput(current, "cancel")
        }
        if (line.isEmpty() || quoted.containsMatchIn(line) || cancel.matches(line) || confirm.matches(line))
            return if (current.isEmpty()) null else clarify("草稿还在，可以说「确认保存」或「取消」。")

        val clauses = split(line, now)
        if (clauses.size > LIMIT) return clarify("一次最多 $LIMIT 条，请分开说。")
        val actions = current.toMutableList()
        var hint = ""
        for ((n, raw) in clauses.withIndex()) {
            val phrase = raw.replaceFirst(polite, "")
            val edit = VoiceEdit.parse(phrase, now, actions)
            if (edit != null) {
                if (edit.command == "clarify") return clarify(edit.hint)
                if (edit.command == "cancel") {
                    return if (clauses.size == 1) edit else clarify("删除和新增请分开说。")
                }
                actions.clear()
                actions.addAll(edit.actions)
                continue
            }
            val parsed = propose(phrase, now, actions)
            if (parsed == null || parsed.actions.isEmpty()) {
                if (current.isEmpty() && n == 0 && clauses.none { propose(it, now, emptyList()) != null }) return null
                return clarify("第 " + (n + 1) + " 句没听明白，未作更改。请单独说这条指令。")
            }
            if (parsed.hint.isNotBlank()) hint = parsed.hint
            if (actions.size + parsed.actions.size > LIMIT)
                return clarify("一次最多 $LIMIT 条，先确认已有内容吧。")
            actions.addAll(parsed.actions)
        }
        if (actions.size != actions.distinct().size) return clarify("听到了重复的条目，请核对后再说一次。")
        return BatchInput(actions, hint = hint)
    }

    // Commas also separate times, places, item lists, cycle notes and travel details.
    // Split only before a separate instruction, never between an event and its own reminder.
    private fun split(line: String, now: ZonedDateTime): List<String> {
        val parts = mutableListOf<String>()
        var offset = 0
        for (match in boundary.findAll(line)) {
            val end = match.range.last + 1
            val before = line.substring(offset, match.range.first).clean()
            if (before.isEmpty()) continue
            val after = line.substring(end).clean().replaceFirst(polite, "")
            if (after.isEmpty()) continue
            val soft = match.value == "," || match.value == "、"
            if (soft && !nextAction.containsMatchIn(after) && !negated.containsMatchIn(after)) continue
            if (soft && (before.endsWith("提醒我") || before.endsWith("提醒我一下")) &&
                parseMemoVoice(before, now)?.eventAt == null) continue
            val tail = after.substringBefore(',').substringBefore('。').substringBefore(';')
            if ("提醒我" in tail && "提醒我" !in before &&
                (before.endsWith("出发") || parseMemoVoice("$before,$tail", now)?.eventAt != null)) continue
            if (soft && (before in listOf("记一下", "记下", "记住", "记个行程", "记录", "添加待办") ||
                    after.startsWith("记到旅行计划"))) continue
            parts += before
            offset = end
            if (parts.size >= LIMIT) break
        }
        parts += line.substring(offset).clean()
        return parts
    }

    private fun propose(text: String, now: ZonedDateTime, current: List<VoiceAction>): BatchInput? {
        val original = text.replaceFirst(polite, "")
        if (negated.containsMatchIn(original) || quoted.containsMatchIn(original)) return null
        val phrase = original.removePrefix("再")
        spokenJourney(phrase, now)?.let { return it }
        val entry = phrase.replaceFirst(newEntry, "").clean()
        val action = parseVoiceAction(phrase, now) ?: if (entry != phrase) parseVoiceAction(entry, now) else null
        if (action == null || action.isQuestion() || action is OpenPage ||
            (action is ChoiceVoice && action.op == ChoiceOp.OPEN)) return null
        val plan = current.filterIsInstance<TripPlanDraft>().lastOrNull()
        val proposal = if (action is TripDraft && action.trip.isBlank() && plan != null) {
            action.copy(trip = plan.name, date = action.date ?: plan.start)
        } else action
        return BatchInput(listOf(proposal))
    }

    private val travel = Regex(
        """^(?:我(?:们)?(?:想|要|准备|计划)?)?($DAY),?(?:我(?:们)?)?(?:想|要|准备|计划)?(?:去|到)""" +
            """([^,、。;]{1,20}?)(?:玩|旅游|旅行|待|住)($VOICE_NUM)天,?(.+?)出发,?""" +
            """((?:提前(?:半|$VOICE_NUM)个?(?:小时|分钟))?)提醒我(?:要)?带(?:好|上)?(.+)$"""
    )
    private val departure = Regex("""^(.+?)出发,?提醒我(?:要)?带(?:好|上)?(.+)$""")

    private fun spokenJourney(phrase: String, now: ZonedDateTime): BatchInput? {
        val trip = travel.matchEntire(phrase)
        if (trip == null) {
            val (whenText, items) = departure.matchEntire(phrase)?.destructured ?: return null
            if (spokenMoment(whenText, now, null) == null) return null
            val memo = parseMemoVoice("${whenText}提醒我出发，带$items", now) ?: return null
            return BatchInput(listOf(memo))
        }
        val (day, destination, count, time, advance, pack) = trip.destructured
        val days = spokenNumber(count)?.takeIf { it in 1..365 } ?: return BatchInput(emptyList())
        val start = spokenMoment(day + time, now, null)?.takeIf { it > now } ?: return BatchInput(emptyList())
        val date = start.toLocalDate()
        val name = "${destination}之行"
        val items = pack.split('、', ',', '和', '与').map(String::trim).filter(String::isNotBlank).distinct()
        if (items.isEmpty() || items.any { it.length > 36 }) return BatchInput(emptyList())
        val alarm = if (advance.isEmpty()) MemoVoice("出发去$destination，带$pack", start.toInstant().toEpochMilli())
            else parseMemoVoice("${day}${time}出发去$destination，${advance}提醒我带$pack", now) ?: return BatchInput(emptyList())
        val stop = TripDraft("出发去$destination", date, start.toLocalTime(), trip = name, category = TripKind.TRANSIT)
        return BatchInput(listOf(
            TripPlanDraft(name, date, date.plusDays(days - 1L)),
            stop,
            ChoiceVoice(ChoiceOp.ADD, tripListName(name), items.joinToString("、")),
            alarm.copy(departure = stop)
        ), hint = if (advance.isEmpty()) "按出发时间提醒，可说「第四条提前半小时」。" else "")
    }

    private fun String.clean() = trim { it.isWhitespace() || it in ".。!,、;?~" }
}
