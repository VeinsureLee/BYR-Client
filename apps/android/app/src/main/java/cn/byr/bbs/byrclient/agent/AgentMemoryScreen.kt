package cn.byr.bbs.byrclient

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/**
 * Account-isolated AI memory & user preferences console:
 * - Reply style, tone, preferred boards, and persistent custom instructions
 * - Toggle switches for automatic long-term memory and cross-chat history memory
 * - View, add, delete, or clear saved long-term memory entries
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FlowAIMemory(model: ForumViewModel) {
    val epoch by model.sessionEpoch.collectAsState()
    val resource = flowResource(model, "AIMemory")
    val action = rememberFlowAction()

    val stateObj = resource.data as? JSONObject ?: JSONObject()
    val prefsObj = stateObj.optJSONObject("preferences") ?: JSONObject()
    val entries = stateObj.optJSONArray("entries").readingObjects()
    val historyCount = stateObj.optInt("historyMemoryCount")

    var replyStyle by remember(epoch) { mutableStateOf("balanced") }
    var tone by remember(epoch) { mutableStateOf("friendly") }
    var preferredBoardsInput by remember(epoch) { mutableStateOf("") }
    var customInstructions by remember(epoch) { mutableStateOf("") }
    var autoMemory by remember(epoch) { mutableStateOf(true) }
    var useHistoryMemory by remember(epoch) { mutableStateOf(true) }
    var hydrated by remember(epoch) { mutableStateOf(false) }

    LaunchedEffect(resource.data, resource.revision) {
        val data = resource.data as? JSONObject ?: return@LaunchedEffect
        val prefs = data.optJSONObject("preferences") ?: JSONObject()
        replyStyle = prefs.optString("replyStyle", "balanced").ifBlank { "balanced" }
        tone = prefs.optString("tone", "friendly").ifBlank { "friendly" }
        val boardsArr = prefs.optJSONArray("preferredBoards")
        preferredBoardsInput = if (boardsArr != null) {
            (0 until boardsArr.length()).mapNotNull { boardsArr.optString(it).takeIf(String::isNotBlank) }.joinToString(", ")
        } else ""
        customInstructions = prefs.optString("customInstructions")
        autoMemory = if (prefs.has("autoMemory")) prefs.optBoolean("autoMemory", true) else true
        useHistoryMemory = if (prefs.has("useHistoryMemory")) prefs.optBoolean("useHistoryMemory", true) else true
        hydrated = true
    }

    var newCategory by remember(epoch) { mutableStateOf("preference") }
    var newMemoryText by remember(epoch) { mutableStateOf("") }
    var deletingMemory by remember(epoch) { mutableStateOf<JSONObject?>(null) }
    var confirmClear by remember(epoch) { mutableStateOf(false) }

    FlowPage {
        FlowStatus(resource)
        FlowFeedback(action)

        // Preferences & Memory Switches
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("回答偏好与个性化设置", style = MaterialTheme.typography.titleMedium)
                Text(
                    "按当前论坛账号隔离保存，每次向 AI 提问时都会自动参考这里的偏好与长期记忆。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text("回答详略", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "concise" to "简明扼要",
                        "balanced" to "适中均衡",
                        "detailed" to "详细展开",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = replyStyle == id,
                            onClick = { replyStyle = id },
                            label = { Text(label) },
                            enabled = !action.busy,
                            modifier = Modifier.testTag("ai-pref-style-$id"),
                        )
                    }
                }

                Text("沟通语气", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "friendly" to "自然友好",
                        "neutral" to "客观中立",
                        "academic" to "严谨学术",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = tone == id,
                            onClick = { tone = id },
                            label = { Text(label) },
                            enabled = !action.busy,
                            modifier = Modifier.testTag("ai-pref-tone-$id"),
                        )
                    }
                }

                OutlinedTextField(
                    value = preferredBoardsInput,
                    onValueChange = { preferredBoardsInput = it },
                    label = { Text("常关注版面（逗号或空格分隔）") },
                    placeholder = { Text("如：JobInfo, Talking, Python") },
                    singleLine = true,
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().testTag("ai-pref-boards"),
                )

                OutlinedTextField(
                    value = customInstructions,
                    onValueChange = { customInstructions = it },
                    label = { Text("自定义固定要求（可选）") },
                    placeholder = { Text("例如：优先给出结论与原帖链接，涉及招聘信息注明薪资与地点") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().testTag("ai-pref-instructions"),
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("自动长期记忆", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "允许 AI 在对话中自动记住你提到的专业、关注方向与偏好",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = autoMemory,
                        onCheckedChange = { autoMemory = it },
                        enabled = !action.busy,
                        modifier = Modifier.testTag("ai-pref-auto-memory"),
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("跨对话历史记忆", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "开启新对话时自动关联近期历史会话脉络（当前已记录 $historyCount 条历史对话）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = useHistoryMemory,
                        onCheckedChange = { useHistoryMemory = it },
                        enabled = !action.busy,
                        modifier = Modifier.testTag("ai-pref-history-memory"),
                    )
                }

                Button(
                    onClick = {
                        action.run {
                            val boards = preferredBoardsInput
                                .split(',', '，', ' ', ';', '；', '\n')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .distinct()
                            val prefJson = JSONObject()
                                .put("replyStyle", replyStyle)
                                .put("tone", tone)
                                .put("preferredBoards", JSONArray(boards))
                                .put("customInstructions", customInstructions.trim())
                                .put("autoMemory", autoMemory)
                                .put("useHistoryMemory", useHistoryMemory)
                            model.call("SaveAIPreferences", flowArgs("aiPreferences" to prefJson))
                            resource.reload()
                            action.notice = "已保存 AI 偏好设置"
                        }
                    },
                    enabled = !action.busy && hydrated,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ai-memory-save-prefs"),
                ) { Text("保存偏好设置") }
            }
        }

        // Long-term memory management
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("长期记忆库（${entries.size}）", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "可手动补充，也可由 AI 在对话中自动记录，随时删除。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (entries.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmClear = true },
                            enabled = !action.busy,
                            modifier = Modifier.testTag("ai-memory-clear"),
                        ) { Text("清空", color = MaterialTheme.colorScheme.error) }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "preference" to "偏好",
                        "interest" to "关注方向",
                        "fact" to "个人信息",
                        "context" to "长期背景",
                    ).forEach { (cat, label) ->
                        FilterChip(
                            selected = newCategory == cat,
                            onClick = { newCategory = cat },
                            label = { Text(label) },
                            enabled = !action.busy,
                        )
                    }
                }

                OutlinedTextField(
                    value = newMemoryText,
                    onValueChange = { newMemoryText = it },
                    label = { Text("添加一条长期记忆") },
                    placeholder = { Text("例如：我是研二学生，重点关注后端/AI 岗位校招") },
                    minLines = 1,
                    maxLines = 3,
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().testTag("ai-memory-input"),
                )

                Button(
                    onClick = {
                        val content = newMemoryText.trim()
                        if (content.isEmpty()) return@Button
                        action.run {
                            model.call(
                                "AddAIMemory",
                                flowArgs("category" to newCategory, "content" to content),
                            )
                            newMemoryText = ""
                            resource.reload()
                            action.notice = "已添加到长期记忆"
                        }
                    },
                    enabled = !action.busy && newMemoryText.isNotBlank(),
                    modifier = Modifier.heightIn(min = 46.dp).testTag("ai-memory-add"),
                ) { Text("添加记忆") }

                if (entries.isEmpty() && !resource.loading) {
                    Text(
                        "暂无保存的长期记忆。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    entries.forEach { entry ->
                        val id = entry.optString("id")
                        val cat = when (entry.optString("category")) {
                            "preference" -> "偏好"
                            "interest" -> "关注"
                            "context" -> "背景"
                            else -> "信息"
                        }
                        val src = if (entry.optString("source") == "ai") "AI 记录" else "手动添加"
                        Surface(
                            color = LocalForumColors.current.subtleSurface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().testTag("ai-memory-item-$id"),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "$cat · $src",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        entry.optString("content"),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                IconButton(
                                    onClick = { deletingMemory = entry },
                                    enabled = !action.busy,
                                    modifier = Modifier.size(40.dp).testTag("ai-memory-delete-$id"),
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "删除记忆",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deletingMemory?.let { item ->
        val id = item.optString("id")
        FlowConfirm("删除记忆", "删除「${item.optString("content")}」？", { deletingMemory = null }) {
            action.run {
                model.call("DeleteAIMemory", flowArgs("memoryId" to id))
                resource.reload()
                action.notice = "已删除该条记忆"
            }
        }
    }

    if (confirmClear) {
        FlowConfirm("清空长期记忆", "清空当前账号的所有长期记忆条目？（回答风格与偏好设置会保留）", { confirmClear = false }) {
            action.run {
                model.call("ClearAIMemory", flowArgs("generation" to epoch))
                resource.reload()
                action.notice = "已清空长期记忆"
            }
        }
    }
}
