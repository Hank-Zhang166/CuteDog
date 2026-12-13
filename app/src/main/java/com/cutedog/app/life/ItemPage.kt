package com.cutedog.app.life

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutedog.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ItemPage() {
    val context = LocalContext.current
    val store = remember(context) { ItemStore.get(context) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var rows by remember { mutableStateOf<List<ItemSpot>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val scroll = rememberLazyListState()
    LaunchedEffect(revision) {
        failed = false
        try { rows = withContext(Dispatchers.IO) { store.list() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    LaunchedEffect(query, revision) {
        if (revision > 0 || query.isNotBlank()) scroll.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        if (failed) {
            EmptyNote("收纳柜暂时打不开", "请稍后再试，原来的记录会保留。")
            TextButton(onClick = { revision++ }) { Text("重新打开") }
            return@Column
        }
        val all = rows
        if (all == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        val shown = remember(all, query) { ItemSpot.search(all, query) }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(value = query, onValueChange = { query = it.take(100) }, singleLine = true,
                modifier = Modifier.weight(1f), placeholder = { Text("搜物品或位置", maxLines = 1) },
                shape = RoundedCornerShape(18.dp), leadingIcon = { MemoGlyph(MemoIcon.FIND) },
                colors = TextFieldDefaults.colors(unfocusedContainerColor = colors.surface,
                    focusedContainerColor = colors.surface, focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent),
                trailingIcon = if (query.isEmpty()) null else {
                    { IconButton(onClick = { query = "" },
                        modifier = Modifier.semantics { contentDescription = "清空搜索" }
                    ) { MemoGlyph(MemoIcon.CLOSE) } }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
            )
            Button(onClick = { focus.clearFocus(); editId = "" },
                modifier = Modifier.height(54.dp).coffeeButton(),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
                MemoGlyph(MemoIcon.ADD, 18.dp)
                Text("记位置")
            }
        }
        LazyColumn(state = scroll, contentPadding = PaddingValues(top = 6.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (query.isBlank()) item(key = "cabinet") {
                Row(Modifier.fillMaxWidth().creamCard().background(Brush.linearGradient(
                    listOf(colors.surface, colors.primaryContainer))).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (all.isEmpty()) "糯米的收纳柜" else "收好了 ${all.size} 件物品",
                            style = MaterialTheme.typography.titleLarge)
                        Text(if (all.isEmpty()) "比如，护照放在衣柜第二层的蓝色袋子里。" else "最近放好的排在前面",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    DrawerArt(Modifier.size(92.dp))
                }
            }
            if (shown.isEmpty() && query.isNotBlank()) item {
                EmptyNote("还没找到", "换个关键词，或者直接记下它的位置。")
            }
            items(shown, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().creamCard(18.dp).clickable(onClickLabel = "编辑位置") {
                    focus.clearFocus()
                    editId = row.id
                }.padding(13.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val thumb = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceVariant)
                    if (row.hasPhoto) ItemPhoto(store, row.id, row.updated, null, row.name, thumb)
                    else Box(thumb, contentAlignment = Alignment.Center) { DrawerArt(Modifier.size(48.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.name, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(row.place, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    MemoGlyph(MemoIcon.NEXT, 17.dp, colors.secondary)
                }
            }
            if (query.isBlank()) item {
                Text("物品和照片仅保存在这台设备上", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        editId?.let { id ->
            val original = all.find { it.id == id }
            if (id.isEmpty() || original != null) ItemEditor(store, original, all) { changed ->
                editId = null
                if (changed) {
                    query = ""
                    revision++
                }
            }
        }
    }
}

/** Small wooden cabinet, with a paper folder peeking out of the open bottom drawer. */
@Composable
private fun DrawerArt(modifier: Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 100f
        fun drawer(x: Int, y: Int, w: Int, h: Int, r: Int, top: Long, base: Long) {
            drawRoundRect(Brush.verticalGradient(listOf(Color(top), Color(base)), y*u, (y+h)*u),
                Offset(x*u, y*u), Size(w*u, h*u), CornerRadius(r*u))
        }
        drawOval(Color(0x2468351B), Offset(6*u, 84*u), Size(88*u, 10*u))
        drawer(12, 12, 76, 75, 8, 0xFFC68B59, 0xFF7D4424)
        drawer(9, 9, 82, 9, 4, 0xFFF4CE9D, 0xFFC38858)
        drawer(17, 21, 66, 25, 4, 0xFFFFDCB3, 0xFFDEA06E)
        drawer(17, 50, 66, 30, 4, 0xFF653D2E, 0xFFAC6A3A)
        drawer(23, 55, 54, 20, 3, 0xFFE1A453, 0xFFAE6234)
        drawer(30, 49, 40, 20, 2, 0xFFFEF6E4, 0xFFDEC4AC)
        drawer(19, 60, 62, 14, 3, 0xFF9AB5AC, 0xFF628176)
        drawer(11, 66, 78, 24, 5, 0xFFFFD7A5, 0xFFCC8251)
        for (y in listOf(31, 75)) {
            drawer(39, y + 1, 22, 7, 3, 0xFF83482B, 0xFF9B5833)
            drawer(40, y, 20, 5, 2, 0xFFFFF4C7, 0xFFCF8E3C)
        }
    }
}

@Composable
internal fun ItemPhoto(store: ItemStore, id: String, updated: Long, draft: String?, name: String, modifier: Modifier) {
    var expanded by remember(id, updated, draft) { mutableStateOf(false) }
    @Composable fun display(full: Boolean, frame: Modifier) {
        var failed by remember(id, updated, draft) { mutableStateOf(false) }
        val image by produceState<ImageBitmap?>(null, id, updated, draft) {
            value = null
            value = withContext(Dispatchers.IO) {
                try { store.photo(id, draft, if (full) ItemStore.MAX_SIDE else 256)?.asImageBitmap() }
                catch (_: Exception) { null }
            }
            failed = value == null
        }
        Box(frame, contentAlignment = Alignment.Center) {
            if (failed) Text(if (full) "这张照片暂时打不开" else "无预览",
                color = if (full) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
            image?.let { Image(it, "${name}的位置照片", Modifier.fillMaxSize(),
                contentScale = if (full) ContentScale.Fit else ContentScale.Crop) }
        }
    }
    display(false, modifier.clickable(onClickLabel = "查看大图") { expanded = true })
    if (expanded) Dialog(onDismissRequest = { expanded = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var zoom by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            display(true, Modifier.fillMaxSize().pointerInput(Unit) {
                detectTransformGestures { _, pan, scale, _ ->
                    zoom = (zoom * scale).coerceIn(1f, 5f)
                    val w = size.width * (zoom - 1f) / 2f
                    val h = size.height * (zoom - 1f) / 2f
                    offset = Offset((offset.x + pan.x).coerceIn(-w, w), (offset.y + pan.y).coerceIn(-h, h))
                }
            }.graphicsLayer {
                scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y
            })
            FilledTonalButton(onClick = { expanded = false }, Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                Text("关闭")
            }
        }
    }
}
