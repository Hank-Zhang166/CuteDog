package com.cutedog.app.life

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZonedDateTime

@Composable
internal fun LinkedReminder(label: String, tag: String, draft: (ZonedDateTime) -> MemoVoice) {
    val context = LocalContext.current
    TextButton(onClick = {
        if (!VoiceReview.open(context, draft(ZonedDateTime.now()))) context.message("暂时打不开备忘录，请重试。")
    }, modifier = Modifier.testTag(tag), contentPadding = PaddingValues(horizontal = 6.dp)) {
        MemoGlyph(MemoIcon.CLOCK, 17.dp)
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

@Composable
internal fun TravelPacking(plan: TripPlan, stops: List<TripStop>, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("daily_choices", 0) }
    val revision by DesktopUpdates.revision.collectAsState()
    val listName = tripListName(plan.name)
    val original = remember(revision) { prefs.getString("bags", null) }
    val book = remember(original) {
        runCatching { original?.let { ChoiceBook.decode(it) } ?: packingIdeas }.getOrNull()
    }
    if (book == null) {
        AlertDialog(onDismissRequest = close, title = { Text("暂时无法读取清单") },
            text = { Text("已保留原有记录，请稍后再试。") },
            confirmButton = { TextButton(onClick = close) { Text("知道了") } })
        return
    }
    val group = book.groups.find { it.name == listName }
    val suggestions = remember(plan, stops, group) { plan.packingIdeasFor(stops) - group?.items.orEmpty().toSet() }
    var excluded by rememberSaveable(plan.name) { mutableStateOf(arrayListOf<String>()) }
    val chosen = suggestions.filterNot { it in excluded }
    fun showBag() {
        close()
        if (!VoiceReview.open(context, ChoiceVoice(ChoiceOp.OPEN, listName)))
            context.message("请到「出门清单」查看「$listName」。")
    }
    AlertDialog(onDismissRequest = close, title = { Text("行李清单 · $listName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${plan.rangeText()} · ${plan.dayCount} 天", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                Text(when {
                    suggestions.isEmpty() -> "建议物品都在清单里了。"
                    group == null -> "根据行程和出行天数推荐。勾选后会在「出门清单」中新建这张清单。"
                    else -> "已有同名清单。仅补充勾选的物品，保留原有内容和打包进度。"
                }, style = MaterialTheme.typography.bodyMedium)
                if (group != null) TextButton(onClick = ::showBag, modifier = Modifier.testTag("trip_bag_open")) {
                    Text("查看清单 · 已装好 ${group.packed.size} / ${group.items.size}")
                    MemoGlyph(MemoIcon.NEXT, 16.dp)
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 256.dp)) {
                    items(suggestions, key = { it }) { item ->
                        val included = item !in excluded
                        Row(Modifier.fillMaxWidth().toggleable(included, role = Role.Checkbox, onValueChange = { add ->
                            excluded = ArrayList(if (add) excluded - item else excluded + item)
                        }).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(included, onCheckedChange = null)
                            Spacer(Modifier.width(12.dp))
                            Text(item)
                        }
                    }
                }
            }
        }, confirmButton = {
            if (suggestions.isNotEmpty()) Button(enabled = chosen.isNotEmpty(), modifier = Modifier.testTag("trip_bag_save"),
                onClick = {
                    if (prefs.getString("bags", null) != original) {
                        close()
                        context.message("清单刚刚更新，请重新选择。")
                    } else {
                        val next = book.include(listName, chosen).copy(selected = listName)
                        prefs.edit().putString("bags", next.encode()).apply()
                        showBag()
                    }
                }) { Text(if (group == null) "新建并加入 ${chosen.size} 件" else "补充 ${chosen.size} 件") }
        }, dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

/** Keep the current checklist and progress on screen. Only open the full item page on request. */
@Composable
internal fun PackingLocation(item: String) {
    val context = LocalContext.current
    val revision by DesktopUpdates.revision.collectAsState()
    var matches by remember(item) { mutableStateOf<List<ItemSpot>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(item, revision) {
        failed = false
        try {
            matches = withContext(Dispatchers.IO) {
                val all = ItemStore.get(context).list()
                val exact = all.filter { it.name.equals(item, ignoreCase = true) }
                exact.ifEmpty { all.filter { it.name.contains(item, ignoreCase = true) } }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val hits = matches.orEmpty()
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val c = MaterialTheme.colorScheme
        Column(Modifier.weight(1f)) {
            when {
                failed -> Text("暂时打不开收纳柜", color = c.error)
                matches == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                hits.isEmpty() -> Text("还没记过位置", style = MaterialTheme.typography.bodyMedium, color = c.secondary)
                else -> hits.take(2).forEach { hit ->
                    if (hit.name != item) Text(hit.name, style = MaterialTheme.typography.labelSmall, color = c.secondary)
                    Text(hit.place, style = MaterialTheme.typography.bodyMedium, color = c.primary)
                }
            }
        }
        TextButton(onClick = {
            if (!VoiceReview.open(context, ItemVoice(item))) context.message("暂时打不开物品位置。")
        }, modifier = Modifier.testTag("bag_details_$item")) {
            Text(if (matches != null && hits.isEmpty()) "去记录" else "查看物品")
            MemoGlyph(MemoIcon.NEXT, 15.dp)
        }
    }
}

/** Leave the meal screen and its draw history intact while the regular trip editor is open. */
@Composable
internal fun MealToTrip(dish: String, meal: String, close: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { TripStore.get(context) }
    val revision by DesktopUpdates.revision.collectAsState()
    var plans by remember { mutableStateOf<List<TripPlan>?>(null) }
    var stop by rememberSaveable { mutableStateOf<TripStop?>(null) }
    LaunchedEffect(revision) {
        try {
            val loaded = withContext(Dispatchers.IO) { store.plans() }
            plans = loaded
            if (loaded.size <= 1 && stop == null) stop = mealStop(dish, meal, loaded.firstOrNull(), LocalDate.now())
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            context.message("旅行档案暂时无法读取，请稍后再试。")
            close()
        }
    }
    val options = plans ?: return
    val seed = stop
    if (seed != null) {
        TripEditor(store, seed, options, null) { _, saved ->
            if (saved != null) context.message("已加入「${saved.trip}」")
            close()
        }
    } else {
        AlertDialog(onDismissRequest = close, title = { Text("把「$dish」加到哪趟旅行？") },
            text = {
                LazyColumn(Modifier.fillMaxWidth()) {
                    items(options, key = { it.name }) { plan ->
                        TextButton(onClick = { stop = mealStop(dish, meal, plan, LocalDate.now()) },
                            modifier = Modifier.fillMaxWidth().testTag("meal_plan_${plan.name}")) {
                            Column(Modifier.weight(1f)) {
                                Text(plan.name, style = MaterialTheme.typography.titleMedium)
                                Text(plan.rangeText(), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            MemoGlyph(MemoIcon.NEXT, 16.dp)
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = close) { Text("取消") } })
    }
}
