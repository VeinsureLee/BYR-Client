package cn.byr.bbs.byrclient

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

/** Clean custom vector robot icon used for left-swipe actions and AI empty states. */
@Composable
internal fun AiRobotIcon(
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.085f).coerceAtLeast(1.8f)

        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.14f),
            end = Offset(w * 0.50f, h * 0.28f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = tint,
            radius = w * 0.065f,
            center = Offset(w * 0.50f, h * 0.12f),
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.10f, h * 0.50f),
            end = Offset(w * 0.17f, h * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.83f, h * 0.50f),
            end = Offset(w * 0.90f, h * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.17f, h * 0.28f),
            size = Size(w * 0.66f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = stroke),
        )
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.38f, h * 0.52f))
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.62f, h * 0.52f))
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.70f),
            end = Offset(w * 0.62f, h * 0.70f),
            strokeWidth = stroke * 0.9f,
            cap = StrokeCap.Round,
        )
    }
}

private val SwipeAskAiRevealWidth = 84.dp

/**
 * Shared left-swipe reveal container used by both thread floors and other users'
 * profile headers. Dragging left from the body reveals a theme-colored AI robot
 * action tile on the right while keeping the leftmost and rightmost
 * [DetailEdgeSwipeBand] (~36dp) free for detail edge-swipe-back.
 */
@Composable
internal fun SwipeToAskAiBox(
    itemKey: String,
    enabled: Boolean,
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    askTag: String,
    onAskAi: () -> Unit,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
    horizontalEdgeInset: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val density = LocalDensity.current
    val revealPx = with(density) { SwipeAskAiRevealWidth.toPx() }
    val edgePx = with(density) { (DetailEdgeSwipeBand - horizontalEdgeInset).coerceAtLeast(0.dp).toPx() }
    // Synchronous float state read only in draw/graphicsLayer -> zero recomposition and zero
    // coroutine-scheduling lag while dragging.
    val dragOffset = remember(itemKey) { mutableFloatStateOf(if (isOpen) -revealPx else 0f) }
    var settleJob by remember(itemKey) { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val currentOpen = rememberUpdatedState(isOpen)
    val currentOnOpenChange = rememberUpdatedState(onOpenChange)
    val extendedColors = LocalForumColors.current

    fun animateOffsetTo(target: Float, durationMs: Int = 180) {
        settleJob?.cancel()
        val from = dragOffset.floatValue
        if (abs(from - target) < 0.5f) {
            dragOffset.floatValue = target
            return
        }
        settleJob = scope.launch {
            animate(
                initialValue = from,
                targetValue = target,
                animationSpec = tween(durationMs, easing = FastOutSlowInEasing),
            ) { value, _ ->
                dragOffset.floatValue = value
            }
        }
    }

    LaunchedEffect(isOpen, revealPx) {
        val target = if (isOpen) -revealPx else 0f
        if (abs(dragOffset.floatValue - target) >= 0.5f) {
            animateOffsetTo(target)
        }
    }

    // pointerInput sits on the STATIONARY outer Box rather than the translated child,
    // preventing the graphicsLayer translationX coordinate feedback loop that caused jitter.
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .clipToBounds()
            .pointerInput(itemKey, revealPx, edgePx) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val wasOpen = currentOpen.value
                    if (!wasOpen && (down.position.x >= size.width - edgePx || down.position.x <= edgePx)) {
                        return@awaitEachGesture
                    }
                    val pressedOnAction = wasOpen && down.position.x >= size.width - revealPx
                    var claimed = false
                    var last = down.position
                    var travelX = 0f
                    var travelY = 0f
                    var claimX = 0f
                    var startOffset = dragOffset.floatValue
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
                        last = change.position
                        travelX += delta.x
                        travelY += delta.y
                        if (!claimed) {
                            if (abs(travelX) > slop || abs(travelY) > slop) {
                                val horizontal = abs(travelX) > abs(travelY) * 1.25f
                                val validDirection = if (wasOpen) travelX != 0f else travelX < 0f
                                if (!horizontal || !validDirection) break
                                claimed = true
                                settleJob?.cancel()
                                startOffset = dragOffset.floatValue
                                claimX = travelX
                            }
                        }
                        if (claimed) {
                            change.consume()
                            dragOffset.floatValue = (startOffset + (travelX - claimX)).coerceIn(-revealPx, 0f)
                        }
                    }
                    if (claimed) {
                        val cur = dragOffset.floatValue
                        val shouldOpen = if (wasOpen) {
                            cur <= -revealPx * 0.65f
                        } else {
                            cur <= -revealPx * 0.38f
                        }
                        currentOnOpenChange.value(shouldOpen)
                        animateOffsetTo(if (shouldOpen) -revealPx else 0f)
                    } else if (wasOpen && !pressedOnAction && abs(travelX) <= slop && abs(travelY) <= slop) {
                        currentOnOpenChange.value(false)
                        animateOffsetTo(0f, 160)
                    }
                }
            },
    ) {
        Box(
            Modifier.matchParentSize(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Column(
                modifier = Modifier
                    .width(SwipeAskAiRevealWidth)
                    .fillMaxHeight()
                    .background(extendedColors.aiActionContainer)
                    .semantics {
                        role = Role.Button
                        contentDescription = "问 AI"
                    }
                    .testTag(askTag)
                    .clickable(enabled = isOpen, onClick = onAskAi)
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                AiRobotIcon(tint = extendedColors.onAiActionContainer, size = 26.dp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "问 AI",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = extendedColors.onAiActionContainer,
                    maxLines = 1,
                )
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = dragOffset.floatValue },
        ) {
            content()
        }
    }
}

internal fun openExternalBrowser(context: Context, rawUrl: String) {
    val target = rawUrl.trim()
    if (!target.startsWith("http://") && !target.startsWith("https://")) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "未找到可用的浏览器应用", Toast.LENGTH_SHORT).show()
    }
}

private data class AiUiTool(
    val name: String,
    val label: String,
    val summary: String = "",
    val running: Boolean = false,
    val failed: Boolean = false,
)

private data class AiUiMessage(
    val id: String,
    val role: String,
    val content: String,
    val quote: JSONObject? = null,
    val citations: List<JSONObject> = emptyList(),
    val tools: List<AiUiTool> = emptyList(),
    val streaming: Boolean = false,
    val error: String = "",
)

private fun jsonToUiMessages(messages: List<JSONObject>): List<AiUiMessage> =
    messages.mapIndexed { idx, obj ->
        val tools = obj.optJSONArray("tools").readingObjects().map { t ->
            AiUiTool(
                name = t.optString("name"),
                label = t.optString("label"),
                summary = t.optString("summary"),
                running = false,
                failed = t.optBoolean("failed"),
            )
        }
        AiUiMessage(
            id = obj.optString("id").ifBlank { "m-$idx" },
            role = obj.optString("role", "assistant"),
            content = obj.optString("content"),
            quote = obj.optJSONObject("quote"),
            citations = obj.optJSONArray("citations").readingObjects(),
            tools = tools,
            streaming = false,
            error = obj.optString("error"),
        )
    }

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

private val HistoryDrawerWidth = 290.dp

@OptIn(ExperimentalLayoutApi::class)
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
    var providerMenuOpen by remember { mutableStateOf(false) }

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
            animate(from, target, animationSpec = tween(durationMs, easing = FastOutSlowInEasing)) { value, _ ->
                drawerProgress.floatValue = value
            }
        }
    }

    fun openDrawer() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        drawerOpen = true
        historyRevision++
        animateDrawerTo(1f, 200)
    }

    fun closeDrawer() {
        drawerOpen = false
        animateDrawerTo(0f, 180)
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
    // Auto-follow bottom during generation ONLY while the user is neither touching
    // the list nor scrolled up away from the bottom.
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

    val drawerOpenState = rememberUpdatedState(drawerOpen)
    val drawerGestureModifier = Modifier.pointerInput(embedded, drawerWidthPx) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val wasOpen = drawerOpenState.value
            // When closed on a pushed detail screen, leave edges for detail back swipe;
            // on the root Search tab (embedded == true), Tab 0 has no left neighbour so
            // pulling left-to-right opens the ChatGPT history sidebar while right-to-left
            // still bubbles up to HorizontalPager to reach Sections!
            if (!wasOpen && !embedded) return@awaitEachGesture
            var claimed = false
            var last = down.position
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
                last = change.position
                travelX += delta.x
                travelY += delta.y
                if (!claimed) {
                    if (abs(travelX) > slop || abs(travelY) > slop) {
                        val horizontal = abs(travelX) > abs(travelY) * 1.25f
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
                val openNow = if (wasOpen) drawerProgress.floatValue > 0.65f else drawerProgress.floatValue > 0.28f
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

            // Everything above the composer (mode chips, history/new actions, welcome, messages)
            // lives inside one LazyColumn so headers scroll away smoothly with the conversation.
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

            // DeepSeek-style bottom composer: quote preview + short single-line placeholder
            // input + model picker & web search pills directly underneath next to Send.
            // On the root Search tab, dragging UP on this composer card summons the hidden
            // bottom navigation bar (and dragging down tucks it away again).
            val composerNavGesture = if (embedded && searchBottomNav != null) {
                Modifier.pointerInput(searchBottomNav) {
                    val slop = viewConfiguration.touchSlop
                    val triggerPx = with(density) { 26.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var travelX = 0f
                        var travelY = 0f
                        var last = down.position
                        var claimed = false
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Main)
                            if (ev.changes.size != 1) break
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                if (claimed) ch.consume()
                                break
                            }
                            travelX += ch.position.x - last.x
                            travelY += ch.position.y - last.y
                            last = ch.position
                            if (!claimed && abs(travelY) > slop && abs(travelY) > abs(travelX) * 1.25f) {
                                if (travelY < -triggerPx) {
                                    ch.consume()
                                    claimed = true
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    searchBottomNav.reveal()
                                } else if (travelY > triggerPx && searchBottomNav.isVisible()) {
                                    ch.consume()
                                    claimed = true
                                    searchBottomNav.hide()
                                }
                            } else if (claimed) {
                                ch.consume()
                            }
                        }
                    }
                }
            } else Modifier
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().then(composerNavGesture).testTag("ai-composer-card"),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (embedded && searchBottomNav != null) {
                        Box(
                            Modifier.fillMaxWidth().padding(top = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .width(30.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                        }
                    }
                    Surface(
                        color = LocalForumColors.current.subtleSurface,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val activeQuote = pendingQuote
                            if (activeQuote != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth().testTag("ai-pending-quote"),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            val header = if (activeQuote.kind == "user") {
                                                val uid = activeQuote.userId.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty()
                                                "引用用户：${activeQuote.author.ifBlank { activeQuote.userId }}$uid"
                                            } else {
                                                "引用 #${activeQuote.position} ${activeQuote.author.ifBlank { "匿名" }} · ${activeQuote.threadTitle}"
                                            }
                                            Text(
                                                header,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                activeQuote.content.replace("\n", " "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                quoteConsumed = true
                                                pendingQuote = null
                                            },
                                            modifier = Modifier.size(36.dp).testTag("ai-clear-quote"),
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "取消引用", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }

                            val shortPlaceholder = when {
                                !configured -> "请先配置 API Key"
                                activeQuote != null -> "针对引用内容提问…"
                                else -> "向 AI 提问…"
                            }
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (inputText.isEmpty()) {
                                    Text(
                                        shortPlaceholder,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    enabled = streamingJob == null,
                                    maxLines = 4,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).testTag("ai-input"),
                                )
                            }

                            // DeepSeek-style action strip inside composer: Model selector + Web Search + Send
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (configured) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.errorContainer,
                                        border = BorderStroke(
                                            1.dp,
                                            if (configured) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.error,
                                        ),
                                        modifier = Modifier.heightIn(min = 34.dp)
                                            .testTag("ai-provider-chip")
                                            .clickable { providerMenuOpen = true },
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                if (configured) effectiveProviderLabel else "配置 Key",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = if (configured) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onErrorContainer,
                                                maxLines = 1,
                                            )
                                            Icon(
                                                Icons.Default.KeyboardArrowDown,
                                                contentDescription = "选择模型",
                                                modifier = Modifier.size(16.dp),
                                                tint = if (configured) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                        }
                                    }
                                    DropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
                                        providers.forEach { item ->
                                            val id = item.optString("id")
                                            val hasKey = item.optBoolean("hasKey")
                                            val name = item.optString("name")
                                            val m = item.optString("model")
                                            DropdownMenuItem(
                                                text = {
                                                    Text(if (hasKey) "$name · $m" else "$name（未配置）")
                                                },
                                                leadingIcon = if (id == effectiveProviderId && hasKey) ({
                                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                }) else null,
                                                enabled = hasKey,
                                                onClick = {
                                                    providerMenuOpen = false
                                                    selectedProvider = id
                                                },
                                            )
                                        }
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("API Key 与模型设置") },
                                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                providerMenuOpen = false
                                                open(Route("aiSettings", "AI 模型与 API Key"))
                                            },
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (webSearchOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (webSearchOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier.heightIn(min = 34.dp)
                                        .testTag("ai-web-toggle")
                                        .clickable { webSearchOverride = !webSearchOn },
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = if (webSearchOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            "联网搜索",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (webSearchOn) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (webSearchOn) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                if (streamingJob != null) {
                                    FilledIconButton(
                                        onClick = {
                                            streamingJob?.cancel()
                                            streamingJob = null
                                        },
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        ),
                                        modifier = Modifier.size(38.dp).testTag("ai-stop"),
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "停止生成", modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    FilledIconButton(
                                        onClick = { sendQuestion(inputText) },
                                        enabled = inputText.isNotBlank(),
                                        modifier = Modifier.size(38.dp).testTag("ai-send"),
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ChatGPT-style slide-out History Drawer overlay
        val progress = drawerProgress.floatValue
        if (progress > 0.005f || drawerOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f * progress))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = ::closeDrawer,
                    ),
            )
            Row(
                Modifier
                    .fillMaxHeight()
                    .width(HistoryDrawerWidth)
                    .graphicsLayer { translationX = -drawerWidthPx * (1f - progress) }
                    .testTag("ai-history-drawer"),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = ::startNewChat,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("ai-drawer-new"),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("新对话")
                            }
                            IconButton(
                                onClick = ::closeDrawer,
                                modifier = Modifier.size(44.dp).testTag("ai-drawer-close"),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "关闭侧边栏")
                            }
                        }

                        OutlinedTextField(
                            value = drawerSearch,
                            onValueChange = { drawerSearch = it },
                            placeholder = { Text("搜索历史对话…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = if (drawerSearch.isNotEmpty()) ({
                                IconButton(onClick = { drawerSearch = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                                }
                            }) else null,
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().testTag("ai-drawer-search"),
                        )

                        if (drawerLoading) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (drawerError.isNotBlank()) {
                            Text(drawerError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }

                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!drawerLoading && drawerItems.isEmpty()) {
                                item(key = "drawer-empty") {
                                    Text(
                                        if (drawerSearch.isBlank()) "暂无历史对话" else "没有匹配的对话",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                                    )
                                }
                            }
                            items(drawerItems, key = { it.optString("id") }) { entry ->
                                val id = entry.optString("id")
                                val title = entry.optString("title").ifBlank { "未命名对话" }
                                val updatedAt = entry.optLong("updatedAt")
                                val active = id == conversationId && id.isNotBlank()
                                val timeText = if (updatedAt > 0L) {
                                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updatedAt))
                                } else ""
                                Surface(
                                    color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                        .testTag("ai-drawer-item-$id")
                                        .clickable { selectConversation(id) },
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (timeText.isNotBlank()) {
                                                Text(
                                                    timeText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { deletingHistory = entry },
                                            modifier = Modifier.size(36.dp).testTag("ai-drawer-delete-$id"),
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "删除",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = {
                                    closeDrawer()
                                    open(Route("aiSettings", "AI 模型与 API Key"))
                                },
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("模型设置", style = MaterialTheme.typography.labelMedium)
                            }
                            if (drawerItems.isNotEmpty()) {
                                TextButton(onClick = { confirmClearHistory = true }) {
                                    Text("清空", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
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

@Composable
private fun AiUnconfiguredCard(onConfigure: () -> Unit) {
    val extendedColors = LocalForumColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        Column(
            Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(extendedColors.aiActionContainer),
                contentAlignment = Alignment.Center,
            ) {
                AiRobotIcon(tint = extendedColors.onAiActionContainer, size = 28.dp)
            }
            Text("AI 问答尚未配置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "在设置中填写 Kimi、GLM 或 DeepSeek 的 API Key 后，即可查询论坛实时流量、检索帖子/收藏/阅读历史、引用楼层或用户提问及联网搜索。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onConfigure,
                modifier = Modifier.heightIn(min = 48.dp).testTag("ai-go-settings"),
            ) {
                Text("前往配置 API Key")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiWelcomeCard(pendingQuote: FloorQuotePayload?, onPickPrompt: (String) -> Unit) {
    val extendedColors = LocalForumColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(extendedColors.aiActionContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AiRobotIcon(tint = extendedColors.onAiActionContainer, size = 20.dp)
                }
                Column {
                    Text("北邮人 AI 助手", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            pendingQuote?.kind == "user" -> "已引用该用户资料，可直接提问或查其发帖"
                            pendingQuote != null -> "已引用帖子楼层，可直接提问或结合整帖分析"
                            else -> "向右滑动呼出历史对话侧边栏"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val prompts = when {
                pendingQuote?.kind == "user" -> listOf(
                    "介绍一下这位用户的论坛画像",
                    "帮我搜一下他最近发过什么帖子",
                    "分析他的活跃度与等级信息",
                )
                pendingQuote != null -> listOf(
                    "总结一下这层楼的核心观点",
                    "结合这个帖子的其他楼层分析一下",
                    "解释一下里面提到的术语或背景",
                )
                else -> listOf(
                    "今天论坛有什么热门话题？",
                    "目前哪些版面实时流量最高？",
                    "帮我搜一下最近的实习信息",
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                prompts.forEach { text ->
                    OutlinedButton(
                        onClick = { onPickPrompt(text) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text(text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun AiUserBubble(msg: AiUiMessage, open: (Route) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp),
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val quote = msg.quote
                if (quote != null) {
                    val isUserQuote = quote.optString("kind") == "user"
                    val userId = quote.optString("userId")
                    val board = quote.optString("board")
                    val threadId = quote.optString("threadId")
                    val floorId = quote.optString("floorId")
                    val threadTitle = quote.optString("threadTitle")
                    val pos = quote.optInt("position", 0)
                    val author = quote.optString("author")
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                            .let { m ->
                                when {
                                    isUserQuote && userId.isNotBlank() && !userId.startsWith("IWhisper") ->
                                        m.clickable { open(Route("profile", author.ifBlank { userId }, id = userId)) }
                                    !isUserQuote && board.isNotBlank() && threadId.isNotBlank() ->
                                        m.clickable {
                                            open(
                                                ParsedThreadTarget(
                                                    board = board,
                                                    threadId = threadId,
                                                    floorId = floorId,
                                                    position = pos.takeIf { it >= 0 },
                                                ).toRoute(threadTitle.ifBlank { "主题" }),
                                            )
                                        }
                                    else -> m
                                }
                            },
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val titleLine = if (isUserQuote) {
                                "引用用户：${author.ifBlank { userId }}" + userId.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty()
                            } else {
                                "引用 #$pos ${author.ifBlank { "匿名" }} · $threadTitle"
                            }
                            Text(
                                titleLine,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                quote.optString("content").replace("\n", " "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                SelectionContainer {
                    Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private fun buildAiLinkContext(quote: JSONObject?, citations: List<JSONObject>): AiLinkContext {
    var defaultThread: Pair<String, String>? = null
    val users = LinkedHashMap<String, String>()
    if (quote != null) {
        val isUser = quote.optString("kind") == "user"
        val uid = quote.optString("userId").trim()
        val author = quote.optString("author").trim()
        if (uid.isNotBlank() && !uid.startsWith("IWhisper")) {
            users[uid] = uid
            if (author.isNotBlank() && author != uid) users[author] = uid
        }
        if (!isUser) {
            val board = quote.optString("board").trim()
            val tid = quote.optString("threadId").trim()
            if (board.isNotBlank() && tid.isNotBlank()) {
                defaultThread = board to tid
            }
        }
    }
    val citedThreads = LinkedHashSet<Pair<String, String>>()
    citations.forEach { cite ->
        val kind = cite.optString("kind")
        val board = cite.optString("board").trim()
        val tid = cite.optString("threadId").trim()
        if ((kind == "thread" || kind == "floor") && board.isNotBlank() && tid.isNotBlank()) {
            citedThreads.add(board to tid)
        }
        if (kind == "user") {
            val uid = cite.optString("userId").trim().ifBlank { parseForumUserTarget(cite.optString("url")).orEmpty() }
            val title = cite.optString("title").trim()
            if (uid.isNotBlank() && !uid.startsWith("IWhisper")) {
                users[uid] = uid
                if (title.isNotBlank() && title != uid) users[title] = uid
            }
        }
    }
    if (defaultThread == null && citedThreads.size == 1) {
        defaultThread = citedThreads.first()
    }
    return AiLinkContext(defaultThread = defaultThread, knownUsers = users)
}

private fun rankCitationsForAnswer(content: String, citations: List<JSONObject>): List<JSONObject> {
    if (citations.size <= 2) return citations
    val lowerContent = content.lowercase()
    return citations.withIndex().sortedWith(
        compareByDescending<IndexedValue<JSONObject>> { (_, cite) ->
            val kind = cite.optString("kind")
            val url = cite.optString("url").lowercase()
            val title = cite.optString("title").lowercase()
            val board = cite.optString("board").lowercase()
            val tid = cite.optString("threadId")
            val uid = cite.optString("userId").lowercase()
            var score = when (kind) {
                "floor" -> 40
                "user" -> 35
                "thread" -> 30
                "web" -> 25
                "board" -> 15
                else -> 10
            }
            if (url.isNotBlank() && lowerContent.contains(url)) score += 100
            if (board.isNotBlank() && tid.isNotBlank() && lowerContent.contains("$board/$tid")) score += 90
            if (uid.isNotBlank() && lowerContent.contains("byr://user/$uid")) score += 85
            if (title.length >= 2 && lowerContent.contains(title)) score += 50
            score
        }.thenBy { it.index },
    ).map { it.value }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiAssistantBubble(
    msg: AiUiMessage,
    linkContext: AiLinkContext,
    context: Context,
    open: (Route) -> Unit,
) {
    // Tools stay calmly collapsed during search and after completion unless the user taps to inspect.
    var expandTools by remember(msg.id) { mutableStateOf(false) }
    var expandCitations by remember(msg.id) { mutableStateOf(false) }
    val extendedColors = LocalForumColors.current

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (msg.tools.isNotEmpty()) {
                val runningTool = msg.tools.lastOrNull { it.running }
                val doneCount = msg.tools.count { !it.running }
                Surface(
                    color = extendedColors.subtleSurface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("ai-tools-bar").clickable { expandTools = !expandTools },
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (runningTool != null) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Text(
                                    "检索中（$doneCount/${msg.tools.size}）：${runningTool.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = extendedColors.success,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    "已完成 ${msg.tools.size} 步工具检索",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                if (expandTools) "收起" else "详情",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (expandTools) {
                            msg.tools.forEach { t ->
                                val statusText = when {
                                    t.running -> "进行中…"
                                    t.failed -> "失败：${t.summary}"
                                    t.summary.isNotBlank() -> t.summary
                                    else -> "完成"
                                }
                                Text(
                                    "• ${t.label} — $statusText",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (t.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (msg.content.isNotBlank()) {
                if (msg.streaming) {
                    AiMarkdownContent(msg.content, context, open, linkContext)
                } else {
                    SelectionContainer {
                        AiMarkdownContent(msg.content, context, open, linkContext)
                    }
                }
            } else if (msg.streaming) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        "思考中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (msg.error.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(msg.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (msg.citations.isNotEmpty()) {
                val rankedCitations = remember(msg.content, msg.citations) {
                    rankCitationsForAnswer(msg.content, msg.citations)
                }
                val visibleCitations = if (expandCitations) rankedCitations.take(12) else rankedCitations.take(2)
                val hiddenCount = (rankedCitations.size - 2).coerceAtLeast(0)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    visibleCitations.forEach { cite ->
                        val kind = cite.optString("kind")
                        val badge = when (kind) {
                            "floor" -> "楼层"
                            "thread" -> "帖子"
                            "user" -> "用户"
                            "board" -> "版面"
                            else -> "网页"
                        }
                        val label = cite.optString("title").ifBlank { cite.optString("url") }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable { openAiCitation(cite, context, open) },
                        ) {
                            Text(
                                "[$badge] $label",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).widthIn(max = 260.dp),
                            )
                        }
                    }
                    if (hiddenCount > 0) {
                        Surface(
                            color = extendedColors.subtleSurface,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .testTag("ai-citations-toggle")
                                .clickable { expandCitations = !expandCitations },
                        ) {
                            Text(
                                if (expandCitations) "收起引用" else "+$hiddenCount 更多引用",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            if (!msg.streaming && msg.content.isNotBlank()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = {
                            context.readingCopy("AI 回答", msg.content)
                            Toast.makeText(context, "已复制回答", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) { Text("复制", style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
}

@Composable
internal fun FlowAIHistory(model: ForumViewModel, open: (Route) -> Unit) {
    val epoch by model.sessionEpoch.collectAsState()
    var keyword by rememberSaveable(epoch) { mutableStateOf("") }
    var submittedKeyword by rememberSaveable(epoch) { mutableStateOf("") }
    val resource = flowResource(model, "ListAIConversations", flowArgs("keyword" to submittedKeyword))
    val action = rememberFlowAction()
    var deleting by remember(epoch) { mutableStateOf<JSONObject?>(null) }
    var clearGeneration by remember(epoch) { mutableStateOf<Int?>(null) }
    val items = resource.data.flowObjects()

    FlowPage {
        OutlinedTextField(
            value = keyword,
            onValueChange = {
                keyword = it
                submittedKeyword = it.trim()
            },
            label = { Text("搜索历史对话标题或内容") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (keyword.isNotEmpty()) ({
                IconButton(onClick = { keyword = ""; submittedKeyword = "" }) {
                    Icon(Icons.Default.Close, contentDescription = "清空")
                }
            }) else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("ai-history-search"),
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (submittedKeyword.isBlank()) "共 ${items.size} 条历史对话" else "匹配 ${items.size} 条对话",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = { clearGeneration = epoch },
                enabled = items.isNotEmpty() && !action.busy,
                modifier = Modifier.testTag("ai-history-clear"),
            ) { Text("清空历史", color = MaterialTheme.colorScheme.error) }
        }

        FlowStatus(
            resource,
            empty = items.isEmpty(),
            emptyText = if (submittedKeyword.isBlank()) "暂无 AI 历史对话" else "没有找到匹配的历史对话",
        )
        FlowFeedback(action)

        items.forEach { entry ->
            val id = entry.optString("id")
            val title = entry.optString("title").ifBlank { "未命名对话" }
            val preview = entry.optString("preview")
            val provider = entry.optString("provider")
            val modelName = entry.optString("model")
            val updatedAt = entry.optLong("updatedAt")
            val timeLabel = if (updatedAt > 0L) {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updatedAt))
            } else ""
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
                    .testTag("ai-history-$id")
                    .clickable { open(Route("aiChat", title, id = id)) },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (preview.isNotBlank()) {
                            Text(
                                preview,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            listOf(provider, modelName, timeLabel).filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = { deleting = entry },
                        enabled = !action.busy,
                        modifier = Modifier.size(48.dp).testTag("ai-history-delete-$id"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "删除对话", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    deleting?.let { entry ->
        val id = entry.optString("id")
        val title = entry.optString("title").ifBlank { "此对话" }
        FlowConfirm("删除历史对话", "删除「$title」？", { deleting = null }) {
            action.run {
                model.call("DeleteAIConversation", flowArgs("conversationId" to id))
                resource.reload()
            }
        }
    }

    clearGeneration?.let { confirmed ->
        FlowConfirm("清空 AI 历史对话", "只清空当前账号的 AI 历史对话记录，已保存的 API Key 不受影响。", { clearGeneration = null }) {
            action.run {
                model.call("ClearAIConversations", flowArgs("generation" to confirmed))
                resource.reload()
            }
        }
    }
}
