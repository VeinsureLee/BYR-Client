package cn.byr.bbs.byrclient

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun FlowScreen(route: Route, model: ForumViewModel, open: (Route) -> Unit, back: () -> Unit) {
    when (route.page) {
        "compose" -> FlowCompose(route, model, open, back)
        "messages" -> FlowMessages(model, open)
        "conversation" -> FlowConversation(route, model, open)
        "mail" -> FlowMail(route, model, open, back)
        "mailCompose" -> FlowMailCompose(route, model, back)
        "profile" -> FlowProfile(route, model, open)
        "settings" -> FlowSettings(model, open)
        "aiSettings" -> FlowAISettings(model, open)
        "aiMemory" -> FlowAIMemory(model)
        "aiChat" -> FlowAIChatScreen(route, model, open)
        "aiHistory" -> FlowAIHistory(model, open)
        "history" -> FlowHistory(model, open)
        "blacklist" -> FlowBlacklist(model, open)
        "accounts" -> FlowAccounts(model, open)
    }
}

internal fun flowArgs(vararg values: Pair<String, Any?>): JSONObject =
    JSONObject().apply { values.forEach { (key, value) -> put(key, value) } }

internal fun Any?.flowObjects(key: String = ""): List<JSONObject> {
    val array = when (this) {
        is JSONObject -> optJSONArray(key)
        is JSONArray -> this
        else -> null
    } ?: return emptyList()
    return List(array.length()) { array.optJSONObject(it) }.filterNotNull()
}

internal fun JSONObject.flowObject(key: String): JSONObject = optJSONObject(key) ?: JSONObject()

internal fun JSONObject.flowText(key: String): String =
    if (isNull(key)) "" else optString(key)

internal fun JSONObject.flowUser(): String = flowText("user_name").ifBlank { flowText("id") }

internal suspend fun ForumViewModel.flowData(operation: String, args: JSONObject = JSONObject()): Any? =
    call(operation, args).opt("data")

internal class FlowAction(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
    var notice by mutableStateOf("")

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        notice = ""
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.e("ByrFlow", "action failed")
                error = failure.message ?: "操作未完成"
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberFlowAction(): FlowAction {
    val scope = rememberCoroutineScope()
    return remember(scope) { FlowAction(scope) }
}

internal class FlowResource {
    var data by mutableStateOf<Any?>(null)
    var loading by mutableStateOf(true)
    var error by mutableStateOf("")
    var revision by mutableStateOf(0)
        private set

    fun reload() { revision++ }
}

@Composable
internal fun flowResource(model: ForumViewModel, operation: String, args: JSONObject = JSONObject()): FlowResource {
    val epoch by model.sessionEpoch.collectAsState()
    val params = args.toString()
    val resource = remember(epoch, operation, params) { FlowResource() }
    LaunchedEffect(resource, params, resource.revision) {
        resource.loading = true
        resource.error = ""
        try {
            resource.data = model.flowData(operation, args)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            resource.error = failure.message ?: "加载失败"
        } finally {
            resource.loading = false
        }
    }
    return resource
}

@Composable
internal fun FlowStatus(resource: FlowResource, empty: Boolean = false, emptyText: String = "暂无内容") {
    if (resource.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (resource.error.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    resource.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).testTag("flow-error"),
                )
                TextButton(onClick = resource::reload) { Text("重试") }
            }
        }
    } else if (!resource.loading && empty) {
        ReadingEmpty(emptyText)
    }
}

@Composable
internal fun FlowFeedback(action: FlowAction) {
    val extendedColors = LocalForumColors.current
    if (action.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (action.error.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(action.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (action.notice.isNotEmpty()) {
        Surface(
            color = extendedColors.successContainer,
            contentColor = extendedColors.success,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(action.notice, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun FlowPage(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
internal fun FlowCard(title: String, subtitle: String = "", tag: String = "", onClick: () -> Unit) {
    OutlinedCard(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag(tag.ifBlank { title }),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun FlowPager(page: Int, pagination: JSONObject, enabled: Boolean, onPage: (Int) -> Unit) {
    val pages = pagination.optInt("page_all_count")
    if (page <= 1 && pages <= 1) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onPage(page - 1) }, enabled = enabled && page > 1) { Text("上一页") }
        TextButton(onClick = { onPage(page + 1) }, enabled = enabled && (pages == 0 || page < pages)) {
            Text(if (pages > 0) "下一页（$page / $pages）" else "下一页")
        }
    }
}

@Composable
internal fun FlowConfirm(title: String, description: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(description) },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = { dismiss(); confirm() }) { Text("确认") }
        },
    )
}
