package cn.byr.bbs.byrclient

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class AiUiTool(
    val name: String,
    val label: String,
    val summary: String = "",
    val running: Boolean = false,
    val failed: Boolean = false,
)

internal data class AiUiMessage(
    val id: String,
    val role: String,
    val content: String,
    val quote: JSONObject? = null,
    val citations: List<JSONObject> = emptyList(),
    val tools: List<AiUiTool> = emptyList(),
    val streaming: Boolean = false,
    val error: String = "",
)

internal fun jsonToUiMessages(messages: List<JSONObject>): List<AiUiMessage> =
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

internal fun buildAiLinkContext(quote: JSONObject?, citations: List<JSONObject>): AiLinkContext {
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

@Composable
internal fun AiUnconfiguredCard(onConfigure: () -> Unit) {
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
internal fun AiWelcomeCard(pendingQuote: FloorQuotePayload?, onPickPrompt: (String) -> Unit) {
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
                            else -> "顶部下滑呼出历史与记忆 · 上拖输入框呼出导航栏"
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
                    "帮我搜一下我收藏的帖子",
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
internal fun AiUserBubble(msg: AiUiMessage, open: (Route) -> Unit) {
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
internal fun AiAssistantBubble(
    msg: AiUiMessage,
    linkContext: AiLinkContext,
    context: Context,
    open: (Route) -> Unit,
) {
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
