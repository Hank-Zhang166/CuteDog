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
