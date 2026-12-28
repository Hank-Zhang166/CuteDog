package com.cutedog.app.life

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.*
import kotlinx.coroutines.delay

private enum class Change { NEW_LIST, RENAME_LIST, NEW_ITEM, EDIT_ITEM }

@Composable
internal fun ChoicePage(food: Boolean, examples: ChoiceBook, voice: ChoiceVoice?) {
    val context = LocalContext.current
    val storageKey = if (food) "menus" else "bags"
    val prefs = remember(context) { context.getSharedPreferences("daily_choices", Context.MODE_PRIVATE) }
    var stored by remember(storageKey) {
        val saved = prefs.getString(storageKey, null)
        mutableStateOf(runCatching {
            when {
                food -> loadMenu(saved, requireNotNull(examples.selected))
                saved != null -> ChoiceBook.decode(saved)
                else -> examples
            }
        }.getOrNull())
    }
    // A desktop command may update a checklist or draw a meal while this page is still visible.
    DisposableEffect(prefs, storageKey) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { source, key ->
            if (key == storageKey) {
                val raw = source.getString(key, null)
                stored = runCatching {
                    if (food) loadMenu(raw, requireNotNull(examples.selected))
                    else raw?.let { ChoiceBook.decode(it) } ?: examples
                }.getOrNull()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val original = stored
    if (original == null) {
        Box(Modifier.padding(horizontal = 18.dp)) {
            EmptyNote("暂时无法读取", "原来的内容已经保留，请稍后重新打开。")
        }
        return
    }
    val requested = rememberSaveable { voice?.target(original, examples.selected.orEmpty()).orEmpty() }
    var focus by rememberSaveable {
        mutableStateOf(requested.takeIf { name -> original.groups.any { it.name == name } })
    }
    // Preview the intended tab without changing the saved selection on cancel.
    val book = focus?.takeIf { name -> original.groups.any { it.name == name } }
        ?.let { original.copy(selected = it) } ?: original
    fun save(next: ChoiceBook) {
        focus = null
        stored = next
        prefs.edit().putString(storageKey, next.encode()).apply()
    }
    val c = MaterialTheme.colorScheme
    val group = book.current
    val suggestions = remember(book.groups, examples.groups) { book.suggestions(examples) }
    var showSuggestions by rememberSaveable { mutableStateOf(false) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var travelDish by rememberSaveable { mutableStateOf<String?>(null) }
    travelDish?.let { dish -> MealToTrip(dish, group?.name.orEmpty()) { travelDish = null } }
    var jump by rememberSaveable { mutableStateOf<String?>(null) }
    var change by rememberSaveable { mutableStateOf<Change?>(null) }
    var edited by rememberSaveable { mutableStateOf("") }
    var reviewing by rememberSaveable {
        mutableStateOf(voice != null && voice.op != ChoiceOp.DRAW && (voice.op != ChoiceOp.OPEN || focus == null))
    }
    var drawPending by rememberSaveable { mutableStateOf(voice?.op == ChoiceOp.DRAW) }
    if (drawPending) LaunchedEffect(Unit) {
        drawPending = false
        if (group != null && group.name == requested && group.items.isNotEmpty()) {
            save(book.update(group.draw()))
        }
    }
    if (reviewing && voice != null) {
        ChoiceVoiceReview(voice, book, requested, onClose = { reviewing = false }) {
            if (voice.op == ChoiceOp.OPEN) focus = it.selected else save(it)
            reviewing = false
        }
    }
    if (!food && showSuggestions && suggestions.isNotEmpty()) {
        PackingTemplatePicker(suggestions, book, onClose = { showSuggestions = false }) {
            save(it)
            showSuggestions = false
        }
    }
    if (finding) {
        ChoiceFinder(food, book, if (food) suggestions else emptyList(), onClose = { finding = false }) { hit ->
            jump = hit.item.orEmpty()
            if (hit.group != book.selected) save(book.copy(selected = hit.group))
            finding = false
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tabs = rememberLazyListState()
            LaunchedEffect(book.selected) {
                book.groups.indexOfFirst { it.name == book.selected }.takeIf { it >= 0 }?.let { tabs.scrollToItem(it) }
            }
            LazyRow(Modifier.weight(1f), state = tabs, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(book.groups, key = { it.name }) { tab ->
                    val active = tab == group
                    CreamChip(
                        selected = active,
                        onClick = { if (!active) save(book.copy(selected = tab.name)) },
                        label = { Text(tab.name, maxLines = 1) }, shape = CircleShape
                    )
                }
            }
            if (book.groups.isNotEmpty()) IconButton(
                onClick = { finding = true },
                modifier = Modifier.semantics { contentDescription = if (food) "搜索全部菜单" else "搜索全部清单" }
            ) { MemoGlyph(MemoIcon.FIND, 21.dp, c.primary) }
            if (!food) IconButton(
                onClick = { change = Change.NEW_LIST },
                modifier = Modifier.semantics { contentDescription = "新建清单" }
            ) { MemoGlyph(MemoIcon.ADD, tint = c.primary) }
        }
        if (group == null) {
            EmptyNote("下次去哪儿？", "为一次出门建一张清单，下次还能接着用。")
            Button(onClick = { change = Change.NEW_LIST }) { Text("新建清单") }
            if (suggestions.isNotEmpty()) TextButton(onClick = { showSuggestions = true }) { Text("选择模板") }
        } else key(group.name) {
            val rows = rememberLazyListState()
            val quiet = LocalQuietMotion.current
            val presets = if (food) examples.groups.firstOrNull { it.name == group.name }?.items.orEmpty() else emptyList()
            val inactive = if (food) suggestions.firstOrNull { it.name == group.name }?.items.orEmpty() else emptyList()
            var onlyPending by rememberSaveable { mutableStateOf(false) }
            var location by rememberSaveable { mutableStateOf<String?>(null) }
            val visible = if (onlyPending) group.items.filterNot { it in group.packed } else group.items
            var highlighted by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(jump, onlyPending) {
                val item = jump ?: return@LaunchedEffect
                if (onlyPending) {
                    onlyPending = false
                    return@LaunchedEffect
                }
                val enabledIndex = group.items.indexOf(item)
                val inactiveIndex = inactive.indexOf(item)
                // The panel and menu title precede the rows. Inactive dishes have one extra heading.
                rows.scrollToItem(when {
                    enabledIndex >= 0 -> 2 + enabledIndex
                    inactiveIndex == 0 -> 2 + group.items.size
                    inactiveIndex > 0 -> 3 + group.items.size + inactiveIndex
                    else -> 0
                })
                highlighted = item
                jump = null
            }
            LaunchedEffect(highlighted) {
                if (highlighted != null) {
                    delay(2000)
                    highlighted = null
                }
            }
            LazyColumn(Modifier.fillMaxSize().testTag(if (food) "meal_list" else "bag_list"),
                state = rows, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                item {
                    if (food) FoodPanel(group, { travelDish = it }) { save(book.update(group.draw())) }
                    else PackPanel(group, onlyPending, { onlyPending = !onlyPending },
                        { change = Change.RENAME_LIST }) { save(book.update(it)) }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (food) "我的菜单" else "要带的东西",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (inactive.isNotEmpty()) TextButton(onClick = { jump = inactive.first() }) {
                            Text("未启用 ${inactive.size} ↓")
                        }
                        if (!food && suggestions.isNotEmpty()) TextButton(onClick = { showSuggestions = true }) {
                            Text("选模板")
                        }
                        TextButton(onClick = { change = Change.NEW_ITEM }) {
                            MemoGlyph(MemoIcon.ADD, 18.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(if (food) "加美食" else "加物品")
                        }
                    }
                    if (group.items.isEmpty()) {
                        EmptyNote(if (food) "这顿想吃什么？" else "清单还是空的",
                            if (food) "从下方启用喜欢的菜，也可以自己加美食。" else "点「加物品」，把容易忘记的东西记下来。")
                    }
                }
                if (onlyPending && group.items.isNotEmpty() && visible.isEmpty()) item {
                    TextButton(onClick = { onlyPending = false }) { Text("都带齐了，查看全部") }
                }
                itemsIndexed(visible, key = { _, name -> "row:$name" }) { index, name ->
                    val top = if (index == 0) 19.dp else 0.dp
                    val end = if (index == visible.lastIndex) 19.dp else 0.dp
                    val tint by animateColorAsState(
                        when {
                            name == highlighted -> c.tertiaryContainer
                            name in group.packed || name == group.draws.lastOrNull() -> c.primaryContainer.copy(.66f)
                            else -> c.surface
                        }, tween(220), label = "物品状态"
                    )
                    Column((if (quiet) Modifier else Modifier.animateItem()).background(
                        Brush.horizontalGradient(listOf(tint, c.surfaceContainerLow)), RoundedCornerShape(top, top, end, end)
                    )) {
                        ChoiceRow(name, food, name in group.packed, name == group.draws.lastOrNull(),
                            onToggle = { save(book.update(group.toggle(name))) },
                            onLink = {
                                if (food) travelDish = name
                                else location = name.takeUnless { it == location }
                            },
                            onEdit = { edited = name; change = Change.EDIT_ITEM },
                            onDisable = if (name in presets) ({
                                save(book.update(group.edit(name, null)))
                            }) else null)
                        if (!food && name == location) PackingLocation(name)
                        if (index != visible.lastIndex) HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp), color = c.outlineVariant.copy(alpha = .58f)
                        )
                    }
                }
                if (inactive.isNotEmpty()) {
                    item(key = "inactive") {
                        Row(Modifier.fillMaxWidth().testTag("meal_inactive").padding(top = 20.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("未启用 · ${inactive.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text("启用后参与抽选", color = c.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    itemsIndexed(inactive, key = { _, name -> "row:$name" }) { index, name ->
                        InactiveDish(name, index == 0, index == inactive.lastIndex, name == highlighted,
                            modifier = if (quiet) Modifier else Modifier.animateItem()) {
                            save(book.include(group.name, listOf(name)))
                            highlighted = name
                        }
                    }
                }
            }
        }
    }
    change?.let { mode ->
        val isList = mode == Change.NEW_LIST || mode == Change.RENAME_LIST
        val old = when (mode) {
            Change.EDIT_ITEM -> edited
            Change.RENAME_LIST -> group?.name
            else -> null
        }
        val names = if (isList) book.groups.map { it.name } else group?.items.orEmpty()
        ChoiceEditor(food, isList, old, names, onClose = { change = null }) { value ->
            when {
                mode == Change.NEW_LIST -> save(book.create(requireNotNull(value)))
                group == null -> Unit
                !isList -> {
                    save(book.update(group.edit(old, value)))
                    if (value != null) jump = value
                }
                value == null -> save(book.removeCurrent())
                else -> save(book.update(group.copy(name = value)))
            }
            change = null
        }
    }
}

@Composable
private fun ChoiceFinder(food: Boolean, book: ChoiceBook, inactive: List<ChoiceGroup>,
    onClose: () -> Unit, onPick: (ChoiceHit) -> Unit) {
    val c = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    val hits = remember(query, book, inactive) { book.find(query, inactive) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (food) "查找美食" else "查找清单和物品") },
        text = {
            Column {
                val focusManager = LocalFocusManager.current
                CreamField(query, { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = { MemoGlyph(MemoIcon.FIND, 19.dp) },
                    placeholder = { Text(if (food) "菜名、店名或餐次" else "物品或清单名称") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        hits.singleOrNull()?.let(onPick)
                    })
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
                if (hits.isEmpty()) Text("换个关键词试试", modifier = Modifier.padding(top = 16.dp))
                key(query) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(hits) { hit ->
                            Row(Modifier.fillMaxWidth().clickable { onPick(hit) }
                                .heightIn(min = 50.dp).padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(hit.item ?: hit.group, modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (hit.item != null) Text(if (hit.inactive) "${hit.group} · 未启用" else hit.group,
                                    color = c.secondary, style = MaterialTheme.typography.labelSmall)
                                MemoGlyph(MemoIcon.NEXT, 16.dp, c.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } }
    )
}

@Composable
private fun PackingTemplatePicker(
    options: List<ChoiceGroup>, book: ChoiceBook,
    onClose: () -> Unit, onConfirm: (ChoiceBook) -> Unit,
) {
    val initial = options.indexOfFirst { it.name == book.selected }.coerceAtLeast(0)
    var active by rememberSaveable { mutableIntStateOf(initial) }
    val sample = options[active.coerceIn(options.indices)]
    var picked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun id(group: ChoiceGroup, item: String) = group.name + "/" + item
    val keys = sample.items.map { id(sample, it) }
    val all = options.flatMap { group -> group.items.map { id(group, it) } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("从模板挑选物品") },
        text = {
            Column {
                Text("仅显示缺少的项目。按组补充，保留你的原有内容。", style = MaterialTheme.typography.bodyMedium)
                LazyRow(Modifier.fillMaxWidth(), state = rememberLazyListState(initial),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(options) { index, option ->
                        CreamChip(option == sample, { active = index }, label = { Text(option.name) })
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val checked = picked.containsAll(keys)
                    TextButton(onClick = { picked = ArrayList(if (checked) picked - keys.toSet() else (picked + keys).distinct()) }) {
                        Text(if (checked) "取消本组" else "全选本组")
                    }
                    TextButton(onClick = { picked = if (picked.size == all.size) arrayListOf() else ArrayList(all) }) {
                        Text(if (picked.size == all.size) "全部取消" else "全选 ${all.size} 项")
                    }
                }
                key(sample.name) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 270.dp)) {
                        itemsIndexed(sample.items) { index, item ->
                            val code = keys[index]
                            val checked = code in picked
                            Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = { add ->
                                picked = ArrayList(if (add) picked + code else picked - code)
                            }).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CheckMark(checked)
                                Text(item, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = picked.isNotEmpty(), onClick = {
                onConfirm(options.fold(book) { current, group ->
                    current.include(group.name, group.items.filter { id(group, it) in picked })
                })
            }) { Text("加入 ${picked.size} 项") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } }
    )
}

@Composable
private fun ChoiceVoiceReview(
    voice: ChoiceVoice, book: ChoiceBook, target: String, onClose: () -> Unit, onConfirm: (ChoiceBook) -> Unit,
) {
    val food = voice.page == "food"
    var name by rememberSaveable { mutableStateOf(target) }
    var draft by rememberSaveable { mutableStateOf(voice.items) }
    val review = voice.review(book, name.trim(), draft)
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LifeObject(if (food) LifeSection.FOOD else LifeSection.CHECKLIST, 48.dp)
                Column(Modifier.weight(1f)) {
                    Text("语音草稿", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    Text(if (food) "添加美食" else voice.op.title, style = MaterialTheme.typography.titleLarge)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!food) CreamField(
                    name, { name = it }, singleLine = true, label = { Text("清单名称") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (voice.op != ChoiceOp.CREATE) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        book.groups.forEach { group ->
                            CreamChip(name == group.name, { name = group.name }, label = { Text(group.name) })
                        }
                    }
                }
                if (voice.op in listOf(ChoiceOp.ADD, ChoiceOp.CHECK, ChoiceOp.UNCHECK)) {
                    CreamField(
                        draft, { draft = it }, maxLines = 4, label = { Text(if (food) "菜名或店名" else "物品名称") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(review.hint, style = MaterialTheme.typography.bodyMedium,
                    color = if (review.next == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(enabled = review.next != null, onClick = { review.next?.let(onConfirm) },
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(when (voice.op) {
                    ChoiceOp.OPEN -> "打开"
                    ChoiceOp.RESET -> "确认重置"
                    else -> "确认保存"
                })
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } }
    )
}

@Composable
private fun ChoiceRow(
    name: String, food: Boolean, packed: Boolean, picked: Boolean,
    onToggle: () -> Unit, onLink: () -> Unit, onEdit: () -> Unit, onDisable: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val action = if (food) Modifier.clickable(onClick = onEdit)
            else Modifier.toggleable(packed, role = Role.Checkbox, onValueChange = { onToggle() })
        Row(Modifier.weight(1f).then(action).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!food) CheckMark(packed)
            else if (picked) MemoGlyph(MemoIcon.TICK, 18.dp, c.tertiary)
            else Box(Modifier.size(7.dp).background(c.outlineVariant, CircleShape))
            Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                color = if (packed) c.onSurfaceVariant else if (picked) c.tertiary else c.onSurface,
                textDecoration = if (packed) TextDecoration.LineThrough else TextDecoration.None)
        }
        IconButton(onClick = onLink, modifier = Modifier
            .testTag(if (food) "meal_trip_$name" else "bag_location_$name")
            .semantics { contentDescription = if (food) "把${name}加到旅行" else "查找${name}的位置" }) {
            if (food) MemoGlyph(MemoIcon.CALENDAR, 20.dp, c.primary) else SpotGlyph(SpotArt.PIN, 26.dp)
        }
        if (onDisable != null) TextButton(onClick = onDisable, modifier = Modifier
            .testTag("meal_disable_$name").semantics { contentDescription = "停用$name" }) {
            Text("停用", color = c.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
        IconButton(onClick = onEdit, modifier = Modifier.semantics { contentDescription = "编辑$name" }) {
            Canvas(Modifier.size(20.dp)) {
                val s = size.width / 20
                drawLine(c.onSurfaceVariant, Offset(s*4, s*14), Offset(s*14, s*4), 3*s)
                drawLine(c.onSurfaceVariant, Offset(s*15, s*3), Offset(s*16, s*2), 3*s)
                drawCircle(c.onSurfaceVariant, s*.9f, Offset(s*2.4f, s*15.6f))
                drawLine(c.onSurfaceVariant, Offset(s*9, s*17), Offset(s*17, s*17), 1.6f*s, StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun ChoiceEditor(
    food: Boolean, isList: Boolean, old: String?, names: List<String>,
    beforeField: @Composable () -> Unit = {},
    onClose: () -> Unit, onSave: (String?) -> Unit,
) {
    val noun = if (isList) "清单" else if (food) "美食" else "物品"
    val limit = if (isList) 12 else 36
    var draft by rememberSaveable { mutableStateOf(old.orEmpty()) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val text = draft.trim()
    val duplicate = text != old && text in names
    val valid = text.isNotEmpty() && !duplicate
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("删除$noun？") },
            text = { Text(if (isList) "「$old」里的所有物品也会一起删除。" else "确定要移除「$old」吗？") },
            confirmButton = { TextButton(onClick = { onSave(null) }) { Text("确认删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text((if (old != null) "编辑" else if (isList) "新建" else "添加") + noun) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                beforeField()
                CreamField(
                    draft, { if (it.length <= limit) draft = it }, singleLine = true, isError = duplicate,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (food) "菜名或店名" else noun + "名称") },
                    placeholder = { Text(if (isList) "例如，周末露营" else if (food) "例如，巷口的小馄饨" else "例如，充电宝") },
                    supportingText = { Text(if (duplicate) "这个名字已经有了" else "${draft.length} / $limit") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (valid) onSave(text) })
                )
                if (old != null) TextButton(onClick = { deleting = true }) {
                    Text("删除$noun", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(text) }, enabled = valid) { Text("保存") } },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } }
    )
}
