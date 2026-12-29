package com.lumendesk.stream.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class MsgRole { USER, MODEL, TOOL, SYS, ERROR }

data class ChatMessage(
    val id: Long,
    val role: MsgRole,
    val text: String
)

enum class ConnectionPhase { IDLE, CONNECTING, LIVE, ERROR }

data class UiState(
    val phase: ConnectionPhase = ConnectionPhase.IDLE,
    val statusText: String = "Ready — paste your AI Studio key to start",
    val framesSent: Int = 0,
    val toolCount: Int = 69,
    val drivingMode: Boolean = false,
    val drivingAudioOnly: Boolean = false,
    val speakerOn: Boolean = false,
    val activeKeyLabel: String = "0/0",
    val activeModelsLabel: String = "live-1 + carbon",
    val detectedMarks: Int = 0,
    val lastTapInfo: String = "",
    val latestPreviewJpeg: ByteArray? = null,
    val privacyShieldActive: Boolean = false,
    val thermalStatusText: String = "",
    val activeGameLabel: String = "",
    val activeGenreLabel: String = "",
    val isMuted: Boolean = false,
    val micLevel: Float = 0f,
    val isRingActive: Boolean = false,
    val isAccessibilityReady: Boolean = false,
    val isOverlayReady: Boolean = false,
    val isMicReady: Boolean = false,
    val isNotificationReady: Boolean = false,
    val isBrightnessReady: Boolean = false,
    val isNotifAccessReady: Boolean = false,
    val isCallReady: Boolean = false,
    val messages: List<ChatMessage> = listOf(
        ChatMessage(
            id = 1L,
            role = MsgRole.SYS,
            text = "Grant the permissions above, add your Google AI Studio API key, then tap Start Stream. Set-of-Mark #IDs + full physical pixel mapping + 3× ruler zoom-verify give pixel-perfect taps across every app."
        )
    )
)

object StreamState {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var nextId = 2L
    private var openUserId: Long? = null
    private var openModelId: Long? = null

    fun update(block: (UiState) -> UiState) {
        _state.update(block)
    }

    fun setStatus(phase: ConnectionPhase, text: String) {
        _state.update { it.copy(phase = phase, statusText = text) }
    }

    fun addMessage(role: MsgRole, text: String) {
        if (text.isBlank()) return
        val msg = ChatMessage(nextId++, role, text)
        _state.update { cur ->
            cur.copy(messages = (cur.messages + msg).takeLast(120))
        }
    }

    fun appendBubble(role: MsgRole, chunk: String) {
        if (chunk.isEmpty()) return
        _state.update { cur ->
            val activeId = if (role == MsgRole.USER) openUserId else openModelId
            val idx = if (activeId != null) cur.messages.indexOfLast { it.id == activeId } else -1
            if (idx >= 0) {
                val updated = cur.messages.toMutableList()
                updated[idx] = updated[idx].copy(text = updated[idx].text + chunk)
                cur.copy(messages = updated)
            } else {
                val newId = nextId++
                if (role == MsgRole.USER) openUserId = newId else openModelId = newId
                cur.copy(messages = (cur.messages + ChatMessage(newId, role, chunk)).takeLast(120))
            }
        }
    }

    fun resetTurnBubbles() {
        openUserId = null
        openModelId = null
    }

    fun clearMessages() {
        resetTurnBubbles()
        _state.update { it.copy(messages = emptyList()) }
    }
}
