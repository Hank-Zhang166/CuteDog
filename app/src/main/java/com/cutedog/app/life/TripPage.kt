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
    var changing by rememberSaveable { mutableStateOf<TripPlan?>(null) }
    var planDraft by rememberSaveable { mutableStateOf(action as? TripPlanDraft) }
    var creating by rememberSaveable { mutableStateOf(action is TripPlanDraft) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var packing by rememberSaveable { mutableStateOf<String?>(null) }
    var stops by remember { mutableStateOf<List<TripStop>?>(null) }
    var plans by remember { mutableStateOf(emptyList<TripPlan>()) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val desktopRevision by DesktopUpdates.revision.collectAsState()
    LaunchedEffect(revision, desktopRevision) {
        failed = false
        try {
            val (saved, archives) = withContext(Dispatchers.IO) {
                if (revision == 0) store.purgeAbandonedDrafts()
                store.list() to store.plans()
            }
            plans = archives
            stops = saved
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
    val voiceDay = requestedDay ?: (action as? TripDraft)?.date
    val target = selectedTrip ?: next?.trip ?: (action as? TripDraft)?.trip?.takeIf { it.isNotBlank() }
        ?: voiceDay?.let { at -> rows.firstOrNull { it.date == at }?.trip }
    val archive = plans.firstOrNull { it.name == target } ?: plans.nearestPlan(voiceDay ?: today)
    val name = archive?.name ?: "我的旅行"
    val route = remember(rows, name) { rows.filter { it.trip == name } }
    val home = remember(route, opened) { route.homeStop(opened) }
    val day = requestedDay ?: selectedDay?.takeIf { archive != null && it in archive.start..archive.end }
        ?: next?.date ?: if (archive == null) today else today.coerceIn(archive.start, archive.end)
    val shown = remember(route, day) { route.filter { it.date == day } }
    val otherTrips = remember(rows, day, name) {
        rows.filter { it.date == day && it.trip != name }.groupingBy { it.trip }.eachCount()
    }
    val list = rememberLazyListState()
    val unplanned = archive == null
    fun select(trip: String?, date: LocalDate?) {
        requestedDay = null
        followNext = false
        selectedTrip = trip
        selectedDay = date
    }
    fun add(at: LocalDate) { editing = TripStop(trip = name, date = at, place = "") }
    val highlighted = next ?: home
    LaunchedEffect(name, day, highlighted?.id) {
        val index = shown.indexOfFirst { it.id == highlighted?.id }
        list.scrollToItem(if (index > 0) index + 1 else 0)
    }

    if (archive != null && packing == name) TravelPacking(archive, route) { packing = null }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 5.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("旅行计划", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (route.isNotEmpty()) TripExportButton(Modifier.widthIn(min = 96.dp)) { exporting = true }
            TextButton(onClick = { managing = true }, modifier = Modifier.testTag("trip_switch"),
                contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("我的旅行")
                MemoGlyph(MemoIcon.NEXT, 16.dp)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val compact = maxHeight < 340.dp
            val cover: @Composable () -> Unit = {
                TripPostcard(archive, route.size) {
                    if (archive == null) creating = true else changing = archive
                }
            }
            val rail: @Composable () -> Unit = {
                if (archive != null) DateRail(archive, day, today, route) { select(name, it) }
            }
            Column(Modifier.fillMaxSize()) {
                if (!compact) Column(Modifier.padding(horizontal = 16.dp)) {
                    cover()
                    rail()
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("trip_timeline"), state = list,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp)) {
                    if (compact) item("header") { cover(); rail() }
                    if (archive != null) item("summary") {
                        Column(Modifier.fillMaxWidth().padding(bottom = 9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(day.format(tripDateLabel), style = MaterialTheme.typography.titleMedium)
                                    Text(if (shown.isEmpty()) "暂无安排" else "共 ${shown.size} 站",
                                        color = colors.secondary, style = MaterialTheme.typography.labelMedium)
                                }
                                FilledTonalButton(onClick = { packing = name }, modifier = Modifier.testTag("trip_bag"),
                                    contentPadding = PaddingValues(horizontal = 13.dp)) {
                                    LifeObject(LifeSection.CHECKLIST, 24.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text("行李清单")
                                }
                            }
                            if (otherTrips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("同日还有", style = MaterialTheme.typography.labelMedium, color = colors.secondary)
                                otherTrips.forEach { (trip, count) ->
                                    CreamChip(false, { select(trip, day) }, { Text("$trip · $count 站") })
                                }
                            }
                        }
                    }
                    itemsIndexed(shown, key = { _, stop -> stop.id }) { index, stop ->
                        TripStopCard(store, stop, index, stop.id == next?.id) { editing = stop }
                    }
                    // This button belongs to this day's itinerary, never pinned over the final stop.
                    item("append") {
                        TripPrimary(if (unplanned) "新建旅行" else "添加一站",
                            Modifier.fillMaxWidth().padding(vertical = 6.dp).heightIn(min = 57.dp)
                                .testTag(if (unplanned) "trip_begin" else "trip_add"),
                            icon = MemoIcon.ADD) {
                            if (unplanned) creating = true else add(day)
                        }
                    }
                    if (shown.isEmpty()) item("voice") {
                        Row(Modifier.padding(vertical = 9.dp).fillMaxWidth().creamCard(20.dp).padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            SpotGlyph(SpotArt.PIN, 38.dp)
                            Column(Modifier.weight(1f)) {
                                Text("也可以直接告诉糯米", style = MaterialTheme.typography.titleMedium)
                                Text("“记个行程，明天下午两点到三点半，坐地铁去植物园。”", color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (!unplanned) item("ideas") {
                        DraftShelf("trip", ideas.map { DraftSample(it.place, "${it.start} · ${it.transport}") },
                            initiallyOpen = false) { editing = ideas[it].asStop(name, day) }
                    }
                }
            }
        }
    }

    if (exporting && route.isNotEmpty()) TripExportDialog(store, route, day) { exporting = false }
    if (managing) TripManager(plans, rows, name, close = { managing = false },
        create = { managing = false; creating = true },
        edit = { managing = false; changing = it },
        selectTrip = { target ->
            managing = false
            select(target, null)
        })
    if (creating || changing != null) {
        val previous = changing
        PlanEditor(previous, plans, rows.filter { it.trip == previous?.name }, store, planDraft,
            close = { creating = false; changing = null; planDraft = null },
            saved = { result ->
                creating = false
                planDraft = null
                changing = null
                select(result?.name, result?.let { if (day in it.start..it.end) day else it.start })
                revision++
            })
    }
    val spoken = if (review) action as? TripDraft else null
    val proposal = spoken?.asStop(name, if (spoken.trip.isNotBlank() && name != spoken.trip) today else day) ?: editing
    proposal?.let { stop ->
        TripEditor(store, stop, plans, spoken) { changed, result ->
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
private fun TripPostcard(archive: TripPlan?, count: Int, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val title = archive?.name ?: "下一站，去哪里？"
    Box(Modifier.fillMaxWidth().creamCard(23.dp).background(Brush.linearGradient(listOf(c.surface,
        c.primaryContainer, lerp(c.primaryContainer, Color(0xFFE6A95A), .50f))))
        .testTag("trip_period").clickable(role = Role.Button,
            onClickLabel = if (archive == null) "新建旅行" else "编辑旅行名称和起止日期", onClick = onClick)) {
        Box(Modifier.align(Alignment.CenterEnd).width(97.dp).height(96.dp).arrive(title)) { Coastline() }
        Column(Modifier.padding(start = 16.dp, top = 10.dp, end = 96.dp, bottom = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(if (archive == null) "糯米的旅行手账" else "${archive.dayCount} 天  ·  $count 站",
                color = c.secondary, style = MaterialTheme.typography.labelMedium)
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MemoGlyph(MemoIcon.CALENDAR, 16.dp, c.primary)
                Text(archive?.rangeText() ?: "选择出发和返程日期", color = c.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f, fill = false))
                MemoGlyph(MemoIcon.NEXT, 14.dp, c.primary)
            }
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
    plan: TripPlan, selected: LocalDate, today: LocalDate, route: List<TripStop>, choose: (LocalDate) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val scroll = rememberLazyListState()
    val scheduled = remember(route) { route.mapTo(mutableSetOf()) { it.date } }
    LaunchedEffect(plan, selected) {
        scroll.scrollToItem((plan.dayIndex(selected) - 1).coerceAtLeast(0))
    }
    LazyRow(Modifier.fillMaxWidth().testTag("trip_dates"), state = scroll,
        contentPadding = PaddingValues(vertical = 10.dp)) {
        items(plan.dayCount, key = { plan.start.toEpochDay() + it }) { index ->
            val date = plan.start.plusDays(index.toLong())
            val active = date == selected
            val line = c.secondary.copy(alpha = .32f)
            val ink = if (active) c.onPrimary else c.onSurface
            Column(Modifier.widthIn(min = 67.dp).testTag("trip_day_$date")
                .selectable(active, role = Role.Tab) { choose(date) },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.padding(horizontal = 3.dp).then(if (active) Modifier.coffeeButton(17.dp)
                    else Modifier.background(c.surface, RoundedCornerShape(17.dp)))
                    .padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (date == today) "今天" else date.format(tripWeekdayLabel),
                        style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = .82f))
                    Text("${date.monthValue}/${date.dayOfMonth}", color = ink,
                        style = MaterialTheme.typography.titleSmall)
                }
                Canvas(Modifier.width(67.dp).height(15.dp)) {
                    if (index > 0) drawLine(line, Offset(0f, center.y), center, 1.5.dp.toPx())
                    if (index < plan.dayCount - 1) drawLine(line, center, Offset(size.width, center.y), 1.5.dp.toPx())
                    drawCircle(if (active) c.primary else if (date in scheduled) c.secondary else line,
                        radius = (if (active) 4.5.dp else 3.dp).toPx())
                }
            }
        }
    }
}

@Composable
private fun TripStopCard(
    store: TripStore, stop: TripStop, index: Int, isNext: Boolean, open: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val accent = when (stop.category) {
        TripKind.VISIT -> Color(0xFF367466)
        TripKind.FOOD -> Color(0xFFA65328)
        TripKind.TRANSIT -> Color(0xFF476782)
        TripKind.STAY -> Color(0xFF855582)
    }
    val ink = if (c.surface.luminance() < .4f) lerp(accent, Color.White, .52f) else accent
    val clock = TripStop.clockFormat
    Row(Modifier.fillMaxWidth().arrive(stop.id).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Column(Modifier.widthIn(min = 51.dp).fillMaxHeight().padding(top = 7.dp, bottom = 17.dp)
            .testTag("trip_hours_${stop.id}"), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stop.start?.format(clock) ?: "待定", style = MaterialTheme.typography.titleSmall, color = ink)
            Canvas(Modifier.width(14.dp).weight(1f).heightIn(min = 24.dp)) {
                val a = Offset(center.x, 7.dp.toPx())
                val b = Offset(center.x, size.height - 7.dp.toPx())
                drawLine(ink.copy(alpha = .46f), a, b, strokeWidth = 1.5.dp.toPx())
                drawCircle(ink, 3.75.dp.toPx(), a)
                drawCircle(ink, 3.dp.toPx(), b, style = Stroke(1.5.dp.toPx()))
            }
            if (stop.crossesMidnight) Text("次日", style = MaterialTheme.typography.labelSmall, color = ink)
            Text(stop.end?.format(clock) ?: "待定", style = MaterialTheme.typography.titleSmall, color = ink)
        }
        Column(Modifier.weight(1f).padding(bottom = 12.dp).creamCard(21.dp).testTag("trip_stop_${stop.id}")
            .clickable(onClickLabel = "编辑这一站", onClick = open).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stop.category.label, color = ink, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.background(ink.copy(alpha = .11f), RoundedCornerShape(11.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp))
                Text(if (isNext) "下一站" else "第 ${index+1} 站", style = MaterialTheme.typography.labelMedium,
                    color = c.secondary, modifier = Modifier.weight(1f))
                LinkedReminder("设提醒", "stop_remind_${stop.id}", stop::reminderDraft)
                MemoGlyph(MemoIcon.NEXT, 15.dp, c.secondary)
            }
            Text(stop.place, style = MaterialTheme.typography.titleLarge)
            if (stop.subplaces.isNotEmpty()) Text(stop.subplaces.joinToString("  →  "),
                style = MaterialTheme.typography.bodyLarge, color = ink)
            if (stop.transport.isNotBlank()) Text(stop.transport,
                color = c.secondary, style = MaterialTheme.typography.labelLarge)
            if (stop.notes.isNotBlank()) Text(stop.notes, color = c.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (stop.photos.isNotEmpty()) TripPhotos(store, stop.photos)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripManager(
    plans: List<TripPlan>, rows: List<TripStop>, active: String, close: () -> Unit,
    create: () -> Unit, edit: (TripPlan) -> Unit, selectTrip: (String) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val counts = remember(rows) { rows.groupingBy { it.trip }.eachCount() }
    ModalBottomSheet(onDismissRequest = close, containerColor = c.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("我的旅行", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                CreamButton(onClick = create, modifier = Modifier.testTag("trip_create")) { Text("新建旅行") }
            }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(plans, key = { it.name }) { plan ->
                    Row(Modifier.fillMaxWidth().creamCard(18.dp).clickable { selectTrip(plan.name) }
                        .padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (plan.name == active) MemoGlyph(MemoIcon.TICK, 18.dp, c.primary)
                        Column(Modifier.weight(1f)) {
                            Text(plan.name, style = MaterialTheme.typography.titleMedium)
                            Text("${plan.rangeText()} · ${counts[plan.name] ?: 0} 站",
                                style = MaterialTheme.typography.labelMedium, color = c.secondary)
                        }
                        TextButton(onClick = { edit(plan) }) { Text("编辑") }
                    }
                }
            }
        }
    }
}
