package cn.byr.bbs.byrclient

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/** Clean custom vector robot icon used for the floor left-swipe action and AI empty states. */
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

        // Antenna stem & tip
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

        // Side ears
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

        // Rounded robot head frame
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.17f, h * 0.28f),
            size = Size(w * 0.66f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = stroke),
        )

        // Eyes
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.38f, h * 0.52f))
        drawCircle(color = tint, radius = w * 0.065f, center = Offset(w * 0.62f, h * 0.52f))

        // Friendly mouth bar
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.70f),
            end = Offset(w * 0.62f, h * 0.70f),
            strokeWidth = stroke * 0.9f,
            cap = StrokeCap.Round,
        )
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

internal fun parseForumThreadTarget(url: String): Pair<String, String>? {
    val trimmed = url.trim()
    val byrPrefix = Regex("(?i)^byr://thread/([^/?#]+)/(\\d+)")
    byrPrefix.find(trimmed)?.let { return it.groupValues[1] to it.groupValues[2] }
    val webForum = Regex("(?i)bbs\\.byr\\.cn/(?:#!)?article/([^/?#]+)/(\\d+)")
    webForum.find(trimmed)?.let { return it.groupValues[1] to it.groupValues[2] }
    return null
}

internal fun openAiCitation(citation: JSONObject, context: Context, open: (Route) -> Unit) {
    val kind = citation.optString("kind")
    val title = citation.optString("title")
    val board = citation.optString("board")
    val threadId = citation.optString("threadId")
    val url = citation.optString("url")
    when {
        kind == "thread" && board.isNotBlank() && threadId.isNotBlank() ->
            open(Route("thread", title.ifBlank { "主题" }, board = board, id = threadId))
        kind == "board" && board.isNotBlank() ->
            open(Route("board", title.ifBlank { board }, board = board))
        url.isNotBlank() -> {
            val thread = parseForumThreadTarget(url)
            if (thread != null) open(Route("thread", title.ifBlank { "主题" }, board = thread.first, id = thread.second))
            else openExternalBrowser(context, url)
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AIChatPanel(
    model: ForumViewModel,
    epoch: Int,
    open: (Route) -> Unit,
    initialConversationId: String = "",
    initialQuoteId: String = "",
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val aiSettings by model.aiSettings.collectAsState()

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
    val effectiveModelName = effectiveProvider?.optString("model").orEmpty()

    val listState = rememberLazyListState()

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

    LaunchedEffect(messages.size, messages.lastOrNull()?.content?.length) {
        if (messages.isNotEmpty()) {
            runCatching { listState.scrollToItem(messages.lastIndex) }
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
            } catch (cancelled: CancellationException) {
                updateAssistant { cur ->
                    val content = if (cur.content.isBlank()) "（已停止生成）"
                    else if (cur.content.endsWith("（已停止生成）")) cur.content
                    else cur.content + "\n\n（已停止生成）"
                    cur.copy(content = content, streaming = false)
                }
            } catch (failure: Exception) {
                val msg = failure.message.orEmpty().ifBlank { "AI 请求失败，请重试" }
                updateAssistant { cur ->
                    if (cur.content.isBlank()) cur.copy(streaming = false, error = msg)
                    else cur.copy(streaming = false, error = msg)
                }
            } finally {
                streamingJob = null
            }
        }
        streamingJob = job
    }

    Column(Modifier.fillMaxSize().testTag("ai-chat-panel")) {
        // Compact control bar: provider switch + web search + new chat + history
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box {
                    FilterChip(
                        selected = configured,
                        onClick = { providerMenuOpen = true },
                        label = {
                            Text(
                                if (configured) "$effectiveProviderLabel · ${effectiveModelName.ifBlank { "默认" }}"
                                else "配置 API Key",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.testTag("ai-provider-chip"),
                    )
                    DropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
                        providers.forEach { item ->
                            val id = item.optString("id")
                            val hasKey = item.optBoolean("hasKey")
                            val name = item.optString("name")
                            val m = item.optString("model")
                            DropdownMenuItem(
                                text = {
                                    Text(if (hasKey) "$name ($m)" else "$name（未配置）")
                                },
                                enabled = hasKey,
                                onClick = {
                                    providerMenuOpen = false
                                    selectedProvider = id
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("管理 API Key 与模型设置") },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                providerMenuOpen = false
                                open(Route("aiSettings", "AI 模型与 API Key"))
                            },
                        )
                    }
                }

                FilterChip(
                    selected = webSearchOn,
                    onClick = { webSearchOverride = !webSearchOn },
                    label = { Text(if (webSearchOn) "联网：开" else "联网：关") },
                    modifier = Modifier.testTag("ai-web-toggle"),
                )

                TextButton(
                    onClick = {
                        streamingJob?.cancel()
                        streamingJob = null
                        conversationId = ""
                        messages.clear()
                        quoteConsumed = true
                        pendingQuote = null
                        sendError = ""
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai-new-chat"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("新对话")
                }

                TextButton(
                    onClick = { open(Route("aiHistory", "AI 历史对话")) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai-history-entry"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("历史")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (loadingHistory) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (sendError.isNotBlank()) {
            ReadingFailure(sendError, "ai-error")
        }

        // Conversation area
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("ai-messages"),
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!configured && messages.isEmpty()) {
                item(key = "ai-unconfigured") {
                    AiUnconfiguredCard { open(Route("aiSettings", "AI 模型与 API Key")) }
                }
            } else if (messages.isEmpty()) {
                item(key = "ai-welcome") {
                    AiWelcomeCard(hasPendingQuote = pendingQuote != null) { prompt ->
                        sendQuestion(prompt)
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                if (msg.role == "user") {
                    AiUserBubble(msg, open)
                } else {
                    AiAssistantBubble(msg, context, open)
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Pending floor quote banner (from thread left-swipe)
        val activeQuote = pendingQuote
        if (activeQuote != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().testTag("ai-pending-quote"),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "引用 #${activeQuote.position} ${activeQuote.author.ifBlank { "匿名" }} · ${activeQuote.threadTitle}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            activeQuote.content.replace("\n", " "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
                            quoteConsumed = true
                            pendingQuote = null
                        },
                        modifier = Modifier.size(48.dp).testTag("ai-clear-quote"),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "取消引用")
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        // Bottom composer
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            when {
                                !configured -> "请先配置 API Key"
                                activeQuote != null -> "针对引用楼层向 AI 提问…"
                                else -> "问论坛热点、流量、搜帖或站外问题…"
                            },
                        )
                    },
                    maxLines = 4,
                    enabled = streamingJob == null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).testTag("ai-input"),
                )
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
                        modifier = Modifier.size(48.dp).testTag("ai-stop"),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "停止生成")
                    }
                } else {
                    FilledIconButton(
                        onClick = { sendQuestion(inputText) },
                        enabled = inputText.isNotBlank(),
                        modifier = Modifier.size(48.dp).testTag("ai-send"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                    }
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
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
                "在设置中填写 Kimi、GLM 或 DeepSeek 的 API Key 后，即可查询论坛实时流量、检索帖子、引用楼层提问及联网搜索。",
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
private fun AiWelcomeCard(hasPendingQuote: Boolean, onPickPrompt: (String) -> Unit) {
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
                        if (hasPendingQuote) "已引用帖子楼层，可直接提问或点击下方快捷问题"
                        else "可查各版面实时流量、搜帖总结或站外联网检索",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val prompts = if (hasPendingQuote) {
                listOf("总结一下这层楼的核心观点", "结合这个帖子的其他楼层分析一下", "解释一下里面提到的术语或背景")
            } else {
                listOf("今天论坛有什么热门话题？", "目前哪些版面实时流量最高？", "帮我搜一下最近的实习或招聘信息")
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
                    val board = quote.optString("board")
                    val threadId = quote.optString("threadId")
                    val threadTitle = quote.optString("threadTitle")
                    val pos = quote.optInt("position", 0)
                    val author = quote.optString("author")
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                            .let { m ->
                                if (board.isNotBlank() && threadId.isNotBlank()) {
                                    m.clickable { open(Route("thread", threadTitle.ifBlank { "主题" }, board = board, id = threadId)) }
                                } else m
                            },
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "引用 #$pos ${author.ifBlank { "匿名" }} · $threadTitle",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiAssistantBubble(msg: AiUiMessage, context: Context, open: (Route) -> Unit) {
    var expandTools by remember(msg.id) { mutableStateOf(false) }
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
                Surface(
                    color = extendedColors.subtleSurface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().clickable { expandTools = !expandTools },
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (runningTool != null) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Text(
                                    runningTool.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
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
                                    "已完成 ${msg.tools.size} 步工具查询（点击${if (expandTools) "收起" else "展开"}）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (expandTools || runningTool != null) {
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
                SelectionContainer {
                    AiMarkdownText(msg.content, context, open)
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
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    msg.citations.take(8).forEach { cite ->
                        val kind = cite.optString("kind")
                        val badge = when (kind) {
                            "thread" -> "帖子"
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

private val MarkdownTokenRegex = Regex(
    """\[([^\]]+)]\(([^)\s]+)\)|\*\*([^*]+)\*\*|`([^`]+)`|(https?://[^\s<>"')\]）]+)""",
)

@Composable
private fun AiMarkdownText(text: String, context: Context, open: (Route) -> Unit) {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = LocalForumColors.current.subtleSurface
    val linkStyle = TextLinkStyles(
        style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium),
    )
    val annotated = remember(text, linkColor, codeBg) {
        buildAnnotatedString {
            val lines = text.lines()
            lines.forEachIndexed { lineIdx, rawLine ->
                if (lineIdx > 0) append('\n')
                var line = rawLine
                val headingMatch = Regex("^(#{1,4})\\s+(.*)$").find(line)
                if (headingMatch != null) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        appendMarkdownInline(headingMatch.groupValues[2], linkStyle, codeBg, context, open)
                    }
                } else {
                    if (line.startsWith("- ") || line.startsWith("* ")) {
                        append("• ")
                        line = line.substring(2)
                    }
                    appendMarkdownInline(line, linkStyle, codeBg, context, open)
                }
            }
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyLarge)
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendMarkdownInline(
    line: String,
    linkStyle: TextLinkStyles,
    codeBg: Color,
    context: Context,
    open: (Route) -> Unit,
) {
    var cursor = 0
    for (match in MarkdownTokenRegex.findAll(line)) {
        if (match.range.first > cursor) {
            append(line.substring(cursor, match.range.first))
        }
        val mdLabel = match.groupValues[1]
        val mdUrl = match.groupValues[2]
        val bold = match.groupValues[3]
        val code = match.groupValues[4]
        val bareUrl = match.groupValues[5]
        when {
            mdLabel.isNotEmpty() && mdUrl.isNotEmpty() -> {
                withLink(LinkAnnotation.Clickable("ai-link", linkStyle) {
                    val thread = parseForumThreadTarget(mdUrl)
                    if (thread != null) open(Route("thread", mdLabel, board = thread.first, id = thread.second))
                    else openExternalBrowser(context, mdUrl)
                }) { append(mdLabel) }
            }
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(" $code ") }
            bareUrl.isNotEmpty() -> {
                withLink(LinkAnnotation.Clickable("ai-url", linkStyle) {
                    val thread = parseForumThreadTarget(bareUrl)
                    if (thread != null) open(Route("thread", "主题", board = thread.first, id = thread.second))
                    else openExternalBrowser(context, bareUrl)
                }) { append(bareUrl) }
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < line.length) {
        append(line.substring(cursor))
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
