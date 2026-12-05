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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
private val readingPages = setOf(
    "search", "sections", "section", "board", "thread", "timeline", "favorites",
    "collections", "vote", "bet", "media", "top", "recommend",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ForumNavigation(model: ForumViewModel, exitNotice: () -> Unit) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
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
    val open: (Route) -> Unit = { route ->
        val currentEntry = nav.currentBackStackEntry
        val currentRoute = Route.decode(currentEntry?.arguments?.getString("entry"))
        if (currentRoute == route) {
            // Re-tapping the same destination should not grow the back stack.
        } else if (route.page == "thread" && route.target.startsWith("board:") && currentRoute.page == "thread" &&
            currentEntry?.destination?.route == "screen/{entry}"
        ) {
            // Wide-screen sibling selection replaces the open thread instead of
            // stacking a second reader; the board pane position lives in target.
            nav.navigate("screen/" + route.encode()) {
                popUpTo(currentEntry.destination.id) { inclusive = true }
            }
        } else {
            // All detail screens share one destination, so launchSingleTop would
            // collapse a drill-down (for example conversation -> composer) into
            // one entry and make Back skip a level.
            nav.navigate("screen/" + route.encode())
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(current.label.ifBlank { "BYR Client" }, maxLines = 1) },
                navigationIcon = {
                    if (!hasBottomBar) {
                        IconButton(onClick = back, modifier = Modifier.testTag("back")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (hasBottomBar && !keyboardVisible) {
                NavigationBar {
                    tabs.forEach { item ->
                        NavigationBarItem(
                            selected = item == tab,
                            onClick = {
                                if (item.route.page == "search") {
                                    nav.popBackStack("home", inclusive = false, saveState = true)
                                } else if (item.route.page == "compose") {
                                    open(item.route)
                                } else {
                                    nav.navigate(item.route.page) {
                                        popUpTo("home") { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.route.label) },
                            modifier = Modifier.testTag("tab-" + item.route.page),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "home",
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
        ) {
            composable("home") { ReadingScreen(tabs.first().route, model, open) }
            composable("sections") { ReadingScreen(tabs[1].route, model, open) }
            composable("messages") { FlowScreen(tabs[3].route, model, open, back) }
            composable("profile") { FlowScreen(tabs[4].route, model, open, back) }
            composable("screen/{entry}") { screen ->
                val route = Route.decode(screen.arguments?.getString("entry"))
                when (route.page) {
                    "login" -> LoginScreen(model)
                    in readingPages -> ReadingScreen(route, model, open)
                    else -> FlowScreen(route, model, open, back)
                }
            }
        }
    }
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
