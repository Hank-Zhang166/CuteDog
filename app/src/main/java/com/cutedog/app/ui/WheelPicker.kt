package com.cutedog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Each wheel has one source of truth, including while coasting and after activity recreation. */
private class Wheel(val id: String, val label: String, val range: IntRange, val pager: PagerState) {
    val value: Int get() = (range.first + pager.currentPage).coerceIn(range)
    val weight: Float get() = if (id == "year") 1.55f else 1f
}

@Composable
private fun wheel(id: String, label: String, range: IntRange, initial: Int): Wheel {
    val last = range.last - range.first
    val pager = rememberPagerState(initialPage = initial.coerceIn(range) - range.first) { last + 1 }
    // A shorter month, a leap year or today's upper bound may remove the selected row.
    LaunchedEffect(last) {
        if (pager.currentPage > last) pager.scrollToPage(last)
    }
    return Wheel(id, label, range, pager)
}

@Composable
private fun WheelColumn(wheel: Wheel, rowHeight: Dp, adjacent: Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val quiet = LocalQuietMotion.current
    val scope = rememberCoroutineScope()
    val pager = wheel.pager
    fun move(index: Int) {
        scope.launch {
            if (quiet) pager.scrollToPage(index) else pager.animateScrollToPage(index)
        }
    }
    BoxWithConstraints(modifier) {
        // Keep four-digit years legible on narrow devices without clipping the digits.
        val cap = with(LocalDensity.current) { (maxWidth * (if (wheel.id == "year") .39f else .68f)).toSp() }
        val font = minOf(21f, cap.value, with(LocalDensity.current) { (rowHeight * .7f).toSp().value }).sp
        VerticalPager(
            state = pager,
            contentPadding = PaddingValues(vertical = rowHeight * adjacent),
            flingBehavior = PagerDefaults.flingBehavior(pager, pagerSnapDistance = PagerSnapDistance.atMost(10)),
            modifier = Modifier.fillMaxWidth().height(rowHeight * (2 * adjacent + 1))
                .testTag("wheel_" + wheel.id).semantics {
                    contentDescription = wheel.label
                    stateDescription = "${wheel.value} ${wheel.label}"
                    val range = wheel.range
                    if (range.first < range.last) {
                        progressBarRangeInfo = ProgressBarRangeInfo(wheel.value.toFloat(),
                            range.first.toFloat()..range.last.toFloat(), range.last - range.first - 1)
                        setProgress { target ->
                            val index = target.roundToInt().coerceIn(range) - range.first
                            if (index == pager.currentPage) false else { move(index); true }
                        }
                    }
                }
        ) { page ->
            val selected = page == pager.currentPage
            Box(Modifier.fillMaxSize().clickable { move(page) }.clearAndSetSemantics {},
                contentAlignment = Alignment.Center) {
                Text((wheel.range.first + page).toString().padStart(2, '0'),
                    modifier = Modifier.graphicsLayer {
                        val distance = abs(page - pager.currentPage - pager.currentPageOffsetFraction)
                        alpha = (1f - .32f * distance).coerceIn(.20f, 1f)
                        if (!quiet) {
                            scaleX = (1f - .08f * distance).coerceAtLeast(.75f)
                            scaleY = (1f - .13f * distance).coerceAtLeast(.65f)
                        }
                    }, fontSize = font, lineHeight = font * 1.2f, maxLines = 1,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun WheelDialog(
    title: String, wheels: List<Wheel>, onDismiss: () -> Unit,
    subtitle: String = "", onConfirm: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.padding(horizontal = 10.dp).widthIn(max = 450.dp).fillMaxWidth()) {
            val compact = maxHeight < 460.dp
            val adjacent = if (compact) 1 else 2
            val rowHeight = if (maxHeight < 310.dp) 40.dp else 48.dp
            Column(Modifier.fillMaxWidth().creamCard(28.dp).padding(horizontal = 14.dp,
                vertical = if (compact) 8.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (this@BoxWithConstraints.maxHeight >= 310.dp) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f).semantics { heading() })
                        if (subtitle.isNotBlank() && !compact && LocalDensity.current.fontScale <= 1.35f)
                            Text(subtitle, color = c.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    wheels.forEach { wheel ->
                        Box(Modifier.weight(wheel.weight), contentAlignment = Alignment.Center) {
                            Text(wheel.label, color = c.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(c.surfaceVariant,
                    c.surface, c.surfaceVariant)), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().height(rowHeight).background(
                        Brush.linearGradient(listOf(c.primaryContainer, c.tertiaryContainer)),
                        RoundedCornerShape(15.dp)))
                    Row(Modifier.fillMaxWidth()) {
                        wheels.forEach { WheelColumn(it, rowHeight, adjacent, Modifier.weight(it.weight)) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onDismiss, Modifier.weight(1f).testTag("wheel_cancel")) { Text("取消") }
                    Button(onClick = onConfirm,
                        modifier = Modifier.weight(1.6f).heightIn(min = 48.dp).coffeeButton().testTag("wheel_confirm"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = c.onPrimary)) {
                        Text("确定")
                    }
                }
            }
        }
    }
}

private val weekday = DateTimeFormatter.ofPattern("M 月 d 日 · E", Locale.CHINA)

/** A date alone and a reminder date with time share the same month/day constraints. */
@Composable
internal fun DateWheelDialog(
    title: String, initial: LocalDate, latest: LocalDate? = null, time: LocalTime? = null,
    onDismiss: () -> Unit, onPick: (LocalDate, LocalTime?) -> Unit
) {
    val date = if (latest == null) initial else minOf(initial, latest)
    val year = wheel("year", "年", minOf(date.year, 1900)..(latest?.year ?: maxOf(date.year, 2100)), date.year)
    val lastMonth = if (latest != null && year.value == latest.year) latest.monthValue else 12
    val month = wheel("month", "月", 1..lastMonth, date.monthValue)
    val ym = YearMonth.of(year.value, month.value)
    val lastDay = if (latest != null && ym == YearMonth.from(latest)) latest.dayOfMonth else ym.lengthOfMonth()
    val day = wheel("day", "日", 1..lastDay, date.dayOfMonth)
    val selected = ym.atDay(day.value)
    val columns = listOf(year, month, day)
    if (time == null) {
        WheelDialog(title, columns, onDismiss, selected.format(weekday)) { onPick(selected, null) }
    } else {
        val hour = wheel("hour", "时", 0..23, time.hour)
        val minute = wheel("minute", "分", 0..59, time.minute)
        WheelDialog(title, columns + listOf(hour, minute), onDismiss, selected.format(weekday)) {
            onPick(selected, LocalTime.of(hour.value, minute.value))
        }
    }
}

@Composable
internal fun TimeWheelDialog(
    title: String, initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit
) {
    val hour = wheel("hour", "时", 0..23, initial.hour)
    val minute = wheel("minute", "分", 0..59, initial.minute)
    WheelDialog(title, listOf(hour, minute), onDismiss, "24 小时制") {
        onPick(LocalTime.of(hour.value, minute.value))
    }
}

@Composable
private fun WheelField(label: String, text: String, modifier: Modifier, enabled: Boolean, open: () -> Unit) {
    val focus = LocalFocusManager.current
    val c = MaterialTheme.colorScheme
    Surface(onClick = { focus.clearFocus(); open() }, enabled = enabled, modifier = modifier,
        color = c.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Text(text, style = MaterialTheme.typography.titleLarge, color = c.primary)
            }
            MemoGlyph(MemoIcon.NEXT, 18.dp, c.primary)
        }
    }
}

@Composable
internal fun HourField(label: String, hour: Int, modifier: Modifier, change: (Int) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    WheelField(label, hour.toString().padStart(2, '0') + ":00", modifier, true) { picking = true }
    if (picking) {
        val hours = wheel("hour", "整点", 0..23, hour)
        WheelDialog(label, listOf(hours), { picking = false }, "24 小时制") {
            change(hours.value)
            picking = false
        }
    }
}

internal fun leadLabel(minutes: Int) = if (minutes == 0) "准时" else buildString {
    append("提前")
    if (minutes >= 1440) append(" ${minutes / 1440} 天")
    if (minutes / 60 % 24 > 0) append(" ${minutes / 60 % 24} 小时")
    if (minutes % 60 > 0) append(" ${minutes % 60} 分钟")
}

@Composable
internal fun LeadField(minutes: Int, enabled: Boolean, change: (Int) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    WheelField("提前提醒", leadLabel(minutes), Modifier.fillMaxWidth().testTag("reminder_lead"), enabled) {
        picking = true
    }
    if (picking) {
        val days = wheel("day", "天", 0..7, minutes / 1440)
        val hours = wheel("hour", "小时", 0..(if (days.value == 7) 0 else 23), minutes / 60 % 24)
        val mins = wheel("minute", "分钟", 0..(if (days.value == 7) 0 else 59), minutes % 60)
        WheelDialog("提前提醒", listOf(days, hours, mins), { picking = false }, "最多提前 7 天") {
            change(days.value * 1440 + hours.value * 60 + mins.value)
            picking = false
        }
    }
}
