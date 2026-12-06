package cn.byr.bbs.byrclient

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * One refresh action a reading screen lends to the root app bar. [enabled]
 * and [refresh] read state owned by the screen, so the bar always sees the
 * newest loading flag and closure without the screen re-registering on every
 * recomposition.
 */
internal class ReadingToolbarAction(
    val route: Route,
    private val enabledState: State<Boolean>,
    private val refreshState: State<() -> Unit>,
) {
    fun enabled(): Boolean = enabledState.value

    fun invoke() = refreshState.value()
}

/**
 * Refresh actions published by reading screens for the root `TopAppBar`.
 *
 * Screens live inside the NavHost content while the app bar belongs to the
 * root `Scaffold`, so each page registers under its own [Route] and the bar
 * looks up exactly the route that is current right now. Keying on the whole
 * route (not the page name) keeps a wide-screen board pane from answering for
 * the thread being read: both panes are composed together but their routes
 * differ. Registrations are tokens, so an outgoing screen's `onDispose` can
 * only remove its own action and never the one the next route already
 * published.
 */
internal class ReadingToolbarRegistry {
    private val actions = mutableStateMapOf<Route, ReadingToolbarAction>()

    fun register(
        route: Route,
        enabled: State<Boolean>,
        refresh: State<() -> Unit>,
    ): ReadingToolbarAction {
        val action = ReadingToolbarAction(route, enabled, refresh)
        actions[route] = action
        return action
    }

    fun unregister(action: ReadingToolbarAction) {
        if (actions[action.route] === action) actions.remove(action.route)
    }

    fun actionFor(route: Route): ReadingToolbarAction? = actions[route]
}

internal val LocalReadingToolbar = compositionLocalOf<ReadingToolbarRegistry?> { null }

/**
 * Publish this page's refresh action to the root app bar for the lifetime of
 * the page. [enabled] and [onRefresh] are updated on every recomposition, so
 * callers can pass plain values and lambdas that close over changing state.
 */
@Composable
internal fun ReadingToolbarRefresh(route: Route, enabled: Boolean, onRefresh: () -> Unit) {
    val registry = LocalReadingToolbar.current ?: return
    val enabledState = rememberUpdatedState(enabled)
    val refreshState = rememberUpdatedState(onRefresh)
    DisposableEffect(registry, route) {
        val action = registry.register(route, enabledState, refreshState)
        onDispose { registry.unregister(action) }
    }
}

/**
 * The app-bar button for a registered action: a round-arrow refresh icon with
 * the accessible name 「刷新」. The tag follows the page so the existing
 * thread and board regressions keep finding the action.
 */
@Composable
internal fun ReadingToolbarActionButton(action: ReadingToolbarAction) {
    IconButton(
        onClick = action::invoke,
        enabled = action.enabled(),
        modifier = Modifier.testTag(
            when (action.route.page) {
                "thread" -> "thread-refresh"
                "board" -> "board-refresh"
                else -> action.route.page + "-refresh"
            },
        ),
    ) {
        Icon(Icons.Default.Refresh, contentDescription = "刷新")
    }
}
