package cn.byr.bbs.byrclient

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ReadingScreen(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val epoch by model.sessionEpoch.collectAsState()
    when (route.page) {
        "search" -> ReadingSearch(model, epoch, open)
        "sections" -> ReadingHome(model, epoch, open)
        "section" -> ReadingSections(model, epoch, route.board, open)
        "board" -> ReadingBoard(route, model, epoch, open)
        "thread" -> ReadingThreadWorkspace(route, model, epoch, open)
        "timeline", "top", "recommend", "collections" -> ReadingArticleFeed(route, model, epoch, open)
        "favorites" -> ReadingFavorites(model, epoch, open)
        "vote", "bet" -> ReadingPoll(route, model, epoch)
        "media" -> ReadingMedia(route, model)
    }
}

@Composable
private fun ReadingThreadWorkspace(route: Route, model: ForumViewModel, epoch: Int, open: (Route) -> Unit) {
    val source = route.target.takeIf { it.startsWith("board:") }?.substringAfter(':')?.split(':').orEmpty()
    val sourcePage = source.getOrNull(0)?.toIntOrNull()
    val sourceIndex = source.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    val sourceOffset = source.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    val stateHolder = rememberSaveableStateHolder()
    var focused by rememberSaveable(route.board, route.id) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val canSplit = sourcePage != null && maxWidth >= 840.dp
        Row(Modifier.fillMaxSize()) {
            if (canSplit && !focused) {
                Box(Modifier.weight(.40f).testTag("thread-board-pane")) {
                    stateHolder.SaveableStateProvider("reading-board") {
                        ReadingBoard(
                            Route("board", route.board, board = route.board, number = checkNotNull(sourcePage)),
                            model, epoch, open, selectedThread = route.id, split = true,
                            initialIndex = sourceIndex, initialOffset = sourceOffset,
                        )
                    }
                }
                VerticalDivider()
            }
            Box(Modifier.weight(if (canSplit && !focused) .60f else 1f).testTag("thread-body-pane")) {
                ReadingThread(
                    route, model, epoch, open,
                    toggleFocus = if (canSplit) ({ focused = !focused }) else null,
                    focused = focused,
                )
            }
        }
    }
}

internal fun readingArgs(vararg fields: Pair<String, Any?>) = JSONObject().apply {
    for ((key, value) in fields) put(key, value ?: JSONObject.NULL)
}

internal fun JSONObject.readingText(key: String): String =
    if (isNull(key)) "" else optString(key).trim()

internal fun JSONObject.readingArray(key: String): List<JSONObject> = optJSONArray(key).readingObjects()

internal fun JSONArray?.readingObjects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun JSONObject?.readingObject(key: String) = this?.optJSONObject(key) ?: JSONObject()

internal suspend fun ForumViewModel.readData(action: String, request: JSONObject = JSONObject()): JSONObject =
    call(action, request).optJSONObject("data") ?: JSONObject()

internal class ReadingLoad {
    var value by mutableStateOf<JSONObject?>(null)
    var loading by mutableStateOf(true)
    var failure by mutableStateOf("")
    var revision by mutableIntStateOf(0)
        private set

    fun refresh() {
        loading = true
        failure = ""
        revision++
    }
}

internal class ReadingCache {
    private data class Key(val epoch: Int, val action: String, val identity: String, val request: String)
    private val records = LinkedHashMap<Key, JSONObject>(24, .75f, true)
    private val parsedBodies = LinkedHashMap<String, List<JSONObject>>(128, .75f, true)
    private val mediaPreviews = LinkedHashMap<String, String>(64, .75f, true)

    // Pending leave position of the embedded home "今日十大" feed. It is
    // written once when the user opens a thread from the top module, then
    // consumed by the restored feed so later navigation does not reset again.
    var topTenViewport: Pair<Int, Int>? = null

    fun get(epoch: Int, action: String, identity: String, request: String): JSONObject? =
        records[Key(epoch, action, identity, request)]

    /** Drops every cached page of one list request, e.g. before a refresh. */
    fun invalidate(epoch: Int, action: String, identity: String) {
        records.keys.removeAll { it.epoch == epoch && it.action == action && it.identity == identity }
    }

    fun put(epoch: Int, action: String, identity: String, request: String, data: JSONObject) {
        records[Key(epoch, action, identity, request)] = data
        while (records.size > 24) records.entries.iterator().run { next(); remove() }
    }

    fun getParsedBody(epoch: Int, key: String): List<JSONObject>? =
        synchronized(parsedBodies) { parsedBodies["$epoch\u0000$key"] }

    fun putParsedBody(epoch: Int, key: String, parts: List<JSONObject>) {
        synchronized(parsedBodies) {
            parsedBodies["$epoch\u0000$key"] = parts
            while (parsedBodies.size > 256) parsedBodies.entries.iterator().run { next(); remove() }
        }
    }

    fun putMediaPreview(fullUrl: String, previewUrl: String) {
        if (fullUrl.isBlank() || previewUrl.isBlank() || fullUrl == previewUrl) return
        synchronized(mediaPreviews) {
            mediaPreviews[fullUrl] = previewUrl
            while (mediaPreviews.size > 128) mediaPreviews.entries.iterator().run { next(); remove() }
        }
    }

    fun getMediaPreview(fullUrl: String): String? =
        synchronized(mediaPreviews) { mediaPreviews[fullUrl] }

    fun clear() {
        records.clear()
        synchronized(parsedBodies) { parsedBodies.clear() }
        synchronized(mediaPreviews) { mediaPreviews.clear() }
        topTenViewport = null
    }
}

@Composable
internal fun readingLoad(
    model: ForumViewModel,
    epoch: Int,
    action: String,
    request: JSONObject = JSONObject(),
    identity: String = "",
    enabled: Boolean = true,
): ReadingLoad {
    val requestKey = request.toString()
    val state = remember(model, epoch, action, identity) {
        ReadingLoad().apply {
            if (enabled) value = model.readingCache.get(epoch, action, identity, requestKey)
        }
    }
    LaunchedEffect(state, requestKey, enabled, state.revision) {
        if (!enabled) {
            state.loading = false
            return@LaunchedEffect
        }
        state.loading = true
        state.failure = ""
        try {
            val data = model.readData(action, request)
            model.readingCache.put(epoch, action, identity, requestKey, data)
            state.value = data
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state.failure = failure.message.orEmpty().ifBlank { "请求失败，请重试" }
        } finally {
            state.loading = false
        }
    }
    return state
}

@Composable
internal fun ReadingStatus(state: ReadingLoad, retryTag: String = "reading-retry") {
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("reading-loading"))
    if (state.failure.isNotEmpty()) ReadingFailure(state.failure, retryTag, state::refresh)
}

@Composable
internal fun ReadingFailure(message: String, tag: String, retry: (() -> Unit)? = null) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (retry != null) {
                TextButton(
                    onClick = retry,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag(tag),
                ) { Text("重试") }
            }
        }
    }
}

@Composable
internal fun ReadingEmpty(message: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ReadingRow(
    title: String,
    detail: String = "",
    tag: String,
    highlighted: Boolean = false,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    onClick: () -> Unit,
) {
    val bg = if (highlighted) MaterialTheme.colorScheme.primaryContainer else surfaceColor
    val titleColor = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = titleColor,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail.isNotBlank()) {
            Text(
                detail,
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

internal fun readingDate(value: String): String {
    val number = value.toLongOrNull() ?: return value
    if (number <= 0L) return ""
    val millis = if (number < 100_000_000_000L) number * 1_000 else number
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(millis))
}

internal fun readingUser(user: JSONObject): String =
    user.readingText("user_name").ifEmpty { user.readingText("id") }.ifEmpty { "未知用户" }

internal fun readingThreadRoute(article: JSONObject, fallbackBoard: String = ""): Route? {
    val board = article.readingText("board_name").ifEmpty { article.readingText("bname") }.ifEmpty { fallbackBoard }
    val id = article.readingText("group_id").ifEmpty { article.readingText("gid") }.ifEmpty { article.readingText("id") }
    if (id.isBlank() || board.isBlank()) return null
    return Route("thread", article.readingText("title"), board, id)
}

/**
 * Identity for one feed row: the board plus the original article id. Widget
 * feeds such as the top ten can return several floors of the same thread, so
 * the thread/group id must not be used as a LazyColumn key.
 */
internal fun readingArticleIdentity(article: JSONObject, fallbackBoard: String = ""): String {
    val board = article.readingText("board_name").ifEmpty { article.readingText("bname") }.ifEmpty { fallbackBoard }
    val id = article.readingText("id").ifEmpty { article.readingText("article_id") }
    return if (board.isBlank() || id.isBlank()) "" else "$board\u0000$id"
}

internal fun readingArticleKeys(articles: List<JSONObject>, fallbackBoard: String = ""): List<String> {
    val seen = HashMap<String, Int>()
    return articles.mapIndexed { index, article ->
        val identity = readingArticleIdentity(article, fallbackBoard).ifEmpty { "rowAtIndex:$index" }
        val repeat = seen[identity] ?: 0
        seen[identity] = repeat + 1
        if (repeat == 0) identity else "$identity#$repeat"
    }
}

@Composable
private fun ReadingArticleRow(article: JSONObject, fallbackBoard: String = "", selectedThread: String = "", open: (Route) -> Unit) {
    val route = readingThreadRoute(article, fallbackBoard) ?: return
    val details = listOf(
        article.readingText("board_description").ifEmpty { route.board },
        readingUser(article.readingObject("user")),
        readingDate(article.readingText("post_time").ifEmpty { article.readingText("postTime") }),
        "回复 " + article.optInt("reply_count", article.optInt("num")),
    )
    ReadingRow(
        title = route.label.ifBlank { "未命名主题" },
        detail = details.filter(String::isNotBlank).joinToString(" · "),
        tag = "article-${route.id}",
        highlighted = selectedThread.isNotEmpty() && selectedThread == route.id,
        onClick = { open(route) },
    )
}

@Composable
internal fun ReadingPager(pagination: JSONObject, requestedPage: Int, enabled: Boolean, onPage: (Int) -> Unit) {
    val page = pagination.optInt("page_current_count").takeIf { it > 0 } ?: requestedPage
    val pages = maxOf(page, pagination.optInt("page_all_count"))
    if (pages <= 1) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { onPage(page - 1) }, enabled = enabled && page > 1, modifier = Modifier.testTag("page-previous")) {
            Text("上一页")
        }
        Text("$page / $pages", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { onPage(page + 1) }, enabled = enabled && page < pages, modifier = Modifier.testTag("page-next")) {
            Text("下一页")
        }
    }
}

@Composable
private fun ReadingSearch(model: ForumViewModel, epoch: Int, open: (Route) -> Unit) {
    var mode by rememberSaveable(epoch) { mutableStateOf("ai") }
    var query by rememberSaveable(epoch) { mutableStateOf("") }
    var author by rememberSaveable(epoch) { mutableStateOf("") }
    // The field holds what the user typed (a display name such as「谈天说地」
    // or a canonical code such as Test). The article search only accepts the
    // canonical board name, so `boardCode` is what actually gets sent.
    var board by rememberSaveable(epoch) { mutableStateOf("") }
    var boardCode by rememberSaveable(epoch) { mutableStateOf("") }
    var boardTitle by rememberSaveable(epoch) { mutableStateOf("") }
    var boardResolvedFor by rememberSaveable(epoch) { mutableStateOf("") }
    var boardCandidates by remember { mutableStateOf<List<ReadingBoardPick>>(emptyList()) }
    var boardNotice by remember { mutableStateOf("") }
    var resolvingBoard by remember { mutableStateOf(false) }
    var boardJob by remember { mutableStateOf<Job?>(null) }
    var submitted by rememberSaveable(epoch) { mutableStateOf("") }
    var submittedAuthor by rememberSaveable(epoch) { mutableStateOf("") }
    var submittedBoard by rememberSaveable(epoch) { mutableStateOf("") }
    var page by rememberSaveable(epoch) { mutableIntStateOf(1) }
    var lookingUp by remember { mutableStateOf(false) }
    var lookupError by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    // Compose's hide() alone can leave the IME up when the field was never
    // focused through it, so ask the window as well.
    fun dismissKeyboard() {
        focus.clearFocus(force = true)
        keyboardController?.hide()
        (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(view.windowToken, 0)
    }
    val search = readingLoad(
        model, epoch, "Search",
        readingArgs("keyword" to submitted, "author" to submittedAuthor, "board" to submittedBoard, "page" to page, "size" to 30),
        identity = submitted + "\u0000" + submittedAuthor + "\u0000" + submittedBoard,
        enabled = mode == "all" && (submitted.isNotBlank() || submittedAuthor.isNotBlank()),
    )
    val result = search.value
    val articles = result?.readingArray("Articles").orEmpty()
    val pager = result?.readingObject("Pagination") ?: JSONObject()
    val loadedPage = pager.optInt("page_current_count")
    val resultKey = submitted + "\u0000" + submittedAuthor + "\u0000" + submittedBoard
    // Owned here rather than by the results LazyColumn, so the position
    // survives returning from an opened thread even while the result list is
    // absent (loading, failure) and rebuilt.
    val listState = rememberLazyListState()
    var previousPage by rememberSaveable(epoch) { mutableIntStateOf(0) }
    var previousQuery by rememberSaveable(epoch) { mutableStateOf("") }
    // Remember the last good resolution so the visible scope reads as a board
    // name rather than the raw code, including after returning from a thread.
    var submittedBoardTitle by rememberSaveable(epoch) { mutableStateOf("") }
    fun startSearch(keyword: String, username: String, scopedBoard: String) {
        if (submitted == keyword && submittedAuthor == username && submittedBoard == scopedBoard && page == 1) search.refresh()
        submitted = keyword
        submittedAuthor = username
        submittedBoard = scopedBoard
        page = 1
    }
    fun runSearch(keyword: String, username: String, scopedBoard: String) {
        submittedBoardTitle = if (scopedBoard.isEmpty()) "" else boardTitle.ifBlank { scopedBoard }
        startSearch(keyword, username, scopedBoard)
    }
    fun adoptBoard(pick: ReadingBoardPick) {
        boardCode = pick.name
        boardTitle = pick.title
        boardResolvedFor = board.trim()
        boardCandidates = emptyList()
        boardNotice = ""
    }
    // Resolve what the user typed to canonical board codes through the shared
    // board search. A newer lookup cancels the pending one, and a result is
    // dropped if the account switched or the field changed meanwhile, so an
    // old session can never rewrite the current scope.
    var boardLookup by remember { mutableIntStateOf(0) }
    fun resolveBoard(typed: String, done: (ReadingBoardResolution) -> Unit) {
        val generation = ++boardLookup
        resolvingBoard = true
        boardJob?.cancel()
        boardJob = scope.launch {
            try {
                val data = model.readData("SearchBoards", readingArgs("keyword" to typed))
                if (model.sessionEpoch.value != epoch || generation != boardLookup || board.trim() != typed) return@launch
                done(resolveReadingBoard(typed, data.readingArray("board")))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (model.sessionEpoch.value == epoch && generation == boardLookup && board.trim() == typed) {
                    boardCandidates = emptyList()
                    boardNotice = failure.message.orEmpty().ifBlank { "无法查询版面，请重试" }
                }
            } finally {
                if (generation == boardLookup) resolvingBoard = false
            }
        }
    }
    // Preview the resolution while the reader types a display name: one
    // debounced board search that shows the canonical code or the candidates.
    // Submitting reuses the resolved code, so the scope shown is the scope
    // that gets searched. A submit lookup is never cancelled by the preview.
    LaunchedEffect(mode, board) {
        if (mode != "all") return@LaunchedEffect
        val typed = board.trim()
        if (typed.isEmpty() || boardResolvedFor == typed || boardCandidates.isNotEmpty()) return@LaunchedEffect
        delay(350)
        if (resolvingBoard || board.trim() != typed || boardResolvedFor == typed || boardCandidates.isNotEmpty()) {
            return@LaunchedEffect
        }
        resolveBoard(typed) { resolution ->
            when (resolution.status) {
                ReadingBoardStatus.Resolved -> resolution.board?.let { adoptBoard(it) }
                ReadingBoardStatus.Ambiguous -> {
                    boardCode = ""
                    boardCandidates = resolution.matches
                    boardNotice = "「$typed」匹配多个版面，请选择要搜索的版面"
                }
                ReadingBoardStatus.Missing -> {
                    boardCode = ""
                    boardCandidates = emptyList()
                    boardNotice = "没有找到名为「$typed」的版面；请检查名称，或清空版面字段搜索全站"
                }
            }
        }
    }
    val submit: () -> Unit = submit@{
        if (mode == "user" && query.isNotBlank() && !lookingUp) {
            dismissKeyboard()
            val identity = query.trim()
            lookingUp = true
            lookupError = ""
            scope.launch {
                try {
                    val user = model.readData("LookupUser", readingArgs("identity" to identity))
                    if (mode == "user") open(Route("profile", readingUser(user), id = identity))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (mode == "user") lookupError = failure.message.orEmpty().ifBlank { "没有找到用户" }
                } finally {
                    lookingUp = false
                }
            }
        } else if (mode == "all" && (query.isNotBlank() || author.isNotBlank())) {
            dismissKeyboard()
            val keyword = query.trim()
            val username = author.trim()
            val typed = board.trim()
            // Clearing the field is the only way to widen the whole site;
            // unresolved or ambiguous text must not silently become a global
            // search, because the reader believes they scoped to a board.
            when {
                typed.isEmpty() -> runSearch(keyword, username, "")
                boardCode.isNotBlank() && boardResolvedFor == typed ->
                    runSearch(keyword, username, boardCode.trim())
                else -> resolveBoard(typed) { resolution ->
                    if (mode != "all" || board.trim() != typed) return@resolveBoard
                    when (resolution.status) {
                        ReadingBoardStatus.Resolved -> {
                            resolution.board?.let { adoptBoard(it) }
                            runSearch(keyword, username, resolution.board?.name.orEmpty())
                        }
                        ReadingBoardStatus.Ambiguous -> {
                            boardCandidates = resolution.matches
                            boardNotice = "「$typed」匹配多个版面，请选择要搜索的版面"
                        }
                        ReadingBoardStatus.Missing -> {
                            boardCandidates = emptyList()
                            boardNotice = "没有找到名为「$typed」的版面；请检查名称，或清空版面字段搜索全站"
                        }
                    }
                }
            }
        }
    }
    // The tagged box stays full-size, so the root pager's swipe from its centre
    // is unaffected. A tap on blank space dismisses the IME without stealing
    // the click: the gesture only observes the final pass and never consumes,
    // so fields, chips and the horizontal pager keep their gestures.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier.widthIn(max = 760.dp).fillMaxSize().testTag("search-screen")
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                        if (down.isConsumed) return@awaitEachGesture
                        // Watch the Final pass only, so the fields and rows have
                        // already handled the tap and a scroll or a pager drag
                        // has already consumed its moves. Nothing here is ever
                        // consumed, so those gestures are left untouched.
                        var tapped = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                            if (!change.pressed) {
                                tapped = true
                                break
                            }
                        }
                        if (tapped) dismissKeyboard()
                    }
                },
        ) {
            if (mode == "ai") {
                AIChatPanel(
                    model = model,
                    epoch = epoch,
                    open = open,
                    embedded = true,
                    toolbarRoute = Route("search", "搜索"),
                    scrollableHeader = { _, _ ->
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                for ((key, label) in listOf("ai" to "AI 问答", "all" to "全站搜索", "user" to "人物搜索")) {
                                    FilterChip(
                                        selected = mode == key,
                                        onClick = { mode = key; lookupError = "" },
                                        modifier = Modifier.testTag("search-mode-$key"),
                                        label = { Text(label) },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    },
                )
            } else {
            val searchBottomNav = LocalSearchBottomNav.current
            val density = LocalDensity.current
            Column(Modifier.fillMaxSize()) {
            // One container scrolls the whole screen: the form rides away as the
            // reader browses results, giving the list the full viewport, and comes
            // back naturally at the top. Row-level padding lives on the rows
            // themselves, so the list stays full-bleed.
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("search-results"),
                state = listState,
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                item(key = "search-form") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((key, label) in listOf("ai" to "AI 问答", "all" to "全站搜索", "user" to "人物搜索")) {
                                FilterChip(
                                    selected = mode == key,
                                    onClick = { mode = key; lookupError = "" },
                                    modifier = Modifier.testTag("search-mode-$key"),
                                    label = { Text(label) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = {
                                Text(when (mode) {
                                    "user" -> "论坛 ID 或用户名"
                                    "all" -> "输入标题关键词"
                                    else -> "描述你想找的内容"
                                })
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }),
                            trailingIcon = if (query.isNotEmpty()) ({
                                TextButton(onClick = {
                                    query = ""
                                    author = ""
                                    board = ""
                                    boardCode = ""
                                    boardTitle = ""
                                    boardResolvedFor = ""
                                    boardCandidates = emptyList()
                                    boardNotice = ""
                                    submitted = ""
                                    submittedAuthor = ""
                                    submittedBoard = ""
                                    submittedBoardTitle = ""
                                    page = 1
                                    lookupError = ""
                                }, modifier = Modifier.testTag("search-clear")) { Text("清空") }
                            }) else null,
                            modifier = Modifier.fillMaxWidth().testTag("search-query"),
                        )
                        if (mode == "all") {
                            OutlinedTextField(
                                value = author, onValueChange = { author = it }, label = { Text("作者（可选）") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submit() }),
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("search-author"),
                            )
                            OutlinedTextField(
                                value = board,
                                onValueChange = {
                                    board = it
                                    // A code resolved for other text must not survive an edit;
                                    // clearing it also lets the debounced preview re-resolve.
                                    if (it.trim() != boardResolvedFor) {
                                        boardCode = ""
                                        boardResolvedFor = ""
                                    }
                                    boardCandidates = emptyList()
                                    boardNotice = ""
                                },
                                label = { Text("版面（可选，如谈天说地或 Test）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submit() }),
                                trailingIcon = if (board.isNotEmpty()) ({
                                    TextButton(onClick = {
                                        board = ""
                                        boardCode = ""
                                        boardTitle = ""
                                        boardResolvedFor = ""
                                        boardCandidates = emptyList()
                                        boardNotice = ""
                                    }, modifier = Modifier.testTag("search-board-clear")) { Text("清空") }
                                }) else null,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("search-board"),
                            )
                            // Show the scope that will actually be sent: the canonical code
                            // stays visible even when the reader typed a display name, and an
                            // empty scope is stated as the whole site rather than left blank.
                            val scopeText = when {
                                resolvingBoard -> "正在查找版面…"
                                boardCode.isNotBlank() && boardResolvedFor == board.trim() ->
                                    "搜索范围：" + (boardTitle.ifBlank { boardCode }) + "（" + boardCode + "）"
                                board.isBlank() -> "搜索范围：全站所有版面"
                                else -> "搜索范围：尚未确定"
                            }
                            Text(
                                scopeText,
                                Modifier.fillMaxWidth().padding(top = 2.dp).testTag("search-board-scope"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (boardCandidates.isNotEmpty()) {
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (candidate in boardCandidates) {
                                        FilterChip(
                                            selected = false,
                                            onClick = { adoptBoard(candidate) },
                                            label = { Text(candidate.label) },
                                            modifier = Modifier.testTag("search-board-candidate-" + candidate.name),
                                        )
                                    }
                                }
                            }
                            if (boardNotice.isNotBlank()) {
                                Text(
                                    boardNotice,
                                    Modifier.fillMaxWidth().padding(top = 2.dp).testTag("search-board-notice"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        Button(
                            onClick = submit,
                            enabled = when (mode) {
                                "user" -> query.isNotBlank() && !lookingUp
                                "all" -> (query.isNotBlank() || author.isNotBlank()) && !search.loading
                                else -> false
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).testTag("search-submit"),
                        ) {
                            Text(when (mode) {
                                "user" -> "查找人物"
                                "all" -> when {
                                    board.isBlank() -> "开始全站搜索"
                                    boardCode.isNotBlank() && boardResolvedFor == board.trim() -> "在所选版面搜索"
                                    else -> "确定版面后搜索"
                                }
                                else -> "开始 AI 搜索"
                            })
                        }
                    }
                }
                when (mode) {
                    "ai" -> item(key = "search-ai-empty") { ReadingEmpty("AI 搜索尚未配置") }
                    "user" -> item(key = "search-user-state") {
                        if (lookupError.isNotEmpty()) ReadingFailure(lookupError, "search-user-retry", submit)
                        else if (lookingUp) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                        else ReadingEmpty("输入完整论坛 ID 或用户名查找人物")
                    }
                    else -> {
                        if (submitted.isBlank() && submittedAuthor.isBlank()) {
                            item(key = "search-all-empty") { ReadingEmpty("输入关键词或作者开始搜索") }
                        } else {
                            // Keep the applied scope visible above the results so a
                            // board-scoped search is never mistaken for a site-wide one.
                            item(key = "search-results-header") {
                                Column(Modifier.fillMaxWidth()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Text(
                                        if (submittedBoard.isBlank()) "范围：全站所有版面"
                                        else "范围：" + (submittedBoardTitle.ifBlank { submittedBoard }) + "（" + submittedBoard + "）",
                                        Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp)
                                            .testTag("search-scope"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    ReadingStatus(search, "search-retry")
                                    if (result != null) {
                                        if (result.optBoolean("Incomplete")) {
                                            ReadingFailure(
                                                "部分结果 · ${result.optInt("FailedBoards")} 个版面加载失败",
                                                "search-partial-retry", search::refresh,
                                            )
                                        }
                                        if (result.optBoolean("Truncated")) {
                                            Text(
                                                "全站结果受逐版查询上限限制",
                                                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                            if (result != null) {
                                if (articles.isEmpty()) {
                                    item(key = "search-no-results") { ReadingEmpty("没有找到主题") }
                                } else {
                                    itemsIndexed(articles) { _, article -> ReadingArticleRow(article, open = open) }
                                }
                                item(key = "search-pager") { ReadingPager(pager, page, !search.loading) { page = it } }
                            }
                        }
                    }
                }
            }
            if (searchBottomNav != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search-nav-handle")
                        .clickable {
                            if (searchBottomNav.isVisible()) searchBottomNav.hide() else searchBottomNav.reveal()
                        }
                        .pointerInput(searchBottomNav) {
                            val triggerPx = with(density) { 20.dp.toPx() }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var travelY = 0f
                                var last = down.position
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    travelY += ch.position.y - last.y
                                    last = ch.position
                                    if (travelY < -triggerPx) {
                                        ch.consume()
                                        dismissKeyboard()
                                        searchBottomNav.reveal()
                                        break
                                    } else if (travelY > triggerPx && searchBottomNav.isVisible()) {
                                        ch.consume()
                                        searchBottomNav.hide()
                                        break
                                    }
                                }
                            }
                        },
                ) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .width(34.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                        }
                    }
                }
            }
            }
            }
        }
    }
    // A new query starts at the top; a new page of the same query jumps past the
    // form to the results header. The first search of a session lands on the
    // results too, so a short screen shows what was asked for instead of only
    // the form. Returning from a thread changes neither key, so the saved
    // position is kept.
    LaunchedEffect(loadedPage, resultKey) {
        if (loadedPage > 0) {
            when {
                previousPage > 0 && previousQuery == resultKey && previousPage != loadedPage -> listState.scrollToItem(1)
                previousPage > 0 && previousQuery != resultKey -> listState.scrollToItem(0)
                previousPage == 0 -> listState.scrollToItem(1)
            }
            previousPage = loadedPage
            previousQuery = resultKey
        }
    }
    // Scrolling the results away also puts the keyboard away.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) dismissKeyboard()
    }
}

@Composable
private fun ReadingHome(model: ForumViewModel, epoch: Int, open: (Route) -> Unit) {
    // The home modules are peers: 今日十大 (default), 时间线 and 收藏版面.
    // 全部分区, 版面推荐 and 文章收藏 stay reachable from the overflow menu, and
    // each module gets its own saveable state provider so switching modules,
    // changing the theme or opening a thread and coming back keeps its list
    // position.
    var module by rememberSaveable(epoch) { mutableStateOf("top") }
    // Each module publishes its own refresh action under its module key, so
    // the outgoing module's dispose can never clear the new module's action.
    val refreshes = remember(epoch) { mutableStateMapOf<String, () -> Unit>() }
    val states = rememberSaveableStateHolder()
    // Owned by ReadingHome itself, so the position survives a trip to a thread
    // and back even while the feed is refetched and its LazyColumn is absent.
    val topListState = rememberLazyListState()
    // The timeline module is a peer, so its own list keeps its position while
    // the module is hidden or a thread is reading on top of the home page.
    val timelineListState = rememberLazyListState()
    val savedTopViewport = remember(model, epoch) { model.readingCache.topTenViewport }
    // Capture the visible top row synchronously before navigation. The feed's
    // own snapshot after the transition can observe the new route instead.
    val openFromHome: (Route) -> Unit = { route ->
        if (module == "top") {
            model.readingCache.topTenViewport =
                topListState.firstVisibleItemIndex to topListState.firstVisibleItemScrollOffset
        }
        open(route)
    }
    // Publish active module's refresh directly to the root top-right AppBar so
    // 今日十大, 时间线, and 收藏版面 all have one-tap refresh alongside pull-to-refresh.
    val activeHomeRefresh = refreshes[module]
    ReadingToolbarRefresh(
        route = Route("sections", "分区"),
        enabled = activeHomeRefresh != null,
        onRefresh = { activeHomeRefresh?.invoke() },
    )
    val moduleOrder = remember { mapOf("top" to 0, "timeline" to 1, "favorites" to 2) }
    val slideEasing = remember { CubicBezierEasing(0.2f, 0.9f, 0.2f, 1f) }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("sections-screen")) {
        val compact = maxWidth < 360.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modules = listOf(
                        Triple("top", if (compact) "十大" else "今日十大", "home-top"),
                        Triple("timeline", "时间线", "home-timeline"),
                        Triple("favorites", if (compact) "收藏" else "收藏版面", "favorite-boards"),
                    )
                    for ((key, label, tag) in modules) {
                        FilterChip(
                            selected = module == key,
                            onClick = { module = key },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.testTag(tag),
                        )
                    }
                }
                HomeMoreMenu(openFromHome, activeHomeRefresh)
            }
            AnimatedContent(
                targetState = module,
                transitionSpec = {
                    val forward = (moduleOrder[targetState] ?: 0) >= (moduleOrder[initialState] ?: 0)
                    if (forward) {
                        slideInHorizontally(tween(220, easing = slideEasing)) { it } togetherWith
                            slideOutHorizontally(tween(220, easing = slideEasing)) { -(it * 0.25f).toInt() }
                    } else {
                        slideInHorizontally(tween(220, easing = slideEasing)) { -(it * 0.25f).toInt() } togetherWith
                            slideOutHorizontally(tween(220, easing = slideEasing)) { it }
                    }
                },
                label = "home-module-slide",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { activeModule ->
                states.SaveableStateProvider("$epoch/$activeModule") {
                    fun registerFor(key: String): (((() -> Unit)?) -> Unit) = { action ->
                        if (action == null) refreshes.remove(key) else refreshes[key] = action
                    }
                    when (activeModule) {
                        "favorites" -> ReadingFavorites(
                            model, epoch, openFromHome,
                            registerRefresh = registerFor("favorites"),
                        )
                        "timeline" -> ReadingArticleFeed(
                            Route("timeline", "时间线"), model, epoch, openFromHome,
                            embedded = true,
                            registerRefresh = registerFor("timeline"),
                            listState = timelineListState,
                        )
                        else -> ReadingArticleFeed(
                            Route("top", "今日十大"), model, epoch, openFromHome,
                            embedded = true,
                            registerRefresh = registerFor("top"),
                            listState = topListState,
                            restoreViewport = savedTopViewport,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeMoreMenu(open: (Route) -> Unit, refresh: (() -> Unit)?) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("home-more")) {
            Icon(Icons.Default.MoreVert, contentDescription = "更多入口")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("全部分区") },
                onClick = { expanded = false; open(Route("section", "全部分区")) },
                modifier = Modifier.testTag("all-sections"),
            )
            DropdownMenuItem(
                text = { Text("版面推荐") },
                onClick = { expanded = false; open(Route("recommend", "版面推荐")) },
                modifier = Modifier.testTag("home-recommend"),
            )
            DropdownMenuItem(
                text = { Text("文章收藏") },
                onClick = { expanded = false; open(Route("collections", "文章收藏")) },
                modifier = Modifier.testTag("home-collections"),
            )
            if (refresh != null) {
                DropdownMenuItem(
                    text = { Text("刷新") },
                    onClick = { expanded = false; refresh() },
                    modifier = Modifier.testTag("home-refresh"),
                )
            }
        }
    }
}

@Composable
private fun ReadingSections(model: ForumViewModel, epoch: Int, name: String, open: (Route) -> Unit) {
    val section = if (name.isEmpty()) readingLoad(model, epoch, "LoadSections")
        else readingLoad(model, epoch, "LoadSectionTree", readingArgs("name" to name), identity = name)
    var filter by rememberSaveable(name) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        ReadingStatus(section)
        val value = section.value ?: return@Column
        val subsections = value.readingArray(if (name.isEmpty()) "section" else "sub_section")
        val boards = value.readingArray("board")
        if (name.isNotEmpty()) {
            OutlinedTextField(
                filter, { filter = it }, singleLine = true, label = { Text("筛选版面") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        val filtered = boards.filter {
            val keyword = filter.trim()
            it.readingText("name").contains(keyword, ignoreCase = true) ||
                it.readingText("description").contains(keyword, ignoreCase = true)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(subsections) { _, child ->
                val key = child.readingText("name")
                if (key.isNotEmpty()) {
                    val title = child.readingText("description").ifBlank { key }
                    ReadingRow(title, "分区", "section-$key") { open(Route("section", title, board = key)) }
                }
            }
            itemsIndexed(filtered) { _, child -> ReadingBoardRow(child, open) }
            if (filtered.isEmpty() && subsections.isEmpty()) item { ReadingEmpty("暂无可浏览的版面") }
        }
    }
}

@Composable
private fun ReadingBoardRow(board: JSONObject, open: (Route) -> Unit) {
    val name = board.readingText("name")
    if (name.isEmpty()) return
    val title = board.readingText("description").ifBlank { name }
    val stats = listOf(
        name.takeUnless { it == title }.orEmpty(),
        "今主题 " + board.optInt("threads_today_count"),
        "今发帖 " + board.optInt("post_today_count"),
        "在线 " + board.optInt("user_online_count"),
    )
    ReadingRow(title, stats.filter(String::isNotBlank).joinToString(" · "), "board-$name") {
        open(Route("board", title, board = name))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingFavorites(
    model: ForumViewModel,
    epoch: Int,
    open: (Route) -> Unit,
    registerRefresh: (((() -> Unit)?) -> Unit)? = null,
) {
    val favorites = readingLoad(model, epoch, "LoadFavoriteBoards", readingArgs("directory" to "0"))
    var userRefreshing by remember { mutableStateOf(false) }
    val doRefresh: () -> Unit = {
        if (!favorites.loading) {
            userRefreshing = true
            favorites.refresh()
        }
    }
    LaunchedEffect(userRefreshing, favorites.loading) {
        if (userRefreshing && !favorites.loading) userRefreshing = false
    }
    val latestRefresh = rememberUpdatedState(doRefresh)
    DisposableEffect(favorites, registerRefresh) {
        if (registerRefresh != null) registerRefresh.invoke { latestRefresh.value() }
        onDispose { registerRefresh?.invoke(null) }
    }
    if (registerRefresh == null) {
        ReadingToolbarRefresh(Route("favorites", "收藏版面"), enabled = !favorites.loading, onRefresh = doRefresh)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { open(Route("collections", "文章收藏")) }) { Text("查看文章收藏") }
        }
        if (favorites.loading && !userRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("reading-loading"))
        if (favorites.failure.isNotEmpty()) ReadingFailure(favorites.failure, "reading-retry", doRefresh)
        val response = favorites.value ?: return@Column
        val boards = response.readingArray("boards").ifEmpty { response.readingObject("favorite").readingArray("board") }
        PullToRefreshBox(
            isRefreshing = userRefreshing && favorites.loading,
            onRefresh = doRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(boards) { _, board -> ReadingBoardRow(board, open) }
                if (boards.isEmpty()) item { ReadingEmpty("还没有收藏版面") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingBoard(
    route: Route, model: ForumViewModel, epoch: Int, open: (Route) -> Unit,
    selectedThread: String = "", split: Boolean = false,
    initialIndex: Int = 0, initialOffset: Int = 0,
) {
    // The first batch is the route's page; scrolling past the end appends the
    // next contiguous page instead of replacing the list, so older topics stay
    // reachable and the reading position survives a failed append.
    val pages = readingPages(
        model, epoch, "LoadBoard", identity = route.board,
        initialPage = route.number.coerceAtLeast(1),
        argsForPage = { page -> readingArgs("name" to route.board, "page" to page, "size" to 30) },
        paginationOf = { value -> value.readingObject("pagination") },
    )
    val list = rememberLazyListState(initialIndex, initialOffset)
    // A refresh reloads the first batch from the top once it succeeds; a failed
    // one keeps the rows on screen and the current reading position.
    var refreshRequested by remember { mutableStateOf(false) }
    val doRefresh: () -> Unit = {
        // ReadingPages ignores a refresh while a request is in flight; keep
        // the scroll-to-top request in step with it so it never fires later.
        if (!pages.loading && !pages.appending) {
            refreshRequested = true
            pages.refresh()
        }
    }
    LaunchedEffect(refreshRequested, pages.loading) {
        if (!refreshRequested || pages.loading) return@LaunchedEffect
        if (pages.error.isEmpty() && pages.pages.isNotEmpty()) list.scrollToItem(0)
        refreshRequested = false
    }
    // The app bar refresh belongs to this board only while its own Route is
    // current; a wide-screen board pane beside a thread registers under a
    // different route, so it cannot cover the thread's refresh.
    ReadingToolbarRefresh(route, enabled = !pages.loading && !pages.appending, onRefresh = doRefresh)
    var pinnedOpen by rememberSaveable(route.board) { mutableStateOf(false) }
    val first = pages.pages.firstOrNull()
    var favoriteOverride by remember(route.board, first) { mutableStateOf<Boolean?>(null) }
    var changingFavorite by remember { mutableStateOf(false) }
    var favoriteError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val pullState = rememberBottomPullState()
    Column(Modifier.fillMaxSize().testTag("board-screen")) {
        if (pages.loading && !refreshRequested) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("reading-loading"))
        if (pages.error.isNotEmpty()) ReadingFailure(pages.error, "board-retry", doRefresh)
        val value = first ?: return@Column
        val boardName = value.readingText("name").ifEmpty { route.board }
        val favorite = favoriteOverride ?: value.optBoolean("is_favorite")
        // Appended pages can repeat a row that a later flush moved across the
        // page boundary; the first occurrence wins so it is never listed twice.
        val seen = HashSet<String>()
        val articles = pages.pages.flatMap { it.readingArray("article") }
            .filter { article ->
                val identity = readingArticleIdentity(article, boardName)
                // Rows without an id still render; only real duplicates from
                // the page boundary are dropped.
                identity.isEmpty() || seen.add(identity)
            }
        val loadedPage = value.readingObject("pagination").optInt("page_current_count")
            .takeIf { page -> page > 0 } ?: route.number.coerceAtLeast(1)
        val openThread: (Route) -> Unit = { target ->
            if (target.id != selectedThread) {
                open(target.copy(target = "board:$loadedPage:${list.firstVisibleItemIndex}:${list.firstVisibleItemScrollOffset}"))
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshRequested && pages.loading,
            onRefresh = doRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("board-list")
                    .loadReadingPageAtEnd(
                        list,
                        enabled = !pages.loading && !pages.appending && pages.appendError.isEmpty() && pages.hasMore,
                        onMore = pages::loadMore,
                        pullState = pullState,
                    ),
                state = list,
            ) {
                item {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    value.readingText("description").ifBlank { route.label.ifBlank { boardName } },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        changingFavorite = true
                                        favoriteError = ""
                                        scope.launch {
                                            try {
                                                model.readData("SetFavorite", readingArgs("board" to boardName, "directory" to "0", "favorite" to !favorite))
                                                favoriteOverride = !favorite
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                favoriteError = failure.message.orEmpty().ifBlank { "收藏操作失败" }
                                            } finally {
                                                changingFavorite = false
                                            }
                                        }
                                    },
                                    enabled = !changingFavorite,
                                    modifier = Modifier.testTag("board-favorite"),
                                ) { Text(if (favorite) "取消收藏" else "收藏版面") }
                                if (!value.optBoolean("is_read_only") && value.optBoolean("allow_post", true)) {
                                    TextButton(onClick = { open(Route("compose", "发帖", board = boardName)) }) { Text("发帖") }
                                }
                            }
                            if (favoriteError.isNotBlank()) ReadingFailure(favoriteError, "board-favorite-error")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                val (pinned, regular) = articles.partition { it.optBoolean("is_top") }
                if (pinned.isNotEmpty()) item {
                    ReadingRow(
                        if (pinnedOpen) "▾ 收起置顶主题（${pinned.size}）" else "▸ 查看置顶主题（${pinned.size}）",
                        tag = "board-pinned",
                        surfaceColor = MaterialTheme.colorScheme.surfaceVariant,
                    ) { pinnedOpen = !pinnedOpen }
                }
                if (pinnedOpen) itemsIndexed(pinned) { _, article -> ReadingArticleRow(article, boardName, selectedThread, openThread) }
                itemsIndexed(regular) { _, article -> ReadingArticleRow(article, boardName, selectedThread, openThread) }
                if (articles.isEmpty()) item { ReadingEmpty("暂无主题") }
                if (articles.isNotEmpty()) item("board-footer") {
                    ReadingBottomLoadFooter(
                        pullState = pullState,
                        loading = pages.appending,
                        hasMore = pages.hasMore,
                        error = pages.appendError,
                        onRetry = pages::retryAppend,
                        onLoadMore = pages::loadMore,
                        loadingTag = "board-appending",
                        errorTag = "board-append-retry",
                    )
                }
            }
        }
    }
}

/**
 * Row shared by the 今日十大 / 时间线 feeds: avatar, title with the Chinese
 * board name beneath, and a right-aligned column holding the reply badge,
 * author and post time. Trailing "(N)" counts the widget appends to titles are
 * removed by the shared core, with a guard here for older cached responses.
 */
@Composable
private fun ReadingFeedRow(
    article: JSONObject,
    fallbackBoard: String,
    model: ForumViewModel,
    tag: String,
    open: (Route) -> Unit,
    showReplies: Boolean = true,
    onClick: ((Route) -> Unit)? = null,
) {
    val route = readingThreadRoute(article, fallbackBoard) ?: return
    val board = article.readingText("board_description")
        .ifEmpty { article.readingText("board_name") }
        .ifEmpty { article.readingText("bname") }
        .ifEmpty { route.board }
    val title = route.label.replace(Regex("\\s*[（(]\\d+[）)]\\s*$"), "").ifBlank { "未命名主题" }
    val user = article.readingObject("user")
    val userId = user.readingText("id")
    val author = readingUser(user)
    val time = readingDate(article.readingText("post_time").ifEmpty { article.readingText("postTime") })
    val replies = maxOf(
        article.optInt("reply_count"),
        article.optInt("num"),
        (article.optInt("id_count") - 1).coerceAtLeast(0),
    )
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp)
            .background(MaterialTheme.colorScheme.surface)
            .testTag(tag)
            .clickable { (onClick ?: open)(route) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ReadingAvatar(
            user, model, size = 38.dp,
            open = if (userId.isNotBlank() && !userId.startsWith("IWhisper")) {
                { open(Route("profile", author, id = userId)) }
            } else null,
        )
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                board,
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(Modifier.widthIn(max = 112.dp), horizontalAlignment = Alignment.End) {
            if (showReplies) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                    Text(
                        "$replies 回复",
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Text(
                author,
                Modifier.padding(top = if (showReplies) 4.dp else 0.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
            if (time.isNotBlank()) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadingArticleFeed(
    route: Route,
    model: ForumViewModel,
    epoch: Int,
    open: (Route) -> Unit,
    embedded: Boolean = false,
    registerRefresh: (((() -> Unit)?) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    restoreViewport: Pair<Int, Int>? = null,
) {
    val operation = when (route.page) {
        "timeline" -> "LoadTimeline"
        "collections" -> "LoadCollection"
        "recommend" -> "LoadRecommendations"
        else -> "LoadTopTen"
    }
    // Feeds page the same way boards do: the first response stays on screen and
    // scrolling past the end appends the next contiguous page. The widget
    // feeds (十大 / 推荐) answer without a pagination block, so hasMore stays
    // false and the list simply ends.
    val pages = readingPages(
        model, epoch, operation, identity = route.page,
        initialPage = route.number.coerceAtLeast(1),
        argsForPage = { page -> readingArgs("page" to page, "size" to 30) },
        paginationOf = { value -> value.readingObject("pagination") },
    )
    // A feed is a digest rather than a reading position, so showing it again
    // asks the server again. Only the first page is re-read
    // ([ReadingPages.reload]); the appended pages stay in place, so a list the
    // reader had scrolled past the end of keeps its extent and its position
    // instead of collapsing back to the first batch — returning from a thread
    // used to clamp the list back to the first page. A list that starts empty
    // is already being fetched by [readingPages], so only a restored one is
    // re-read here.
    //
    // The first page is where new replies land, so rows can move down while the
    // reader is away. The top row is captured by its stable key before the
    // reload and put back afterwards; a row that was deleted leaves the list
    // where the answer put it. The third field stamps the revision at capture
    // time, so an answer from an earlier request cannot consume the anchor.
    var pendingAnchor by remember(listState) { mutableStateOf<Triple<String, Int, Int>?>(null) }
    // A successful explicit refresh returns to the first page at the top; a
    // failed one keeps the loaded rows and the reader's position.
    var refreshRequested by remember { mutableStateOf(false) }
    val doRefresh: () -> Unit = {
        // The silent reload leaves loading/appending false, so the guard uses
        // busy: an explicit refresh pressed into an in-flight request would be
        // dropped by [ReadingPages] and would look like a dead button.
        if (!pages.busy) {
            // The explicit refresh owns the destination: it drops the appended
            // pages and starts over at the top, so no silent anchor may fight it.
            pendingAnchor = null
            refreshRequested = true
            pages.refresh()
        }
    }
    // Both the standalone button and the embedded home menu run the same
    // explicit refresh, so both drop the appended pages and return to the top.
    // The registry callback is stable, so the effect below is not re-registered
    // on every recomposition.
    val latestRefresh = rememberUpdatedState(doRefresh)
    DisposableEffect(pages, embedded) {
        if (embedded) registerRefresh?.invoke({ latestRefresh.value() })
        onDispose { if (embedded) registerRefresh?.invoke(null) }
    }
    if (!embedded) {
        ReadingToolbarRefresh(route, enabled = !pages.busy, onRefresh = doRefresh)
    }
    LaunchedEffect(refreshRequested, pages.loading) {
        if (!refreshRequested || pages.loading) return@LaunchedEffect
        if (pages.error.isEmpty() && pages.pages.isNotEmpty()) listState.scrollToItem(0)
        refreshRequested = false
    }
    val scope = rememberCoroutineScope()
    val pullState = rememberBottomPullState()
    var collectionError by remember { mutableStateOf("") }
    // The embedded top module owns `top-screen` so the home regression that
    // scrolls its rows keeps matching; the embedded timeline keeps the same
    // screen tag its standalone route uses.
    val screenTag = when {
        route.page == "top" -> "top-screen"
        else -> "${route.page}-screen"
    }
    Column(Modifier.fillMaxSize().testTag(screenTag)) {
        if (pages.loading && !refreshRequested) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("reading-loading"))
        if (pages.error.isNotEmpty()) ReadingFailure(pages.error, "${route.page}-retry", doRefresh)
        if (collectionError.isNotEmpty()) ReadingFailure(collectionError, "collection-error")
        val value = pages.pages.firstOrNull() ?: return@Column
        val articles = pages.pages.flatMap { it.readingArray("article") }
        val ordered = if (route.page == "timeline") {
            articles.sortedByDescending { it.readingText("post_time").toLongOrNull() ?: 0L }
        } else {
            articles
        }
        // Widget feeds such as the top ten may return several floors of the
        // same thread; key on board + original article id so keys stay unique.
        val keys = readingArticleKeys(ordered)
        // A restored list is already on screen from cache, so ask for its first
        // page only after the visible row is known. That ordering lets the very
        // first frame carry an anchor even when the reload answers immediately.
        // A leave position saved by the home top module is the intended target
        // even if the list has not applied it yet, so it anchors instead.
        LaunchedEffect(pages) {
            if (!pages.wasRestored) return@LaunchedEffect
            val saved = restoreViewport?.takeIf { embedded && model.readingCache.topTenViewport == it }
            // An empty answer has no row to hold onto; coerceIn would also
            // throw on an empty key list.
            val captured = when {
                keys.isEmpty() -> null
                saved != null -> keys.getOrNull(saved.first.coerceIn(0, keys.lastIndex))
                    ?.let { it to saved.second }
                else -> keys.getOrNull(listState.firstVisibleItemIndex)
                    ?.let { it to listState.firstVisibleItemScrollOffset }
            }
            // Stamp the revision before the request, so the effect below ignores
            // its own first run (no answer yet) and acts only on this response.
            // If the silent reload is dropped, there is no answer to wait for.
            val stamp = pages.revision
            if (pages.reload()) {
                pendingAnchor = captured?.let { (key, offset) -> Triple(key, offset, stamp) }
            }
        }
        LaunchedEffect(pages.revision) {
            val anchor = pendingAnchor ?: return@LaunchedEffect
            if (pages.revision == anchor.third) return@LaunchedEffect
            pendingAnchor = null
            val index = keys.indexOf(anchor.first)
            if (index >= 0 && index != listState.firstVisibleItemIndex) {
                listState.scrollToItem(index, anchor.second)
            }
        }
        // Restore the pending leave position once the feed has data, then
        // consume it so a later module switch does not reset the list again.
        LaunchedEffect(listState, restoreViewport, ordered.isNotEmpty()) {
            if (!embedded || ordered.isEmpty()) return@LaunchedEffect
            val saved = restoreViewport ?: return@LaunchedEffect
            if (model.readingCache.topTenViewport != saved) return@LaunchedEffect
            listState.scrollToItem(saved.first.coerceIn(0, ordered.lastIndex), saved.second)
            if (model.readingCache.topTenViewport == saved) model.readingCache.topTenViewport = null
        }
        val listModifier = when (route.page) {
            "top" -> Modifier.fillMaxSize().testTag("top-list")
            else -> Modifier.fillMaxSize().testTag("${route.page}-list")
        }
        PullToRefreshBox(
            isRefreshing = refreshRequested && pages.loading,
            onRefresh = doRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                listModifier
                    .loadReadingPageAtEnd(
                        listState,
                        enabled = !pages.loading && !pages.appending && pages.appendError.isEmpty() && pages.hasMore,
                        onMore = pages::loadMore,
                        pullState = pullState,
                    ),
                state = listState,
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (ordered.isEmpty() && !pages.loading) item { ReadingEmpty("暂无主题") }
                itemsIndexed(ordered, key = { index, _ -> keys[index] }) { index, article ->
                    if (route.page == "top") {
                        ReadingFeedRow(
                            article, "", model,
                            "top-article-${readingArticleIdentity(article, "").replace('\u0000', '-')}", open,
                        )
                    } else {
                        ReadingFeedRow(
                            article, "", model,
                            "article-${readingThreadRoute(article, "")?.id.orEmpty()}", open,
                            showReplies = route.page != "timeline",
                        ) { thread ->
                            if (route.page != "collections") open(thread)
                            else scope.launch {
                                collectionError = ""
                                try {
                                    model.call("RememberCollection", readingArgs("board" to thread.board, "id" to thread.id))
                                    open(thread)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    collectionError = failure.message.orEmpty().ifBlank { "无法打开收藏" }
                                }
                            }
                        }
                    }
                }
                if (ordered.isNotEmpty()) item("feed-footer") {
                    ReadingBottomLoadFooter(
                        pullState = pullState,
                        loading = pages.appending,
                        hasMore = pages.hasMore,
                        error = pages.appendError,
                        onRetry = pages::retryAppend,
                        onLoadMore = pages::loadMore,
                        loadingTag = "feed-appending",
                        errorTag = "feed-append-retry",
                    )
                }
            }
        }
    }
}
