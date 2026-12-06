package cn.byr.bbs.byrclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    LazyColumn(Modifier.fillMaxSize().testTag("messages-list")) {
        item("filters") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("contacts" to "站内信", "reply" to "回复", "at" to "@ 我的").forEach { (key, label) ->
                    FilterChip(selected = tab == key || key == "contacts" && tab in setOf("inbox", "outbox"),
                        onClick = { tab = key; page = 1 }, label = { Text(label) },
                        modifier = Modifier.testTag("messages-$key"))
                }
            }
        }
        item("actions") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tab in setOf("contacts", "inbox", "outbox")) {
                    TextButton(onClick = { open(Route("mailCompose", target = "send")) }) { Text("写信") }
                    TextButton(onClick = { tab = "inbox"; page = 1 }) { Text("收件箱") }
                    TextButton(onClick = { tab = "outbox"; page = 1 }) { Text("发件箱") }
                } else {
                    TextButton(
                        onClick = {
                            action.run {
                                model.call("MarkAllRefersRead", flowArgs("kind" to tab, "generation" to epoch))
                                resource.reload()
                            }
                        },
                        enabled = !action.busy && !resource.loading,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) { Text("全部标为已读") }
                }
            }
        }
        item("status") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                FlowStatus(resource, entries.isEmpty(), "暂无消息")
                FlowFeedback(action)
            }
        }
        if (!resource.loading && resource.error.isEmpty()) {
            when (tab) {
                "contacts" -> itemsIndexed(entries, key = { index, entry ->
                    entry.flowObject("User").flowText("id").takeIf(String::isNotBlank)?.let { "contact-$it" }
                        ?: "contact-$index"
                }) { _, entry ->
                    val user = entry.flowObject("User")
                    val username = user.flowText("id").ifBlank { user.flowUser() }
                    FlowMessageRow(
                        title = user.flowUser(),
                        preview = entry.flowText("Preview"),
                        time = entry.optLong("Time"),
                        tag = "contact-$username",
                    ) {
                        if (username.isNotBlank()) open(Route("conversation", id = username, label = user.flowUser()))
                    }
                }
                "reply", "at" -> itemsIndexed(entries, key = { index, entry ->
                    entry.flowText("index").takeIf(String::isNotBlank)?.let { "refer-$tab-$it" } ?: "refer-$tab-$index"
                }) { _, entry ->
                    val title = entry.flowText("title")
                    FlowMessageRow(
                        title = title,
                        preview = entry.flowText("board_name"),
                        time = entry.optLong("time"),
                        unread = !entry.optBoolean("is_read"),
                        tag = "refer-${entry.flowText("index")}",
                    ) {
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
                else -> itemsIndexed(entries, key = { index, entry ->
                    entry.flowText("index").takeIf(String::isNotBlank)?.let { "mail-$tab-$it" } ?: "mail-$tab-$index"
                }) { _, entry ->
                    val id = entry.flowText("index")
                    FlowMessageRow(
                        title = entry.flowText("title").ifBlank { "无标题" },
                        preview = entry.flowObject("user").flowUser(),
                        time = entry.optLong("post_time"),
                        unread = !entry.optBoolean("is_read", true),
                        tag = "mail-$tab-$id",
                    ) {
                        if (id.isNotBlank()) open(Route("mail", board = tab, id = id))
                    }
                }
            }
            if (tab != "contacts") item("pager") {
                FlowPager(page, value.flowObject("pagination"), !action.busy) { page = it }
            }
        }
    }
}

/**
 * Dense two-line list row: name/title with an optional time on the right, then
 * a single-line preview. 48dp minimum height keeps the touch target while the
 * divider replaces the previous full-width card.
 */
@Composable
private fun FlowMessageRow(
    title: String,
    preview: String,
    time: Long = 0L,
    unread: Boolean = false,
    tag: String,
    onClick: () -> Unit,
) {
    val stamp = if (time > 0L) readingDate(time.toString()) else ""
    Column(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).testTag(tag).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (unread) {
                Text(
                    "•",
                    Modifier.padding(end = 6.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                title.ifBlank { "无标题" },
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (stamp.isNotBlank()) {
                Text(
                    stamp, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
        if (preview.isNotBlank()) {
            Text(
                preview,
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun FlowConversation(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val resource = flowResource(model, "Conversation", flowArgs("contact" to route.id))
    val entries = resource.data.flowObjects()
    LazyColumn(
        Modifier.fillMaxSize().testTag("conversation-list"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item("header") {
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { open(Route("profile", id = route.id)) }, modifier = Modifier.weight(1f)) {
                    Text(route.label.ifBlank { route.id }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = { open(Route("mailCompose", id = route.id, target = "send")) },
                    modifier = Modifier.testTag("conversation-send"),
                ) { Text("发私信") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        item("status") { Column { FlowStatus(resource, entries.isEmpty(), "还没有会话消息") } }
        itemsIndexed(entries, key = { index, item ->
            val mail = item.flowObject("Mail")
            val box = mail.flowText("box_name").takeIf { it == "inbox" || it == "outbox" }
                ?: if (item.optBoolean("Mine")) "outbox" else "inbox"
            mail.flowText("index").takeIf(String::isNotBlank)?.let { "$box-$it" } ?: "message-$box-$index"
        }) { _, item ->
            val mail = item.flowObject("Mail")
            val id = mail.flowText("index")
            val outgoing = item.optBoolean("Mine")
            val box = mail.flowText("box_name").takeIf { it == "inbox" || it == "outbox" } ?:
                if (outgoing) "outbox" else "inbox"
            FlowMessageBubble(
                title = (if (outgoing) "我 · " else "") + mail.flowText("title"),
                time = mail.optLong("post_time"),
                outgoing = outgoing,
                onOpen = if (id.isBlank()) null else ({ open(Route("mail", board = box, id = id)) }),
                openTag = "conversation-mail-$box-$id",
            ) { FlowMessageBody(mail, model, open) }
        }
    }
}

/**
 * Chat bubble mirroring the reference client: mine on the right, theirs on the
 * left, short content hugging its text, long content capped at 72% of the
 * available width (440dp ceiling). The title row is the single-mail entry and
 * the timestamp is secondary.
 */
@Composable
private fun FlowMessageBubble(
    title: String,
    time: Long,
    outgoing: Boolean,
    onOpen: (() -> Unit)?,
    openTag: String,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val bubbleWidth = (maxWidth * .72f).coerceAtMost(440.dp)
        val container = if (outgoing) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        val foreground = if (outgoing) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start,
        ) {
            Surface(
                color = container,
                contentColor = foreground,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.widthIn(max = bubbleWidth),
            ) {
                Column(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        Modifier.defaultMinSize(minHeight = 48.dp)
                            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
                            .testTag(openTag),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            title.ifBlank { "无标题" },
                            style = MaterialTheme.typography.labelMedium,
                            color = foreground.copy(alpha = .75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    content()
                    val stamp = if (time > 0L) readingDate(time.toString()) else ""
                    if (stamp.isNotBlank()) {
                        Text(
                            stamp,
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = .7f),
                        )
                    }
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
