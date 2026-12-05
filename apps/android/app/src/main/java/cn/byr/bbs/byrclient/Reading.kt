package cn.byr.bbs.byrclient

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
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

    fun get(epoch: Int, action: String, identity: String, request: String): JSONObject? =
        records[Key(epoch, action, identity, request)]

    fun put(epoch: Int, action: String, identity: String, request: String, data: JSONObject) {
        records[Key(epoch, action, identity, request)] = data
        while (records.size > 24) records.entries.iterator().run { next(); remove() }
    }

    fun clear() = records.clear()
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
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            if (retry != null) TextButton(onClick = retry, modifier = Modifier.testTag(tag)) { Text("重试") }
        }
    }
}

@Composable
internal fun ReadingEmpty(message: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ReadingRow(title: String, detail: String = "", tag: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag)
            .background(if (highlighted) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (detail.isNotBlank()) {
            Text(detail, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider()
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
    var board by rememberSaveable(epoch) { mutableStateOf("") }
    var submitted by rememberSaveable(epoch) { mutableStateOf("") }
    var submittedAuthor by rememberSaveable(epoch) { mutableStateOf("") }
    var submittedBoard by rememberSaveable(epoch) { mutableStateOf("") }
    var page by rememberSaveable(epoch) { mutableIntStateOf(1) }
    var lookingUp by remember { mutableStateOf(false) }
    var lookupError by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val search = readingLoad(
        model, epoch, "Search",
        readingArgs("keyword" to submitted, "author" to submittedAuthor, "board" to submittedBoard, "page" to page, "size" to 30),
        identity = submitted + "\u0000" + submittedAuthor + "\u0000" + submittedBoard,
        enabled = mode == "all" && (submitted.isNotBlank() || submittedAuthor.isNotBlank()),
    )
    val submit: () -> Unit = {
        if (mode == "user" && query.isNotBlank() && !lookingUp) {
            focus.clearFocus()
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
            focus.clearFocus()
            val keyword = query.trim()
            val username = author.trim()
            val scopedBoard = board.trim()
            if (submitted == keyword && submittedAuthor == username && submittedBoard == scopedBoard && page == 1) search.refresh()
            submitted = keyword
            submittedAuthor = username
            submittedBoard = scopedBoard
            page = 1
        }
    }
    Column(Modifier.fillMaxSize().testTag("search-screen").padding(horizontal = 12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, label) in listOf("ai" to "AI 搜索", "all" to "全站搜索", "user" to "人物搜索")) {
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
                    submitted = ""
                    submittedAuthor = ""
                    submittedBoard = ""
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
                value = board, onValueChange = { board = it }, label = { Text("版面（可选，例如 Test）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("search-board"),
            )
        }
        Button(
            onClick = submit,
            enabled = when (mode) {
                "user" -> query.isNotBlank() && !lookingUp
                "all" -> (query.isNotBlank() || author.isNotBlank()) && !search.loading
                else -> false
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("search-submit"),
        ) {
            Text(when (mode) {
                "user" -> "查找人物"
                "all" -> "开始全站搜索"
                else -> "开始 AI 搜索"
            })
        }
        when (mode) {
            "ai" -> ReadingEmpty("AI 搜索尚未配置")
            "user" -> if (lookupError.isNotEmpty()) ReadingFailure(lookupError, "search-user-retry", submit)
                else if (lookingUp) LinearProgressIndicator(Modifier.fillMaxWidth())
                else ReadingEmpty("输入完整论坛 ID 或用户名查找人物")
            else -> {
                if (submitted.isBlank() && submittedAuthor.isBlank()) {
                    ReadingEmpty("输入关键词或作者开始搜索")
                } else {
                    ReadingStatus(search, "search-retry")
                    val result = search.value
                    if (result != null) {
                        if (result.optBoolean("Incomplete")) {
                            ReadingFailure("部分结果 · ${result.optInt("FailedBoards")} 个版面加载失败", "search-partial-retry", search::refresh)
                        }
                        if (result.optBoolean("Truncated")) {
                            Text("全站结果受逐版查询上限限制", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                        }
                        val articles = result.readingArray("Articles")
                        val pager = result.readingObject("Pagination")
                        val loadedPage = pager.optInt("page_current_count")
                        val listState = rememberLazyListState()
                        var previousPage by rememberSaveable { mutableIntStateOf(0) }
                        var previousQuery by rememberSaveable { mutableStateOf("") }
                        val resultKey = submitted + "\u0000" + submittedAuthor + "\u0000" + submittedBoard
                        LaunchedEffect(loadedPage, resultKey) {
                            if (previousPage > 0 && (previousPage != loadedPage || previousQuery != resultKey)) listState.scrollToItem(0)
                            previousPage = loadedPage
                            previousQuery = resultKey
                        }
                        LazyColumn(Modifier.weight(1f).testTag("search-results"), state = listState) {
                            if (articles.isEmpty()) item { ReadingEmpty("没有找到主题") }
                            itemsIndexed(articles) { _, article -> ReadingArticleRow(article, open = open) }
                        }
                        ReadingPager(pager, page, !search.loading) { page = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingHome(model: ForumViewModel, epoch: Int, open: (Route) -> Unit) {
    var showFavorites by rememberSaveable(epoch) { mutableStateOf(true) }
    val states = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize().testTag("sections-screen")) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(!showFavorites, { showFavorites = false }, { Text("全部分区") }, modifier = Modifier.testTag("all-sections"))
            FilterChip(showFavorites, { showFavorites = true }, { Text("收藏版面") }, modifier = Modifier.testTag("favorite-boards"))
            TextButton(onClick = { open(Route("timeline", "时间线")) }, modifier = Modifier.testTag("home-timeline")) { Text("时间线") }
            TextButton(onClick = { open(Route("top", "今日十大")) }, modifier = Modifier.testTag("home-top")) { Text("今日十大") }
            TextButton(onClick = { open(Route("recommend", "版面推荐")) }, modifier = Modifier.testTag("home-recommend")) { Text("版面推荐") }
        }
        states.SaveableStateProvider(if (showFavorites) "favorites" else "sections") {
            if (showFavorites) ReadingFavorites(model, epoch, open) else ReadingSections(model, epoch, "", open)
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

@Composable
private fun ReadingFavorites(model: ForumViewModel, epoch: Int, open: (Route) -> Unit) {
    val favorites = readingLoad(model, epoch, "LoadFavoriteBoards", readingArgs("directory" to "0"))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { open(Route("collections", "文章收藏")) }) { Text("文章收藏") }
            TextButton(onClick = favorites::refresh, enabled = !favorites.loading) { Text("刷新版面") }
        }
        ReadingStatus(favorites)
        val response = favorites.value ?: return@Column
        val boards = response.readingArray("boards").ifEmpty { response.readingObject("favorite").readingArray("board") }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(boards) { _, board -> ReadingBoardRow(board, open) }
            if (boards.isEmpty()) item { ReadingEmpty("还没有收藏版面") }
        }
    }
}

@Composable
private fun ReadingBoard(
    route: Route, model: ForumViewModel, epoch: Int, open: (Route) -> Unit,
    selectedThread: String = "", split: Boolean = false,
    initialIndex: Int = 0, initialOffset: Int = 0,
) {
    var page by rememberSaveable(route.board) { mutableIntStateOf(route.number.coerceAtLeast(1)) }
    val board = readingLoad(model, epoch, "LoadBoard", readingArgs("name" to route.board, "page" to page, "size" to 30), identity = route.board)
    var pinnedOpen by rememberSaveable(route.board) { mutableStateOf(false) }
    var favoriteOverride by remember(route.board, board.value) { mutableStateOf<Boolean?>(null) }
    var changingFavorite by remember { mutableStateOf(false) }
    var favoriteError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().testTag("board-screen")) {
        ReadingStatus(board)
        val value = board.value ?: return@Column
        val boardName = value.readingText("name").ifEmpty { route.board }
        val favorite = favoriteOverride ?: value.optBoolean("is_favorite")
        val articles = value.readingArray("article")
        val pagination = value.readingObject("pagination")
        val loadedPage = pagination.optInt("page_current_count")
        val list = rememberLazyListState(initialIndex, initialOffset)
        val openThread: (Route) -> Unit = { target ->
            if (target.id != selectedThread) {
                // The split reader parses this as "board:<page>:<index>:<offset>";
                // both the board list and its wide-screen sibling use it so the
                // replacement thread keeps the list position.
                val sourcePage = loadedPage.takeIf { it > 0 } ?: page
                open(target.copy(target = "board:$sourcePage:${list.firstVisibleItemIndex}:${list.firstVisibleItemScrollOffset}"))
            }
        }
        var previousPage by rememberSaveable { mutableIntStateOf(0) }
        LaunchedEffect(loadedPage) {
            if (previousPage > 0 && previousPage != loadedPage) list.scrollToItem(0)
            previousPage = loadedPage
        }
        LazyColumn(Modifier.weight(1f).testTag("board-list"), state = list) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(value.readingText("description").ifBlank { route.label.ifBlank { boardName } }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = board::refresh, enabled = !board.loading) { Text("刷新") }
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
            val (pinned, regular) = articles.partition { it.optBoolean("is_top") }
            if (pinned.isNotEmpty()) item {
                ReadingRow(if (pinnedOpen) "收起置顶主题" else "查看置顶主题（${pinned.size}）", tag = "board-pinned") {
                    pinnedOpen = !pinnedOpen
                }
            }
            if (pinnedOpen) itemsIndexed(pinned) { _, article -> ReadingArticleRow(article, boardName, selectedThread, openThread) }
            itemsIndexed(regular) { _, article -> ReadingArticleRow(article, boardName, selectedThread, openThread) }
            if (articles.isEmpty()) item { ReadingEmpty("暂无主题") }
        }
        ReadingPager(pagination, page, !board.loading) { page = it }
    }
}

@Composable
private fun ReadingArticleFeed(route: Route, model: ForumViewModel, epoch: Int, open: (Route) -> Unit) {
    var page by rememberSaveable(route.page) { mutableIntStateOf(route.number.coerceAtLeast(1)) }
    val operation = when (route.page) {
        "timeline" -> "LoadTimeline"
        "collections" -> "LoadCollection"
        "recommend" -> "LoadRecommendations"
        else -> "LoadTopTen"
    }
    val feed = readingLoad(model, epoch, operation, readingArgs("page" to page, "size" to 30))
    val scope = rememberCoroutineScope()
    var collectionError by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().testTag("${route.page}-screen")) {
        ReadingStatus(feed)
        if (collectionError.isNotEmpty()) ReadingFailure(collectionError, "collection-error")
        val value = feed.value ?: return@Column
        val articles = value.readingArray("article")
        val ordered = if (route.page == "timeline") articles.sortedByDescending { it.readingText("post_time").toLongOrNull() ?: 0L } else articles
        val pager = value.readingObject("pagination")
        val list = rememberLazyListState()
        var previousPage by rememberSaveable { mutableIntStateOf(0) }
        val loadedPage = pager.optInt("page_current_count")
        LaunchedEffect(loadedPage) {
            if (previousPage > 0 && previousPage != loadedPage) list.scrollToItem(0)
            previousPage = loadedPage
        }
        TextButton(onClick = feed::refresh, enabled = !feed.loading, modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp)) {
            Text("刷新")
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 8.dp)) {
            if (ordered.isEmpty()) item { ReadingEmpty("暂无主题") }
            itemsIndexed(ordered) { _, article ->
                ReadingArticleRow(article) { thread ->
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
        ReadingPager(pager, page, !feed.loading) { page = it }
    }
}
