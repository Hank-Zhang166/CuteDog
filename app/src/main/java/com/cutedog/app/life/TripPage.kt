package com.cutedog.app.life

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cutedog.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val tripMonthDayLabel = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
private val tripWeekdayLabel = DateTimeFormatter.ofPattern("E", Locale.CHINA)
internal val tripDateLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日 · E", Locale.CHINA)

private val ideas = listOf(
    TripDraft("植物园", start = LocalTime.of(8, 30), end = LocalTime.of(11, 30),
        transport = "地铁", notes = "提前预约，带上证件。把入口和路线截图放在这里。"),
    TripDraft("沙茶面馆", start = LocalTime.NOON, transport = "步行", notes = "点一碗招牌沙茶面"),
    TripDraft("海边骑行", start = LocalTime.of(16, 30), end = LocalTime.of(18, 0), transport = "骑行"),
    TripDraft("夜市", start = LocalTime.of(19, 0), transport = "公交", notes = "花生汤、海蛎煎、芋泥冰"),
    TripDraft("回酒店", start = LocalTime.of(21, 0), transport = "打车")
)

@Composable
internal fun TripPage(action: VoiceAction? = null) {
    val context = LocalContext.current
    val store = remember(context) { TripStore.get(context) }
    val opened = remember { ZonedDateTime.now() }
    val today = opened.toLocalDate()
    var followNext by rememberSaveable { mutableStateOf(action is TripQuery && action.day == null) }
    var requestedDay by rememberSaveable { mutableStateOf((action as? TripQuery)?.day) }
    var selectedTrip by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var review by rememberSaveable { mutableStateOf(action is TripDraft) }
    var editing by rememberSaveable { mutableStateOf<TripStop?>(null) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var stops by remember { mutableStateOf<List<TripStop>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(revision) {
        failed = false
        try {
            stops = withContext(Dispatchers.IO) {
                if (revision == 0) store.purgeAbandonedDrafts()
                store.list()
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (failed) {
        Column(Modifier.padding(20.dp)) {
            EmptyNote("暂时打不开旅行计划", "请稍后再试，原来的记录会保留。")
            CreamButton(onClick = { revision++ }) { Text("重新打开") }
        }
        return
    }
    val rows = stops
    if (rows == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }

    val next = remember(rows, followNext, opened) {
        if (followNext) rows.nextScheduledStop(opened) else null
    }
    val home = remember(action, selectedTrip, rows, opened) {
        if (action == null && selectedTrip == null) rows.homeStop(opened) else null
    }
    val anchor = next ?: home ?: rows.nearestTo(requestedDay ?: (action as? TripDraft)?.date ?: today)
    val name = selectedTrip?.takeIf { trip -> rows.any { it.trip == trip } } ?: anchor?.trip ?: "我的旅行"
    val route = remember(rows, name) { rows.filter { it.trip == name } }
    val dates = remember(route) { route.map { it.date }.distinct() }
    val day = requestedDay ?: selectedDay?.takeIf { it in dates } ?: next?.date ?: home?.date ?: route.nearestTo(today)?.date ?: today
    val shown = remember(route, day) { route.filter { it.date == day } }
    val otherTrips = remember(rows, day, name) {
        rows.filter { it.date == day && it.trip != name }.groupingBy { it.trip }.eachCount()
    }
    val list = rememberLazyListState()
    val unplanned = route.isEmpty()
    fun select(trip: String?, date: LocalDate?) {
        requestedDay = null
        followNext = false
        selectedTrip = trip
        selectedDay = date
    }
    fun add(at: LocalDate) { editing = TripStop(trip = name, date = at, place = "") }
    val highlighted = next ?: home
    LaunchedEffect(name, day, highlighted?.id) {
        // The cover, date rail and day summary precede the first stop.
        val index = shown.indexOfFirst { it.id == highlighted?.id }
        list.scrollToItem(if (index > 0) index + 3 else 0)
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("trip_timeline"), state = list,
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 14.dp)) {
            item("header") {
                TripPostcard(if (unplanned) "下一站，去哪里？" else name, route, dates) {
                    if (unplanned) add(day) else managing = true
                }
            }
            if (!unplanned) item("days") {
                DateRail((dates + day).distinct().sorted(), day, today, choose = { select(name, it) },
                    addDay = { add(maxOf(day, dates.last()).plusDays(1)) })
            }
            if (shown.isEmpty()) {
                if (requestedDay != null) item("query") {
                    Text("${day.format(tripMonthDayLabel)}还没安排行程", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
                }
                item("voice") {
                    Row(Modifier.padding(top = 16.dp, bottom = 8.dp).fillMaxWidth().creamCard(20.dp).padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SpotGlyph(SpotArt.PIN, 38.dp)
                        Column(Modifier.weight(1f)) {
                            Text("也可以直接告诉糯米", style = MaterialTheme.typography.titleMedium)
                            Text("“记个行程，明天下午两点到三点半，坐地铁去植物园。”", color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                item("summary") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(day.format(tripDateLabel), style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f))
                        Text("共 ${shown.size} 站", color = colors.secondary, style = MaterialTheme.typography.labelLarge)
                    }
                    if (otherTrips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("同日还有", style = MaterialTheme.typography.labelMedium, color = colors.secondary)
                        otherTrips.forEach { (trip, count) ->
                            CreamChip(false, { select(trip, day) }, { Text("$trip · $count 站") })
                        }
                    }
                }
                itemsIndexed(shown, key = { _, stop -> stop.id }) { index, stop ->
                    TripStopCard(store, stop, index, index == shown.lastIndex, stop.id == next?.id) { editing = stop }
                }
            }
            item("ideas") {
                DraftShelf("trip", ideas.map { DraftSample(it.place, "${it.start} · ${it.transport}") },
                    initiallyOpen = unplanned) { editing = ideas[it].asStop(name, day) }
            }
            item("local") {
                Text("行程保存在本机，可按天或整趟导出长图。", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(6.dp))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            val compact = maxWidth < 319.dp * LocalDensity.current.fontScale
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!unplanned) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { managing = true }, contentPadding = PaddingValues(3.dp),
                        modifier = Modifier.weight(.82f).heightIn(min = 50.dp).testTag("trip_switch")) {
                        Text("我的旅行")
                    }
                    TripExportButton(Modifier.weight(1.1f)) { exporting = true }
                    if (!compact) TripPrimary("添加一站", Modifier.weight(1.22f).testTag("trip_add"),
                        icon = MemoIcon.ADD) { add(day) }
                }
                if (unplanned || compact) TripPrimary(if (unplanned) "添加第一站" else "添加一站",
                    Modifier.fillMaxWidth().testTag("trip_add"), icon = MemoIcon.ADD) { add(day) }
            }
        }
    }

    if (exporting && !unplanned) TripExportDialog(store, route, day) { exporting = false }
    if (managing) TripManager(rows, name, store, close = { managing = false },
        create = {
            managing = false
            editing = TripStop(trip = "", date = today, place = "")
        }, selectTrip = { target ->
            managing = false
            select(target, null)
            revision++
        })
    val proposal = if (review) (action as? TripDraft)?.asStop(name, day) else editing
    proposal?.let { stop ->
        TripEditor(store, stop, rows.map { it.trip }.distinct(), review) { changed, result ->
            review = false
            editing = null
            if (changed) {
                select(result?.trip ?: name, result?.date ?: day)
                revision++
            }
        }
    }
}

@Composable
internal fun TripPrimary(
    label: String, modifier: Modifier, enabled: Boolean = true, icon: MemoIcon = MemoIcon.TICK, onClick: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    Button(onClick, enabled = enabled, modifier = modifier.heightIn(min = 52.dp).coffeeButton(19.dp),
        shape = RoundedCornerShape(19.dp), contentPadding = PaddingValues(horizontal = 10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = c.onPrimary)) {
        MemoGlyph(icon, 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun TripPostcard(title: String, route: List<TripStop>, dates: List<LocalDate>, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val empty = route.isEmpty()
    Box(Modifier.fillMaxWidth().creamCard(25.dp).background(Brush.linearGradient(listOf(c.surface,
        c.primaryContainer, lerp(c.primaryContainer, Color(0xFFE6A95A), .50f))))
        .clickable(role = Role.Button, onClickLabel = if (empty) "新建行程" else "管理旅行", onClick = onClick)) {
        // A miniature coastal postcard. Keep the text on the cream side, not over the illustration.
        Box(Modifier.align(Alignment.CenterEnd).width(105.dp).height(130.dp).arrive(title)) {
            Coastline()
        }
        Column(Modifier.padding(start = 18.dp, top = 16.dp, end = 104.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (empty) "糯米的旅行手账" else "${dates.size} 天有安排  ·  ${route.size} 站",
                color = c.secondary, style = MaterialTheme.typography.labelMedium)
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(when {
                empty -> "记下时间、店名、交通和路线截图"
                dates.size == 1 -> dates.first().format(tripDateLabel)
                else -> "${dates.first().format(tripMonthDayLabel)} — ${dates.last().format(tripMonthDayLabel)}"
            }, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Coastline() {
    Canvas(Modifier.fillMaxSize().padding(end = 9.dp)) {
        val u = size.width / 100
        fun p(x: Int, y: Int) = Offset(x * u, y * u + (size.height - 100 * u) / 2)
        val sun = p(64, 32)
        drawCircle(Brush.radialGradient(listOf(Color(0x80FFF9D8), Color.Transparent), sun, u*35), u*35, sun)
        drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFF4B4), Color(0xFFFB9754)), sun.y-u*16, sun.y+u*16), u*16, sun)
        drawPath(Path().apply {
            moveTo(4*u, size.height*.64f)
            quadraticTo(27*u, size.height*.35f, 60*u, size.height*.59f)
            quadraticTo(83*u, size.height*.38f, 99*u, size.height*.62f)
            close()
        }, Color(0xFFA0AD91))
        val sea = Path().apply {
            moveTo(3*u, size.height*.59f); lineTo(99*u, size.height*.59f)
            cubicTo(88*u, size.height*.79f, 24*u, size.height*.93f, 3*u, size.height*.59f); close()
        }
        drawPath(sea, Brush.verticalGradient(listOf(Color(0xFFA4CFC6), Color(0xFF327675)),
            size.height*.59f, size.height*.85f))
        for (i in 0..3) drawLine(Color(0xAAFFF1D4), p(53+i*3,68+i*3), p(72-i*2,68+i*3), 1.4f*u, StrokeCap.Round)
        fun sail(a: Offset, b: Offset, c: Offset, color: Color) = drawPath(Path().apply {
            moveTo(a.x,a.y); lineTo(b.x,b.y); lineTo(c.x,c.y); close()
        }, color)
        sail(p(34,31),p(34,65),p(13,65),Color(0xFFFFF9E9))
        sail(p(37,43),p(37,65),p(49,65),Color(0xFFF9C383))
        drawLine(Color(0xFF8D5439),p(17,69),p(45,69),u*5,StrokeCap.Round)
        val trail = Path().apply {
            moveTo(3*u, size.height*.24f)
            cubicTo(13*u, size.height*.06f, 29*u, size.height*.25f, 48*u, size.height*.13f)
        }
        drawPath(trail, Color(0x997F543A), style = Stroke(u*1.5f, cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(u*2, u*4))))
    }
}

@Composable
private fun DateRail(
    dates: List<LocalDate>, selected: LocalDate, today: LocalDate, choose: (LocalDate) -> Unit, addDay: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val scroll = rememberLazyListState()
    LaunchedEffect(dates, selected) { scroll.scrollToItem((dates.indexOf(selected) - 1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth(), state = scroll, horizontalArrangement = Arrangement.spacedBy(9.dp),
        contentPadding = PaddingValues(vertical = 14.dp)) {
        items(dates, key = { it.toEpochDay() }) { date ->
            val active = date == selected
            val ink = if (active) c.onPrimary else c.onSurface
            Column(Modifier.widthIn(min = 82.dp).testTag("trip_day_$date")
                .then(if (active) Modifier.coffeeButton(18.dp) else Modifier.creamCard(18.dp))
                .selectable(active, role = Role.Tab) { choose(date) }
                .padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (date == today) "今天" else date.format(tripWeekdayLabel),
                    style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = .8f))
                Text(date.format(tripMonthDayLabel), color = ink, style = MaterialTheme.typography.titleSmall)
            }
        }
        item {
            CreamButton(onClick = addDay, modifier = Modifier.testTag("trip_next_day").heightIn(min = 56.dp)) {
                MemoGlyph(MemoIcon.ADD, 17.dp)
                Text("下一天")
            }
        }
    }
}

@Composable
private fun TripStopCard(
    store: TripStore, stop: TripStop, index: Int, last: Boolean, isNext: Boolean, open: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val accent = when (index % 3) {
        0 -> Color(0xFF9B5935)
        1 -> Color(0xFF48786D)
        else -> Color(0xFFA34F42)
    }
    Row(Modifier.fillMaxWidth().arrive(stop.id).drawBehind {
        val x = 15.dp.toPx()
        drawLine(c.outline.copy(alpha = .42f), Offset(x, if (index == 0) 26.dp.toPx() else 0f),
            Offset(x, if (last) 26.dp.toPx() else size.height), 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx())))
    }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 11.dp).size(30.dp)
            .background(Brush.linearGradient(listOf(lerp(accent, Color.White, .20f), accent)), CircleShape),
            contentAlignment = Alignment.Center) {
            Text((index+1).toString(), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        Column(Modifier.weight(1f).padding(bottom = 12.dp).creamCard(21.dp).testTag("trip_stop_${stop.id}")
            .clickable(onClickLabel = "编辑这一站", onClick = open).padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (isNext) Text("下一站 · ${stop.date.format(tripMonthDayLabel)}",
                style = MaterialTheme.typography.labelLarge, color = c.onPrimaryContainer,
                modifier = Modifier.background(c.primaryContainer, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MemoGlyph(MemoIcon.CLOCK, 16.dp, c.secondary)
                Text(stop.timeText, style = MaterialTheme.typography.labelLarge,
                    color = c.secondary, modifier = Modifier.weight(1f))
                MemoGlyph(MemoIcon.NEXT, 15.dp, c.secondary)
            }
            Text(stop.place, style = MaterialTheme.typography.titleLarge)
            if (stop.transport.isNotBlank()) {
                Text(stop.transport, color = c.onSecondaryContainer, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.background(c.secondaryContainer, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp))
            }
            if (stop.notes.isNotBlank()) Text(stop.notes, color = c.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (stop.photos.isNotEmpty()) TripPhotos(store, stop.photos)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripManager(
    rows: List<TripStop>, active: String, store: TripStore, close: () -> Unit,
    create: () -> Unit, selectTrip: (String?) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val trips = remember(rows) { rows.groupBy { it.trip }.entries.sortedByDescending { it.value.last().date } }
    val scope = rememberCoroutineScope()
    var manage by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = close, containerColor = c.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("我的旅行", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                CreamButton(onClick = create, modifier = Modifier.testTag("trip_create")) { Text("新建旅行") }
            }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(trips, key = { it.key }) { (name, route) ->
                    Row(Modifier.fillMaxWidth().creamCard(18.dp).clickable { selectTrip(name) }
                        .padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (name == active) MemoGlyph(MemoIcon.TICK, 18.dp, c.primary)
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleMedium)
                            Text("${route.first().date.format(tripMonthDayLabel)}起 · ${route.size} 站",
                                style = MaterialTheme.typography.labelMedium, color = c.secondary)
                        }
                        TextButton(onClick = { manage = name; title = name; deleting = false; error = false }) {
                            Text("管理")
                        }
                    }
                }
            }
        }
    }
    manage?.let { original ->
        val conflict = title.trim() != original && trips.any { it.key == title.trim() }
        AlertDialog(onDismissRequest = { if (!busy) manage = null },
            title = { Text(if (deleting) "删除整趟旅行？" else "管理旅行") },
            text = {
                Column {
                    if (deleting) Text("「$original」里的所有行程和截图都会删除，无法撤销。")
                    else {
                        CreamField(title, { title = it.take(40); error = false }, enabled = !busy,
                            singleLine = true, label = { Text("旅行名称") })
                        if (conflict) Text("已有同名旅行", color = c.error)
                        TextButton(onClick = { deleting = true }, enabled = !busy) { Text("删除整趟旅行", color = c.error) }
                    }
                    if (error) Text("未能保存更改，请稍后重试", color = c.error)
                }
            }, dismissButton = { TextButton(onClick = { manage = null }, enabled = !busy) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = !busy && (deleting || (!conflict && title.isNotBlank())), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                if (deleting) store.deleteTrip(original) else store.renameTrip(original, title)
                            }
                            selectTrip(if (original != active) active else if (deleting) null else title.trim())
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = true }
                        finally { busy = false }
                    }
                }) { Text(if (deleting) "确认删除" else "保存", color = if (deleting) c.error else c.primary) }
            })
    }
}
