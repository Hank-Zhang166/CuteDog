package com.cutedog.app.life

import android.app.NotificationManager
import android.content.Context
import androidx.core.database.sqlite.transaction
import com.cutedog.app.data.Reminder
import com.cutedog.app.data.ReminderRepository
import com.cutedog.app.reminder.ReminderReceiver
import com.cutedog.app.reminder.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal data class CommitResult(val saved: Int, val remaining: List<VoiceAction>, val message: String)

internal object VoiceCommit {
    private val writer = Mutex()

    /** Bind omitted destinations before display, so a later tab switch cannot redirect a save. */
    suspend fun resolve(context: Context, actions: List<VoiceAction>): List<VoiceAction> =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val today = LocalDate.now()
            val plans by lazy { TripStore.get(app).plans() }
            val newPlans = actions.filterIsInstance<TripPlanDraft>()
            val bags by lazy {
                app.getSharedPreferences("daily_choices", 0).getString("bags", null)
                    ?.let(ChoiceBook::decode) ?: packingIdeas
            }
            var list = ""
            actions.map { draft ->
                when (draft) {
                    is ChoiceVoice -> {
                        val name = when {
                            draft.page == "food" -> draft.group.ifBlank { mealAt(LocalTime.now().hour) }
                            draft.op == ChoiceOp.CREATE -> draft.group
                            draft.group.isBlank() && list.isNotEmpty() -> list
                            else -> draft.target(bags, "")
                        }
                        if (draft.page == "checklist") list = name
                        draft.copy(group = name.trim())
                    }
                    is TripDraft -> {
                        val explicit = draft.trip.trim()
                        val creating = if (explicit.isEmpty()) newPlans.singleOrNull()
                            else newPlans.firstOrNull { it.name.trim() == explicit }
                        val at = draft.date ?: today
                        val existing = when {
                            explicit.isNotEmpty() -> plans.firstOrNull { it.name == explicit }
                            newPlans.isNotEmpty() -> null
                            else -> plans.singleOrNull { at in it.start..it.end }
                                ?: plans.singleOrNull()?.takeIf { draft.date == null }
                        }
                        val name = explicit.ifEmpty { creating?.name?.trim() ?: existing?.name.orEmpty() }
                        val date = draft.date ?: creating?.start ?: existing?.let { today.coerceIn(it.start, it.end) }
                        draft.copy(trip = name, date = date ?: today)
                    }
                    else -> draft
                }
            }
        }

    /** A confirmation is the only entry point. No history, transcript or private field is logged here. */
    suspend fun apply(context: Context, actions: List<VoiceAction>): CommitResult = writer.withLock {
        val app = context.applicationContext
        val drafts = try { resolve(app, actions) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { return@withLock CommitResult(0, actions, "暂时读不到本机记录，未保存，请重试。") }
        withContext(Dispatchers.IO) { Batch(app, drafts).commit() }
    }
}

private class DraftProblem(val hint: String) : Exception()

/**
 * Validate the full proposal before any write. Each database commits its changes together.
 * A later storage failure leaves just the uncommitted actions (in spoken order) for retry.
 */
private class Batch(val app: Context, val drafts: List<VoiceAction>) {
    private val today = LocalDate.now()
    private val done = mutableSetOf<Int>()
    private val unchanged = mutableSetOf<Int>()
    private val writes = mutableListOf<suspend () -> Unit>()
    private var warning = ""

    private inline fun <reified T : VoiceAction> rows() =
        drafts.mapIndexedNotNull { i, action -> (action as? T)?.let { i to it } }

    private fun problem(i: Int, text: String): Nothing =
        throw DraftProblem(if (drafts.size > 1) "第 ${i + 1} 条，$text" else text)

    suspend fun commit(): CommitResult {
        val error = try {
            drafts.forEachIndexed { i, a ->
                when (a) {
                    is MemoVoice, is ItemVoice, is CycleVoice, is AnniversaryVoice,
                    is TripPlanDraft, is TripDraft, is ChoiceVoice -> Unit
                    else -> problem(i, "这条指令不能作为记录保存。")
                }
            }
            travel()
            items()
            choices()
            dates()
            memos()
            for (write in writes) write()
            null
        } catch (e: CancellationException) { throw e }
        catch (e: DraftProblem) { e.hint }
        catch (_: Exception) { "本机记录暂时无法保存，请重试。" }
        val saved = done.size
        val remaining = if (error == null) emptyList()
            else drafts.filterIndexed { i, _ -> i !in done }
        val message = when {
            error != null && saved > 0 -> "已保存 $saved 条，剩余 ${remaining.size} 条待确认。$error"
            error != null -> error
            saved == 0 -> "这些内容已记录，无需重复保存。"
            unchanged.isNotEmpty() -> "已保存 $saved 条，跳过 ${unchanged.size} 条重复内容。"
            else -> "已保存 $saved 条。"
        }
        return CommitResult(saved, remaining, message + warning)
    }

    private fun travel() {
        val plans = rows<TripPlanDraft>()
        val stops = rows<TripDraft>()
        if (plans.isEmpty() && stops.isEmpty()) return
        val store = TripStore.get(app)
        val original = store.plans()
        val oldStops = store.list()
        val nextPlans = mutableMapOf<Int, TripPlan>()
        val nextStops = mutableMapOf<Int, TripStop>()
        for ((i, a) in plans) {
            val name = a.name.trim()
            if (name.length !in 1..40) problem(i, "请说出旅行名称，最多 40 个字。")
            val start = a.start ?: problem(i, "请补充旅行开始日期。")
            val end = a.end ?: problem(i, "请补充旅行结束日期。")
            if (end < start) problem(i, "旅行结束日期不能早于出发日。")
            val plan = TripPlan(name, start, end)
            val before = (original + nextPlans.values).find { it.name == name }
            when {
                before == null -> nextPlans[i] = plan
                before == plan -> unchanged += i
                else -> problem(i, "已有同名旅行，日期不同，请核对。")
            }
        }
        val available = original + nextPlans.values
        for ((i, a) in stops) {
            if (a.trip.isEmpty() && available.isNotEmpty()) problem(i, "请明确这一站属于哪趟旅行。")
            if (a.missingTarget(a.trip, available.map { it.name })) problem(i, "找不到指定旅行，请先建档或修改旅行名称。")
            if (a.place.isBlank()) problem(i, "请补充地点或店名。")
            if (a.end != null && (a.start == null || a.start == a.end)) problem(i, "请核对这站的起止时间。")
            val row = try { a.asStop("我的旅行", today).validated() }
            catch (_: IllegalArgumentException) { problem(i, "请精简站点名称、交通方式或备注。") }
            val plan = available.find { it.name == row.trip }
            if (plan != null && row.date !in plan.start..plan.end) problem(i, "这站日期超出旅行范围，请修改日期或先调整旅行档案。")
            val previous = (oldStops + nextStops.values).find {
                it.trip == row.trip && it.date == row.date && it.place == row.place && it.start == row.start
            }
            when {
                previous == null -> nextStops[i] = row
                previous.copy(id = 0, photos = emptyList(), subplaces = emptyList()) == row -> unchanged += i
                else -> problem(i, "同一时间已有这个地点，请到旅行计划核对。")
            }
        }
        if (nextPlans.isEmpty() && nextStops.isEmpty()) return
        writes += {
            store.writableDatabase.transaction {
                if (store.plans() != original || store.list() != oldStops) throw DraftProblem("旅行刚有变动，请重新确认。")
                nextPlans.values.forEach { store.savePlan(null, it) }
                nextStops.values.forEach { store.save(it, requireExisting = available.isNotEmpty()) }
            }
            done += nextPlans.keys
            done += nextStops.keys
        }
    }

    private fun items() {
        val items = rows<ItemVoice>()
        if (items.isEmpty()) return
        val store = ItemStore.get(app)
        val original = store.list()
        val spots = mutableMapOf<Int, ItemSpot>()
        for ((i, a) in items) {
            val name = a.name.trim()
            val place = a.place?.trim().orEmpty()
            if (name.length !in 1..64 || place.length !in 1..240) problem(i, "请说清物品名和存放位置。")
            val found = original.filter { it.name == name }
            if (found.size > 1) problem(i, "有多件同名物品，请在物品页选择。")
            val pending = spots.values.find { it.name == name }
            val previous = pending ?: found.singleOrNull()
            when {
                previous?.place == place -> unchanged += i
                pending != null -> problem(i, "同一件物品有两个位置，请保留一个。")
                else -> spots[i] = ItemSpot(previous?.id ?: UUID.randomUUID().toString(), name, place, false, 0)
            }
        }
        if (spots.isEmpty()) return
        writes += {
            store.writableDatabase.transaction {
                if (store.list() != original) throw DraftProblem("物品记录刚有变动，请重新确认。")
                spots.values.forEach { store.save(it.id, it.name, it.place, keepPhoto = true, draft = null) }
            }
            done += spots.keys
        }
    }

    private fun choices() {
        val entries = rows<ChoiceVoice>()
        if (entries.isEmpty()) return
        val prefs = app.getSharedPreferences("daily_choices", Context.MODE_PRIVATE)
        val initial = mutableMapOf<String, String?>()
        val books = mutableMapOf<String, ChoiceBook>()
        val changed = mutableSetOf<Int>()
        for ((i, a) in entries) {
            val food = a.page == "food"
            if ((food && a.op != ChoiceOp.ADD) || (!food && a.page != "checklist") ||
                a.op == ChoiceOp.DRAW || a.op == ChoiceOp.OPEN) problem(i, "请选择要保存的菜单或清单操作。")
            val key = if (food) "menus" else "bags"
            val book = books.getOrPut(key) {
                val raw = prefs.getString(key, null)
                initial[key] = raw
                if (food) loadMenu(raw, mealAt(LocalTime.now().hour)) else raw?.let(ChoiceBook::decode) ?: packingIdeas
            }
            val review = a.review(book, a.group, a.items)
            if (review.next == null) {
                val found = book.groups.find { it.name == a.group } ?: problem(i, "没有找到指定分组，请核对名称。")
                val names = a.items.split('、', '，', ',', '\n').map(String::trim).filter(String::isNotEmpty)
                val repeated = when (a.op) {
                    ChoiceOp.CREATE -> true
                    ChoiceOp.RESET -> found.packed.isEmpty()
                    else -> names.isNotEmpty() && names.all { it in found.items } && when (a.op) {
                        ChoiceOp.CHECK -> names.all { it in found.packed }
                        ChoiceOp.UNCHECK -> names.none { it in found.packed }
                        else -> a.op == ChoiceOp.ADD
                    }
                }
                if (!repeated) problem(i, "请核对清单或菜单中的名称与项目。")
                unchanged += i
            } else {
                books[key] = review.next
                changed += i
            }
        }
        if (changed.isEmpty()) return
        val encoded = books.mapValues { it.value.encode() }
        writes += {
            // ChoicePage and drawOnce also mutate on main. Never replace an intervening draw.
            withContext(Dispatchers.Main.immediate) {
                if (initial.any { (key, before) -> prefs.getString(key, null) != before })
                    throw DraftProblem("清单或菜单刚有变动，请重新确认。")
                val editor = prefs.edit()
                encoded.forEach { (key, data) -> editor.putString(key, data) }
                editor.apply()
                done += changed
            }
        }
    }

    private fun dates() {
        val cycles = rows<CycleVoice>()
        val marks = rows<AnniversaryVoice>()
        if (cycles.isEmpty() && marks.isEmpty()) return
        val book = DateBook(app)
        val before = book.cycles
        val original = book.marks
        val records = before.toMutableList()
        val additions = original.toMutableList()
        val changedCycles = mutableSetOf<Int>()
        val changedMarks = mutableSetOf<Int>()
        for ((i, a) in cycles) {
            val day = a.day ?: problem(i, "请补充记录日期。")
            val old = records.firstOrNull { it.includes(day) }
            if (a.ending && old == null) problem(i, "找不到对应的开始记录，请先核对开始日期。")
            if (old != null && (a.ending && old.end != null && old.end != day ||
                    !a.ending && old.start != day && a.feeling.isBlank()))
                problem(i, "和已有记录重叠，请核对日期。")
            val draft = a.draft(old, today)
            val note = draft.feeling.split('、').map(String::trim).filter(String::isNotEmpty).distinct().joinToString("、")
            val row = draft.copy(feeling = note)
            if (note.length > 180) problem(i, "感受请控制在 180 个字以内。")
            row.error(today, records)?.let { problem(i, it) }
            if (row == old) unchanged += i else {
                if (old != null) records.remove(old)
                records += row
                changedCycles += i
            }
        }
        for ((i, a) in marks) {
            val date = a.day ?: problem(i, "请补充纪念日的日期。")
            val title = a.title.trim()
            if (title.length !in 1..40) problem(i, "请说出纪念日名称，最多 40 个字。")
            if (additions.any { it.date == date && it.kind == a.kind && it.title == title }) unchanged += i
            else {
                additions += DateMark(date, a.kind, title)
                changedMarks += i
            }
        }
        if (changedCycles.isEmpty() && changedMarks.isEmpty()) return
        writes += {
            withContext(Dispatchers.Main.immediate) {
                if (book.cycles != before || book.marks != original) throw DraftProblem("日期记录刚有变动，请重新确认。")
                // DateBook reschedules existing private reminders without enabling new ones.
                if (changedCycles.isNotEmpty()) {
                    book.cycles = records
                    done += changedCycles
                }
                if (changedMarks.isNotEmpty()) {
                    book.marks = additions
                    done += changedMarks
                }
            }
        }
    }

    private fun memos() {
        val memos = rows<MemoVoice>()
        if (memos.isEmpty()) return
        val repo = ReminderRepository(app)
        val existing = repo.list().filterNot { it.completed }.map { it.title to it.dueAt }.toMutableSet()
        val pending = mutableMapOf<Int, Reminder>()
        for ((i, a) in memos) {
            val due = a.dueAt ?: problem(i, "还缺提醒时间，请补充几点提醒。")
            if (a.needsTime || due <= System.currentTimeMillis()) problem(i, "请换一个将来的提醒时间。")
            val title = a.title.trim()
            if (title.length !in 1..200) problem(i, "请说出待办内容，最多 200 个字。")
            if (existing.add(title to due)) pending[i] = Reminder(title = title, dueAt = due, priority = 2).validated()
            else unchanged += i
        }
        if (pending.isEmpty()) return
        writes += {
            val scheduler = ReminderScheduler(app)
            val rows = repo.database.transaction {
                val latest = repo.list().filterNot { it.completed }.map { it.title to it.dueAt }.toSet()
                if (pending.values.any { (it.title to it.dueAt) in latest })
                    throw DraftProblem("待办刚有变动，请重新确认。")
                pending.values.map { it.copy(id = repo.save(it)) }
            }
            done += pending.keys
            // The DB write is already durable. Never repeat an insert just because an alarm failed.
            for (row in rows) {
                try { scheduler.schedule(row) }
                catch (_: RuntimeException) { warning = "提醒调度失败，请重新打开应用恢复。" }
            }
            if (warning.isEmpty()) {
                val manager = app.getSystemService(NotificationManager::class.java)
                warning = when {
                    !manager.areNotificationsEnabled() ||
                        manager.getNotificationChannel(ReminderReceiver.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE ->
                        "通知未开启，请在设置中允许事项提醒。"
                    !scheduler.canScheduleExact() -> "未开启精确闹钟，提醒可能延迟。"
                    else -> ""
                }
            }
        }
    }
}
