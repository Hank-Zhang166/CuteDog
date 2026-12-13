package com.cutedog.app.life

import android.content.Context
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.*

private enum class Change { NEW_LIST, RENAME_LIST, NEW_ITEM, EDIT_ITEM }

@Composable
internal fun ChoicePage(food: Boolean, examples: ChoiceBook) {
    val context = LocalContext.current
    val storageKey = if (food) "menus" else "bags"
    val prefs = remember(context) { context.getSharedPreferences("daily_choices", Context.MODE_PRIVATE) }
    var stored by remember(storageKey) {
        val saved = prefs.getString(storageKey, null)
        mutableStateOf(if (saved == null) examples else runCatching { ChoiceBook.decode(saved) }.getOrNull())
    }
    val book = stored
    if (book == null) {
        Box(Modifier.padding(horizontal = 18.dp)) {
            EmptyNote("暂时无法读取", "原来的内容已经保留，请稍后重新打开。")
        }
        return
    }
    fun save(next: ChoiceBook) {
        stored = next
        prefs.edit().putString(storageKey, next.encode()).apply()
    }
    val c = MaterialTheme.colorScheme
    val group = book.current
    var change by rememberSaveable { mutableStateOf<Change?>(null) }
    var edited by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tabs = rememberScrollState()
            LaunchedEffect(book.groups.size) { tabs.scrollTo(0) }
            Row(Modifier.weight(1f).horizontalScroll(tabs), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                book.groups.forEach { tab ->
                    val active = tab == group
                    FilterChip(
                        selected = active,
                        onClick = { if (!active) save(book.copy(selected = tab.name)) },
                        label = { Text(tab.name, maxLines = 1) }, shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.primary, selectedLabelColor = c.onPrimary,
                            containerColor = c.surface
                        )
                    )
                }
            }
            if (!food) IconButton(
                onClick = { change = Change.NEW_LIST },
                modifier = Modifier.semantics { contentDescription = "新建清单" }
            ) { MemoGlyph(MemoIcon.ADD, tint = c.primary) }
        }
        if (group == null) {
            EmptyNote("下次去哪儿？", "为一次出门建一张清单，下次还能接着用。")
            Button(onClick = { change = Change.NEW_LIST }) { Text("新建清单") }
        } else key(group.name) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                item {
                    if (food) FoodPanel(group) { save(book.update(group.draw())) }
                    else PackPanel(group, { change = Change.RENAME_LIST }) { save(book.update(it)) }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (food) "我的菜单" else "要带的东西",
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { change = Change.NEW_ITEM }) {
                            MemoGlyph(MemoIcon.ADD, 18.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(if (food) "加美食" else "加物品")
                        }
                    }
                }
                if (group.items.isEmpty()) item {
                    EmptyNote(if (food) "这顿想吃什么？" else "清单还是空的",
                        if (food) "加上爱吃的菜和常去的店，让糯米帮你挑。" else "点「加物品」，把容易忘记的东西记下来。")
                }
                itemsIndexed(group.items, key = { _, name -> "row:$name" }) { index, name ->
                    val top = if (index == 0) 19.dp else 0.dp
                    val end = if (index == group.items.lastIndex) 19.dp else 0.dp
                    Column(Modifier.background(c.surface, RoundedCornerShape(top, top, end, end))) {
                        ChoiceRow(name, food, name in group.packed, name == group.draws.lastOrNull(),
                            onToggle = { save(book.update(group.toggle(name))) },
                            onEdit = { edited = name; change = Change.EDIT_ITEM })
                        if (index != group.items.lastIndex) HorizontalDivider(
                            Modifier.padding(horizontal = 16.dp), color = c.outlineVariant.copy(alpha = .58f)
                        )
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
                !isList -> save(book.update(group.edit(old, value)))
                value == null -> save(book.removeCurrent())
                else -> save(book.update(group.copy(name = value)))
            }
            change = null
        }
    }
}

@Composable
private fun ChoiceRow(
    name: String, food: Boolean, packed: Boolean, picked: Boolean,
    onToggle: () -> Unit, onEdit: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val action = if (food) Modifier.clickable(onClick = onEdit)
            else Modifier.toggleable(packed, role = Role.Checkbox, onValueChange = { onToggle() })
        Row(Modifier.weight(1f).then(action).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!food) Checkbox(checked = packed, onCheckedChange = null)
            else if (picked) MemoGlyph(MemoIcon.TICK, 18.dp, c.tertiary)
            else Box(Modifier.size(7.dp).background(c.outlineVariant, CircleShape))
            Text(name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                color = if (packed) c.onSurfaceVariant else if (picked) c.tertiary else c.onSurface,
                textDecoration = if (packed) TextDecoration.LineThrough else TextDecoration.None)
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
private fun ChoiceEditor(
    food: Boolean, isList: Boolean, old: String?, names: List<String>,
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
                OutlinedTextField(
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
