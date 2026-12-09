package cn.byr.bbs.byrclient

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Velocity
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
                toolbarRoute = route,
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
    toolbarRoute: Route? = null,
    scrollableHeader: (@Composable (onOpenDrawer: () -> Unit, onNewChat: () -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val aiSettings by model.aiSettings.collectAsState()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val searchBottomNav = LocalSearchBottomNav.current
    val setPagerScrollLock = LocalRootPagerScrollLock.current

    LaunchedEffect(model, epoch) {
        model.refreshAISettings()
    }

    val configured = aiSettings.optBoolean("configured")
    val providers = remember(aiSettings) { aiSettings.optJSONArray("providers").readingObjects() }
    val activeProviderDefault = aiSettings.optString("activeProvider", "kimi").ifBlank { "kimi" }
    val searchDefaultOn = aiSettings.optJSONObject("search")?.optBoolean("enabled", true) ?: true

    val slotKey = remember(epoch, embedded, initialConversationId, initialQuoteId) {
        if (embedded) "root" else "detail:$initialConversationId:$initialQuoteId"
    }
    val aiSnapshot by model.aiSessions.state.collectAsState()
    LaunchedEffect(epoch, slotKey, initialConversationId, initialQuoteId) {
        val quote = initialQuoteId.takeIf(String::isNotBlank)?.let { model.peekFloorQuote(it) }
        model.aiSessions.ensureSlot(slotKey, initialConversationId, quote)
    }
    val session = aiSnapshot.forSlot(slotKey)
    val conversationId = session?.conversationId ?: initialConversationId
    val messages = session?.messages.orEmpty()
    val streaming = session?.streaming == true
    val loadingHistory = session?.loadingHistory == true
    val sendError = session?.error.orEmpty()
    val inputText = session?.inputText.orEmpty()
    val pendingQuote = if (session != null) {
        session.pendingQuote
    } else {
        initialQuoteId.takeIf(String::isNotBlank)?.let { model.peekFloorQuote(it) }
    }
    val webSearchOn = session?.webSearchOverride ?: searchDefaultOn

    // WeChat-style top-down "second-floor" history & memory curtain state.
    var viewportHeightPx by remember { mutableFloatStateOf(1f) }
    val drawerProgress = remember(epoch) { mutableFloatStateOf(0f) }
    var drawerAnimJob by remember(epoch) { mutableStateOf<Job?>(null) }
    var drawerOpen by remember(epoch) { mutableStateOf(false) }
    var localHistoryRevision by remember(epoch) { mutableIntStateOf(0) }
    val historyRevision = localHistoryRevision + aiSnapshot.historyRevision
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

    fun openDrawer(initialProgress: Float? = null) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (initialProgress != null) {
            drawerAnimJob?.cancel()
            drawerProgress.floatValue = initialProgress.coerceIn(0f, 1f)
        }
        drawerOpen = true
        localHistoryRevision++
        animateDrawerTo(1f, 240)
    }

    fun closeDrawer() {
        drawerOpen = false
        animateDrawerTo(0f, 200)
    }

    BackHandler(enabled = drawerOpen) {
        closeDrawer()
    }

    DisposableEffect(drawerOpen, setPagerScrollLock) {
        setPagerScrollLock?.invoke(drawerOpen)
        onDispose { setPagerScrollLock?.invoke(false) }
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

    val effectiveProvider = providers.firstOrNull { it.optString("id") == activeProviderDefault && it.optBoolean("hasKey") }
        ?: providers.firstOrNull { it.optBoolean("hasKey") }
        ?: providers.firstOrNull { it.optString("id") == activeProviderDefault }
        ?: providers.firstOrNull()
    val effectiveProviderId = effectiveProvider?.optString("id").orEmpty().ifBlank { activeProviderDefault }
    val effectiveProviderLabel = when (effectiveProvider?.optString("id")) {
        "kimi" -> "Kimi"
        "glm" -> "GLM"
        "deepseek" -> "DeepSeek"
        else -> "AI"
    }

    val listState = rememberLazyListState()
    var autoFollowBottom by remember(epoch, initialConversationId, initialQuoteId) { mutableStateOf(true) }
    var userTouchingList by remember { mutableStateOf(false) }
    val pullThresholdPx = with(density) { 74.dp.toPx() }
    val maxPullPx = with(density) { 136.dp.toPx() }
    var pullDownPx by remember(epoch) { mutableFloatStateOf(0f) }
    var pullSnapJob by remember(epoch) { mutableStateOf<Job?>(null) }
    var pullHapticFired by remember(epoch) { mutableStateOf(false) }
    val drawerOpenState = rememberUpdatedState(drawerOpen)

    fun settlePullDown() {
        val currentPull = pullDownPx
        if (currentPull <= 0f) return
        pullHapticFired = false
        if (currentPull >= pullThresholdPx) {
            pullSnapJob?.cancel()
            val startFraction = (currentPull / viewportHeightPx.coerceAtLeast(1f)).coerceIn(0.14f, 0.35f)
            pullDownPx = 0f
            openDrawer(initialProgress = startFraction)
        } else {
            pullSnapJob?.cancel()
            pullSnapJob = scope.launch {
                animate(currentPull, 0f, animationSpec = tween(180, easing = DrawerSlideEasing)) { value, _ ->
                    pullDownPx = value
                }
            }
        }
    }

    LaunchedEffect(userTouchingList) {
        if (!userTouchingList && pullDownPx > 0f) {
            settlePullDown()
        }
    }
    val followScrollConnection = remember(listState, pullThresholdPx, maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0.5f) {
                    autoFollowBottom = false
                }
                if (source == NestedScrollSource.UserInput && pullDownPx > 0f && available.y < 0f) {
                    pullSnapJob?.cancel()
                    val maxConsume = -pullDownPx / 0.52f
                    val consumeY = available.y.coerceAtLeast(maxConsume)
                    val next = (pullDownPx + consumeY * 0.52f).coerceAtLeast(0f)
                    if (next < pullThresholdPx) pullHapticFired = false
                    pullDownPx = next
                    return Offset(0f, consumeY)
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
                if (source == NestedScrollSource.UserInput &&
                    !drawerOpenState.value &&
                    available.y > 0.5f &&
                    !listState.canScrollBackward
                ) {
                    pullSnapJob?.cancel()
                    val next = (pullDownPx + available.y * 0.52f).coerceAtMost(maxPullPx)
                    if (next >= pullThresholdPx && !pullHapticFired) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        pullHapticFired = true
                    } else if (next < pullThresholdPx) {
                        pullHapticFired = false
                    }
                    pullDownPx = next
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullDownPx > 0f) {
                    settlePullDown()
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    fun startNewChat() {
        model.aiSessions.startNewChat(slotKey)
        autoFollowBottom = true
        if (drawerOpen) closeDrawer()
    }

    // Pin 历史对话 and 新对话 in the top app bar so they remain one tap away
    // even in long conversations, while horizontal swipes belong purely to the
    // root tab pager.
    if (toolbarRoute != null) {
        ReadingToolbarExtra(toolbarRoute) {
            IconButton(
                onClick = { if (drawerOpen) closeDrawer() else openDrawer() },
                modifier = Modifier.size(44.dp).testTag("ai-history-entry"),
            ) {
                Icon(Icons.Default.Menu, contentDescription = "历史对话", modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = ::startNewChat,
                modifier = Modifier.size(44.dp).testTag("ai-new-chat"),
            ) {
                Icon(Icons.Default.Add, contentDescription = "新对话", modifier = Modifier.size(20.dp))
            }
        }
    }

    fun selectConversation(id: String) {
        if (id.isBlank()) return
        model.aiSessions.selectConversation(slotKey, id)
        autoFollowBottom = true
        closeDrawer()
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && autoFollowBottom && !listState.isScrollInProgress) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(messages.size)
            runCatching { listState.scrollToItem(lastIdx) }
        }
    }

    val lastStreamingLen = messages.lastOrNull()?.takeIf { it.streaming }?.content?.length ?: 0
    val lastStreamingTools = messages.lastOrNull()?.takeIf { it.streaming }?.tools?.size ?: 0
    LaunchedEffect(streaming, lastStreamingLen, lastStreamingTools) {
        if (streaming && autoFollowBottom && !userTouchingList && !listState.isScrollInProgress && listState.canScrollForward) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            runCatching { listState.scrollToItem(lastIdx) }
        }
    }

    fun sendQuestion(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isEmpty() || streaming) return
        if (!configured) {
            open(Route("aiSettings", "AI 模型与 API Key"))
            return
        }
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        autoFollowBottom = true
        model.aiSessions.ensureSlot(slotKey, initialConversationId, pendingQuote)
        model.aiSessions.sendQuestion(
            slotKey = slotKey,
            rawQuestion = question,
            providerId = effectiveProviderId,
            webSearchOn = webSearchOn,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .testTag("ai-chat-panel"),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            if (loadingHistory) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (sendError.isNotBlank()) {
                ReadingFailure(sendError, "ai-error")
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Keep LazyColumn stationary at (0, 0) and push its items down via
                // contentPadding.top instead of translating an ancestor of the
                // scroll container; otherwise local pointer coordinates shift on
                // every frame and create a +/- oscillation feedback loop.
                val pullDownDp = with(density) { pullDownPx.toDp() }
                if (pullDownPx > 1f && !drawerOpen) {
                    val fraction = (pullDownPx / pullThresholdPx).coerceIn(0f, 1f)
                    val ready = pullDownPx >= pullThresholdPx
                    val dotColor = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    val topTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f * fraction)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(pullDownDp)
                            .background(Brush.verticalGradient(listOf(topTint, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f * fraction))))
                            .testTag("ai-pull-history-hint"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.graphicsLayer { alpha = (fraction * 1.35f).coerceIn(0f, 1f) },
                        ) {
                            Canvas(Modifier.width(52.dp).height(14.dp)) {
                                val cy = size.height / 2f
                                val cx = size.width / 2f
                                val centerRadius = (2.4.dp + 1.8.dp * fraction).toPx()
                                val sideProgress = ((fraction - 0.22f) / 0.78f).coerceIn(0f, 1f)
                                val sideOffset = 14.dp.toPx() * sideProgress
                                val sideRadius = (2.8.dp * sideProgress).toPx()
                                drawCircle(color = dotColor, radius = centerRadius, center = Offset(cx, cy))
                                if (sideRadius > 0.5f) {
                                    drawCircle(color = dotColor, radius = sideRadius, center = Offset(cx - sideOffset, cy))
                                    drawCircle(color = dotColor, radius = sideRadius, center = Offset(cx + sideOffset, cy))
                                }
                            }
                            if (pullDownPx > with(density) { 28.dp.toPx() }) {
                                Text(
                                    if (ready) "松手进入历史与记忆" else "继续下拉查看历史与记忆",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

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
                    contentPadding = PaddingValues(top = pullDownDp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (scrollableHeader != null || toolbarRoute == null) {
                        item(key = "ai-scroll-header") {
                            Column(Modifier.fillMaxWidth()) {
                                if (scrollableHeader != null) {
                                    scrollableHeader({ openDrawer() }, ::startNewChat)
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        TextButton(
                                            onClick = { openDrawer() },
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
                streaming = streaming,
                inputText = inputText,
                onInputChange = {
                    model.aiSessions.ensureSlot(slotKey, initialConversationId, pendingQuote)
                    model.aiSessions.updateInput(slotKey, it)
                },
                pendingQuote = pendingQuote,
                onClearQuote = {
                    model.aiSessions.ensureSlot(slotKey, initialConversationId, pendingQuote)
                    model.aiSessions.clearPendingQuote(slotKey)
                },
                providers = providers,
                effectiveProviderId = effectiveProviderId,
                effectiveProviderLabel = effectiveProviderLabel,
                onSelectProvider = { model.selectAIProvider(it) },
                webSearchOn = webSearchOn,
                onToggleWebSearch = {
                    model.aiSessions.ensureSlot(slotKey, initialConversationId, pendingQuote)
                    model.aiSessions.setWebSearchOverride(slotKey, !webSearchOn)
                },
                onSend = { sendQuestion(inputText) },
                onStop = { model.aiSessions.stopSlot(slotKey) },
                open = open,
            )
        }

        val progress = drawerProgress.floatValue
        if (progress > 0.005f || drawerOpen) {
            AgentHistoryDrawerOverlay(
                progress = progress,
                viewportHeightPx = viewportHeightPx,
                drawerSearch = drawerSearch,
                onSearchChange = { drawerSearch = it },
                drawerLoading = drawerLoading,
                drawerError = drawerError,
                drawerItems = drawerItems,
                activeConversationId = conversationId,
                streamingConversationIds = aiSnapshot.sessions.values
                    .filter { it.streaming && it.conversationId.isNotBlank() }
                    .map { it.conversationId }
                    .toSet(),
                onNewChat = ::startNewChat,
                onClose = ::closeDrawer,
                onDragUpDelta = { deltaY ->
                    drawerAnimJob?.cancel()
                    val h = viewportHeightPx.coerceAtLeast(1f)
                    drawerProgress.floatValue = (drawerProgress.floatValue + deltaY / h).coerceIn(0f, 1f)
                },
                onDragUpRelease = { velocityY ->
                    if (drawerProgress.floatValue < 0.86f || velocityY < -420f) {
                        closeDrawer()
                    } else {
                        animateDrawerTo(1f, 160)
                    }
                },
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
                    model.aiSessions.onConversationDeleted(id)
                    model.call("DeleteAIConversation", flowArgs("conversationId" to id))
                    localHistoryRevision++
                }
            }
        }
    }

    if (confirmClearHistory) {
        FlowConfirm("清空 AI 历史对话", "清空当前账号的所有 AI 历史对话？已保存的 API Key 不受影响。", { confirmClearHistory = false }) {
            scope.launch {
                runCatching {
                    model.aiSessions.onAllConversationsCleared()
                    model.call("ClearAIConversations", flowArgs("generation" to epoch))
                    localHistoryRevision++
                }
            }
        }
    }
}
