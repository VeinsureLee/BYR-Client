package cn.byr.bbs.byrclient

import android.os.Build
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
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
        device.onNodeWithTag("tab-compose").performClick()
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
        shell("find /sdcard/Download -maxdepth 1 -name fixture*.png -delete")
        try {
            openThread()
            device.onNodeWithTag("thread-articles").performScrollToNode(hasText("这是离线验收正文", substring = true))
            awaitTag("post-image", 20_000)
            device.onNodeWithTag("post-image").performClick()
            awaitTag("media-image", 20_000)
            device.onNodeWithTag("media-save").performClick()
            val ui = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            device.waitUntil(timeoutMillis = 20_000) { ui.currentPackageName != "cn.byr.bbs.byrclient.e2e" }
            val save = ui.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("SAVE")), 15_000)
                ?: ui.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("Save")), 10_000)
                ?: ui.wait(
                    androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.textContains("SAVE")),
                    10_000,
                )
            checkNotNull(save) { "system document picker has no Save action" }
            save.click()
            device.waitUntil(timeoutMillis = 20_000) { hasTag("media-image") }
            device.waitUntil(timeoutMillis = 10_000) {
                shell("ls /sdcard/Download").lineSequence().any { it.trim() == "fixture.png" }
            }
        } finally {
            shell("find /sdcard/Download -maxdepth 1 -name fixture*.png -delete")
        }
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
        device.onNodeWithTag("tab-sections").performClick()
        // The default module is the top ten, so its rows and the widget request
        // are visible without opening another entry.
        awaitTag("sections-screen")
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

        device.onNodeWithTag("home-more").performClick()
        awaitTag("home-timeline")
        device.onNodeWithTag("home-timeline").performClick()
        awaitTag("timeline-screen", 20_000)
        awaitTextContains("测试主题")
        device.onNodeWithTag("back").performClick()
        awaitTag("sections-screen")
        awaitTag("top-screen", 20_000)

        device.onNodeWithTag("home-more").performClick()
        awaitTag("home-collections")
        device.onNodeWithTag("home-collections").performClick()
        awaitTag("collections-screen", 20_000)
    }

    @Test
    fun repliesToAndDeletesAMail() {
        loginFixture()
        device.onNodeWithTag("tab-messages").performClick()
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
        device.onNodeWithTag("tab-messages").performClick()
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
        device.onNodeWithTag("tab-compose").performClick()
        awaitTag("compose-title")
        val title = "原生编辑器草稿验收"
        val body = "保留中文和 Unicode 选区 📨"
        device.onNodeWithTag("compose-title").performTextReplacement(title)
        device.onNodeWithTag("compose-content").performTextReplacement(body)
        clickInPage("compose-save-draft")
        awaitText("草稿已保存")
        device.onNodeWithTag("back").performClick()
        awaitTag("tab-compose")
        device.onNodeWithTag("tab-compose").performClick()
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
        device.onNodeWithTag("tab-profile").performClick()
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
        device.onNodeWithTag("tab-compose").performClick()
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
        device.onNodeWithTag("tab-messages").performClick()
        awaitTag("contact-author")
        clickInPage("contact-author")
        awaitText("测试站内信")
        device.onNodeWithTag("conversation-send").performClick()
        awaitTag("mail-title")
        val title = "原生私信离线验收 ${System.nanoTime()}"
        device.onNodeWithTag("mail-title").performTextReplacement(title)
        device.onNodeWithTag("mail-content").performTextReplacement("离线会话回复")
        clickInPage("mail-send")
        awaitTag("conversation-list")
        awaitText("测试站内信")
        device.onNodeWithTag("conversation-list").performScrollToNode(hasText("我 · $title"))
        awaitText("离线会话回复")
        awaitRequests("POST /open/mail/send.json")
    }

    @Test
    fun addsAndRemovesBlacklistEntry() {
        loginFixture()
        device.onNodeWithTag("tab-profile").performClick()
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
        awaitText("AI 搜索尚未配置")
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
        clickInPage("thread-more")
        awaitTag("thread-refresh")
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
    fun failedThreadRefreshKeepsBodyAndSameParameterRetryRecovers() {
        openThread()
        awaitTextContains("这是离线验收正文")
        fixture("POST", "/__fixture/fail?path=" + URLEncoder.encode("/open/threads/Test/101.json", "UTF-8"))
        clickInPage("thread-more")
        awaitTag("thread-refresh")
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
        awaitTag("compose-title")
        val reply = "楼层回复 ${System.nanoTime()}"
        device.onNodeWithTag("compose-title").performTextReplacement("Re: 测试主题")
        device.onNodeWithTag("compose-content").performTextReplacement(reply)
        clickInPage("compose-publish")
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
        device.onNodeWithTag("media-zoom-in").performClick()
        awaitTextContains("缩放 125%")
        awaitRequests("GET /fixture.png")
    }

    @Test
    fun accountSwitchKeepsDraftsIsolated() {
        loginFixture()
        device.onNodeWithTag("tab-compose").performClick()
        awaitTag("compose-title")
        val title = "账号隔离草稿 ${System.nanoTime()}"
        device.onNodeWithTag("compose-title").performTextReplacement(title)
        device.onNodeWithTag("compose-content").performTextReplacement("只属于 fixture 账号")
        clickInPage("compose-save-draft")
        awaitText("草稿已保存")

        logout()
        login("fixture-two")
        device.onNodeWithTag("tab-compose").performClick()
        awaitTag("compose-title")
        assertEquals("", fieldText("compose-title"))

        logout()
        login("fixture")
        device.onNodeWithTag("tab-compose").performClick()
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
        device.onNodeWithTag("tab-profile").performClick()
        awaitTag("profile-history")
        clickInPage("profile-history")
        awaitTag("history-101", 20_000)
        device.onNodeWithTag("back").performClick()
        awaitTag("profile-collections")
        clickInPage("profile-collections")
        awaitTag("collections-screen", 20_000)
        awaitTextContains("测试主题")

        device.onNodeWithTag("back").performClick()
        awaitTag("tab-sections")
        device.onNodeWithTag("tab-sections").performClick()
        awaitTag("sections-screen")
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
        device.onNodeWithTag("tab-profile").performClick()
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
        device.onNodeWithTag("tab-profile").performClick()
        awaitTag("profile-accounts")
        clickInPage("profile-accounts")
        awaitTag("account-switch-fixture", 20_000)
        clickInPage("account-switch-fixture")
        awaitTag("tab-sections", 20_000)
        ensureTabs()
        device.onNodeWithTag("tab-profile").performClick()
        awaitTag("profile-accounts")
        clickInPage("profile-accounts")
        awaitTag("accounts-add", 20_000)
        device.waitUntil(timeoutMillis = 12_000) { !hasTag("account-switch-fixture") }
    }

    private fun openBoard() {
        loginFixture()
        device.onNodeWithTag("tab-sections").performClick()
        awaitTag("sections-screen")
        clickInPage("all-sections")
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
        clickInPage("thread-more")
        awaitTag("thread-refresh")
        device.onNodeWithTag("thread-refresh").performClick()
        device.waitUntil(timeoutMillis = 20_000) {
            requestCount("GET /open/threads/Test/101.json") > before
        }
    }

    private fun logout() {
        ensureTabs()
        device.onNodeWithTag("tab-profile").performClick()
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
        awaitTag("tab-compose", 20_000)
    }

    private fun ipv6State(): ToggleableState =
        device.onNodeWithTag("settings-ipv6").fetchSemanticsNode().config[SemanticsProperties.ToggleableState]

    private fun fieldText(tag: String): String =
        device.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun selected(tag: String): Boolean =
        device.onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false }

    private fun ensureTabs() {
        while (!hasTag("tab-profile") && hasTag("back")) {
            device.onNodeWithTag("back").performClick()
            device.waitForIdle()
        }
    }

    private fun clearImageCache() {
        val media = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "BYR-Client/media")
        media.listFiles { file -> file.name.startsWith("image-") }?.forEach { it.delete() }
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
        device.waitUntil(timeoutMillis = 18_000) { hasTag("login-account") || hasTag("tab-compose") }
        if (hasTag("login-account")) login("fixture")
        awaitTag("tab-compose", 18_000)
    }

    private fun clickInPage(tag: String) {
        device.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun hasTag(tag: String): Boolean =
        device.onAllNodesWithTag(tag).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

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
