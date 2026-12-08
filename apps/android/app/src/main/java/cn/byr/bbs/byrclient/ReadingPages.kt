package cn.byr.bbs.byrclient

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Incrementally loaded pages of one list request. The first batch is the
 * caller's [initialPage]; [loadMore] appends the next contiguous page. Errors
 * from the first batch clear the list only when a refresh succeeds, while
 * append errors keep the loaded rows and require an explicit [retryAppend].
 *
 * Two ways of asking again, with deliberately different scope:
 * - [refresh] is the explicit refresh button: drop every page and the cached
 *   requests behind them, then show the first page again from the top.
 * - [reload] is the silent refresh a feed does when it is shown again: it
 *   replaces the first page's data and keeps the appended pages (and their
 *   cache) untouched, so returning from a thread does not shrink a list the
 *   reader had scrolled past its first page.
 */
internal class ReadingPages internal constructor(
    private val model: ForumViewModel,
    private val scope: CoroutineScope,
    private val epoch: Int,
    private val operation: String,
    private val identity: String,
    initialPage: Int,
    private val argsForPage: (Int) -> JSONObject,
    private val paginationOf: (JSONObject) -> JSONObject,
) {
    private class LoadedPage(val page: Int, val data: JSONObject)

    private val basePage = initialPage.coerceAtLeast(1)
    private val loaded = mutableStateListOf<LoadedPage>()
    private var inFlight = false
    private var retryPage: Int? = null

    val pages: List<JSONObject> get() = loaded.map { it.data }
    // Starts true so the first frame after construction shows progress rather
    // than an empty page; the restore below clears it when cache had rows.
    var loading by mutableStateOf(true)
        private set
    var appending by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
        private set
    var appendError by mutableStateOf("")
        private set

    /**
     * True when the list was rebuilt from cached pages, i.e. it is being shown
     * again (returning from a detail page, switching a module back). Such a
     * list is not empty, so [readingPages] will not fetch it; the caller asks
     * for the silent [reload] instead. A list that starts empty already has its
     * first response on the way.
     */
    var wasRestored = false
        private set

    /**
     * Counts first-page answers (successes and, for [refresh], failures). A
     * caller that started a silent [reload] watches this instead of the data
     * identity, because a feed can legitimately answer with the same rows.
     */
    var revision by mutableIntStateOf(0)
        private set

    /** A missing positive page total means no more. */
    private fun continues(data: JSONObject): Boolean {
        val pagination = paginationOf(data)
        val current = pagination.optInt("page_current_count")
        val total = pagination.optInt("page_all_count")
        return current > 0 && total > 0 && current < total
    }

    /** The latest response decides. */
    val hasMore: Boolean
        get() = loaded.lastOrNull()?.data?.let(::continues) ?: false

    internal val isEmpty: Boolean get() = loaded.isEmpty()

    /**
     * Any request is outstanding, including the silent [reload], which keeps
     * [loading] and [appending] false so it cannot move the rows on screen.
     * Callers that would otherwise offer an explicit refresh use this to stay
     * disabled, because [load] ignores a second request.
     */
    var busy by mutableStateOf(false)
        private set

    init {
        // Restore the consecutive pages already fetched for this exact request
        // so returning to a list does not drop the scroll extent.
        var page = basePage
        while (true) {
            val request = argsForPage(page)
            val data = model.readingCache.get(epoch, operation, identity, request.toString()) ?: break
            loaded.add(LoadedPage(page, data))
            if (!continues(data)) break
            page++
        }
        // A list rebuilt from cache is already complete for now; only an empty
        // one still has its first response outstanding.
        loading = loaded.isEmpty()
        wasRestored = loaded.isNotEmpty()
    }

    fun refresh() {
        if (inFlight) return
        load(basePage, replace = true, keepPages = false)
    }

    /**
     * Re-reads only the first page and leaves the appended pages untouched.
     * Used when a feed is shown again (for example after a detail page closes):
     * the first response is refreshed in place, so a list the reader had
     * scrolled past the end of still has its second page below and its
     * scroll position stays inside the same extent. A failure keeps every row
     * and stays quiet; only [refresh] reports a failure, because only it
     * promised a fresh list from the top.
     *
     * Returns whether the request actually started: a silent reload that lands
     * while another request is in flight is dropped, and the caller must not
     * wait for an answer that will never come.
     */
    fun reload(): Boolean {
        if (inFlight) return false
        load(basePage, replace = true, keepPages = loaded.isNotEmpty())
        return true
    }

    fun loadMore() {
        if (inFlight || error.isNotEmpty() || appendError.isNotEmpty() || !hasMore) return
        val last = loaded.lastOrNull() ?: return
        load(last.page + 1, replace = false)
    }

    fun retryAppend() {
        if (inFlight) return
        val page = retryPage ?: return
        load(page, replace = false)
    }

    private fun load(page: Int, replace: Boolean, keepPages: Boolean = false) {
        if (inFlight) return
        inFlight = true
        busy = true
        if (replace) {
            // A silent reload keeps the rows on screen, so it must not raise the
            // loading bar: that bar sits above the list and would shift the
            // restored reading position down by its own height.
            if (!keepPages) {
                loading = true
                error = ""
            }
        } else {
            appending = true
            appendError = ""
        }
        val request = argsForPage(page)
        val key = request.toString()
        scope.launch {
            try {
                val data = model.readData(operation, request)
                if (model.sessionEpoch.value != epoch) return@launch
                if (replace) {
                    appendError = ""
                    retryPage = null
                    // The first page answered, so an earlier explicit failure is
                    // stale even when the answer only replaced the first page.
                    error = ""
                    if (keepPages && loaded.isNotEmpty()) {
                        // Replace the first page in place; appended pages and
                        // their cache entries stay valid, so returning to the
                        // feed does not shrink the extent the list is scrolled in.
                        loaded[0] = LoadedPage(page, data)
                        // A response that now reports the first page as the last
                        // page means the appended pages are gone on the server.
                        if (!continues(data) && loaded.size > 1) {
                            loaded.subList(1, loaded.size).clear()
                        }
                    } else {
                        model.readingCache.invalidate(epoch, operation, identity)
                        loaded.clear()
                        loaded.add(LoadedPage(page, data))
                    }
                } else {
                    loaded.add(LoadedPage(page, data))
                }
                model.readingCache.put(epoch, operation, identity, key, data)
                retryPage = null
                if (replace) revision++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message.orEmpty().ifBlank { "请求失败，请重试" }
                if (replace) {
                    // A silent reload with rows already visible leaves them and
                    // its failure unreported; [refresh] is the explicit retry.
                    if (!keepPages) error = message
                } else {
                    appendError = message
                    retryPage = page
                }
                // A failure still ends the request, so a caller waiting for
                // the answer can drop its pending anchor instead of holding a
                // stale row target for an unrelated later answer.
                if (replace) revision++
            } finally {
                if (replace) {
                    if (!keepPages) loading = false
                } else {
                    appending = false
                }
                inFlight = false
                busy = false
            }
        }
    }
}

@Composable
internal fun readingPages(
    model: ForumViewModel,
    epoch: Int,
    operation: String,
    identity: String,
    initialPage: Int = 1,
    argsForPage: (Int) -> JSONObject,
    paginationOf: (JSONObject) -> JSONObject,
): ReadingPages {
    val scope = rememberCoroutineScope()
    val pages = remember(model, epoch, operation, identity, initialPage) {
        ReadingPages(model, scope, epoch, operation, identity, initialPage, argsForPage, paginationOf)
    }
    LaunchedEffect(pages) {
        if (pages.isEmpty) pages.refresh()
    }
    return pages
}

/**
 * Tracks overscroll pull progress at the bottom of a scrollable list so the
 * footer can render crisp animated feedback instead of feeling unresponsive.
 */
internal class BottomPullState {
    var pullFraction by mutableFloatStateOf(0f)
    var pulling by mutableStateOf(false)
    var triggered by mutableStateOf(false)
}

@Composable
internal fun rememberBottomPullState(): BottomPullState = remember { BottomPullState() }

private val BottomReleaseEasing = CubicBezierEasing(0.2f, 0.9f, 0.2f, 1f)

/**
 * Requests one more page when the user keeps pulling up past the end of the
 * list. A short list whose content does not fill the viewport also qualifies.
 * When [pullState] is supplied, overscroll distance smoothly drives footer
 * animations even when no more pages remain, and springs back on release.
 */
@Composable
internal fun Modifier.loadReadingPageAtEnd(
    list: LazyListState,
    enabled: Boolean,
    onMore: () -> Unit,
    pullState: BottomPullState? = null,
): Modifier {
    val currentEnabled = rememberUpdatedState(enabled)
    val currentOnMore = rememberUpdatedState(onMore)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val threshold = with(density) { 24.dp.toPx() }
    val visualRange = with(density) { 64.dp.toPx() }
    val connection = remember(threshold, visualRange, list, pullState, scope) {
        object : NestedScrollConnection {
            private var armed = false
            private var pulled = 0f
            private var resetJob: Job? = null

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (list.canScrollForward) {
                    if (pulled > 0f) {
                        pulled = 0f
                        pullState?.pullFraction = 0f
                        pullState?.pulling = false
                        pullState?.triggered = false
                    }
                    return Offset.Zero
                }
                if (available.y < 0f) {
                    resetJob?.cancel()
                    pulled = (pulled + -available.y).coerceAtMost(visualRange * 1.4f)
                    pullState?.pulling = true
                    pullState?.pullFraction = (pulled / visualRange).coerceIn(0f, 1.25f)
                    if (currentEnabled.value && !armed && pulled >= threshold) {
                        armed = true
                        pullState?.triggered = true
                        currentOnMore.value()
                    }
                } else if (available.y > 0f && pulled > 0f) {
                    pulled = (pulled - available.y).coerceAtLeast(0f)
                    pullState?.pullFraction = (pulled / visualRange).coerceIn(0f, 1.25f)
                    if (pulled <= 0.5f) {
                        pullState?.pulling = false
                        pullState?.triggered = false
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                armed = false
                pulled = 0f
                val state = pullState
                if (state != null) {
                    state.pulling = false
                    state.triggered = false
                    val from = state.pullFraction
                    if (from > 0.005f) {
                        resetJob?.cancel()
                        resetJob = scope.launch {
                            animate(from, 0f, animationSpec = tween(200, easing = BottomReleaseEasing)) { value, _ ->
                                state.pullFraction = value
                            }
                        }
                    } else {
                        state.pullFraction = 0f
                    }
                }
                return Velocity.Zero
            }
        }
    }
    return nestedScroll(connection)
}

/**
 * Animated bottom-of-list footer shared across boards, timelines, threads and
 * profile post histories. Shows live pull-up progress while overscrolling, a
 * crisp loading pill while fetching, retry feedback on error, or a clean end marker.
 */
@Composable
internal fun ReadingBottomLoadFooter(
    pullState: BottomPullState,
    loading: Boolean,
    hasMore: Boolean,
    error: String = "",
    onRetry: (() -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
    loadingTag: String = "",
    errorTag: String = "append-retry",
    loadingText: String = "正在加载更多…",
    pullHint: String = "继续上拉加载更多",
    triggeredHint: String = "正在触发加载…",
    endText: String = "已经到底啦",
    showEndLabel: Boolean = true,
) {
    if (error.isNotEmpty()) {
        ReadingFailure(error, errorTag, onRetry)
        return
    }
    val pull = pullState.pullFraction.coerceIn(0f, 1.25f)
    val extraPad = (pull * 18f).dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = tween(180, easing = BottomReleaseEasing))
            .padding(top = 10.dp + extraPad * 0.35f, bottom = 18.dp + extraPad * 0.65f, start = 16.dp, end = 16.dp)
            .let { base -> if (loading && loadingTag.isNotBlank()) base.testTag(loadingTag) else base },
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(loadingText, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            pull > 0.03f -> {
                val progress = pull.coerceIn(0f, 1f)
                val scale = 0.92f + 0.14f * progress
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (hasMore) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (hasMore) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasMore) {
                            CircularProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = progress * 180f },
                                strokeWidth = 2.dp,
                            )
                            Text(
                                if (pullState.triggered) triggeredHint else pullHint,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        } else {
                            Text(endText, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            hasMore -> {
                Row(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .let { m -> if (onLoadMore != null) m.clickable(onClick = onLoadMore) else m }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        "上拉加载更多",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            showEndLabel -> {
                Text(
                    "— $endText —",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
