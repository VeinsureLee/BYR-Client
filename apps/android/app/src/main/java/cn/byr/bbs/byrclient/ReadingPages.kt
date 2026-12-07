package cn.byr.bbs.byrclient

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Incrementally loaded pages of one list request. The first batch is the
 * caller's [initialPage]; [loadMore] appends the next contiguous page. Errors
 * from the first batch clear the list only when a refresh succeeds, while
 * append errors keep the loaded rows and require an explicit [retryAppend].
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
    }

    fun refresh() {
        if (inFlight) return
        load(basePage, replace = true)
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

    private fun load(page: Int, replace: Boolean) {
        if (inFlight) return
        inFlight = true
        if (replace) {
            loading = true
            error = ""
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
                    model.readingCache.invalidate(epoch, operation, identity)
                    appendError = ""
                    retryPage = null
                }
                model.readingCache.put(epoch, operation, identity, key, data)
                if (replace) loaded.clear()
                loaded.add(LoadedPage(page, data))
                retryPage = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = failure.message.orEmpty().ifBlank { "请求失败，请重试" }
                if (replace) {
                    error = message
                } else {
                    appendError = message
                    retryPage = page
                }
            } finally {
                if (replace) loading = false else appending = false
                inFlight = false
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
 * Requests one more page when the user keeps pulling down past the end of the
 * list. A short list whose content does not fill the viewport also qualifies.
 * The gesture never consumes scroll, and at most one request fires per gesture;
 * [NestedScrollConnection.onPostFling] resets that guard.
 */
@Composable
internal fun Modifier.loadReadingPageAtEnd(
    list: LazyListState,
    enabled: Boolean,
    onMore: () -> Unit,
): Modifier {
    val currentEnabled = rememberUpdatedState(enabled)
    val currentOnMore = rememberUpdatedState(onMore)
    val threshold = with(LocalDensity.current) { 16.dp.toPx() }
    val connection = remember(threshold, list) {
        object : NestedScrollConnection {
            private var armed = false
            private var pulled = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (!currentEnabled.value || list.canScrollForward || available.y >= 0f) {
                    pulled = 0f
                    return Offset.Zero
                }
                pulled += -available.y
                if (!armed && pulled >= threshold) {
                    armed = true
                    currentOnMore.value()
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                armed = false
                pulled = 0f
                return Velocity.Zero
            }
        }
    }
    return nestedScroll(connection)
}
