package cn.byr.bbs.byrclient

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs

private val DrawerSlideEasing = CubicBezierEasing(0.2f, 0.9f, 0.2f, 1f)

@Composable
internal fun FlowAIChatScreen(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val epoch by model.sessionEpoch.collectAsState()
    val quoteId = route.target.takeIf { it.startsWith("quote:") }?.removePrefix("quote:").orEmpty()
    val conversationId = route.id
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            AIChatPanel(
                model = model,
                epoch = epoch,
                open = open,
                initialConversationId = conversationId,
                initialQuoteId = quoteId,
                embedded = false,
            )
        }
    }
}

@Composable
internal fun AIChatPanel(
    model: ForumViewModel,
    epoch: Int,
    open: (Route) -> Unit,
    initialConversationId: String = "",
    initialQuoteId: String = "",
    embedded: Boolean = false,
    scrollableHeader: (@Composable (onOpenDrawer: () -> Unit, onNewChat: () -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val aiSettings by model.aiSettings.collectAsState()
    val density = LocalDensity.current
    val searchBottomNav = LocalSearchBottomNav.current

    LaunchedEffect(model, epoch) {
        model.refreshAISettings()
    }

    val configured = aiSettings.optBoolean("configured")
    val providers = remember(aiSettings) { aiSettings.optJSONArray("providers").readingObjects() }
    val activeProviderDefault = aiSettings.optString("activeProvider", "kimi").ifBlank { "kimi" }
    val searchDefaultOn = aiSettings.optJSONObject("search")?.optBoolean("enabled", true) ?: true

    var conversationId by rememberSaveable(epoch, initialConversationId, initialQuoteId) {
        mutableStateOf(initialConversationId)
    }
    var selectedProvider by rememberSaveable(epoch, initialConversationId, initialQuoteId) {
        mutableStateOf("")
    }
    var webSearchOverride by rememberSaveable(epoch, initialConversationId, initialQuoteId) {
        mutableStateOf<Boolean?>(null)
    }
    val webSearchOn = webSearchOverride ?: searchDefaultOn
    var inputText by rememberSaveable(epoch, initialConversationId, initialQuoteId) { mutableStateOf("") }
    var quoteConsumed by rememberSaveable(epoch, initialQuoteId) { mutableStateOf(false) }
    var pendingQuote by remember(epoch, initialQuoteId, quoteConsumed) {
        mutableStateOf(
            if (quoteConsumed || initialQuoteId.isBlank()) null
            else model.peekFloorQuote(initialQuoteId),
        )
    }
    val messages = remember(epoch, initialConversationId, initialQuoteId) { mutableStateListOf<AiUiMessage>() }
    var loadingHistory by remember(epoch, initialConversationId) { mutableStateOf(false) }
    var streamingJob by remember { mutableStateOf<Job?>(null) }
    var sendError by remember { mutableStateOf("") }

    // ChatGPT-style left slide-out history drawer state.
    val drawerWidthPx = with(density) { HistoryDrawerWidth.toPx() }
    val drawerProgress = remember(epoch) { mutableFloatStateOf(0f) }
    var drawerAnimJob by remember(epoch) { mutableStateOf<Job?>(null) }
    var drawerOpen by remember(epoch) { mutableStateOf(false) }
    var historyRevision by remember(epoch) { mutableIntStateOf(0) }
    var drawerSearch by remember(epoch) { mutableStateOf("") }
    var drawerItems by remember(epoch) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var drawerLoading by remember(epoch) { mutableStateOf(false) }
    var drawerError by remember(epoch) { mutableStateOf("") }
    var deletingHistory by remember(epoch) { mutableStateOf<JSONObject?>(null) }
    var confirmClearHistory by remember(epoch) { mutableStateOf(false) }

    fun animateDrawerTo(target: Float, durationMs: Int) {
        drawerAnimJob?.cancel()
        val from = drawerProgress.floatValue
        if (abs(from - target) < 0.005f) {
            drawerProgress.floatValue = target
            return
        }
        drawerAnimJob = scope.launch {
            animate(from, target, animationSpec = tween(durationMs, easing = DrawerSlideEasing)) { value, _ ->
                drawerProgress.floatValue = value
            }
        }
    }

    fun openDrawer() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        drawerOpen = true
        historyRevision++
        animateDrawerTo(1f, 180)
    }

    fun closeDrawer() {
        drawerOpen = false
        animateDrawerTo(0f, 160)
    }

    BackHandler(enabled = drawerOpen) {
        closeDrawer()
    }

    LaunchedEffect(epoch, drawerOpen, drawerSearch, historyRevision) {
        if (!drawerOpen) return@LaunchedEffect
        drawerLoading = true
        drawerError = ""
        try {
            val resp = model.call("ListAIConversations", flowArgs("keyword" to drawerSearch.trim()))
            drawerItems = resp.opt("data").flowObjects()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            drawerError = failure.message.orEmpty().ifBlank { "加载历史对话失败" }
        } finally {
            drawerLoading = false
        }
    }

    val effectiveProviderId = selectedProvider.ifBlank { activeProviderDefault }
    val effectiveProvider = providers.firstOrNull { it.optString("id") == effectiveProviderId }
        ?: providers.firstOrNull { it.optBoolean("hasKey") }
        ?: providers.firstOrNull()
    val effectiveProviderLabel = when (effectiveProvider?.optString("id")) {
        "kimi" -> "Kimi"
        "glm" -> "GLM"
        "deepseek" -> "DeepSeek"
        else -> "AI"
    }

    val listState = rememberLazyListState()
    var autoFollowBottom by remember(epoch, initialConversationId, initialQuoteId) { mutableStateOf(true) }
    var userTouchingList by remember { mutableStateOf(false) }
    val followScrollConnection = remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0.5f) {
                    autoFollowBottom = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput &&
                    (consumed.y < -0.5f || available.y < -0.5f) &&
                    !listState.canScrollForward
                ) {
                    autoFollowBottom = true
                }
                return Offset.Zero
            }
        }
    }

    fun startNewChat() {
        streamingJob?.cancel()
        streamingJob = null
        conversationId = ""
        messages.clear()
        quoteConsumed = true
        pendingQuote = null
        sendError = ""
        autoFollowBottom = true
        if (drawerOpen) closeDrawer()
    }

    fun selectConversation(id: String) {
        if (id.isBlank()) return
        streamingJob?.cancel()
        streamingJob = null
        quoteConsumed = true
        pendingQuote = null
        sendError = ""
        autoFollowBottom = true
        if (id != conversationId) {
            messages.clear()
            conversationId = id
        }
        closeDrawer()
    }

    LaunchedEffect(epoch, conversationId) {
        if (conversationId.isBlank() || messages.isNotEmpty() || streamingJob != null) return@LaunchedEffect
        loadingHistory = true
        sendError = ""
        try {
            val loaded = model.call("LoadAIConversation", flowArgs("conversationId" to conversationId))
                .optJSONObject("data")
            if (loaded != null) {
                conversationId = loaded.optString("id", conversationId)
                messages.clear()
                messages.addAll(jsonToUiMessages(loaded.optJSONArray("messages").readingObjects()))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            sendError = failure.message.orEmpty().ifBlank { "无法加载历史对话" }
        } finally {
            loadingHistory = false
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && autoFollowBottom && !listState.isScrollInProgress) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(messages.size)
            runCatching { listState.scrollToItem(lastIdx) }
        }
    }

    val lastStreamingLen = messages.lastOrNull()?.takeIf { it.streaming }?.content?.length ?: 0
    val lastStreamingTools = messages.lastOrNull()?.takeIf { it.streaming }?.tools?.size ?: 0
    LaunchedEffect(streamingJob != null, lastStreamingLen, lastStreamingTools) {
        if (streamingJob != null && autoFollowBottom && !userTouchingList && !listState.isScrollInProgress && listState.canScrollForward) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            runCatching { listState.scrollToItem(lastIdx) }
        }
    }

    fun sendQuestion(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isEmpty() || streamingJob != null) return
        if (!configured) {
            open(Route("aiSettings", "AI 模型与 API Key"))
            return
        }
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        sendError = ""
        autoFollowBottom = true
        val quoteSnapshot = pendingQuote
        if (quoteSnapshot != null) quoteConsumed = true
        pendingQuote = null
        inputText = ""

        val userMsgId = "u-${System.nanoTime()}"
        val assistantMsgId = "a-${System.nanoTime()}"
        messages.add(
            AiUiMessage(
                id = userMsgId,
                role = "user",
                content = question,
                quote = quoteSnapshot?.toJson(),
            ),
        )
        messages.add(
            AiUiMessage(
                id = assistantMsgId,
                role = "assistant",
                content = "",
                streaming = true,
            ),
        )

        fun updateAssistant(transform: (AiUiMessage) -> AiUiMessage) {
            val idx = messages.indexOfLast { it.id == assistantMsgId }
            if (idx >= 0) messages[idx] = transform(messages[idx])
        }

        val payload = JSONObject()
            .put("question", question)
            .put("generation", epoch)
            .put("webSearch", webSearchOn)
        if (conversationId.isNotBlank()) payload.put("conversationId", conversationId)
        if (selectedProvider.isNotBlank()) payload.put("provider", selectedProvider)
        if (quoteSnapshot != null) payload.put("quote", quoteSnapshot.toJson())

        val job = scope.launch {
            try {
                val finalEnvelope = model.streamCall("AskAI", payload) { ev ->
                    val cid = ev.optString("conversationId")
                    if (cid.isNotBlank()) conversationId = cid
                    when (ev.optString("type")) {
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
                val convData = finalEnvelope.optJSONObject("data")
                if (convData != null) {
                    val cid = convData.optString("id")
                    if (cid.isNotBlank()) conversationId = cid
                    val serverMessages = convData.optJSONArray("messages").readingObjects()
                    if (serverMessages.isNotEmpty()) {
                        messages.clear()
                        messages.addAll(jsonToUiMessages(serverMessages))
                    } else {
                        updateAssistant { it.copy(streaming = false) }
                    }
                } else {
                    updateAssistant { it.copy(streaming = false) }
                }
                historyRevision++
            } catch (cancelled: CancellationException) {
                updateAssistant { cur ->
                    val content = if (cur.content.isBlank()) "（已停止生成）"
                    else if (cur.content.endsWith("（已停止生成）")) cur.content
                    else cur.content + "\n\n（已停止生成）"
                    cur.copy(content = content, streaming = false)
                }
                historyRevision++
            } catch (failure: Exception) {
                val msg = failure.message.orEmpty().ifBlank { "AI 请求失败，请重试" }
                updateAssistant { cur -> cur.copy(streaming = false, error = msg) }
            } finally {
                streamingJob = null
            }
        }
        streamingJob = job
    }

    // Light, velocity-aware rightward swipe to reveal the history drawer effortlessly
    // while leaving leftward swipe free for HorizontalPager to reach Sections.
    val drawerOpenState = rememberUpdatedState(drawerOpen)
    val drawerGestureModifier = Modifier.pointerInput(embedded, drawerWidthPx) {
        val slop = (viewConfiguration.touchSlop * 0.72f).coerceAtLeast(8f)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val wasOpen = drawerOpenState.value
            if (!wasOpen && !embedded) return@awaitEachGesture
            var claimed = false
            var last = down.position
            var lastTime = down.uptimeMillis
            var velocityX = 0f
            var travelX = 0f
            var travelY = 0f
            var claimX = 0f
            var start = drawerProgress.floatValue
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.changes.size != 1) break
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    if (claimed) change.consume()
                    break
                }
                if (!claimed && change.isConsumed) break
                val delta = change.position - last
                val dt = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                if (abs(delta.x) > 0.1f) {
                    val instVx = delta.x / dt.toFloat() // px / ms
                    velocityX = if (velocityX == 0f) instVx else (velocityX * 0.45f + instVx * 0.55f)
                }
                last = change.position
                lastTime = change.uptimeMillis
                travelX += delta.x
                travelY += delta.y
                if (!claimed) {
                    if (abs(travelX) > slop || abs(travelY) > slop) {
                        val horizontal = abs(travelX) > abs(travelY) * 1.05f
                        val validDir = if (wasOpen) travelX < 0f else travelX > 0f
                        if (!horizontal || !validDir) break
                        claimed = true
                        drawerAnimJob?.cancel()
                        start = drawerProgress.floatValue
                        claimX = travelX
                    }
                }
                if (claimed) {
                    change.consume()
                    drawerProgress.floatValue = (start + (travelX - claimX) / drawerWidthPx).coerceIn(0f, 1f)
                }
            }
            if (claimed) {
                val openNow = if (wasOpen) {
                    drawerProgress.floatValue > 0.86f && velocityX >= -0.25f
                } else {
                    drawerProgress.floatValue > 0.12f || velocityX > 0.25f
                }
                if (openNow) openDrawer() else closeDrawer()
            }
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds().then(drawerGestureModifier).testTag("ai-chat-panel")) {
        Column(Modifier.fillMaxSize()) {
            if (loadingHistory) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (sendError.isNotBlank()) {
                ReadingFailure(sendError, "ai-error")
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(embedded, searchBottomNav) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                userTouchingList = true
                                if (embedded && searchBottomNav?.isVisible() == true) {
                                    searchBottomNav.hide()
                                }
                                try {
                                    do {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    } while (ev.changes.any { it.pressed })
                                } finally {
                                    userTouchingList = false
                                }
                            }
                        }
                        .nestedScroll(followScrollConnection)
                        .testTag("ai-messages"),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "ai-scroll-header") {
                        Column(Modifier.fillMaxWidth()) {
                            if (scrollableHeader != null) {
                                scrollableHeader(::openDrawer, ::startNewChat)
                            } else {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    TextButton(
                                        onClick = ::openDrawer,
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp).testTag("ai-history-entry"),
                                    ) {
                                        Icon(Icons.Default.Menu, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("历史对话")
                                    }
                                    TextButton(
                                        onClick = ::startNewChat,
                                        modifier = Modifier.defaultMinSize(minHeight = 44.dp).testTag("ai-new-chat"),
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("新对话")
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }

                    if (!configured && messages.isEmpty()) {
                        item(key = "ai-unconfigured") {
                            Box(Modifier.padding(horizontal = 12.dp)) {
                                AiUnconfiguredCard { open(Route("aiSettings", "AI 模型与 API Key")) }
                            }
                        }
                    } else if (messages.isEmpty()) {
                        item(key = "ai-welcome") {
                            Box(Modifier.padding(horizontal = 12.dp)) {
                                AiWelcomeCard(pendingQuote = pendingQuote) { prompt ->
                                    sendQuestion(prompt)
                                }
                            }
                        }
                    }

                    itemsIndexed(messages, key = { _, m -> m.id }) { index, msg ->
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            if (msg.role == "user") {
                                AiUserBubble(msg, open)
                            } else {
                                val prevQuote = messages.getOrNull(index - 1)
                                    ?.takeIf { it.role == "user" }
                                    ?.quote
                                val linkContext = remember(prevQuote, msg.citations) {
                                    buildAiLinkContext(prevQuote, msg.citations)
                                }
                                AiAssistantBubble(msg, linkContext, context, open)
                            }
                        }
                    }

                    item(key = "ai-bottom-anchor") {
                        Spacer(Modifier.height(1.dp))
                    }
                }

                if (!autoFollowBottom && listState.canScrollForward && messages.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 10.dp)
                            .testTag("ai-scroll-bottom")
                            .clickable {
                                autoFollowBottom = true
                                scope.launch {
                                    val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                    runCatching { listState.animateScrollToItem(lastIdx) }
                                }
                            },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("回到底部", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            AgentComposerCard(
                embedded = embedded,
                configured = configured,
                streaming = streamingJob != null,
                inputText = inputText,
                onInputChange = { inputText = it },
                pendingQuote = pendingQuote,
                onClearQuote = {
                    quoteConsumed = true
                    pendingQuote = null
                },
                providers = providers,
                effectiveProviderId = effectiveProviderId,
                effectiveProviderLabel = effectiveProviderLabel,
                onSelectProvider = { selectedProvider = it },
                webSearchOn = webSearchOn,
                onToggleWebSearch = { webSearchOverride = !webSearchOn },
                onSend = { sendQuestion(inputText) },
                onStop = {
                    streamingJob?.cancel()
                    streamingJob = null
                },
                open = open,
            )
        }

        val progress = drawerProgress.floatValue
        if (progress > 0.005f || drawerOpen) {
            AgentHistoryDrawerOverlay(
                progress = progress,
                drawerWidthPx = drawerWidthPx,
                drawerSearch = drawerSearch,
                onSearchChange = { drawerSearch = it },
                drawerLoading = drawerLoading,
                drawerError = drawerError,
                drawerItems = drawerItems,
                activeConversationId = conversationId,
                onNewChat = ::startNewChat,
                onClose = ::closeDrawer,
                onSelectConversation = ::selectConversation,
                onDeleteItem = { deletingHistory = it },
                onRequestClearAll = { confirmClearHistory = true },
                open = open,
            )
        }
    }

    deletingHistory?.let { entry ->
        val id = entry.optString("id")
        val title = entry.optString("title").ifBlank { "此对话" }
        FlowConfirm("删除历史对话", "删除「$title」？", { deletingHistory = null }) {
            scope.launch {
                runCatching {
                    model.call("DeleteAIConversation", flowArgs("conversationId" to id))
                    if (conversationId == id) {
                        conversationId = ""
                        messages.clear()
                    }
                    historyRevision++
                }
            }
        }
    }

    if (confirmClearHistory) {
        FlowConfirm("清空 AI 历史对话", "清空当前账号的所有 AI 历史对话？已保存的 API Key 不受影响。", { confirmClearHistory = false }) {
            scope.launch {
                runCatching {
                    model.call("ClearAIConversations", flowArgs("generation" to epoch))
                    conversationId = ""
                    messages.clear()
                    historyRevision++
                }
            }
        }
    }
}
