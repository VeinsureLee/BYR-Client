package cn.byr.bbs.byrclient

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

/**
 * WeChat-style "second-floor" top-down history & memory curtain rendered inside
 * [AIChatPanel]. Slides smoothly down from the top on pull-down or top-bar tap,
 * and glides back up when selecting a conversation or swiping up from the bottom.
 */
@Composable
internal fun AgentHistoryDrawerOverlay(
    progress: Float,
    viewportHeightPx: Float,
    drawerSearch: String,
    onSearchChange: (String) -> Unit,
    drawerLoading: Boolean,
    drawerError: String,
    drawerItems: List<JSONObject>,
    activeConversationId: String,
    streamingConversationIds: Set<String> = emptySet(),
    onNewChat: () -> Unit,
    onClose: () -> Unit,
    onDragUpDelta: (Float) -> Unit,
    onDragUpRelease: (Float) -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteItem: (JSONObject) -> Unit,
    onRequestClearAll: () -> Unit,
    open: (Route) -> Unit,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val historyListState = rememberLazyListState()
    val closePullThresholdPx = with(density) { 64.dp.toPx() }
    val closePullMaxPx = with(density) { 110.dp.toPx() }
    var bottomPullUpPx by remember { mutableFloatStateOf(0f) }
    var bottomPullHapticFired by remember { mutableStateOf(false) }
    // Track bottom overscroll locally without translating the LazyColumn's own
    // parent during scroll (avoiding pointer-coordinate feedback jitter).
    val closeScrollConnection = remember(historyListState, closePullThresholdPx, closePullMaxPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && bottomPullUpPx > 0f && available.y > 0f) {
                    val maxConsume = bottomPullUpPx / 0.52f
                    val consumeY = available.y.coerceAtMost(maxConsume)
                    val next = (bottomPullUpPx - consumeY * 0.52f).coerceAtLeast(0f)
                    if (next < closePullThresholdPx) bottomPullHapticFired = false
                    bottomPullUpPx = next
                    return Offset(0f, consumeY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < -0.5f && !historyListState.canScrollForward) {
                    val next = (bottomPullUpPx - available.y * 0.52f).coerceAtMost(closePullMaxPx)
                    if (next >= closePullThresholdPx && !bottomPullHapticFired) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        bottomPullHapticFired = true
                    } else if (next < closePullThresholdPx) {
                        bottomPullHapticFired = false
                    }
                    bottomPullUpPx = next
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (bottomPullUpPx > 0f) {
                    val shouldClose = bottomPullUpPx >= closePullThresholdPx
                    bottomPullUpPx = 0f
                    bottomPullHapticFired = false
                    if (shouldClose) onClose()
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val slideDistance = viewportHeightPx.coerceAtLeast(1f)
    val topGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)

    // Stationary outer container so bottom-handle drag deltas stay in root
    // coordinates while the visual Surface translates smoothly upward.
    Box(Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = -slideDistance * (1f - progress)
                }
                .testTag("ai-history-drawer"),
        ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to topGlow,
                        0.32f to Color.Transparent,
                    ),
                ),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
            ) {
                // Header: title + conversation count + "+ 新对话" pill + collapse chevron
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "历史与记忆",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            when {
                                drawerLoading && drawerItems.isEmpty() -> "正在加载历史记录…"
                                drawerSearch.isNotBlank() -> "找到 ${drawerItems.size} 条匹配对话"
                                drawerItems.isEmpty() -> "对话与长期记忆会保存在这里"
                                else -> "共 ${drawerItems.size} 条历史对话"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(onClick = onNewChat)
                            .testTag("ai-drawer-new"),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("新对话", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(40.dp).testTag("ai-drawer-close"),
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            contentDescription = "收起历史页面",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Sleek pill search bar
                OutlinedTextField(
                    value = drawerSearch,
                    onValueChange = onSearchChange,
                    placeholder = { Text("搜索历史对话标题或内容…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (drawerSearch.isNotEmpty()) ({
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                        }
                    }) else null,
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().testTag("ai-drawer-search"),
                )

                Spacer(Modifier.height(12.dp))

                // Quick-access feature cards (WeChat "second-floor" style tiles)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HistoryQuickTile(
                        title = "记忆与偏好",
                        subtitle = "AI 记住的信息与风格",
                        icon = Icons.Default.Star,
                        badgeBg = MaterialTheme.colorScheme.primaryContainer,
                        badgeTint = MaterialTheme.colorScheme.onPrimaryContainer,
                        tag = "ai-drawer-memory",
                        modifier = Modifier.weight(1f),
                    ) {
                        onClose()
                        open(Route("aiMemory", "AI 记忆与偏好"))
                    }
                    HistoryQuickTile(
                        title = "模型与联网",
                        subtitle = "切换模型或 API Key",
                        icon = Icons.Default.Settings,
                        badgeBg = MaterialTheme.colorScheme.secondaryContainer,
                        badgeTint = MaterialTheme.colorScheme.onSecondaryContainer,
                        tag = "ai-drawer-settings",
                        modifier = Modifier.weight(1f),
                    ) {
                        onClose()
                        open(Route("aiSettings", "AI 模型与 API Key"))
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Section header
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "最近对话",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (drawerItems.isNotEmpty()) {
                        TextButton(
                            onClick = onRequestClearAll,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("清空全部", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }

                if (drawerLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 6.dp))
                }
                if (drawerError.isNotBlank()) {
                    Text(
                        drawerError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }

                LazyColumn(
                    state = historyListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .nestedScroll(closeScrollConnection),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!drawerLoading && drawerItems.isEmpty()) {
                        item(key = "drawer-empty") {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        if (drawerSearch.isBlank()) "暂无历史对话" else "没有匹配的对话",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        if (drawerSearch.isBlank()) "回到对话页向 AI 提问，记录会自动出现在这里" else "换个关键词试试",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    items(drawerItems, key = { it.optString("id") }) { entry ->
                        val id = entry.optString("id")
                        val title = entry.optString("title").ifBlank { "未命名对话" }
                        val preview = entry.optString("preview").trim()
                        val provider = entry.optString("provider").trim()
                        val updatedAt = entry.optLong("updatedAt")
                        val active = id == activeConversationId && id.isNotBlank()
                        val timeText = if (updatedAt > 0L) {
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updatedAt))
                        } else ""
                        val meta = listOf(
                            when (provider.lowercase()) {
                                "kimi" -> "Kimi"
                                "glm" -> "GLM"
                                "deepseek" -> "DeepSeek"
                                else -> provider
                            },
                            timeText,
                        ).filter(String::isNotBlank).joinToString(" · ")

                        Surface(
                            color = if (active) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                width = if (active) 1.2.dp else 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .testTag("ai-drawer-item-$id")
                                .clickable { onSelectConversation(id) },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        val isItemStreaming = id.isNotBlank() && id in streamingConversationIds
                                        if (isItemStreaming) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                                shape = RoundedCornerShape(6.dp),
                                            ) {
                                                Text(
                                                    "生成中",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                        if (active) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                                shape = RoundedCornerShape(6.dp),
                                            ) {
                                                Text(
                                                    "当前",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                    if (preview.isNotBlank()) {
                                        Text(
                                            preview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (meta.isNotBlank()) {
                                        Text(
                                            meta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onDeleteItem(entry) },
                                    modifier = Modifier.size(38.dp).testTag("ai-drawer-delete-$id"),
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom visual handle bar (touch tracking lives on stationary sibling below)
                val readyToClose = bottomPullUpPx >= closePullThresholdPx
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (readyToClose) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                    )
                    Text(
                        if (readyToClose) "松手返回对话" else "上滑或点击返回对话",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (readyToClose) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        }

        // Stationary bottom drag-up hitbox aligned with the handle bar so vertical
        // drag deltas never oscillate as the Surface glides upward.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(52.dp)
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var last = down.position
                        var lastTime = down.uptimeMillis
                        var travelY = 0f
                        var travelX = 0f
                        var dragging = false
                        var released = false
                        var velocityY = 0f
                        try {
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Main)
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    released = true
                                    if (dragging) {
                                        ch.consume()
                                        onDragUpRelease(velocityY)
                                    } else if (abs(travelX) <= slop && abs(travelY) <= slop) {
                                        onClose()
                                    }
                                    break
                                }
                                val dy = ch.position.y - last.y
                                val dx = ch.position.x - last.x
                                val dt = (ch.uptimeMillis - lastTime).coerceAtLeast(1L)
                                if (abs(dy) > 0.1f) {
                                    val instVy = (dy / dt.toFloat()) * 1000f
                                    velocityY = if (velocityY == 0f) instVy else velocityY * 0.45f + instVy * 0.55f
                                }
                                last = ch.position
                                lastTime = ch.uptimeMillis
                                travelY += dy
                                travelX += dx
                                if (!dragging && abs(travelY) > slop && abs(travelY) > abs(travelX)) {
                                    dragging = true
                                }
                                if (dragging) {
                                    ch.consume()
                                    onDragUpDelta(dy)
                                }
                            }
                        } finally {
                            if (dragging && !released) {
                                onDragUpRelease(velocityY)
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun HistoryQuickTile(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    badgeBg: Color,
    badgeTint: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = badgeTint, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
