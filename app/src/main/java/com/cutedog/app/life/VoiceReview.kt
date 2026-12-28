package com.cutedog.app.life

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.MainThread
import com.cutedog.app.MainActivity
import com.cutedog.app.PetChatActivity
import com.cutedog.app.chat.ChatRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Serializable
import java.time.ZonedDateTime
import java.util.UUID

/** MainActivity is exported. Only hand it a one-use reference, never accept a transcript from an intent. */
internal data class VoiceReview(val action: VoiceAction, val id: String = UUID.randomUUID().toString()) : Serializable {
    companion object {
        private const val EXTRA = "com.cutedog.app.VOICE_REVIEW"
        private var pending: VoiceReview? = null
        private var expiresAt = 0L

        @MainThread
        fun take(intent: Intent): VoiceReview? {
            val request = pending ?: return null
            if (intent.getStringExtra(EXTRA) != request.id) return null
            pending = null
            intent.removeExtra(EXTRA)
            return request.takeIf { SystemClock.elapsedRealtime() < expiresAt }
        }

        @MainThread
        fun open(context: Context, action: VoiceAction): Boolean {
            val request = VoiceReview(action)
            if (context is MainActivity) {
                context.showVoiceReview(request)
                return true
            }
            pending = request
            expiresAt = SystemClock.elapsedRealtime() + 30_000
            return try {
                context.startActivity(Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA, request.id))
                if (context is PetChatActivity) context.finish()
                true
            } catch (_: RuntimeException) {
                pending = null
                false
            }
        }

        suspend fun route(
            context: Context, text: String, status: (String) -> Unit, voice: Boolean = true,
            command: VoiceAction? = parseVoiceAction(text), history: ChatRepository? = null,
            onAnswer: (LocalAnswer) -> Unit = {}
        ): Boolean {
            val action = command ?: return false
            val answer = if (action.isQuestion()) {
                try {
                    withContext(Dispatchers.IO) {
                        val now = ZonedDateTime.now()
                        if (action is ChoiceVoice) action.drawOnce(context, now) else action.answer(context, text, now)
                    } ?: return false
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    // Never fall through to an invented model answer when local storage is unavailable.
                    val error = "暂时读取不了本机记录，稍后再试试吧。"
                    LocalAnswer(error, error)
                }
            } else null
            val recorded = try {
                withContext(Dispatchers.IO) { (history ?: ChatRepository(context)).addVoiceCommand(text, voice, answer?.text) }
                true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
            withContext(Dispatchers.Main.immediate) {
                if (answer != null) {
                    val result = if (recorded) answer else LocalAnswer(answer.text + "\n本次未能写入聊天记录。",
                        "本次未能写入聊天记录。", saved = false)
                    status(result.text)
                    onAnswer(result)
                    return@withContext
                }
                status(when {
                    !recorded -> "本次指令未能写入聊天记录。"
                    else -> "正在打开对应工具。若未自动弹出，可到「陪伴」点「查看指令」。"
                })
                val fallback = if (recorded) "请到「陪伴」点「查看指令」。" else "未能打开对应工具，请重试。"
                val fromOverlay = context === context.applicationContext
                fun showFallback() = Toast.makeText(context, fallback, Toast.LENGTH_LONG).show()
                if (!open(context, action)) {
                    status(fallback)
                    if (fromOverlay) showFallback()
                } else if (fromOverlay) {
                    // Some launchers silently block background starts. Only show a generic
                    // hint if MainActivity has not consumed this exact one-time request.
                    val requestId = pending?.id ?: return@withContext
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (pending?.id == requestId) showFallback()
                    }, 2500)
                }
            }
            return true
        }

        // Reopening a conversation must not draw a second meal.
        fun fromHistory(action: VoiceAction): VoiceAction = when {
            action is ChoiceVoice && action.op == ChoiceOp.DRAW -> action.copy(op = ChoiceOp.OPEN)
            action is LocalQuestion && action.kind == QuestionKind.PACKING -> ChoiceVoice(ChoiceOp.OPEN, action.keyword)
            else -> action
        }
    }
}
