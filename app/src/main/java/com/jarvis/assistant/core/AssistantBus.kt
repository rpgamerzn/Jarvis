package com.jarvis.assistant.core

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-wide UI state shared by the engine, the foreground service and the activity.
 */
object AssistantBus {

    enum class State { OFF, LISTENING, AWAKE, THINKING, SPEAKING }

    data class Msg(
        val id: Long,
        val fromUser: Boolean,
        val text: String,
        val at: Long = System.currentTimeMillis()
    )

    val state = MutableStateFlow(State.OFF)
    val status = MutableStateFlow("Offline")
    val messages = MutableStateFlow<List<Msg>>(emptyList())
    val micLevel = MutableStateFlow(0f)
    val serviceRunning = MutableStateFlow(false)

    private val counter = AtomicLong(0)

    fun addUser(text: String) {
        messages.update { it + Msg(counter.incrementAndGet(), true, text) }
    }

    fun addJarvis(text: String) {
        messages.update { it + Msg(counter.incrementAndGet(), false, text) }
    }

    fun clear() {
        messages.value = emptyList()
    }
}
