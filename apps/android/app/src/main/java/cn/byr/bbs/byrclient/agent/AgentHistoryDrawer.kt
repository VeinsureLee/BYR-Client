package cn.byr.bbs.byrclient

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal val HistoryDrawerWidth = 290.dp

/** ChatGPT-style slide-out history sidebar overlay rendered inside [AIChatPanel]. */
@Composable
internal fun AgentHistoryDrawerOverlay(
    progress: Float,
    drawerWidthPx: Float,
    drawerSearch: String,
    onSearchChange: (String) -> Unit,
    drawerLoading: Boolean,
    drawerError: String,
    drawerItems: List<JSONObject>,
    activeConversationId: String,
    onNewChat: () -> Unit,
    onClose: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteItem: (JSONObject) -> Unit,
    onRequestClearAll: () -> Unit,
    open: (Route) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.40f * progress))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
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
                        onClick = onNewChat,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("ai-drawer-new"),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("新对话")
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(44.dp).testTag("ai-drawer-close"),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "关闭侧边栏")
                    }
                }

                OutlinedTextField(
                    value = drawerSearch,
                    onValueChange = onSearchChange,
                    placeholder = { Text("搜索历史对话…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (drawerSearch.isNotEmpty()) ({
                        IconButton(onClick = { onSearchChange("") }) {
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
                        val active = id == activeConversationId && id.isNotBlank()
                        val timeText = if (updatedAt > 0L) {
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(updatedAt))
                        } else ""
                        Surface(
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                                .testTag("ai-drawer-item-$id")
                                .clickable { onSelectConversation(id) },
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
                                    onClick = { onDeleteItem(entry) },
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
                            onClose()
                            open(Route("aiMemory", "AI 记忆与偏好"))
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("ai-drawer-memory"),
                    ) {
                        Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("记忆偏好", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(
                        onClick = {
                            onClose()
                            open(Route("aiSettings", "AI 模型与 API Key"))
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("ai-drawer-settings"),
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("模型", style = MaterialTheme.typography.labelMedium)
                    }
                    if (drawerItems.isNotEmpty()) {
                        TextButton(
                            onClick = onRequestClearAll,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text("清空", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
