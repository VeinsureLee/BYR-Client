package cn.byr.bbs.byrclient

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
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
    var pullRefreshing by remember { mutableStateOf(false) }
    val doRefresh: () -> Unit = {
        if (!resource.loading) {
            pullRefreshing = true
            resource.reload()
        }
    }
    LaunchedEffect(pullRefreshing, resource.loading) {
        if (pullRefreshing && !resource.loading) pullRefreshing = false
    }
    ReadingToolbarRefresh(Route("messages", "消息"), enabled = !resource.loading, onRefresh = doRefresh)
    val action = rememberFlowAction()
    val epoch by model.sessionEpoch.collectAsState()
    val value = resource.data as? JSONObject ?: JSONObject()
    val entries = when (tab) {
        "contacts" -> resource.data.flowObjects()
        "reply", "at" -> value.flowObjects("article")
        else -> value.flowObjects("mail")
    }
    PullToRefreshBox(
        isRefreshing = pullRefreshing && resource.loading,
        onRefresh = doRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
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
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (tab in setOf("contacts", "inbox", "outbox")) {
                        TextButton(
                            onClick = { open(Route("mailCompose", target = "send")) },
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.padding(end = 4.dp).size(16.dp))
                            Text("写信", fontWeight = FontWeight.Medium)
                        }
                        listOf("inbox" to "收件箱", "outbox" to "发件箱").forEach { (boxKey, boxLabel) ->
                            val active = tab == boxKey
                            TextButton(
                                onClick = { tab = boxKey; page = 1 },
                                colors = if (active) {
                                    ButtonDefaults.textButtonColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                } else {
                                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) { Text(boxLabel, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal) }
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
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) { Text("全部标为已读") }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            item("status") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (!pullRefreshing || !resource.loading) {
                        FlowStatus(resource, entries.isEmpty(), "暂无消息")
                    }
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
                        val canOpenProfile = username.isNotBlank() && !username.startsWith("IWhisper")
                        FlowMessageRow(
                            title = user.flowUser(),
                            preview = entry.flowText("Preview"),
                            time = entry.optLong("Time"),
                            tag = "contact-$username",
                            leading = {
                                ReadingAvatar(
                                    user, model, size = 40.dp,
                                    open = if (canOpenProfile) ({ open(Route("profile", user.flowUser(), id = username)) }) else null,
                                )
                            },
                        ) {
                            if (username.isNotBlank()) open(Route("conversation", id = username, label = user.flowUser()))
                        }
                    }
                    "reply", "at" -> itemsIndexed(entries, key = { index, entry ->
                        entry.flowText("index").takeIf(String::isNotBlank)?.let { "refer-$tab-$it" } ?: "refer-$tab-$index"
                    }) { _, entry ->
                        val title = entry.flowText("title")
                        val referUser = entry.flowObject("user")
                        val referUserId = referUser.flowText("id")
                        val canOpenReferUser = referUserId.isNotBlank() && !referUserId.startsWith("IWhisper")
                        val boardDesc = entry.flowText("board_name")
                        val previewLine = listOf(referUser.flowUser(), boardDesc).filter(String::isNotBlank).joinToString(" · ")
                        FlowMessageRow(
                            title = title,
                            preview = previewLine,
                            time = entry.optLong("time"),
                            unread = !entry.optBoolean("is_read"),
                            tag = "refer-${entry.flowText("index")}",
                            leading = if (referUserId.isNotBlank()) ({
                                ReadingAvatar(
                                    referUser, model, size = 38.dp,
                                    open = if (canOpenReferUser) ({ open(Route("profile", referUser.flowUser(), id = referUserId)) }) else null,
                                )
                            }) else null,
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
                        val mailUser = entry.flowObject("user")
                        val mailUserId = mailUser.flowText("id")
                        val canOpenMailUser = mailUserId.isNotBlank() && !mailUserId.startsWith("IWhisper")
                        FlowMessageRow(
                            title = entry.flowText("title").ifBlank { "无标题" },
                            preview = mailUser.flowUser(),
                            time = entry.optLong("post_time"),
                            unread = !entry.optBoolean("is_read", true),
                            tag = "mail-$tab-$id",
                            leading = {
                                ReadingAvatar(
                                    mailUser, model, size = 40.dp,
                                    open = if (canOpenMailUser) ({ open(Route("profile", mailUser.flowUser(), id = mailUserId)) }) else null,
                                )
                            },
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
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp)
            .background(MaterialTheme.colorScheme.surface)
            .testTag(tag).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                Box(Modifier.padding(end = 12.dp)) { leading() }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (unread) {
                        Box(
                            Modifier.padding(end = 6.dp).size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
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

private fun conversationEntryKey(index: Int, item: JSONObject): String {
    val mail = item.flowObject("Mail")
    val box = mail.flowText("box_name").takeIf { it == "inbox" || it == "outbox" }
        ?: if (item.optBoolean("Mine")) "outbox" else "inbox"
    return mail.flowText("index").takeIf(String::isNotBlank)?.let { "$box-$it" } ?: "message-$box-$index"
}

/**
 * The server writes a default subject itself when the composer leaves it
 * empty: 「【来自<用户名>的站内信】」. A quick message must not smuggle the
 * first line of the body (or a raw `[em1]` token) into that slot, so this
 * predicate lets the bubble treat both the placeholder and the server-written
 * auto subject as "no visible subject".
 */
private fun isAutoMailTitle(title: String): Boolean {
    val trimmed = title.trim()
    return trimmed.isEmpty() ||
        trimmed == "没主题" || trimmed == "无主题" || trimmed == "无标题" ||
        (trimmed.startsWith("【来自") && trimmed.endsWith("的站内信】") &&
            trimmed.length > "【来自的站内信】".length)
}

/**
 * The official client's quick-send subject: a standard placeholder naming the
 * sender. Sending an empty title instead makes the server fill in 「没主题」,
 * which then shows up as a real subject on both peers; this form is what the
 * other client recognises and hides. An unknown sender falls back to an empty
 * title (the server's own placeholder is still hidden by [isAutoMailTitle]).
 */
private fun autoQuickMailTitle(sender: String): String {
    val name = sender.trim()
    return if (name.isNotEmpty()) "【来自${name}的站内信】" else ""
}

/** One emoji category: a label under the panel header and its gif names. */
internal data class EmojiGroup(val label: String, val items: List<String>)

/**
 * Every emoji packed into `assets/em` (synced from `core/resources/em`),
 * bucketed into the four families the reference client shows. The prefix is
 * the family; after it comes the base number and an optional `r` suffix
 * (`emb6`, `emb6r`), so the sort key is (number, suffix) and `em2` lands
 * before `em10`.
 */
internal fun loadForumEmojiGroups(context: Context): List<EmojiGroup> {
    val names = context.assets.list("em").orEmpty()
        .filter { it.endsWith(".gif", ignoreCase = true) }
    // `emb6r` shares its number with `emb6`, so (number, suffix) sorts the `r`
    // variant right after its base and keeps `em2` ahead of `em10`.
    fun sortKeys(name: String): Pair<Int, String> {
        val digits = name.substringBeforeLast('.').dropWhile(Char::isLetter)
        return (digits.takeWhile(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE) to
            digits.dropWhile(Char::isDigit)
    }
    return listOf("em" to "经典", "ema" to "悠嘻猴", "emb" to "兔斯基", "emc" to "洋葱头")
        .map { (prefix, label) ->
            // `em` is a prefix of `ema`/`emb`/`emc`, so the char after the
            // prefix must be a digit to keep each family in its own bucket.
            val items = names
                .filter { it.startsWith(prefix) && it.getOrNull(prefix.length)?.isDigit() == true }
                .map { it to sortKeys(it) }
                .sortedWith(compareBy({ it.second.first }, { it.second.second }))
                .map { it.first }
            EmojiGroup(label, items)
        }
        .filter { it.items.isNotEmpty() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FlowConversation(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val resource = flowResource(model, "Conversation", flowArgs("contact" to route.id))
    val selfResource = flowResource(model, "Self")
    val selfUser = selfResource.data as? JSONObject ?: JSONObject()
    val entries = resource.data.flowObjects()
    val epoch by model.sessionEpoch.collectAsState()
    val listState = rememberLazyListState()
    var draft by rememberSaveable(route.id, epoch, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    var showEmoji by remember(route.id, epoch) { mutableStateOf(false) }
    var emojiGroup by remember(route.id, epoch) { mutableIntStateOf(0) }
    val context = LocalContext.current
    // The asset listing is read once per screen, never per frame.
    val emojiGroups = remember(context) { loadForumEmojiGroups(context) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val view = LocalView.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var inputFocused by remember(route.id, epoch) { mutableStateOf(false) }
    var hadIme by remember(route.id, epoch) { mutableStateOf(false) }
    var sendUnknown by remember(route.id, epoch) { mutableStateOf(false) }
    var unknownAtRevision by remember(route.id, epoch) { mutableIntStateOf(-1) }
    val sendAction = rememberFlowAction()
    // The keyboard owns the bottom of the screen whenever it is up, so the
    // emoji panel yields to it instead of stacking above a squeezed thread.
    // The trailing leg also releases focus when the IME goes away through the
    // system keyboard's own button, so the field does not stay stuck focused.
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            showEmoji = false
            hadIme = true
        } else if (hadIme) {
            hadIme = false
            focusManager.clearFocus(force = true)
        }
    }
    // One exit for keyboard and emoji panel alike: collapsing focus alone can
    // leave the IME sliding out on a field that still owns the window inset.
    fun dismissComposer() {
        showEmoji = false
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }
    // Compose dispatches BackHandlers last-registered-first, so this must stay
    // above the busy guard: a quick send still blocks back, while an open panel
    // or a focused field collapses on its own before the route is popped.
    androidx.activity.compose.BackHandler(enabled = showEmoji || inputFocused) { dismissComposer() }
    androidx.activity.compose.BackHandler(enabled = sendAction.busy) {}

    var pullRefreshing by remember { mutableStateOf(false) }
    val doRefresh: () -> Unit = {
        if (!resource.loading) {
            pullRefreshing = true
            resource.reload()
        }
    }
    LaunchedEffect(pullRefreshing, resource.loading) {
        if (pullRefreshing && !resource.loading) pullRefreshing = false
    }
    // Keep profile and titled-mail entry compactly in the top-right AppBar next
    // to refresh so the chat list gets full vertical height without a middle strip.
    ReadingToolbarExtra(route) {
        if (route.id.isNotBlank()) {
            IconButton(
                onClick = {
                    dismissComposer()
                    open(Route("profile", label = route.label.ifBlank { route.id }, id = route.id))
                },
                modifier = Modifier.testTag("conversation-profile"),
            ) {
                Icon(Icons.Default.Person, contentDescription = "查看资料")
            }
            IconButton(
                onClick = {
                    dismissComposer()
                    open(Route("mailCompose", id = route.id, target = "send"))
                },
                modifier = Modifier.testTag("conversation-send"),
            ) {
                Icon(Icons.Default.Edit, contentDescription = "带标题写信")
            }
        }
    }
    ReadingToolbarRefresh(route, enabled = !resource.loading, onRefresh = doRefresh)

    val lastKey = entries.lastOrNull()?.let { conversationEntryKey(entries.lastIndex, it) }
    var lastScrolledKey by remember(route.id, epoch) { mutableStateOf<String?>(null) }
    LaunchedEffect(lastKey, resource.loading) {
        if (!resource.loading && lastKey != null && lastKey != lastScrolledKey && entries.isNotEmpty()) {
            listState.scrollToItem(entries.lastIndex)
            lastScrolledKey = lastKey
        }
    }
    LaunchedEffect(resource.revision, resource.loading, resource.error) {
        if (sendUnknown && resource.revision > unknownAtRevision && !resource.loading && resource.error.isEmpty()) {
            sendUnknown = false
            sendAction.error = ""
        }
    }

    fun submitQuickSend() {
        if (sendAction.busy || sendUnknown || draft.text.isBlank()) return
        sendAction.run {
            val text = draft.text
            // An empty subject makes the server store its own 「没主题」, which
            // then reads as a real subject on both peers. Send the standard
            // placeholder naming this account instead; both clients recognise
            // it as "no subject" and keep the bubble body-only.
            val sender = selfUser.flowText("id").ifBlank { model.username.value }.trim()
            try {
                model.call(
                    "SendMail",
                    flowArgs(
                        "to" to route.id,
                        "title" to autoQuickMailTitle(sender),
                        "content" to text,
                        "generation" to epoch,
                    ),
                )
            } catch (failure: ForumException) {
                if (failure.code == "commit_unknown") {
                    unknownAtRevision = resource.revision
                    sendUnknown = true
                }
                throw failure
            }
            if (model.sessionEpoch.value == epoch) {
                draft = TextFieldValue("")
                showEmoji = false
                resource.reload()
            }
        }
    }

    // Tapping dead space or starting to scroll should tuck the composer away,
    // so the gesture handlers below read these through [rememberUpdatedState]
    // instead of capturing the values of the first composition.
    val composerOpen = showEmoji || imeVisible || inputFocused
    val isComposerOpen by rememberUpdatedState(composerOpen)
    val onDismissComposer by rememberUpdatedState(::dismissComposer)
    // Secondary guard for a fling whose finger already lifted, or a drag that
    // began on a bubble and was claimed there.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) onDismissComposer()
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!isComposerOpen) return@awaitEachGesture
                    var dragged = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.size > 1) break
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            if (!dragged && change != null && !change.isConsumed) {
                                change.consume()
                                onDismissComposer()
                            }
                            break
                        }
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            dragged = true
                            onDismissComposer()
                            break
                        }
                    }
                }
            },
        ) {
            if ((!pullRefreshing && resource.loading) || resource.error.isNotEmpty() || entries.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    FlowStatus(resource, entries.isEmpty(), "还没有会话消息")
                }
            }
            PullToRefreshBox(
                isRefreshing = pullRefreshing && resource.loading,
                onRefresh = doRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                LazyColumn(
                    Modifier.fillMaxSize().testTag("conversation-list"),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(entries, key = ::conversationEntryKey) { _, item ->
                        val mail = item.flowObject("Mail")
                        val user = mail.flowObject("user")
                        val id = mail.flowText("index")
                        val outgoing = item.optBoolean("Mine")
                        val box = mail.flowText("box_name").takeIf { it == "inbox" || it == "outbox" } ?:
                            if (outgoing) "outbox" else "inbox"
                        val rawTitle = mail.flowText("title").trim()
                        val peerId = user.flowText("id").ifBlank { route.id }
                        val peerLabel = user.flowUser().ifBlank { route.label.ifBlank { peerId } }
                        FlowMessageBubble(
                            title = if (isAutoMailTitle(rawTitle)) "" else (if (outgoing) "我 · " else "") + rawTitle,
                            time = mail.optLong("post_time"),
                            outgoing = outgoing,
                            avatar = if (outgoing) null else ({
                                ReadingAvatar(
                                    user, model, size = 36.dp,
                                    open = if (peerId.isNotBlank() && !peerId.startsWith("IWhisper")) ({
                                        dismissComposer()
                                        open(Route("profile", label = peerLabel, id = peerId))
                                    }) else null,
                                )
                            }),
                            trailingAvatar = if (outgoing) ({
                                ReadingAvatar(
                                    selfUser, model, size = 36.dp,
                                    open = {
                                        dismissComposer()
                                        open(Route("profile", label = "个人资料"))
                                    },
                                )
                            }) else null,
                            onOpen = if (id.isBlank()) null else ({
                                dismissComposer()
                                open(Route("mail", board = box, id = id))
                            }),
                            openTag = "conversation-mail-$box-$id",
                        ) { FlowMessagePreview(mail, box, id, epoch, model, open) }
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                if (sendAction.error.isNotEmpty() || sendUnknown) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(
                                start = 12.dp,
                                end = if (sendUnknown) 4.dp else 12.dp,
                                top = if (sendUnknown) 2.dp else 6.dp,
                                bottom = if (sendUnknown) 2.dp else 6.dp,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                if (sendUnknown) "发送状态未确认，请先刷新会话核实后再试" else sendAction.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (sendUnknown) {
                                TextButton(
                                    onClick = {
                                        sendUnknown = false
                                        sendAction.error = ""
                                        resource.reload()
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) { Text("刷新") }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !sendAction.busy) {
                                // Keyboard and panel would otherwise stack and
                                // squeeze the thread between two tall blocks.
                                // Hiding the IME while releasing focus is what
                                // lets a later tap on the field re-trigger
                                // onFocusChanged and dismiss the panel on its own.
                                if (!showEmoji) {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                                        ?.hideSoftInputFromWindow(view.windowToken, 0)
                                }
                                showEmoji = !showEmoji
                            }
                            .semantics {
                                contentDescription = if (showEmoji) "收起表情" else "表情"
                                role = Role.Button
                            }
                            .testTag("conversation-emoji-toggle"),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmojiGlyph(active = showEmoji)
                    }
                    val canSend = !sendAction.busy && !sendUnknown && draft.text.isNotBlank()
                    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    // A soft inset field: darker than the dark bars, a gentle
                    // grey on the white sheet, never an outlined box.
                    val inputBg = if (isDark) {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        enabled = !sendAction.busy && !sendUnknown,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                            .onFocusChanged {
                                inputFocused = it.isFocused
                                if (it.isFocused) showEmoji = false
                            }
                            .testTag("conversation-input"),
                        // The rounded inset lives in the decoration so the whole
                        // grey area is the field's touch target and semantics
                        // node, not a painted box around a smaller one.
                        decorationBox = { inner ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = inputBg,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (draft.text.isEmpty()) {
                                        Text(
                                            "发送消息",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        )
                                    }
                                    inner()
                                }
                            }
                        },
                    )
                    val sendContainer = if (canSend || sendAction.busy) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                    }
                    val sendContent = if (canSend || sendAction.busy) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
                    }
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Surface(
                            onClick = ::submitQuickSend,
                            enabled = canSend,
                            shape = CircleShape,
                            color = sendContainer,
                            contentColor = sendContent,
                            modifier = Modifier.size(38.dp).testTag("conversation-quick-send"),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (sendAction.busy) {
                                    CircularProgressIndicator(
                                        Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "发送",
                                        tint = sendContent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (showEmoji) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                emojiGroups.forEachIndexed { index, group ->
                                    val selected = emojiGroup == index
                                    Column(
                                        Modifier.weight(1f).heightIn(min = 40.dp)
                                            .clickable { emojiGroup = index },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            group.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onSurface
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Box(
                                            Modifier.padding(top = 3.dp)
                                                .width(22.dp)
                                                .height(3.dp)
                                                .clip(RoundedCornerShape(1.5.dp))
                                                .background(
                                                    if (selected) MaterialTheme.colorScheme.primary
                                                    else Color.Transparent,
                                                ),
                                        )
                                    }
                                }
                            }
                            val selectedItems = emojiGroups.getOrNull(emojiGroup)?.items.orEmpty()
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(7),
                                modifier = Modifier.fillMaxWidth().height(236.dp)
                                    .testTag("conversation-emoji-panel"),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                items(selectedItems, key = { it }) { fileName ->
                                    val token = "[" + fileName.removeSuffix(".gif") + "]"
                                    Box(
                                        Modifier
                                            .sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !sendAction.busy && !sendUnknown) {
                                                val start = draft.selection.min.coerceIn(0, draft.text.length)
                                                val end = draft.selection.max.coerceIn(0, draft.text.length)
                                                val updated = buildString(draft.text.length + token.length) {
                                                    append(draft.text, 0, start)
                                                    append(token)
                                                    append(draft.text, end, draft.text.length)
                                                }
                                                draft = TextFieldValue(updated, TextRange(start + token.length))
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        ReadingImage(
                                            modifier = Modifier.size(30.dp),
                                            label = token,
                                            asset = "em/$fileName",
                                            maxPixels = 110,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dense chat bubble mirroring the reference client: mine on the right with my
 * avatar, theirs on the left with the sender's avatar. The subject is one small
 * line hugging the top of the body — and only when the sender actually typed
 * one — and the time one small right-aligned line below it, so the body itself
 * carries the 48dp touch target and the whole bubble opens the single mail.
 * Long content is capped at 74% of the available width (440dp ceiling); short
 * content still hugs its text.
 */
@Composable
private fun FlowMessageBubble(
    title: String,
    time: Long,
    outgoing: Boolean,
    avatar: (@Composable () -> Unit)? = null,
    trailingAvatar: (@Composable () -> Unit)? = null,
    onOpen: (() -> Unit)?,
    openTag: String,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 74% of the row, capped for wide screens, floored so a narrow phone
        // still gets a readable column. Avatars are laid out beside the bubble,
        // so no gutter is subtracted a second time here.
        val bubbleWidth = (maxWidth * .74f).coerceAtMost(440.dp).coerceAtLeast(120.dp)
        val container = if (outgoing) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        val foreground = if (outgoing) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurface
        val shape = if (outgoing) {
            RoundedCornerShape(topStart = 12.dp, topEnd = 4.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
        } else {
            RoundedCornerShape(topStart = 4.dp, topEnd = 12.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
        }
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
                shape = shape,
                modifier = Modifier.widthIn(max = bubbleWidth)
                    .defaultMinSize(minHeight = 48.dp)
                    .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
                    .testTag(openTag),
            ) {
                Column(
                    Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // A quick message has no subject of its own, so the auto
                    // one is hidden rather than spent on a line of its own.
                    if (title.isNotBlank()) {
                        Text(
                            title,
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = .75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    content()
                    if (stamp.isNotBlank()) {
                        Text(
                            stamp,
                            Modifier.align(Alignment.End).padding(top = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = .58f),
                            maxLines = 1,
                        )
                    }
                }
            }
            if (trailingAvatar != null) Box(Modifier.padding(start = 8.dp)) { trailingAvatar() }
        }
    }
}

/**
 * A 24dp outlined smiley for the composer: a thin circle, two dot eyes and a
 * 120° arc, which reads like the reference client's line-style face rather
 * than a filled cartoon icon. It tints to [active] when the panel is open.
 */
@Composable
internal fun EmojiGlyph(active: Boolean) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(24.dp)) {
        val stroke = 1.8.dp.toPx()
        val radius = size.minDimension / 2f - stroke / 2
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(tint, radius, center, style = Stroke(width = stroke))
        val eye = stroke * 1.1f
        drawCircle(tint, eye, Offset(center.x - radius * 0.36f, center.y - radius * 0.32f))
        drawCircle(tint, eye, Offset(center.x + radius * 0.36f, center.y - radius * 0.32f))
        // A 120° smile centred on straight down (±60°, 16 steps of 7.5°), drawn
        // as a short polyline so the arc stays crisp at this stroke width.
        val step = PI / 24
        val path = Path()
        for (i in -8..8) {
            val angle = PI / 2 + i * step
            val x = center.x + (cos(angle) * radius * 0.56f).toFloat()
            val y = center.y + (sin(angle) * radius * 0.56f).toFloat()
            if (i == -8) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, tint, style = Stroke(width = stroke, cap = StrokeCap.Round))
    }
}

@Composable
internal fun ForumEmojiPanel(
    emojiGroups: List<EmojiGroup>,
    enabled: Boolean,
    panelTag: String,
    onPickToken: (String) -> Unit,
) {
    var emojiGroup by remember(emojiGroups) { mutableIntStateOf(0) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                emojiGroups.forEachIndexed { index, group ->
                    val selected = emojiGroup == index
                    Column(
                        Modifier.weight(1f).heightIn(min = 40.dp)
                            .clickable { emojiGroup = index },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            group.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(
                            Modifier.padding(top = 3.dp)
                                .width(22.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent,
                                ),
                        )
                    }
                }
            }
            val selectedItems = emojiGroups.getOrNull(emojiGroup)?.items.orEmpty()
            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                modifier = Modifier.fillMaxWidth().height(236.dp).testTag(panelTag),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            ) {
                items(selectedItems, key = { it }) { fileName ->
                    val token = "[" + fileName.removeSuffix(".gif") + "]"
                    Box(
                        Modifier
                            .sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = enabled) { onPickToken(token) },
                        contentAlignment = Alignment.Center,
                    ) {
                        ReadingImage(
                            modifier = Modifier.size(30.dp),
                            label = token,
                            asset = "em/$fileName",
                            maxPixels = 110,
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
    // A body that is nothing but a few forum emoticons reads as a sticker: the
    // inline 21sp glyphs are too small to carry the message on their own, so
    // one to three emoji render as a row of 40dp pictures.
    val stickers: List<JSONObject> = if (parts.loading) {
        emptyList()
    } else {
        parsed.filterNot { it.optInt("Kind") == 0 && it.flowText("Text").isBlank() }
            .takeIf { run ->
                run.size in 1..3 && run.all {
                    it.optInt("Kind") == 3 && it.readingText("URL").matches(Regex("em[a-zA-Z0-9]+\\.gif"))
                }
            }.orEmpty()
    }
    when {
        parts.loading && parsed.isEmpty() -> Text("…", style = MaterialTheme.typography.bodyMedium)
        parts.error.isNotEmpty() && parsed.isEmpty() ->
            Text(parts.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        parsed.isEmpty() -> Text(body.ifBlank { "（无正文）" }, style = MaterialTheme.typography.bodyMedium)
        stickers.isNotEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            stickers.forEach { part ->
                ReadingImage(
                    Modifier.size(40.dp),
                    part.readingText("Text"),
                    asset = "em/${part.readingText("URL")}",
                    maxPixels = 160,
                )
            }
        }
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
        Box(
            Modifier.defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 4.dp)
                .testTag("mail-preview-toggle-$box-$id"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                if (expanded) "收起" else "展开全文",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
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
                Row(
                    Modifier.heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .then(if (author.isNotBlank()) Modifier.clickable { open(Route("profile", id = author)) } else Modifier)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReadingAvatar(user, model, size = 32.dp, open = null)
                    if (author.isNotBlank()) {
                        Text(
                            user.flowUser(),
                            Modifier.padding(start = 10.dp),
                            style = MaterialTheme.typography.titleSmall,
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
                if (author.isNotBlank() && !author.startsWith("IWhisper")) {
                    TextButton(onClick = {
                        open(Route("conversation", label = user.flowUser(), id = author))
                    }) { Text("私信对话") }
                }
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
