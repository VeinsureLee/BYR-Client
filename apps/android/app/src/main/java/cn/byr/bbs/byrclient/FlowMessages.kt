package cn.byr.bbs.byrclient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextAlign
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
                        leading = { ReadingAvatar(user, model, size = 40.dp, open = null) },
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
                        leading = { ReadingAvatar(entry.flowObject("user"), model, size = 40.dp, open = null) },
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
 * Dense two-line list row: an optional leading avatar, name/title with an
 * optional time on the right, then a single-line preview. 48dp minimum height
 * keeps the touch target while the divider replaces the previous full-width
 * card.
 */
@Composable
private fun FlowMessageRow(
    title: String,
    preview: String,
    time: Long = 0L,
    unread: Boolean = false,
    tag: String,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val stamp = if (time > 0L) readingDate(time.toString()) else ""
    Column(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).testTag(tag).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                Box(Modifier.padding(end = 12.dp)) { leading() }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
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
        }
    }
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun FlowConversation(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val resource = flowResource(model, "Conversation", flowArgs("contact" to route.id))
    val entries = resource.data.flowObjects()
    val epoch by model.sessionEpoch.collectAsState()
    LazyColumn(
        Modifier.fillMaxSize().testTag("conversation-list"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item("header") {
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp),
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
            val user = mail.flowObject("user")
            val id = mail.flowText("index")
            val outgoing = item.optBoolean("Mine")
            val box = mail.flowText("box_name").takeIf { it == "inbox" || it == "outbox" } ?:
                if (outgoing) "outbox" else "inbox"
            FlowMessageBubble(
                title = (if (outgoing) "我 · " else "") + mail.flowText("title"),
                time = mail.optLong("post_time"),
                outgoing = outgoing,
                avatar = if (outgoing) null else ({ ReadingAvatar(user, model, size = 32.dp, open = null) }),
                onOpen = if (id.isBlank()) null else ({ open(Route("mail", board = box, id = id)) }),
                openTag = "conversation-mail-$box-$id",
            ) { FlowMessagePreview(mail, box, id, epoch, model, open) }
        }
    }
}

/**
 * Dense chat bubble mirroring the reference client: mine on the right, theirs on
 * the left with the sender's avatar. The subject is one small line hugging the
 * top of the body and the time one small right-aligned line below it, so the
 * body itself carries the 48dp touch target and the whole bubble opens the
 * single mail. Long content is capped at 72% of the available width (440dp
 * ceiling); short content still hugs its text.
 */
@Composable
private fun FlowMessageBubble(
    title: String,
    time: Long,
    outgoing: Boolean,
    avatar: (@Composable () -> Unit)?,
    onOpen: (() -> Unit)?,
    openTag: String,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gutter = if (avatar != null) 40.dp else 0.dp
        val bubbleWidth = ((maxWidth * .72f).coerceAtMost(440.dp) - gutter).coerceAtLeast(120.dp)
        val container = if (outgoing) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        val foreground = if (outgoing) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface
        val stamp = if (time > 0L) readingDate(time.toString()) else ""
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top,
        ) {
            if (avatar != null) Box(Modifier.padding(end = 8.dp)) { avatar() }
            Surface(
                color = container,
                contentColor = foreground,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.widthIn(max = bubbleWidth)
                    .defaultMinSize(minHeight = 48.dp)
                    .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
                    .testTag(openTag),
            ) {
                Column(
                    Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        title.ifBlank { "无标题" },
                        style = MaterialTheme.typography.labelSmall,
                        color = foreground.copy(alpha = .75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    content()
                    if (stamp.isNotBlank()) {
                        Text(
                            stamp,
                            Modifier.align(Alignment.End).padding(top = 1.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = .72f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Text of the body that the reader can actually see: plain text, emoji and link
 * labels keep their paragraph breaks, while images and attachments are ignored.
 * Collapsing is decided from this text alone, so a short caption that carries a
 * large image or a long URL does not push the mail into its folded state. The
 * surrounding blank lines are dropped first: the bubble supplies its own gap,
 * so leading or trailing newlines in the markup showed up as an uneven blank
 * line between otherwise identical replies.
 */
private fun messageVisibleText(parts: List<JSONObject>): String = buildString {
    for (part in parts) {
        when (part.optInt("Kind")) {
            0, 3, 4 -> append(part.flowText("Text"))
        }
    }
}.trim('\n', '\r')

/**
 * The body is parsed once and shared by the normal render and the length
 * decision. Only mail whose visible text exceeds 180 characters or five
 * non-empty lines folds to three lines; short text, attachment-only mail and a
 * short caption plus attachment render in full. The expanded state is keyed by
 * box + mail id + session epoch so it is remembered per mail and never leaks
 * across accounts. [collapsedAttachments] is only emitted while folded: the
 * full [ReadingBody] already renders every attachment through ParseContent, so
 * rendering the slot there would duplicate them.
 */
@Composable
private fun FlowMessagePreview(
    mail: JSONObject,
    box: String,
    id: String,
    epoch: Int,
    model: ForumViewModel,
    open: (Route) -> Unit,
    collapsedAttachments: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
) {
    val body = mail.flowText("content")
    val parts = flowResource(
        model, "ParseContent", flowArgs("body" to body, "attachments" to mail.optJSONArray("attachment")),
    )
    val parsed = parts.data.flowObjects()
    val visible = messageVisibleText(parsed)
    val long = visible.length > 180 || visible.lineSequence().count { it.isNotBlank() } >= 5
    var expanded by rememberSaveable(box, id, epoch) { mutableStateOf(false) }
    when {
        parts.loading && parsed.isEmpty() -> Text("…", style = MaterialTheme.typography.bodyMedium)
        parts.error.isNotEmpty() && parsed.isEmpty() ->
            Text(parts.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        parsed.isEmpty() -> Text(body.ifBlank { "（无正文）" }, style = MaterialTheme.typography.bodyMedium)
        long && !expanded -> {
            Text(
                visible.ifBlank { "（无正文）" },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            collapsedAttachments()
        }
        // The same body renderer as a thread floor, but with the tighter
        // paragraph gap a chat bubble wants: 4dp keeps the reply compact while
        // still separating the visible blocks.
        else -> ReadingBody(parsed, model, open, paragraphSpacing = 4.dp)
    }
    // The detail page passes the timestamp as [footer] so it hugs the body; the
    // fold toggle follows it rather than separating it from the text.
    footer()
    if (long) {
        Text(
            if (expanded) "收起" else "展开全文",
            Modifier.clickable { expanded = !expanded }.padding(vertical = 2.dp)
                .testTag("mail-preview-toggle-$box-$id"),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
internal fun FlowMail(route: Route, model: ForumViewModel, open: (Route) -> Unit, back: () -> Unit) {
    val resource = flowResource(model, "ReadMail", flowArgs("box" to route.board, "id" to route.id))
    val action = rememberFlowAction()
    val epoch by model.sessionEpoch.collectAsState()
    val mail = resource.data as? JSONObject
    var deleting by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FlowStatus(resource)
        FlowFeedback(action)
        if (mail != null) {
            val user = mail.flowObject("user")
            val author = user.flowText("id")
            val title = mail.flowText("title")
            val stamp = mail.optLong("post_time").takeIf { it > 0L }?.let { readingDate(it.toString()) }.orEmpty()
            // A single compact column keeps the subject tight above the body and
            // the time tight underneath it, instead of FlowPage's section gaps.
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ReadingAvatar(
                        user, model, size = 24.dp,
                        open = if (author.isNotBlank()) ({ open(Route("profile", id = author)) }) else null,
                    )
                    if (author.isNotBlank()) {
                        Text(
                            user.flowUser(),
                            Modifier.padding(start = 8.dp).clickable { open(Route("profile", id = author)) },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    title.ifBlank { "无标题" },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val files = mail.flowObjects("attachment").flatMap { it.flowObjects("file") }
                    .mapNotNull { file -> file.flowText("url").takeIf(String::isNotBlank)?.let { it to file } }
                val collapsedAttachments: @Composable () -> Unit = {
                    if (files.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            files.forEach { (url, file) ->
                                FlowCard(file.flowText("name"), "查看附件") {
                                    open(Route("media", label = file.flowText("name"), id = url, target = "file"))
                                }
                            }
                        }
                    }
                }
                FlowMessagePreview(
                    mail, route.board, route.id, epoch, model, open, collapsedAttachments,
                    footer = {
                        if (stamp.isNotBlank()) {
                            Text(
                                stamp,
                                Modifier.fillMaxWidth().padding(top = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                            )
                        }
                    },
                )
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
