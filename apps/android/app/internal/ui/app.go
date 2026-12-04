package ui

import (
	"context"
	"errors"
	"fmt"
	"image"
	"image/color"
	"os"
	"strings"
	"sync/atomic"
	"time"

	"gioui.org/font"
	"gioui.org/font/opentype"
	"gioui.org/io/clipboard"
	"gioui.org/io/key"
	"gioui.org/io/semantic"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/widget/material"
	"golang.org/x/exp/shiny/materialdesign/icons"

	"github.com/VeinsureLee/BYR-Client/apps/android/app/internal/bootstrap"
	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
	"github.com/VeinsureLee/BYR-Client/core/resources/fonts"
)

type Page uint8

const (
	PageLogin Page = iota
	PageHome
	PageSection
	PageTop
	PageBoard
	PageThread
	PageTimeline
	PageFavorites
	PageSearch
	PageMessages
	PageChat
	PageMailbox
	PageMail
	PageMailCompose
	PageRefers
	PageSelf
	PageUser
	PageHistory
	PageBlacklist
	PageSettings
	PageAccounts
	PageVote
	PageBet
	PageCompose
)

type Route struct {
	Page   Page
	Name   string
	ID     string
	Sub    string
	Number int

	// Only set by a selection from a rendered board list. It travels with
	// the thread route (including when Home saves its back stack).
	readingFrom *boardReadingSource
}

type invalidator interface{ Invalidate() }

type App struct {
	window     invalidator
	version    string
	theme      *material.Theme
	palette    appearance.Palette
	icons      map[string]*widget.Icon
	systemBars systemBarColors

	updates chan func()
	ctx     context.Context
	close   context.CancelFunc
	cancel  context.CancelFunc

	started          bool
	ready            bool
	initErr          string
	busy             bool
	reading          bool
	runSerial        uint64
	message          string
	failed           bool
	noticeGeneration uint64

	core *application.App
	dir  string

	stack []Route

	sections       []forum.Section
	section        forum.Section
	boards         []forum.Board
	board          forum.Board
	thread         forum.Thread
	articles       []forum.Article
	favorite       forum.Favorite
	favoriteBoards []forum.Board
	collect        forum.Collection
	pagination     forum.Pagination
	user           forum.User
	savedAccounts  []application.SavedAccount
	history        []local.History
	blacklist      forum.Blacklist
	vote           forum.Vote
	bet            forum.Bet

	contacts    []application.Contact
	chat        []application.ChatMessage
	mailbox     forum.Mailbox
	mail        forum.Mail
	refers      forum.Refers
	mailEditor  mailEditor
	blacklistIn widget.Editor
	scoreIn     widget.Editor
	forwardIn   widget.Editor
	ipv6        widget.Bool
	choice      string

	username             widget.Editor
	password             widget.Editor
	remember             widget.Bool
	searchEdit           widget.Editor
	searchMode           string
	searchResults        []forum.Article
	searchPagination     forum.Pagination
	searchHasRun         bool
	searchListQuery      string
	searchIncomplete     bool
	searchFailedBoards   int
	searchRetryQuery     string
	searchRetryPage      int
	expandedPosts        map[string]bool
	expandedMail         map[string]bool
	pinnedExpanded       bool
	pinnedByRoute        map[string]bool
	threadMoreOpen       bool
	threadMenuList       widget.List
	threadExtrasBusy     bool
	threadExtrasDone     bool
	threadExtras         map[threadExtrasKey]*threadExtrasState
	threadExtrasSerial   uint64
	threadReq            threadReadRequest
	threadReqSerial      uint64
	threadRefreshPending bool
	threadRequestPage    int
	threadRetryPage      int
	threadRetryRefresh   bool
	threadModels         map[string]*postThreadContent
	threadLoadedRoute    Route
	threadLoadedRequest  Route
	threadAnchors        map[listKey]threadAnchor
	threadViewports      map[listKey]threadViewportKey
	threadVote           *forum.Vote
	threadBet            *forum.Bet

	listStates                                                                                                map[listKey]*widget.List
	homeList, sectionList, timelineList, favoriteList, selfList, composeList, topList, recommendList, auxList widget.List
	emptyList, moduleTabList                                                                                  widget.List
	moduleTabsKey, moduleTabsSelected                                                                         string
	messageAfterLoad                                                                                          string

	clicks       map[string]*widget.Clickable
	actionPulses map[string]time.Time

	favoriteTab        string
	topTab             string
	compose            composeState
	lastClip           string
	images             map[string]*mobileImage
	imageCacheBytes    int
	imageSlots         chan struct{}
	imageDecodeSlot    chan struct{}
	imageResults       chan func()
	imageWaiting       atomic.Int32
	imageFrame         uint64
	viewerImage        *mobileImage
	animated           [maxVisibleAnimatedGIFs]*mobileImage
	animationAt        time.Time
	threadImageUses    []threadImageUse
	threadRowSizes     []int
	threadMediaRow     int
	threadMediaY       int
	mediaRunSerial     uint64
	imageSaveFeedback  bool
	imageViewer        string
	imageViewerRaw     string
	imageScale         float32
	imagePan           image.Point
	imageViewerTag     struct{ marker byte }
	imageGesture       imageGestureState
	closed             atomic.Bool
	themed             bool
	dark               bool
	colorScheme        string
	pageKey            string
	sectionTab         string
	renderPanic        string
	startAt            time.Time
	busySince          time.Time
	exitArmed          bool
	exitAt             time.Time
	sectionSwipeTag    struct{ marker byte }
	sectionSwipe       sectionSwipeState
	homeSnapshots      map[string]*homeNavigationSnapshot
	lastHomeModule     string
	homeRestorePending *homeNavigationSnapshot
	homeRestoreWait    bool
	confirmation       *confirmationDialog
	confirmationTag    struct{}
	measuringEmpty     bool
	retryAction        func()
}

type composeState struct {
	board, title, content, replyID, editID string
	session                                application.SessionInfo
	titleEditor, contentEditor             widget.Editor
	linkURL, linkText                      widget.Editor
	anonymous, signature, email, outgo     widget.Bool
	boardLocked, ready, loading, linkOpen  bool
	publishing, submitted                  bool
	publishedID                            string
}

func New(window invalidator) (*App, error) {
	faces, err := opentype.ParseCollection(fonts.Regular)
	if err != nil {
		return nil, err
	}
	theme := material.NewTheme()
	theme.Shaper = text.NewShaper(text.WithCollection(faces), text.NoSystemFonts())
	theme.Face = faces[0].Font.Typeface
	theme.TextSize = 15
	ctx, cancel := context.WithCancel(context.Background())
	a := &App{
		window: window, version: "dev", theme: theme, ctx: ctx, close: cancel,
		updates: make(chan func(), 128), clicks: map[string]*widget.Clickable{}, actionPulses: map[string]time.Time{}, images: map[string]*mobileImage{}, expandedPosts: map[string]bool{}, expandedMail: map[string]bool{}, pinnedByRoute: map[string]bool{}, threadAnchors: make(map[listKey]threadAnchor), threadViewports: make(map[listKey]threadViewportKey), listStates: make(map[listKey]*widget.List), homeSnapshots: make(map[string]*homeNavigationSnapshot),
		imageResults: make(chan func(), maxImageJobs), imageDecodeSlot: make(chan struct{}, 1), threadMediaRow: -1,
		stack: []Route{{Page: PageLogin}}, favoriteTab: "boards", topTab: "top", searchMode: "ai", sectionTab: "favorites", imageScale: 1,
		homeList:       widget.List{List: layout.List{Axis: layout.Vertical}},
		sectionList:    widget.List{List: layout.List{Axis: layout.Vertical}},
		timelineList:   widget.List{List: layout.List{Axis: layout.Vertical}},
		favoriteList:   widget.List{List: layout.List{Axis: layout.Vertical}},
		selfList:       widget.List{List: layout.List{Axis: layout.Vertical}},
		composeList:    widget.List{List: layout.List{Axis: layout.Vertical}},
		topList:        widget.List{List: layout.List{Axis: layout.Vertical}},
		recommendList:  widget.List{List: layout.List{Axis: layout.Vertical}},
		auxList:        widget.List{List: layout.List{Axis: layout.Vertical}},
		emptyList:      widget.List{List: layout.List{Axis: layout.Vertical}},
		moduleTabList:  widget.List{List: layout.List{Axis: layout.Horizontal}},
		threadMenuList: widget.List{List: layout.List{Axis: layout.Vertical}},
	}
	a.setPalette(appearance.BYRBlue, false)
	a.searchEdit.SingleLine = true
	// Search submits only through its visible button. Gio's Submit flag treats
	// a newline inside an EditEvent as an IME action and truncates the suffix.
	a.searchEdit.Submit = false
	a.searchEdit.InputHint = key.HintAny
	a.username.SingleLine = true
	// Email-type IME keeps English usernames free of sentence capitalization
	// and autocorrect churn that some keyboards apply to plain text fields.
	a.username.InputHint = key.HintEmail
	a.password.SingleLine = true
	a.password.Mask = '•'
	a.password.InputHint = key.HintPassword
	// Login is submitted by the visible button, not by candidate confirmation.
	a.password.Submit = false
	a.forwardIn.SingleLine = true
	a.forwardIn.InputHint = key.HintEmail
	a.blacklistIn.SingleLine = true
	a.blacklistIn.InputHint = key.HintEmail
	a.scoreIn.SingleLine = true
	a.scoreIn.InputHint = key.HintNumeric
	iconData := map[string][]byte{
		"home": icons.ActionHome, "timeline": icons.ActionDateRange,
		"favorite": icons.ActionFavoriteBorder, "favorite_on": icons.ActionFavorite,
		"star": icons.ToggleStarBorder, "star_on": icons.ToggleStar,
		"mail": icons.CommunicationEmail, "self": icons.SocialPerson,
		"search": icons.ActionSearch, "back": icons.NavigationArrowBack,
		"refresh": icons.NavigationRefresh, "like": icons.ActionThumbUp,
		"like_on": icons.ActionCheckCircle, "down": icons.ActionThumbDown,
		"down_on": icons.NavigationClose, "reply": icons.ContentReply,
		"hash": icons.ActionList, "board": icons.ActionList,
		"link": icons.ContentLink, "copy": icons.ContentContentCopy,
		"trash": icons.ActionDelete, "clock": icons.ActionSchedule,
		"plus": icons.ContentAdd, "hot": icons.ActionTrendingUp,
		"edit": icons.EditorModeEdit, "send": icons.ContentSend,
		"next": icons.NavigationArrowForward, "expand_more": icons.NavigationExpandMore,
		"expand_less": icons.NavigationExpandLess, "check": icons.ActionCheckCircle,
		"alert": icons.ActionInfoOutline, "close": icons.NavigationClose,
		"more": icons.NavigationMoreVert,
	}
	a.icons = make(map[string]*widget.Icon, len(iconData))
	for name, data := range iconData {
		icon, err := widget.NewIcon(data)
		if err != nil {
			return nil, err
		}
		a.icons[name] = icon
	}
	a.syncSystemBars(a.backgroundBars())
	return a, nil
}

func (a *App) SetVersion(v string) { a.version = v }
func (a *App) Close() {
	if a.closed.Swap(true) {
		return
	}
	a.clearImageCache()
	a.imageViewer = ""
	a.imageViewerRaw = ""
	a.imageScale = 1
	a.saveComposeDraft()
	a.close()
}

// Back handles the Android system back gesture. Inner pages pop; tab roots
// return to Home so a swipe never drops the user out of the app by accident.
// Home at the root is left to the system, which closes the activity.
func (a *App) Back() bool {
	if !a.ready || !a.handlesBack() {
		return false
	}
	if a.imageViewer != "" {
		a.closeImageViewer()
		return true
	}
	if a.busy && !a.cancelRead() {
		return true
	}
	a.navigateBack()
	return true
}

func (a *App) handlesBack() bool {
	if !a.ready {
		return false
	}
	if a.imageViewer != "" {
		return true
	}
	if a.canBack() {
		return true
	}
	switch a.current().Page {
	case PageLogin:
		return false
	case PageSearch:
		// The search tab is the launcher root; back asks for confirmation
		// instead of dropping the user out on a stray edge swipe.
		return true
	}
	return true
}

func (a *App) navigateBack() {
	if a.imageViewer != "" {
		a.closeImageViewer()
		return
	}
	if a.canBack() {
		a.back()
		return
	}
	if a.current().Page == PageSearch {
		if a.exitArmed && time.Since(a.exitAt) < 2*time.Second {
			a.saveComposeDraft()
			a.close()
			os.Exit(0)
		}
		a.exitArmed = true
		a.exitAt = time.Now()
		a.message = "再返回一次退出应用"
		a.failed = false
		a.window.Invalidate()
		time.AfterFunc(2*time.Second, func() {
			a.post(func() {
				if a.exitArmed && time.Since(a.exitAt) >= 2*time.Second {
					a.exitArmed = false
					if a.message == "再返回一次退出应用" {
						a.message = ""
					}
				}
			})
		})
		return
	}
	a.setTab(PageSearch)
}

func (a *App) handleSystemBack(gtx layout.Context) {
	if !a.handlesBack() {
		return
	}
	for {
		event, ok := gtx.Event(key.Filter{Name: key.NameBack})
		if !ok {
			return
		}
		ke, ok := event.(key.Event)
		if !ok || ke.State != key.Press {
			continue
		}
		if a.confirmation != nil {
			a.confirmation = nil
			a.window.Invalidate()
			continue
		}
		if a.current().Page == PageCompose && (gtx.Focused(&a.compose.titleEditor) || gtx.Focused(&a.compose.contentEditor)) {
			gtx.Execute(key.FocusCmd{})
			continue
		}
		if a.imageViewer != "" {
			a.closeImageViewer()
			continue
		}
		if a.busy && !a.cancelRead() {
			continue
		}
		a.navigateBack()
	}
}

func (a *App) post(fn func()) {
	if a.closed.Load() {
		return
	}
	select {
	case a.updates <- fn:
	case <-a.ctx.Done():
		return
	}
	a.window.Invalidate()
}

func (a *App) drain() {
	for {
		select {
		case apply := <-a.imageResults:
			apply()
		default:
			goto updates
		}
	}
updates:
	for {
		select {
		case fn := <-a.updates:
			func() {
				defer func() {
					if r := recover(); r != nil {
						a.busy = false
						a.fail(fmt.Errorf("界面更新失败：%v", r))
					}
				}()
				fn()
			}()
		default:
			return
		}
	}
}

func (a *App) ensureStarted() {
	if a.started {
		return
	}
	a.started = true
	a.startAt = time.Now()
	go a.start()
}

func (a *App) start() {
	defer func() {
		if r := recover(); r != nil {
			a.post(func() { a.initErr = fmt.Sprintf("客户端启动失败：%v", r) })
		}
	}()
	services, err := bootstrap.New(a.ctx, bootstrap.Config{BaseURL: os.Getenv("BYR_BASE_URL")})
	if err != nil {
		a.post(func() { a.initErr = err.Error() })
		return
	}
	a.post(func() {
		a.dir = services.DataDir
		a.core = services.App
		a.initErr = ""
		a.ready = true
		if services.App.SessionInfo().Authenticated {
			a.showTopRoot()
		} else {
			a.resetSessionUI()
		}
	})
}

func (a *App) showHomeRoot() {
	a.stack = []Route{{Page: PageHome}}
	a.sectionTab = "favorites"
	a.lastHomeModule = "favorites"
	a.favoriteTab = "boards"
	if a.core != nil {
		a.loadFavorites()
	}
}

func (a *App) showTopRoot() {
	a.stack = []Route{{Page: PageTop, Number: 1}}
	a.topTab = "top"
	if a.core != nil {
		a.loadTop()
	}
}

func (a *App) current() Route {
	if len(a.stack) == 0 {
		a.stack = []Route{{Page: PageLogin}}
	}
	return a.stack[len(a.stack)-1]
}

func (a *App) resetSessionUI() {
	a.ready = true
	a.busy = false
	a.cancel = nil
	a.message = ""
	a.failed = false
	a.confirmation = nil
	a.retryAction = nil
	a.stack = []Route{{Page: PageLogin}}
	a.homeSnapshots = make(map[string]*homeNavigationSnapshot)
	a.lastHomeModule = "favorites"
	a.homeRestorePending = nil
	a.homeRestoreWait = false
	a.sections = nil
	a.section = forum.Section{}
	a.boards = nil
	a.board = forum.Board{}
	a.thread = forum.Thread{}
	a.threadModels = nil
	a.threadLoadedRoute = Route{}
	a.threadLoadedRequest = Route{}
	a.threadRefreshPending = false
	a.threadRequestPage = 0
	a.threadRetryPage = 0
	a.threadRetryRefresh = false
	a.threadAnchors = make(map[listKey]threadAnchor)
	a.threadViewports = make(map[listKey]threadViewportKey)
	a.articles = nil
	a.favorite = forum.Favorite{}
	a.favoriteBoards = nil
	a.collect = forum.Collection{}
	a.pagination = forum.Pagination{}
	a.user = forum.User{}
	a.savedAccounts = nil
	a.history = nil
	a.favoriteTab = "boards"
	a.compose = composeState{}
	a.mailEditor = mailEditor{}
	a.mailbox = forum.Mailbox{}
	a.mail = forum.Mail{}
	a.refers = forum.Refers{}
	a.contacts = nil
	a.chat = nil
	a.blacklist = forum.Blacklist{}
	a.vote = forum.Vote{}
	a.bet = forum.Bet{}
	a.blacklistIn.SetText("")
	a.scoreIn.SetText("")
	a.forwardIn.SetText("")
	a.choice = ""
	a.lastClip = ""
	a.clearImageCache()
	a.imageViewer = ""
	a.imageViewerRaw = ""
	a.imageScale = 1
	a.imagePan = image.Point{}
	a.imageGesture.reset()
	a.clicks = map[string]*widget.Clickable{}
	a.actionPulses = map[string]time.Time{}
	a.expandedPosts = map[string]bool{}
	a.expandedMail = map[string]bool{}
	a.pinnedByRoute = map[string]bool{}
	a.pinnedExpanded = false
	a.threadMoreOpen = false
	a.threadMenuList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.cancelThreadExtras()
	a.threadExtras = nil
	a.threadExtrasBusy = false
	a.threadExtrasDone = false
	a.threadVote = nil
	a.threadBet = nil
	a.listStates = make(map[listKey]*widget.List)
	a.homeList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.sectionList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.timelineList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.favoriteList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.selfList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.composeList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.topList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.recommendList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.auxList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.emptyList = widget.List{List: layout.List{Axis: layout.Vertical}}
	a.moduleTabList = newHorizontalModuleTabList()
	a.moduleTabsKey = ""
	a.moduleTabsSelected = ""
	a.messageAfterLoad = ""
	a.searchResults = nil
	a.searchPagination = forum.Pagination{}
	a.searchHasRun = false
	a.searchListQuery = ""
	a.searchIncomplete = false
	a.searchFailedBoards = 0
	a.searchRetryQuery = ""
	a.searchRetryPage = 0
	a.username.SetText("")
	a.password.SetText("")
	a.searchEdit.SetText("")
	a.searchMode = "ai"
	a.sectionTab = "favorites"
}

func (a *App) canBack() bool { return len(a.stack) > 1 }

func (a *App) push(r Route) bool {
	if a.busy && !a.cancelRead() {
		return false
	}
	a.closeImageViewer()
	a.stack = append(a.stack, r)
	if r.Page != PageThread {
		a.threadMoreOpen = false
	}
	a.window.Invalidate()
	return true
}

func (a *App) back() {
	if a.busy && !a.cancelRead() {
		return
	}
	if !a.canBack() {
		return
	}
	a.closeImageViewer()
	if a.current().Page == PageCompose {
		if err := a.saveComposeDraft(); err != nil {
			a.fail(err)
			return
		}
	}
	source := a.readingFromBoard()
	a.stack[len(a.stack)-1] = Route{}
	a.stack = a.stack[:len(a.stack)-1]
	route := a.current()
	a.failed = false
	a.message = ""
	if source != nil {
		// The source list was already loaded. Its route-keyed scroll and
		// pinned state are shared with the left pane, not reset on return.
		a.board = source.board
		a.pinnedExpanded = a.boardPinnedExpanded(route)
		a.window.Invalidate()
		return
	}
	a.clearRouteModel(route)
	a.post(func() {
		if a.current() == route && !a.busy {
			a.restoreRoute(route)
		}
	})
	a.window.Invalidate()
}

func (a *App) setTab(page Page) {
	wasBusy := a.busy
	if a.busy && !a.cancelRead() {
		return
	}
	a.closeImageViewer()
	a.exitArmed = false
	if a.current().Page == PageCompose {
		if err := a.saveComposeDraft(); err != nil {
			a.fail(err)
			return
		}
	}
	if module, rooted := a.homeModuleForStack(); rooted {
		a.saveHomeSnapshot(module, !wasBusy && !a.failed)
	}
	a.homeRestorePending = nil
	a.homeRestoreWait = false
	if page == PageHome {
		target := a.lastHomeModule
		if target == "" {
			target = "favorites"
		}
		if a.restoreHomeSnapshot(target) {
			return
		}
		a.showHomeRoot()
		return
	}
	switch page {
	case PageSearch:
		a.stack = []Route{{Page: PageSearch}}
	case PageTop:
		a.stack = []Route{{Page: PageTop}}
		a.loadTop()
	case PageTimeline:
		a.stack = []Route{{Page: PageTimeline}}
		a.loadTimeline()
	case PageFavorites:
		a.stack = []Route{{Page: PageFavorites}}
		a.favoriteTab = "boards"
		a.loadFavorites()
	case PageMessages:
		a.stack = []Route{{Page: PageMessages, Sub: "contacts", Number: 1}}
		a.loadMessages()
	case PageSelf:
		a.stack = []Route{{Page: PageSelf}}
		a.loadSelf()
	default:
		a.stack = []Route{{Page: page}}
	}
	a.window.Invalidate()
}

func (a *App) run(label string, work func(context.Context) (func(), error)) {
	a.runWith(label, work, false)
}

// runRead marks a page read as interruptible: navigating to another route can
// cancel it instead of waiting for the network.
func (a *App) runRead(label string, work func(context.Context) (func(), error)) {
	a.runWith(label, work, true)
}

func (a *App) runWith(label string, work func(context.Context) (func(), error), read bool) {
	if a.busy {
		return
	}
	a.retryAction = nil
	a.busy = true
	a.reading = read
	a.runSerial++
	serial := a.runSerial
	a.busySince = time.Now()
	a.noticeGeneration++
	a.message = label
	a.failed = false
	a.window.Invalidate()
	// Let an in-flight request stay invisible for a moment. A second frame at
	// the threshold reveals the status bar and page spinner only if it is still
	// loading, avoiding a "loading" flash when switching tabs.
	time.AfterFunc(500*time.Millisecond, func() {
		if !a.closed.Load() {
			a.window.Invalidate()
		}
	})
	workCtx, opCancel := context.WithCancel(a.ctx)
	a.cancel = opCancel
	go func() {
		var done func()
		var err error
		func() {
			defer func() {
				if r := recover(); r != nil {
					err = fmt.Errorf("操作失败：%v", r)
					done = nil
				}
			}()
			done, err = work(workCtx)
		}()
		if errors.Is(err, application.ErrStaleSession) {
			err = context.Canceled
		}
		opCancel()
		a.post(func() {
			// A superseded request must not clear the state of the one that
			// replaced it, nor apply its result to a newer route.
			if serial != a.runSerial {
				return
			}
			a.busy = false
			a.reading = false
			a.cancel = nil
			if err != nil {
				a.compose.loading = false
				a.compose.publishing = false
				if errors.Is(err, context.Canceled) {
					a.messageAfterLoad = ""
					a.failed = false
					if a.message == label {
						a.message = ""
					}
					return
				}
				a.messageAfterLoad = ""
				a.fail(err)
				return
			}
			if a.message == label {
				a.message = ""
			}
			if done != nil {
				done()
			}
			a.finishHomeSnapshotReload()
			if a.messageAfterLoad != "" && !a.failed {
				message := a.messageAfterLoad
				a.messageAfterLoad = ""
				a.notice(message)
			}
		})
	}()
}

// cancelRead supersedes an in-flight page read. The stale callback is dropped
// by the request serial, so it cannot clear the new page's loading state.
func (a *App) cancelRead() bool {
	if !a.reading {
		return false
	}
	if a.cancel != nil {
		a.cancel()
		a.cancel = nil
	}
	a.runSerial++
	a.busy = false
	a.reading = false
	a.busySince = time.Time{}
	a.message = ""
	return true
}

func (a *App) fail(err error) {
	a.failed = true
	a.noticeGeneration++
	a.message = err.Error()
	defer a.window.Invalidate()
	var api *forum.APIError
	if errors.As(err, &api) && api.Message != "" {
		a.message = api.Message
	}
	var decode *forum.DecodeError
	if errors.As(err, &decode) {
		a.message = "论坛返回的数据格式不兼容。请稍后重试。"
	}
	if errors.Is(err, forum.ErrUnauthenticated) {
		a.message = "登录已失效，请重新登录"
		a.stack = []Route{{Page: PageLogin}}
	}
}

func (a *App) notice(message string) {
	a.message = message
	a.failed = false
	a.noticeGeneration++
	generation := a.noticeGeneration
	if a.window != nil {
		a.window.Invalidate()
	}
	a.scheduleNoticeExpiry(message, generation)
}

func (a *App) scheduleNoticeExpiry(message string, generation uint64) {
	time.AfterFunc(2500*time.Millisecond, func() {
		a.post(func() {
			if a.noticeGeneration != generation || a.message != message || a.failed {
				return
			}
			if a.busy {
				a.scheduleNoticeExpiry(message, generation)
				return
			}
			a.message = ""
			a.noticeGeneration++
		})
	})
}

func (a *App) click(key string) *widget.Clickable {
	if a.measuringEmpty {
		return new(widget.Clickable)
	}
	if a.clicks[key] == nil {
		a.clicks[key] = new(widget.Clickable)
	}
	return a.clicks[key]
}

func (a *App) applyTheme() {
	if a.ready && a.core != nil {
		preferences := a.core.Preferences()
		dark := preferences.Theme == 2
		scheme := appearance.Normalize(appearance.Scheme(preferences.ColorScheme))
		schemeID := string(scheme)
		if !a.themed || a.dark != dark || a.colorScheme != schemeID {
			a.themed = true
			a.dark = dark
			a.colorScheme = schemeID
			a.setPalette(scheme, dark)
		}
	}
}

func (a *App) syncPageState() {
	r := a.current()
	key := fmt.Sprintf("%d|%s|%s|%s|%d|%s", r.Page, r.Name, r.ID, r.Sub, r.Number, a.sectionTab)
	if key != a.pageKey {
		a.pageKey = key
		a.closeImageViewer()
		a.threadMoreOpen = false
		// Rebuild list state between pages. Resetting a list from inside its own
		// item callback corrupts layout, so this runs only at frame start.
		a.auxList = widget.List{List: layout.List{Axis: layout.Vertical}}
		a.emptyList = widget.List{List: layout.List{Axis: layout.Vertical}}
		a.moduleTabList = newHorizontalModuleTabList()
		a.moduleTabsKey = ""
		a.moduleTabsSelected = ""
		if a.messageAfterLoad != "刷新成功" {
			a.messageAfterLoad = ""
		}
		if r.Page == PageThread {
			a.resetThreadExpanded(r)
		}
		if r.Page == PageBoard {
			a.pinnedExpanded = a.boardPinnedExpanded(r)
		}
		if r.Page == PageHome {
			a.homeList = widget.List{List: layout.List{Axis: layout.Vertical}}
		}
	}
}

func (a *App) Layout(gtx layout.Context) layout.Dimensions {
	dims, _ := a.layout(gtx)
	return dims
}

func (a *App) layout(gtx layout.Context) (dims layout.Dimensions, bars systemBarColors) {
	defer func() {
		if r := recover(); r != nil {
			// Draw the recovery screen on a clean frame: the ops of the
			// panicking frame can be partially clipped or unbalanced.
			a.renderPanic = fmt.Sprintf("%v", r)
			a.window.Invalidate()
			dims, bars = layout.Dimensions{}, systemBarColors{}
		}
	}()
	a.drain()
	a.beginImageLayoutFrame()
	defer a.commitImageFrame(gtx)
	a.ensureStarted()
	a.applyTheme()
	if a.core != nil {
		if scale := a.core.Preferences().FontScale; scale > 0 && scale != 1 {
			gtx.Metric.PxPerSp *= scale
		}
	}
	if !a.ready && a.initErr == "" && !a.startAt.IsZero() && time.Since(a.startAt) > 12*time.Second {
		a.initErr = "客户端启动超时。请检查存储权限和网络后重试。"
	}
	if len(a.stack) > 0 {
		a.syncPageState()
		a.applyHomeSnapshotAfterLayout()
	}
	bars = a.backgroundBars()
	if a.renderPanic != "" {
		return a.recoveryPage(gtx), bars
	}
	a.handleSystemBack(gtx)
	// The window supplies exact constraints; children must not inherit the
	// window minimum as their own minimum, or inner widgets stretch to the
	// whole screen.
	gtx.Constraints.Min = image.Point{}
	paint.Fill(gtx.Ops, a.theme.Bg)
	if a.initErr != "" {
		return a.errorPage(gtx), bars
	}
	if !a.ready {
		return a.loadingPage(gtx, "正在启动客户端…"), bars
	}
	if a.imageViewer != "" {
		return a.imageViewerLayout(gtx), systemBarColors{status: imageViewerBackdrop, navigation: imageViewerBackdrop}
	}
	if len(a.stack) == 0 {
		a.stack = []Route{{Page: PageLogin}}
	}
	bars.status = a.palette.Surface
	wide := gtx.Constraints.Max.X >= gtx.Dp(600)
	column := func(gtx layout.Context) layout.Dimensions {
		source := a.readingFromBoard()
		left, right := readingPaneWidths(gtx)
		split := source != nil && left > 0
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(a.topBar),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if split || a.message == "" || a.busy && !a.showLoading() {
					return layout.Dimensions{}
				}
				return a.statusBar(gtx)
			}),
			layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
				if split {
					return a.readingSplit(gtx, source, left, right)
				}
				return layoutPageBody(gtx, a.current().Page, func(gtx layout.Context) layout.Dimensions {
					return a.sectionSwipeLayout(gtx, a.page)
				})
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if wide || !a.showsBottomNav(a.current()) {
					return layout.Dimensions{}
				}
				dims := a.bottomNav(gtx)
				if dims.Size.Y > 0 {
					bars.navigation = a.palette.Surface
				}
				return dims
			}),
		)
	}
	var bodyDims layout.Dimensions
	if wide {
		bodyDims = layout.Flex{Axis: layout.Horizontal}.Layout(gtx,
			layout.Rigid(a.navigationRail),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				size := image.Pt(gtx.Dp(1), gtx.Constraints.Max.Y)
				paint.FillShape(gtx.Ops, a.palette.Border, clip.Rect(image.Rectangle{Max: size}).Op())
				return layout.Dimensions{Size: size}
			}),
			layout.Flexed(1, column),
		)
	} else {
		bodyDims = column(gtx)
	}
	if a.confirmation != nil {
		a.confirmationOverlay(gtx)
	}
	// A page push during this frame must arm the back filter before the frame
	// ends; otherwise a swipe during the first loading moment reaches Android
	// with no handler and finishes the activity.
	a.handleSystemBack(gtx)
	return bodyDims, bars
}

// layoutPageBody sizes the content column before applying page-specific limits.
// On wider windows the caller has already reserved space for the navigation rail.
func layoutPageBody(gtx layout.Context, page Page, content layout.Widget) layout.Dimensions {
	width := float32(gtx.Constraints.Max.X)
	if gtx.Metric.PxPerDp > 0 {
		width /= gtx.Metric.PxPerDp
	}
	margin := unit.Dp(16)
	switch {
	case width < 360:
		margin = 12
	case width >= 600:
		margin = widePageMargin
	}
	return layout.Inset{Top: 4, Bottom: 4, Left: margin, Right: margin}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		limit := unit.Dp(0)
		switch page {
		case PageThread, PageMail, PageChat:
			limit = 680
		case PageLogin, PageCompose, PageMailCompose, PageSettings:
			limit = 640
		}
		cs := gtx.Constraints
		if width := gtx.Dp(limit); limit > 0 && cs.Max.X > width {
			defer op.Offset(image.Pt((cs.Max.X-width)/2, 0)).Push(gtx.Ops).Pop()
			gtx.Constraints.Max.X = width
			gtx.Constraints.Min.X = min(cs.Min.X, width)
		}
		dims := content(gtx)
		// Keep the bottom bar at the viewport edge even for short pages.
		dims.Size = cs.Constrain(dims.Size)
		return dims
	})
}

func (a *App) showsBottomNav(route Route) bool {
	switch route.Page {
	case PageLogin, PageCompose, PageThread:
		return false
	case PageSection:
		return route.Sub != "pick"
	case PageAccounts:
		return a.core != nil && a.core.SessionInfo().Authenticated
	default:
		return true
	}
}

// showLoading hides spinners and transient status text for the first 500ms of
// a request so quick page switches do not flash a loading state.
func (a *App) showLoading() bool {
	if !a.busy {
		return false
	}
	return a.busySince.IsZero() || time.Since(a.busySince) >= 500*time.Millisecond
}

func (a *App) pendingPage(gtx layout.Context, text string) layout.Dimensions {
	if a.showLoading() {
		return a.loadingPage(gtx, text)
	}
	return a.skeleton(gtx)
}

func (a *App) emptyOrPending(gtx layout.Context, text string) layout.Dimensions {
	if a.failed && !a.busy {
		return a.requestErrorPage(gtx)
	}
	if a.busy {
		if a.showLoading() {
			return a.loadingPage(gtx, "正在加载…")
		}
		return a.skeleton(gtx)
	}
	return a.empty(gtx, text)
}

func (a *App) requestErrorPage(gtx layout.Context) layout.Dimensions {
	return a.centeredContent(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Inset{Left: unit.Dp(24), Right: unit.Dp(24)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					gtx.Constraints.Min.X = gtx.Constraints.Max.X
					l := material.H6(a.theme, "内容加载失败")
					l.Alignment = text.Middle
					l.Color = a.palette.Danger
					return l.Layout(gtx)
				}),
				layout.Rigid(layout.Spacer{Height: unit.Dp(8)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					gtx.Constraints.Min.X = gtx.Constraints.Max.X
					l := material.Body2(a.theme, a.message)
					l.Alignment = text.Middle
					l.Color = a.palette.TextMuted
					l.MaxLines = 4
					return l.Layout(gtx)
				}),
				layout.Rigid(layout.Spacer{Height: unit.Dp(16)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					btn := a.click("retry-page")
					clicked := btn.Clicked(gtx)
					gtx.Constraints.Min = gtx.Constraints.Constrain(image.Pt(gtx.Dp(72), gtx.Dp(48)))
					dims := a.compactButton(gtx, btn, "重试")
					if clicked {
						a.failed = false
						a.reloadCurrent()
					}
					return dims
				}),
			)
		})
	})
}

// reloadCurrent retries the current route with its existing parameters,
// including the thread page, instead of forcing page one.
func (a *App) reloadCurrent() {
	if a.core == nil {
		return
	}
	switch a.current().Page {
	case PageHome:
		if a.sectionTab == "favorites" {
			a.messageAfterLoad = "刷新成功"
		}
		a.loadHomeModule()
	case PageSection:
		a.loadSectionPage()
	case PageTop:
		a.loadTop()
	case PageBoard:
		a.loadBoard()
	case PageThread:
		if a.threadRetryPage > 0 {
			a.threadRefreshPending = a.threadRetryRefresh
			a.loadThreadPage(a.threadRetryPage)
		} else {
			a.loadThread()
		}
	case PageTimeline:
		a.loadTimeline()
	case PageFavorites:
		a.loadFavorites()
	case PageSearch:
		if a.searchRetryPage > 0 && a.searchRetryQuery != "" {
			a.loadSearchPageFor(a.searchRetryQuery, a.searchRetryPage)
		} else {
			a.loadSearch()
		}
	case PageSelf:
		a.loadSelf()
	case PageMessages:
		a.loadMessages()
	case PageChat:
		a.loadChat()
	case PageMail:
		a.loadMail()
	case PageUser:
		a.loadUser(a.current().Name)
	case PageBlacklist:
		a.loadBlacklist()
	case PageAccounts:
		a.loadAccounts()
	case PageVote:
		a.loadVote()
	case PageBet:
		a.loadBet()
	default:
		a.refreshCurrent()
	}
}

func (a *App) skeleton(gtx layout.Context) layout.Dimensions {
	row := func(gtx layout.Context) layout.Dimensions {
		w := gtx.Constraints.Max.X
		h := gtx.Dp(unit.Dp(72))
		size := image.Pt(w, h)
		paint.FillShape(gtx.Ops, a.palette.Surface,
			clip.RRect{Rect: image.Rectangle{Max: size}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
		bar := func(top int, fraction float64) {
			width := int(float64(w-32) * fraction)
			if width < 24 {
				width = 24
			}
			off := op.Offset(image.Pt(16, top)).Push(gtx.Ops)
			paint.FillShape(gtx.Ops, a.palette.Border,
				clip.RRect{Rect: image.Rectangle{Max: image.Pt(width, 12)}, NE: 6, NW: 6, SE: 6, SW: 6}.Op(gtx.Ops))
			off.Pop()
		}
		bar(h/2-16, 0.45)
		bar(h/2+8, 0.7)
		return layout.Dimensions{Size: size}
	}
	return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Bottom: unit.Dp(8)}.Layout(gtx, row)
		}),
		layout.Rigid(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Bottom: unit.Dp(8)}.Layout(gtx, row)
		}),
		layout.Rigid(row),
	)
}

func (a *App) loadingPage(gtx layout.Context, text string) layout.Dimensions {
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				loader := material.Loader(a.theme)
				loader.Color = a.palette.AccentInk
				return loader.Layout(gtx)
			}),
			layout.Rigid(layout.Spacer{Height: unit.Dp(12)}.Layout),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				l := material.Body2(a.theme, text)
				l.Color = color.NRGBA{R: 0x6C, G: 0x7C, B: 0x93, A: 0xFF}
				return l.Layout(gtx)
			}),
		)
	})
}

func (a *App) errorPage(gtx layout.Context) layout.Dimensions {
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Inset{Left: unit.Dp(24), Right: unit.Dp(24)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					l := material.H6(a.theme, "客户端启动失败")
					return l.Layout(gtx)
				}),
				layout.Rigid(layout.Spacer{Height: unit.Dp(8)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					l := material.Body2(a.theme, a.initErr)
					return l.Layout(gtx)
				}),
				layout.Rigid(layout.Spacer{Height: unit.Dp(16)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					btn := a.click("retry-init")
					clicked := btn.Clicked(gtx)
					dims := a.compactButton(gtx, btn, "重试")
					if clicked {
						a.started = false
						a.initErr = ""
						a.ensureStarted()
					}
					return dims
				}),
			)
		})
	})
}

func (a *App) recoveryPage(gtx layout.Context) layout.Dimensions {
	paint.Fill(gtx.Ops, a.theme.Bg)
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Inset{Left: unit.Dp(24), Right: unit.Dp(24)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					return material.H6(a.theme, "界面遇到问题").Layout(gtx)
				}),
				layout.Rigid(layout.Spacer{Height: unit.Dp(8)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					l := material.Body2(a.theme, a.renderPanic)
					l.Color = a.palette.TextMuted
					l.MaxLines = 4
					return l.Layout(gtx)
				}),
				layout.Rigid(layout.Spacer{Height: unit.Dp(16)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					gtx.Constraints.Min.X = gtx.Dp(unit.Dp(220))
					dims, clicked := a.primaryButton(gtx, "recover-login", "返回登录页")
					if clicked {
						a.renderPanic = ""
						a.post(func() { a.resetSessionUI() })
					}
					return dims
				}),
			)
		})
	})
}

func (a *App) topBar(gtx layout.Context) layout.Dimensions {
	return layout.Stack{Alignment: layout.Center}.Layout(gtx,
		layout.Expanded(func(gtx layout.Context) layout.Dimensions {
			height := max(gtx.Dp(56), gtx.Constraints.Min.Y)
			size := gtx.Constraints.Constrain(image.Pt(gtx.Constraints.Max.X, height))
			paint.FillShape(gtx.Ops, a.palette.Surface, clip.Rect(image.Rectangle{Max: size}).Op())
			paint.FillShape(gtx.Ops, a.palette.Border, clip.Rect(image.Rect(0, size.Y-1, size.X, size.Y)).Op())
			return layout.Dimensions{Size: size}
		}),
		layout.Stacked(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Top: unit.Dp(4), Bottom: unit.Dp(4), Left: unit.Dp(4), Right: unit.Dp(4)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						if !a.canBack() {
							return layout.Dimensions{}
						}
						dims, clicked := a.iconButton(gtx, "back", "back")
						if clicked {
							a.back()
						}
						return dims
					}),
					layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
						return layout.Inset{Left: unit.Dp(4), Right: unit.Dp(4)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
							l := material.Label(a.theme, unit.Sp(20), a.title())
							l.Font.Weight = font.SemiBold
							l.LineHeight = unit.Sp(28)
							l.MaxLines = 1
							l.Truncator = "…"
							return l.Layout(gtx)
						})
					}),
					layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						page := a.current().Page
						if page == PageThread {
							return a.threadTopActions(gtx)
						}
						if page == PageMessages && (a.current().Sub == "reply" || a.current().Sub == "at" || a.current().Sub == "refers") {
							dims, clicked := a.iconButton(gtx, "refer-read-all-top", "check")
							if clicked {
								a.readAllRefers()
							}
							return dims
						}
						if page == PageLogin || page == PageCompose && a.compose.editID == "" {
							return layout.Dimensions{}
						}
						return layout.Flex{Alignment: layout.Middle}.Layout(gtx,
							layout.Rigid(func(gtx layout.Context) layout.Dimensions {
								if page != PageBoard || a.board.Name == "" {
									return layout.Dimensions{}
								}
								return a.boardFavoriteAction(gtx)
							}),
							layout.Rigid(func(gtx layout.Context) layout.Dimensions {
								dims, clicked := a.iconButton(gtx, "top-refresh", "refresh")
								if clicked {
									a.refreshCurrent()
								}
								return dims
							}),
						)
					}),
				)
			})
		}),
	)
}

func (a *App) subtitle() string {
	switch a.current().Page {
	case PageLogin:
		return "北邮人论坛"
	case PageHome:
		if a.sectionTab == "favorites" {
			return "收藏版面"
		}
		return "全部分区"
	case PageSection:
		if a.current().Sub == "pick" {
			return "选择发帖版面"
		}
		return "子分区与版面"
	case PageTop:
		if a.current().Name == "recommend" {
			return "版面推荐"
		}
		return "全站热门讨论"
	case PageBoard:
		return a.current().Name + " · 版面"
	case PageThread:
		return "主题阅读"
	case PageTimeline:
		return "全部帖子 · 按时间"
	case PageFavorites:
		return "我的收藏"
	case PageSearch:
		return "AI 搜索 · 全站搜索"
	case PageMessages:
		switch a.current().Sub {
		case "reply", "refers":
			return "回复提醒"
		case "at":
			return "@ 提醒"
		case "mail":
			switch a.current().Name {
			case "inbox":
				return "收件箱"
			case "outbox":
				return "发件箱"
			default:
				return "私信"
			}
		}
		return "消息"
	case PageChat:
		return "与 " + a.current().Name + " 的私信"
	case PageMailbox:
		return "站内信"
	case PageMail:
		if a.mail.Title != "" {
			return a.mail.Title
		}
		return "站内信"
	case PageMailCompose:
		return "写站内信"
	case PageRefers:
		return "回复与 @ 提醒"
	case PageUser:
		if name := a.user.DisplayName(); name != "" {
			return name
		}
		return a.current().Name
	case PageHistory:
		return "阅读历史"
	case PageBlacklist:
		return "黑名单"
	case PageSettings:
		return "设置"
	case PageAccounts:
		return "账号管理"
	case PageVote:
		return "投票"
	case PageBet:
		return "竞猜"
	case PageSelf:
		return "个人中心"
	case PageCompose:
		return "写点什么"
	}
	return ""
}

func (a *App) refreshCurrent() {
	if a.busy || len(a.stack) == 0 {
		return
	}
	route := a.current()
	if route.Page == PageSearch && (a.searchMode != "all" || a.searchListQuery == "") {
		// Refresh stays visible on the search toolbar, but only a submitted
		// full-site query can be reloaded. AI search is unconfigured, and a
		// person lookup would push the profile page again.
		return
	}
	if route.Page == PageThread {
		// Keep the displayed thread, page and scroll position until the page 1
		// refresh commits. A failure can then leave the old reading position
		// intact, and a retry still asks for page 1.
		a.threadRefreshPending = true
		a.messageAfterLoad = ""
		a.loadThreadPage(1)
		return
	}
	// Favorites boards have no page number and are replaced only after the
	// refresh succeeds. Keep the loaded list visible while waiting or failed.
	preserveFavorites := route.Page == PageHome && a.sectionTab == "favorites"
	if !preserveFavorites {
		route.Number = 1
		a.stack[len(a.stack)-1].Number = 1
		a.clearRouteModel(route)
		a.resetRoutePosition(route)
	}
	if route.Page == PageSearch {
		a.searchResults = nil
		a.searchPagination = forum.Pagination{}
		a.searchHasRun = true
		a.searchIncomplete = false
		a.searchFailedBoards = 0
		a.searchRetryQuery = ""
		a.searchRetryPage = 0
	}
	a.messageAfterLoad = "刷新成功"
	if route.Page == PageSearch && (a.searchMode != "all" && a.searchMode != "user" || strings.TrimSpace(a.searchEdit.Text()) == "") {
		a.messageAfterLoad = ""
	}
	switch route.Page {
	case PageHome:
		a.loadHomeModule()
	case PageSection:
		a.loadSectionPage()
	case PageTop:
		a.loadTop()
	case PageBoard:
		a.loadBoard()
	case PageThread:
		if a.threadRetryPage > 0 {
			a.threadRefreshPending = a.threadRetryRefresh
			a.loadThreadPage(a.threadRetryPage)
		} else {
			a.loadThread()
		}
	case PageTimeline:
		a.loadTimeline()
	case PageFavorites:
		a.loadFavorites()
	case PageSearch:
		a.loadSearch()
	case PageSelf:
		a.loadSelf()
	case PageMessages:
		a.loadMessages()
	case PageChat:
		a.loadChat()
	case PageMail:
		a.loadMail()
	case PageUser:
		a.loadUser(a.current().Name)
	case PageBlacklist:
		a.loadBlacklist()
	case PageAccounts:
		a.loadAccounts()
	case PageVote:
		a.loadVote()
	case PageBet:
		a.loadBet()
	case PageCompose:
		a.loadCompose()
	default:
		a.messageAfterLoad = ""
	}
}

func (a *App) statusBar(gtx layout.Context) layout.Dimensions {
	bg := a.palette.Selection
	fg := a.palette.AccentInk
	if a.failed {
		bg = a.palette.DangerSoft
		fg = a.palette.Danger
	}
	return layout.Stack{}.Layout(gtx,
		layout.Expanded(func(gtx layout.Context) layout.Dimensions {
			size := image.Pt(gtx.Constraints.Max.X, gtx.Dp(unit.Dp(34)))
			paint.FillShape(gtx.Ops, bg, clip.Rect(image.Rectangle{Max: size}).Op())
			return layout.Dimensions{Size: size}
		}),
		layout.Stacked(func(gtx layout.Context) layout.Dimensions {
			return layout.Inset{Top: unit.Dp(8), Bottom: unit.Dp(8), Left: unit.Dp(16), Right: unit.Dp(16)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				row := layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}
				var children []layout.FlexChild
				if a.busy {
					children = append(children, layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						loader := material.Loader(a.theme)
						loader.Color = fg
						return loader.Layout(gtx)
					}))
					children = append(children, layout.Rigid(layout.Spacer{Width: unit.Dp(8)}.Layout))
				}
				children = append(children, layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
					l := material.Caption(a.theme, a.message)
					l.Color = fg
					l.MaxLines = 2
					return l.Layout(gtx)
				}))
				if a.mediaBusy() {
					children = append(children, layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						btn := a.click("cancel-media")
						if btn.Clicked(gtx) && a.cancel != nil {
							a.cancel()
						}
						return a.mediaButton(gtx, btn, "取消")
					}))
				}
				if !a.busy {
					if a.failed {
						children = append(children, layout.Rigid(func(gtx layout.Context) layout.Dimensions {
							btn := a.click("retry-status")
							clicked := btn.Clicked(gtx)
							dims := material.Clickable(gtx, btn, func(gtx layout.Context) layout.Dimensions {
								l := material.Caption(a.theme, "重试")
								l.Color = fg
								return layout.Inset{Left: unit.Dp(8), Right: unit.Dp(8), Top: unit.Dp(6), Bottom: unit.Dp(6)}.Layout(gtx, l.Layout)
							})
							if clicked {
								a.failed = false
								a.message = ""
								if a.retryAction != nil {
									a.retryAction()
								} else {
									a.reloadCurrent()
								}
							}
							return dims
						}))
					}
					children = append(children, layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						btn := a.click("dismiss-status")
						clicked := btn.Clicked(gtx)
						dims := material.Clickable(gtx, btn, func(gtx layout.Context) layout.Dimensions {
							l := material.Caption(a.theme, "关闭")
							l.Color = fg
							return layout.Inset{Left: unit.Dp(8)}.Layout(gtx, l.Layout)
						})
						if clicked {
							a.message = ""
							a.failed = false
							a.retryAction = nil
							a.window.Invalidate()
						}
						return dims
					}))
				}
				return row.Layout(gtx, children...)
			})
		}),
	)
}

type mobileNavItem struct {
	page    Page
	key     string
	icon    string
	label   string
	compose bool
}

var mobileNavItems = []mobileNavItem{
	{page: PageHome, key: "nav-home", icon: "hash", label: "分区"},
	{page: PageSearch, key: "nav-search", icon: "search", label: "搜索"},
	{page: PageCompose, key: "nav-compose", icon: "plus", label: "发帖", compose: true},
	{page: PageMessages, key: "nav-messages", icon: "mail", label: "消息"},
	{page: PageSelf, key: "nav-self", icon: "self", label: "我的"},
}

func (a *App) navigationRail(gtx layout.Context) layout.Dimensions {
	width := gtx.Dp(unit.Dp(72))
	if gtx.Constraints.Max.X >= gtx.Dp(840) {
		width = gtx.Dp(80)
	}
	gtx.Constraints = layout.Exact(image.Pt(width, gtx.Constraints.Max.Y))
	paint.FillShape(gtx.Ops, a.palette.Surface, clip.Rect(image.Rectangle{Max: image.Pt(width, gtx.Constraints.Max.Y)}).Op())
	return layout.Inset{Top: unit.Dp(8), Bottom: unit.Dp(8), Left: unit.Dp(4), Right: unit.Dp(4)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					l := material.Label(a.theme, unit.Sp(13), "BYR")
					l.Font.Weight = font.SemiBold
					l.Color = a.palette.AccentInk
					return l.Layout(gtx)
				})
			}),
			layout.Rigid(layout.Spacer{Height: unit.Dp(8)}.Layout),
			layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
				children := make([]layout.FlexChild, 0, len(mobileNavItems))
				for _, tab := range mobileNavItems {
					tab := tab
					children = append(children, layout.Rigid(func(gtx layout.Context) layout.Dimensions {
						btn := a.click(tab.key)
						clicked := btn.Clicked(gtx)
						active := a.navPage(a.current().Page) == tab.page
						dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
							semantic.Button.Add(gtx.Ops)
							semantic.LabelOp(tab.label).Add(gtx.Ops)
							semantic.SelectedOp(active).Add(gtx.Ops)
							m := op.Record(gtx.Ops)
							inner := layout.Inset{Top: unit.Dp(10), Bottom: unit.Dp(10), Left: unit.Dp(4), Right: unit.Dp(4)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
								fg := a.palette.TextMuted
								if active {
									fg = a.palette.AccentInk
								}
								return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
											return a.drawIcon(gtx, tab.icon, 24, fg)
										})
									}),
									layout.Rigid(layout.Spacer{Height: unit.Dp(4)}.Layout),
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										l := material.Label(a.theme, unit.Sp(10), tab.label)
										l.Color = fg
										return layout.Center.Layout(gtx, l.Layout)
									}),
								)
							})
							call := m.Stop()
							if active {
								paint.FillShape(gtx.Ops, a.palette.Selection, clip.RRect{Rect: image.Rectangle{Max: inner.Size}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
							}
							call.Add(gtx.Ops)
							return inner
						})
						if clicked {
							if tab.compose {
								a.openCompose("", "", "new")
							} else {
								a.setTab(tab.page)
							}
						}
						return dims
					}))
				}
				return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx, children...)
			}),
		)
	})
}

func (a *App) bottomNav(gtx layout.Context) layout.Dimensions {
	tabs := mobileNavItems
	return layout.Stack{Alignment: layout.Center}.Layout(gtx,
		layout.Expanded(func(gtx layout.Context) layout.Dimensions {
			// Large text can make the navigation taller than its usual 72dp.
			height := max(gtx.Dp(72), gtx.Constraints.Min.Y)
			size := gtx.Constraints.Constrain(image.Pt(gtx.Constraints.Max.X, height))
			paint.FillShape(gtx.Ops, a.palette.Surface, clip.Rect(image.Rectangle{Max: size}).Op())
			paint.FillShape(gtx.Ops, a.palette.Border, clip.Rect(image.Rect(0, 0, size.X, 1)).Op())
			return layout.Dimensions{Size: size}
		}),
		layout.Stacked(func(gtx layout.Context) layout.Dimensions {
			children := make([]layout.FlexChild, 0, len(tabs))
			for _, tab := range tabs {
				tab := tab
				children = append(children, layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
					btn := a.click(tab.key)
					clicked := btn.Clicked(gtx)
					dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
						active := a.navPage(a.current().Page) == tab.page
						semantic.Button.Add(gtx.Ops)
						semantic.LabelOp(tab.label).Add(gtx.Ops)
						semantic.SelectedOp(active).Add(gtx.Ops)
						if tab.compose {
							return layout.Inset{Top: unit.Dp(5), Bottom: unit.Dp(5)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
								return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										return a.composeNavCircle(gtx, btn)
									}),
									layout.Rigid(layout.Spacer{Height: unit.Dp(2)}.Layout),
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
											l := material.Label(a.theme, unit.Sp(10), tab.label)
											l.Color = a.palette.AccentInk
											l.Font.Weight = 600
											return l.Layout(gtx)
										})
									}),
								)
							})
						}
						return layout.Inset{Top: unit.Dp(8), Bottom: unit.Dp(6), Left: unit.Dp(3), Right: unit.Dp(3)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
							m := op.Record(gtx.Ops)
							inner := layout.Inset{Top: unit.Dp(6), Bottom: unit.Dp(6), Left: unit.Dp(8), Right: unit.Dp(8)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
								fg := a.palette.TextMuted
								if active {
									fg = a.palette.AccentInk
								}
								return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx,
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
											return a.drawIcon(gtx, tab.icon, 21, fg)
										})
									}),
									layout.Rigid(layout.Spacer{Height: unit.Dp(3)}.Layout),
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
											l := material.Label(a.theme, unit.Sp(10), tab.label)
											l.Color = fg
											return l.Layout(gtx)
										})
									}),
								)
							})
							call := m.Stop()
							if active {
								paint.FillShape(gtx.Ops, a.palette.Selection, clip.RRect{Rect: image.Rectangle{Max: inner.Size}, NE: 14, NW: 14, SE: 14, SW: 14}.Op(gtx.Ops))
							}
							call.Add(gtx.Ops)
							return inner
						})
					})
					if clicked {
						if tab.compose {
							a.openCompose("", "", "new")
						} else {
							a.setTab(tab.page)
						}
					}
					return dims
				}))
			}
			return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx, children...)
		}),
	)
}

func (a *App) composeNavCircle(gtx layout.Context, btn *widget.Clickable) layout.Dimensions {
	px := gtx.Dp(42)
	size := image.Pt(px, px)
	gtx.Constraints = layout.Exact(size)
	bg, fg := a.filledButtonColors(btn, gtx.Enabled())
	a.paintFilledButton(gtx, size, px/2, bg)
	a.paintButtonFocus(gtx, btn, size, px/2)
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return a.drawIcon(gtx, "plus", 22, fg)
	})
}

func (a *App) navPage(page Page) Page {
	switch page {
	case PageSection, PageTop, PageBoard, PageThread, PageTimeline, PageCompose, PageVote, PageBet:
		return PageHome
	case PageChat, PageMail, PageMailbox, PageMailCompose, PageRefers:
		return PageMessages
	case PageUser, PageHistory, PageBlacklist, PageSettings, PageAccounts, PageFavorites:
		return PageSelf
	case PageSearch:
		return PageSearch
	}
	return page
}

func (a *App) title() string {
	switch a.current().Page {
	case PageLogin:
		return "登录 · " + a.version
	case PageHome:
		return "分区"
	case PageSection:
		if a.section.Description != "" {
			return a.section.Description
		}
		if a.current().Name == "" {
			return "全部分区"
		}
		return a.current().Name
	case PageTop:
		if a.current().Name == "recommend" {
			return "版面推荐"
		}
		return "今日十大"
	case PageBoard:
		if a.board.Description != "" {
			return a.board.Description
		}
		return a.current().Name
	case PageThread:
		return "帖子"
	case PageTimeline:
		return "时间线"
	case PageFavorites:
		return "收藏"
	case PageSearch:
		return "搜索"
	case PageMessages:
		return "消息"
	case PageChat:
		return a.current().Name
	case PageMailbox, PageMail, PageMailCompose, PageRefers:
		return "站内信"
	case PageUser:
		if name := a.user.DisplayName(); name != "" {
			return name
		}
		return a.current().Name
	case PageHistory:
		return "阅读历史"
	case PageBlacklist:
		return "黑名单"
	case PageSettings:
		return "设置"
	case PageAccounts:
		return "账号管理"
	case PageVote:
		return "投票"
	case PageBet:
		return "竞猜"
	case PageSelf:
		return "我"
	case PageCompose:
		return "发帖"
	}
	return "BYR"
}

func (a *App) page(gtx layout.Context) layout.Dimensions {
	switch a.current().Page {
	case PageLogin:
		return a.loginPage(gtx)
	case PageHome:
		return a.homePage(gtx)
	case PageSection:
		return a.sectionPage(gtx)
	case PageTop:
		return a.topPage(gtx)
	case PageBoard:
		return a.boardPage(gtx)
	case PageThread:
		return a.threadPage(gtx)
	case PageTimeline:
		return a.timelinePage(gtx)
	case PageFavorites:
		return a.favoritesPage(gtx)
	case PageSearch:
		return a.searchPage(gtx)
	case PageMessages:
		return a.messagesPage(gtx)
	case PageChat:
		return a.chatPage(gtx)
	case PageMailbox:
		return a.messagesPage(gtx)
	case PageMail:
		return a.mailPage(gtx)
	case PageMailCompose:
		return a.mailComposePage(gtx)
	case PageRefers:
		return a.messagesPage(gtx)
	case PageUser:
		return a.userPage(gtx)
	case PageHistory:
		return a.historyPage(gtx)
	case PageBlacklist:
		return a.blacklistPage(gtx)
	case PageSettings:
		return a.settingsPage(gtx)
	case PageAccounts:
		return a.accountsPage(gtx)
	case PageVote:
		return a.votePage(gtx)
	case PageBet:
		return a.betPage(gtx)
	case PageSelf:
		return a.selfPage(gtx)
	case PageCompose:
		return a.composePage(gtx)
	}
	return layout.Dimensions{}
}

// card paints a rounded surface behind content and returns its dimensions.
func (a *App) card(gtx layout.Context, content layout.Widget) layout.Dimensions {
	return a.cardWithTrailingInset(gtx, 0, false, content)
}

func (a *App) cardWithTrailingInset(gtx layout.Context, trailing unit.Dp, selected bool, content layout.Widget) layout.Dimensions {
	bg := a.palette.Surface
	if selected {
		bg = a.palette.Selection
	}
	return cardSurfaceColor(gtx, bg, func(gtx layout.Context) layout.Dimensions {
		return layout.Inset{Right: trailing}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.UniformInset(14).Layout(gtx, content)
		})
	})
}

func (a *App) cardSurface(gtx layout.Context, content layout.Widget) layout.Dimensions {
	return cardSurfaceColor(gtx, a.palette.Surface, content)
}

func cardSurfaceColor(gtx layout.Context, bg color.NRGBA, content layout.Widget) layout.Dimensions {
	gtx.Constraints.Min.X = gtx.Constraints.Max.X
	m := op.Record(gtx.Ops)
	inner := content(gtx)
	call := m.Stop()
	paint.FillShape(gtx.Ops, bg,
		clip.RRect{Rect: image.Rectangle{Max: inner.Size}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
	call.Add(gtx.Ops)
	return inner
}

// inputBox draws a bordered, rounded field around an editor so the input area
// is visible and easy to tap on a phone.
func (a *App) inputBox(gtx layout.Context, editor *widget.Editor, hint string) layout.Dimensions {
	gtx.Constraints.Min.X = gtx.Constraints.Max.X
	m := op.Record(gtx.Ops)
	inner := layout.Inset{Top: unit.Dp(12), Bottom: unit.Dp(12), Left: unit.Dp(14), Right: unit.Dp(14)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		gtx.Constraints.Min.X = gtx.Constraints.Max.X
		field := material.Editor(a.theme, editor, hint)
		field.HintColor, field.SelectionColor = a.hintColor(), a.palette.Selection
		return field.Layout(gtx)
	})
	call := m.Stop()
	size := inner.Size
	if min := gtx.Dp(unit.Dp(48)); size.Y < min {
		size.Y = min
	}
	borderColor := a.palette.InputBorder
	if gtx.Focused(editor) {
		borderColor = a.palette.AccentInk
	}
	paint.FillShape(gtx.Ops, borderColor, clip.RRect{Rect: image.Rectangle{Max: size}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
	paint.FillShape(gtx.Ops, a.palette.Surface,
		clip.RRect{Rect: image.Rect(1, 1, size.X-1, size.Y-1), NE: 11, NW: 11, SE: 11, SW: 11}.Op(gtx.Ops))
	call.Add(gtx.Ops)
	return layout.Dimensions{Size: size}
}

// primaryButton is a full-width button whose painted area is exactly its tap
// area, so it never renders in one place and accepts touches in another.
func (a *App) primaryButton(gtx layout.Context, key, label string) (layout.Dimensions, bool) {
	return a.primaryButtonState(gtx, key, label, true)
}

func centeredTextOffset(container, text image.Point) image.Point {
	return image.Pt((container.X-text.X)/2, (container.Y-text.Y)/2)
}

func (a *App) measureButtonLabel(gtx layout.Context, label string, fg color.NRGBA, size image.Point) (layout.Dimensions, op.CallOp) {
	macro := op.Record(gtx.Ops)
	labelGtx := gtx
	labelGtx.Constraints.Min = image.Point{}
	labelGtx.Constraints.Max = size
	textLabel := material.Label(a.theme, unit.Sp(15), label)
	textLabel.Color = fg
	textLabel.Alignment = text.Middle
	dims := textLabel.Layout(labelGtx)
	return dims, macro.Stop()
}

func (a *App) primaryButtonState(gtx layout.Context, key, label string, enabled bool) (layout.Dimensions, bool) {
	if !enabled {
		gtx = gtx.Disabled()
	}
	btn := a.click(key)
	clicked := btn.Clicked(gtx) && gtx.Enabled()
	size := image.Pt(gtx.Constraints.Max.X, gtx.Dp(48))
	radius := gtx.Dp(12)
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		semantic.Button.Add(gtx.Ops)
		bg, fg := a.filledButtonColors(btn, gtx.Enabled())
		a.paintFilledButton(gtx, size, radius, bg)
		labelDims, labelCall := a.measureButtonLabel(gtx, label, fg, size)
		offset := op.Offset(centeredTextOffset(size, labelDims.Size)).Push(gtx.Ops)
		labelCall.Add(gtx.Ops)
		offset.Pop()
		return layout.Dimensions{Size: size}
	})
	a.paintButtonFocus(gtx, btn, dims.Size, radius)
	return dims, clicked
}

func (a *App) sectionLabel(gtx layout.Context, text string) layout.Dimensions {
	return layout.Inset{Top: unit.Dp(8), Bottom: unit.Dp(4)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		l := material.Caption(a.theme, text)
		l.Color = color.NRGBA{R: 0x6C, G: 0x7C, B: 0x93, A: 0xFF}
		return l.Layout(gtx)
	})
}

func (a *App) copyText(gtx layout.Context, text string) {
	if a.busy {
		return
	}
	if !gtx.Enabled() {
		a.failed = true
		a.message = "复制失败：剪贴板不可用"
		a.window.Invalidate()
		return
	}
	gtx.Execute(clipboard.WriteCmd{Type: "application/text", Data: stringsReader(text)})
	a.lastClip = text
	a.notice("已复制")
}

func stringsReader(s string) *stringReader { return &stringReader{Reader: strings.NewReader(s)} }

type stringReader struct{ *strings.Reader }

func (r *stringReader) Close() error { return nil }

func formatTime(s forum.Scalar) string {
	v, err := timeParse(string(s))
	if err != nil || v <= 0 {
		return string(s)
	}
	return time.Unix(v, 0).Format("01-02 15:04")
}

func timeParse(s string) (int64, error) {
	var v int64
	_, err := fmt.Sscanf(s, "%d", &v)
	return v, err
}
