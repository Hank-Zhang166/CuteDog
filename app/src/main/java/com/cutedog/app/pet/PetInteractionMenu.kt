package com.cutedog.app.pet

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object PetInteractionMenu {
    private val chat = MutableStateFlow(false)
    val chatVisible = chat.asStateFlow()

    fun setChatVisible(visible: Boolean) { chat.value = visible }

    const val CHAT = "open_chat"
    data class Action(val intent: String, val label: String)

    // Chat and the microphone are utilities above the five pairs of dog actions.
    val actions = listOf(
        Action("ball", "投球"), Action("treat", "喂食"),
        Action("pet", "摸摸"), Action("cuddle", "抱抱"),
        Action("wave", "打招呼"), Action("touch_tail", "摇尾巴"),
        Action("jump", "蹦一下"), Action("trot", "慢跑"),
        Action("call", "呼唤"), Action("sleep", "陪我休息"),
    )
}
