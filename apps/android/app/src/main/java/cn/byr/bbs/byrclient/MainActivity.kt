package cn.byr.bbs.byrclient

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
                MaterialTheme(colorScheme = forumColors(preferences.optString("colorScheme"), dark)) {
                    Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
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
 * bottom-bar modules are separate destinations.
 */
private const val DetailRoute = "screen/{entry}"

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
    val current = tabs.firstOrNull { it.route.page == destination }?.route
        ?: Route.decode(entry?.arguments?.getString("entry"))
    val tab = tabs.firstOrNull { it.route == current }
    val hasBottomBar = tab != null && current.page != "compose"
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var lastBack by remember { mutableStateOf(0L) }
    BackHandler(enabled = destination == "home") {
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
        if (currentRoute == route) {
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
    // Bottom-bar taps and label swipes share one entry point. [shift] is the
    // pages' travel direction; a tap passes 0 and keeps the old in-place swap.
    val showTab: (Route, Int) -> Unit = { item, shift ->
        val currentRoute = nav.currentBackStackEntry?.destination?.route
        val changes = when {
            item.page == "search" -> currentRoute != "home"
            item.page == "compose" -> true
            else -> currentRoute != item.page
        }
        if (changes) {
            when {
                item.page == "search" -> nav.popBackStack("home", inclusive = false, saveState = true)
                item.page == "compose" -> open(item)
                else -> nav.navigate(item.page) {
                    popUpTo("home") { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
            // open() marks a detail push as entering from the right; a bar tap
            // or label swipe replaces that with its own direction.
            pendingDirection = shift
        } else {
            pendingDirection = null
        }
    }
    val closeWithBackSwipe: () -> Unit = { pendingDirection = -1; back() }
    val toolbar = remember { ReadingToolbarRegistry() }
    // Only picture routes (neither an attachment nor an announced audio link)
    // hide the app bar for the full-screen viewer; audio and attachment pages
    // keep it so their title and back affordance stay.
    val fullScreenMedia = current.page == "media" && current.target != "file" && current.target != "audio"
    CompositionLocalProvider(LocalReadingToolbar provides toolbar) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                if (!fullScreenMedia) {
                    TopAppBar(
                        title = { Text(current.label.ifBlank { "BYR Client" }, maxLines = 1) },
                        navigationIcon = {
                            if (!hasBottomBar) {
                                IconButton(onClick = back, modifier = Modifier.testTag("back")) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                                }
                            }
                        },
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
                if (hasBottomBar && !keyboardVisible) {
                    NavigationBar {
                        tabs.forEach { item ->
                            NavigationBarItem(
                                selected = item == tab,
                                onClick = { showTab(item.route, 0) },
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(item.route.label) },
                                modifier = Modifier.testTag("tab-" + item.route.page),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            // Root tabs page sideways; a detail page swallows the two inward
            // swipes at its edges as the familiar back gesture. Both are off
            // while the keyboard is up, and editor/viewer pages are untouchable.
            val rootIndex = when (destination) {
                "home" -> 0
                "sections" -> 1
                "messages" -> 2
                "profile" -> 3
                else -> -1
            }
            val swipeBack = destination == DetailRoute &&
                current.page !in swipeExcludedPages && !keyboardVisible
            val swipeForward: (() -> Unit)? =
                if (!swipeBack && !keyboardVisible && rootIndex in 0 until swipeTabs.lastIndex) {
                    { showTab(swipeTabs[rootIndex + 1].route, 1) }
                } else {
                    null
                }
            val swipeBackward: (() -> Unit)? =
                if (!swipeBack && !keyboardVisible && rootIndex > 0) {
                    { showTab(swipeTabs[rootIndex - 1].route, -1) }
                } else {
                    null
                }
            NavigationFrame(
                entryId = entry?.id,
                direction = direction,
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                    .forumHorizontalSwipe(
                        entryId = entry?.id,
                        edgeOnly = swipeBack,
                        onLeft = if (swipeBack) closeWithBackSwipe else swipeForward,
                        onRight = if (swipeBack) closeWithBackSwipe else swipeBackward,
                    ),
            ) {
                NavHost(
                    navController = nav,
                    startDestination = "home",
                    modifier = Modifier.fillMaxSize(),
                    // Root modules swap in place instead of fading the whole frame;
                    // the frame above shifts the newly revealed page instead.
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    composable("home") { screen ->
                        ForegroundDestination(screen.id, foregroundEntryId) {
                            ReadingScreen(tabs.first().route, model, open)
                        }
                    }
                    composable("sections") { screen ->
                        ForegroundDestination(screen.id, foregroundEntryId) {
                            ReadingScreen(tabs[1].route, model, open)
                        }
                    }
                    composable("messages") { screen ->
                        ForegroundDestination(screen.id, foregroundEntryId) {
                            FlowScreen(tabs[3].route, model, open, back)
                        }
                    }
                    composable("profile") { screen ->
                        ForegroundDestination(screen.id, foregroundEntryId) {
                            FlowScreen(tabs[4].route, model, open, back)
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (connection.error.isBlank()) {
            CircularProgressIndicator()
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(connection.error)
                Button(onClick = retry) { Text("重试") }
            }
        }
    }
}

@Composable
private fun LoginScreen(model: ForumViewModel) {
    var account by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberLogin by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun submit(diagnose: Boolean) {
        if (busy || account.isBlank() || password.isEmpty()) return
        busy = true
        feedback = ""
        scope.launch {
            try {
                val payload = JSONObject().put("username", account.trim()).put("password", password)
                    .put("remember", rememberLogin)
                if (diagnose) {
                    val result = model.call("CheckWebLogin", payload).optJSONObject("data")
                    val state = result?.optString("ajax_st").orEmpty()
                    val message = result?.optString("ajax_msg").orEmpty()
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
                feedback = error.message ?: "登录失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 430.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(painterResource(R.drawable.byr_icon), contentDescription = null, modifier = Modifier.size(64.dp))
            Text("北邮人论坛", style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(
                account, { account = it }, Modifier.fillMaxWidth().testTag("login-account"),
                label = { Text("论坛 ID") }, singleLine = true,
            )
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth().testTag("login-password"),
                label = { Text("密码") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit(false) }),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(rememberLogin, { rememberLogin = it }, Modifier.testTag("login-remember"))
                Text("记住登录")
            }
            if (feedback.isNotBlank()) Text(feedback, color = MaterialTheme.colorScheme.error)
            Button(
                onClick = { submit(false) },
                enabled = !busy && account.isNotBlank() && password.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("login-submit"),
            ) { Text(if (busy) "请稍候" else "登录") }
            TextButton(onClick = { submit(true) }, enabled = !busy && account.isNotBlank() && password.isNotEmpty()) {
                Text("网页登录诊断")
            }
        }
    }
}

private fun forumColors(scheme: String, dark: Boolean): androidx.compose.material3.ColorScheme {
    val primary = when (scheme) {
        "pine" -> if (dark) Color(0xFF94D9B5) else Color(0xFF26654C)
        "plum" -> if (dark) Color(0xFFD4B5F4) else Color(0xFF68468B)
        "nailong-yellow" -> if (dark) Color(0xFF9CD98C) else Color(0xFFFFD34F)
        else -> if (dark) Color(0xFFA8C8FF) else Color(0xFF255DA8)
    }
    val yellow = scheme == "nailong-yellow"
    return if (dark) {
        darkColorScheme(
            primary = primary, onPrimary = Color(0xFF142B4B),
            background = if (yellow) Color(0xFF193526) else Color(0xFF12161C),
            surface = if (yellow) Color(0xFF0E1511) else Color(0xFF1A2028),
            onSurface = Color(0xFFEDF1F6), secondaryContainer = Color(0xFF253954),
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = if (yellow) Color(0xFF30240B) else Color.White,
            background = if (yellow) Color(0xFFFFF2BE) else Color(0xFFF4F6F8),
            surface = Color.White, onSurface = Color(0xFF18212D),
            secondaryContainer = if (yellow) Color(0xFFFFE7A0) else Color(0xFFE5EFFD),
        )
    }
}
