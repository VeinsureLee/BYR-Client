package cn.byr.bbs.byrclient

import android.content.ContentUris
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@RunWith(AndroidJUnit4::class)
class ForumFlowsTest {
    @get:Rule
    val device = createAndroidComposeRule<MainActivity>()

    @Before
    fun resetFixtureState() {
        fixture("POST", "/__fixture/reset")
    }

    @Test
    fun attachesAndDeletesAnUpload() {
        requireEmulator("attachesAndDeletesAnUpload")
        check(shell("ls /sdcard/Download/attachment.txt").contains("attachment.txt")) {
            "the E2E runner must push tools/android/attachment.txt"
        }
        shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/attachment.txt")
        shell("find /sdcard/Download -maxdepth 1 -name fixture*.png -delete")
        loginFixture()
        clickTab("compose")
        awaitTag("compose-title")
        clickInPage("compose-board")
        awaitTag("compose-section-0")
        clickInPage("compose-section-0")
        awaitTag("compose-board-Test")
        clickInPage("compose-board-Test")
        awaitTag("compose-attachment", 20_000)
        clickInPage("compose-attachment")
        val ui = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.waitUntil(timeoutMillis = 20_000) { ui.currentPackageName != "cn.byr.bbs.byrclient.e2e" }
        var file = ui.wait(
            androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("attachment.txt")),
            5_000,
        )
        if (file == null) {
            // Downloads is a grid; use its accessibility scroll action instead
            // of a raw gesture so the system navigation area is not touched.
            runCatching {
                androidx.test.uiautomator.UiScrollable(
                    androidx.test.uiautomator.UiSelector().scrollable(true).instance(0),
                ).scrollTextIntoView("attachment.txt")
            }
            file = ui.wait(
                androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("attachment.txt")),
                5_000,
            )
        }
        checkNotNull(file) { "attachment fixture is not visible in the document picker" }
        file.click()
        ui.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("OPEN")), 3_000)?.click()
        device.waitUntil(timeoutMillis = 20_000) { hasTag("compose-title") }
        awaitRequests("POST /open/attachment/Test/add/.json")
        awaitTextContains("attachment.txt")
        device.onNodeWithText("删除附件").performClick()
        awaitText("确认")
        device.onNodeWithText("确认").performClick()
        device.waitUntil(timeoutMillis = 20_000) { requestCountMatching("POST /open/attachment/Test/delete/") > 0 }
    }

    @Test
    fun rendersBundledEmojiInlineWithTheBody() {
        openThread()
        awaitTextContains("这是离线验收正文")
        awaitTextContains("[em1]")
    }

    @Test
    fun savesImageThroughTheSystemPicker() {
        requireEmulator("savesImageThroughTheSystemPicker")
        clearImageCache()
        clearSavedFixture()
        // The app's own MediaStore namespace is the evidence: the instrumentation
        // shell sees the public folder through a different storage namespace, so
        // `ls /sdcard/Pictures/...` cannot confirm this save. Drop any row an
        // earlier attempt left behind so it cannot stand in for this run.
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        runCatching {
            resolver.delete(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("fixture%"),
            )
        }
        // Rows from an earlier install survive `pm clear`, so remember the newest
        // existing one and require a strictly newer row for this run.
        fun newestFixtureId(): Long {
            var newest = -1L
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("fixture%.png"),
                "${MediaStore.Images.Media._ID} DESC",
            )?.use { cursor -> if (cursor.moveToFirst()) newest = cursor.getLong(0) }
            return newest
        }
        var saved: android.net.Uri? = null
        try {
            openThread()
            device.onNodeWithTag("thread-articles").performScrollToNode(hasText("这是离线验收正文", substring = true))
            awaitTag("post-image", 20_000)
            device.onNodeWithTag("post-image").performClick()
            awaitTag("media-image", 20_000)
            val baseline = newestFixtureId()
            // The default action writes into the app's system gallery album
            // instead of opening the document picker.
            device.onNodeWithTag("media-save").performClick()
            awaitTag("media-save-success", 20_000)
            saved = assertSavedFixturePicture(baseline)
        } finally {
            saved?.let { uri -> runCatching { resolver.delete(uri, null, null) } }
            clearSavedFixture()
        }
    }

    /**
     * The newest row the app registered for the fixture picture, checked for the
     * album path, a completed (non-pending) write, a non-zero size and readable
     * bytes. The system picker returns before the file lands, so the reader
     * retries the row until the write finishes. Rows from an earlier install are
     * not removed by `pm clear`, and the platform then renames the new file to
     * `fixture (1).png`, so the row is matched by name prefix and newest `_ID`
     * above [baselineId] rather than by the exact display name.
     */
    @Suppress("DEPRECATION") // DATA is the only pre-scoped-storage location column.
    private fun assertSavedFixturePicture(baselineId: Long): android.net.Uri {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        // RELATIVE_PATH and IS_PENDING arrived with scoped storage; older images
        // are checked through their absolute path instead.
        val scoped = Build.VERSION.SDK_INT >= 29
        val columns = if (scoped) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.IS_PENDING,
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATA,
                MediaStore.Images.Media.SIZE,
            )
        }
        val album = "Pictures/BYR Client"
        var id = -1L
        var name = "fixture.png"
        var location = ""
        var size = -1L
        var pending = 0
        device.waitUntil(timeoutMillis = 20_000) {
            id = -1L
            location = ""
            size = -1L
            pending = 0
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                columns,
                // A row left by an earlier install (or an earlier attempt in this
                // run) makes the system write "fixture (1).png" instead, so match
                // the whole fixture family and take the newest row.
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
                arrayOf("fixture%.png"),
                "${MediaStore.Images.Media._ID} DESC",
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    id = cursor.getLong(0)
                    name = cursor.getString(1).orEmpty().ifEmpty { "fixture.png" }
                    location = cursor.getString(2).orEmpty()
                    size = cursor.getLong(3)
                    if (scoped) pending = cursor.getInt(4)
                }
            }
            id > baselineId && pending == 0 && size > 0
        }
        check(id > baselineId) { "$name was not registered for this run in MediaStore" }
        check(pending == 0) { "$name is still pending in MediaStore" }
        check(size > 0) { "$name is empty in MediaStore" }
        if (scoped) {
            check(location.trimEnd('/') == album) {
                "$name landed in $location instead of $album"
            }
        } else {
            val fileName = location.substringAfterLast('/')
            check(location.startsWith("/storage/emulated/0/$album/") &&
                fileName.startsWith("fixture") && fileName.endsWith(".png")) {
                "$name landed at $location instead of $album"
            }
        }
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("$name at $uri is not readable")
        check(bytes.size.toLong() == size) {
            "MediaStore reports $size bytes for $name but the stream holds ${bytes.size}"
        }
        check(bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()) {
            "the saved $name does not start with a PNG signature"
        }
        return uri
    }

    @Test
    fun boardReturnsToThePreviousReadingPosition() {
        loginFixture()
        fixture("POST", "/__fixture/extra?count=25")
        openBoard()
        device.onNodeWithTag("board-list").performScrollToNode(hasText("主题 125", substring = true))
        awaitTag("article-125", 20_000)
        device.onNodeWithTag("article-125").performClick()
        awaitTag("thread-title", 20_000)
        device.onNodeWithTag("thread-title").assertTextContains("主题 125")
        device.onNodeWithTag("back").performClick()
        awaitTag("board-screen", 20_000)
        awaitTag("article-125", 20_000)
        device.waitUntil(timeoutMillis = 12_000) { !hasTag("article-101") }
    }

    @Test
    fun activityRecreationKeepsTheOpenThread() {
        openThread()
        awaitTextContains("这是离线验收正文")
        device.activityRule.scenario.recreate()
        awaitTag("thread-title", 20_000)
        device.onNodeWithTag("thread-title").assertTextContains("测试主题")
    }

    @Test
    fun wideScreenSplitReplacesSiblingThreadAndReturnsToBoard() {
        requireEmulator("wideScreenSplitReplacesSiblingThreadAndReturnsToBoard")
        // The stock emulator profile is only 320dp wide. Use a tablet-like
        // display for this case and restore it even when an assertion fails.
        val ui = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        shell("wm size 1600x2560")
        shell("wm density 320")
        try {
            fixture("POST", "/__fixture/extra")
            loginFixture()
            openBoard()
            ui.setOrientationLeft()
            device.waitUntil(timeoutMillis = 20_000) { ui.displayWidth > ui.displayHeight }
            awaitTag("board-screen")
            device.onNodeWithTag("article-101").performClick()
            awaitTag("thread-board-pane", 20_000)
            awaitTag("article-102", 20_000)
            device.onNodeWithTag("article-102").performClick()
            device.waitUntil(timeoutMillis = 20_000) {
                device.onNodeWithTag("thread-title").fetchSemanticsNode()
                    .config[SemanticsProperties.Text].joinToString("") { it.text }.contains("主题 102")
            }
            awaitTextContains("主题 102 正文")
            awaitTag("thread-board-pane")
            device.onNodeWithTag("back").performClick()
            awaitTag("board-screen")
        } finally {
            runCatching { ui.setOrientationNatural() }
            shell("wm size reset")
            shell("wm density reset")
        }
    }

    @Test
    fun timelineTopTenAndCollectionsLoad() {
        loginFixture()
        fixture("POST", "/__fixture/extra?count=8")
        clickTab("sections")
        // The default module is the top ten, so its rows and the widget request
        // are visible without opening another entry.
        awaitTab("sections")
        awaitTag("top-screen", 20_000)
        awaitRequests("GET /open/widget/topten.json")
        awaitTextContains("测试主题")

        // Opening a scrolled-to top ten row and going back must restore the
        // same reading position instead of jumping to the top of the widget.
        device.onNodeWithTag("top-list").performScrollToNode(hasText("主题 109"))
        device.onNodeWithTag("top-article-Test-109").performClick()
        awaitTag("thread-title", 20_000)
        device.onNodeWithTag("back").performClick()
        awaitTag("top-article-Test-109", 20_000)
        device.onNodeWithTag("top-article-Test-109").assertIsDisplayed()

        // 时间线 is a peer module of 今日十大; choosing it swaps the feed in
        // place and keeps the home screen, so no separate route is pushed.
        device.onNodeWithTag("home-timeline").performClick()
        awaitRequests("GET /open/favorpost.json")
        awaitTextContains("测试主题")
        device.onNodeWithTag("home-top").performClick()
        awaitTag("top-screen", 20_000)

        device.onNodeWithTag("home-more").performClick()
        awaitTag("home-collections")
        device.onNodeWithTag("home-collections").performClick()
        awaitTag("collections-screen", 20_000)
    }

    @Test
    fun timelineAppendsTheNextPageWhenScrollingPastTheEnd() {
        loginFixture()
        // More rows than one page: the timeline must append the next page on
        // overscroll instead of offering a 上一页 / 下一页 pager.
        fixture("POST", "/__fixture/extra?count=40")
        clickTab("sections")
        awaitTab("sections")
        device.onNodeWithTag("home-timeline").performClick()
        awaitRequests("GET /open/favorpost.json")
        awaitTab("sections")
        awaitTag("timeline-list", 20_000)
        check(!hasTag("page-next")) { "the timeline still shows a page pager" }
        val before = requestCount("GET /open/favorpost.json")
        var pulls = 0
        while (requestCount("GET /open/favorpost.json") == before && pulls < 8) {
            device.onNodeWithTag("timeline-list").performTouchInput { swipeUp() }
            device.waitForIdle()
            pulls++
        }
        check(requestCount("GET /open/favorpost.json") > before) {
            "scrolling to the end of the timeline did not request the next page"
        }
        // The appended rows compose below the first page's last row.
        device.waitUntil(timeoutMillis = 20_000) {
            runCatching {
                device.onNodeWithTag("timeline-list").performScrollToNode(hasText("主题 141", substring = true))
            }.isSuccess
        }
        awaitTextContains("主题 141")
    }

    @Test
    fun timelineKeepsItsAppendedPageAndPositionAfterOpeningAThread() {
        loginFixture()
        // 42 rows = a full first page plus an appended second page.
        fixture("POST", "/__fixture/extra?count=40")
        clickTab("sections")
        awaitTab("sections")
        device.onNodeWithTag("home-timeline").performClick()
        awaitRequests("GET /open/favorpost.json")
        awaitTab("sections")
        awaitTag("timeline-list", 20_000)
        // Pull the appended page in, then park on its last row. Index 41 is
        // 主题 141: the two seeded topics come first, then 主题 102…141.
        val before = requestCount("GET /open/favorpost.json")
        var pulls = 0
        while (requestCount("GET /open/favorpost.json") == before && pulls < 8) {
            device.onNodeWithTag("timeline-list").performTouchInput { swipeUp() }
            device.waitForIdle()
            pulls++
        }
        check(requestCount("GET /open/favorpost.json") > before) {
            "scrolling to the end of the timeline did not request the next page"
        }
        device.waitUntil(timeoutMillis = 20_000) {
            runCatching { device.onNodeWithTag("timeline-list").performScrollToIndex(41) }.isSuccess
        }
        awaitTag("article-141", 20_000)
        device.onNodeWithTag("article-141").assertIsDisplayed()
        // The row at the top of the viewport is what the reader will come back
        // to; remember it so the assertion does not depend on row heights.
        val leaveRow = firstVisibleArticle(requestCount("GET /open/favorpost.json"))
        device.onNodeWithTag("article-141").performClick()
        awaitTag("thread-title", 20_000)
        device.onNodeWithTag("thread-title").assertTextContains("主题 141")

        val reloads = requestCount("GET /open/favorpost.json")
        device.onNodeWithTag("back").performClick()
        awaitTab("sections")
        // Coming back re-reads the first page silently, but the appended rows
        // and the position must survive it: dropping the list back to its first
        // batch used to clamp the reader to the end of those 30 rows.
        device.waitUntil(timeoutMillis = 20_000) { requestCount("GET /open/favorpost.json") > reloads }
        awaitTag("article-$leaveRow", 20_000)
        device.onNodeWithTag("article-$leaveRow").assertIsDisplayed()
        check(!hasTag("article-101")) { "the timeline came back at its first page instead of the leave position" }
        check(!hasTag("page-next")) { "the timeline still shows a page pager" }
    }

    /** The article row at the top of the visible timeline, as an id suffix. */
    private fun firstVisibleArticle(marker: Int): String =
        device.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("is a timeline row") { node ->
                node.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("article-")
            },
        ).fetchSemanticsNodes(atLeastOneRootRequired = false)
            .minByOrNull { it.boundsInRoot.top }
            ?.config?.getOrElse(SemanticsProperties.TestTag) { "" }
            ?.removePrefix("article-")
            ?: error("no article row is visible to anchor the return (marker $marker)")

    @Test
    fun repliesToAndDeletesAMail() {
        loginFixture()
        clickTab("messages")
        awaitTag("contact-author")
        device.onNodeWithText("收件箱").performClick()
        awaitTag("mail-inbox-1", 20_000)
        device.onNodeWithTag("mail-inbox-1").performClick()
        awaitText("这是离线测试信件")
        device.onNodeWithText("回复").performClick()
        awaitTag("mail-content")
        device.onNodeWithTag("mail-content").performTextReplacement("离线回复正文")
        device.onNodeWithTag("mail-send").performClick()
        awaitRequests("POST /open/mail/inbox/reply/1.json")
        awaitText("删除")
        device.onNodeWithText("删除").performClick()
        awaitText("删除站内信")
        device.onNodeWithText("确认").performClick()
        awaitRequests("POST /open/mail/inbox/delete/1.json")
    }

    @Test
    fun reminderMarksReadAndOpensTheThread() {
        loginFixture()
        clickTab("messages")
        awaitTag("contact-author")
        device.onNodeWithTag("messages-reply").performClick()
        awaitTag("refer-1", 20_000)
        device.onNodeWithTag("refer-1").performClick()
        awaitTag("thread-title", 20_000)
        awaitRequests("POST /open/refer/reply/setRead/1.json")
    }

    @Test
    fun savedDraftRestoresWhenComposerReopens() {
        loginFixture()
        clickTab("compose")
        awaitTag("compose-title")
        val title = "原生编辑器草稿验收"
        val body = "保留中文和 Unicode 选区 📨"
        device.onNodeWithTag("compose-title").performTextReplacement(title)
        device.onNodeWithTag("compose-content").performTextReplacement(body)
        clickInPage("compose-save-draft")
        awaitText("草稿已保存")
        device.onNodeWithTag("back").performClick()
        clickTab("compose")
        awaitTag("compose-title")
        device.onNodeWithTag("compose-title").assertTextContains(title)
        device.onNodeWithTag("compose-content").assertTextContains(body)

        device.onNodeWithTag("compose-title").performTextReplacement("")
        device.onNodeWithTag("compose-content").performTextReplacement("")
        clickInPage("compose-save-draft")
        awaitText("草稿已保存")
    }

    @Test
    fun settingsKeepIpv6PreferenceAcrossNavigation() {
        loginFixture()
        clickTab("profile")
        awaitTag("profile-settings")
        clickInPage("profile-settings")
        awaitTag("settings-ipv6")
        val initial = ipv6State()
        val updated = if (initial == ToggleableState.On) ToggleableState.Off else ToggleableState.On
        clickInPage("settings-ipv6")
        device.waitUntil(timeoutMillis = 12_000) { ipv6State() == updated }
        device.onNodeWithTag("back").performClick()
        awaitTag("profile-settings")
        clickInPage("profile-settings")
        awaitTag("settings-ipv6")
        device.waitUntil(timeoutMillis = 12_000) { ipv6State() == updated }
        clickInPage("settings-ipv6")
        device.waitUntil(timeoutMillis = 12_000) { ipv6State() == initial }
    }

    @Test
    fun publishesPostAndOpensTheNewThread() {
        loginFixture()
        clickTab("compose")
        awaitTag("compose-board")
        clickInPage("compose-board")
        awaitTag("compose-section-0")
        clickInPage("compose-section-0")
        awaitTag("compose-board-Test")
        clickInPage("compose-board-Test")
        val title = "原生发帖离线验收 ${System.nanoTime()}"
        device.onNodeWithTag("compose-title").performTextReplacement(title)
        device.onNodeWithTag("compose-content").performTextReplacement("正文从真实 Go 请求发送到本地模拟论坛。")
        clickInPage("compose-publish")
        awaitTag("thread-title", 18_000)
        device.onNodeWithTag("thread-title").assertTextContains(title)
        awaitTextContains("正文从真实 Go 请求发送到本地模拟论坛。")
        awaitRequests("POST /open/article/Test/post.json")
    }

    @Test
    fun sendsMailAndReadsItFromTheConversation() {
        loginFixture()
        clickTab("messages")
        awaitTag("contact-author")
        clickInPage("contact-author")
        awaitTextContains("测试站内信")
        device.onNodeWithTag("conversation-send").performClick()
        awaitTag("mail-title")
        val title = "原生私信离线验收 ${System.nanoTime()}"
        device.onNodeWithTag("mail-title").performTextReplacement(title)
        device.onNodeWithTag("mail-content").performTextReplacement("离线会话回复")
        clickInPage("mail-send")
        awaitTag("conversation-list")
        awaitTextContains("测试站内信")
        // The bubble renders 「我 · 标题」 together with the timestamp, so match
        // the title as a substring instead of the whole annotated label.
        device.onNodeWithTag("conversation-list").performScrollToNode(hasText("我 · $title", substring = true))
        awaitText("离线会话回复")
        awaitRequests("POST /open/mail/send.json")
    }

    @Test
    fun addsAndRemovesBlacklistEntry() {
        loginFixture()
        clickTab("profile")
        awaitTag("profile-blacklist")
        clickInPage("profile-blacklist")
        awaitTag("blacklist-username")
        val username = "fixture-blocked"
        device.onNodeWithTag("blacklist-username").performTextReplacement(username)
        clickInPage("blacklist-add")
        awaitTag("blacklist-remove-$username")
        awaitRequests("POST /open/blacklist/add.json")
        clickInPage("blacklist-remove-$username")
        awaitText("确认")
        device.onNodeWithText("确认").performClick()
        device.waitUntil(timeoutMillis = 12_000) { !hasTag("blacklist-remove-$username") }
        awaitText("黑名单为空")
        awaitRequests("POST /open/blacklist/delete.json")
    }

    @Test
    fun searchEmptyResultAndUnconfiguredAiAreVisible() {
        loginFixture()
        awaitText("AI 问答尚未配置")
        device.onNodeWithTag("search-mode-all").performClick()
        device.onNodeWithTag("search-query").performTextReplacement("不存在的主题")
        device.onNodeWithTag("search-submit").performClick()
        awaitText("没有找到主题", 20_000)
    }

    @Test
    fun searchShowsPartialBoardFailureAndRetryCompletes() {
        loginFixture()
        fixture(
            "POST",
            "/__fixture/fail?path=" + URLEncoder.encode("/open/search/article.json", "UTF-8") + "&board=Other",
        )
        device.onNodeWithTag("search-mode-all").performClick()
        device.onNodeWithTag("search-query").performTextReplacement("测试")
        device.onNodeWithTag("search-submit").performClick()
        awaitTag("article-101", 20_000)
        awaitTextContains("部分结果")
        awaitTag("search-partial-retry", 20_000)
        device.onNodeWithTag("search-partial-retry").performClick()
        device.waitUntil(timeoutMillis = 20_000) { !hasTag("search-partial-retry") }
        awaitTag("article-201", 20_000)
    }

    @Test
    fun expiredSessionShowsErrorAndRetryRecovers() {
        openThread()
        awaitTextContains("这是离线验收正文")
        fixture(
            "POST",
            "/__fixture/unauthorized?path=" + URLEncoder.encode("/open/threads/Test/101.json", "UTF-8"),
        )
        awaitTag("thread-refresh", 20_000)
        device.onNodeWithTag("thread-refresh").performClick()
        awaitTag("thread-retry", 20_000)
        awaitTextContains("请重新登录")
        // The previous body remains readable while loading failed.
        awaitTextContains("这是离线验收正文")
        device.onNodeWithTag("thread-retry").performClick()
        device.waitUntil(timeoutMillis = 20_000) { !hasTag("thread-retry") }
        awaitTextContains("这是离线验收正文")
    }

    @Test
    fun searchAllSiteOpensThreadWithBody() {
        loginFixture()
        device.onNodeWithTag("search-mode-all").performClick()
        device.onNodeWithTag("search-query").performTextReplacement("测试")
        device.onNodeWithTag("search-submit").performClick()
        awaitTag("article-101", 20_000)
        awaitRequests("GET /open/search/article.json")
        clickInPage("article-101")
        awaitTag("thread-title", 18_000)
        device.onNodeWithTag("thread-title").assertTextContains("测试主题")
        awaitTextContains("这是离线验收正文")
    }

    @Test
    fun searchByAuthorUsesTheAuthorFilter() {
        loginFixture()
        device.onNodeWithTag("search-mode-all").performClick()
        device.onNodeWithTag("search-author").performTextReplacement("author")
        device.onNodeWithTag("search-submit").performClick()
        awaitTag("article-101", 20_000)
        awaitRequests("GET /open/search/article.json")
        assertEquals("author", lastSearch().optString("author"))
    }

    @Test
    fun searchWithinABoardSkipsFullSiteTraversal() {
        loginFixture()
        device.onNodeWithTag("search-mode-all").performClick()
        device.onNodeWithTag("search-query").performTextReplacement("测试")
        device.onNodeWithTag("search-board").performTextReplacement("Test")
        device.onNodeWithTag("search-submit").performClick()
        awaitTag("article-101", 20_000)
        awaitRequests("GET /open/search/article.json")
        assertEquals("Test", lastSearch().optString("board"))
        assertEquals(0, requestCount("GET /open/section.json"))
    }

    @Test
    fun searchResolvesAChineseBoardTitleToItsCode() {
        loginFixture()
        device.onNodeWithTag("search-mode-all").performClick()
        device.onNodeWithTag("search-query").performTextReplacement("测试")
        // The field accepts the display name; the request still carries the code.
        device.onNodeWithTag("search-board").performTextReplacement("测试版面")
        device.onNodeWithTag("search-submit").performClick()
        awaitTag("article-101", 20_000)
        awaitRequests("GET /open/search/article.json")
        assertEquals("Test", lastSearch().optString("board"))
    }

    @Test
    fun audioAttachmentPlaysAndPausesInline() {
        openThread()
        fixture("POST", "/__fixture/audio")
        // The reader caches loaded pages, so pull the seeded attachment in.
        refreshThread()
        device.onNodeWithTag("thread-articles").performScrollToNode(hasText("话音测试.wav", substring = true))
        // The playing bar waits in the floor body; nothing is fetched until its
        // leading triangle is pressed.
        awaitAudioToggle("播放", 20_000)
        assertEquals(0, requestCount("GET /uploads/audio-1.wav"))
        clickAudioToggle("播放")
        // The player lives in the thread itself; no separate audio page is pushed.
        awaitTag("media-audio", 20_000)
        check(!hasTag("media-audio-screen")) { "the audio opened a separate player page" }
        check(hasTag("thread-screen")) { "the player left the thread screen" }
        check(hasTag("thread-refresh")) { "the thread header was replaced by the player" }
        // The fixture carries a single attachment, so one play/pause tag is enough.
        awaitAudioToggle("暂停", 20_000)
        awaitRequests("GET /uploads/audio-1.wav")
        clickAudioToggle("暂停")
        awaitAudioToggle("播放", 10_000)
        check(!hasTag("media-audio-screen")) { "pausing navigated to a separate audio page" }
        check(hasTag("thread-refresh")) { "pausing lost the thread header" }
    }

    @Test
    fun rootPagesAndThreadSwipeInTheReadingDirection() {
        loginFixture()
        // The root pages live in one horizontally paged container. Compose lays
        // the pages side by side and only shifts them at draw time, so
        // semantics bounds cannot show the drag; the pager publishes its
        // fractional offset instead.
        awaitTab("search")
        val width = device.onNodeWithTag("search-screen").fetchSemanticsNode().boundsInRoot.width
        device.onNodeWithTag("search-screen").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(-width * 0.1f, 0f)) }
        }
        device.waitForIdle()
        // 0.4 of a page dragged: both root pages are on screen at once, which
        // is the parity the commit-only swipe lacked.
        val midOffset = pagerOffset()
        check(midOffset > 0.15f && midOffset < 1f) {
            "dragging halfway did not reveal both root pages (offset $midOffset)"
        }
        check(hasTag("sections-screen")) { "the incoming page was not composed during the drag" }
        device.onNodeWithTag("search-screen").performTouchInput {
            advanceEventTime(600)
            up()
        }
        awaitTab("search", 20_000)

        // A full swipe commits to the next root page. The search page leaves
        // composition here, but its saveable state brings the same page back
        // when it is dragged in again.
        device.onNodeWithTag("search-screen").performTouchInput {
            swipeLeft(startX = width * 0.8f, endX = width * 0.2f)
        }
        awaitTab("sections", 20_000)
        device.waitForIdle()
        check(kotlin.math.round(pagerOffset()) == 1f) { "the pager did not settle on the sections page" }
        device.onNodeWithTag("sections-screen").performTouchInput {
            swipeRight(startX = width * 0.2f, endX = width * 0.8f)
        }
        awaitTab("search", 20_000)

        // An edge-inward horizontal swipe on a detail page returns to the list.
        openThread()
        device.onNodeWithTag("thread-screen").performTouchInput {
            swipe(
                start = Offset(left + 20.dp.toPx(), centerY),
                end = Offset(left + width * 0.5f, centerY),
            )
        }
        awaitTag("board-screen", 20_000)
    }

    /** The root pager's live offset in pages: 0 = search, 1 = sections, … */
    private fun pagerOffset(): Float =
        device.onNodeWithTag("root-pager-offset").fetchSemanticsNode().config[RootPagerOffset]

    @Test
    fun longMailExpandsAndCollapsesTheFullBody() {
        loginFixture()
        fixture("POST", "/__fixture/long-mail")
        clickTab("messages")
        awaitTag("contact-author")
        device.onNodeWithText("收件箱").performClick()
        awaitTag("mail-inbox-1", 20_000)
        device.onNodeWithTag("mail-inbox-1").performClick()
        awaitTag("mail-preview-toggle-inbox-1", 20_000)
        // Collapsed: the plain preview is clamped to three lines, so the tail
        // text lives in one short Text node.
        device.onNodeWithTag("mail-preview-toggle-inbox-1").assertTextContains("展开全文")
        val previewHeight = tailTextHeight()
        clickInPage("mail-preview-toggle-inbox-1")
        device.waitUntil(timeoutMillis = 12_000) { tagText("mail-preview-toggle-inbox-1").contains("收起") }
        // Expanded: every paragraph, including the tail text, is in the body.
        device.onNodeWithText("长私信结尾", substring = true).performScrollTo().assertIsDisplayed()
        awaitTextContains("长私信正文第 60 段")
        val fullHeight = tailTextHeight()
        check(fullHeight > previewHeight) {
            "expanding did not reveal the full letter ($previewHeight -> $fullHeight)"
        }
        clickInPage("mail-preview-toggle-inbox-1")
        device.waitUntil(timeoutMillis = 12_000) { tagText("mail-preview-toggle-inbox-1").contains("展开全文") }
        val collapsedHeight = tailTextHeight()
        check(collapsedHeight < fullHeight) {
            "collapsing did not shrink the letter back to a preview ($collapsedHeight)"
        }
    }

    /** Tallest laid-out node carrying the long-mail tail text, in pixels. */
    private fun tailTextHeight(): Float =
        device.onAllNodes(hasText("长私信结尾", substring = true))
            .fetchSemanticsNodes()
            .maxOfOrNull { it.boundsInRoot.height }
            ?: error("long mail tail text is not laid out")

    @Test
    fun shortMailWithMediaShowsItsBodyWithoutAnExpandMenu() {
        loginFixture()
        fixture("POST", "/__fixture/short-mail-media")
        clickTab("messages")
        awaitTag("contact-author")
        device.onNodeWithText("收件箱").performClick()
        awaitTag("mail-inbox-1", 20_000)
        device.onNodeWithTag("mail-inbox-1").performClick()
        // The image URL is long and the mail carries an attachment, but the
        // visible text is one short line, so the body renders in full instead
        // of folding behind an expand menu.
        awaitTextContains("短私信正文")
        awaitTag("post-image", 20_000)
        check(!hasTag("mail-preview-toggle-inbox-1")) {
            "a short mail with media offered an expand menu"
        }
    }

    @Test
    fun threadPagesInFloorsAndKeepsTheAuthorFilter() {
        openThread()
        fixture("POST", "/__fixture/floors?count=32")
        refreshThread()
        awaitTag("floor-9001", 20_000)

        // Filtering by the original poster keeps only floors authored by them.
        // The first screen shows the topic and the first replies; later floors
        // are not composed until the lazy list scrolls to them, so drive the
        // filtered list instead of expecting every off-screen floor to exist.
        device.onNodeWithTag("floor-more-101").performClick()
        awaitTag("floor-only-author-101", 20_000)
        device.onNodeWithTag("floor-only-author-101").performClick()
        awaitTag("thread-author-filter-label", 20_000)
        device.onNodeWithTag("thread-author-filter-label").assertTextContains("author", substring = true)
        device.onNodeWithTag("thread-articles").performScrollToNode(hasTestTag("floor-9002"))
        awaitTag("floor-9002", 20_000)
        check(!hasTag("floor-9001")) { "a floor by another author survived the filter" }

        // Reaching the end of the first batch asks the backend for the next page
        // while the filter is still on. Scroll to the last floor of this author
        // in that batch (index arithmetic would depend on how many replies the
        // batch holds), then overscroll with a real swipe.
        device.onNodeWithTag("thread-articles").performScrollToNode(hasTestTag("floor-9028"))
        val before = requestCount("GET /open/threads/Test/101.json")
        var pulls = 0
        while (requestCount("GET /open/threads/Test/101.json") == before && pulls < 6) {
            device.onNodeWithTag("thread-articles").performTouchInput { swipeUp() }
            device.waitForIdle()
            pulls++
        }
        check(requestCount("GET /open/threads/Test/101.json") > before) {
            "scrolling to the end did not request the next floor page"
        }
        device.onNodeWithTag("thread-author-filter-label").assertTextContains("author", substring = true)
        // The next page arrives asynchronously; poll the scroll until the last
        // seeded floor is composed, then confirm its body.
        device.waitUntil(timeoutMillis = 20_000) {
            runCatching {
                device.onNodeWithTag("thread-articles")
                    .performScrollToNode(hasTestTag("floor-9032"))
            }.isSuccess
        }
        awaitTag("floor-9032", 20_000)
        awaitTextContains("分页测试回帖 32")
        // Appending must not drop the active filter.
        device.onNodeWithTag("thread-author-filter-label").assertTextContains("author", substring = true)

        // Clearing the filter reveals the other author again while both pages
        // stay in the list.
        device.onNodeWithTag("thread-clear-author-filter").performClick()
        device.waitUntil(timeoutMillis = 12_000) { !hasTag("thread-author-filter-label") }
        device.onNodeWithTag("thread-articles").performScrollToNode(hasTestTag("floor-9001"))
        awaitTag("floor-9001", 20_000)
        device.onNodeWithTag("thread-articles").performScrollToNode(hasTestTag("floor-9032"))
        awaitTag("floor-9032", 20_000)
        device.onNodeWithTag("thread-articles").performScrollToIndex(0)
        device.onNodeWithTag("thread-title").assertTextContains("测试主题")
        device.onNodeWithTag("thread-articles").performScrollToNode(hasTestTag("floor-101"))
        awaitTag("floor-101", 20_000)
    }

    @Test
    fun failedThreadRefreshKeepsBodyAndSameParameterRetryRecovers() {
        openThread()
        awaitTextContains("这是离线验收正文")
        fixture("POST", "/__fixture/fail?path=" + URLEncoder.encode("/open/threads/Test/101.json", "UTF-8"))
        awaitTag("thread-refresh", 20_000)
        device.onNodeWithTag("thread-refresh").performClick()
        awaitTag("thread-retry", 20_000)
        // The previous body must stay readable while the refresh failed.
        awaitTextContains("这是离线验收正文")
        device.onNodeWithTag("thread-retry").performClick()
        device.waitUntil(timeoutMillis = 20_000) { !hasTag("thread-retry") }
        awaitTextContains("这是离线验收正文")
        device.waitUntil(timeoutMillis = 12_000) {
            requestCount("GET /open/threads/Test/101.json") >= 3
        }
    }

    @Test
    fun favoriteBoardToggleReachesTheFixture() {
        openBoard()
        clickInPage("board-favorite")
        awaitText("取消收藏")
        awaitRequests("POST /open/favorite/add/0.json")
        clickInPage("board-favorite")
        awaitText("收藏版面")
        awaitRequests("POST /open/favorite/delete/0.json")
    }

    @Test
    fun submitsVoteAndBetFromThreadMenu() {
        loginFixture()
        openThread()
        clickInPage("thread-more")
        awaitTag("thread-vote", 20_000)
        device.onNodeWithTag("thread-vote").performClick()
        awaitTag("poll-option-1", 20_000)
        clickInPage("poll-option-1")
        clickInPage("vote-submit")
        awaitText("投票已提交")
        awaitRequests("POST /open/vote/101.json")

        device.onNodeWithTag("back").performClick()
        awaitTag("thread-title")
        clickInPage("thread-more")
        awaitTag("thread-bet", 20_000)
        device.onNodeWithTag("thread-bet").performClick()
        awaitTag("poll-option-1", 20_000)
        clickInPage("poll-option-1")
        clickInPage("bet-submit")
        awaitText("竞猜已提交")
        awaitRequests("POST /open/bet/101.json")
    }

    @Test
    fun replyEditAndDeleteFloorUseRealRequests() {
        loginFixture()
        openThread()
        clickInPage("thread-reply")
        awaitTag("thread-reply-input")
        val reply = "楼层回复 ${System.nanoTime()}"
        device.onNodeWithTag("thread-reply-input").performTextReplacement(reply)
        device.onNodeWithTag("thread-reply-send").performClick()
        awaitTag("thread-title", 20_000)
        awaitRequests("POST /open/article/Test/post.json")
        val floor = fixtureState().getJSONArray("article_ids").let { ids ->
            (0 until ids.length()).map { ids.getString(it) }.first { it != "101" && it != "201" }
        }
        refreshThread()
        device.onNodeWithTag("thread-articles").performScrollToNode(hasText(reply, substring = true))
        awaitTextContains(reply)

        device.onNodeWithTag("floor-more-$floor").performClick()
        device.onNodeWithText("编辑").performClick()
        awaitTag("compose-title")
        val updated = "$reply（已编辑）"
        device.onNodeWithTag("compose-content").performTextReplacement(updated)
        clickInPage("compose-publish")
        awaitTag("thread-title", 20_000)
        awaitRequests("POST /open/article/Test/update/$floor.json")
        refreshThread()
        device.onNodeWithTag("thread-articles").performScrollToNode(hasText(updated, substring = true))
        awaitTextContains(updated)

        device.onNodeWithTag("floor-more-$floor").performClick()
        device.onNodeWithTag("floor-delete-$floor").performClick()
        awaitTag("floor-delete-confirm")
        device.onNodeWithTag("floor-delete-confirm").performClick()
        awaitRequests("POST /open/article/Test/delete/$floor.json")
        device.waitUntil(timeoutMillis = 20_000) {
            device.onAllNodesWithText(updated, substring = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
        }
    }

    @Test
    fun readingImageOpensViewerAndZooms() {
        clearImageCache()
        openThread()
        device.onNodeWithTag("thread-articles").performScrollToNode(hasText("这是离线验收正文", substring = true))
        awaitTag("post-image", 20_000)
        device.onNodeWithTag("post-image").performClick()
        awaitTag("media-image", 20_000)
        awaitTag("media-back", 10_000)
        awaitTag("media-save", 10_000)
        check(!hasTag("media-zoom-in")) { "zoom bar should not be rendered in minimalist viewer" }
        awaitRequests("GET /fixture.png")
        // Single tap hides controls cleanly; another tap reveals them again.
        device.onNodeWithTag("media-image").performClick()
        device.waitUntil(timeoutMillis = 5_000) { !hasTag("media-save") }
        device.onNodeWithTag("media-image").performClick()
        awaitTag("media-save", 5_000)
        // Horizontal swipe exits back to the thread.
        device.onNodeWithTag("media-screen").performTouchInput {
            swipeRight(startX = width * 0.15f, endX = width * 0.85f, durationMillis = 180)
        }
        awaitTag("thread-articles", 10_000)
    }

    @Test
    fun accountSwitchKeepsDraftsIsolated() {
        loginFixture()
        clickTab("compose")
        awaitTag("compose-title")
        val title = "账号隔离草稿 ${System.nanoTime()}"
        device.onNodeWithTag("compose-title").performTextReplacement(title)
        device.onNodeWithTag("compose-content").performTextReplacement("只属于 fixture 账号")
        clickInPage("compose-save-draft")
        awaitText("草稿已保存")

        logout()
        login("fixture-two")
        clickTab("compose")
        awaitTag("compose-title")
        assertEquals("", fieldText("compose-title"))

        logout()
        login("fixture")
        clickTab("compose")
        awaitTag("compose-title")
        assertEquals(title, fieldText("compose-title"))
        device.onNodeWithTag("compose-title").performTextReplacement("")
        device.onNodeWithTag("compose-content").performTextReplacement("")
        clickInPage("compose-save-draft")
        awaitText("草稿已保存")
    }

    @Test
    fun articleCollectionHistoryAndRecommendationsLoad() {
        loginFixture()
        openThread()
        clickInPage("thread-collect-top")
        awaitText("已收藏")
        awaitRequests("POST /open/collection/add.json")
        ensureTabs()
        clickTab("profile")
        awaitTag("profile-history")
        clickInPage("profile-history")
        awaitTag("history-101", 20_000)
        device.onNodeWithTag("back").performClick()
        awaitTag("profile-collections")
        clickInPage("profile-collections")
        awaitTag("collections-screen", 20_000)
        awaitTextContains("测试主题")

        device.onNodeWithTag("back").performClick()
        // Back returns to the pager on the page the detail was opened from.
        awaitTab("profile")
        device.onNodeWithTag("tab-sections").performClick()
        awaitTab("sections")
        // 版面推荐 moved into the home overflow menu next to 时间线 and 文章收藏.
        device.onNodeWithTag("home-more").performClick()
        awaitTag("home-recommend")
        device.onNodeWithTag("home-recommend").performClick()
        awaitTag("recommend-screen", 20_000)
        awaitTextContains("测试主题")
    }

    @Test
    fun reactionUpdatesServerCountsAndProfileOpens() {
        loginFixture()
        openThread()
        clickInPage("floor-like-101")
        awaitRequests("GET /open/article/Test/like/101.json")
        awaitTextContains("赞 1")
        device.onNodeWithTag("floor-author-101").performClick()
        awaitTextContains("在线状态")
        awaitTextContains("注册状态")
    }

    @Test
    fun themeAndFontPreferencesPersist() {
        loginFixture()
        clickTab("profile")
        awaitTag("profile-settings")
        clickInPage("profile-settings")
        awaitTag("settings-theme-2")
        clickInPage("settings-theme-2")
        device.waitUntil(timeoutMillis = 12_000) { selected("settings-theme-2") }
        clickInPage("settings-font-1.15")
        device.waitUntil(timeoutMillis = 12_000) { selected("settings-font-1.15") }
        device.onNodeWithTag("back").performClick()
        awaitTag("profile-settings")
        clickInPage("profile-settings")
        awaitTag("settings-theme-2")
        device.waitUntil(timeoutMillis = 12_000) { selected("settings-theme-2") }
        device.waitUntil(timeoutMillis = 12_000) { selected("settings-font-1.15") }
        clickInPage("settings-theme-0")
        device.waitUntil(timeoutMillis = 12_000) { selected("settings-theme-0") }
        clickInPage("settings-font-1.0")
        device.waitUntil(timeoutMillis = 12_000) { selected("settings-font-1.0") }
    }

    @Test
    fun switchesBetweenSavedAccounts() {
        loginFixture()
        logout()
        login("fixture-two")
        ensureTabs()
        clickTab("profile")
        awaitTag("profile-accounts")
        clickInPage("profile-accounts")
        awaitTag("account-switch-fixture", 20_000)
        clickInPage("account-switch-fixture")
        awaitTag("search-screen", 20_000)
        ensureTabs()
        clickTab("profile")
        awaitTag("profile-accounts")
        clickInPage("profile-accounts")
        awaitTag("accounts-add", 20_000)
        device.waitUntil(timeoutMillis = 12_000) { !hasTag("account-switch-fixture") }
    }

    private fun openBoard() {
        loginFixture()
        clickTab("sections")
        // The sections page is composed as the pager neighbour even while the
        // search page is showing, so wait for the bar to select it before
        // touching anything inside it.
        awaitTab("sections")
        // 全部分区 lives in the home overflow menu since the module reshuffle.
        device.onNodeWithTag("home-more").performClick()
        awaitTag("all-sections", 20_000)
        device.onNodeWithTag("all-sections").performClick()
        awaitTag("section-0")
        clickInPage("section-0")
        awaitTag("board-Test")
        clickInPage("board-Test")
        awaitTag("board-screen")
    }

    private fun openThread() {
        openBoard()
        clickInPage("article-101")
        awaitTag("thread-title", 18_000)
    }

    private fun refreshThread() {
        val before = requestCount("GET /open/threads/Test/101.json")
        // Refresh is a root app-bar action owned by the thread, not a menu item.
        awaitTag("thread-refresh", 20_000)
        device.onNodeWithTag("thread-refresh").performClick()
        device.waitUntil(timeoutMillis = 20_000) {
            requestCount("GET /open/threads/Test/101.json") > before
        }
    }

    private fun logout() {
        ensureTabs()
        clickTab("profile")
        awaitTag("profile-settings")
        clickInPage("profile-settings")
        awaitTag("settings-logout")
        clickInPage("settings-logout")
        awaitText("确认")
        device.onNodeWithText("确认").performClick()
        awaitTag("login-account", 20_000)
    }

    private fun login(username: String) {
        device.waitUntil(timeoutMillis = 18_000) { hasTag("login-account") }
        device.onNodeWithTag("login-account").performTextReplacement(username)
        device.onNodeWithTag("login-password").performTextReplacement("fixture-password")
        device.onNodeWithTag("login-submit").performClick()
        device.waitUntil(timeoutMillis = 20_000) { hasTag("search-screen") || hasTag("tab-compose") }
    }

    private fun ipv6State(): ToggleableState =
        device.onNodeWithTag("settings-ipv6").fetchSemanticsNode().config[SemanticsProperties.ToggleableState]

    private fun fieldText(tag: String): String =
        device.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun selected(tag: String): Boolean =
        device.onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false }

    private fun ensureTabs() {
        while (!hasTag("root-pager") && hasTag("back")) {
            device.onNodeWithTag("back").performClick()
            device.waitForIdle()
        }
    }

    private fun summonSearchNavBar() {
        if (hasTag("tab-sections")) return
        if (hasTag("ai-composer-card")) {
            device.onNodeWithTag("ai-composer-card").performTouchInput {
                swipe(
                    start = Offset(centerX, centerY),
                    end = Offset(centerX, centerY - 64.dp.toPx()),
                )
            }
        } else if (hasTag("search-nav-handle")) {
            device.onNodeWithTag("search-nav-handle").performClick()
        }
        awaitTag("tab-sections", 10_000)
    }

    private fun clickTab(page: String) {
        ensureTabs()
        if (!hasTag("tab-$page")) summonSearchNavBar()
        awaitTag("tab-$page", 12_000)
        device.onNodeWithTag("tab-$page").performClick()
    }

    private fun clearImageCache() {
        val media = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "BYR-Client/media")
        media.listFiles { file -> file.name.startsWith("image-") }?.forEach { it.delete() }
    }

    /** Remove the fixture picture from both MediaStore and the legacy album. */
    private fun clearSavedFixture() {
        runCatching {
            shell("""content delete --uri content://media/external/images/media --where "_display_name LIKE 'fixture%'"""")
        }
        runCatching { shell("""rm -f "/sdcard/Pictures/BYR Client"/fixture*.png""") }
    }

    private fun tagText(tag: String): String =
        device.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("") { it.text }

    @Test
    fun aiSettingsSavesMaskedKeyAndFloorLeftSwipeQuotesIntoAiChat() {
        loginFixture()
        clickTab("profile")
        awaitTag("profile-settings")
        clickInPage("profile-settings")
        awaitTag("settings-ai-config")
        clickInPage("settings-ai-config")
        awaitTag("ai-provider-kimi")
        device.onNodeWithTag("ai-apikey-input").performTextReplacement("sk-fixture-kimi-9999")
        clickInPage("ai-save-provider")
        awaitTextContains("sk-f••••9999")

        // Return and open a thread to test floor body left-swipe vs right-edge back.
        openThread()
        awaitTag("floor-101", 20_000)
        device.onNodeWithTag("floor-101").performTouchInput {
            swipe(
                start = Offset(width * 0.65f, centerY),
                end = Offset(width * 0.15f, centerY),
            )
        }
        awaitTag("floor-ask-ai-101", 10_000)
        device.onNodeWithTag("floor-ask-ai-101").performClick()
        awaitTag("ai-chat-panel", 15_000)
        awaitTag("ai-pending-quote", 15_000)
        awaitTextContains("测试主题")

        // Back from AI chat restores the thread; right-edge left-swipe still exits thread.
        device.onNodeWithTag("back").performClick()
        awaitTag("thread-screen", 15_000)
        device.onNodeWithTag("thread-screen").performTouchInput {
            swipe(
                start = Offset(right - 16.dp.toPx(), centerY),
                end = Offset(left + width * 0.4f, centerY),
            )
        }
        awaitTag("board-screen", 20_000)
    }

    @Test
    fun aiHistoryDrawerDeepSeekBarAndProfileAskAiWithLazyPosts() {
        loginFixture()
        // Bottom nav is hidden on Search by default; dragging up on the composer summons it.
        check(!hasTag("tab-sections")) { "bottom nav should be auto-hidden on search tab" }
        summonSearchNavBar()
        awaitTag("tab-sections", 10_000)

        // DeepSeek-style bottom composer controls and ChatGPT-style slide-out history drawer.
        awaitTag("ai-provider-chip", 15_000)
        awaitTag("ai-web-toggle", 15_000)
        device.onNodeWithTag("ai-history-entry").performClick()
        awaitTag("ai-history-drawer", 10_000)
        awaitTag("ai-drawer-new", 10_000)
        device.onNodeWithTag("ai-drawer-close").performClick()
        device.waitUntil(timeoutMillis = 10_000) { !hasTag("ai-history-drawer") }

        // Open another user's profile via user search.
        device.onNodeWithTag("search-mode-user").performClick()
        device.onNodeWithTag("search-query").performTextReplacement("author")
        device.onNodeWithTag("search-submit").performClick()
        awaitTag("profile-header-card", 20_000)

        // Left-swiping the other user's header card reveals Ask AI and quotes their profile.
        device.onNodeWithTag("profile-header-card").performTouchInput {
            swipe(
                start = Offset(width * 0.65f, centerY),
                end = Offset(width * 0.15f, centerY),
            )
        }
        awaitTag("profile-ask-ai-author", 10_000)
        device.onNodeWithTag("profile-ask-ai-author").performClick()
        awaitTag("ai-chat-panel", 15_000)
        awaitTag("ai-pending-quote", 15_000)
        awaitTextContains("引用用户：author")

        // Returning to the profile, historical posts stay idle until clicked, scan sequentially until >=4 posts, and offer Refresh.
        device.onNodeWithTag("back").performClick()
        awaitTag("profile-screen", 15_000)
        val beforeSearch = requestCount("GET /open/search/article.json")
        device.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-posts-load"))
        assertEquals(beforeSearch, requestCount("GET /open/search/article.json"))
        device.onNodeWithTag("profile-posts-load").performClick()
        awaitTag("profile-posts-board-Other", 20_000)
        awaitTag("profile-posts-board-Test", 20_000)
        awaitTag("profile-posts-refresh", 10_000)
    }

    @Test
    fun aiMemoryPreferencesAndTimelineTopRefreshWork() {
        loginFixture()
        // Switching to Sections -> Timeline exposes top-bar refresh directly.
        summonSearchNavBar()
        clickTab("sections")
        awaitTag("home-timeline", 15_000)
        device.onNodeWithTag("home-timeline").performClick()
        awaitTag("sections-refresh", 15_000)
        device.onNodeWithTag("sections-refresh").performClick()

        // Navigate to Settings -> AI Memory & Preferences and save a preference + long-term memory.
        clickTab("profile")
        awaitTag("profile-settings", 15_000)
        clickInPage("profile-settings")
        awaitTag("settings-ai-memory", 15_000)
        clickInPage("settings-ai-memory")
        awaitTag("ai-pref-style-concise", 15_000)
        device.onNodeWithTag("ai-pref-style-concise").performClick()
        device.onNodeWithTag("ai-pref-boards").performTextReplacement("JobInfo, Test")
        clickInPage("ai-memory-save-prefs")
        awaitTextContains("已保存 AI 偏好设置")

        device.onNodeWithTag("ai-memory-input").performTextReplacement("关注校招与分布式系统")
        clickInPage("ai-memory-add")
        awaitTextContains("关注校招与分布式系统")
    }

    /**
     * Every audio play/pause control on screen, in tree order. The idle bar and
     * the active player share one visual slot but not one tag (the idle row is
     * addressed per attachment), so the accessible name — 播放 / 暂停 — is the
     * stable handle for both, which is also what a screen reader announces.
     */
    private fun audioToggleNodes() =
        device.onAllNodes(
            androidx.compose.ui.test.SemanticsMatcher("is an audio toggle") { node ->
                val tag = node.config.getOrElse(SemanticsProperties.TestTag) { "" }
                (tag == "media-audio-toggle" || tag.startsWith("media-audio-play-")) &&
                    SemanticsProperties.ContentDescription in node.config
            },
        )

    private fun audioToggleLabels(): List<String> =
        audioToggleNodes().fetchSemanticsNodes(atLeastOneRootRequired = false).map { node ->
            node.config[SemanticsProperties.ContentDescription].joinToString("")
        }

    private fun awaitAudioToggle(label: String, timeout: Long = 12_000) {
        device.waitUntil(timeoutMillis = timeout) { audioToggleLabels().any { it.contains(label) } }
    }

    private fun clickAudioToggle(label: String) {
        val index = audioToggleLabels().indexOfFirst { it.contains(label) }
        check(index >= 0) { "no $label audio toggle is on screen" }
        audioToggleNodes()[index].performClick()
    }

    private fun isEmulator(): Boolean =
        Build.HARDWARE in setOf("goldfish", "ranchu") ||
            Build.FINGERPRINT.contains("generic") ||
            Build.FINGERPRINT.contains("emulator") ||
            Build.PRODUCT.contains("sdk") ||
            Build.MODEL.contains("Emulator")

    private fun requireEmulator(case: String) {
        assumeTrue(
            "$case changes public storage or display settings; it runs on emulators only",
            isEmulator(),
        )
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun loginFixture() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        assumeTrue("Fixture tests require the isolated E2E package", target.endsWith(".e2e"))
        device.waitUntil(timeoutMillis = 18_000) {
            hasTag("login-account") || hasTag("search-screen") || hasTag("tab-compose")
        }
        if (hasTag("login-account")) login("fixture")
        device.waitUntil(timeoutMillis = 18_000) { hasTag("search-screen") || hasTag("tab-compose") }
    }

    private fun clickInPage(tag: String) {
        device.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun hasTag(tag: String): Boolean =
        device.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

    /**
     * Whether the bottom bar shows [page] as the current root page. The root
     * pages share one pager and the neighbour is always composed, so a screen
     * tag being present says nothing about which page the user is looking at;
     * the bar's selected state is the only honest signal.
     */
    private fun tabSelected(page: String): Boolean =
        runCatching {
            device.onNodeWithTag("tab-$page").fetchSemanticsNode()
                .config.getOrElse(SemanticsProperties.Selected) { false }
        }.getOrDefault(false)

    private fun awaitTab(page: String, timeout: Long = 12_000) {
        val index = listOf("search", "sections", "messages", "profile").indexOf(page)
        device.waitUntil(timeoutMillis = timeout) {
            val settled = runCatching { kotlin.math.abs(pagerOffset() - index) <= 0.01f }.getOrDefault(false)
            if (page == "search") settled && hasTag("search-screen") else settled && tabSelected(page)
        }
    }

    private fun awaitTag(tag: String, timeout: Long = 12_000) {
        device.waitUntil(timeoutMillis = timeout) { hasTag(tag) }
    }

    private fun awaitText(text: String, timeout: Long = 12_000) {
        device.waitUntil(timeoutMillis = timeout) {
            device.onAllNodesWithText(text).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun awaitTextContains(text: String) {
        device.waitUntil(timeoutMillis = 15_000) {
            device.onAllNodesWithText(text, substring = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    private fun requestCount(key: String): Int =
        fixtureState().optJSONObject("requests")?.optInt(key) ?: 0

    private fun requestCountMatching(prefix: String): Int {
        val requests = fixtureState().optJSONObject("requests") ?: return 0
        return requests.keys().asSequence().filter { it.startsWith(prefix) }.sumOf { requests.optInt(it) }
    }

    private fun awaitRequests(key: String, atLeast: Int = 1, timeout: Long = 15_000) {
        device.waitUntil(timeoutMillis = timeout) { requestCount(key) >= atLeast }
    }

    private fun fixtureState(): JSONObject = JSONObject(fixture("GET", "/__fixture/state"))

    private fun lastSearch(): JSONObject = fixtureState().optJSONObject("last_search") ?: JSONObject()

    private fun fixture(method: String, path: String): String {
        val connection = URL("http://127.0.0.1:17462$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            if (method == "POST") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(0)
            }
            val code = connection.responseCode
            check(code == 200) { "fixture $method $path returned $code" }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
