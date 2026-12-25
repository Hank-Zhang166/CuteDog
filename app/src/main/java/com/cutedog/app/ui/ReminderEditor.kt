package com.cutedog.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.data.Reminder
import com.cutedog.app.life.MemoVoice
import com.cutedog.app.reminder.ReminderDraftParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderEditor(
    original: Reminder?,
    saving: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (Reminder) -> Unit,
    onDelete: (Reminder) -> Unit,
    initialTitle: String = "",
    initialDueAt: Long? = null,
    voice: MemoVoice? = null,
) {
    val savingNow by rememberUpdatedState(saving)
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !savingNow }
    )
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            value = System.currentTimeMillis()
        }
    }
    val zone = ZoneId.systemDefault()
    val nextHour = (now / 60_000L + 60L) * 60_000L
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val tonight = today.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
    val tomorrow = today.plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

    var title by rememberSaveable { mutableStateOf(original?.title ?: initialTitle.take(200)) }
    var details by rememberSaveable { mutableStateOf(original?.details.orEmpty()) }
    var dueAt by rememberSaveable { mutableLongStateOf(original?.dueAt ?: initialDueAt ?: nextHour) }
    var needsTime by rememberSaveable { mutableStateOf(voice != null && initialDueAt == null) }
    var lead by rememberSaveable { mutableStateOf((original?.leadMinutes ?: 0).toString()) }
    var repeat by rememberSaveable { mutableStateOf(original?.repeat ?: "none") }
    var priority by rememberSaveable { mutableIntStateOf(original?.priority ?: 2) }
    var category by rememberSaveable { mutableStateOf(original?.category ?: "生活") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteConfirm by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }

    val draft = remember(title, now, zone) {
        if (voice == null) ReminderDraftParser.parse(title, now, zone) else null
    }
    val titleFocus = remember { FocusRequester() }
    val detailsFocus = remember { FocusRequester() }
    val fieldShape = RoundedCornerShape(16.dp)

    fun save() {
        if (savingNow) return
        val minutes = lead.toIntOrNull()
        error = when {
            title.isBlank() -> "请给事项起个名字。"
            needsTime -> "请先选择提醒时间。"
            dueAt <= System.currentTimeMillis() && dueAt != original?.dueAt -> "请选择将来的提醒时间。"
            minutes == null || minutes !in 0..10080 -> "提前量应在 0 到 10080 分钟之间。"
            category.isBlank() -> "请填写分类。"
            else -> null
        }
        if (error != null) {
            if (minutes == null || minutes !in 0..10080 || category.isBlank()) expanded = true
            if (title.isBlank()) titleFocus.requestFocus()
            return
        }
        val base = original ?: Reminder(title = title.trim(), dueAt = dueAt)
        val changedTime = base.dueAt != dueAt
        onSave(base.copy(
            title = title.trim(), details = details.trim(), dueAt = dueAt,
            leadMinutes = requireNotNull(minutes), repeat = repeat, priority = priority,
            category = category.trim(), snoozedUntil = 0,
            anchorDay = if (changedTime) 0 else base.anchorDay,
            anchorTime = if (changedTime) "" else base.anchorTime,
            timeZoneId = if (changedTime) zone.id else base.timeZoneId,
        ))
    }

    ModalBottomSheet(
        onDismissRequest = { if (!savingNow) onDismiss() },
        sheetState = sheet,
        sheetMaxWidth = 620.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surface,
        contentColor = colors.onSurface,
        scrimColor = colors.scrim.copy(alpha = .32f),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                modifier = Modifier.padding(top = 2.dp), width = 36.dp, color = colors.outlineVariant
            )
        },
    ) {
        // The sheet owns a separate focus manager from the list behind it.
        val focus = LocalFocusManager.current
        val tallScreen = LocalConfiguration.current.screenHeightDp >= 600
        LaunchedEffect(sheet.currentValue) {
            if (sheet.currentValue == SheetValue.Expanded && tallScreen &&
                original == null && title.isEmpty() && !savingNow) titleFocus.requestFocus()
        }

        fun chooseTime(value: Long) {
            focus.clearFocus()
            dueAt = value
            needsTime = false
            error = null
        }

        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            // Keep the save action reachable in landscape, with large fonts and the IME open.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (voice != null) {
                        LifeObject(LifeSection.MEMO, 46.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        if (voice != null) "确认语音备忘录" else if (original == null) "记一件小事" else "编辑事项",
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge
                    )
                    TextButton(
                        enabled = !saving,
                        onClick = {
                            focus.clearFocus()
                            scope.launch {
                                sheet.hide()
                                if (!sheet.isVisible && !savingNow) onDismiss()
                            }
                        }
                    ) { Text("取消") }
                }
                if (voice?.eventAt != null && title == initialTitle && !needsTime) {
                    Row(Modifier.fillMaxWidth().creamCard(20.dp)
                        .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer)))
                        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("提醒时间" to dueAt, "事项时间" to voice.eventAt).forEachIndexed { index, (label, value) ->
                            if (index == 1) {
                                MemoGlyph(MemoIcon.NEXT, 22.dp, colors.secondary)
                                Spacer(Modifier.width(16.dp))
                            }
                            val date = Instant.ofEpochMilli(value).atZone(zone)
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                                Text(date.format(clockFormat), style = MaterialTheme.typography.headlineMedium,
                                    color = colors.primary)
                                Text(date.format(DateTimeFormatter.ofPattern("M 月 d 日")), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (dueAt > voice.eventAt)
                        Text("提醒晚于事项时间，请核对。", color = colors.error)
                } else if (voice != null) {
                    Text(when {
                        needsTime && voice.needsTime -> "提醒时间不够明确或已经过去，请重新选择。"
                        needsTime -> "选一个提醒时间，保存后才会提醒你。"
                        else -> "核对内容和提醒时间，保存后才会提醒你。"
                    }, color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                }
                CreamField(
                    title, { title = it.take(200); error = null },
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocus).testTag("reminder_title"),
                    label = { Text("标题（必填）") }, placeholder = { Text("明天下午三点给老师发邮件") },
                    singleLine = true, enabled = !saving, shape = fieldShape,
                    leadingIcon = { MemoGlyph(MemoIcon.FLAG, 20.dp, colors.secondary) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { detailsFocus.requestFocus() })
                )
                // Parsing is advisory. Neither the text nor the date changes until the user accepts.
                if (draft != null) {
                    Surface(
                        onClick = { title = draft.title; chooseTime(draft.dueAt) },
                        modifier = Modifier.fillMaxWidth().testTag("reminder_accept_time"),
                        enabled = !saving, shape = fieldShape,
                        color = colors.primaryContainer, contentColor = colors.onPrimaryContainer
                    ) {
                        Row(
                            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("识别到 ${formatTime(draft.dueAt)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text("采用", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                CreamField(
                    details, { details = it.take(10000) },
                    modifier = Modifier.fillMaxWidth().focusRequester(detailsFocus).testTag("reminder_details"),
                    label = { Text("备注（选填）") }, minLines = 1, maxLines = 4,
                    enabled = !saving, shape = fieldShape
                )
                Column(Modifier.fillMaxWidth().creamCard(18.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reminder_time")
                            .clickable(enabled = !saving) { focus.clearFocus(); picking = true },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("提醒时间", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            Text(if (needsTime) "请选择时间" else formatTime(dueAt), style = MaterialTheme.typography.titleMedium)
                        }
                        Text("自选时间", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val choices = listOf("1 小时后" to nextHour, "今晚" to tonight, "明早" to tomorrow)
                        choices.forEachIndexed { index, (label, time) ->
                            val active = !needsTime && time / 60_000L == dueAt / 60_000L &&
                                choices.indexOfFirst { it.second == time } == index
                            val available = time > now
                            Surface(
                                selected = active,
                                onClick = { chooseTime(time) },
                                modifier = Modifier.weight(1f).testTag("reminder_time_$index"),
                                enabled = available && !saving, shape = RoundedCornerShape(13.dp),
                                color = if (active) colors.primary else colors.surfaceVariant,
                                contentColor = when {
                                    active -> colors.onPrimary
                                    !available -> colors.onSurfaceVariant.copy(alpha = .55f)
                                    else -> colors.onSurface
                                }
                            ) {
                                Column(
                                    Modifier.heightIn(min = 52.dp).padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelSmall)
                                    Text(Instant.ofEpochMilli(time).atZone(zone).format(clockFormat),
                                        style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }

                val urgency = when (priority) { 1 -> "低"; 3 -> "重要"; else -> "普通" }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("reminder_options")
                        .clickable(enabled = !saving) { focus.clearFocus(); expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("更多设置", style = MaterialTheme.typography.titleMedium)
                        Text(
                            listOf(category, urgency, repeatLabel(repeat), if (lead == "0") "准时" else "提前 ${lead} 分钟").joinToString(" · "),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant
                        )
                    }
                    Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
                if (original != null && original.repeat != "none") {
                    Text(
                        "修改将应用于后续整组提醒。只完成这一次，请在列表勾选「完成本次」。",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CreamField(
                            category, { category = it.take(24); error = null },
                            modifier = Modifier.fillMaxWidth().testTag("reminder_category"),
                            label = { Text("分类") }, singleLine = true, shape = fieldShape, enabled = !saving
                        )
                        Text("优先级", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to "低", 2 to "普通", 3 to "重要").forEach { (value, label) ->
                                CreamChip(priority == value, { priority = value }, label = { Text(label) }, enabled = !saving)
                            }
                        }
                        Text("重复方式", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("none", "daily", "weekly", "monthly").forEach { value ->
                                CreamChip(repeat == value, { repeat = value }, label = { Text(repeatLabel(value)) }, enabled = !saving)
                            }
                        }
                        CreamField(
                            lead, { lead = it.filter(Char::isDigit).take(5); error = null },
                            modifier = Modifier.fillMaxWidth().testTag("reminder_lead"),
                            label = { Text("提前提醒（分钟，0 为准时）") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                            shape = fieldShape, enabled = !saving
                        )
                        Text(
                            "精确提醒需要系统授权。未授权时会采用系统允许的非精确提醒，重启后恢复未完成事项。",
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant
                        )
                    }
                }
                if (original != null) {
                    TextButton(
                        onClick = { focus.clearFocus(); deleteConfirm = true },
                        enabled = !saving, modifier = Modifier.testTag("reminder_delete")
                    ) { Text("删除这件事项", color = colors.error) }
                }
            }

            error?.let {
                Text(
                    it, color = colors.error, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Button(
                onClick = { save() }, enabled = !saving,
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 52.dp)
                    .coffeeButton(18.dp).testTag("reminder_save"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent, contentColor = colors.onPrimary,
                    disabledContainerColor = Color.Transparent, disabledContentColor = colors.onPrimary
                )
            ) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = colors.onPrimary, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (saving) "正在保存…" else "保存事项")
            }
        }
    }
    if (picking) ReminderDateTimePicker(dueAt, onDismiss = { picking = false }) { millis ->
        dueAt = millis
        needsTime = false
        error = null
        picking = false
    }
    if (deleteConfirm && original != null) AlertDialog(
        onDismissRequest = { deleteConfirm = false },
        title = { Text("删除这件事项？") },
        text = { Text("对应提醒也会取消，此操作无法撤销。") },
        confirmButton = {
            TextButton(onClick = { deleteConfirm = false; onDelete(original) }, enabled = !saving) {
                Text("删除", color = colors.error)
            }
        },
        dismissButton = { TextButton(onClick = { deleteConfirm = false }) { Text("保留") } }
    )
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun ReminderDateTimePicker(dueAt: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val selected = Instant.ofEpochMilli(dueAt).atZone(zone)
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    DisposableEffect(day, context) {
        val date = day?.let(LocalDate::parse)
        val picker = if (date == null) {
            DatePickerDialog(context, { _, y, m, d ->
                day = LocalDate.of(y, m + 1, d).toString()
            }, selected.year, selected.monthValue - 1, selected.dayOfMonth)
        } else {
            TimePickerDialog(context, { _, h, m ->
                val time = date.atTime(h, m)
                if (zone.rules.getValidOffsets(time).isEmpty()) {
                    context.message("所选时间处于夏令时跳转空档，请选择其他时间。")
                    onDismiss()
                } else onPick(time.atZone(zone).toInstant().toEpochMilli())
            }, selected.hour, selected.minute, true)
        }
        picker.setOnCancelListener { onDismiss() }
        picker.show()
        onDispose { picker.dismiss() }
    }
}
