package com.cutedog.app.voice.doubao

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.cutedog.app.PetChatActivity
import com.cutedog.app.chat.ChatRepository
import com.cutedog.app.life.ChoiceBook
import com.cutedog.app.life.ChoiceGroup
import com.cutedog.app.voice.RealtimeVoiceConversation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sin

class RealtimeConversationDeviceTest {
    @Test fun microphoneAndPlaybackKeepBothRowsInSharedHistory() = verifyTurn(meal = false)
    @Test fun localMealReplacesServerGuessBeforePlaybackAndPersistsOnce() = verifyTurn(meal = true)

    private fun verifyTurn(meal: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        assumeTrue(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        val settings = DoubaoSettings(app)
        assumeTrue("Do not replace existing credentials", !settings.hasVoiceKey && !settings.hasSearchKey)
        val history = ChatRepository(app)
        val oldIds = history.messages().map { it.id }.toSet()
        val question = if (meal) "今天中午我吃什么嘛？" else "小狗在吗？"
        val answer = if (meal) "我帮你在候选菜单里抽了一签，今天吃炒米粉！" else "我在这里呀！"
        val guess = "今天吃错误的猜测！"
        val meals = app.getSharedPreferences("voice_meal_fixture", Context.MODE_PRIVATE)
        val finished = CompletableDeferred<String>()
        val commits = AtomicInteger()
        val sessions = AtomicInteger()
        val spoken = AtomicReference<String>()
        val audioFrames = AtomicInteger()
        val client = DoubaoRealtimeClient(WebSocket.Factory { request, listener ->
            object : WebSocket {
                override fun request() = request
                override fun queueSize() = 0L
                override fun cancel() = Unit
                override fun close(code: Int, reason: String?) = true
                override fun send(bytes: ByteString) = false
                private fun deliver(type: String, key: String = "", value: String = "") {
                    val event = JSONObject().put("type", type)
                    if (key.isNotEmpty()) event.put(key, value)
                    listener.onMessage(this, event.toString())
                }

                private fun playFixture() {
                    val pcm = ByteArray(9600)
                    for (frame in 0 until pcm.size / 2) {
                        val sample = (sin(2 * Math.PI * frame / 54.0) * 1800).toInt()
                        pcm[frame * 2] = sample.toByte()
                        pcm[frame * 2 + 1] = (sample shr 8).toByte()
                    }
                    deliver("response.output_audio.delta", "delta", Base64.getEncoder().encodeToString(pcm))
                    deliver("response.output_audio.done")
                    deliver("response.done")
                }

                override fun send(text: String): Boolean {
                    val event = JSONObject(text)
                    when (event.getString("type")) {
                        "session.create" -> {
                            val dialog = event.getJSONObject("extension").getJSONObject("dialog")
                            val first = sessions.incrementAndGet() == 1
                            assertEquals(first, dialog.getJSONObject("extra").getBoolean("enable_volc_websearch"))
                            if (!first) assertFalse(dialog.has("dialog_context"))
                            deliver("session.created")
                        }
                        "input_audio_buffer.append" -> audioFrames.incrementAndGet()
                        "input_audio_buffer.commit" -> {
                            commits.incrementAndGet()
                            if (meal) {
                                deliver("response.output_text.done", "text", guess)
                                playFixture()
                            }
                            deliver("conversation.item.input_audio_transcription.completed", "transcript", question)
                            if (!meal) {
                                deliver("response.output_text.done", "text", answer)
                                playFixture()
                            }
                        }
                        "speech_text_buffer.replacement.append" -> spoken.set(event.getString("text"))
                        "speech_text_buffer.replacement.commit" -> playFixture()
                        "session.close" -> deliver("session.closed")
                    }
                    return true
                }
            }
        })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            if (meal) {
                val menu = ChoiceBook(listOf(ChoiceGroup("正餐", listOf("炒米粉", "牛肉面"), draws = listOf("牛肉面"))))
                meals.edit().putString("menus", menu.encode()).commit()
            }
            settings.save("test-voice-key", "test-search-key")
            settings.microphoneUploadAccepted = true
            ActivityScenario.launch(PetChatActivity::class.java).use { scenario ->
                lateinit var conversation: RealtimeVoiceConversation
                var lastStatus = ""
                scenario.onActivity { activity ->
                    val isolated = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String, mode: Int) =
                            if (name == "daily_choices") meals else super.getSharedPreferences(name, mode)
                    }
                    conversation = RealtimeVoiceConversation(if (meal) isolated else activity, scope, { status ->
                        lastStatus = status
                    }, { error("Fixture must already have credentials") }, client,
                        onTurnEnd = { finished.complete(lastStatus) })
                    assertTrue(conversation.start())
                }
                try {
                    runBlocking {
                        withTimeout(8_000) {
                            while (audioFrames.get() < 8) delay(20)
                        }
                    }
                    assertEquals(0, commits.get())
                    assertFalse(finished.isCompleted)
                    scenario.onActivity { assertTrue(conversation.submit()) }
                    assertEquals(answer, runBlocking { withTimeout(8_000) { finished.await() } })
                    assertEquals(1, commits.get())
                    assertEquals(if (meal) 2 else 1, sessions.get())
                    if (meal) {
                        assertEquals(answer, spoken.get())
                        assertEquals(listOf("牛肉面", "炒米粉"), ChoiceBook.decode(meals.getString("menus", null)!!).current!!.draws)
                    }
                    val newRows = history.messages().filterNot { it.id in oldIds }
                    assertEquals(listOf(question, answer), newRows.map { it.content })
                    assertTrue(newRows.all { it.voice && it.localCommand == meal })
                } finally { scenario.onActivity { conversation.close() } }
            }
        } finally {
            scope.cancel()
            settings.clear()
            if (meal) meals.edit().remove("menus").commit()
            history.messages().filter { it.id !in oldIds && it.content in listOf(question, answer, guess) }
                .forEach { history.deleteMessage(it.id) }
        }
    }
}
