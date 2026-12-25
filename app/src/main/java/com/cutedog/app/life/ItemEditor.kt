package com.cutedog.app.life

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.cutedog.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private class LocalImage : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String) = super.createIntent(context, input)
        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItemEditor(
    store: ItemStore, original: ItemSpot?, rows: List<ItemSpot>, voice: ItemVoice? = null,
    sample: DraftSample? = null, searchTerm: String = "",
    close: (changed: Boolean) -> Unit
) {
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable { mutableStateOf(voice?.name ?: original?.name ?: sample?.title ?: searchTerm) }
    var place by rememberSaveable { mutableStateOf(voice?.place ?: original?.place ?: sample?.detail.orEmpty()) }
    var keepPhoto by rememberSaveable { mutableStateOf(original?.hasPhoto == true) }
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraToken by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val recent = remember(rows, id) { rows.filterNot { it.id == id }.map { it.place }.distinct().take(5) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !busy })

    fun finish(save: Boolean = false, delete: Boolean = false) {
        if (busy) return
        if (save && (name.isBlank() || place.isBlank())) {
            error = "请写下物品和它的位置。"
            return
        }
        focus.clearFocus()
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (delete) store.delete(id)
                    if (save) store.save(id, name, place, keepPhoto, draft)
                    store.discardDraft(draft)
                }
                close(save || delete)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "暂时没能保存更改，请检查设备可用空间后重试。" }
            finally { busy = false }
        }
    }

    fun importPhoto(uri: Uri?, camera: String? = null) {
        error = null
        busy = true
        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    try { uri?.let(store::prepare) }
                    finally { if (camera != null) store.discardCamera(camera) }
                }
                if (next != null) {
                    val previous = draft
                    draft = next
                    keepPhoto = false
                    withContext(Dispatchers.IO) { store.discardDraft(previous) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "这张照片暂时打不开，请换一张本地照片。" }
            finally { busy = false }
        }
    }
    val album = rememberLauncherForActivityResult(remember { LocalImage() }) { uri ->
        if (uri != null) importPhoto(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val token = cameraToken
        cameraToken = null
        if (token != null) importPhoto(if (success) store.cameraUri(token) else null, token)
    }
    fun takePhoto() {
        val token = UUID.randomUUID().toString()
        cameraToken = token
        try { camera.launch(store.cameraUri(token)) }
        catch (_: Exception) {
            cameraToken = null
            error = "未能打开相机，可以从相册选照片。"
        }
    }
    fun removePhoto() {
        val previous = draft
        draft = null
        keepPhoto = false
        error = null
        scope.launch(Dispatchers.IO) { store.discardDraft(previous) }
    }

    val card = colors.surface.copy(alpha = 1f)
    ModalBottomSheet(onDismissRequest = { if (!busy) finish() }, sheetState = sheet, sheetMaxWidth = 620.dp,
        containerColor = card, contentColor = colors.onSurface, dragHandle = null,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)) {
        val nameFocus = remember { FocusRequester() }
        val placeFocus = remember { FocusRequester() }
        val editingFocus = LocalFocusManager.current
        val height = LocalWindowInfo.current.containerSize.height
        val tallScreen = with(LocalDensity.current) { height.toDp() >= 600.dp }
        LaunchedEffect(sheet.currentValue) {
            if (sheet.currentValue == SheetValue.Expanded && tallScreen && original == null &&
                draft == null && cameraToken == null) {
                if (name.isEmpty()) nameFocus.requestFocus()
                else if (place.isEmpty()) placeFocus.requestFocus()
            }
        }
        Column(Modifier.fillMaxWidth().background(card).imePadding()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .background(Brush.verticalGradient(listOf(lerp(card, colors.primaryContainer, .53f), card, card)))
                .padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 11.dp).size(36.dp, 4.dp)
                    .background(colors.secondary.copy(alpha = .28f), RoundedCornerShape(4.dp)))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (LocalDensity.current.fontScale < 1.5f) LifeObject(LifeSection.ITEMS, 54.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(when {
                            voice != null -> "语音草稿"
                            sample != null -> "请改成实际位置"
                            else -> "糯米的收纳柜"
                        }, style = MaterialTheme.typography.labelSmall, color = colors.secondary)
                        Text(when {
                            voice != null && original != null -> "确认更新位置"
                            voice != null -> "确认物品位置"
                            sample != null -> "套用位置示例"
                            original == null -> "记下位置"
                            else -> "编辑位置"
                        }, style = MaterialTheme.typography.titleLarge)
                    }
                    TextButton(enabled = !busy, onClick = { finish() }, modifier = Modifier.creamCard(24.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)) {
                        MemoGlyph(MemoIcon.CLOSE, 14.dp)
                        Spacer(Modifier.width(4.dp))
                        Text("取消")
                    }
                }
                if (voice != null && original != null) {
                    Text("上次放在${original.place}", color = colors.onSurfaceVariant)
                } else if (original == null && rows.any { it.name == name.trim() }) {
                    Text("已有同名记录，保存会新增一条。", color = colors.onSurfaceVariant)
                }
                CreamField(name, { name = it.take(64); error = null },
                    Modifier.fillMaxWidth().focusRequester(nameFocus), label = { Text("物品") },
                    leadingIcon = { SpotGlyph(SpotArt.TAG, 33.dp) },
                    placeholder = { Text("比如，护照") }, enabled = !busy, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { placeFocus.requestFocus() }))
                CreamField(place, { place = it.take(240); error = null },
                    Modifier.fillMaxWidth().focusRequester(placeFocus), label = { Text("放在哪里") },
                    leadingIcon = { SpotGlyph(SpotArt.PIN, 33.dp) },
                    placeholder = { Text("衣柜第二层，蓝色袋子里") }, enabled = !busy, maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { editingFocus.clearFocus() }))
                if (recent.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("最近", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        recent.forEach { previous ->
                            FilledTonalButton(enabled = !busy, onClick = {
                                place = previous
                                error = null
                                editingFocus.clearFocus()
                            }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                MemoGlyph(if (place == previous) MemoIcon.TICK else MemoIcon.CLOCK, 15.dp)
                                Spacer(Modifier.width(5.dp))
                                Text(previous, Modifier.widthIn(max = 170.dp), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().then(if (LocalQuietMotion.current) Modifier else Modifier.animateContentSize()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("位置照片", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(8.dp))
                        Text(if (keepPhoto || draft != null) "点照片可放大" else "选填",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                    if (keepPhoto || draft != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ItemPhoto(store, id, original?.updated ?: 0L, draft, name, Modifier.size(82.dp)
                                .clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant))
                            FilledTonalButton(onClick = ::removePhoto, enabled = !busy) {
                                MemoGlyph(MemoIcon.CLOSE, 16.dp)
                                Spacer(Modifier.width(4.dp))
                                Text("移除照片")
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PhotoSource(SpotArt.CAMERA, "拍照", !busy) {
                            editingFocus.clearFocus()
                            takePhoto()
                        }
                        PhotoSource(SpotArt.ALBUM, "从相册选", !busy) {
                            editingFocus.clearFocus()
                            try { album.launch("image/*") }
                            catch (_: Exception) { error = "未能打开相册，可以直接拍照。" }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(card).padding(horizontal = 20.dp, vertical = 12.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (original != null) FilledTonalButton(enabled = !busy, onClick = { confirm = true },
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.errorContainer,
                            contentColor = colors.onErrorContainer)) { Text("删除") }
                    Row(Modifier.weight(1f).heightIn(min = 54.dp).coffeeButton(22.dp)
                        .clickable(enabled = !busy, role = Role.Button) { finish(save = true) }
                        .padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp).background(colors.onPrimary, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center) { MemoGlyph(MemoIcon.TICK, 16.dp, colors.primary) }
                        Spacer(Modifier.width(8.dp))
                        Text("保存位置", color = colors.onPrimary, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("删除这条位置记录？") },
        text = { Text("「${original?.name}」的位置和附带的照片都会移除，手机相册不受影响。") },
        confirmButton = { TextButton(onClick = { confirm = false; finish(delete = true) }) {
            Text("删除", color = colors.error)
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("保留") } }
    )
}

@Composable
private fun RowScope.PhotoSource(art: SpotArt, title: String, enabled: Boolean, onClick: () -> Unit) {
    val warm = if (art == SpotArt.CAMERA) Color(0xFFDF975C) else Color(0xFF77A59F)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !LocalQuietMotion.current) .96f else 1f,
        spring(dampingRatio = .72f, stiffness = 660f), label = "选择位置照片")
    Row(Modifier.weight(1f).heightIn(min = 62.dp).graphicsLayer { scaleX = scale; scaleY = scale }.creamCard(19.dp)
        .background(Brush.linearGradient(listOf(warm.copy(alpha = .30f), Color.Transparent)))
        .clickable(interactions, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        SpotGlyph(art, if (LocalDensity.current.fontScale > 1.25f) 30.dp else 41.dp)
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.labelLarge)
    }
}

internal enum class SpotArt { TAG, PIN, CAMERA, ALBUM }

/** Tiny shelf objects, painted at the available density, with the same upper-left light as the cabinet. */
@Composable
internal fun SpotGlyph(art: SpotArt, side: Dp) {
    Canvas(Modifier.size(side)) {
        val unit = size.minDimension / 100f
        withTransform({ scale(unit, unit, Offset.Zero) }) {
            fun slab(x: Int, y: Int, w: Int, h: Int, radius: Int, lit: Long, shade: Long) {
                drawRoundRect(Brush.verticalGradient(listOf(Color(lit), Color(shade)), y.toFloat(), (y+h).toFloat()),
                    Offset(x.toFloat(), y.toFloat()), Size(w.toFloat(), h.toFloat()), CornerRadius(radius.toFloat()))
            }
            drawOval(Color(0x216D4026), Offset(14f, 81f), Size(73f, 11f))
            when (art) {
                SpotArt.TAG -> rotate(-26f, Offset(50f, 50f)) {
                    slab(19, 17, 61, 73, 17, 0xFFBC754C, 0xFF844527)
                    slab(19, 12, 61, 73, 17, 0xFFFFCB7D, 0xFFD07C40)
                    drawCircle(Color(0xFFA66337), 10f, Offset(49f, 26f))
                    drawCircle(Color(0xFFFFE7B5), 6f, Offset(49f, 26f))
                    slab(28, 42, 43, 28, 6, 0xFFFFF9DD, 0xFFF4D8A8)
                    slab(34, 48, 30, 4, 2, 0xFFB07D5A, 0xFF966146)
                    slab(34, 58, 21, 4, 2, 0xFFCDAA84, 0xFFAD7750)
                }
                SpotArt.PIN -> {
                    val pin = Path().apply {
                        moveTo(50f, 89f)
                        cubicTo(39f, 89f, 15f, 57f, 15f, 39f)
                        cubicTo(15f, -5f, 85f, -5f, 85f, 39f)
                        cubicTo(85f, 57f, 61f, 89f, 50f, 89f)
                    }
                    drawPath(pin, Brush.radialGradient(listOf(Color(0xFFFFC39A), Color(0xFFE67959),
                        Color(0xFFA23B27)), Offset(32f, 20f), 70f))
                    drawCircle(Color(0xFFB44F35), 17f, Offset(50f, 39f))
                    drawCircle(Color(0xFFFFEACD), 13f, Offset(50f, 41f))
                    drawArc(Color(0x9CFFF1DD), 203f, 55f, false, Offset(23f, 14f), Size(54f, 49f),
                        style = Stroke(4f, cap = StrokeCap.Round))
                }
                SpotArt.CAMERA -> {
                    slab(17, 16, 21, 17, 6, 0xFFFBCE8C, 0xFF905130)
                    slab(5, 25, 90, 62, 16, 0xFFC79567, 0xFF7A4327)
                    slab(5, 21, 90, 60, 16, 0xFFFFE6BB, 0xFFD59858)
                    slab(5, 42, 90, 32, 6, 0xFFC67849, 0xFFA45334)
                    slab(69, 27, 18, 9, 4, 0xFFFFFFFF, 0xFFF6EDCA)
                    drawCircle(Color(0xFF74472E), 26f, Offset(48f, 55f))
                    drawCircle(Color(0xFFFFE7B6), 25f, Offset(48f, 51f))
                    drawCircle(Color(0xFF493B33), 20f, Offset(48f, 51f))
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF92CEC9), Color(0xFF304244)),
                        Offset(42f, 43f), 21f), 15f, Offset(48f, 51f))
                    drawCircle(Color.White.copy(alpha = .86f), 4f, Offset(43f, 45f))
                }
                SpotArt.ALBUM -> {
                    slab(7, 22, 39, 25, 8, 0xFFFFD083, 0xFFC27F40)
                    slab(7, 30, 85, 56, 11, 0xFFDEA65C, 0xFF98602C)
                    rotate(9f, Offset(50f, 50f)) {
                        slab(20, 10, 63, 65, 7, 0xFFFFFCF1, 0xFFF3E2CF)
                        slab(26, 16, 51, 46, 5, 0xFF72ADBB, 0xFFCDE4D4)
                        drawCircle(Color(0xFFFFE494), 7f, Offset(40f, 28f))
                        drawPath(Path().apply {
                            moveTo(26f, 49f)
                            lineTo(39f, 39f)
                            lineTo(48f, 46f)
                            lineTo(63f, 31f)
                            lineTo(77f, 45f)
                            lineTo(77f, 62f)
                            lineTo(26f, 62f)
                            close()
                        }, Color(0xFF497771))
                    }
                    slab(6, 50, 89, 38, 10, 0xFFFFDB8C, 0xFFDB9147)
                    slab(13, 51, 72, 3, 2, 0xFFFFF4CC, 0xFFFFEAA6)
                    slab(36, 63, 29, 10, 4, 0xFFFFEEC9, 0xFFFFDC9E)
                }
            }
        }
    }
}
