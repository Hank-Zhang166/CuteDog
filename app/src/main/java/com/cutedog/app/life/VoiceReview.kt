package com.cutedog.app.life

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.annotation.MainThread
import com.cutedog.app.MainActivity
import com.cutedog.app.PetChatActivity
import com.cutedog.app.chat.ChatRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Serializable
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

        suspend fun route(context: Context, text: String, status: (String) -> Unit): Boolean {
            val action = parseVoiceAction(text) ?: return false
            // Bare “X 在哪里” can also be a geography question. Only infer storage for known objects.
            if (action is ItemVoice && action.place == null && !itemQuestion.containsMatchIn(text)) {
                val known = withContext(Dispatchers.IO) {
                    try { ItemSpot.search(ItemStore.get(context).list(), action.name).isNotEmpty() }
                    catch (_: android.database.SQLException) { false }
                }
                if (!known) return false
            }
            val recorded = try {
                withContext(Dispatchers.IO) { ChatRepository(context).addVoiceCommand(text) }
                true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
            withContext(Dispatchers.Main.immediate) {
                status(when {
                    !recorded -> "本次指令未能写入聊天记录。"
                    else -> "正在打开对应工具。若未自动弹出，可到「陪伴」点「查看指令」。"
                })
                if (!open(context, action)) status(if (recorded) "请到「陪伴」点「查看指令」。" else "未能打开对应工具，请重试。")
            }
            return true
        }

        private val itemQuestion = Regex("放|收|藏|我的|找找|找一下|护照|钥匙|证件|身份证|银行卡|耳机|充电器|眼镜|手机|钱包|雨伞")
    }
}
