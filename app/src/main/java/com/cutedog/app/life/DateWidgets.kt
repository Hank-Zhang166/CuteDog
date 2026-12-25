package com.cutedog.app.life

import com.cutedog.app.ui.CreamButton

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.cutedog.app.ui.coffeeButton
import com.cutedog.app.ui.CreamSwitch
import com.cutedog.app.ui.creamCard
import com.cutedog.app.ui.message
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val dateLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")
internal val dayLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")

@Composable
internal fun dateToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = LocalDate.now() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            today = LocalDate.now()
        }
    }
    return today
}

@Composable
internal fun DatePaper(
    letter: Boolean, active: Boolean = false,
    heading: @Composable ColumnScope.() -> Unit, actions: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .35f
    val wash = if (letter) Color(0xFFEFB657) else Color(0xFFDD8776)
    val edge = lerp(colors.surface, wash, if (dark) .15f else .23f)
    val turn by animateFloatAsState(if (active) 30f else 0f,
        spring(dampingRatio = .65f, stiffness = 180f), label = "花瓣轻转")
    Column(Modifier.fillMaxWidth().creamCard(26.dp)
        .background(Brush.linearGradient(listOf(colors.surfaceBright, colors.surface, edge)))
        .drawWithCache {
            val seal = Offset(size.width - 57.dp.toPx(), 57.dp.toPx())
            val glow = Brush.radialGradient(listOf(wash.copy(alpha = .18f), Color.Transparent), seal, 110.dp.toPx())
            val line = Stroke(1.dp.toPx())
            onDrawBehind {
                drawRect(glow)
                drawCircle(wash.copy(alpha = .20f), 44.dp.toPx(), seal, style = line)
                drawCircle(Color.White.copy(alpha = if (dark) .10f else .68f), 42.dp.toPx(), seal, style = line)
            }
        }.animateContentSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp), content = heading)
            Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
                DateIllustration(letter, Modifier.graphicsLayer { rotationZ = turn })
            }
        }
        actions()
    }
}

@Composable
internal fun DateButton(text: String, modifier: Modifier = Modifier, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .965f else 1f, spring(.7f, 550f), label = "轻按")
    Button(onClick = click, interactionSource = source, shape = RoundedCornerShape(18.dp),
        modifier = modifier.heightIn(min = 48.dp).graphicsLayer { scaleX = scale; scaleY = scale }.coffeeButton(),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
        Text(text)
    }
}

@Composable
internal fun DayPicker(
    label: String, day: LocalDate, latest: LocalDate? = null,
    awaitingChoice: Boolean = false, change: (LocalDate) -> Unit
) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    CreamButton({ picking = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(label, Modifier.weight(1f))
        Text(if (awaitingChoice) "点选日期  ›" else day.format(dateLabel) + "  ›")
    }
    if (picking) {
        DisposableEffect(day, latest, context) {
            val dialog = DatePickerDialog(context, { _, y, m, d ->
                change(LocalDate.of(y, m + 1, d))
            }, day.year, day.monthValue - 1, day.dayOfMonth)
            if (latest != null) dialog.datePicker.maxDate =
                latest.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            dialog.setOnDismissListener { picking = false }
            dialog.show()
            onDispose { dialog.setOnDismissListener(null); dialog.dismiss() }
        }
    }
}

@Composable
internal fun DateReminderSwitch(label: String, detail: String, checked: Boolean, update: (Boolean) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(DateReminders.allowed(context)) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = DateReminders.allowed(context)
        if (allowed) update(true) else context.message("通知未开启，记录仍会保存在本机。")
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = DateReminders.allowed(context) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CreamSwitch(checked, { enable ->
                if (!enable || allowed) update(enable)
                else {
                    requested = true
                    if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
        }
        if ((checked || requested) && !allowed) TextButton({
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                .onFailure { context.message("请在系统设置中开启 CuteDog 通知。") }
        }) { Text("系统通知已关闭，前往设置") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateSheet(
    title: String, onClose: () -> Unit, onSave: () -> Unit, onDelete: (() -> Unit)?,
    error: String?, fields: @Composable ColumnScope.() -> Unit
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onClose, containerColor = colors.surface, sheetMaxWidth = 590.dp,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                fields()
                if (onDelete != null) TextButton({ confirming = true }) {
                    Text("删除记录", color = colors.error)
                }
            }
            if (error != null) Text(error, color = colors.error, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClose, Modifier.weight(1f)) { Text("取消") }
                DateButton("保存", Modifier.weight(2f), onSave)
            }
        }
    }
    if (confirming && onDelete != null) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("删除这条记录？") },
        text = { Text("删除后无法恢复。") },
        confirmButton = { TextButton(onDelete) { Text("删除", color = colors.error) } },
        dismissButton = { TextButton({ confirming = false }) { Text("保留") } }
    )
}

/** A folded letter with an embossed heart, or a pressed flower for the calendar. */
@Composable
internal fun DateIllustration(letter: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(70.dp)) {
        val s = size.minDimension
        val shadow = Color(0x2172452D)
        if (letter) {
            rotate(-9f) {
                val paper = Size(s * .9f, s * .59f)
                val corner = CornerRadius(s * .08f)
                drawRoundRect(shadow, Offset(.05f*s, .29f*s), paper, corner)
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFE2AC7C), Color(0xFFFFE2B8))),
                    Offset(.05f*s, .24f*s), paper, corner)
                fun fold(peak: Float, y: Float) = Path().apply {
                    moveTo(.06f*s, y*s)
                    lineTo(.5f*s, peak*s)
                    lineTo(.94f*s, y*s)
                    close()
                }
                drawPath(fold(.45f, .805f), Color(0xFFFFEBD2))
                drawPath(fold(.68f, .265f), shadow)
                drawPath(fold(.625f, .24f), Color(0xFFFFF3DE))
                drawPath(Path().apply {
                    moveTo(.5f*s, .72f*s)
                    cubicTo(.16f*s, .48f*s, .42f*s, .37f*s, .5f*s, .50f*s)
                    cubicTo(.58f*s, .37f*s, .84f*s, .48f*s, .5f*s, .72f*s)
                }, Color(0xFFAD5848))
            }
        } else {
            repeat(6) { i ->
                rotate(60f * i + 12f) {
                    val petal = Size(s * .34f, s * .47f)
                    drawOval(shadow, Offset(s * .33f, s * .07f), petal)
                    drawOval(Brush.verticalGradient(listOf(Color(0xFFFFE4CF), Color(0xFFC57261)), 0f, s * .51f),
                        Offset(s * .33f, s * .035f), petal)
                }
            }
            drawCircle(Color(0xFFBA6531), s * .145f)
            drawCircle(Color(0xFFFFD48F), s * .135f, Offset(.5f*s, .48f*s))
            drawCircle(Color(0xFFFFEDB9), s * .055f, Offset(.46f*s, .435f*s))
        }
    }
}
