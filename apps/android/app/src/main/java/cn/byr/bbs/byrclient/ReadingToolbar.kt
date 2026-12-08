package cn.byr.bbs.byrclient

import androidx.compose.foundation.layout.RowScope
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
 * Optional secondary app-bar action slot (e.g. thread collect star next to
 * refresh, or PM compose-with-subject button next to refresh) owned by a route.
 */
internal class ReadingToolbarExtraAction(
    val route: Route,
    private val contentState: State<@Composable RowScope.() -> Unit>,
) {
    @Composable
    fun Render(scope: RowScope) {
        contentState.value.invoke(scope)
    }
}

/**
 * App-bar actions published by screens for the root `TopAppBar`.
 *
 * Keying on the whole [Route] keeps a wide-screen board pane from answering for
 * the thread beside it, and token unregistering guarantees an outgoing screen's
 * `onDispose` never clears the incoming route's action.
 */
internal class ReadingToolbarRegistry {
    private val actions = mutableStateMapOf<Route, ReadingToolbarAction>()
    private val extras = mutableStateMapOf<Route, ReadingToolbarExtraAction>()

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

    fun registerExtra(
        route: Route,
        content: State<@Composable RowScope.() -> Unit>,
    ): ReadingToolbarExtraAction {
        val extra = ReadingToolbarExtraAction(route, content)
        extras[route] = extra
        return extra
    }

    fun unregisterExtra(extra: ReadingToolbarExtraAction) {
        if (extras[extra.route] === extra) extras.remove(extra.route)
    }

    fun actionFor(route: Route): ReadingToolbarAction? = actions[route]

    fun extraFor(route: Route): ReadingToolbarExtraAction? = extras[route]
}

internal val LocalReadingToolbar = compositionLocalOf<ReadingToolbarRegistry?> { null }

/**
 * Publish this page's refresh action to the root app bar for the lifetime of
 * the page.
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
 * Publish optional extra top-right action buttons rendered directly beside the
 * refresh icon for [route].
 */
@Composable
internal fun ReadingToolbarExtra(route: Route, content: @Composable RowScope.() -> Unit) {
    val registry = LocalReadingToolbar.current ?: return
    val contentState = rememberUpdatedState(content)
    DisposableEffect(registry, route) {
        val extra = registry.registerExtra(route, contentState)
        onDispose { registry.unregisterExtra(extra) }
    }
}

/** Renders all registered top-right actions (extra actions + refresh) for [route]. */
@Composable
internal fun RowScope.ReadingToolbarSlot(registry: ReadingToolbarRegistry, route: Route) {
    registry.extraFor(route)?.Render(this)
    registry.actionFor(route)?.let { ReadingToolbarActionButton(it) }
}

/**
 * The app-bar button for a registered refresh action: a round-arrow refresh
 * icon with the accessible name 「刷新」.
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
