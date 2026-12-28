package com.cutedog.app.pet

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import com.cutedog.app.chat.ChatRepository
import com.cutedog.app.life.*
import com.cutedog.app.voice.DesktopCommands
import kotlinx.coroutines.*
import java.time.ZonedDateTime

/** One session per visible dog. Only a released final utterance can change the proposal. */
internal class DesktopReview(
    private val context: Context,
    private val scope: CoroutineScope,
    private val usable: () -> Boolean,
    private val viewport: () -> Rect,
    private val anchor: () -> Rect,
    private val onOpen: () -> Unit,
    private val onTouch: () -> Unit,
    private val onHold: (HoldToTalk.Action) -> Boolean
) : DesktopCommands {
    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(WindowManager::class.java)
    private var panel: ReviewPanel? = null
    private var actions = emptyList<VoiceAction>()
    private var previous: List<VoiceAction>? = null
    private var epoch = 0L
    private var saving = false
    private var recording = false
    private var answer: LocalAnswer? = null
    private val expire = Runnable { if (!saving && !recording) dismiss() }

    private fun keepAlive() {
        main.removeCallbacks(expire)
        if (panel != null) main.postDelayed(expire, if (actions.isEmpty()) 28_000L else 90_000L)
    }

    fun dismiss() {
        epoch++
        main.removeCallbacks(expire)
        val view = panel
        panel = null
        actions = emptyList()
        previous = null
        answer = null
        if (view != null) runCatching { wm.removeViewImmediate(view) }
    }

    fun listening(active: Boolean) {
        recording = active
        panel?.listening(active)
        keepAlive()
    }

    override fun showAnswer(result: LocalAnswer) {
        if (!usable() || saving || actions.isNotEmpty()) return
        answer = result
        render("")
    }

    // The last draw stays local. Its name is never substituted into an online request.
    private val addMeal = Regex("""^(?:请|帮我)?把(?:刚才|刚刚)?(?:抽到的|选的|推荐的)?(?:这家店|那家店|这个|它|这道菜|这家餐厅|这个店|刚才的菜)(?:加入|加到|放到|记到)(.{1,40}?)(?:的行程|的旅行计划|里|中)?[。！!]*$""")

    override suspend fun consume(text: String, history: ChatRepository): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!usable() || saving) return@withContext true
        val token = epoch
        val before = actions
        val now = ZonedDateTime.now()
        val meal = answer?.dish
        val target = if (meal != null) addMeal.matchEntire(text.trim())?.groupValues?.get(1) else null
        val input = if (meal != null && target != null) {
            BatchInput(listOf(TripDraft(place = meal, trip = target, category = TripKind.FOOD)))
        } else withContext(Dispatchers.Default) { VoiceBatch.parse(text, now, before) }
        if (token != epoch || saving || !usable()) return@withContext true
        if (input == null) return@withContext false
        val proposed = if (input.command == "review") {
            try { VoiceCommit.resolve(context, input.actions) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                toast("暂时无法核对本机记录，没有保存。")
                return@withContext true
            }
        } else before
        if (token != epoch || !usable() || saving) return@withContext true
        val summary = when (input.command) {
            "cancel" -> "已取消这组草稿。"
            "confirm" -> null
            "clarify" -> input.hint
            else -> if (before.isEmpty() && proposed.size == 1) null else
                "待确认的内容\n" + proposed.mapIndexed { i, row ->
                    val line = row.line()
                    "${i + 1}. ${line.main} · ${line.detail}"
                }.joinToString("\n")
        }
        val recorded = try {
            withContext(Dispatchers.IO) { history.addVoiceCommand(text, voice = true, answer = summary) }
            true
        } catch (cancel: CancellationException) { throw cancel }
          catch (_: Exception) { false }
        if (token != epoch || saving || !usable()) return@withContext true
        if (!recorded) toast("没有写入聊天记录。")
        when (input.command) {
            "confirm" -> commit()
            "cancel" -> dismiss()
            "clarify" -> {
                if (before.isNotEmpty()) render(input.hint) else {
                    answer = LocalAnswer(input.hint, "")
                    render("")
                }
            }
            else -> {
                answer = null
                revise(proposed, input.hint)
            }
        }
        true
    }

    private fun revise(next: List<VoiceAction>, message: String = "") {
        if (saving || recording) return
        if (next.isEmpty()) { dismiss(); return }
        epoch++
        previous = actions.takeIf { it.isNotEmpty() && it != next }
        actions = next
        render(message)
    }

    private fun commit() {
        if (!usable() || saving || recording || actions.isEmpty() || panel == null) return
        val batch = actions
        val token = ++epoch
        saving = true
        panel?.busy()
        // Completing a confirmed write must not depend on the overlay's microphone coroutine.
        scope.launch {
            try {
                val result = withContext(NonCancellable) {
                    VoiceCommit.apply(context, batch).also {
                        if (it.saved > 0) DesktopUpdates.notifySaved()
                    }
                }
                if (token != epoch || !usable()) return@launch
                if (result.remaining.isEmpty()) {
                    dismiss()
                    toast(result.message)
                } else {
                    previous = null
                    actions = result.remaining
                    render(result.message)
                }
            } finally { saving = false }
        }
    }

    private fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    private fun render(hint: String) {
        if (!usable()) { dismiss(); return }
        val view = panel ?: ReviewPanel(context,
            onHold = { if (!saving) onHold(it) else false },
            onConfirm = ::commit,
            onCancel = { if (!saving && !recording) dismiss() },
            onOutside = { x, y ->
                // Same-UID outside touches carry coordinates; keep a follow-up hold on the dog.
                if (!recording && !saving && !anchor().contains(x, y)) dismiss()
            },
            onRemove = { remove -> revise(actions.filterIndexed { i, _ -> i != remove }) },
            onUndo = { if (!recording && !saving) previous?.let { old -> previous = null; actions = old; epoch++; render("") } },
            onContact = { onTouch(); keepAlive() },
            onDetails = {
                val row = actions.singleOrNull()
                if (row != null && !recording && !saving && !VoiceReview.open(context, row))
                    toast("暂时打不开编辑页，草稿已保留。")
            }
        ).also { panel = it }
        view.show(actions, previous != null, hint, answer)
        reposition()
        if (panel != null) {
            keepAlive()
            onOpen()
        }
    }

    fun reposition() {
        val view = panel ?: return
        if (!usable()) { dismiss(); return }
        val rect = view.place(viewport(), anchor())
        if (rect == null) { dismiss(); toast("可用空间不足，请在「陪伴」里查看指令。"); return }
        val params = WindowManager.LayoutParams(rect.width(), rect.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            title = "CuteDog voice review"
            if (actions.any { it is ItemVoice || it is CycleVoice } || answer != null)
                flags = flags or WindowManager.LayoutParams.FLAG_SECURE
            gravity = Gravity.TOP or Gravity.LEFT
            x = rect.left
            y = rect.top
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        try {
            if (view.isAttachedToWindow) wm.updateViewLayout(view, params) else wm.addView(view, params)
        } catch (_: RuntimeException) {
            dismiss()
            toast("无法显示核对卡，请到「陪伴」查看指令。")
        }
    }
}
