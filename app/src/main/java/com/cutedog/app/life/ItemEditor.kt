package com.cutedog.app.life

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.MemoGlyph
import com.cutedog.app.ui.MemoIcon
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
    store: ItemStore, original: ItemSpot?, rows: List<ItemSpot>, close: (changed: Boolean) -> Unit
) {
    val id = rememberSaveable { original?.id ?: UUID.randomUUID().toString() }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var place by rememberSaveable { mutableStateOf(original?.place.orEmpty()) }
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

    ModalBottomSheet(onDismissRequest = { if (!busy) finish() }, sheetState = sheet, sheetMaxWidth = 620.dp,
        containerColor = colors.surface, contentColor = colors.onSurface) {
        val nameFocus = remember { FocusRequester() }
        val placeFocus = remember { FocusRequester() }
        val editingFocus = LocalFocusManager.current
        val height = LocalWindowInfo.current.containerSize.height
        val tallScreen = with(LocalDensity.current) { height.toDp() >= 600.dp }
        LaunchedEffect(sheet.currentValue) {
            if (sheet.currentValue == SheetValue.Expanded && tallScreen && original == null &&
                name.isEmpty() && draft == null && cameraToken == null) nameFocus.requestFocus()
        }
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (original == null) "记下位置" else "编辑位置", style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = { finish() }) { Text("取消") }
                }
                OutlinedTextField(name, { name = it.take(64); error = null },
                    Modifier.fillMaxWidth().focusRequester(nameFocus), label = { Text("物品") },
                    placeholder = { Text("比如，护照") }, enabled = !busy, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { placeFocus.requestFocus() }))
                OutlinedTextField(place, { place = it.take(240); error = null },
                    Modifier.fillMaxWidth().focusRequester(placeFocus), label = { Text("放在哪里") },
                    placeholder = { Text("衣柜第二层，蓝色袋子里") }, enabled = !busy, maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { editingFocus.clearFocus() }))
                if (recent.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("最近", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        recent.forEach { previous ->
                            SuggestionChip(enabled = !busy, onClick = { place = previous; error = null; editingFocus.clearFocus() },
                                label = { Text(previous, Modifier.widthIn(max = 170.dp), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis) })
                        }
                    }
                }
                if (keepPhoto || draft != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ItemPhoto(store, id, original?.updated ?: 0L, draft, name, Modifier.size(100.dp)
                            .clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant))
                        TextButton(onClick = ::removePhoto, enabled = !busy) { Text("移除照片") }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { editingFocus.clearFocus(); takePhoto() },
                        enabled = !busy, modifier = Modifier.weight(1f)) { Text("拍照") }
                    OutlinedButton(onClick = {
                        editingFocus.clearFocus()
                        try { album.launch("image/*") }
                        catch (_: Exception) { error = "未能打开相册，可以直接拍照。" }
                    }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("从相册选") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (original != null) TextButton(enabled = !busy, onClick = { confirm = true }) {
                    Text("删除", color = colors.error)
                }
                Button(onClick = { finish(save = true) }, enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                    MemoGlyph(MemoIcon.TICK, 18.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("保存位置")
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
