package com.cutedog.app.life

import java.io.Serializable
import java.text.Normalizer
import java.time.ZonedDateTime

/** A local review request. Parsing a transcript must never write a user's records. */
internal sealed interface VoiceAction : Serializable {
    val page: String
}

internal data class OpenPage(override val page: String) : VoiceAction
internal data class ItemVoice(val name: String, val place: String? = null) : VoiceAction {
    override val page = "items"
}

private val pages = mapOf(
    "备忘录" to "memo", "待办" to "memo", "待办事项" to "memo",
    "经期" to "cycle", "经期记录" to "cycle", "纪念日" to "anniversary",
    "东西放哪了" to "items", "物品位置" to "items", "收纳柜" to "items",
    "出门清单" to "checklist", "今天吃什么" to "food", "菜单" to "food",
    "旅行计划" to "trip", "旅行行程" to "trip", "行程" to "trip", "行程表" to "trip"
)
private val polite = Regex("""^(?:(?:嘿|嗨|你好|糯米|小狗|麻烦你?|请你?|帮我|给我|可不可以帮我|能不能帮我)[\s,，。!！]*)+""")
private val plainOpen = Regex("""^(?:打开|查看|看看|进入|看一下)(?:我的)?(.+?)(?:吧|页面)?$""")
private val notAnOrder = Regex("""^(?:比如|例如|如果|假如|我说|学我说|你说|不要|不用|别|取消(?!勾选)|删除|删掉|撤销|不需要|不想|能否解释|怎么|为什么|如何|假设|我想知道|你觉得|“|"|「)|(?:不用了|算了|别记了|取消吧|不要了)$""")
private val memoRequest = Regex("""提醒我|备忘录|待办""")

/** Only call for a released, final user utterance, never a model reply or interim caption. */
internal fun parseVoiceAction(transcript: String, now: ZonedDateTime = ZonedDateTime.now()): VoiceAction? {
    if (transcript.length !in 1..512) return null
    val text = Normalizer.normalize(transcript, Normalizer.Form.NFKC)
        .trim().replaceFirst(polite, "").trimEnd { it in "。.!！?？,，~～ " }
    if (text.isBlank() || notAnOrder.containsMatchIn(text)) return null
    val compact = text.replace(Regex("""[\s。!?;:]+"""), "")
    plainOpen.matchEntire(compact)?.let { match ->
        pages[match.groupValues[1]]?.let { return OpenPage(it) }
    }
    if ("提醒我" in text) return parseMemoVoice(text, now)
    parseLocalQuestion(compact.replace(",", ""), now.toLocalDate())?.let { return it }
    if (memoRequest.containsMatchIn(text)) return parseMemoVoice(text, now)
    return parseChoiceVoice(compact)
        ?: parseTripVoice(text, now.toLocalDate())
        ?: parseDateVoice(compact.replace(",", "").replace("、", ""), now.toLocalDate())
        ?: parseItemVoice(compact)
        ?: parseMemoVoice(text, now)
}

private val findItem = Regex("""^(?:查一下|查查|找一下|找找|找一找|找|看看|问一下)?(?:我把|我的)?(.{1,64}?)(?:(?:放|收|藏)(?:到|在)?哪(?:儿|里)?(?:去)?了?|在哪(?:里|儿)?)(?:啊|呀|呢|来着)?$""")
private val searchByName = Regex("""^(?:查一下|搜索|找一下|找找|找一找)(?:我的)?(.{1,32}?)(?:的位置)?$""")
private val storage = Regex("""(?:柜|抽屉|盒|袋|背包|书包|箱|架子|床头|桌子|包里|架上|口袋)""")
private val rememberItem = Regex("""^(记一下|请记住|记住|记下|记录一下|记录|记好|记个位置|记位置)?[,、]?(?:我已经把|我把|把|我的)?(.{1,64}?)(放在了?|放到了?|收在了?|收到了?|藏在了?|搁在了?|在)(.{1,240})$""")
private val unhelpfulName = Regex("""^(?:我|你|他|她|它|大家|这里|那里|现在|今天|明天|昨天|什么|哪里|在哪|怎么|为什么|刚才|东西放哪|.+应该|.+可以|.+要|.+能|.+想|.+会|.+该|.+的家|.+出生)""")

private fun parseItemVoice(text: String): ItemVoice? {
    findItem.matchEntire(text)?.let {
        val name = it.groupValues[1].trim(',')
        if (name.isNotEmpty() && !unhelpfulName.containsMatchIn(name)) return ItemVoice(name)
    }
    if (text.endsWith("的位置")) searchByName.matchEntire(text)?.let {
        val name = it.groupValues[1]
        if (!unhelpfulName.containsMatchIn(name)) return ItemVoice(name)
    }
    val (prefix, rawName, verb, location) = rememberItem.matchEntire(text)?.destructured ?: return null
    val name = rawName.trim(',')
    val place = location.trim(',')
    if (name.isBlank() || place.isBlank() || unhelpfulName.containsMatchIn(name) ||
        (prefix.isEmpty() && verb == "在" && !storage.containsMatchIn(place)) ||
        place.contains(Regex("哪里|哪儿|哪去|[吗么]$"))) return null
    return ItemVoice(name, place)
}
