package com.cutedog.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.cutedog.app.life.*
import com.cutedog.app.pet.PetSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

/** Each shortcut uses the same editors and stores as the full pages. */
@Composable
internal fun HomeQuickEntry(section: LifeSection, now: ZonedDateTime, open: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val today = now.toLocalDate()
    when (section) {
        LifeSection.CYCLE -> {
            val dates = remember { DateBook(context) }
            val records = remember { runCatching { dates.cycles }.getOrNull() }
            if (records == null) return QuickReadError(close)
            fun save(entry: CycleRecord, remove: Boolean) {
                val rest = dates.cycles.filterNot { it.id == entry.id }
                dates.cycles = if (remove) rest else (rest + entry).sortedByDescending { it.start }
                close()
            }
            CycleEditor(today, records.firstOrNull { it.includes(today) }, today, records, null, close,
                { save(it, false) }, { save(it, true) })
        }
        LifeSection.ANNIVERSARY -> {
            val dates = remember { DateBook(context) }
            val dog = remember { PetSettings(context).name }
            AnniversaryEditor(null, today, dog, null, null, close, { mark ->
                val current = runCatching { dates.marks }.getOrNull()
                if (current == null) context.message("日期暂时无法读取，未改动原记录。")
                else dates.marks = current + mark
                close()
            }, {})
        }
        LifeSection.ITEMS -> {
            val store = remember { ItemStore.get(context) }
            var error by remember { mutableStateOf(false) }
            val rows by produceState<List<ItemSpot>?>(null, store) {
                try { value = withContext(Dispatchers.IO) { store.list() } }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { error = true }
            }
            if (error) QuickReadError(close)
            rows?.let { ItemEditor(store, null, it) { close() } }
        }
        LifeSection.CHECKLIST -> QuickPacking(close)
        LifeSection.FOOD -> HomeMeal(now, open, close)
        LifeSection.TRIP, LifeSection.MEMO -> Unit
    }
}

@Composable
private fun QuickReadError(close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("暂时无法打开") },
        text = { Text("原有记录已保留，请稍后重试。") },
        confirmButton = { TextButton(onClick = close) { Text("知道了") } })
}

@Composable
private fun QuickPacking(close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("daily_choices", 0) }
    val original by rememberSaveable { mutableStateOf(prefs.getString("bags", null)) }
    val book = remember(original) {
        runCatching { original?.let { ChoiceBook.decode(it) } ?: packingIdeas }.getOrNull()
    } ?: return QuickReadError(close)
    var selected by rememberSaveable { mutableStateOf(book.selected) }
    val current = book.groups.find { it.name == selected }
    val create = current == null
    val names = current?.items ?: book.groups.map { it.name }
    key(create) {
        ChoiceEditor(false, create, null, names, beforeField = {
            if (book.groups.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val ordered = book.groups.sortedByDescending { it.name == book.selected }
                    for (list in ordered) {
                        FilterChip(selected == list.name, onClick = { selected = list.name }, label = { Text(list.name) })
                    }
                    FilterChip(create, onClick = { selected = null }, label = { Text("＋ 新清单") })
                }
            }
        }, onClose = close) { name ->
            if (name != null) {
                if (prefs.getString("bags", null) != original) {
                    context.message("清单已更新，请重新选择。")
                } else {
                    val next = if (current == null) book.create(name)
                        else book.copy(selected = current.name).update(current.edit(null, name))
                    prefs.edit().putString("bags", next.encode()).apply()
                    context.message(if (current == null) "已新建「$name」" else "已加入「${current.name}」")
                }
            }
            close()
        }
    }
}

@Composable
private fun HomeMeal(now: ZonedDateTime, open: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    var ticket by rememberSaveable { mutableIntStateOf(0) }
    var dish by rememberSaveable { mutableStateOf<String?>(null) }
    var planning by rememberSaveable { mutableStateOf(false) }
    if (planning && dish != null) {
        MealToTrip(requireNotNull(dish), mealAt(now.hour)) { planning = false }
        return
    }
    // Persist the selected dish and its visible answer in the same main-thread turn.
    // Recomposition, screen rotation and re-opening the full menu must not draw twice.
    LaunchedEffect(ticket) {
        if (result != null) return@LaunchedEffect
        result = try {
            dish = null
            ChoiceVoice(ChoiceOp.DRAW, mealAt(now.hour), page = "food").drawOnce(context, now)
                .also { dish = it.dish }.text
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { "菜单暂时无法读取，原有记录已保留。" }
    }
    AlertDialog(onDismissRequest = close, modifier = Modifier.testTag("home_meal_result"),
        icon = { LifeObject(LifeSection.FOOD, 76.dp) },
        title = { Text(mealAt(now.hour) + " · 糯米抽签") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(result ?: "正在抽签…", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = open) { Text("查看菜单") }
                    if (dish != null) TextButton(onClick = { planning = true }, modifier = Modifier.testTag("home_meal_trip")) {
                        Text("加到旅行")
                    }
                }
            }
        },
        confirmButton = { Button(onClick = close) { Text("知道啦") } },
        dismissButton = { TextButton(onClick = { result = null; ticket++ }, enabled = result != null) { Text("再抽一次") } })
}
