package cn.byr.bbs.byrclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun FlowMessages(model: ForumViewModel, open: (Route) -> Unit) {
    var tab by rememberSaveable { mutableStateOf("contacts") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    val operation = when (tab) {
        "contacts" -> "Contacts"
        "reply", "at" -> "LoadRefers"
        else -> "LoadMailbox"
    }
    val keys = flowArgs("kind" to tab, "box" to tab, "page" to page, "size" to 30)
    val resource = flowResource(model, operation, keys)
    val action = rememberFlowAction()
    val epoch by model.sessionEpoch.collectAsState()
    val value = resource.data as? JSONObject ?: JSONObject()
    val entries = when (tab) {
        "contacts" -> resource.data.flowObjects()
        "reply", "at" -> value.flowObjects("article")
        else -> value.flowObjects("mail")
    }
    FlowPage {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("contacts" to "站内信", "reply" to "回复", "at" to "@ 我的").forEach { (key, label) ->
                FilterChip(selected = tab == key || key == "contacts" && tab in setOf("inbox", "outbox"),
                    onClick = { tab = key; page = 1 }, label = { Text(label) },
                    modifier = Modifier.testTag("messages-$key"))
            }
        }
        if (tab in setOf("contacts", "inbox", "outbox")) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { open(Route("mailCompose", target = "send")) }) { Text("写信") }
                TextButton(onClick = { tab = "inbox"; page = 1 }) { Text("收件箱") }
                TextButton(onClick = { tab = "outbox"; page = 1 }) { Text("发件箱") }
            }
        } else {
            TextButton(
                onClick = {
                    action.run {
                        model.call("MarkAllRefersRead", flowArgs("kind" to tab, "generation" to epoch))
                        resource.reload()
                    }
                },
                enabled = !action.busy && !resource.loading,
            ) { Text("全部标为已读") }
        }
        FlowStatus(resource, entries.isEmpty(), "暂无消息")
        FlowFeedback(action)
        if (!resource.loading && resource.error.isEmpty()) {
            entries.forEach { entry ->
                when (tab) {
                    "contacts" -> {
                        val user = entry.flowObject("User")
                        val username = user.flowText("id").ifBlank { user.flowUser() }
                        FlowCard(user.flowUser(), entry.flowText("Preview"), "contact-$username") {
                            if (username.isNotBlank()) open(Route("conversation", id = username, label = user.flowUser()))
                        }
                    }
                    "reply", "at" -> {
                        val title = (if (entry.optBoolean("is_read")) "" else "未读 · ") + entry.flowText("title")
                        FlowCard(title, entry.flowText("board_name"), "refer-${entry.flowText("index")}") {
                            val board = entry.flowText("board_name")
                            val article = entry.flowText("id")
                            val thread = entry.flowText("group_id").ifBlank { article }
                            if (board.isNotBlank() && thread.isNotBlank()) {
                                action.run {
                                    model.call(
                                        "MarkReferRead",
                                        flowArgs("kind" to tab, "index" to entry.flowText("index"), "generation" to epoch),
                                    )
                                    open(Route("thread", title, board, thread, article,
                                        ((entry.optInt("pos") - 1) / 30 + 1).coerceAtLeast(1)))
                                }
                            }
                        }
                    }
                    else -> {
                        val id = entry.flowText("index")
                        FlowCard(entry.flowText("title"), entry.flowObject("user").flowUser(), "mail-$tab-$id") {
                            if (id.isNotBlank()) open(Route("mail", board = tab, id = id))
                        }
                    }
                }
            }
            if (tab != "contacts") FlowPager(page, value.flowObject("pagination"), !action.busy) { page = it }
        }
    }
}

@Composable
internal fun FlowConversation(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val resource = flowResource(model, "Conversation", flowArgs("contact" to route.id))
    val entries = resource.data.flowObjects()
    LazyColumn(
        Modifier.fillMaxSize().testTag("conversation-list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { open(Route("profile", id = route.id)) }) { Text(route.label.ifBlank { route.id }) }
                Button(
                    onClick = { open(Route("mailCompose", id = route.id, target = "send")) },
                    modifier = Modifier.testTag("conversation-send"),
                ) { Text("发私信") }
            }
        }
        item { Column { FlowStatus(resource, entries.isEmpty(), "还没有会话消息") } }
        items(entries.size) { index ->
            val item = entries[index]
            val mail = item.flowObject("Mail")
            val id = mail.flowText("index")
            val outgoing = item.optBoolean("Mine")
            val box = mail.flowText("box_name").takeIf { it == "inbox" || it == "outbox" } ?:
                if (outgoing) "outbox" else "inbox"
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    TextButton(
                        onClick = { open(Route("mail", board = box, id = id)) },
                        enabled = id.isNotBlank(),
                        modifier = Modifier.testTag("conversation-mail-$box-$id"),
                    ) { Text((if (outgoing) "我 · " else "") + mail.flowText("title")) }
                    FlowMessageBody(mail, model, open)
                }
            }
        }
    }
}

@Composable
private fun FlowMessageBody(mail: JSONObject, model: ForumViewModel, open: (Route) -> Unit) {
    val body = mail.flowText("content")
    val parts = flowResource(
        model, "ParseContent", flowArgs("body" to body, "attachments" to mail.optJSONArray("attachment")),
    )
    val parsed = parts.data.flowObjects()
    if (parsed.isEmpty() && body.isNotBlank()) Text(body)
    else ReadingBody(parsed, model, open)
}

@Composable
internal fun FlowMail(route: Route, model: ForumViewModel, open: (Route) -> Unit, back: () -> Unit) {
    val resource = flowResource(model, "ReadMail", flowArgs("box" to route.board, "id" to route.id))
    val action = rememberFlowAction()
    val epoch by model.sessionEpoch.collectAsState()
    val mail = resource.data as? JSONObject
    var deleting by remember { mutableStateOf(false) }
    FlowPage {
        FlowStatus(resource)
        FlowFeedback(action)
        if (mail != null) {
            val user = mail.flowObject("user")
            val author = user.flowText("id")
            val title = mail.flowText("title")
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (author.isNotBlank()) {
                TextButton(onClick = { open(Route("profile", id = author)) }) { Text(user.flowUser()) }
            }
            FlowMessageBody(mail, model, open)
            mail.flowObjects("attachment").flatMap { it.flowObjects("file") }.forEach { attachment ->
                val url = attachment.flowText("url")
                if (url.isNotBlank()) {
                    FlowCard(attachment.flowText("name"), "查看附件") {
                        open(Route("media", label = attachment.flowText("name"), id = url, target = "file"))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (route.board == "inbox") {
                    TextButton(onClick = {
                        open(Route("mailCompose", title, route.board, route.id, "reply"))
                    }) { Text("回复") }
                }
                TextButton(onClick = {
                    open(Route("mailCompose", title, route.board, route.id, "forward"))
                }) { Text("转发") }
                TextButton(onClick = { deleting = true }, enabled = !action.busy) { Text("删除") }
            }
        }
    }
    if (deleting) {
        FlowConfirm("删除站内信", "这封信将从信箱中删除。", { deleting = false }) {
            action.run {
                model.call("DeleteMail", flowArgs("box" to route.board, "id" to route.id, "generation" to epoch))
                back()
            }
        }
    }
}

@Composable
internal fun FlowMailCompose(route: Route, model: ForumViewModel, back: () -> Unit) {
    val mode = route.target.ifBlank { "send" }
    var to by remember(route) { mutableStateOf(route.id.takeIf { mode == "send" }.orEmpty()) }
    var title by remember(route) {
        mutableStateOf(if (mode == "reply" && !route.label.startsWith("Re:", ignoreCase = true)) "Re: ${route.label}" else route.label)
    }
    var body by remember(route) { mutableStateOf("") }
    var outcomeUnknown by remember(route) { mutableStateOf(false) }
    val action = rememberFlowAction()
    val epoch by model.sessionEpoch.collectAsState()
    androidx.activity.compose.BackHandler(enabled = action.busy) {}
    FlowPage {
        if (mode != "reply") {
            OutlinedTextField(
                value = to, onValueChange = { to = it }, label = { Text("收件人") }, enabled = !action.busy,
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("mail-to"),
            )
        }
        if (mode != "forward") {
            OutlinedTextField(
                value = title, onValueChange = { title = it }, label = { Text("标题") }, enabled = !action.busy,
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("mail-title"),
            )
            OutlinedTextField(
                value = body, onValueChange = { body = it }, label = { Text("正文") }, enabled = !action.busy,
                minLines = 5, modifier = Modifier.fillMaxWidth().testTag("mail-content"),
            )
        }
        FlowFeedback(action)
        if (outcomeUnknown) Text("请先在发件箱核实是否已经发送。", color = MaterialTheme.colorScheme.error)
        Button(
            onClick = {
                action.run {
                    val args = flowArgs("generation" to epoch)
                    try {
                        when (mode) {
                            "reply" -> model.call("ReplyMail", args.put("box", route.board).put("id", route.id)
                                .put("title", title).put("content", body))
                            "forward" -> model.call("ForwardMail", args.put("box", route.board).put("id", route.id)
                                .put("target", to.trim()))
                            else -> model.call("SendMail", args.put("to", to.trim()).put("title", title)
                                .put("content", body))
                        }
                    } catch (failure: ForumException) {
                        if (failure.code == "commit_unknown") outcomeUnknown = true
                        throw failure
                    }
                    if (model.sessionEpoch.value == epoch) back()
                }
            },
            enabled = !action.busy && !outcomeUnknown && (mode == "reply" || to.isNotBlank()) &&
                (mode == "forward" || title.isNotBlank() && body.isNotBlank()),
            modifier = Modifier.testTag("mail-send"),
        ) { Text(if (mode == "forward") "转发" else "发送") }
    }
}
