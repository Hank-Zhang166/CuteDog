package com.cutedog.app.life

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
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

private val itemSamples = listOf(
    DraftSample("护照", "衣柜第二层的蓝色文件袋"),
    DraftSample("备用钥匙", "玄关抽屉里的小铁盒"),
    DraftSample("充电宝", "书桌左侧的收纳盒"),
    DraftSample("耳机", "通勤包内侧拉链袋"),
    DraftSample("雨伞", "鞋柜旁边的挂钩"),
    DraftSample("保修卡", "书架最上层的资料夹"),
    DraftSample("围巾", "床下收纳箱的右侧"),
    DraftSample("备用眼镜", "床头柜第一层")
)

@Composable
internal fun ItemPage(voice: VoiceAction? = null) {
    val request = voice as? ItemVoice
    val context = LocalContext.current
    val store = remember(context) { ItemStore.get(context) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    // A voice update is an editor request, not a failed search for the new object.
    var query by rememberSaveable { mutableStateOf(request?.takeIf { it.place == null }?.name.orEmpty()) }
    var review by rememberSaveable { mutableStateOf(request?.place != null) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var sampleIndex by rememberSaveable { mutableIntStateOf(-1) }
    var searching by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<ItemSpot>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val scroll = rememberLazyListState()
    val desktopRevision by DesktopUpdates.revision.collectAsState()
    LaunchedEffect(revision, desktopRevision) {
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
            CreamButton(onClick = { revision++ }) { Text("重新打开") }
            return@Column
        }
        val all = rows
        if (all == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        val shown = remember(all, query) { ItemSpot.search(all, query) }
        val quiet = LocalQuietMotion.current
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CreamField(value = query, onValueChange = { query = it.take(100) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().onFocusChanged { searching = it.isFocused },
                placeholder = { Text("搜物品或位置", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { MemoGlyph(MemoIcon.FIND) },
                trailingIcon = if (query.isEmpty()) null else {
                    { IconButton(onClick = { query = "" },
                        modifier = Modifier.semantics { contentDescription = "清空搜索" }
                    ) { MemoGlyph(MemoIcon.CLOSE) } }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
            )
            Button(onClick = { focus.clearFocus(); editId = "" },
                modifier = Modifier.testTag("item_add").widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 60.dp).coffeeButton(20.dp),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = colors.onPrimary)) {
                MemoGlyph(MemoIcon.ADD, 22.dp)
                Spacer(Modifier.width(8.dp))
                Text("记位置", style = MaterialTheme.typography.titleMedium)
            }
        }
        LazyColumn(state = scroll, contentPadding = PaddingValues(top = 6.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!searching && query.isBlank()) item(key = "cabinet") {
                ShelfScene(all.size, all.count { it.hasPhoto })
            }
            if (query.isBlank() && !searching) item(key = "examples") {
                DraftShelf("items", itemSamples, initiallyOpen = all.isEmpty()) { index ->
                    focus.clearFocus()
                    sampleIndex = index
                    editId = ""
                }
            }
            if (shown.isEmpty() && query.isNotBlank() && !review) item(key = "no_match") {
                Row(Modifier.fillMaxWidth().creamCard().padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SpotGlyph(SpotArt.TAG, 56.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("没有匹配的物品", style = MaterialTheme.typography.titleMedium)
                        Text("可以换个地点或物品名再搜一次。", style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant)
                        CreamButton(onClick = { focus.clearFocus(); editId = "" }) {
                            MemoGlyph(MemoIcon.ADD, 18.dp)
                            Spacer(Modifier.width(4.dp))
                            Text("用搜索词新建")
                        }
                    }
                }
            }
            items(shown, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().then(if (quiet) Modifier else Modifier.animateItem(
                    fadeInSpec = tween(190), fadeOutSpec = tween(130)))
                    .creamCard(18.dp).clickable(onClickLabel = "编辑位置") {
                    focus.clearFocus()
                    editId = row.id
                }.padding(13.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val thumb = Modifier.size(64.dp).clip(RoundedCornerShape(17.dp))
                        .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainerLow)))
                    if (row.hasPhoto) ItemPhoto(store, row.id, row.updated, null, row.name, thumb)
                    else Box(thumb, contentAlignment = Alignment.Center) { SpotGlyph(SpotArt.TAG, 42.dp) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.name, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            SpotGlyph(SpotArt.PIN, 20.dp)
                            Text(row.place, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    MemoGlyph(MemoIcon.NEXT, 17.dp, colors.secondary)
                }
            }
            if (query.isBlank()) item {
                Text("物品和照片仅保存在这台设备上", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        // A unique exact match can be updated while retaining its photo. Never guess between namesakes.
        val matched = if (review) all.singleOrNull { it.name == request?.name } else null
        (if (review) matched?.id.orEmpty() else editId)?.let { id ->
            val original = all.find { it.id == id }
            if (id.isEmpty() || original != null) ItemEditor(store, original, all, request.takeIf { review },
                sample = itemSamples.getOrNull(sampleIndex),
                searchTerm = if (shown.isEmpty()) query.trim().take(64) else "") { changed ->
                editId = null
                sampleIndex = -1
                review = false
                if (changed) {
                    query = ""
                    revision++
                }
            }
        }
    }
}

@Composable
private fun ShelfScene(count: Int, photos: Int) {
    val colors = MaterialTheme.colorScheme
    val quiet = LocalQuietMotion.current
    var settled by remember { mutableStateOf(quiet) }
    LaunchedEffect(Unit) { settled = true }
    val rise by animateFloatAsState(if (settled) 1f else 0f, spring(dampingRatio = .7f, stiffness = 185f),
        label = "位置标记")
    Row(Modifier.fillMaxWidth().creamCard(25.dp).background(Brush.linearGradient(
        listOf(Color.Transparent, colors.primaryContainer, lerp(colors.primaryContainer, Color(0xFFDDA067), .35f))
    )).padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (count == 0) "糯米的收纳柜" else "收好了 $count 件物品", style = MaterialTheme.typography.titleLarge)
            Text(when {
                count == 0 -> "记下位置，还能附上照片。下次搜名字就能找到。"
                photos == 0 -> "最近放好的排在前面"
                else -> "$photos 件附有照片，轻点可放大。"
            }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Box(Modifier.size(100.dp).background(Brush.radialGradient(
            listOf(Color(0x60FFF6E2), Color.Transparent)))) {
            Box(Modifier.align(Alignment.BottomStart).graphicsLayer { rotationZ = -9f }) {
                SpotGlyph(SpotArt.ALBUM, 88.dp)
            }
            Box(Modifier.align(Alignment.TopEnd).graphicsLayer {
                rotationZ = 8f
                translationY = (rise - 1f) * 18.dp.toPx()
            }) { SpotGlyph(SpotArt.PIN, 47.dp) }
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
