package com.cutedog.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cutedog.app.data.Reminder
import com.cutedog.app.data.ReminderRepository
import com.cutedog.app.reminder.ReminderScheduler
import com.cutedog.app.daily.DailyScheduler
import com.cutedog.app.life.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CuteDogApp(initialReminderId: Long = 0L, openDaily: Boolean = false, launchSequence: Int = 0,
               openChat: Boolean = false, showMissed: Boolean = false, lifePage: String? = null,
               review: VoiceReview? = null) {
    val context = LocalContext.current
    val onboarding = remember { context.getSharedPreferences("onboarding", 0) }
    var introduced by rememberSaveable { mutableStateOf(onboarding.getBoolean("completed", false)) }
    var currentReview by rememberSaveable { mutableStateOf<VoiceReview?>(null) }
    if (!introduced && initialReminderId == 0L && !openDaily && !openChat && !showMissed &&
        review == null && currentReview == null) {
        OnboardingScreen { onboarding.edit().putBoolean("completed", true).apply(); introduced = true }
        return
    }
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val repository = remember { ReminderRepository(context.applicationContext) }
    val scheduler = remember { ReminderScheduler(context.applicationContext) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openGreeting by rememberSaveable { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(if (initialReminderId > 0) LifeSection.MEMO else null) }
    fun navigate(index: Int, target: LifeSection? = null) {
        currentReview = null
        section = target?.takeUnless { it == LifeSection.TRIP }
        openGreeting = false
        tab = if (target == LifeSection.TRIP) 1 else index
    }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        com.cutedog.app.life.DesktopUpdates.revision.collect { revision++ }
    }
    var restoreRevision by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<Reminder>>(emptyList()) }
    var editing by remember { mutableStateOf<Reminder?>(null) }
    var editingId by rememberSaveable { mutableLongStateOf(0L) }
    var editorVisible by rememberSaveable { mutableStateOf(false) }
    var draftTitle by rememberSaveable { mutableStateOf("") }
    var draftTime by rememberSaveable { mutableStateOf<Long?>(null) }
    var quickText by rememberSaveable { mutableStateOf("") }
    var quickToken by rememberSaveable { mutableStateOf<String?>(null) }
    var createdId by rememberSaveable { mutableLongStateOf(0L) }
    val notices = remember { SnackbarHostState() }
    val changing = remember { mutableStateMapOf<Long, Boolean>() }
    val memoState = rememberSaveableStateHolder()
    var editorDraftToken by rememberSaveable { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var occurrenceId by rememberSaveable { mutableLongStateOf(0) }
    var missedVisible by rememberSaveable { mutableStateOf(false) }
    val writes = remember(context) { ViewModelProvider(context as ComponentActivity)[ReminderWriteModel::class.java] }
    val savingReminder = writes.running
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        context.message(if (granted) "通知已开启，记得在系统设置中允许精确提醒。" else "通知未开启，提醒通知可能无法显示。可在小狗设置中重新开启。")
    }
    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(writes.result) {
        writes.result?.let { result ->
            if (result.savedId > 0) {
                if (editorDraftToken == result.draftToken) editorVisible = false
                if (quickToken == result.draftToken) {
                    quickText = ""
                    quickToken = null
                }
                if (result.originalId == 0L) createdId = result.savedId
                revision++
                requestNotifications()
            }
            context.message(result.message)
            writes.consumeResult()
        }
    }
    LaunchedEffect(editorDraftToken, writes.committedDrafts) {
        if (writes.committedDrafts.containsKey(editorDraftToken)) { editorVisible = false; revision++ }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) { restoreRevision++; revision++ } }
        lifecycle.addObserver(observer)
        val changes = object : android.content.BroadcastReceiver() {
            override fun onReceive(receiverContext: android.content.Context, intent: android.content.Intent) { revision++ }
        }
        androidx.core.content.ContextCompat.registerReceiver(context, changes,
            android.content.IntentFilter("com.cutedog.app.REMINDERS_CHANGED"), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(changes); lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(restoreRevision) {
        try { withContext(Dispatchers.IO) { scheduler.restoreAll(); DailyScheduler(context).schedule(); DateReminders.schedule(context) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { context.message("提醒调度暂时未恢复，请检查系统权限后重新打开应用。") }
    }
    LaunchedEffect(revision) {
        try {
            items = withContext(Dispatchers.IO) { repository.list() }
            loadError = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { loadError = "读取本地数据失败，请重试。" }
        loading = false
    }
    LaunchedEffect(initialReminderId, openDaily, launchSequence, openChat, showMissed, lifePage) {
        if (openDaily) { navigate(3); openGreeting = true; editorVisible = false }
        if (openChat) { navigate(2); editorVisible = false }
        LifeSection.entries.firstOrNull { it.key == lifePage }?.let {
            navigate(0, it)
            editorVisible = false
        }
        if (showMissed) { navigate(0, LifeSection.MEMO); missedVisible = true }
        if (initialReminderId > 0) {
            navigate(0, LifeSection.MEMO)
            editorDraftToken = java.util.UUID.randomUUID().toString()
            editingId = initialReminderId
            editing = withContext(Dispatchers.IO) { repository.get(initialReminderId) }
            editorVisible = editing != null
            if (editing == null) context.message("这件事项已经删除。")
        }
    }
    LaunchedEffect(editingId) {
        if (editingId > 0 && editing?.id != editingId) editing = withContext(Dispatchers.IO) { repository.get(editingId) }
    }
    fun edit(item: Reminder?, title: String = "", dueAt: Long? = null, fromVoice: Boolean = false) {
        if (!fromVoice) currentReview = null
        editorDraftToken = java.util.UUID.randomUUID().toString()
        editingId = item?.id ?: 0L
        draftTitle = title
        draftTime = dueAt
        editing = item
        editorVisible = true
        if (!fromVoice && title.isNotBlank()) quickToken = editorDraftToken
    }
    var replacement by rememberSaveable { mutableStateOf<VoiceReview?>(null) }
    fun showReview(request: VoiceReview) {
        val action = request.action
        val page = LifeSection.entries.firstOrNull { it.key == action.page } ?: return
        navigate(0, page)
        currentReview = request
        missedVisible = false
        occurrenceId = 0
        editorVisible = false
        if (action is MemoVoice) edit(null, action.title, action.dueAt, fromVoice = true)
    }
    LaunchedEffect(review?.id) {
        if (review != null && currentReview?.id != review.id) {
            if (editorVisible) replacement = review else showReview(review)
        }
    }
    fun completeGroup(item: Reminder, offerUndo: Boolean = true) {
        if (item.id in changing) return
        changing[item.id] = !item.completed
        scope.launch {
            val saved: Reminder?
            try {
                saved = withContext(Dispatchers.IO) {
                    val current = repository.get(item.id)
                    // An old snackbar must not change a later occurrence or a new edit.
                    if (current != item) return@withContext null
                    repository.setCompleted(item.id, !item.completed)
                    repository.get(item.id)?.also { scheduler.schedule(it) }
                }
                if (saved != null) items = items.map { if (it.id == item.id) saved else it }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { context.message("请检查事项的最新状态和提醒权限。"); return@launch }
            finally { changing.remove(item.id); revision++ }
            notices.currentSnackbarData?.dismiss()
            if (saved != null && offerUndo && saved.completed && saved.repeat == "none") {
                val result = notices.showSnackbar("已完成「${saved.title.take(18)}」", actionLabel = "撤销",
                    duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) completeGroup(saved, false)
            }
        }
    }
    fun complete(item: Reminder) {
        if (!item.completed && item.repeat != "none") occurrenceId = item.id else completeGroup(item)
    }
    val keyboardOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val labels = listOf("首页", "旅行计划", "陪伴", "小狗")
    val visibleItems = if (changing.isEmpty()) items else items.map { old ->
        changing[old.id]?.let { old.copy(completed = it) } ?: old
    }
    Scaffold(
        modifier = Modifier.imePadding().milkBackground(),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        snackbarHost = { SnackbarHost(notices, Modifier.padding(bottom = if (section == LifeSection.MEMO) 72.dp else 0.dp)) },
        bottomBar = {
            if (!wide && !keyboardOpen) BottomTabs(labels, tab) { navigate(it) }
        }
    ) { padding ->
        Row(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            if (wide) NavigationRail(containerColor = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxHeight()) {
                Spacer(Modifier.height(26.dp))
                labels.forEachIndexed { index, label ->
                    NavigationRailItem(selected = tab == index, onClick = { navigate(index) }, icon = { NavGlyph(index, tab == index) }, label = { Text(label) }, modifier = Modifier.testTag(navTag(index)))
                    Spacer(Modifier.height(16.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 1000.dp).fillMaxSize()
                .then(if (tab == 2) Modifier else Modifier.arrive(section ?: tab))) {
            if (loadError != null) {
                Surface(color = MaterialTheme.colorScheme.errorContainer) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(loadError!!, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                        TextButton(onClick = { revision++ }) { Text("重试") }
                    }
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            val page = section
            when {
                page != null -> LifeScreen(page, { navigate(0) }, currentReview) { back ->
                    memoState.SaveableStateProvider("memo") {
                        RemindersScreen(visibleItems, { edit(null) }, { edit(it) }, { complete(it) }, { revision++ },
                            quickText, { quickText = it }, savingReminder, { item ->
                                if (!writes.running && writes.result == null) {
                                    val token = java.util.UUID.randomUUID().toString()
                                    quickToken = token
                                    writes.save(context, item, token)
                                }
                            }, { title, time -> edit(null, title, time) }, createdId, back)
                    }
                }
                tab == 0 -> HomeScreen(visibleItems, revision, onAdd = { edit(null) },
                    onTool = { navigate(0, it) }, onPetSettings = { navigate(3) },
                    onEdit = { edit(it) }, onComplete = { complete(it) })
                tab == 1 -> key(currentReview?.id) {
                    androidx.activity.compose.BackHandler { navigate(0) }
                    Box(Modifier.fillMaxSize().testTag("page_trip")) { TripPage(currentReview?.action) }
                }
                tab == 2 -> ChatScreen()
                else -> SettingsScreen(onNotificationPermission = { requestNotifications() },
                    openGreeting = openGreeting, greetingOpened = { openGreeting = false })
            }
            }
        }
        }
    }
    if (missedVisible) ReminderDeliveryDialog({ missedVisible = false }, { missedVisible = false; edit(it) }, { revision++ })
    val occurrence = items.firstOrNull { it.id == occurrenceId }
    if (occurrence != null) AlertDialog(onDismissRequest = { occurrenceId = 0 }, title = { Text("完成这次，还是结束重复？") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${occurrence.title} · ${repeatLabel(occurrence.repeat)}。完成本次后会显示下一期事项；结束整组后可以在已完成中重新开启。")
            Button(onClick = { scope.launch { try { withContext(Dispatchers.IO) { scheduler.completeOccurrence(occurrence.id, occurrence.dueAt) }; revision++; occurrenceId = 0; context.message("本次已完成，下一次仍会提醒。") } catch (e: CancellationException) { throw e } catch (e: Exception) { context.message("操作失败，请重试。") } } }, modifier = Modifier.fillMaxWidth()) { Text("完成本次") }
            CreamButton(onClick = { occurrenceId = 0; completeGroup(occurrence) }, modifier = Modifier.fillMaxWidth()) { Text("结束整组重复") }
        }
    }, confirmButton = { TextButton(onClick = { occurrenceId = 0 }) { Text("取消") } })
    if (editorVisible && (editingId == 0L || editing?.id == editingId)) key(editorDraftToken) { ReminderEditor(editing, initialTitle = draftTitle, initialDueAt = draftTime, voice = currentReview?.action as? MemoVoice, saving = savingReminder, onDismiss = { if (!savingReminder) editorVisible = false }, onSave = { reminder ->
        writes.save(context, reminder, editorDraftToken)
    }, onDelete = { item ->
        scope.launch {
            try { withContext(Dispatchers.IO) { repository.delete(item.id); scheduler.cancel(item.id) }; editorVisible = false; revision++ }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { context.message("删除失败，请重试。") }
        }
    })
    }
    replacement?.let { next ->
        AlertDialog(onDismissRequest = { replacement = null },
            title = { Text("打开新的语音指令？") },
            text = { Text("当前事项还在编辑。继续会放弃未保存的修改，也可以稍后到「陪伴」查看指令。") },
            confirmButton = { TextButton(enabled = !savingReminder, onClick = {
                replacement = null
                showReview(next)
            }) { Text("切换指令") } },
            dismissButton = { TextButton(onClick = { replacement = null }) { Text("继续编辑") } })
    }
}
