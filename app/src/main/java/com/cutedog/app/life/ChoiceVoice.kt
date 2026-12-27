package com.cutedog.app.life

internal enum class ChoiceOp(val title: String) {
    OPEN("打开清单"), CREATE("新建清单"), ADD("添加物品"),
    CHECK("勾选物品"), UNCHECK("取消勾选"), RESET("重置清单"), DRAW("抽选美食")
}

internal data class ChoiceVoice(
    val op: ChoiceOp, val group: String, val items: String = "", override val page: String = "checklist",
) : VoiceAction {
    /** Missing names must never silently target the last checklist in use. */
    fun target(book: ChoiceBook, meal: String): String = when {
        group.isNotEmpty() && (group != "出门" || op == ChoiceOp.CREATE ||
            book.groups.any { it.name == group }) -> group
        op == ChoiceOp.CREATE -> ""
        page == "food" -> meal
        else -> book.selected.orEmpty()
    }
}

private const val MEAL = "早餐|早饭|正餐|午餐|午饭|中餐|晚餐|晚饭|夜宵|宵夜"
private const val LIST = "(?:我的)?([^，,、]{0,16}?)的?清单"
private const val INTO = "(?:加到|添加到|加入到?|放进|放到)"
private const val ADD = "(?:添加|加上|加入|增加|加个|加)(?:一个|一份)?"
private const val CHECK = "取消勾选|勾选|勾上|打勾"

private val hungry = Regex(
    "(?:我[们俩]?|咱们)?(今天|今早|今晚)?(?:我[们俩]?|咱们)?($MEAL|早上|中午|晚上)?" +
        "(?:我[们俩]?|咱们)?(?:应该|可以|该|要)?吃(?:点|个)?(?:什么|啥)(?:比较好|好)?[啊呀呢嘛吗吧哇嘞啦哈]*"
)
private val draw = Regex("(?:给我)?(?:随机)?(?:抽|选|挑)(?:一?个|一?份)?($MEAL)(?:吃什么)?")
private val menuDraw = Regex(
    "(?:从|在)?(?:我的)?($MEAL)?(?:的)?(?:候选|备选)?菜单(?:里|中)?(?:帮我|给我)?(?:随机)?(?:抽|选|挑)(?:一?签|一?[个份道](?:菜|美食)?)"
)
private val openMenu = Regex("(?:打开|查看|看看)($MEAL)的?菜单")
private val addMeal = Regex("(?:把|将)(.+?)$INTO($MEAL)(?:的?菜单)?里?")
private val addToMeal = Regex("(?:(?:往|给|在|向)|(?=(?:$MEAL)的?菜单))($MEAL)(?:的?菜单)?里?[,，]?$ADD(.+)")
private val listOp = Regex("(打开|查看|看看|重置|新建|创建|建立)(?:一?个|一?张)?$LIST")
private val addItem = Regex("(?:把|将)(.+?)$INTO${LIST}里?")
private val editList = Regex("(?:给|往|在|向)?${LIST}里?[,，]?($ADD|$CHECK)(.+)")
private val checkItem = Regex("($CHECK)${LIST}(?:里的?|的)?(.+)")
private val checkAfter = Regex("(?:把|将)${LIST}(?:里的?|的)?(.+?)($CHECK)")
private val bagSeparator = Regex("(?<=[^,，、])(?:和|还有)(?=[^,，、])")

private fun mealName(word: String) = when (word) {
    "早餐", "早饭", "早上", "今早" -> "早餐"
    "夜宵", "宵夜" -> "夜宵"
    "今天", "" -> ""
    else -> "正餐"
}

private fun changeItems(verb: String, group: String, items: String): ChoiceVoice {
    val op = when (verb) {
        "取消勾选" -> ChoiceOp.UNCHECK
        "勾选", "勾上", "打勾" -> ChoiceOp.CHECK
        else -> ChoiceOp.ADD
    }
    val names = items.trim('，', ',', '、').replace(bagSeparator, "、")
    return ChoiceVoice(op, group, names)
}

internal fun parseChoiceVoice(text: String): VoiceAction? {
    if (text.length !in 2..200 || text.endsWith("怎么样")) return null
    val words = text.removeSuffix("吧").trim('，', ',', '、')
    fun menu(op: ChoiceOp, meal: String, items: String = "") = ChoiceVoice(op, mealName(meal), items, "food")
    hungry.matchEntire(words.replace(",", ""))?.let {
        val (time, meal) = it.destructured
        return menu(ChoiceOp.DRAW, meal.ifEmpty { time })
    }
    if (text.endsWith("吗")) return null
    draw.matchEntire(words)?.let { return menu(ChoiceOp.DRAW, it.groupValues[1]) }
    menuDraw.matchEntire(words)?.let { return menu(ChoiceOp.DRAW, it.groupValues[1]) }
    openMenu.matchEntire(words)?.let { return menu(ChoiceOp.OPEN, it.groupValues[1]) }
    addMeal.matchEntire(words)?.let { return menu(ChoiceOp.ADD, it.groupValues[2], it.groupValues[1]) }
    addToMeal.matchEntire(words)?.let { return menu(ChoiceOp.ADD, it.groupValues[1], it.groupValues[2]) }
    listOp.matchEntire(words)?.let {
        val (verb, group) = it.destructured
        return ChoiceVoice(when (verb) {
            "重置" -> ChoiceOp.RESET
            "新建", "创建", "建立" -> ChoiceOp.CREATE
            else -> ChoiceOp.OPEN
        }, group)
    }
    addItem.matchEntire(words)?.let { return changeItems("加入", it.groupValues[2], it.groupValues[1]) }
    editList.matchEntire(words)?.let {
        val (group, verb, items) = it.destructured
        return changeItems(verb, group, items)
    }
    checkItem.matchEntire(words)?.let {
        val (verb, group, items) = it.destructured
        return changeItems(verb, group, items)
    }
    checkAfter.matchEntire(words)?.let {
        val (group, items, verb) = it.destructured
        return changeItems(verb, group, items)
    }
    return null
}

/** Derive a candidate from the visible fields; only the review button can commit it. */
internal data class ChoiceReview(val hint: String, val next: ChoiceBook? = null)

internal fun ChoiceVoice.review(book: ChoiceBook, name: String, draft: String): ChoiceReview {
    if (name.isBlank() || name.length > 12) return ChoiceReview("请输入 1 至 12 个字的清单名称")
    val found = book.groups.find { it.name == name }
    if (op == ChoiceOp.CREATE) {
        if (found != null) return ChoiceReview("这个名字已经有了，可以换个名字")
        return ChoiceReview("保存后可以继续添加物品", book.create(name))
    }
    val target = when {
        found != null -> book.copy(selected = name)
        op == ChoiceOp.ADD && page == "checklist" -> book.create(name)
        else -> return ChoiceReview("没有找到「$name」，请重新选择")
    }
    val group = requireNotNull(target.current)
    if (op == ChoiceOp.OPEN) return ChoiceReview("共 ${group.items.size} 件物品", target)
    if (op == ChoiceOp.RESET) {
        if (group.packed.isEmpty()) return ChoiceReview("这张清单还没有勾选物品")
        return ChoiceReview("将取消 ${group.packed.size} 个勾选，保留所有物品",
            target.update(group.copy(packed = emptySet())))
    }
    val names = draft.split('、', '，', ',', '\n').map(String::trim).filter(String::isNotEmpty).distinct()
    if (names.isEmpty()) return ChoiceReview("可以用顿号分隔多项")
    if (names.any { it.length > 36 }) return ChoiceReview("每项最多 36 个字")
    val missing = names - group.items.toSet()
    if (op == ChoiceOp.ADD) {
        if (missing.isEmpty()) return ChoiceReview("已经有了，无需重复添加")
        val hint = when {
            found == null -> "将新建「$name」并添加 ${missing.size} 项"
            missing.size != names.size -> "将添加 ${missing.size} 项，已跳过重复项"
            else -> "将添加 ${missing.size} 项，可用顿号分隔多项"
        }
        return ChoiceReview(hint, target.update(group.copy(items = missing + group.items)))
    }
    require(op == ChoiceOp.CHECK || op == ChoiceOp.UNCHECK)
    if (missing.isNotEmpty()) return ChoiceReview("没有找到「${missing.first()}」，请核对名称")
    val packed = if (op == ChoiceOp.CHECK) group.packed + names else group.packed - names.toSet()
    if (packed == group.packed) return ChoiceReview("已是这个状态，无需修改")
    return ChoiceReview("确认后已装好 ${packed.size} / ${group.items.size} 件", target.update(group.copy(packed = packed)))
}
