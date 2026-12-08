package cn.byr.bbs.byrclient

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FlowAISettings(model: ForumViewModel, open: (Route) -> Unit) {
    val settings by model.aiSettings.collectAsState()
    val action = rememberFlowAction()
    val extendedColors = LocalForumColors.current

    LaunchedEffect(model) {
        model.refreshAISettings()
    }

    val providers = remember(settings) { settings.optJSONArray("providers").readingObjects() }
    val activeProvider = settings.optString("activeProvider", "kimi").ifBlank { "kimi" }
    val searchCfg = settings.optJSONObject("search") ?: JSONObject()

    var selectedProvider by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(activeProvider, providers.size) {
        if (selectedProvider.isBlank() && providers.isNotEmpty()) {
            selectedProvider = activeProvider
        }
    }
    val currentProvider = providers.firstOrNull { it.optString("id") == selectedProvider }
        ?: providers.firstOrNull()
    val currentId = currentProvider?.optString("id").orEmpty().ifBlank { "kimi" }

    var apiKeyInput by remember(currentId) { mutableStateOf("") }
    var keyVisible by remember(currentId) { mutableStateOf(false) }
    var modelInput by remember(currentId, currentProvider?.optString("model")) {
        mutableStateOf(currentProvider?.optString("model").orEmpty())
    }
    var baseUrlInput by remember(currentId, currentProvider?.optString("baseUrl")) {
        val currentBase = currentProvider?.optString("baseUrl").orEmpty()
        val defaultBase = currentProvider?.optString("defaultBaseUrl").orEmpty()
        mutableStateOf(if (currentBase == defaultBase) "" else currentBase)
    }
    var showAdvancedUrl by remember(currentId) { mutableStateOf(baseUrlInput.isNotBlank()) }
    val fetchedModels = remember { mutableStateMapOf<String, List<String>>() }
    var confirmClearKey by remember(currentId) { mutableStateOf(false) }

    val webEnabled = searchCfg.optBoolean("enabled", true)
    val savedEngine = searchCfg.optString("engine", "auto").ifBlank { "auto" }
    var searchEngine by remember(savedEngine) { mutableStateOf(savedEngine) }
    var searchKeyInput by remember(searchEngine) { mutableStateOf("") }
    var searchKeyVisible by remember(searchEngine) { mutableStateOf(false) }

    FlowPage {
        FlowFeedback(action)

        FlowCard(
            title = "AI 记忆与偏好设置",
            subtitle = "管理长期记忆、跨对话历史记忆、回答风格、常看版面与自定义提示词",
            tag = "ai-open-memory",
            onClick = { open(Route("aiMemory", "AI 记忆与偏好")) },
        )

        // Provider selector + per-provider API Key & Model configuration
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("大模型 API Key 配置", style = MaterialTheme.typography.titleMedium)
                Text(
                    "支持同时保存 Kimi、GLM、DeepSeek 密钥；密钥由 Android Keystore 加密存储于本机，切换论坛账号后仍保留。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    providers.forEach { item ->
                        val id = item.optString("id")
                        val hasKey = item.optBoolean("hasKey")
                        val isDefault = id == activeProvider && hasKey
                        val shortName = when (id) {
                            "kimi" -> "Kimi"
                            "glm" -> "GLM"
                            "deepseek" -> "DeepSeek"
                            else -> item.optString("name")
                        }
                        FilterChip(
                            selected = id == currentId,
                            onClick = { selectedProvider = id },
                            leadingIcon = if (hasKey) ({
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }) else null,
                            label = {
                                Text(if (isDefault) "$shortName · 默认" else shortName)
                            },
                            modifier = Modifier.testTag("ai-provider-$id"),
                        )
                    }
                }

                if (currentProvider != null) {
                    val hasKey = currentProvider.optBoolean("hasKey")
                    val maskedKey = currentProvider.optString("maskedKey")
                    val defaultBase = currentProvider.optString("defaultBaseUrl")
                    val defaultModel = currentProvider.optString("defaultModel")
                    val nativeSearch = currentProvider.optBoolean("nativeWebSearch")
                    val presets = currentProvider.optJSONArray("presetModels").stringList()
                    val candidateModels = (fetchedModels[currentId].orEmpty() + presets).distinct()

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                currentProvider.optString("name"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (hasKey) "已保存密钥：$maskedKey" else "尚未配置 API Key",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasKey) extendedColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("ai-key-status-$currentId"),
                            )
                            Text(
                                if (nativeSearch) "支持厂商原生联网搜索（无需额外搜索 Key）"
                                else "站外搜索使用下方外部搜索引擎配置",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (hasKey && activeProvider != currentId) {
                            TextButton(
                                onClick = {
                                    action.run {
                                        model.call(
                                            "SaveAIProvider",
                                            flowArgs(
                                                "provider" to currentId,
                                                "model" to modelInput.trim(),
                                                "baseUrl" to baseUrlInput.trim(),
                                                "setActive" to true,
                                            ),
                                        )
                                        model.refreshAISettings()
                                        action.notice = "已切换默认厂商"
                                    }
                                },
                                enabled = !action.busy,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("ai-set-active-$currentId"),
                            ) { Text("设为默认") }
                        }
                    }

                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text(if (hasKey) "更新 API Key（留空保持不变）" else "输入 API Key") },
                        placeholder = { Text(if (hasKey) maskedKey else "sk-...") },
                        singleLine = true,
                        enabled = !action.busy,
                        visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                        trailingIcon = {
                            TextButton(
                                onClick = { keyVisible = !keyVisible },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Text(if (keyVisible) "隐藏" else "显示", style = MaterialTheme.typography.labelMedium)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("ai-apikey-input"),
                    )

                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("模型 ID") },
                        placeholder = { Text(defaultModel) },
                        singleLine = true,
                        enabled = !action.busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("ai-model-input"),
                    )

                    if (candidateModels.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            candidateModels.take(12).forEach { m ->
                                FilterChip(
                                    selected = modelInput.trim() == m,
                                    onClick = { modelInput = m },
                                    label = { Text(m, style = MaterialTheme.typography.labelMedium) },
                                    enabled = !action.busy,
                                )
                            }
                        }
                    }

                    TextButton(
                        onClick = { showAdvancedUrl = !showAdvancedUrl },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(if (showAdvancedUrl) "收起自定义 Base URL" else "高级：自定义 Base URL（如 Coding Plan）")
                    }

                    if (showAdvancedUrl) {
                        OutlinedTextField(
                            value = baseUrlInput,
                            onValueChange = { baseUrlInput = it },
                            label = { Text("自定义 Base URL（留空使用官方默认）") },
                            placeholder = { Text(defaultBase) },
                            singleLine = true,
                            enabled = !action.busy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("ai-baseurl-input"),
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                action.run {
                                    model.call(
                                        "SaveAIProvider",
                                        flowArgs(
                                            "provider" to currentId,
                                            "apiKey" to apiKeyInput.trim(),
                                            "model" to modelInput.trim(),
                                            "baseUrl" to baseUrlInput.trim(),
                                            "setActive" to true,
                                        ),
                                    )
                                    apiKeyInput = ""
                                    model.refreshAISettings()
                                    action.notice = "已保存 ${currentProvider.optString("name")} 配置"
                                }
                            },
                            enabled = !action.busy && (apiKeyInput.isNotBlank() || hasKey),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ai-save-provider"),
                        ) { Text("保存并启用") }

                        OutlinedButton(
                            onClick = {
                                action.run {
                                    val resp = model.call(
                                        "TestAIConnection",
                                        flowArgs(
                                            "provider" to currentId,
                                            "apiKey" to apiKeyInput.trim(),
                                            "baseUrl" to baseUrlInput.trim(),
                                            "model" to modelInput.trim(),
                                        ),
                                    )
                                    val models = resp.optJSONArray("data").stringList()
                                    if (models.isNotEmpty()) {
                                        fetchedModels[currentId] = models
                                    }
                                    action.notice = if (models.isNotEmpty()) "连接成功，拉取到 ${models.size} 个模型"
                                    else "连接校验成功"
                                }
                            },
                            enabled = !action.busy && (apiKeyInput.isNotBlank() || hasKey),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ai-test-connection"),
                        ) { Text("测试连接 / 拉取模型") }

                        if (hasKey) {
                            TextButton(
                                onClick = { confirmClearKey = true },
                                enabled = !action.busy,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("ai-clear-key"),
                            ) { Text("清除 Key", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }

        // External Web Search configuration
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
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("站外联网搜索", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "用于回答与北邮人论坛无关的问题；GLM 优先走厂商内置联网，Kimi / DeepSeek 使用下方搜索引擎并附手机浏览器打开入口。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = webEnabled,
                        onCheckedChange = { checked ->
                            action.run {
                                model.call("SaveAISearchConfig", flowArgs("enabled" to checked))
                                model.refreshAISettings()
                                action.notice = if (checked) "已开启站外联网搜索" else "已关闭站外联网搜索"
                            }
                        },
                        enabled = !action.busy,
                        modifier = Modifier.testTag("ai-websearch-toggle"),
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    "DeepSeek / 备用搜索引擎",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "auto" to "自动兜底（免 Key）",
                        "bocha" to "博查 Bocha",
                        "tavily" to "Tavily",
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = searchEngine == id,
                            onClick = { searchEngine = id },
                            label = { Text(label) },
                            enabled = !action.busy,
                            modifier = Modifier.testTag("ai-search-engine-$id"),
                        )
                    }
                }

                if (searchEngine == "bocha" || searchEngine == "tavily") {
                    val hasSearchKey = if (searchEngine == "bocha") {
                        searchCfg.optBoolean("hasBochaKey")
                    } else {
                        searchCfg.optBoolean("hasTavilyKey")
                    }
                    val maskedSearchKey = if (searchEngine == "bocha") {
                        searchCfg.optString("maskedBochaKey")
                    } else {
                        searchCfg.optString("maskedTavilyKey")
                    }
                    Text(
                        if (hasSearchKey) "已保存搜索密钥：$maskedSearchKey" else "可选：填入对应搜索 API Key 以获得更稳定结果",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasSearchKey) extendedColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = searchKeyInput,
                        onValueChange = { searchKeyInput = it },
                        label = { Text(if (searchEngine == "bocha") "博查 Bocha API Key" else "Tavily API Key") },
                        singleLine = true,
                        enabled = !action.busy,
                        visualTransformation = if (searchKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                        trailingIcon = {
                            TextButton(
                                onClick = { searchKeyVisible = !searchKeyVisible },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Text(if (searchKeyVisible) "隐藏" else "显示", style = MaterialTheme.typography.labelMedium)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("ai-search-apikey-input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                action.run {
                                    model.call(
                                        "SaveAISearchConfig",
                                        flowArgs(
                                            "engine" to searchEngine,
                                            "apiKey" to searchKeyInput.trim(),
                                        ),
                                    )
                                    searchKeyInput = ""
                                    model.refreshAISettings()
                                    action.notice = "已保存搜索配置"
                                }
                            },
                            enabled = !action.busy,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("ai-save-search"),
                        ) { Text("保存搜索配置") }
                        if (hasSearchKey) {
                            TextButton(
                                onClick = {
                                    action.run {
                                        model.call(
                                            "SaveAISearchConfig",
                                            flowArgs("engine" to searchEngine, "clearKey" to true),
                                        )
                                        model.refreshAISettings()
                                        action.notice = "已清除搜索 API Key"
                                    }
                                },
                                enabled = !action.busy,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("清除 Key", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            action.run {
                                model.call("SaveAISearchConfig", flowArgs("engine" to "auto"))
                                model.refreshAISettings()
                                action.notice = "已切换为自动兜底搜索"
                            }
                        },
                        enabled = !action.busy && savedEngine != "auto",
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("应用自动兜底模式") }
                }
            }
        }
    }

    if (confirmClearKey) {
        FlowConfirm("清除 API Key", "移除 ${currentProvider?.optString("name").orEmpty()} 的已保存 API Key？", { confirmClearKey = false }) {
            action.run {
                model.call("SaveAIProvider", flowArgs("provider" to currentId, "clearKey" to true))
                model.refreshAISettings()
                action.notice = "已清除 API Key"
            }
        }
    }
}

private fun JSONArray?.stringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optString(it).trim().takeIf(String::isNotEmpty) }
}
