package com.cutedog.app.life

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cutedog.app.ui.MemoGlyph
import com.cutedog.app.ui.MemoIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun TripPhotos(
    store: TripStore, tokens: List<String>, busy: Boolean = false, remove: ((String) -> Unit)? = null
) {
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    // Consistent three-column thumbnails even when a stop has just one photo.
    Column(Modifier.fillMaxWidth().testTag("trip_photos"), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for ((row, photos) in tokens.chunked(TRIP_PHOTO_COLUMNS).withIndex()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                for ((column, token) in photos.withIndex()) key(token) {
                    val label = "截图 ${row * TRIP_PHOTO_COLUMNS + column + 1}"
                    Box(Modifier.weight(1f).heightIn(min = 64.dp).aspectRatio(1.3f)
                        .clip(RoundedCornerShape(13.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(enabled = !busy, onClickLabel = "查看$label") { viewing = token }
                        .semantics { contentDescription = label }) {
                        Strip(store, token, 0, true, Modifier.fillMaxSize())
                        if (remove != null) IconButton(
                            onClick = { remove(token) }, enabled = !busy,
                            modifier = Modifier.align(Alignment.TopEnd).semantics { contentDescription = "移除$label" }
                        ) {
                            Box(Modifier.size(27.dp).background(Color.Black.copy(alpha = .66f), CircleShape),
                                contentAlignment = Alignment.Center) {
                                MemoGlyph(MemoIcon.CLOSE, 16.dp, Color.White)
                            }
                        }
                    }
                }
                repeat(TRIP_PHOTO_COLUMNS - photos.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    val index = tokens.indexOfFirst { it == viewing }
    if (index >= 0) Dialog(onDismissRequest = { viewing = null },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().background(Color(0xFF231C19)).safeDrawingPadding()
                .testTag("trip_gallery")) {
                val token = tokens[index]
                var enlarged by rememberSaveable(token) { mutableStateOf(false) }
                val controls = ButtonDefaults.textButtonColors(contentColor = Color.White)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1} / ${tokens.size}", Modifier.weight(1f))
                    TextButton({ enlarged = !enlarged }, colors = controls) { Text(if (enlarged) "还原" else "放大") }
                    TextButton({ viewing = null }, colors = controls) { Text("关闭") }
                }
                key(token) {
                    val sizes by produceState<List<Pair<Int, Int>>?>(null) {
                        value = withContext(Dispatchers.IO) { runCatching { store.strips(token) }.getOrDefault(emptyList()) }
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()
                        .pointerInput(token) { detectTapGestures(onDoubleTap = { enlarged = !enlarged }) },
                        contentAlignment = Alignment.Center) {
                        val parts = sizes
                        val width = maxWidth * if (enlarged) 2 else 1
                        when {
                            parts == null -> CircularProgressIndicator(color = Color.White)
                            parts.isEmpty() -> Text("截图暂时无法打开")
                            else -> Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                                // Load only the visible strips, even for a full itinerary in one scrolling screenshot.
                                LazyColumn(Modifier.width(width).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                                    itemsIndexed(parts) { i, size ->
                                        val height = (width * (size.second.toFloat() / size.first)).coerceIn(1.dp, 12000.dp)
                                        Strip(store, token, i, false, Modifier.fillMaxWidth().height(height))
                                    }
                                }
                            }
                        }
                    }
                }
                if (tokens.size > 1) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ viewing = tokens[index - 1] }, enabled = index > 0, colors = controls) {
                        Text("上一张")
                    }
                    TextButton({ viewing = tokens[index + 1] }, enabled = index < tokens.lastIndex, colors = controls) {
                        Text("下一张")
                    }
                }
            }
        }
    }
}

@Composable
private fun Strip(store: TripStore, token: String, index: Int, thumb: Boolean, modifier: Modifier) {
    val bitmap by produceState<Result<androidx.compose.ui.graphics.ImageBitmap>?>(null, token, index, thumb) {
        value = withContext(Dispatchers.IO) {
            runCatching { requireNotNull(store.image(token, index, thumb)).asImageBitmap() }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap?.getOrNull()
        when {
            image != null -> Image(image, null, Modifier.fillMaxSize().testTag(if (thumb) "trip_thumbnail" else "trip_strip_$index"),
                contentScale = if (thumb) ContentScale.Crop else ContentScale.FillBounds)
            bitmap != null -> Text("无法显示", style = MaterialTheme.typography.bodySmall)
            else -> CircularProgressIndicator(Modifier.size(20.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        }
    }
}
