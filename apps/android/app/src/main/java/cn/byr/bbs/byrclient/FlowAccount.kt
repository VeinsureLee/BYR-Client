package cn.byr.bbs.byrclient

import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun FlowProfile(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val own = route.id.isBlank()
    val resource = if (own) flowResource(model, "Self")
    else flowResource(model, "LookupUser", flowArgs("identity" to route.id))
    val user = resource.data as? JSONObject
    val epoch by model.sessionEpoch.collectAsState()
    val action = rememberFlowAction()
    var blocking by remember(route, epoch) { mutableStateOf(false) }
    FlowPage {
        FlowStatus(resource)
        FlowFeedback(action)
        if (user != null) {
            val name = user.flowUser()
            val id = user.flowText("id").ifBlank { route.id }
            val faceUrl = user.flowText("face_url")
            val extendedColors = LocalForumColors.current
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ReadingAvatar(
                            user, model, size = 56.dp,
                            open = if (faceUrl.isNotBlank()) ({ open(Route("media", label = "$name 的头像", id = faceUrl)) }) else null,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    name.ifBlank { "个人资料" },
                                    Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.headlineSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (user.optBoolean("is_online")) {
                                    Surface(
                                        color = extendedColors.successContainer,
                                        shape = RoundedCornerShape(6.dp),
                                    ) {
                                        Text(
                                            "在线",
                                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extendedColors.success,
                                        )
                                    }
                                }
                            }
                            if (id.isNotBlank() && id != name) {
                                Text(
                                    "ID $id",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!own && id.isNotBlank()) {
                            Button(
                                onClick = { open(Route("mailCompose", id = id, target = "send")) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("发私信") }
                            TextButton(
                                onClick = { blocking = true },
                                enabled = !action.busy,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("加入黑名单", color = MaterialTheme.colorScheme.error) }
                        }
                        if (faceUrl.isNotBlank()) {
                            TextButton(
                                onClick = { open(Route("media", label = "$name 的头像", id = faceUrl)) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("查看头像") }
                        }
                    }
                }
            }
        }
        if (own) {
            val entries = listOf(
                Triple("accounts", "账号管理", Icons.Default.AccountCircle),
                Triple("favorites", "收藏版面", Icons.Default.Star),
                Triple("collections", "收藏文章", Icons.Default.Favorite),
                Triple("history", "阅读历史", Icons.AutoMirrored.Filled.List),
                Triple("blacklist", "黑名单", Icons.Default.Warning),
                Triple("settings", "设置", Icons.Default.Settings),
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    entries.forEachIndexed { index, (page, label, icon) ->
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("profile-$page")
                                .clickable { open(Route(page)) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (index < entries.lastIndex) {
                            HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
        if (user != null) FlowProfileDetails(user)
    }
    if (blocking && user != null) {
        val username = user.flowText("id").ifBlank { route.id }
        FlowConfirm("加入黑名单", "将 $username 加入黑名单？", { blocking = false }) {
            action.run {
                model.call("AddBlacklist", flowArgs("username" to username, "generation" to epoch))
                action.notice = "已加入黑名单"
            }
        }
    }
}

@Composable
private fun FlowProfileDetails(user: JSONObject) {
    val fields = buildList {
        add("在线状态" to if (user.optBoolean("is_online")) "在线" else "离线")
        add("注册状态" to if (user.optBoolean("is_register")) "已注册" else "未注册")
        add("是否已关注" to if (user.optBoolean("is_follow")) "是" else "否")
        add("是否为粉丝" to if (user.optBoolean("is_fan")) "是" else "否")
        if (!user.optBoolean("is_hide")) {
            add("上次登录时间" to flowTime(user.optLong("last_login_time")))
            add("最后登录 IP" to user.flowText("last_login_ip"))
        }
        listOf(
            "等级" to "level", "发帖数" to "post_count", "积分" to "score", "生命力" to "life",
            "性别" to "gender", "星座" to "astro", "主页" to "home_page", "QQ" to "qq", "MSN" to "msn",
            "关注数" to "follow_num", "粉丝数" to "fans_num",
        ).forEach { (label, key) -> add(label to user.flowText(key)) }
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                fields.filter { (_, value) -> value.isNotBlank() }.forEach { (label, value) ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.weight(0.4f),
                        )
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.6f),
                        )
                    }
                }
            }
        }
    }
}

private fun flowTime(seconds: Long): String =
    if (seconds <= 0) "" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(seconds * 1000))

@Composable
internal fun FlowHistory(model: ForumViewModel, open: (Route) -> Unit) {
    val history = flowResource(model, "RecentHistory")
    val action = rememberFlowAction()
    val epoch by model.sessionEpoch.collectAsState()
    var clearGeneration by remember(epoch) { mutableStateOf<Int?>(null) }
    val entries = history.data.flowObjects()
    FlowPage {
        TextButton(
            onClick = { clearGeneration = epoch },
            enabled = entries.isNotEmpty() && !action.busy,
            modifier = Modifier.testTag("history-clear"),
        ) { Text("清空最近阅读") }
        FlowStatus(history, entries.isEmpty(), "暂无阅读历史")
        FlowFeedback(action)
        entries.forEach { entry ->
            val board = entry.flowText("Board")
            val id = entry.flowText("ID")
            FlowCard(entry.flowText("Title"), "$board · ${flowTime(entry.optLong("VisitedAt"))}", "history-$id") {
                if (board.isNotBlank() && id.isNotBlank()) open(Route("thread", board = board, id = id))
            }
        }
    }
    clearGeneration?.let { confirmed ->
        FlowConfirm("清空最近阅读", "清空当前账号的最近阅读记录？", { clearGeneration = null }) {
            action.run {
                model.call("ClearHistory", flowArgs("generation" to confirmed))
                history.reload()
            }
        }
    }
}

@Composable
internal fun FlowBlacklist(model: ForumViewModel, open: (Route) -> Unit) {
    val epoch by model.sessionEpoch.collectAsState()
    var page by remember(epoch) { mutableIntStateOf(1) }
    var candidate by remember(epoch) { mutableStateOf("") }
    var removing by remember(epoch) { mutableStateOf<String?>(null) }
    val resource = flowResource(model, "LoadBlacklist", flowArgs("page" to page))
    val action = rememberFlowAction()
    val value = resource.data as? JSONObject ?: JSONObject()
    val users = value.flowObjects("user")
    FlowPage {
        OutlinedTextField(
            value = candidate, onValueChange = { candidate = it }, label = { Text("论坛账号") },
            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("blacklist-username"),
        )
        Button(
            onClick = {
                action.run {
                    model.call("AddBlacklist", flowArgs("username" to candidate.trim(), "generation" to epoch))
                    candidate = ""
                    page = 1
                    resource.reload()
                }
            },
            enabled = candidate.isNotBlank() && !action.busy,
            modifier = Modifier.testTag("blacklist-add"),
        ) { Text("添加至黑名单") }
        FlowStatus(resource, users.isEmpty(), "黑名单为空")
        FlowFeedback(action)
        if (!resource.loading && resource.error.isEmpty()) {
            users.forEach { user ->
                val name = user.flowText("id").ifBlank { user.flowUser() }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open(Route("profile", id = name)) }, modifier = Modifier.weight(1f)) {
                        Text(user.flowUser())
                    }
                    TextButton(
                        onClick = { removing = name }, enabled = name.isNotBlank() && !action.busy,
                        modifier = Modifier.testTag("blacklist-remove-$name"),
                    ) {
                        Text("移除")
                    }
                }
            }
            FlowPager(page, value.flowObject("pagination"), !action.busy) { page = it }
        }
    }
    removing?.let { username ->
        FlowConfirm("移出黑名单", "将 $username 从黑名单移除？", { removing = null }) {
            action.run {
                model.call("RemoveBlacklist", flowArgs("username" to username, "generation" to epoch))
                resource.reload()
            }
        }
    }
}

@Composable
internal fun FlowAccounts(model: ForumViewModel, open: (Route) -> Unit) {
    val resource = flowResource(model, "SavedAccounts")
    val epoch by model.sessionEpoch.collectAsState()
    val action = rememberFlowAction()
    val accounts = resource.data.flowObjects()
    var removing by remember(epoch) { mutableStateOf<JSONObject?>(null) }
    FlowPage {
        Button(
            onClick = { open(Route("login", target = "add-account")) },
            enabled = !action.busy,
            modifier = Modifier.testTag("accounts-add"),
        ) { Text("添加账号") }
        FlowStatus(resource, accounts.isEmpty(), "没有保存的账号")
        FlowFeedback(action)
        accounts.forEach { account ->
            val username = account.flowText("Username")
            val active = account.optBoolean("Active")
            val remembered = account.optBoolean("Remembered")
            val extendedColors = LocalForumColors.current
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(username, style = MaterialTheme.typography.titleMedium)
                        Surface(
                            color = if (active) extendedColors.successContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                when {
                                    active && remembered -> "当前账号"
                                    remembered -> "已保存"
                                    else -> "本次会话"
                                },
                                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) extendedColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!active && remembered) {
                        TextButton(onClick = {
                            action.run {
                                model.call("SwitchAccount", flowArgs("username" to username, "generation" to epoch))
                                model.refreshSession()
                            }
                        }, enabled = !action.busy, modifier = Modifier.testTag("account-switch-$username")) { Text("切换") }
                    }
                    if (remembered) {
                        TextButton(onClick = { removing = account }, enabled = !action.busy) {
                            Text("移除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    removing?.let { account ->
        val username = account.flowText("Username")
        FlowConfirm("移除账号", "移除 $username 的登录凭据？", { removing = null }) {
            action.run {
                model.call("ForgetAccount", flowArgs("username" to username, "generation" to epoch))
                model.refreshSession()
                resource.reload()
            }
        }
    }
}

@Composable
internal fun FlowSettings(model: ForumViewModel, open: (Route) -> Unit = {}) {
    val preferences by model.preferences.collectAsState()
    val aiSettings by model.aiSettings.collectAsState()
    val epoch by model.sessionEpoch.collectAsState()
    val action = rememberFlowAction()
    val context = LocalContext.current
    var clearGeneration by remember(epoch) { mutableStateOf<Int?>(null) }
    var clearCache by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var logout by remember(epoch) { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(model) {
        cacheBytes = model.mediaCacheBytes()
        model.refreshAISettings()
    }
    fun update(name: String, value: Any) {
        action.run {
            model.call("UpdatePreferences", flowArgs(name to value))
            model.refreshPreferences()
            action.notice = "设置已保存"
        }
    }
    val dark = when (preferences.optInt("theme")) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    FlowPage {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("外观", style = MaterialTheme.typography.titleMedium)
                FlowSettingsOptions(
                    listOf(0 to "跟随系统", 1 to "浅色", 2 to "深色"),
                    preferences.optInt("theme"),
                    !action.busy,
                    "settings-theme",
                ) { update("theme", it) }
                Text("配色", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf("byr-blue" to "北邮蓝", "pine" to "松针绿", "plum" to "暮紫", "nailong-yellow" to "奶龙黄")
                    .chunked(2).forEach { options ->
                        FlowSettingsOptions(
                            values = options,
                            selected = preferences.optString("colorScheme", "byr-blue"),
                            enabled = !action.busy,
                            tag = "settings-scheme",
                            swatchOf = { forumSchemeSwatchColor(it, dark) },
                        ) {
                            update("colorScheme", it)
                        }
                    }
                Text("字号", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowSettingsOptions(
                    listOf(0.9 to "小", 1.0 to "标准", 1.15 to "大"),
                    preferences.optDouble("fontScale", 1.0),
                    !action.busy,
                    "settings-font",
                ) { update("fontScale", it) }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val aiConfigured = aiSettings.optBoolean("configured")
            val activeId = aiSettings.optString("activeProvider")
            val activeLabel = when (activeId) {
                "kimi" -> "Kimi"
                "glm" -> "GLM"
                "deepseek" -> "DeepSeek"
                else -> activeId
            }
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("settings-ai-config")
                    .clickable { open(Route("aiSettings", "AI 模型与 API Key")) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AiRobotIcon(tint = MaterialTheme.colorScheme.primary, size = 22.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("AI 模型与 API Key", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (aiConfigured) "已配置 · 当前默认 $activeLabel" else "配置 Kimi、GLM、DeepSeek 密钥与联网搜索",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("使用 IPv6 论坛地址", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "校园网或支持 IPv6 的网络环境可开启",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = preferences.optBoolean("ipv6"),
                    onCheckedChange = { update("ipv6", it) },
                    enabled = !action.busy,
                    modifier = Modifier.testTag("settings-ipv6"),
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("存储与缓存", style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = { clearCache = true },
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-clear-cache"),
                ) {
                    Text(
                        cacheBytes?.let { "清除缓存（%.1f MiB）".format(it / 1048576.0) } ?: "清除缓存",
                        Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TextButton(
                    onClick = { clearGeneration = epoch },
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-clear-history"),
                ) { Text("清空最近阅读", Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("关于 BYR Client", style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = {
                        action.run {
                            val versions = model.flowData("Version", flowArgs("beta" to false)).flowObjects("versions")
                            info = "论坛发布信息" to versions.joinToString("\n\n") {
                                "${it.flowText("version")}\n${it.flowText("changelog")}\n${it.flowText("url")}".trim()
                            }.ifBlank { "暂无发布信息" }
                        }
                    },
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-version"),
                ) { Text("论坛发布信息", Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TextButton(
                    onClick = {
                        action.run {
                            val license = context.assets.open("FONT-LICENSE.txt").bufferedReader().use { it.readText() }
                            info = "字体许可证" to license
                        }
                    },
                    enabled = !action.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("字体许可证", Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
            }
        }
        OutlinedButton(
            onClick = { logout = true },
            enabled = !action.busy,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-logout"),
        ) {
            Text("退出登录", color = MaterialTheme.colorScheme.error)
        }
        FlowFeedback(action)
    }
    clearGeneration?.let { confirmed ->
        FlowConfirm("清空最近阅读", "清空当前账号的最近阅读记录？", { clearGeneration = null }) {
            action.run {
                model.call("ClearHistory", flowArgs("generation" to confirmed))
                action.notice = "已清空最近阅读"
            }
        }
    }
    if (clearCache) {
        FlowConfirm("清除缓存", "删除可重新加载的图片缓存？", { clearCache = false }) {
            action.run {
                model.clearMediaCache()
                cacheBytes = model.mediaCacheBytes()
                action.notice = "已清除缓存"
            }
        }
    }
    if (logout) {
        FlowConfirm("退出登录", "退出当前账号？", { logout = false }) {
            action.run {
                model.call("Logout", flowArgs("generation" to epoch))
                model.refreshSession()
            }
        }
    }
    info?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { info = null },
            title = { Text(title) },
            text = { SelectionContainer(Modifier.verticalScroll(rememberScrollState())) { Text(body) } },
            confirmButton = { TextButton(onClick = { info = null }) { Text("关闭") } },
        )
    }
}

@Composable
private fun <T> FlowSettingsOptions(
    values: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    tag: String,
    swatchOf: ((T) -> Color)? = null,
    update: (T) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { (value, label) ->
            val swatch = swatchOf?.invoke(value)
            FilterChip(
                selected = selected == value,
                onClick = { update(value) },
                leadingIcon = if (swatch != null) ({
                    Box(
                        Modifier.size(14.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    )
                }) else null,
                label = { Text(label) },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-$value"),
            )
        }
    }
}
