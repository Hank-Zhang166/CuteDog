package com.cutedog.app.life

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutedog.app.ui.*
import kotlinx.coroutines.*
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun TripExportButton(modifier: Modifier, open: () -> Unit) {
    val light = MaterialTheme.colorScheme.surface.luminance() > .35f
    val ink = if (light) Color(0xFF23594F) else Color(0xFFC1F2E3)
    val colors = if (light) listOf(Color(0xFFE9F5ED), Color(0xFFBBDDCF))
        else listOf(Color(0xFF35534B), Color(0xFF253E38))
    Row(modifier.heightIn(min = 52.dp).creamCard(18.dp).background(Brush.linearGradient(colors))
        .testTag("trip_export").clickable(role = Role.Button, onClick = open).padding(horizontal = 5.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(19.dp)) {
            val unit = size.width / 24
            fun stroke(x: Int, y: Int, x2: Int, y2: Int) =
                drawLine(ink, Offset(x * unit, y * unit), Offset(x2 * unit, y2 * unit), unit * 2, StrokeCap.Round)
            stroke(12, 3, 12, 15)
            stroke(7, 10, 12, 15)
            stroke(12, 15, 17, 10)
            stroke(3, 15, 3, 20)
            stroke(3, 20, 21, 20)
            stroke(21, 20, 21, 15)
        }
        Spacer(Modifier.width(5.dp))
        Text("导出长图", color = ink, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun TripExportDialog(store: TripStore, route: List<TripStop>, day: LocalDate, close: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val byDay = remember(route, day) { route.filter { it.date == day } }
    var oneDay by rememberSaveable { mutableStateOf(false) }
    var includePhotos by rememberSaveable { mutableStateOf(true) }
    val chosen = if (oneDay) byDay else route
    val photoCount = chosen.sumOf { it.photos.size }
    val attach = includePhotos && photoCount > 0
    val gallery = Build.VERSION.SDK_INT >= 29
    var fraction by remember { mutableStateOf(0f) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val locked = busy || pending != null

    fun runExport(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        fraction = 0f
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: OutOfMemoryError) { error = "图片过大，试试只导出一天，或关闭附带截图。" }
            catch (_: Exception) { error = "长图没有保存成功，请检查可用空间，或按天导出。" }
            finally { busy = false }
        }
    }

    // The system document picker may return a user-owned URI. Never delete it, even on failure.
    val picker = rememberLauncherForActivityResult(remember { ActivityResultContracts.CreateDocument("image/png") }) { uri ->
        val draft = pending
        pending = null
        if (draft != null) runExport {
            saved = withContext(Dispatchers.IO) {
                val file = File(app.cacheDir, draft)
                try {
                    if (uri != null) {
                        require(uri.scheme == ContentResolver.SCHEME_CONTENT && file.length() > 0)
                        file.inputStream().use { source ->
                            requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { dest ->
                                source.copyTo(dest, 65536)
                            }
                        }
                    }
                    uri
                } finally { file.delete() }
            }
        }
    }

    fun export() = runExport {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS", Locale.ROOT))
        val name = "CuteDog_$stamp.png"
        val write: suspend (OutputStream) -> Unit = { stream ->
            renderTripPng(store, chosen, attach, stream) {
                withContext(Dispatchers.Main.immediate) { fraction = it.coerceIn(0f, 1f) }
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            saved = withContext(Dispatchers.IO) { publishPng(app.contentResolver, name, write) }
        } else {
            // Render before asking for a destination, so a rendering error creates no empty document.
            var file: File? = null
            try {
                val draft = withContext(Dispatchers.IO) {
                    val temp = File.createTempFile("trip-export-", ".png", app.cacheDir)
                    file = temp
                    temp.outputStream().buffered(65536).use { write(it) }
                    temp.name
                }
                pending = draft
                picker.launch(name)
            } catch (e: Throwable) {
                pending = null
                withContext(NonCancellable + Dispatchers.IO) { file?.delete() }
                throw e
            }
        }
    }

    Dialog(onDismissRequest = { if (!locked) close() },
        properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = !locked,
            usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(18.dp).widthIn(max = 430.dp).fillMaxWidth().creamCard(28.dp)
            .verticalScroll(rememberScrollState()).padding(19.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val image = saved
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).background(colors.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (image == null) SpotGlyph(SpotArt.ALBUM, 36.dp)
                    else MemoGlyph(MemoIcon.TICK, 27.dp, colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(if (image == null) "导出长图" else "长图已保存", color = colors.onSurface,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.testTag(if (image == null) "trip_export_title" else "trip_export_success"))
                    Text(route.first().trip, color = colors.secondary, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (image == null) {
                Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportScope("整趟旅行", "${route.map { it.date }.distinct().size} 天 · ${route.size} 站",
                        "trip_export_all", !oneDay, !locked) { oneDay = false; error = null }
                    ExportScope("仅当前日期", "${day.monthValue}月${day.dayOfMonth}日 · ${byDay.size} 站",
                        "trip_export_day", oneDay, !locked && byDay.isNotEmpty()) { oneDay = true; error = null }
                }
                Row(Modifier.fillMaxWidth().testTag("trip_export_photos")
                    .toggleable(attach, enabled = !locked && photoCount > 0, role = Role.Switch,
                        onValueChange = { includePhotos = it; error = null }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("附带截图 · $photoCount 张", Modifier.weight(1f), color = colors.onSurface,
                        style = MaterialTheme.typography.titleSmall)
                    Switch(checked = attach, onCheckedChange = null, enabled = !locked && photoCount > 0)
                }
                Text(if (attach) "将包含所选行程的时间、地点、交通、备注和全部截图。分享前请核对票据、订单号等私密信息。"
                    else "将包含所选行程的时间、地点、交通和备注，不含截图。分享前请核对私密信息。",
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (busy) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    Text("正在生成长图 · ${(fraction * 100).toInt()}%", color = colors.secondary,
                        style = MaterialTheme.typography.labelMedium)
                }
            } else {
                Text(if (gallery) "可在系统相册的 CuteDog 相簿中查看。"
                    else "已保存到你选择的位置。", color = colors.onSurfaceVariant)
                val range = if (oneDay) "${day.monthValue}月${day.dayOfMonth}日" else "整趟旅行"
                Text("$range · ${chosen.size} 站" + if (attach) " · 含 $photoCount 张截图" else " · 不含截图",
                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
            error?.let { Text(it, modifier = Modifier.testTag("trip_export_error"), color = colors.error) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = close, enabled = !locked, modifier = Modifier.testTag("trip_export_close")) {
                    Text(if (image == null) "取消" else "完成")
                }
                if (image == null) {
                    TripPrimary(if (gallery) "保存到相册" else "选择保存位置",
                        Modifier.weight(1f).testTag("trip_export_save"), !locked && chosen.isNotEmpty()) { export() }
                } else {
                    TripPrimary("分享长图", Modifier.weight(1f).testTag("trip_export_share"), icon = MemoIcon.ARROW) {
                        try { sharePng(context, image) }
                        catch (_: Exception) { error = "暂时无法打开分享菜单，长图已保留。" }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportScope(title: String, info: String, tag: String, selected: Boolean, enabled: Boolean, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).testTag(tag)
        .background(if (selected) colors.primaryContainer else colors.surfaceVariant)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = choose)
        .padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface)
            Text(info, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}

@RequiresApi(29)
private suspend fun publishPng(
    resolver: ContentResolver, name: String, write: suspend (OutputStream) -> Unit
): Uri {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CuteDog/")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val item = requireNotNull(resolver.insert(
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
    var published = false
    try {
        requireNotNull(resolver.openOutputStream(item, "w")).buffered(65536).use { write(it) }
        currentCoroutineContext().ensureActive()
        val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        check(resolver.update(item, ready, null, null) == 1)
        published = true
        return item
    } finally {
        // This URI was freshly allocated above. Never delete a published photo or a picker URI.
        if (!published) runCatching {
            resolver.delete(item, MediaStore.Images.Media.IS_PENDING + "=1", null)
        }
    }
}

private fun sharePng(context: Context, image: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, image)
        clipData = ClipData.newRawUri("旅行长图", image)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "分享旅行长图"))
}
