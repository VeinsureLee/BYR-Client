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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun profileDetailFields(user: JSONObject): List<Pair<String, String>> = buildList {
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
}.filter { (_, value) -> value.isNotBlank() }

@Composable
internal fun FlowProfile(route: Route, model: ForumViewModel, open: (Route) -> Unit) {
    val own = route.id.isBlank()
    val resource = if (own) flowResource(model, "Self")
    else flowResource(model, "LookupUser", flowArgs("identity" to route.id))
    val epoch by model.sessionEpoch.collectAsState()
    val action = rememberFlowAction()
    val scope = rememberCoroutineScope()
    var blocking by remember(route, epoch) { mutableStateOf(false) }
    var headerSwiped by remember(route, epoch) { mutableStateOf(false) }

    // On-demand, board-by-board historical post scan state for this profile,
    // persisted in ForumViewModel per session epoch so returning from an opened
    // thread keeps the user profile, already-scanned boards and scroll position
    // synchronously on frame 1 without clamping back to index 0.
    val cacheKey = route.id.ifBlank { "__self__" }
    val restored = remember(cacheKey, epoch) { model.getProfilePostsSnapshot(epoch, cacheKey) ?: ProfilePostsSnapshot() }
    val user = (resource.data as? JSONObject) ?: restored.user
    val userKey = route.id.ifBlank { user?.flowText("id").orEmpty() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = restored.scrollIndex,
        initialFirstVisibleItemScrollOffset = restored.scrollOffset,
    )
    var postsStarted by remember(cacheKey, epoch) { mutableStateOf(restored.started) }
    var postsCursor by remember(cacheKey, epoch) { mutableIntStateOf(restored.cursor) }
    var postsBoardPage by remember(cacheKey, epoch) { mutableIntStateOf(restored.boardPage) }
    var postsHasMore by remember(cacheKey, epoch) { mutableStateOf(restored.hasMore) }
    var postsScanned by remember(cacheKey, epoch) { mutableIntStateOf(restored.scanned) }
    var postsTotalBoards by remember(cacheKey, epoch) { mutableIntStateOf(restored.totalBoards) }
    var postsCheckingBoard by remember(cacheKey, epoch) { mutableStateOf(restored.checkingBoard) }
    var postsUpdatedAt by remember(cacheKey, epoch) { mutableLongStateOf(restored.updatedAt) }
    var postsLoading by remember(cacheKey, epoch) { mutableStateOf(false) }
    var postsError by remember(cacheKey, epoch) { mutableStateOf("") }
    val postBatches = remember(cacheKey, epoch) {
        mutableStateListOf<ProfileBoardBatch>().apply { addAll(restored.batches) }
    }
    var scanJob by remember(cacheKey, epoch) { mutableStateOf<Job?>(null) }

    fun persistPostsSnapshot(
        scrollIndex: Int = listState.firstVisibleItemIndex,
        scrollOffset: Int = listState.firstVisibleItemScrollOffset,
    ) {
        model.putProfilePostsSnapshot(
            epoch,
            cacheKey,
            ProfilePostsSnapshot(
                user = user,
                scrollIndex = scrollIndex,
                scrollOffset = scrollOffset,
                started = postsStarted,
                cursor = postsCursor,
                boardPage = postsBoardPage,
                hasMore = postsHasMore,
                scanned = postsScanned,
                totalBoards = postsTotalBoards,
                checkingBoard = postsCheckingBoard,
                updatedAt = postsUpdatedAt,
                batches = postBatches.toList(),
            ),
        )
    }

    LaunchedEffect(user) {
        if (user != null) persistPostsSnapshot()
    }

    DisposableEffect(cacheKey, epoch) {
        onDispose { persistPostsSnapshot() }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) headerSwiped = false
    }

    fun loadNextPostsBatch(authorId: String, forceRefreshStructure: Boolean = false) {
        if (postsLoading || !postsHasMore || authorId.isBlank() || authorId.startsWith("IWhisper")) return
        postsStarted = true
        postsLoading = true
        postsError = ""
        persistPostsSnapshot()
        scanJob = scope.launch {
            var refreshFlag = forceRefreshStructure
            var addedThisPull = 0
            val targetPostsPerPull = 4
            try {
                while (postsHasMore && addedThisPull < targetPostsPerPull) {
                    val remaining = (targetPostsPerPull - addedThisPull).coerceAtLeast(1)
                    val data = model.call(
                        "SearchUserPostsStep",
                        flowArgs(
                            "author" to authorId,
                            "cursor" to postsCursor,
                            "boardPage" to postsBoardPage,
                            "minPosts" to remaining,
                            "maxBoardsPerStep" to 6,
                            "size" to 20,
                            "refresh" to refreshFlag,
                        ),
                    ).optJSONObject("data") ?: break
                    refreshFlag = false
                    postsCursor = data.optInt("nextCursor", postsCursor)
                    postsBoardPage = data.optInt("nextBoardPage", 1)
                    postsScanned = data.optInt("scannedBoards", postsScanned)
                    postsTotalBoards = data.optInt("totalBoards", postsTotalBoards)
                    postsCheckingBoard = data.optString("lastCheckedBoard", postsCheckingBoard)
                    postsHasMore = data.optBoolean("hasMore", false)
                    postsUpdatedAt = System.currentTimeMillis()
                    if (data.optBoolean("found")) {
                        val rawBatches = data.optJSONArray("batches").readingObjects()
                        if (rawBatches.isNotEmpty()) {
                            rawBatches.forEach { b ->
                                val board = b.optString("board")
                                val boardTitle = b.optString("boardDescription").ifBlank { board }
                                val pageNum = b.optInt("boardPage", 1)
                                val totalPages = b.optInt("boardTotalPages", pageNum)
                                val articles = b.optJSONArray("articles").readingObjects()
                                val batchKey = "$board#$pageNum"
                                if (articles.isNotEmpty() && postBatches.none { it.key == batchKey }) {
                                    postBatches.add(ProfileBoardBatch(batchKey, board, boardTitle, pageNum, totalPages, articles))
                                    addedThisPull += articles.size
                                }
                            }
                        } else {
                            val board = data.optString("board")
                            val boardTitle = data.optString("boardDescription").ifBlank { board }
                            val pageNum = data.optInt("boardPage", 1)
                            val totalPages = data.optInt("boardTotalPages", pageNum)
                            val articles = data.optJSONArray("articles").readingObjects()
                            val batchKey = "$board#$pageNum"
                            if (articles.isNotEmpty() && postBatches.none { it.key == batchKey }) {
                                postBatches.add(ProfileBoardBatch(batchKey, board, boardTitle, pageNum, totalPages, articles))
                                addedThisPull += articles.size
                            }
                        }
                    }
                    persistPostsSnapshot()
                    if (data.optBoolean("completeBatch")) break
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                postsError = failure.message.orEmpty().ifBlank { "搜索历史发帖失败，请重试" }
            } finally {
                postsLoading = false
                scanJob = null
                persistPostsSnapshot()
            }
        }
    }

    fun refreshProfileAndPosts(authorId: String) {
        scanJob?.cancel()
        scanJob = null
        postsLoading = false
        postsError = ""
        postsCursor = 0
        postsBoardPage = 1
        postsHasMore = true
        postsScanned = 0
        postsTotalBoards = 0
        postsCheckingBoard = ""
        postsUpdatedAt = 0L
        postBatches.clear()
        model.clearProfilePostsSnapshot(epoch, cacheKey)
        resource.reload()
        loadNextPostsBatch(authorId, forceRefreshStructure = true)
    }

    val resolvedUserId = user?.flowText("id").orEmpty().ifBlank { route.id }
    val canSearchHistoryPosts = resolvedUserId.isNotBlank() && !resolvedUserId.startsWith("IWhisper")
    val pullState = rememberBottomPullState()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .testTag("profile-screen")
                .loadReadingPageAtEnd(
                    listState,
                    enabled = postsStarted && postsHasMore && !postsLoading && postsError.isBlank() && canSearchHistoryPosts,
                    onMore = { loadNextPostsBatch(resolvedUserId) },
                    pullState = pullState,
                ),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Only occupy index 0 with a loading/status banner when there is no
            // cached user yet or an explicit error/notice; otherwise a silent
            // background refresh on return would insert/remove index 0 and shift
            // the restored historical-posts reading position.
            val showStatusItem = (resource.loading && user == null) ||
                resource.error.isNotEmpty() || action.error.isNotEmpty() || action.notice.isNotEmpty()
            if (showStatusItem) {
                item("status") {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowStatus(resource)
                        FlowFeedback(action)
                    }
                }
            }
            if (user != null) {
                item("header") {
                    val name = user.flowUser()
                    val id = resolvedUserId
                    val faceUrl = user.flowText("face_url")
                    val extendedColors = LocalForumColors.current
                    val triggerAskAiForUser: () -> Unit = {
                        headerSwiped = false
                        val summary = profileDetailFields(user).joinToString("\n") { (k, v) -> "$k：$v" }
                        val quote = FloorQuotePayload(
                            kind = "user",
                            userId = id,
                            author = name.ifBlank { id },
                            content = summary.ifBlank { "北邮人论坛用户 $id" },
                        )
                        val quoteId = model.stageFloorQuote(quote)
                        open(Route("aiChat", "AI 问答", target = "quote:$quoteId"))
                    }
                    SwipeToAskAiBox(
                        itemKey = "profile-header-$userKey",
                        enabled = !own && id.isNotBlank(),
                        isOpen = headerSwiped,
                        onOpenChange = { headerSwiped = it },
                        askTag = "profile-ask-ai-$id",
                        onAskAi = triggerAskAiForUser,
                        shape = RoundedCornerShape(14.dp),
                        horizontalEdgeInset = 16.dp,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().testTag("profile-header-card"),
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
                                if (!own && id.isNotBlank()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Button(
                                            onClick = { open(Route("conversation", label = name.ifBlank { id }, id = id)) },
                                            modifier = Modifier.heightIn(min = 44.dp).testTag("profile-pm"),
                                        ) { Text("发私信") }
                                        TextButton(
                                            onClick = { blocking = true },
                                            enabled = !action.busy,
                                            modifier = Modifier.heightIn(min = 44.dp),
                                        ) { Text("加入黑名单", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (own) {
                item("own-entries") {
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
            }
            if (user != null) {
                item("details") {
                    FlowProfileDetails(user)
                }
            }
            if (user != null && canSearchHistoryPosts) {
                item("history-posts-header") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().testTag("profile-posts-card"),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("历史发帖", style = MaterialTheme.typography.titleMedium)
                                    val updatedLabel = if (postsUpdatedAt > 0L) {
                                        " · 更新于 " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(postsUpdatedAt))
                                    } else ""
                                    Text(
                                        when {
                                            !postsStarted -> "点击按版面顺序逐个查找，单次凑满 4 篇即停，下滑继续加载"
                                            postsTotalBoards > 0 -> "已检查 $postsScanned / $postsTotalBoards 个版面 · 已找到 ${postBatches.sumOf { it.articles.size }} 篇$updatedLabel"
                                            else -> "正在准备版面目录…"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!postsStarted) {
                                    Button(
                                        onClick = { loadNextPostsBatch(resolvedUserId) },
                                        modifier = Modifier.heightIn(min = 44.dp).testTag("profile-posts-load"),
                                    ) { Text("查看历史发帖") }
                                } else {
                                    OutlinedButton(
                                        onClick = { refreshProfileAndPosts(resolvedUserId) },
                                        modifier = Modifier.heightIn(min = 40.dp).testTag("profile-posts-refresh"),
                                    ) { Text("更新") }
                                }
                            }
                        }
                    }
                }

                items(postBatches, key = { it.key }) { batch ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().testTag("profile-posts-board-${batch.board}"),
                    ) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(LocalForumColors.current.subtleSurface)
                                    .clickable {
                                        persistPostsSnapshot()
                                        open(Route("board", batch.boardTitle, board = batch.board))
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    if (batch.totalPages > 1) "${batch.boardTitle}（${batch.board} · 第 ${batch.page}/${batch.totalPages} 页）"
                                    else "${batch.boardTitle}（${batch.board}）",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "${batch.articles.size} 篇",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            batch.articles.forEachIndexed { idx, article ->
                                val threadRoute = readingThreadRoute(article, batch.board)
                                if (threadRoute != null) {
                                    val detail = listOf(
                                        readingDate(article.readingText("post_time").ifEmpty { article.readingText("postTime") }),
                                        "回复 " + article.optInt("reply_count", article.optInt("num")),
                                    ).filter(String::isNotBlank).joinToString(" · ")
                                    Column(
                                        Modifier.fillMaxWidth()
                                            .clickable {
                                                persistPostsSnapshot()
                                                open(threadRoute)
                                            }
                                            .testTag("profile-post-${threadRoute.id}")
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            threadRoute.label.ifBlank { "未命名主题" },
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (detail.isNotBlank()) {
                                            Text(
                                                detail,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (idx < batch.articles.lastIndex) {
                                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                if (postsStarted) {
                    item("history-posts-footer") {
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            ReadingBottomLoadFooter(
                                pullState = pullState,
                                loading = postsLoading,
                                hasMore = postsHasMore,
                                error = postsError,
                                onRetry = { loadNextPostsBatch(resolvedUserId) },
                                onLoadMore = { loadNextPostsBatch(resolvedUserId) },
                                loadingTag = "profile-posts-loading",
                                errorTag = "profile-posts-retry",
                                loadingText = if (postsTotalBoards > 0) {
                                    "顺序查找中（$postsScanned/$postsTotalBoards · ${postsCheckingBoard.ifBlank { "…" }}）"
                                } else {
                                    "正在顺序查找历史发帖…"
                                },
                                pullHint = "继续上拉查找下一批",
                                triggeredHint = "正在触发查找…",
                                endText = if (postBatches.isEmpty()) "已查全部 $postsTotalBoards 个版面，未找到公开历史发帖" else "已查全部 $postsTotalBoards 个版面",
                            )
                            if (postsLoading) {
                                TextButton(onClick = {
                                    scanJob?.cancel()
                                    scanJob = null
                                    postsLoading = false
                                }) { Text("停止查找") }
                            } else if (postsHasMore && postsError.isBlank()) {
                                OutlinedButton(
                                    onClick = { loadNextPostsBatch(resolvedUserId) },
                                    modifier = Modifier.heightIn(min = 42.dp).testTag("profile-posts-more"),
                                ) {
                                    Text("继续查找（或上拉加载）")
                                }
                            }
                        }
                    }
                }
            }
        }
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
    val fields = remember(user) { profileDetailFields(user) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        SelectionContainer {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                fields.forEach { (label, value) ->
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
            val title = entry.flowText("Title")
            FlowCard(title, "$board · ${flowTime(entry.optLong("VisitedAt"))}", "history-$id") {
                if (board.isNotBlank() && id.isNotBlank()) open(Route("thread", title, board = board, id = id))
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
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReadingAvatar(
                        user, model, size = 34.dp,
                        open = if (name.isNotBlank()) ({ open(Route("profile", user.flowUser(), id = name)) }) else null,
                    )
                    TextButton(onClick = { open(Route("profile", user.flowUser(), id = name)) }, modifier = Modifier.weight(1f)) {
                        Text(user.flowUser(), Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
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
    val clientUpdate by model.clientUpdate.collectAsState()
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
            Column {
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
                HorizontalDivider(Modifier.padding(start = 50.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("settings-ai-memory")
                        .clickable { open(Route("aiMemory", "AI 记忆与偏好")) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Default.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("AI 记忆与偏好", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "管理长期记忆、跨对话历史记忆与回答偏好",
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
                Text("当前版本 ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (BuildConfig.FORUM_BASE_URL.isEmpty()) {
                    TextButton(
                        onClick = { model.checkForClientUpdate(manual = true) },
                        enabled = !clientUpdate.checking,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings-client-update"),
                    ) {
                        Text(
                            if (clientUpdate.checking) "正在检查更新" else "检查客户端更新",
                            Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Start,
                        )
                    }
                    clientUpdate.notice?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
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
