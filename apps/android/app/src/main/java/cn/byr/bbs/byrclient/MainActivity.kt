package cn.byr.bbs.byrclient

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private val forum by viewModels<ForumViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val connection by forum.connection.collectAsStateWithLifecycle()
            val username by forum.username.collectAsStateWithLifecycle()
            val epoch by forum.sessionEpoch.collectAsStateWithLifecycle()
            val preferences by forum.preferences.collectAsStateWithLifecycle()
            val dark = when (preferences.optInt("theme")) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }
            SideEffect {
                val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.BLACK)
                enableEdgeToEdge(style, style)
            }
            val density = LocalDensity.current
            val scale = preferences.optDouble("fontScale", 1.0).toFloat().coerceIn(.8f, 1.4f)
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale)) {
                ForumTheme(scheme = preferences.optString("colorScheme"), dark = dark) {
                    Surface(
                        modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        when {
                            !connection.ready -> Startup(connection, forum::restore)
                            username.isBlank() -> LoginScreen(forum)
                            else -> key(epoch) {
                                ForumNavigation(forum) {
                                    Toast.makeText(this, "再返回一次退出应用", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal data class Route(
    val page: String,
    val label: String = "",
    val board: String = "",
    val id: String = "",
    val target: String = "",
    val number: Int = 1,
) {
    fun encode(): String = Uri.encode(
        JSONObject().put("page", page).put("label", label).put("board", board)
            .put("id", id).put("target", target).put("number", number).toString(),
    )

    companion object {
        fun decode(input: String?): Route {
            if (input.isNullOrEmpty()) return Route("search", "搜索")
            val json = JSONObject(input)
            return Route(
                json.getString("page"), json.optString("label"), json.optString("board"),
                json.optString("id"), json.optString("target"), json.optInt("number", 1),
            )
        }
    }
}

private data class Tab(val route: Route, val icon: ImageVector)
private val tabs = listOf(
    Tab(Route("search", "搜索"), Icons.Default.Search),
    Tab(Route("sections", "分区"), Icons.Default.Menu),
    Tab(Route("compose", "发帖"), Icons.Default.Add),
    Tab(Route("messages", "消息"), Icons.Default.Email),
    Tab(Route("profile", "我的"), Icons.Default.Person),
)

/** Root destinations a horizontal swipe can page through, in bar order. */
private val swipeTabs = tabs.filter { it.route.page != "compose" }
private val readingPages = setOf(
    "search", "sections", "section", "board", "thread", "timeline", "favorites",
    "collections", "vote", "bet", "media", "top", "recommend",
)

/**
 * A detail screen is pushed as the single `screen/{entry}` destination; the
 * bottom-bar modules are one `roots` destination holding a horizontal pager.
 */
private const val DetailRoute = "screen/{entry}"
private const val RootsRoute = "roots"

internal class SearchBottomNavController(
    val isVisible: () -> Boolean,
    val reveal: () -> Unit,
    val hide: () -> Unit,
)

internal val LocalSearchBottomNav = staticCompositionLocalOf<SearchBottomNavController?> { null }

/** Pages with their own editing, playback, zoom or viewer gestures: they must
 *  not turn a horizontal drag into a back/forward navigation. */
private val swipeExcludedPages = setOf("compose", "mailCompose", "media", "login")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ForumNavigation(model: ForumViewModel, exitNotice: () -> Unit) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val foregroundEntryId = rememberUpdatedState(entry?.id)
    val destination = entry?.destination?.route
    // Root modules live in one horizontally paged destination, so a drag shows
    // the outgoing and incoming pages side by side and settles on whichever
    // covers half the viewport, instead of waiting for the gesture to commit
    // before a small slide-in plays.
    val pagerState = rememberPagerState { swipeTabs.size }
    val scope = rememberCoroutineScope()
    val current = when {
        destination == RootsRoute -> swipeTabs.getOrNull(pagerState.currentPage)?.route
            ?: swipeTabs.first().route
        else -> Route.decode(entry?.arguments?.getString("entry"))
    }
    val tab = tabs.firstOrNull { it.route == current }
    val hasBottomBar = (destination == RootsRoute || tab != null) && current.page != "compose"
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // On the Search / AI Q&A root page, hide the bottom navigation bar by default
    // so the conversation gets maximum vertical space; dragging up on the input
    // box (or bottom handle in classic search modes) summons it cleanly.
    var searchNavRevealed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(current.page, keyboardVisible, destination) {
        if (current.page != "search" || keyboardVisible || destination != RootsRoute) {
            searchNavRevealed = false
        }
    }
    val showBottomBar = hasBottomBar && !keyboardVisible && (current.page != "search" || searchNavRevealed)
    val searchNavController = remember {
        SearchBottomNavController(
            isVisible = { searchNavRevealed },
            reveal = { searchNavRevealed = true },
            hide = { searchNavRevealed = false },
        )
    }
    var lastBack by remember { mutableStateOf(0L) }
    BackHandler(enabled = destination == RootsRoute) {
        if (current.page == "search" && searchNavRevealed) {
            searchNavRevealed = false
            return@BackHandler
        }
        // A side tab returns to the first root page before the app itself can
        // be exited, matching the reading direction of the pager.
        if (pagerState.currentPage != 0) {
            scope.launch { pagerState.animateScrollToPage(0) }
            return@BackHandler
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastBack < 2_000L) activity.finish() else exitNotice()
        lastBack = now
    }
    val back: () -> Unit = { nav.popBackStack() }

    // Direction of the shift the next page plays: +1 enters from the right,
    // -1 from the left, 0 appears in place. User events set the pending value
    // themselves (a bottom-bar tap explicitly passes 0); a step with no event
    // behind it is the system Back button leaving a detail page.
    var pendingDirection by remember { mutableStateOf<Int?>(null) }
    var previousEntryId by remember { mutableStateOf<String?>(entry?.id) }
    var previousWasDetail by remember { mutableStateOf(destination == DetailRoute) }
    val direction = remember(entry?.id) {
        pendingDirection ?: when {
            previousEntryId == null -> 0
            previousWasDetail -> -1
            else -> 0
        }
    }
    SideEffect {
        if (entry?.id != previousEntryId) {
            pendingDirection = null
            previousEntryId = entry?.id
            previousWasDetail = destination == DetailRoute
        }
    }

    val open: (Route) -> Unit = { route ->
        val currentEntry = nav.currentBackStackEntry
        val currentRoute = Route.decode(currentEntry?.arguments?.getString("entry"))
        if (currentRoute == route && destination == DetailRoute) {
            // Re-tapping the same destination should not grow the back stack.
        } else if (route.page == "thread" && route.target.startsWith("board:") && currentRoute.page == "thread" &&
            currentEntry?.destination?.route == DetailRoute
        ) {
            // Wide-screen sibling selection replaces the open thread instead of
            // stacking a second reader; the board pane position lives in target.
            pendingDirection = 1
            nav.navigate("screen/" + route.encode()) {
                popUpTo(currentEntry.destination.id) { inclusive = true }
            }
        } else {
            // All detail screens share one destination, so launchSingleTop would
            // collapse a drill-down (for example conversation -> composer) into
            // one entry and make Back skip a level.
            pendingDirection = 1
            nav.navigate("screen/" + route.encode())
        }
    }
    // A bottom-bar tap jumps the pager to that root page and slides the pages
    // across, so the movement is the same as dragging halfway and letting go.
    // From a detail page the bar first returns to the root stack in place; the
    // frame is not asked to slide, because the destination change is not a
    // reading step. Starting a new pager animation cancels the previous one.
    val showTab: (Route) -> Unit = { item ->
        searchNavRevealed = false
        if (item.page == "compose") {
            open(item)
        } else {
            val target = swipeTabs.indexOfFirst { it.route.page == item.page }
            if (target >= 0) {
                if (destination != RootsRoute) {
                    pendingDirection = 0
                    nav.popBackStack(RootsRoute, inclusive = false)
                    scope.launch { pagerState.scrollToPage(target) }
                } else if (target != pagerState.currentPage) {
                    // The pager animates the two pages itself; the frame must
                    // not also shift, so no pending direction is left behind.
                    pendingDirection = null
                    scope.launch { pagerState.animateScrollToPage(target) }
                }
            }
        }
    }
    val closeWithBackSwipe: () -> Unit = { pendingDirection = -1; back() }
    val toolbar = remember { ReadingToolbarRegistry() }
    // Only picture routes (neither an attachment nor an announced audio link)
    // hide the app bar for the full-screen viewer; audio and attachment pages
    // keep it so their title and back affordance stay.
    val fullScreenMedia = current.page == "media" && current.target != "file" && current.target != "audio"
    CompositionLocalProvider(
        LocalReadingToolbar provides toolbar,
        LocalSearchBottomNav provides searchNavController,
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                if (!fullScreenMedia) {
                    CompactTopBar(
                        title = current.label.ifBlank { "BYR Client" },
                        onBack = if (hasBottomBar) null else back,
                        actions = {
                            // Look the action up by the route that is current
                            // right now, so a wide-screen board pane cannot
                            // answer for the thread beside it.
                            val action = toolbar.actionFor(current)
                            if (action != null) ReadingToolbarActionButton(action)
                        },
                    )
                }
            },
            bottomBar = {
                AnimatedVisibility(
                    visible = showBottomBar,
                    enter = slideInVertically(tween(180)) { it } + fadeIn(tween(140)),
                    exit = slideOutVertically(tween(160)) { it } + fadeOut(tween(120)),
                ) {
                    Column(
                        Modifier.pointerInput(current.page) {
                            if (current.page != "search") return@pointerInput
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var travelX = 0f
                                var travelY = 0f
                                var last = down.position
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Main)
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    travelX += ch.position.x - last.x
                                    travelY += ch.position.y - last.y
                                    last = ch.position
                                    if (travelY > slop * 1.4f && kotlin.math.abs(travelY) > kotlin.math.abs(travelX) * 1.25f) {
                                        ch.consume()
                                        searchNavRevealed = false
                                        break
                                    }
                                }
                            }
                        },
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                        ) {
                            tabs.forEach { item ->
                                NavigationBarItem(
                                    selected = item == tab,
                                    onClick = { showTab(item.route) },
                                    icon = { Icon(item.icon, contentDescription = null) },
                                    label = { Text(item.route.label, maxLines = 1) },
                                    modifier = Modifier.testTag("tab-" + item.route.page),
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            // The root pages page under the finger: dragging shows the
            // neighbouring page, and a release settles on whichever is more
            // than half revealed. A detail page instead swallows the two
            // inward swipes at its edges as the familiar back gesture.
            val swipeBack = destination == DetailRoute &&
                current.page !in swipeExcludedPages && !keyboardVisible
            NavigationFrame(
                entryId = entry?.id,
                direction = direction,
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                    .forumHorizontalSwipe(
                        entryId = entry?.id,
                        edgeOnly = true,
                        onLeft = if (swipeBack) closeWithBackSwipe else null,
                        onRight = if (swipeBack) closeWithBackSwipe else null,
                    ),
            ) {
                NavHost(
                    navController = nav,
                    startDestination = RootsRoute,
                    modifier = Modifier.fillMaxSize(),
                    // Root modules page themselves; a detail push shifts the
                    // whole frame instead of fading the two screens together.
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    composable(RootsRoute) { screen ->
                        ForegroundDestination(screen.id, foregroundEntryId) {
                            // A root page leaves composition once it scrolls
                            // out of the viewport. Remember its saveable state
                            // under its own key so the search text, a module
                            // choice or a list position comes back unchanged
                            // instead of resetting after a swipe.
                            val pageStates = rememberSaveableStateHolder()
                            HorizontalPager(
                                state = pagerState,
                                // A page composes the moment it starts entering
                                // the viewport, so a drag still reveals the real
                                // neighbour while the resting pages stay
                                // uncomposed: no background tab fetches data in
                                // the middle of another screen. Saveable state
                                // below restores a left page when it returns.
                                beyondViewportPageCount = 0,
                                userScrollEnabled = !keyboardVisible,
                                key = { index -> swipeTabs[index].route.page },
                                modifier = Modifier.fillMaxSize().testTag("root-pager"),
                            ) { index ->
                                val page = swipeTabs[index].route
                                pageStates.SaveableStateProvider(page.page) {
                                    when (page.page) {
                                        "search", "sections" -> ReadingScreen(page, model, open)
                                        else -> FlowScreen(page, model, open, back)
                                    }
                                }
                            }
                            // The pager draws its pages side by side and
                            // shifts them at draw time, so a page's semantics
                            // bounds stay at rest mid-drag. Publish the live
                            // offset instead, so the regression can prove a
                            // half swipe really reveals both pages.
                            PagerOffsetProbe(pagerState)
                        }
                    }
                    composable(DetailRoute) { screen ->
                        val route = Route.decode(screen.arguments?.getString("entry"))
                        ForegroundDestination(screen.id, foregroundEntryId) {
                            when {
                                route.page == "login" -> LoginScreen(model)
                                // The picture viewer and sniffed audio scene own the
                                // whole frame and paint their own return action.
                                route.page in readingPages -> ReadingScreen(route, model, open)
                                else -> FlowScreen(route, model, open, back)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Publishes the root pager's fractional offset to the accessibility tree. The
 * pages translate at draw time, so their semantics bounds cannot show a drag;
 * this zero-size node can. It stays out of the visual layout and only exists
 * for the instrumentation regression that checks a half swipe reveals both
 * root pages.
 */
@Composable
private fun PagerOffsetProbe(state: PagerState) {
    val offset = state.currentPage + state.currentPageOffsetFraction
    Box(
        Modifier
            .size(1.dp)
            .semantics { set(RootPagerOffset, offset) }
            .testTag("root-pager-offset"),
    )
}

/**
 * Lightweight app bar: 48dp of content under the status bar instead of the
 * 64dp Material default, a 16sp title and 20dp glyphs. The touch targets stay
 * 48dp inside that height, and the bar carries information only — a title plus
 * at most one action — so it reads as a header rather than a second band.
 */
@Composable
private fun CompactTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().pointerInput(Unit) {
            // The title area is dead space, so a tap there just tucks a
            // keyboard away. Back and the action slot consume their taps in the
            // Main pass, so they never reach this Final-pass listener.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var tapped = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val travel = (change.position - down.position).getDistance()
                    if (!change.pressed) {
                        tapped = !down.isConsumed && !change.isConsumed &&
                            travel <= viewConfiguration.touchSlop
                        break
                    }
                    if (travel > viewConfiguration.touchSlop) break
                }
                if (tapped) {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.hideSoftInputFromWindow(view.windowToken, 0)
                }
            }
        },
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("back"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.size(16.dp))
                }
                Text(
                    title,
                    Modifier.weight(1f).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                actions()
                Spacer(Modifier.size(4.dp))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/**
 * Keeps every destination composed (so its saveable state and scroll position
 * survive) but lets only the entry on top of the back stack paint. During a
 * tab swap the outgoing and incoming pages would otherwise draw the same frame
 * while NavigationFrame shifts them.
 */
@Composable
private fun ForegroundDestination(
    id: String,
    activeId: State<String?>,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().drawWithContent {
            val shown = activeId.value
            if (shown == null || shown == id) drawContent()
        },
    ) { content() }
}

@Composable
private fun Startup(connection: ForumViewModel.Connection, retry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if (connection.error.isBlank()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                Text(
                    "正在恢复会话…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        connection.error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = retry,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) { Text("重试") }
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(model: ForumViewModel) {
    var account by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var rememberLogin by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var feedbackPositive by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val extendedColors = LocalForumColors.current

    fun submit(diagnose: Boolean) {
        if (busy || account.isBlank() || password.isEmpty()) return
        busy = true
        feedback = ""
        feedbackPositive = false
        scope.launch {
            try {
                val payload = JSONObject().put("username", account.trim()).put("password", password)
                    .put("remember", rememberLogin)
                if (diagnose) {
                    val result = model.call("CheckWebLogin", payload).optJSONObject("data")
                    val state = result?.optString("ajax_st").orEmpty()
                    val message = result?.optString("ajax_msg").orEmpty()
                    feedbackPositive = state == "1"
                    feedback = when {
                        message.isNotBlank() -> message
                        state == "1" -> "网页登录诊断成功"
                        state.isNotBlank() -> "网页登录诊断失败（ajax_st=$state）"
                        else -> "网页登录诊断已完成"
                    }
                } else {
                    model.call("Login", payload)
                    password = ""
                    model.refreshSession()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                feedbackPositive = false
                feedback = error.message ?: "登录失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 20.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        painterResource(R.drawable.byr_icon),
                        contentDescription = null,
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("北邮人论坛", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "使用论坛 ID 登录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it },
                    modifier = Modifier.fillMaxWidth().testTag("login-account"),
                    label = { Text("论坛 ID") },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().testTag("login-password"),
                    label = { Text("密码") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(
                            onClick = { passwordVisible = !passwordVisible },
                            enabled = !busy,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Text(if (passwordVisible) "隐藏" else "显示", style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit(false) }),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .toggleable(
                            value = rememberLogin,
                            enabled = !busy,
                            role = Role.Checkbox,
                            onValueChange = { rememberLogin = it },
                        )
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = rememberLogin,
                        onCheckedChange = null,
                        enabled = !busy,
                        modifier = Modifier.testTag("login-remember").padding(end = 4.dp),
                    )
                    Text("记住登录", style = MaterialTheme.typography.bodyMedium)
                }
                if (feedback.isNotBlank()) {
                    val container = if (feedbackPositive) extendedColors.successContainer else MaterialTheme.colorScheme.errorContainer
                    val contentColor = if (feedbackPositive) extendedColors.success else MaterialTheme.colorScheme.onErrorContainer
                    Surface(
                        color = container,
                        contentColor = contentColor,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                if (feedbackPositive) Icons.Default.Check else Icons.Default.Warning,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(feedback, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Button(
                    onClick = { submit(false) },
                    enabled = !busy && account.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("login-submit"),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(if (busy) "请稍候" else "登录")
                }
                TextButton(
                    onClick = { submit(true) },
                    enabled = !busy && account.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
                ) {
                    Text("网页登录诊断")
                }
            }
        }
    }
}
