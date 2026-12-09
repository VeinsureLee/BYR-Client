package cn.byr.bbs.byrclient

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun Context.readingCopy(label: String, text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
private fun CollectStarIcon(collected: Boolean, tint: Color, activeContainer: Color) {
    val scale by animateFloatAsState(
        targetValue = if (collected) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "collect-star-scale",
    )
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (collected) activeContainer else Color.Transparent)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center,
    ) {
        if (collected) {
            Icon(Icons.Default.Star, contentDescription = "取消收藏", tint = tint, modifier = Modifier.size(21.dp))
            return
        }
        Canvas(
            Modifier
                .size(20.dp)
                .semantics { contentDescription = "收藏" },
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = size.minDimension * 0.44f
            val innerR = outerR * 0.44f
            val path = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) outerR else innerR
                val angle = -PI / 2.0 + i * PI / 5.0
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(
                path = path,
                color = tint,
                style = Stroke(width = size.minDimension * 0.085f, join = StrokeJoin.Round),
            )
        }
    }
}

private data class FloorContentKey(val id: String, val body: String, val attachments: String)

private data class ThreadReplyTarget(
    val replyId: String,
    val targetKind: String, // "reply" | "floor"
    val label: String,
)

/**
 * Floors of every loaded page, in reading order. A page repeats floors that
 * were already fetched (the topic article, pinned posts, the last seen floor),
 * so the real article id is the only stable identity; floors without an id
 * cannot be de-duplicated and are kept as they arrive.
 */
private fun readingThreadFloors(pages: List<JSONObject>): List<JSONObject> {
    val seen = HashSet<String>()
    val floors = ArrayList<JSONObject>()
    for (page in pages) {
        val thread = page.optJSONObject("Thread") ?: continue
        for (article in thread.readingArray("article")) {
            val id = article.readingText("id")
            if (id.isNotEmpty() && !seen.add(id)) continue
            floors.add(article)
        }
    }
    return floors
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingThread(
    route: Route, model: ForumViewModel, epoch: Int, open: (Route) -> Unit,
    toggleFocus: (() -> Unit)? = null, focused: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val username by model.username.collectAsState()
    val pages = readingPages(
        model, epoch, "ReadThread", route.board + "/" + route.id,
        initialPage = route.number.coerceAtLeast(1),
        argsForPage = { readingArgs("board" to route.board, "id" to route.id, "page" to it, "size" to 30) },
        paginationOf = { it.optJSONObject("Thread").readingObject("pagination") },
    )
    var refreshOnSuccess by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var requestedExtras by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var feedbackSeq by remember { mutableIntStateOf(0) }
    var actionError by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<JSONObject?>(null) }

    fun showTransientFeedback(text: String) {
        feedback = text
        feedbackSeq++
    }
    LaunchedEffect(feedback, feedbackSeq) {
        if (feedback.isNotEmpty()) {
            delay(1600)
            feedback = ""
        }
    }
    // Zhihu/PM-style inline reply composer state scoped to this thread & account.
    var activeReplyTarget by remember(epoch, route.board, route.id) { mutableStateOf<ThreadReplyTarget?>(null) }
    var replyDraft by remember(epoch, route.board, route.id) { mutableStateOf(TextFieldValue("")) }
    var replyAnonymous by remember(epoch, route.board, route.id) { mutableStateOf(false) }
    var replyShowEmoji by remember(epoch, route.board, route.id) { mutableStateOf(false) }
    var replySending by remember(epoch, route.board, route.id) { mutableStateOf(false) }
    var replyUnknown by remember(epoch, route.board, route.id) { mutableStateOf(false) }
    var replyError by remember(epoch, route.board, route.id) { mutableStateOf("") }
    val replyFocusRequester = remember { FocusRequester() }
    val emojiGroups = remember(context) { loadForumEmojiGroups(context) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(imeVisible) {
        if (imeVisible) replyShowEmoji = false
    }
    fun dismissReplyComposer() {
        replyShowEmoji = false
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(view.windowToken, 0)
        activeReplyTarget = null
    }
    BackHandler(enabled = activeReplyTarget != null && !replySending) { dismissReplyComposer() }
    BackHandler(enabled = replySending) {}
    // Reactions return the whole updated floor, so they outlive a filter change
    // or an append but reset when the reader opens another thread.
    val replacements = remember(epoch, route.board, route.id) { mutableStateMapOf<String, JSONObject>() }
    val deleted = remember(epoch, route.board, route.id) { mutableStateMapOf<String, Boolean>() }
    var collectOverride by remember(epoch, route.board, route.id) { mutableStateOf<Boolean?>(null) }
    // The author filter belongs to this thread: switching threads or accounts
    // must not carry a filter (and its author label) along.
    var authorFilterId by rememberSaveable(route.board, route.id, epoch) { mutableStateOf("") }
    var authorFilterName by rememberSaveable(route.board, route.id, epoch) { mutableStateOf("") }
    // Refresh/anchor bookkeeping lives above the loaded-thread branch so a
    // transient empty list cannot drop the pending scroll intent.
    var previousFirstPage by remember(route.board, route.id, epoch) { mutableStateOf<JSONObject?>(null) }
    // The last applied author filter, so selecting one or clearing it moves the
    // reader back to the list start exactly once.
    var previousFilterId by remember(route.board, route.id, epoch) { mutableStateOf(authorFilterId) }
    val firstPage = pages.pages.firstOrNull()
    val thread = firstPage?.optJSONObject("Thread")
    val board = firstPage?.readingText("CanonicalBoard").orEmpty().ifBlank { route.board }
    val title = thread?.readingText("title").orEmpty().ifBlank { route.label.ifBlank { "主题" } }
    val vote = readingLoad(
        model, epoch, "LoadVote", readingArgs("id" to route.id), identity = route.id, enabled = requestedExtras,
    )
    val bet = readingLoad(
        model, epoch, "LoadBet", readingArgs("id" to route.id), identity = route.id, enabled = requestedExtras,
    )
    val voteAvailable = vote.value?.let {
        it.readingText("vid").isNotEmpty() && it.readingText("aid").let { aid -> aid.isEmpty() || aid == route.id }
    } == true
    val betAvailable = bet.value?.let {
        it.readingText("bid").isNotEmpty() && it.readingText("aid").let { aid -> aid.isEmpty() || aid == route.id }
    } == true

    fun act(label: String, work: suspend () -> Unit) {
        if (pendingAction.isNotEmpty()) return
        pendingAction = label
        feedback = ""
        actionError = ""
        scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                actionError = failure.message.orEmpty().ifBlank { "$label 失败" }
            } finally {
                pendingAction = ""
            }
        }
    }

    val reload: () -> Unit = {
        refreshOnSuccess = true
        pages.refresh()
        if (requestedExtras) {
            vote.refresh()
            bet.refresh()
        }
    }
    val collected = collectOverride ?: (thread?.optBoolean("collect") == true)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val collectedStarTint = if (isDark) Color(0xFFFFCA42) else Color(0xFFD98200)
    val collectedStarBg = if (isDark) Color(0xFFFFCA42).copy(alpha = 0.18f) else Color(0xFFFFB300).copy(alpha = 0.16f)
    ReadingToolbarExtra(route) {
        IconButton(
            onClick = {
                act("收藏") {
                    val changed = model.call("SetCollected", readingArgs("board" to board, "id" to route.id, "collected" to !collected))
                    collectOverride = changed.optBoolean("data", !collected)
                    showTransientFeedback(if (collectOverride == true) "已收藏" else "已取消收藏")
                }
            },
            enabled = thread != null && pendingAction.isEmpty(),
            modifier = Modifier.testTag("thread-collect-top"),
        ) {
            CollectStarIcon(
                collected = collected,
                tint = if (collected) collectedStarTint else MaterialTheme.colorScheme.onSurfaceVariant,
                activeContainer = collectedStarBg,
            )
        }
    }
    ReadingToolbarRefresh(route, enabled = !pages.loading && !pages.appending, onRefresh = reload)
    // A failed refresh leaves the old first page in place; drop the pending
    // "jump to top" intent so it cannot fire on a later successful answer.
    LaunchedEffect(pages.error, pages.loading) {
        if (pages.error.isNotEmpty() && !pages.loading) refreshOnSuccess = false
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 700.dp).fillMaxSize().testTag("thread-screen")) {
        // The failure banner doubles as the retry entry for both the initial
        // load and a refresh: loading floors stay on screen while it shows,
        // and the reader's scroll position is untouched.
        if (pages.loading && pages.pages.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("reading-loading"))
        if (pages.error.isNotBlank()) ReadingFailure(pages.error, "thread-retry", pages::refresh)
        if (actionError.isNotEmpty()) ReadingFailure(actionError, "thread-action-error")
        if (thread != null) {
            val floors = readingThreadFloors(pages.pages).filterNot { deleted[it.readingText("id")] == true }
            val visibleFloors = if (authorFilterId.isEmpty()) {
                floors.withIndex().map { it.index to it.value }
            } else {
                floors.withIndex()
                    .filter { it.value.readingObject("user").readingText("id") == authorFilterId }
                    .map { it.index to it.value }
            }
            val list = rememberLazyListState()
            // At most one floor keeps its left-swipe "问 AI" reveal open at a time.
            var swipedFloorKey by remember(epoch, route.board, route.id) { mutableStateOf<String?>(null) }
            LaunchedEffect(list.isScrollInProgress) {
                if (list.isScrollInProgress) swipedFloorKey = null
            }
            // Parsed bodies are keyed by content, so a filter change, an append
            // or a refresh reuses every paragraph that is still on screen.
            val paragraphs = remember(epoch, route.board, route.id) { mutableStateMapOf<FloorContentKey, List<JSONObject>>() }
            // One audio slot per open thread. It survives list scrolling but
            // dies with the thread or the account, so at most one floor plays.
            val audio = remember(epoch, route.board, route.id) { ReadingAudioSession() }
            DisposableEffect(audio) { onDispose { audio.stop() } }
            val pullState = rememberBottomPullState()
            var processedAnchor by rememberSaveable(route.board, route.id, route.target, epoch) { mutableStateOf(false) }
            val rawTarget = route.target.takeUnless { it.startsWith("board:") }.orEmpty()
            val targetFloorId = when {
                rawTarget.startsWith("floor:") -> rawTarget.removePrefix("floor:").substringBefore("&pos=")
                rawTarget.startsWith("pos:") -> ""
                else -> rawTarget
            }
            val targetPosition = when {
                rawTarget.startsWith("pos:") -> rawTarget.removePrefix("pos:").toIntOrNull()
                rawTarget.contains("&pos=") -> rawTarget.substringAfter("&pos=").toIntOrNull()
                else -> null
            }
            LaunchedEffect(firstPage, refreshOnSuccess, floors.size) {
                val replaced = firstPage !== previousFirstPage
                if (replaced) {
                    // A refresh answered with new data, so the local reaction
                    // and collection overrides of the old response expired.
                    if (previousFirstPage != null) {
                        replacements.clear()
                        collectOverride = null
                    }
                    previousFirstPage = firstPage
                }
                when {
                    // A successful refresh swapped the first page; a failed one
                    // left it alone, so the reader keeps their position.
                    refreshOnSuccess && replaced -> {
                        list.scrollToItem(0)
                        refreshOnSuccess = false
                    }
                    !processedAnchor && (targetFloorId.isNotEmpty() || targetPosition != null) -> {
                        val index = visibleFloors.indexOfFirst { (idx, art) ->
                            (targetFloorId.isNotEmpty() && art.readingText("id") == targetFloorId) ||
                                (targetPosition != null && art.optInt("position", idx + 1) == targetPosition)
                        }
                        // The target floor may live on a page not loaded yet;
                        // wait for it instead of giving up on the first page.
                        if (index >= 0) {
                            // Only the header precedes the floors.
                            list.scrollToItem(index + 1)
                            processedAnchor = true
                        }
                    }
                }
            }
            LaunchedEffect(authorFilterId) {
                // Selecting a filter starts at the top of the filtered list;
                // clearing it returns to the header with the thread metadata.
                if (authorFilterId != previousFilterId) {
                    list.scrollToItem(0)
                    previousFilterId = authorFilterId
                }
            }
            // The active filter stays pinned above the list so 查看全部 remains
            // reachable while the filtered history keeps loading.
            if (authorFilterId.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "只看 ${authorFilterName.ifBlank { authorFilterId }} 的消息",
                            Modifier.weight(1f).testTag("thread-author-filter-label"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        TextButton(
                            onClick = {
                                authorFilterId = ""
                                authorFilterName = ""
                            },
                            modifier = Modifier.testTag("thread-clear-author-filter"),
                        ) { Text("查看全部") }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val replyOpen = activeReplyTarget != null
            LaunchedEffect(activeReplyTarget) {
                val targetNow = activeReplyTarget ?: return@LaunchedEffect
                if (replyDraft.text.isBlank()) {
                    runCatching {
                        val loaded = model.flowData(
                            "LoadDraft",
                            flowArgs("board" to board, "replyId" to targetNow.replyId, "editId" to "", "generation" to epoch),
                        ) as? JSONObject
                        if (loaded?.optBoolean("found") == true) {
                            val savedBody = loaded.flowObject("draft").flowText("Content")
                            if (savedBody.isNotBlank() && replyDraft.text.isBlank()) {
                                replyDraft = TextFieldValue(savedBody, TextRange(savedBody.length))
                            }
                        }
                    }
                }
                runCatching { replyFocusRequester.requestFocus() }
                keyboardController?.show()
            }
            fun submitInlineReply() {
                val targetNow = activeReplyTarget ?: return
                val bodyText = replyDraft.text
                if (replySending || replyUnknown || bodyText.isBlank()) return
                replySending = true
                replyError = ""
                scope.launch {
                    try {
                        val replyTitle = when {
                            title.isBlank() -> "Re:"
                            title.startsWith("Re:", ignoreCase = true) -> title
                            else -> "Re: $title"
                        }
                        val post = flowArgs(
                            "Board" to board,
                            "Title" to replyTitle,
                            "Content" to bodyText,
                            "ReplyID" to targetNow.replyId,
                            "Anonymous" to replyAnonymous,
                            "Signature" to false,
                            "Email" to false,
                            "Outgo" to false,
                        )
                        val result = try {
                            model.flowData(
                                "Publish",
                                flowArgs("post" to post, "editId" to "", "generation" to epoch),
                            ) as? JSONObject ?: JSONObject()
                        } catch (failure: ForumException) {
                            if (failure.code == "commit_unknown") replyUnknown = true
                            throw failure
                        }
                        if (model.sessionEpoch.value == epoch) {
                            replyDraft = TextFieldValue("")
                            replyAnonymous = false
                            dismissReplyComposer()
                            val localError = result.flowText("localError")
                            if (localError.isNotBlank()) {
                                actionError = "回复已提交。草稿清理失败。$localError"
                            } else {
                                showTransientFeedback("回复已发送")
                            }
                            pages.reload()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        replyError = failure.message.orEmpty().ifBlank { "发送回复失败，请重试" }
                    } finally {
                        replySending = false
                    }
                }
            }
            PullToRefreshBox(
                isRefreshing = refreshOnSuccess && pages.loading,
                onRefresh = reload,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                LazyColumn(
                    Modifier.fillMaxSize().testTag("thread-articles")
                        .pointerInput(replyOpen) {
                            if (!replyOpen) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                var dragged = false
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.changes.size > 1) break
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null || !change.pressed) {
                                        if (!dragged && change != null && !change.isConsumed) {
                                            change.consume()
                                            dismissReplyComposer()
                                        }
                                        break
                                    }
                                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                        dragged = true
                                        dismissReplyComposer()
                                        break
                                    }
                                }
                            }
                        }
                        .loadReadingPageAtEnd(
                            list,
                            pages.hasMore && !pages.loading && !pages.appending && pages.appendError.isBlank(),
                            pages::loadMore,
                            pullState = pullState,
                        ),
                    state = list,
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    item("header") {
                        val boardLabel = thread.readingText("board_description").ifBlank { board }
                        val opUser = thread.readingObject("user")
                        val opId = opUser.readingText("id")
                        val opName = readingUser(opUser)
                        val canOpenOp = opId.isNotBlank() && !opId.startsWith("IWhisper")
                        Surface(color = MaterialTheme.colorScheme.surface) {
                            Column(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .testTag("thread-board")
                                            .clickable { open(Route("board", boardLabel, board = board)) },
                                    ) {
                                        Text(
                                            boardLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                    if (toggleFocus != null) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.testTag("thread-focus").clickable(onClick = toggleFocus),
                                        ) {
                                            Text(
                                                if (focused) "显示版面" else "专注阅读",
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Box {
                                        IconButton(
                                            onClick = { requestedExtras = true; menuExpanded = true },
                                            modifier = Modifier.size(40.dp).testTag("thread-more"),
                                        ) {
                                            Icon(
                                                Icons.Default.MoreVert,
                                                contentDescription = "更多",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                            DropdownMenuItem(
                                                text = { Text("复制链接") },
                                                onClick = {
                                                    menuExpanded = false
                                                    act("复制链接") {
                                                        val link = model.call("ThreadURL", readingArgs("board" to board, "id" to route.id)).readingText("data")
                                                        if (link.isNotEmpty()) {
                                                            context.readingCopy("主题链接", link)
                                                            showTransientFeedback("已复制链接")
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.testTag("thread-share"),
                                            )
                                            if (voteAvailable) DropdownMenuItem(
                                                text = { Text("投票") },
                                                onClick = { menuExpanded = false; open(Route("vote", "投票", board, route.id)) },
                                                modifier = Modifier.testTag("thread-vote"),
                                            )
                                            if (betAvailable) DropdownMenuItem(
                                                text = { Text("竞猜") },
                                                onClick = { menuExpanded = false; open(Route("bet", "竞猜", board, route.id)) },
                                                modifier = Modifier.testTag("thread-bet"),
                                            )
                                            if (vote.loading || bet.loading) LinearProgressIndicator(Modifier.padding(8.dp))
                                        }
                                    }
                                }
                                Text(
                                    title,
                                    Modifier.padding(end = 8.dp).testTag("thread-title"),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Row(
                                    Modifier.padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        opName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (canOpenOp) FontWeight.Medium else FontWeight.Normal,
                                        color = if (canOpenOp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = if (canOpenOp) {
                                            Modifier.clickable { open(Route("profile", opName, id = opId)) }
                                        } else Modifier,
                                    )
                                    val tailMeta = listOf(
                                        readingDate(thread.readingText("post_time")),
                                        "回复 " + thread.optInt("reply_count"),
                                    ).filter(String::isNotBlank).joinToString(" · ")
                                    if (tailMeta.isNotBlank()) {
                                        Text(
                                            "· $tailMeta",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                val warning = firstPage?.readingText("HistoryWarning").orEmpty()
                                if (warning.isNotEmpty()) Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    itemsIndexed(
                        visibleFloors,
                        key = { _, floor -> floor.second.readingText("id").ifBlank { "floor-${floor.first}" } },
                    ) { _, floor ->
                        val index = floor.first
                        val source = floor.second
                        val id = source.readingText("id")
                        val current = replacements[id] ?: source
                        val contentKey = FloorContentKey(id, current.optString("content"), current.optJSONArray("attachment")?.toString().orEmpty())
                        val bodyCacheKey = "$board/$id/${contentKey.body.hashCode()}/${contentKey.attachments.hashCode()}"
                        val cachedBody = paragraphs[contentKey] ?: model.readingCache.getParsedBody(epoch, bodyCacheKey)?.also {
                            paragraphs[contentKey] = it
                        }
                        val authoredBy = current.readingObject("user").readingText("id")
                        val canManage = id.isNotBlank() && username.isNotBlank() &&
                            (authoredBy.equals(username, ignoreCase = true) || current.optBoolean("is_admin") || thread.optBoolean("is_admin"))
                        val replyTarget = floors.firstOrNull { it.readingText("id") == current.readingText("reply_id") }
                        val replyTargetVisibleIdx = replyTarget?.let { target ->
                            val targetId = target.readingText("id")
                            visibleFloors.indexOfFirst { it.second.readingText("id") == targetId }
                        }?.takeIf { it >= 0 }
                        val floorKey = id.ifBlank { "floor-$index" }
                        val boardTitle = thread.readingText("board_description").ifBlank { board }
                        ReadingFloor(
                            current, index, replyTarget, model, cachedBody,
                            { parsed ->
                                paragraphs[contentKey] = parsed
                                model.readingCache.putParsedBody(epoch, bodyCacheKey, parsed)
                            },
                            canManage, pendingAction.isEmpty(),
                            owner = thread.readingObject("user").readingText("id"),
                            anchored = (targetFloorId.isNotEmpty() && id == targetFloorId) ||
                                (targetPosition != null && current.optInt("position", index + 1) == targetPosition),
                            open = open,
                            reply = {
                                replyError = ""
                                replyShowEmoji = false
                                val pos = current.optInt("position", index + 1)
                                val who = readingUser(current.readingObject("user"))
                                activeReplyTarget = ThreadReplyTarget(id, "floor", "回复 #$pos $who")
                            },
                            edit = { open(Route("compose", title, board, id, "edit")) },
                            delete = { confirmDelete = current },
                            react = { kind ->
                                act("评价") {
                                    replacements[id] = model.readData("React", readingArgs("board" to board, "article" to current, "kind" to kind))
                                }
                            },
                            copied = { showTransientFeedback("已复制正文") },
                            audio = audio,
                            audioScope = id,
                            author = if (id.isNotEmpty() && authoredBy.isNotEmpty() && !authoredBy.startsWith("IWhisper")) {
                                { authorFilterId = authoredBy; authorFilterName = readingUser(current.readingObject("user")) }
                            } else null,
                            jumpToReplyTarget = replyTargetVisibleIdx?.let { targetIdx ->
                                { scope.launch { runCatching { list.animateScrollToItem(targetIdx + 1) } } }
                            },
                            swipedOpen = swipedFloorKey == floorKey,
                            onSwipedOpenChange = { opened ->
                                swipedFloorKey = if (opened) floorKey else if (swipedFloorKey == floorKey) null else swipedFloorKey
                            },
                            askAi = { plainBody ->
                                swipedFloorKey = null
                                val position = current.optInt("position", index + 1)
                                val quote = FloorQuotePayload(
                                    userId = authoredBy,
                                    board = board,
                                    boardTitle = boardTitle,
                                    threadId = route.id,
                                    threadTitle = title,
                                    floorId = id,
                                    position = position,
                                    author = readingUser(current.readingObject("user")),
                                    postTime = readingDate(current.readingText("post_time")),
                                    content = plainBody,
                                )
                                val quoteId = model.stageFloorQuote(quote)
                                open(Route("aiChat", "AI 问答", board = board, target = "quote:$quoteId"))
                            },
                        )
                    }
                    if (visibleFloors.isEmpty()) item("empty") {
                        ReadingEmpty(
                            when {
                                floors.isEmpty() -> "暂无楼层"
                                pages.hasMore -> "本页没有该用户的楼层，可继续上拉加载"
                                else -> "没有该用户的楼层"
                            },
                        )
                    }
                    if (visibleFloors.isNotEmpty() || pages.appending || pages.appendError.isNotBlank()) {
                        item("thread-footer") {
                            ReadingBottomLoadFooter(
                                pullState = pullState,
                                loading = pages.appending,
                                hasMore = pages.hasMore,
                                error = pages.appendError,
                                onRetry = pages::retryAppend,
                                onLoadMore = pages::loadMore,
                                loadingTag = "thread-append-loading",
                                errorTag = "thread-append-retry",
                                endText = "已看完所有楼层",
                            )
                        }
                    }
                }
            }

            // Zhihu/PM-style inline bottom reply bar: stays on this thread and pops up the
            // soft keyboard in place instead of jumping away to a full compose screen.
            val currentReplyTarget = activeReplyTarget
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    if (currentReplyTarget == null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = LocalForumColors.current.subtleSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 40.dp)
                                    .testTag("thread-reply")
                                    .clickable(enabled = !pages.loading) {
                                        replyError = ""
                                        replyShowEmoji = false
                                        activeReplyTarget = ThreadReplyTarget(route.id, "reply", "回复主题")
                                    },
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        if (replyDraft.text.isNotBlank()) "[草稿] ${replyDraft.text}" else "回复主题…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            TextButton(
                                onClick = { open(Route("compose", title, board, route.id, "reply")) },
                                enabled = !pages.loading,
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp).testTag("thread-full-compose"),
                            ) { Text("完整", style = MaterialTheme.typography.labelLarge) }
                        }
                    } else {
                        if (replyError.isNotBlank() || replyUnknown) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        if (replyUnknown) "回复状态未确认，请先刷新主题核实后再试" else replyError,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (replyUnknown) {
                                        TextButton(
                                            onClick = {
                                                replyUnknown = false
                                                replyError = ""
                                                pages.reload()
                                            },
                                        ) { Text("刷新") }
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                currentReplyTarget.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).testTag("thread-reply-target"),
                            )
                            FilterChip(
                                selected = replyAnonymous,
                                onClick = { replyAnonymous = !replyAnonymous },
                                enabled = !replySending,
                                label = { Text("匿名", style = MaterialTheme.typography.labelSmall) },
                            )
                            TextButton(
                                onClick = {
                                    val t = currentReplyTarget
                                    val draftText = replyDraft.text
                                    scope.launch {
                                        if (draftText.isNotBlank()) {
                                            runCatching {
                                                val replyTitle = if (title.startsWith("Re:", ignoreCase = true)) title else "Re: $title"
                                                model.call(
                                                    "SaveDraft",
                                                    flowArgs(
                                                        "board" to board,
                                                        "replyId" to t.replyId,
                                                        "editId" to "",
                                                        "generation" to epoch,
                                                        "draft" to flowArgs("Title" to replyTitle, "Content" to draftText),
                                                    ),
                                                )
                                            }
                                        }
                                        dismissReplyComposer()
                                        open(Route("compose", title, board, t.replyId, t.targetKind))
                                    }
                                },
                                enabled = !replySending,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                            ) { Text("完整编辑", style = MaterialTheme.typography.labelMedium) }
                            IconButton(
                                onClick = ::dismissReplyComposer,
                                enabled = !replySending,
                                modifier = Modifier.size(36.dp).testTag("thread-reply-close"),
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "收起回复", modifier = Modifier.size(18.dp))
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                Modifier.size(44.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !replySending) {
                                        if (!replyShowEmoji) {
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                                                ?.hideSoftInputFromWindow(view.windowToken, 0)
                                        }
                                        replyShowEmoji = !replyShowEmoji
                                    }
                                    .semantics {
                                        contentDescription = if (replyShowEmoji) "收起表情" else "表情"
                                        role = Role.Button
                                    }
                                    .testTag("thread-reply-emoji-toggle"),
                                contentAlignment = Alignment.Center,
                            ) {
                                EmojiGlyph(active = replyShowEmoji)
                            }
                            val canSend = !replySending && !replyUnknown && replyDraft.text.isNotBlank()
                            val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                            val inputBg = if (isDark) {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                            BasicTextField(
                                value = replyDraft,
                                onValueChange = { replyDraft = it },
                                enabled = !replySending && !replyUnknown,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                maxLines = 4,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(replyFocusRequester)
                                    .onFocusChanged { if (it.isFocused) replyShowEmoji = false }
                                    .testTag("thread-reply-input"),
                                decorationBox = { inner ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = inputBg,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                                    ) {
                                        Box(
                                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            if (replyDraft.text.isEmpty()) {
                                                Text(
                                                    "${currentReplyTarget.label}…",
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            inner()
                                        }
                                    }
                                },
                            )
                            val sendContainer = if (canSend || replySending) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                            }
                            val sendContent = if (canSend || replySending) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
                            }
                            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                Surface(
                                    onClick = ::submitInlineReply,
                                    enabled = canSend,
                                    shape = CircleShape,
                                    color = sendContainer,
                                    contentColor = sendContent,
                                    modifier = Modifier.size(38.dp).testTag("thread-reply-send"),
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        if (replySending) {
                                            CircularProgressIndicator(
                                                Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                        } else {
                                            Icon(
                                                Icons.AutoMirrored.Filled.Send,
                                                contentDescription = "发送回复",
                                                tint = sendContent,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (replyShowEmoji) {
                            ForumEmojiPanel(
                                emojiGroups = emojiGroups,
                                enabled = !replySending && !replyUnknown,
                                panelTag = "thread-reply-emoji-panel",
                            ) { token ->
                                val start = replyDraft.selection.min.coerceIn(0, replyDraft.text.length)
                                val end = replyDraft.selection.max.coerceIn(0, replyDraft.text.length)
                                val updated = buildString(replyDraft.text.length + token.length) {
                                    append(replyDraft.text, 0, start)
                                    append(token)
                                    append(replyDraft.text, end, replyDraft.text.length)
                                }
                                replyDraft = TextFieldValue(updated, TextRange(start + token.length))
                            }
                        }
                    }
                }
            }
        }
    }
    AnimatedVisibility(
        visible = feedback.isNotEmpty(),
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(220)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 24.dp, vertical = 72.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shape = RoundedCornerShape(22.dp),
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    if (feedback == "已收藏") Icons.Default.Star else Icons.Default.Check,
                    contentDescription = null,
                    tint = if (feedback == "已收藏") collectedStarTint else MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    feedback,
                    Modifier.testTag("thread-feedback"),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
    }
    val deleteTarget = confirmDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除帖子？") },
            text = { Text("删除后将无法在论坛中恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    act("删除") {
                        val id = deleteTarget.readingText("id")
                        model.call("DeleteArticle", readingArgs("board" to board, "id" to id))
                        deleted[id] = true
                        showTransientFeedback("已删除")
                    }
                }, modifier = Modifier.testTag("floor-delete-confirm")) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingFloor(
    article: JSONObject,
    index: Int,
    replyTarget: JSONObject?,
    model: ForumViewModel,
    cached: List<JSONObject>?,
    cache: (List<JSONObject>) -> Unit,
    canManage: Boolean,
    ready: Boolean,
    owner: String,
    anchored: Boolean,
    open: (Route) -> Unit,
    reply: () -> Unit,
    edit: () -> Unit,
    delete: () -> Unit,
    react: (Int) -> Unit,
    copied: () -> Unit,
    audio: ReadingAudioSession? = null,
    audioScope: String = "",
    author: (() -> Unit)? = null,
    jumpToReplyTarget: (() -> Unit)? = null,
    swipedOpen: Boolean = false,
    onSwipedOpenChange: (Boolean) -> Unit = {},
    askAi: (String) -> Unit = {},
) {
    val user = article.readingObject("user")
    val userId = user.readingText("id")
    val id = article.readingText("id")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val content = article.optString("content", "")
    val attachments = article.optJSONArray("attachment")
    val position = article.optInt("position", index + 1)
    var parseFailed by remember(id, content) { mutableStateOf(false) }
    var actions by remember(id) { mutableStateOf(false) }
    var visible by rememberSaveable(id) { mutableStateOf(!article.optBoolean("hidden_by_votedown")) }
    val pinned = article.optBoolean("is_top")
    var expanded by rememberSaveable(id) { mutableStateOf(!pinned || anchored) }
    val renderBody = visible && expanded
    LaunchedEffect(id, content, attachments?.toString(), renderBody, cached == null) {
        if (cached == null && renderBody) {
            try {
                val response = model.call("ParseContent", readingArgs("body" to content, "attachments" to attachments))
                cache(response.optJSONArray("data").readingObjects())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                parseFailed = true
            }
        }
    }
    val authorLabel = readingUser(user)
    val openProfile = {
        open(Route("profile", authorLabel, id = userId))
    }
    val canOpenProfile = userId.isNotBlank() && !userId.startsWith("IWhisper")
    val isOwner = userId.isNotBlank() && userId == owner
    val floorTag = id.ifBlank { "idx-$index" }
    val triggerAskAi: () -> Unit = {
        scope.launch {
            val plain = if (cached != null) {
                cached.joinToString("") { part ->
                    if (part.optInt("Kind") == 1) "[图片]" else part.optString("Text")
                }.trim()
            } else {
                runCatching {
                    model.call("PlainContent", readingArgs("body" to content)).optString("data").trim()
                }.getOrDefault(content.trim())
            }.ifBlank { content.trim() }
            askAi(plain)
        }
    }
    SwipeToAskAiBox(
        itemKey = floorTag,
        enabled = true,
        isOpen = swipedOpen,
        onOpenChange = onSwipedOpenChange,
        askTag = "floor-ask-ai-$floorTag",
        onAskAi = triggerAskAi,
    ) {
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("floor-$id")
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .let { if (canOpenProfile) it.clickable(onClick = openProfile) else it }
                    .testTag("floor-author-$id"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReadingAvatar(user, model, size = 36.dp, open = null)
                Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            authorLabel,
                            Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isOwner) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(5.dp),
                            ) {
                                Text(
                                    "楼主",
                                    Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    Text(
                        "#$position · ${readingDate(article.readingText("post_time"))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { actions = true },
                    modifier = Modifier.size(48.dp).testTag("floor-more-$id"),
                ) {
                    Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                }
                DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                    DropdownMenuItem(
                        text = { Text("问 AI") },
                        onClick = { actions = false; triggerAskAi() },
                        modifier = Modifier.testTag("floor-menu-ask-ai-$id"),
                    )
                    DropdownMenuItem(text = { Text("复制正文") }, onClick = {
                        actions = false
                        scope.launch {
                            val plain = if (cached == null) {
                                model.call("PlainContent", readingArgs("body" to content)).optString("data")
                            } else {
                                cached.joinToString("") { part ->
                                    if (part.optInt("Kind") == 1) "[图片]" else part.optString("Text")
                                }
                            }
                            context.readingCopy("帖子正文", plain)
                            copied()
                        }
                    })
                    // Anonymous floors expose a display-only IWhisper id, so they
                    // cannot be filtered as a real author.
                    if (author != null) {
                        DropdownMenuItem(
                            text = { Text("只看此人消息") },
                            onClick = { actions = false; author.invoke() },
                            modifier = Modifier.testTag("floor-only-author-$id"),
                        )
                    }
                    if (canManage) {
                        DropdownMenuItem(text = { Text("编辑") }, onClick = { actions = false; edit() })
                        DropdownMenuItem(text = { Text("删除") }, onClick = { actions = false; delete() }, modifier = Modifier.testTag("floor-delete-$id"))
                    }
                }
            }
        }
        if (replyTarget != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .let { base -> if (jumpToReplyTarget != null) base.clickable(onClick = jumpToReplyTarget) else base },
            ) {
                Text(
                    "回复 #${replyTarget.optInt("position")} ${readingUser(replyTarget.readingObject("user"))}",
                    Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (jumpToReplyTarget != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (pinned) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag("floor-pin-toggle-$id")) {
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(if (expanded) "收起置顶内容" else "展开置顶内容", Modifier.padding(start = 4.dp))
            }
        }
        if (renderBody) {
            Box(Modifier.padding(top = 8.dp, bottom = 6.dp).testTag("floor-body-$id")) {
                if (cached != null) ReadingBody(cached, model, open, audio, audioScope)
                else if (parseFailed || content.isEmpty()) Text(content, style = MaterialTheme.typography.bodyLarge)
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        } else if (!visible) {
            TextButton(onClick = { visible = true }) { Text("展开已折叠楼层") }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FloorAction(
                text = "赞 ${article.optInt("like_sum")}",
                enabled = ready && id.isNotEmpty() && !article.optBoolean("is_liked"),
                selected = article.optBoolean("is_liked"),
                negative = false,
                icon = Icons.Default.ThumbUp,
                tag = "floor-like-$id",
                onClick = { react(0) },
            )
            FloorAction(
                text = "踩 ${article.optInt("votedown_sum")}",
                enabled = ready && id.isNotEmpty() && !article.optBoolean("is_votedown"),
                selected = article.optBoolean("is_votedown"),
                negative = true,
                icon = null,
                tag = "floor-downvote-$id",
                onClick = { react(1) },
            )
            FloorAction(
                text = "回复",
                enabled = id.isNotEmpty(),
                selected = false,
                negative = false,
                icon = null,
                tag = "floor-reply-$id",
                onClick = reply,
            )
        }
    }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun FloorAction(
    text: String,
    enabled: Boolean,
    selected: Boolean,
    negative: Boolean,
    icon: ImageVector?,
    tag: String,
    onClick: () -> Unit,
) {
    val selectedBg = if (negative) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val selectedFg = if (negative) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        colors = if (selected) {
            ButtonDefaults.textButtonColors(
                containerColor = selectedBg,
                contentColor = selectedFg,
                disabledContainerColor = selectedBg,
                disabledContentColor = selectedFg,
            )
        } else {
            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag(tag),
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.padding(end = 4.dp).size(15.dp),
                tint = if (selected) selectedFg else LocalContentColor.current,
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) selectedFg else LocalContentColor.current,
        )
    }
}

@Composable
internal fun ReadingPoll(route: Route, model: ForumViewModel, epoch: Int) {
    val isVote = route.page == "vote"
    val state = readingLoad(model, epoch, if (isVote) "LoadVote" else "LoadBet", readingArgs("id" to route.id), identity = route.id)
    val scope = rememberCoroutineScope()
    var updated by remember { mutableStateOf<JSONObject?>(null) }
    var choice by rememberSaveable(route.id, route.page) { mutableStateOf("") }
    var score by rememberSaveable(route.id) { mutableStateOf("10") }
    var busy by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().testTag("${route.page}-screen")) {
        ReadingStatus(state)
        if (error.isNotEmpty()) ReadingFailure(error, "poll-submit-error")
        val data = updated ?: state.value ?: return@Column
        val options = data.readingArray(if (isVote) "options" else "bitems")
        val ended = isVote && (data.optBoolean("is_end") || data.optBoolean("is_deleted"))
        val canChoose = !ended && !busy && !submitted
        val amount = score.toIntOrNull() ?: 0
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(data.readingText("title").ifBlank { if (isVote) "投票" else "竞猜" }, style = MaterialTheme.typography.titleLarge)
                val subtitle = if (isVote) {
                    val phase = if (ended) "已结束" else "进行中"
                    "$phase · ${data.optInt("user_count")} 人参与"
                } else "可用积分 ${data.optInt("score")}"
                val end = readingDate(data.readingText("end"))
                Text(listOf(subtitle, end.takeIf(String::isNotBlank)?.let { "截止 $it" }.orEmpty()).filter(String::isNotBlank).joinToString(" · "))
                val description = data.readingText("desc")
                if (description.isNotBlank()) Text(description, Modifier.padding(top = 4.dp))
            }
            itemsIndexed(options) { _, option ->
                val id = option.readingText(if (isVote) "viid" else "biid")
                val showCount = isVote && (ended || submitted || data.optBoolean("is_result_voted"))
                val extra = if (isVote) {
                    if (showCount) " · ${option.optInt("num")} 票" else ""
                } else {
                    option.readingText("percent").takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()
                }
                FilterChip(
                    selected = choice == id,
                    onClick = { choice = id },
                    label = { Text(option.readingText("label") + extra) },
                    enabled = canChoose && id.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().testTag("poll-option-$id"),
                )
            }
            if (options.isEmpty()) item { ReadingEmpty(if (isVote) "暂无投票选项" else "暂无竞猜选项") }
            if (!isVote && options.isNotEmpty()) item {
                OutlinedTextField(
                    score, { score = it }, singleLine = true, label = { Text("竞猜积分") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    enabled = canChoose,
                    modifier = Modifier.fillMaxWidth().testTag("bet-score"),
                )
            }
            if (options.isNotEmpty()) item {
                Button(
                    onClick = {
                        busy = true
                        error = ""
                        scope.launch {
                            try {
                                val request = if (isVote) readingArgs("id" to route.id, "choice" to choice)
                                    else readingArgs("id" to route.id, "item" to choice, "score" to amount)
                                updated = model.readData(if (isVote) "SubmitVote" else "SubmitBet", request)
                                submitted = true
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message.orEmpty().ifBlank { "提交失败" }
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = canChoose && choice.isNotBlank() && (isVote || amount > 0),
                    modifier = Modifier.testTag(if (isVote) "vote-submit" else "bet-submit"),
                ) {
                    Text(if (isVote) "提交投票" else "提交竞猜")
                }
                if (submitted) Text(if (isVote) "投票已提交" else "竞猜已提交", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
