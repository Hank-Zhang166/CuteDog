package com.cutedog.app.life

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** Names are unique within a group, including after editing. */
internal data class ChoiceGroup(
    val name: String,
    val items: List<String> = emptyList(),
    val packed: Set<String> = emptySet(),
    val draws: List<String> = emptyList(),
) {
    init {
        require(name.isNotBlank() && items.none(String::isBlank))
        val names = items.toSet()
        require(names.size == items.size && names.containsAll(packed) && names.containsAll(draws))
    }

    fun toggle(item: String): ChoiceGroup =
        copy(packed = if (item in packed) packed - item else packed + item)

    fun edit(old: String?, value: String?): ChoiceGroup {
        if (old == null) return copy(items = listOf(requireNotNull(value)) + items)
        fun replace(names: Collection<String>) = names.mapNotNull { if (it == old) value else it }
        return copy(items = replace(items), packed = replace(packed).toSet(), draws = replace(draws))
    }

    /** Draw a full round without repeats. Never repeat the last meal across rounds either. */
    fun draw(random: Random = Random.Default): ChoiceGroup {
        if (items.size <= 1) return copy(draws = items)
        val remaining = items - draws.toSet()
        if (remaining.isEmpty()) {
            val first = (items - draws.last()).random(random)
            return copy(draws = listOf(first))
        }
        return copy(draws = draws + remaining.random(random))
    }
}

internal data class ChoiceBook(
    val groups: List<ChoiceGroup>,
    val selected: String? = groups.firstOrNull()?.name,
) {
    val current = groups.find { it.name == selected }
    init {
        require(groups.distinctBy { it.name }.size == groups.size)
        require(groups.isEmpty() || current != null)
    }

    fun create(name: String) = ChoiceBook(listOf(ChoiceGroup(name)) + groups)
    fun removeCurrent() = ChoiceBook(groups.filterNot { it == current })
    fun update(group: ChoiceGroup) = ChoiceBook(groups.map { if (it == current) group else it }, group.name)

    /** Add only explicitly chosen rows. Keep personal order, progress and history. */
    fun include(name: String, picked: List<String>): ChoiceBook {
        val old = groups.find { it.name == name }
        val added = picked.distinct() - old?.items.orEmpty().toSet()
        if (added.isEmpty()) return this
        if (old == null) return ChoiceBook(groups + ChoiceGroup(name, added), selected ?: name)
        return copy(groups = groups.map { if (it == old) old.copy(items = old.items + added) else it })
    }

    fun suggestions(defaults: ChoiceBook): List<ChoiceGroup> = defaults.groups.mapNotNull { sample ->
        val present = groups.find { it.name == sample.name }?.items.orEmpty()
        val available = sample.items - present.toSet()
        if (available.isEmpty()) null else ChoiceGroup(sample.name, available)
    }

    fun find(query: String, inactive: List<ChoiceGroup> = emptyList()): List<ChoiceHit> = buildList {
        val term = query.trim()
        groups.forEach { group ->
            if (group.name.contains(term, ignoreCase = true)) add(ChoiceHit(group.name))
            if (term.isNotEmpty()) group.items.forEach { item ->
                if (item.contains(term, ignoreCase = true)) add(ChoiceHit(group.name, item))
            }
        }
        if (term.isNotEmpty()) inactive.forEach { group ->
            group.items.forEach { item ->
                if (item.contains(term, ignoreCase = true)) add(ChoiceHit(group.name, item, inactive = true))
            }
        }
    }

    fun encode(): String {
        val data = JSONArray()
        groups.forEach { group ->
            data.put(JSONObject().put("name", group.name)
                .put("items", JSONArray(group.items))
                .put("packed", JSONArray(group.packed))
                .put("draws", JSONArray(group.draws)))
        }
        return JSONObject().put("selected", selected.orEmpty()).put("groups", data).toString()
    }

    companion object {
        fun decode(text: String): ChoiceBook {
            val root = JSONObject(text)
            val data = root.getJSONArray("groups")
            val groups = List(data.length()) { index ->
                val row = data.getJSONObject(index)
                fun list(key: String): List<String> {
                    val entries = row.getJSONArray(key)
                    return List(entries.length(), entries::getString)
                }
                ChoiceGroup(row.getString("name"), list("items"), list("packed").toSet(), list("draws"))
            }
            return ChoiceBook(groups, root.getString("selected").ifEmpty { null })
        }
    }
}

internal data class ChoiceHit(val group: String, val item: String? = null, val inactive: Boolean = false)

/** Catalogue only. A saved menu contains exactly the dishes eligible for a draw. */
internal val mealIdeas = listOf(
    ChoiceGroup("早餐", listOf(
        "豆浆油条", "鲜肉小馄饨", "鸡蛋三明治", "小笼包", "葱油拌面", "紫米饭团",
        "香菇烧卖", "韭菜盒子", "流沙奶黄包", "现磨豆花", "牛肉锅贴", "鲜虾肠粉",
        "南瓜小米粥", "山药红枣粥", "虾仁蒸蛋", "鸡丝米粉", "玉米鸡蛋饼", "桂花酒酿圆子",
        "煎饼果子", "武汉热干面", "河南胡辣汤", "老北京面茶", "鲜肉生煎", "糯米糍粑",
        "全麦牛油果吐司", "金枪鱼贝果", "燕麦酸奶杯", "法式厚吐司", "火腿芝士可颂", "香蕉松饼",
        "蓝莓隔夜燕麦", "培根炒蛋", "花生酱香蕉吐司", "蘑菇蛋卷", "烤红薯配牛奶", "坚果水果碗",
        "肉松手抓饼", "鸡蛋灌饼", "茶叶蛋配玉米", "咸豆浆配烧饼", "雪菜肉丝面", "萝卜丝饼",
        "虾仁滑蛋可颂", "红糖发糕", "鲜肉粽", "豆沙包配牛奶", "鸡蛋抱饺", "红薯燕麦粥"
    )),
    ChoiceGroup("正餐", listOf(
        "番茄牛腩饭", "菌菇鸡汤面", "麻辣香锅", "寿司", "水饺", "照烧鸡腿饭",
        "香菇滑鸡煲仔饭", "土豆牛肉咖喱", "黄焖鸡米饭", "香煎三文鱼饭", "台式卤肉饭", "海南鸡饭",
        "青椒肉丝盖饭", "宫保鸡丁", "鱼香茄子煲", "麻婆豆腐", "小炒黄牛肉", "虾仁滑蛋饭",
        "回锅肉", "酸菜鱼", "糖醋小排", "番茄炒蛋", "地三鲜", "莲藕排骨汤",
        "武汉牛肉粉", "重庆小面", "兰州牛肉拉面", "桂林米粉", "西红柿鸡蛋面", "酸汤水饺",
        "羊肉泡馍", "砂锅米线", "老北京炸酱面", "山西刀削面", "凉皮配肉夹馍", "干炒牛河",
        "菌汤火锅", "潮汕牛肉锅", "番茄冒菜", "豆花烤鱼", "酸汤肥牛", "大盘鸡拌面",
        "香煎豆腐蔬菜饭", "杂蔬藜麦沙拉", "牛油果鲜虾卷", "荞麦冷面", "黑椒鸡胸意面", "素三鲜蒸饺",
        "越南河粉", "泰式打抛饭", "菠萝海鲜炒饭", "日式豚骨拉面", "韩式石锅拌饭", "泡菜豆腐锅",
        "番茄肉酱意面", "薄底玛格丽特披萨", "芝士牛肉汉堡", "奶油蘑菇烩饭", "墨西哥鸡肉卷", "香草烤鸡",
        "宜宾燃面", "盐焗鸡饭", "椰子鸡火锅", "冬阴功海鲜面", "青酱鲜虾意面", "菌菇豆腐煲"
    )),
    ChoiceGroup("夜宵", listOf(
        "烤串", "皮蛋瘦肉粥", "小龙虾", "关东煮", "砂锅海鲜粥", "香菇青菜粥",
        "烤鸡翅", "椒盐小酥肉", "炭烤玉米", "烤茄子", "铁板鱿鱼", "孜然烤豆腐",
        "红油抄手", "鸭血粉丝汤", "番茄荷包蛋面", "酸辣粉", "鱼丸汤", "紫菜虾皮馄饨",
        "煎饺", "鸡蛋炒河粉", "锅巴土豆", "脆皮炸鸡", "烤冷面", "章鱼小丸子",
        "蒜蓉扇贝", "麻辣拌", "钵钵鸡", "花甲粉", "藤椒鸡丝凉面", "凉拌黄瓜",
        "椰奶清补凉", "红豆小圆子", "冰粉", "桂花糖藕", "芒果双皮奶", "黑芝麻糊",
        "银耳雪梨羹", "姜撞奶", "酸奶水果捞", "鲜奶炖蛋", "烤栗子", "酒酿蛋花汤",
        "藤椒鸡爪", "蒜香烤生蚝", "香煎年糕", "芋圆烧仙草", "杨枝甘露", "酒酿小汤圆"
    ))
)

/** Earlier releases could save a deliberately selected full catalogue. Never trim or repopulate it. */
internal fun loadMenu(saved: String?, timeSlot: String): ChoiceBook {
    if (saved == null) return ChoiceBook(mealIdeas.map { ChoiceGroup(it.name, it.items.take(6)) }, timeSlot)
    val book = ChoiceBook.decode(saved)
    // Even an empty meal needs a tab for enabling suggestions.
    val missing = mealIdeas.filter { sample -> book.groups.none { it.name == sample.name } }
    if (missing.isEmpty()) return book
    return ChoiceBook(book.groups + missing.map { ChoiceGroup(it.name) }, book.selected ?: timeSlot)
}

internal val packingIdeas = ChoiceBook(listOf(
    ChoiceGroup("上班", listOf("手机", "钥匙", "工牌", "耳机", "水杯", "电脑", "电源适配器", "纸巾", "雨伞")),
    ChoiceGroup("旅行", listOf("身份证", "充电器", "换洗衣物", "洗漱包", "雨伞", "耳机", "手机", "充电宝", "眼罩", "收纳袋", "拖鞋", "转接头")),
    ChoiceGroup("健身", listOf("运动服", "运动鞋", "水杯", "毛巾", "耳机", "发圈", "干净袜子", "洗护用品", "湿衣袋")),
    ChoiceGroup("上课", listOf("校园卡", "手机", "教材", "笔记本", "文具袋", "平板", "手写笔", "水杯")),
    ChoiceGroup("约会", listOf("手机", "钥匙", "小礼物", "润唇膏", "纸巾", "随身镜", "充电宝", "雨伞")),
    ChoiceGroup("出差", listOf("身份证", "工作证", "电脑", "电源适配器", "会议材料", "转换线", "充电器", "换洗衣物", "洗漱包", "名片")),
    ChoiceGroup("野餐", listOf("野餐垫", "餐盒", "餐具", "饮料", "水果", "湿巾", "垃圾袋", "防晒霜", "遮阳帽")),
    ChoiceGroup("露营", listOf("帐篷", "地垫", "防潮垫", "睡袋", "营灯", "头灯", "饮用水", "餐食", "防风外套", "垃圾袋")),
    ChoiceGroup("徒步", listOf("路线图", "手机", "充电宝", "饮用水", "路餐", "冲锋衣", "遮阳帽", "登山杖", "头灯", "急救包")),
    ChoiceGroup("游泳", listOf("泳衣", "泳帽", "泳镜", "浴巾", "拖鞋", "洗护用品", "换洗衣物", "防水袋")),
    ChoiceGroup("演唱会", listOf("身份证", "门票", "手机", "充电宝", "数据线", "望远镜", "耳塞", "纸巾")),
    ChoiceGroup("遛狗", listOf("牵引绳", "胸背带", "拾便袋", "折叠水碗", "饮用水", "小零食", "湿巾", "钥匙"))
))
