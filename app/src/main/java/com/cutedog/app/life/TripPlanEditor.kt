package com.cutedog.app.life

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val exactDate = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.CHINA)
private val shortDate = DateTimeFormatter.ofPattern("MM.dd", Locale.CHINA)

internal fun TripPlan.rangeText(): String = if (start == end) start.format(exactDate)
    else start.format(exactDate) + " — " + end.format(if (start.year == end.year) shortDate else exactDate)

@Composable
internal fun TripTextField(
    title: String, hint: String, text: String, tag: String, enabled: Boolean,
    lines: Int = 1, trailing: (@Composable () -> Unit)? = null, change: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        OutlinedTextField(text, change, modifier = Modifier.fillMaxWidth().testTag(tag)
            .semantics { contentDescription = title }, enabled = enabled,
            placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) },
            trailingIcon = trailing, textStyle = MaterialTheme.typography.bodyLarge,
            shape = RoundedCornerShape(14.dp), singleLine = lines == 1,
            minLines = if (lines == 1) 1 else 2, maxLines = lines,
            keyboardOptions = KeyboardOptions(imeAction = if (lines == 1) ImeAction.Next else ImeAction.Default),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outline.copy(alpha = .55f),
                focusedBorderColor = colors.primary, unfocusedContainerColor = colors.surfaceBright,
                focusedContainerColor = colors.surfaceBright))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanEditor(
    previous: TripPlan?, plans: List<TripPlan>, stops: List<TripStop>, store: TripStore,
    draft: TripPlanDraft?, close: () -> Unit, saved: (TripPlan?) -> Unit
) {
    var title by rememberSaveable { mutableStateOf((previous?.name ?: draft?.name).orEmpty()) }
    var start by rememberSaveable { mutableStateOf(previous?.start ?: draft?.start) }
    var end by rememberSaveable { mutableStateOf(previous?.end ?: draft?.end) }
    var choosingEnd by rememberSaveable { mutableStateOf(start != null && end == null) }
    var removing by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val c = MaterialTheme.colorScheme
    val name = title.trim()
    val from = start
    val to = end
    val invalid = when {
        name != previous?.name && plans.any { it.name == name } -> "已有同名旅行，请换一个名字。"
        from != null && to != null && stops.any { it.date !in from..to } ->
            "请包含已有行程的日期（${stops.first().date.format(exactDate)} 至 ${stops.last().date.format(exactDate)}），或先修改站点日期。"
        else -> null
    }
    val ready = !busy && name.isNotEmpty() && from != null && to != null && invalid == null
    fun commit(delete: Boolean) {
        if (busy || (!delete && !ready)) return
        busy = true
        focus.clearFocus()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (delete) {
                        store.deleteTrip(requireNotNull(previous).name)
                        null
                    } else {
                        TripPlan(name, requireNotNull(from), requireNotNull(to)).also {
                            store.savePlan(previous?.name, it)
                        }
                    }
                }
                saved(result)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "保存失败，请检查名称和日期后重试。" }
            finally { busy = false; removing = false }
        }
    }

    ModalBottomSheet(onDismissRequest = { if (!busy) close() }, containerColor = c.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !busy }), dragHandle = null) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 17.dp, vertical = 8.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (draft != null) "确认语音旅行" else if (previous == null) "新建旅行" else "编辑旅行",
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close, enabled = !busy) { Text("取消") }
                }
                TripTextField("旅行名称", "例如，厦门之行", title, "trip_plan_name", !busy) {
                    title = it.take(40); error = null
                }
                val today = remember { LocalDate.now() }
                val firstMonth = remember { YearMonth.of(1900, 1) }
                fun monthOf(date: LocalDate) = (date.year - 1900) * 12 + date.monthValue - 1
                val pages = rememberPagerState(initialPage = monthOf(from ?: today).coerceIn(0, 2411)) { 201 * 12 }
                fun moveMonth(index: Int) {
                    focus.clearFocus()
                    scope.launch { pages.animateScrollToPage(index.coerceIn(0, pages.pageCount - 1)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    for (second in listOf(false, true)) {
                        val chosen = choosingEnd == second
                        val date = if (second) to else from
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                            .background(if (chosen) c.primaryContainer else c.surfaceVariant.copy(alpha = .5f))
                            .testTag(if (second) "trip_plan_end" else "trip_plan_start")
                            .clickable(enabled = !busy, role = Role.Button) {
                                choosingEnd = second && from != null
                                moveMonth(monthOf(date ?: from ?: today))
                            }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(if (second) "结束日期" else "开始日期",
                                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                            Text(date?.format(exactDate) ?: "选择日期", style = MaterialTheme.typography.titleMedium,
                                color = if (chosen) c.primary else c.onSurface)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = { moveMonth(pages.currentPage - 1) }, enabled = pages.currentPage > 0,
                        modifier = Modifier.semantics { contentDescription = "上个月" }) {
                        Box(Modifier.rotate(180f)) { MemoGlyph(MemoIcon.NEXT, 20.dp) }
                    }
                    val month = firstMonth.plusMonths(pages.currentPage.toLong())
                    Text("${month.year}年${month.monthValue}月", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { moveMonth(pages.currentPage + 1) }, enabled = pages.currentPage < pages.pageCount - 1,
                        modifier = Modifier.semantics { contentDescription = "下个月" }) {
                        MemoGlyph(MemoIcon.NEXT, 20.dp)
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    "一二三四五六日".forEach { weekday ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(weekday.toString(), style = MaterialTheme.typography.labelSmall, color = c.secondary)
                        }
                    }
                }
                HorizontalPager(pages, verticalAlignment = Alignment.Top) { page ->
                    TripMonth(firstMonth.plusMonths(page.toLong()), from, to, today, !busy) { date ->
                        focus.clearFocus()
                        error = null
                        if (!choosingEnd || from == null || date < from) {
                            start = date
                            end = null
                            choosingEnd = true
                        } else {
                            end = date
                            choosingEnd = false
                        }
                    }
                }
                if (previous != null) TextButton(onClick = { removing = true }, enabled = !busy) {
                    Text("删除整趟旅行", color = c.error)
                }
            }
            val message = invalid ?: error
            Text(message ?: when {
                from == null -> "先选开始日期，再选结束日期。"
                to == null -> "选择结束日期，当天往返可以再点一次同一天。"
                else -> "共 ${to.toEpochDay() - from.toEpochDay() + 1} 天 · ${stops.size} 站"
            }, style = MaterialTheme.typography.bodySmall, color = if (message == null) c.secondary else c.error,
                modifier = Modifier.padding(vertical = 9.dp))
            TripPrimary("保存旅行", Modifier.fillMaxWidth().testTag("trip_plan_save"), enabled = ready) { commit(false) }
        }
    }
    if (removing && previous != null) AlertDialog(onDismissRequest = { if (!busy) removing = false },
        title = { Text("删除整趟旅行？") },
        text = { Text("「${previous.name}」里的 ${stops.size} 站行程和截图都会删除，无法撤销。") },
        dismissButton = { TextButton(onClick = { removing = false }, enabled = !busy) { Text("取消") } },
        confirmButton = { TextButton(onClick = { commit(true) }, enabled = !busy) {
            Text("确认删除", color = c.error)
        } })
}

@Composable
private fun TripMonth(
    month: YearMonth, start: LocalDate?, end: LocalDate?, today: LocalDate,
    enabled: Boolean, onSelect: (LocalDate) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val offset = month.atDay(1).dayOfWeek.value - 1
    Column(Modifier.fillMaxWidth()) {
        repeat(6) { week ->
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(7) { weekday ->
                    val number = week * 7 + weekday - offset + 1
                    if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                    else {
                        val date = month.atDay(number)
                        val selected = date == start || date == end
                        val connected = start != null && end != null && start != end && date in start..end
                        Box(Modifier.weight(1f).heightIn(min = 44.dp)
                            .testTag("trip_calendar_$date")
                            .semantics { contentDescription = date.format(tripDateLabel) }
                            .clickable(enabled = enabled, role = Role.Button) { onSelect(date) },
                            contentAlignment = Alignment.Center) {
                            if (connected) {
                                val side = if (date == start) Alignment.CenterEnd else Alignment.CenterStart
                                Box(Modifier.align(side).fillMaxWidth(if (selected) .5f else 1f)
                                    .height(34.dp).background(c.primaryContainer.copy(alpha = .7f)))
                            }
                            Box(Modifier.size(36.dp).then(when {
                                selected -> Modifier.background(c.primary, CircleShape)
                                date == today -> Modifier.border(1.dp, c.primary, CircleShape)
                                else -> Modifier
                            }), contentAlignment = Alignment.Center) {
                                Text(number.toString(), style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) c.onPrimary else c.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}
