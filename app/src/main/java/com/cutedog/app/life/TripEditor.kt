package com.cutedog.app.life

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime

private class LocalScreenshots : ActivityResultContracts.GetMultipleContents() {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private val modes = listOf("步行", "地铁", "公交", "打车", "骑行", "自驾", "高铁", "飞机", "轮渡")
private enum class Pick { DAY, START, END }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TripEditor(
    store: TripStore, original: TripStop, names: List<String>, review: Boolean,
    close: (changed: Boolean, saved: TripStop?) -> Unit
) {
    var row by rememberSaveable { mutableStateOf(original) }
    var picking by rememberSaveable { mutableStateOf<Pick?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var nameMenu by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !busy })
    fun update(value: TripStop) {
        row = value
        error = null
    }
    fun finish(save: Boolean = false, delete: Boolean = false) {
        if (busy) return
        if (save) {
            error = when {
                row.place.isBlank() -> "先写下地点或店名"
                row.trip.isBlank() -> "给这趟旅行起个名字吧"
                row.end != null && row.start == null -> "请先选择开始时间"
                row.end != null && row.start == row.end -> "开始和结束时间不能相同"
                row.place.length > 120 || row.transport.length > 100 || row.notes.length > 2000 ||
                    row.trip.length > 40 -> "内容过长，请精简后再保存"
                else -> null
            }
            if (error != null) return
        }
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when {
                        save -> row.validated().let { it.copy(id = store.save(it)) }
                        delete -> { store.delete(original.id, row.photos - original.photos.toSet()); null }
                        else -> { store.discardDrafts(row.photos - original.photos.toSet()); null }
                    }
                }
                close(save || delete, result)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "暂时没能保存更改，请检查存储空间或重新选择截图。" }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(remember { LocalScreenshots() }) { selected ->
        if (selected.isNotEmpty() && !busy) {
            busy = true
            error = null
            val remaining = TripStop.MAX_PHOTOS - row.photos.size
            val chosen = selected.distinct().take(remaining)
            scope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        chosen.mapNotNull { uri ->
                            try { store.prepare(uri) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { null }
                        }
                    }
                    row = row.copy(photos = row.photos + imported)
                    error = when {
                        imported.size < chosen.size -> "有图片未能导入，请换用本地截图或检查可用空间。"
                        chosen.size < selected.distinct().size -> "每站最多可加入 ${TripStop.MAX_PHOTOS} 张截图"
                        else -> null
                    }
                } finally { busy = false }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = { finish() }, sheetState = sheet, sheetMaxWidth = 620.dp,
        containerColor = colors.surface, contentColor = colors.onSurface, dragHandle = null,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)) {
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxWidth().background(colors.surface).imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .background(Brush.verticalGradient(listOf(lerp(colors.surface, colors.primaryContainer, .55f), colors.surface)))
                .padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 11.dp).size(36.dp, 4.dp)
                    .background(colors.secondary.copy(alpha = .30f), RoundedCornerShape(4.dp)))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        review -> "确认语音行程"
                        original.id > 0 -> "编辑这一站"
                        original.trip.isBlank() -> "新建旅行"
                        else -> "添加一站"
                    }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { finish() }, enabled = !busy) { Text("取消") }
                }
                CreamField(row.place, { update(row.copy(place = it.take(120))) },
                    Modifier.fillMaxWidth().testTag("trip_place"), enabled = !busy, singleLine = true,
                    leadingIcon = { SpotGlyph(SpotArt.PIN, 31.dp) }, label = { Text("地点或店名") },
                    placeholder = { Text("比如，沙坡尾的一家咖啡店") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                Box {
                    CreamField(row.trip, { update(row.copy(trip = it.take(40))) },
                        Modifier.fillMaxWidth().testTag("trip_name"), enabled = !busy, singleLine = true,
                        label = { Text("旅行名称") }, placeholder = { Text("比如，厦门三日游") },
                        trailingIcon = if (names.isEmpty()) null else {
                            { TextButton(enabled = !busy, onClick = { focus.clearFocus(); nameMenu = true }) {
                                Text("选择旅行")
                            } }
                        })
                    DropdownMenu(expanded = nameMenu, onDismissRequest = { nameMenu = false }) {
                        names.forEach { trip ->
                            DropdownMenuItem(text = { Text(trip) }, onClick = {
                                update(row.copy(trip = trip))
                                nameMenu = false
                            })
                        }
                    }
                }
                if (original.id > 0 && original.trip != row.trip.trim()) {
                    Text("保存后仅这一站会移至新旅行。整趟改名请到「我的旅行」。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else if (original.trip.isBlank() && row.trip.trim() in names) {
                    Text("这个名称已存在，保存会把这一站加入已有旅行。",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                CreamButton({ focus.clearFocus(); picking = Pick.DAY },
                    Modifier.fillMaxWidth().testTag("trip_date"), enabled = !busy) {
                    MemoGlyph(MemoIcon.CALENDAR, 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(row.date.format(tripDateLabel))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClockField("开始", row.start, Modifier.weight(1f).testTag("trip_start"), !busy) {
                        focus.clearFocus(); picking = Pick.START
                    }
                    ClockField(if (row.crossesMidnight) "次日结束" else "结束", row.end,
                        Modifier.weight(1f).testTag("trip_end"), !busy) {
                        focus.clearFocus(); picking = Pick.END
                    }
                }
                if (row.start != null || row.end != null) Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (row.crossesMidnight) Text("跨天行程", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    if (row.end != null) TextButton(enabled = !busy, onClick = { update(row.copy(end = null)) }) {
                        Text("清除结束")
                    }
                    TextButton(enabled = !busy, onClick = { update(row.copy(start = null, end = null)) }) {
                        Text("时间待定")
                    }
                }
                CreamField(row.transport, { update(row.copy(transport = it.take(100))) },
                    Modifier.fillMaxWidth().testTag("trip_transport"), enabled = !busy, singleLine = true,
                    label = { Text("怎么去 · 选填") }, placeholder = { Text("地铁 1 号线，出站步行 10 分钟") })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    modes.forEach { mode ->
                        CreamChip(selected = row.transport == mode, onClick = {
                            focus.clearFocus()
                            update(row.copy(transport = if (row.transport == mode) "" else mode))
                        }, label = { Text(mode) }, enabled = !busy)
                    }
                }
                CreamField(row.notes, { update(row.copy(notes = it.take(2000))) },
                    Modifier.fillMaxWidth().testTag("trip_notes"), enabled = !busy, minLines = 2, maxLines = 6,
                    label = { Text("备注 · 选填") }, placeholder = { Text("预约时间、入口、必点菜品…") })
                if (row.photos.isNotEmpty()) TripPhotos(store, row.photos, busy) { token ->
                    update(row.copy(photos = row.photos - token))
                    if (token !in original.photos) scope.launch(Dispatchers.IO) {
                        // The abandoned-draft sweep retries cleanup after a transient storage error.
                        runCatching { store.discardDrafts(listOf(token)) }
                    }
                }
                CreamButton(onClick = {
                    focus.clearFocus()
                    try { picker.launch("image/*") }
                    catch (_: Exception) { error = "没有可用的相册，请稍后再试。" }
                }, modifier = Modifier.fillMaxWidth().testTag("trip_attach"),
                    enabled = !busy && row.photos.size < TripStop.MAX_PHOTOS) {
                    SpotGlyph(SpotArt.ALBUM, 27.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(if (row.photos.isEmpty()) "加入截图或照片" else "继续添加  ${row.photos.size} / ${TripStop.MAX_PHOTOS}")
                }
                if (original.id > 0) TextButton(onClick = { confirm = true }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("trip_delete")) {
                    Text("删除这一站", color = colors.error)
                }
                Spacer(Modifier.height(2.dp))
            }
            Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 18.dp, vertical = 8.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 6.dp)) }
                TripPrimary("保存行程", Modifier.fillMaxWidth().testTag("trip_save"), !busy) {
                    focus.clearFocus(); finish(save = true)
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("删除这一站？") },
        text = { Text("「${original.place}」及附带的截图将从旅行计划里移除。") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
        confirmButton = { TextButton(onClick = { confirm = false; finish(delete = true) }) {
            Text("删除", color = colors.error)
        } })
    when (picking) {
        Pick.DAY -> DateWheelDialog("行程日期", row.date, onDismiss = { picking = null }) { date, _ ->
            update(row.copy(date = date)); picking = null
        }
        Pick.START -> TimeWheelDialog("开始时间", row.start ?: LocalTime.of(9, 0), { picking = null }) {
            update(row.copy(start = it)); picking = null
        }
        Pick.END -> TimeWheelDialog("结束时间", row.end ?: (row.start ?: LocalTime.of(9, 0)).plusHours(1),
            { picking = null }) {
            update(row.copy(start = row.start ?: LocalTime.of(9, 0), end = it)); picking = null
        }
        null -> Unit
    }
}

@Composable
private fun ClockField(
    label: String, time: LocalTime?, modifier: Modifier, enabled: Boolean, open: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = open, enabled = enabled, modifier = modifier,
        color = c.surfaceVariant, shape = RoundedCornerShape(17.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Text(time?.format(TripStop.clockFormat) ?: "选时间", color = c.primary,
                    style = MaterialTheme.typography.titleMedium)
            }
            MemoGlyph(MemoIcon.CLOCK, 19.dp, c.secondary)
        }
    }
}
