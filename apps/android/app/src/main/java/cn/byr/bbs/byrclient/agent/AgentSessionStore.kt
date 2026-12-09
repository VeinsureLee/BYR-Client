package cn.byr.bbs.byrclient

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

internal data class AiSessionState(
    val sessionId: String,
    val conversationId: String = "",
    val messages: List<AiUiMessage> = emptyList(),
    val streaming: Boolean = false,
    val loadingHistory: Boolean = false,
    val error: String = "",
    val inputText: String = "",
    val pendingQuote: FloorQuotePayload? = null,
    val quoteConsumed: Boolean = false,
    val webSearchOverride: Boolean? = null,
)

internal data class AiSessionsSnapshot(
    val sessions: Map<String, AiSessionState> = emptyMap(),
    val slots: Map<String, String> = emptyMap(),
    val historyRevision: Int = 0,
) {
    fun forSlot(slotKey: String): AiSessionState? {
        val id = slots[slotKey] ?: return null
        return sessions[id]
    }
}

/**
 * ViewModel-owned AI conversation session store. Streaming jobs run in
 * [scope] (viewModelScope) instead of any composable's coroutine scope so
 * switching tabs, opening cited threads, starting another chat, or moving the
 * app to the background never drops or cancels an active reply.
 */
internal class AiSessionStore(
    private val scope: CoroutineScope,
    private val callApi: suspend (String, JSONObject) -> JSONObject,
    private val streamApi: suspend (String, JSONObject, (JSONObject) -> Unit) -> JSONObject,
    private val currentEpoch: () -> Int,
    private val onProviderUsed: (String) -> Unit,
) {
    private val _state = MutableStateFlow(AiSessionsSnapshot())
    val state: StateFlow<AiSessionsSnapshot> = _state.asStateFlow()

    private val jobs = HashMap<String, Job>()
    private val convToSession = HashMap<String, String>()

    fun ensureSlot(
        slotKey: String,
        initialConversationId: String = "",
        initialQuote: FloorQuotePayload? = null,
    ): String {
        val current = _state.value
        val existingId = current.slots[slotKey]
        if (existingId != null && existingId in current.sessions) {
            return existingId
        }
        val reusedId = initialConversationId.takeIf(String::isNotBlank)?.let { convToSession[it] }
            ?.takeIf { it in current.sessions }
        if (reusedId != null) {
            _state.update { it.copy(slots = it.slots + (slotKey to reusedId)) }
            return reusedId
        }
        val sessionId = initialConversationId.takeIf(String::isNotBlank) ?: "local-${UUID.randomUUID().toString().substring(0, 8)}"
        val created = AiSessionState(
            sessionId = sessionId,
            conversationId = initialConversationId,
            pendingQuote = initialQuote,
            quoteConsumed = initialQuote == null,
        )
        if (initialConversationId.isNotBlank()) {
            convToSession[initialConversationId] = sessionId
        }
        _state.update { snap ->
            snap.copy(
                sessions = snap.sessions + (sessionId to created),
                slots = snap.slots + (slotKey to sessionId),
            )
        }
        if (initialConversationId.isNotBlank()) {
            loadHistoryIfNeeded(sessionId)
        }
        return sessionId
    }

    fun updateInput(slotKey: String, text: String) {
        val id = _state.value.slots[slotKey] ?: return
        updateSession(id) { it.copy(inputText = text) }
    }

    fun clearPendingQuote(slotKey: String) {
        val id = _state.value.slots[slotKey] ?: return
        updateSession(id) { it.copy(pendingQuote = null, quoteConsumed = true) }
    }

    fun setWebSearchOverride(slotKey: String, enabled: Boolean) {
        val id = _state.value.slots[slotKey] ?: return
        updateSession(id) { it.copy(webSearchOverride = enabled) }
    }

    /**
     * Switches [slotKey] to a fresh conversation without cancelling any other
     * conversation that may still be streaming in the background.
     */
    fun startNewChat(slotKey: String) {
        val newId = "local-${UUID.randomUUID().toString().substring(0, 8)}"
        val previous = _state.value.forSlot(slotKey)
        val created = AiSessionState(
            sessionId = newId,
            quoteConsumed = true,
            webSearchOverride = previous?.webSearchOverride,
        )
        _state.update { snap ->
            snap.copy(
                sessions = snap.sessions + (newId to created),
                slots = snap.slots + (slotKey to newId),
            )
        }
        pruneIdleSessions()
    }

    /**
     * Switches [slotKey] to historical (or currently streaming) conversation [conversationId].
     * Any other active stream keeps running in the background and persists when done.
     */
    fun selectConversation(slotKey: String, conversationId: String) {
        if (conversationId.isBlank()) return
        val current = _state.value
        val existingId = convToSession[conversationId]?.takeIf { it in current.sessions }
        if (existingId != null) {
            _state.update { it.copy(slots = it.slots + (slotKey to existingId)) }
            loadHistoryIfNeeded(existingId)
            return
        }
        val previous = current.forSlot(slotKey)
        val created = AiSessionState(
            sessionId = conversationId,
            conversationId = conversationId,
            quoteConsumed = true,
            webSearchOverride = previous?.webSearchOverride,
        )
        convToSession[conversationId] = conversationId
        _state.update { snap ->
            snap.copy(
                sessions = snap.sessions + (conversationId to created),
                slots = snap.slots + (slotKey to conversationId),
            )
        }
        loadHistoryIfNeeded(conversationId)
        pruneIdleSessions()
    }

    fun loadHistoryIfNeeded(sessionId: String) {
        val session = _state.value.sessions[sessionId] ?: return
        val convId = session.conversationId
        if (convId.isBlank() || session.messages.isNotEmpty() || session.streaming || session.loadingHistory) return
        val epochAtStart = currentEpoch()
        updateSession(sessionId) { it.copy(loadingHistory = true, error = "") }
        scope.launch {
            try {
                val loaded = callApi("LoadAIConversation", flowArgs("conversationId" to convId))
                    .optJSONObject("data")
                if (currentEpoch() != epochAtStart) return@launch
                if (loaded != null) {
                    val resolvedId = loaded.optString("id", convId).ifBlank { convId }
                    convToSession[resolvedId] = sessionId
                    val msgs = jsonToUiMessages(loaded.optJSONArray("messages").readingObjects())
                    updateSession(sessionId) { cur ->
                        if (cur.streaming || cur.messages.isNotEmpty()) cur.copy(loadingHistory = false)
                        else cur.copy(conversationId = resolvedId, messages = msgs, loadingHistory = false)
                    }
                } else {
                    updateSession(sessionId) { it.copy(loadingHistory = false) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (currentEpoch() != epochAtStart) return@launch
                updateSession(sessionId) {
                    it.copy(
                        loadingHistory = false,
                        error = failure.message.orEmpty().ifBlank { "无法加载历史对话" },
                    )
                }
            }
        }
    }

    fun sendQuestion(
        slotKey: String,
        rawQuestion: String,
        providerId: String,
        webSearchOn: Boolean,
    ) {
        val question = rawQuestion.trim()
        val sessionId = _state.value.slots[slotKey] ?: ensureSlot(slotKey)
        val session = _state.value.sessions[sessionId] ?: return
        if (question.isEmpty() || session.streaming) return

        val epochAtStart = currentEpoch()
        val quoteSnapshot = session.pendingQuote
        val userMsgId = "u-${System.nanoTime()}"
        val assistantMsgId = "a-${System.nanoTime()}"

        updateSession(sessionId) { cur ->
            cur.copy(
                inputText = "",
                pendingQuote = null,
                quoteConsumed = true,
                error = "",
                streaming = true,
                messages = cur.messages + listOf(
                    AiUiMessage(
                        id = userMsgId,
                        role = "user",
                        content = question,
                        quote = quoteSnapshot?.toJson(),
                    ),
                    AiUiMessage(
                        id = assistantMsgId,
                        role = "assistant",
                        content = "",
                        streaming = true,
                    ),
                ),
            )
        }

        val payload = JSONObject()
            .put("question", question)
            .put("generation", epochAtStart)
            .put("webSearch", webSearchOn)
        if (session.conversationId.isNotBlank()) payload.put("conversationId", session.conversationId)
        if (providerId.isNotBlank()) payload.put("provider", providerId)
        if (quoteSnapshot != null) payload.put("quote", quoteSnapshot.toJson())

        fun updateAssistant(transform: (AiUiMessage) -> AiUiMessage) {
            updateSession(sessionId) { cur ->
                val idx = cur.messages.indexOfLast { it.id == assistantMsgId }
                if (idx < 0) cur else {
                    val copy = cur.messages.toMutableList()
                    copy[idx] = transform(copy[idx])
                    cur.copy(messages = copy)
                }
            }
        }

        val job = scope.launch {
            try {
                val finalEnvelope = streamApi("AskAI", payload) { ev ->
                    if (currentEpoch() != epochAtStart) return@streamApi
                    val cid = ev.optString("conversationId")
                    if (cid.isNotBlank()) {
                        convToSession[cid] = sessionId
                        updateSession(sessionId) { cur ->
                            if (cur.conversationId == cid) cur else cur.copy(conversationId = cid)
                        }
                    }
                    when (ev.optString("type")) {
                        "start" -> {
                            val usedProvider = ev.optString("provider")
                            if (usedProvider.isNotBlank()) onProviderUsed(usedProvider)
                            bumpHistoryRevision()
                        }
                        "delta" -> {
                            val chunk = ev.optString("delta")
                            if (chunk.isNotEmpty()) {
                                updateAssistant { it.copy(content = it.content + chunk) }
                            }
                        }
                        "reset_content" -> {
                            updateAssistant { it.copy(content = "") }
                        }
                        "tool_start" -> {
                            val tool = ev.optJSONObject("tool")
                            if (tool != null) {
                                val uiTool = AiUiTool(
                                    name = tool.optString("name"),
                                    label = tool.optString("label"),
                                    running = true,
                                )
                                updateAssistant { it.copy(tools = it.tools + uiTool) }
                            }
                        }
                        "tool_done" -> {
                            val tool = ev.optJSONObject("tool")
                            if (tool != null) {
                                val doneLabel = tool.optString("label")
                                val doneName = tool.optString("name")
                                updateAssistant { msg ->
                                    val updated = msg.tools.toMutableList()
                                    val pos = updated.indexOfLast { it.running && (it.label == doneLabel || it.name == doneName) }
                                    val finished = AiUiTool(
                                        name = doneName,
                                        label = doneLabel,
                                        summary = tool.optString("summary"),
                                        running = false,
                                        failed = tool.optBoolean("failed"),
                                    )
                                    if (pos >= 0) updated[pos] = finished else updated.add(finished)
                                    msg.copy(tools = updated)
                                }
                            }
                        }
                        "citations" -> {
                            val cites = ev.optJSONArray("citations").readingObjects()
                            if (cites.isNotEmpty()) {
                                updateAssistant { it.copy(citations = cites) }
                            }
                        }
                        "done" -> {
                            val finalMsg = ev.optJSONObject("message")
                            val cites = ev.optJSONArray("citations").readingObjects()
                            updateAssistant { current ->
                                current.copy(
                                    content = finalMsg?.optString("content")?.ifBlank { current.content } ?: current.content,
                                    citations = if (cites.isNotEmpty()) cites else current.citations,
                                    streaming = false,
                                )
                            }
                        }
                        "error" -> {
                            val msg = ev.optString("error")
                            if (msg.isNotBlank()) {
                                updateAssistant { it.copy(streaming = false, error = msg) }
                            }
                        }
                    }
                }
                if (currentEpoch() != epochAtStart) return@launch
                val convData = finalEnvelope.optJSONObject("data")
                if (convData != null) {
                    val cid = convData.optString("id")
                    if (cid.isNotBlank()) {
                        convToSession[cid] = sessionId
                        updateSession(sessionId) { it.copy(conversationId = cid) }
                    }
                    val serverMessages = convData.optJSONArray("messages").readingObjects()
                    if (serverMessages.isNotEmpty()) {
                        updateSession(sessionId) { it.copy(messages = jsonToUiMessages(serverMessages), streaming = false) }
                    } else {
                        updateAssistant { it.copy(streaming = false) }
                        updateSession(sessionId) { it.copy(streaming = false) }
                    }
                } else {
                    updateAssistant { it.copy(streaming = false) }
                    updateSession(sessionId) { it.copy(streaming = false) }
                }
                bumpHistoryRevision()
            } catch (cancelled: CancellationException) {
                if (currentEpoch() == epochAtStart) {
                    updateAssistant { cur ->
                        val content = if (cur.content.isBlank()) "（已停止生成）"
                        else if (cur.content.endsWith("（已停止生成）")) cur.content
                        else cur.content + "\n\n（已停止生成）"
                        cur.copy(content = content, streaming = false)
                    }
                    updateSession(sessionId) { it.copy(streaming = false) }
                    bumpHistoryRevision()
                }
                throw cancelled
            } catch (failure: Exception) {
                if (currentEpoch() == epochAtStart) {
                    val msg = failure.message.orEmpty().ifBlank { "AI 请求失败，请重试" }
                    updateAssistant { cur -> cur.copy(streaming = false, error = msg) }
                    updateSession(sessionId) { it.copy(streaming = false) }
                    bumpHistoryRevision()
                }
            } finally {
                jobs.remove(sessionId)
                if (currentEpoch() == epochAtStart) {
                    updateSession(sessionId) { it.copy(streaming = false) }
                }
            }
        }
        jobs[sessionId] = job
    }

    fun stopSlot(slotKey: String) {
        val sessionId = _state.value.slots[slotKey] ?: return
        jobs.remove(sessionId)?.cancel()
        updateSession(sessionId) { it.copy(streaming = false) }
    }

    fun onConversationDeleted(conversationId: String) {
        if (conversationId.isBlank()) return
        val sessionId = convToSession.remove(conversationId)
        if (sessionId != null) {
            jobs.remove(sessionId)?.cancel()
            val affectedSlots = _state.value.slots.filterValues { it == sessionId }.keys
            _state.update { snap ->
                val remaining = snap.sessions - sessionId
                val updatedSlots = snap.slots.toMutableMap()
                val updatedSessions = remaining.toMutableMap()
                for (slot in affectedSlots) {
                    val freshId = "local-${UUID.randomUUID().toString().substring(0, 8)}"
                    updatedSessions[freshId] = AiSessionState(sessionId = freshId, quoteConsumed = true)
                    updatedSlots[slot] = freshId
                }
                snap.copy(
                    sessions = updatedSessions,
                    slots = updatedSlots,
                    historyRevision = snap.historyRevision + 1,
                )
            }
        } else {
            bumpHistoryRevision()
        }
    }

    fun onAllConversationsCleared() {
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        convToSession.clear()
        _state.update { snap ->
            val updatedSlots = HashMap<String, String>()
            val updatedSessions = HashMap<String, AiSessionState>()
            for (slot in snap.slots.keys) {
                val freshId = "local-${UUID.randomUUID().toString().substring(0, 8)}"
                updatedSessions[freshId] = AiSessionState(sessionId = freshId, quoteConsumed = true)
                updatedSlots[slot] = freshId
            }
            snap.copy(
                sessions = updatedSessions,
                slots = updatedSlots,
                historyRevision = snap.historyRevision + 1,
            )
        }
    }

    fun resetForAccountSwitch() {
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        convToSession.clear()
        _state.value = AiSessionsSnapshot()
    }

    fun isConversationStreaming(conversationId: String): Boolean {
        val sid = convToSession[conversationId] ?: return false
        return _state.value.sessions[sid]?.streaming == true
    }

    private fun updateSession(sessionId: String, transform: (AiSessionState) -> AiSessionState) {
        _state.update { snap ->
            val cur = snap.sessions[sessionId] ?: return@update snap
            val next = transform(cur)
            if (next === cur) snap else snap.copy(sessions = snap.sessions + (sessionId to next))
        }
    }

    private fun bumpHistoryRevision() {
        _state.update { it.copy(historyRevision = it.historyRevision + 1) }
    }

    private fun pruneIdleSessions() {
        _state.update { snap ->
            if (snap.sessions.size <= 12) return@update snap
            val pinned = snap.slots.values.toSet()
            val removable = snap.sessions.values
                .filter { !it.streaming && it.sessionId !in pinned }
                .take(snap.sessions.size - 12)
                .map { it.sessionId }
                .toSet()
            if (removable.isEmpty()) return@update snap
            convToSession.entries.removeAll { it.value in removable }
            snap.copy(sessions = snap.sessions - removable)
        }
    }
}
