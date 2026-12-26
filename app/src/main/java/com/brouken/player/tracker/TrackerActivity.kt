package com.brouken.player.tracker

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.brouken.player.AppLanguage
import com.brouken.player.FilesActivity
import com.brouken.player.GlassDrawable
import com.brouken.player.R
import com.brouken.player.SettingsActivity
import com.brouken.player.Updater
import com.brouken.player.info.TitleLookup
import java.util.Calendar

/**
 * Prism Player's front page: the shows and movies being followed (Sofa Time's and TV Time's job), what's
 * coming, a search and what to watch next. The player's own start page (files, the network) is a tab away.
 */
class TrackerActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var list: RecyclerView
    private lateinit var grid: GridLayoutManager
    private val adapter = Rows()
    private lateinit var topFade: View
    private lateinit var titlePill: GlassPanel
    private lateinit var smallTitle: TextView
    private lateinit var more: GlassPanel
    private lateinit var sticky: FrameLayout
    private lateinit var nav: NavBar
    private var snack: GlassPanel? = null
    private val backs = Backs(this)
    private val main = Handler(Looper.getMainLooper())

    private var tab = TAB_SHOWS
    private var showSegment = 0
    private var movieSegment = 0
    private var searchKind = 0
    private var query = ""
    private val month: Calendar = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
    private var selectedDay = 0
    private var snapshot: Snapshot? = null
    private var calendar: CalendarData? = null
    private var results: List<Found>? = null
    private var searching = false
    private var searchGeneration = 0
    private var updating = false

    /** What to watch next, from what's been watched ([Recommender]) and from the AI ([AiPicks]). */
    private val forYou = Suggestions()
    private val ai = Suggestions()
    /** What was asked of the AI in the search field, and its answer. */
    private var wish: String? = null
    private val wished = Suggestions()

    private class Suggestions {
        var picks: List<Recommender.Pick>? = null
        var loading = false
        var asked = false
        var error: String? = null
    }

    private var insetTop = 0
    private var insetBottom = 0
    private var insetLeft = 0
    private var insetRight = 0
    private var stickyHeight = 0
    private var posterCols = 3
    private var tileCols = 2
    private var airCols = 1
    private var posterHeight = 0
    private var tileWidth = 0
    private var tileHeight = 0
    private var builtWidth = 0

    private class Found(val title: Title, val libraryId: String?)

    private class CalendarData(val from: String, val airing: List<Airing>, val movies: List<Title>)

    private val listener: () -> Unit = {
        // (the last ones stay shown until the new ones are ready)
        TrackerStore.snapshot { s ->
            snapshot = s
            rebuild()
        }
        if (tab == TAB_CALENDAR) loadCalendar() else calendar = null
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Look.isSand(this)) setTheme(R.style.Theme_Prism_Tracker_Sand)
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        TrackerStore.init(this)
        TitleLookup.init(this)
        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt("tab", tab)
            showSegment = savedInstanceState.getInt("shows", 0)
            movieSegment = savedInstanceState.getInt("movies", 0)
            searchKind = savedInstanceState.getInt("kind", 0)
            query = savedInstanceState.getString("query", "") ?: ""
            month.timeInMillis = savedInstanceState.getLong("month", month.timeInMillis)
        } else {
            tab = intent.getIntExtra(EXTRA_TAB, tab)
        }
        edgeToEdge()

        root = FrameLayout(this)
        root.setBackgroundColor(ui.page)
        root.clipChildren = false

        grid = GridLayoutManager(this, 1)
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = grid.spanCount / columns(adapter.rows.getOrNull(position)?.span ?: Span.FULL)
        }
        list = RecyclerView(this)
        list.layoutManager = grid
        list.adapter = adapter
        list.clipToPadding = false
        list.itemAnimator = DefaultItemAnimator().apply { supportsChangeAnimations = false }
        list.addItemDecoration(Spacing())
        list.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = placeChrome()

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && tab == TAB_SEARCH) hideKeyboard()
            }
        })
        list.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            if (r - l != builtWidth) {
                builtWidth = r - l
                layoutChrome()
                list.post { rebuild() }
            }
            placeChrome()
        }
        root.addView(list, FrameLayout.LayoutParams(-1, -1))

        // What goes under the glass at the top fades into the page
        topFade = View(this)
        topFade.alpha = 0f
        topFade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(ui.page and 0x00FFFFFF or (0xE6 shl 24),
            ui.page and 0x00FFFFFF or (0x99 shl 24), ui.page and 0x00FFFFFF))
        root.addView(topFade, FrameLayout.LayoutParams(-1, 0))

        sticky = FrameLayout(this)
        sticky.clipChildren = false
        root.addView(sticky, FrameLayout.LayoutParams(0, 0, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        titlePill = GlassPanel(ui, list, -1f, Glass.BAR)
        smallTitle = ui.text(16.5f, ui.text, ui.semibold)
        titlePill.addView(smallTitle, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { marginStart = ui.dp(18); marginEnd = ui.dp(18) })
        titlePill.setOnClickListener { list.smoothScrollToPosition(0) }
        titlePill.visibility = View.INVISIBLE
        root.addView(titlePill, FrameLayout.LayoutParams(-2, ui.dp(44), Gravity.TOP or Gravity.START))

        more = ui.glassButton(list, R.drawable.tracker_more, getString(R.string.tracker_more), { menu(it) })
        root.addView(more, FrameLayout.LayoutParams(ui.dp(44), ui.dp(44), Gravity.TOP or Gravity.END))

        nav = NavBar(ui, list) { index ->
            when (index) {
                TAB_FILES -> {
                    startActivity(Intent(this, FilesActivity::class.java))
                    still()
                }
                tab -> list.smoothScrollToPosition(0)
                else -> showTab(index, true)
            }
        }
        root.addView(nav, FrameLayout.LayoutParams(ui.dp(480), ui.dp(NavBar.HEIGHT), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        root.setOnApplyWindowInsetsListener { _, insets ->
            readInsets(insets)
            layoutChrome()
            insets
        }
        setContentView(root)
        TrackerStore.addListener(listener)
        showTab(tab, false)
    }

    /** No sliding between tabs that are pages of their own. */
    @Suppress("DEPRECATION")
    private fun still() = overridePendingTransition(0, 0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val wanted = intent.getIntExtra(EXTRA_TAB, -1)
        if (wanted in TAB_SHOWS..TAB_SEARCH && wanted != tab) showTab(wanted, false)
        if (wanted >= 0) still()
    }

    override fun onResume() {
        super.onResume()
        if (Look.current(this) != ui.look) {
            recreate()
            return
        }
        // (keys may have been added in the settings)
        if (tab == TAB_SEARCH) loadSuggestions(false)
        refreshFromDatabases(false)
        // A newer release, at most every 12 hours
        Updater.checkNow(this)
    }

    override fun onDestroy() {
        TrackerStore.removeListener(listener)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
        outState.putInt("shows", showSegment)
        outState.putInt("movies", movieSegment)
        outState.putInt("kind", searchKind)
        outState.putString("query", query)
        outState.putLong("month", month.timeInMillis)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (!backs.handle()) super.onBackPressed()
    }

    // ---- The window

    private fun edgeToEdge() {
        val window = window
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(ui.page))
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val both = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.decorView.windowInsetsController?.setSystemBarsAppearance(if (ui.night) 0 else both, both)
        } else {
            @Suppress("DEPRECATION")
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!ui.night) {
                @Suppress("DEPRECATION")
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 26) {
                    @Suppress("DEPRECATION")
                    flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                }
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        }
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun readInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insetTop = bars.top
            insetBottom = bars.bottom
            insetLeft = bars.left
            insetRight = bars.right
        } else {
            @Suppress("DEPRECATION")
            insetTop = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            insetBottom = insets.systemWindowInsetBottom
            @Suppress("DEPRECATION")
            insetLeft = insets.systemWindowInsetLeft
            @Suppress("DEPRECATION")
            insetRight = insets.systemWindowInsetRight
        }
    }

    private fun margin() = ui.dp(if (resources.configuration.smallestScreenWidthDp >= 600) 28 else 18)

    private fun pageWidth() = list.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels

    /** Room for the title, the tabs and the menu in one row. */
    private fun roomy() = pageWidth() >= ui.dp(840)

    private fun layoutChrome() {
        val width = pageWidth()
        val side = margin()
        val inBar = insetTop + ui.dp((BAR - 44) / 2)
        titlePill.layoutParams = (titlePill.layoutParams as FrameLayout.LayoutParams).apply {
            topMargin = inBar
            marginStart = side + insetLeft - ui.dp(4)
        }
        more.layoutParams = (more.layoutParams as FrameLayout.LayoutParams).apply {
            topMargin = inBar
            marginEnd = side + insetRight - ui.dp(4)
        }
        // The tabs between the title and the menu where there's room, across the page where there isn't
        val most = if (roomy()) minOf(ui.dp(640), width - 2 * (side + ui.dp(130)) - insetLeft - insetRight) else width - 2 * side - insetLeft - insetRight
        sticky.layoutParams = (sticky.layoutParams as FrameLayout.LayoutParams).apply {
            this.width = most
            height = stickyHeight
        }
        topFade.layoutParams = (topFade.layoutParams as FrameLayout.LayoutParams).apply { height = stuckAt() + stickyHeight + ui.dp(22) }
        nav.place(width, insetLeft, insetRight, insetBottom)
        snack?.let { s ->
            s.layoutParams = (s.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = snackBottom() }
        }
        if (list.paddingTop != insetTop) list.setPadding(0, insetTop, 0, 0)
        if (builtWidth > 0) measureColumns()
        placeChrome()
    }

    private fun snackBottom() = insetBottom + ui.dp(NavBar.HEIGHT + NavBar.BELOW + 12)

    private fun columns(span: Span) = when (span) {
        Span.FULL -> 1
        Span.POSTER -> posterCols
        Span.TILE -> tileCols
        Span.WIDE -> airCols
    }

    private fun measureColumns() {
        val usable = builtWidth - 2 * margin() - insetLeft - insetRight
        val gap = ui.dp(GAP)
        fun fit(least: Int, few: Int) = maxOf(few, (usable + gap) / (ui.dp(least) + gap))
        posterCols = fit(118, 3)
        tileCols = fit(200, 2)
        airCols = fit(330, 1)
        posterHeight = Math.round((usable - (posterCols - 1) * gap) / posterCols * 1.5f)
        tileWidth = (usable - (tileCols - 1) * gap) / tileCols
        tileHeight = tileWidth * 3 / 4
        fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
        fun lcm(a: Int, b: Int) = a / gcd(a, b) * b
        val spans = lcm(lcm(posterCols, tileCols), airCols)
        if (grid.spanCount != spans) grid.spanCount = spans
    }

    /** Where the tabs stop as the page scrolls. */
    private fun stuckAt() = insetTop + ui.dp(if (roomy()) (BAR - 46) / 2 - 8 else BAR - 8)

    /** The tabs ride with the page until they reach the top, then stay, the page going under their glass. */
    private fun placeChrome() {
        val stickyIndex = adapter.rows.indexOfFirst { it is StickyRow }
        val holder = if (stickyIndex >= 0) list.findViewHolderForAdapterPosition(stickyIndex) else null
        sticky.translationY = maxOf(stuckAt(), holder?.itemView?.top ?: 0).toFloat()
        val header = list.findViewHolderForAdapterPosition(0)?.itemView
        val scrolled = if (header != null) (insetTop - header.top).toFloat() else Float.MAX_VALUE
        header?.alpha = (1f - scrolled / ui.dp(44)).coerceIn(0f, 1f)
        topFade.alpha = (scrolled / ui.dp(30)).coerceIn(0f, 1f)
        val pill = ((scrolled - ui.dp(30)) / ui.dp(26)).coerceIn(0f, 1f)
        titlePill.alpha = pill
        titlePill.visibility = if (pill > 0f) View.VISIBLE else View.INVISIBLE
    }

    // ---- Tabs

    private fun showTab(index: Int, user: Boolean) {
        tab = index
        nav.select(tab)
        // Back goes to the first tab, then leaves
        backs.base = if (tab != TAB_SHOWS) ({ showTab(TAB_SHOWS, true) }) else null
        smallTitle.text = title()
        sticky.removeAllViews()
        stickyHeight = ui.dp(8 + 46 + 8)
        when (tab) {
            TAB_SHOWS -> bar(Segments(ui, listOf(getString(R.string.tracker_watching), getString(R.string.tracker_upcoming),
                getString(R.string.tracker_watchlist), getString(R.string.tracker_completed), getString(R.string.tracker_stopped)),
                showSegment) { showSegment = it; toTop() }, 8, 46)
            TAB_MOVIES -> bar(Segments(ui, listOf(getString(R.string.tracker_watchlist), getString(R.string.tracker_upcoming),
                getString(R.string.tracker_watched)), movieSegment) { movieSegment = it; toTop() }, 8, 46)
            TAB_CALENDAR -> bar(monthBar(), 8, 46)
            else -> {
                stickyHeight = ui.dp(8 + 48 + 8 + 44 + 8)
                bar(searchField(), 8, 48)
                bar(Segments(ui, listOf(getString(R.string.tracker_all), getString(R.string.tracker_tab_movies), getString(R.string.tracker_tv),
                    getString(R.string.tracker_anime)), searchKind) {
                    searchKind = it
                    if (query.isEmpty() || wish != null) toTop() else search()
                }, 8 + 48 + 8, 44)
            }
        }
        layoutChrome()
        if (tab != TAB_SEARCH) hideKeyboard()
        if (tab == TAB_CALENDAR && user) selectedDay = 0
        load()
        toTop()
    }

    /** A capsule of glass with [content] in it, at the top of the page under the title. */
    private fun bar(content: View, top: Int, height: Int) {
        val glass = GlassPanel(ui, list, -1f, Glass.BAR)
        glass.addView(content, FrameLayout.LayoutParams(-1, -1))
        sticky.addView(glass, FrameLayout.LayoutParams(-1, ui.dp(height)).apply { topMargin = ui.dp(top) })
    }

    private fun toTop() {
        rebuild()
        list.scrollToPosition(0)
    }

    private fun monthBar(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(4), 0, ui.dp(6), 0)
        row.addView(ui.iconButton(R.drawable.tracker_chevron_left, getString(R.string.tracker_previous_month)) { moveMonth(-1) })
        val label = ui.text(17f, ui.text, ui.semibold)
        label.gravity = Gravity.CENTER
        label.text = Dates.month(month)
        label.tag = "month"
        row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(ui.iconButton(R.drawable.tracker_chevron_right, getString(R.string.tracker_next_month)) { moveMonth(1) })
        row.addView(ui.link(getString(R.string.tracker_today)) {
            month.timeInMillis = System.currentTimeMillis()
            month.set(Calendar.DAY_OF_MONTH, 1)
            moveMonth(0)
        })
        return row
    }

    private fun moveMonth(by: Int) {
        month.add(Calendar.MONTH, by)
        selectedDay = 0
        sticky.findViewWithTag<TextView>("month")?.text = Dates.month(month)
        calendar = null
        load()
        toTop()
    }

    private fun searchField(): View {
        val field = LinearLayout(this)
        field.orientation = LinearLayout.HORIZONTAL
        field.gravity = Gravity.CENTER_VERTICAL
        field.setPadding(ui.dp(16), 0, ui.dp(4), 0)
        field.addView(ui.icon(R.drawable.tracker_search, ui.onGlass, 22), LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)))
        val edit = EditText(this)
        edit.background = null
        edit.hint = getString(if (AiPicks.key(this).isEmpty()) R.string.tracker_search_hint else R.string.tracker_search_hint_ai)
        edit.setHintTextColor(ui.onGlass)
        edit.setTextColor(ui.text)
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        edit.isSingleLine = true
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        edit.imeOptions = EditorInfo.IME_ACTION_SEARCH
        edit.setText(query)
        edit.setSelection(query.length)
        edit.setPadding(ui.dp(10), 0, ui.dp(4), 0)
        field.addView(edit, LinearLayout.LayoutParams(0, -1, 1f))
        val clear = ui.iconButton(R.drawable.tracker_close, getString(R.string.tracker_clear), ui.onGlass) { edit.setText("") }
        clear.layoutParams = LinearLayout.LayoutParams(ui.dp(40), ui.dp(40))
        clear.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        field.addView(clear)
        val search = Runnable { search() }
        edit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val text = s?.toString()?.trim().orEmpty()
                clear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                if (text == query) return
                query = text
                wish = null
                main.removeCallbacks(search)
                main.postDelayed(search, 380)
            }
        })
        edit.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                main.removeCallbacks(search)
                search()
                hideKeyboard()
                true
            } else false
        }
        return field
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)
        list.requestFocus()
    }

    // ---- Data

    private fun load() {
        if (snapshot == null) {
            TrackerStore.snapshot { s ->
                snapshot = s
                rebuild()
                if (tab == TAB_SEARCH) loadSuggestions(false)
            }
        }
        if (tab == TAB_CALENDAR && calendar == null) loadCalendar()
        if (tab == TAB_SEARCH) {
            loadSuggestions(false)
            if (results == null && query.isNotEmpty() && !searching) search()
        }
    }

    private fun loadCalendar() {
        val start = month.clone() as Calendar
        val end = (month.clone() as Calendar).apply { add(Calendar.MONTH, 1); add(Calendar.DAY_OF_MONTH, -1) }
        val from = Dates.iso(start)
        val to = Dates.iso(end)
        TrackerStore.run({ CalendarData(from, TrackerStore.airing(from, to), TrackerStore.releasing(from, to)) }) { data ->
            if (data.from == Dates.iso(month)) {
                calendar = data
                rebuild()
            }
        }
    }

    private fun search() {
        val text = query
        val kind = TrackerOnline.Kind.values()[searchKind]
        val generation = ++searchGeneration
        if (text.isEmpty()) {
            results = null
            searching = false
            toTop()
            return
        }
        searching = true
        val app = applicationContext
        // What's in the library already first, and at once: it's what's looked for the most
        val mine = library(text, kind)
        if (mine.isNotEmpty()) results = mine
        rebuild()
        Library.net.execute {
            val found = try {
                TrackerOnline.search(app, text, kind).map { Found(it.title, TrackerOnline.libraryId(it.title)) }
            } catch (_: Exception) {
                emptyList()
            }
            main.post {
                if (generation == searchGeneration && !isDestroyed) {
                    results = mine + found.filter { f -> f.libraryId == null || mine.none { it.libraryId == f.libraryId } }
                    searching = false
                    rebuild()
                }
            }
        }
    }

    /** What's in the library by that name (or one much like it). */
    private fun library(text: String, kind: TrackerOnline.Kind): List<Found> {
        val s = snapshot ?: return emptyList()
        val titles = s.shows.map { it.entry.title } + s.movies.map { it.entry.title }
        return titles.asSequence().filter { ofKind(it, kind) || kind == TrackerOnline.Kind.TV && it.isShow }
            .map { it to TrackerOnline.matches(text, it) }.filter { it.second >= 0.84 }
            .sortedByDescending { it.second }.take(8).map { Found(it.first, it.first.id) }.toList()
    }

    private fun ofKind(title: Title, kind: TrackerOnline.Kind) = when (kind) {
        TrackerOnline.Kind.ALL -> true
        TrackerOnline.Kind.MOVIES -> !title.isShow
        TrackerOnline.Kind.TV -> title.isShow && !title.anime
        TrackerOnline.Kind.ANIME -> title.anime
    }

    private fun refreshFromDatabases(asked: Boolean) {
        if (updating) return
        val prefs = getSharedPreferences("tracker", MODE_PRIVATE)
        val last = prefs.getLong("refreshedAt", 0L)
        if (!asked && System.currentTimeMillis() - last < 6 * 3600 * 1000L) return
        val hasKey = TrackerOnline.tmdbKey(this).isNotEmpty()
        if (!hasKey && !asked) return
        updating = true
        rebuild()
        val app = applicationContext
        Library.net.execute {
            val count = try {
                TrackerOnline.refresh(app, if (asked) 1000 else 400)
            } catch (_: Exception) {
                -1
            }
            main.post {
                updating = false
                if (count >= 0) prefs.edit().putLong("refreshedAt", System.currentTimeMillis()).apply()
                if (asked && !isDestroyed) {
                    Toast.makeText(this, if (count >= 0) resources.getQuantityString(R.plurals.tracker_updated, count, count)
                    else getString(R.string.tracker_update_failed), Toast.LENGTH_SHORT).show()
                }
                rebuild()
            }
        }
    }

    // ---- What to watch next

    /** The recommendations: the ones kept at once, new ones when they're old (or [asked] for). */
    private fun loadSuggestions(asked: Boolean) {
        val s = snapshot ?: return
        if (TrackerOnline.tmdbKey(this).isNotEmpty() && s.shows.size + s.movies.size > 0) {
            suggest(forYou, "for_you", 24, asked) { Recommender.work(it, s) ?: throw AiPicks.Failed(getString(R.string.tracker_update_failed)) }
        }
        if (AiPicks.key(this).isNotEmpty() && s.shows.size + s.movies.size > 0) suggest(ai, "ai", 72, false) { AiPicks.ask(it, s, null) }
    }

    private fun suggest(to: Suggestions, name: String, hours: Int, asked: Boolean, work: (Context) -> List<Recommender.Pick>) {
        if (to.loading || (to.asked && !asked)) return
        to.asked = true
        to.loading = true
        to.error = null
        val app = applicationContext
        Library.net.execute {
            val kept = Recommender.kept(app, name)
            if (kept != null) main.post {
                if (to.picks == null) to.picks = kept.first
                rebuild()
            }
            val fresh = kept != null && System.currentTimeMillis() - kept.second < hours * 3600_000L
            var error: String? = null
            val picks = if (fresh && !asked) kept!!.first else try {
                work(app)
            } catch (e: Exception) {
                error = e.message ?: getString(R.string.tracker_update_failed)
                null
            }
            main.post {
                to.loading = false
                if (picks != null) to.picks = picks
                to.error = error
                if (!isDestroyed) rebuild()
            }
        }
        rebuild()
    }

    /** Asks the AI for what's typed in the search field. */
    private fun askAi(text: String) {
        val s = snapshot ?: return
        hideKeyboard()
        wish = text
        wished.picks = null
        wished.error = null
        wished.loading = true
        toTop()
        val app = applicationContext
        Library.net.execute {
            var error: String? = null
            val picks = try {
                AiPicks.ask(app, s, text)
            } catch (e: Exception) {
                error = e.message ?: getString(R.string.tracker_update_failed)
                null
            }
            main.post {
                if (wish == text && !isDestroyed) {
                    wished.loading = false
                    wished.picks = picks
                    wished.error = error
                    rebuild()
                }
            }
        }
    }

    // ---- What's shown

    private fun rebuild() {
        if (builtWidth == 0) return
        val rows = ArrayList<Row>()
        val s = snapshot
        rows += HeaderRow(title(), subtitle(s))
        rows += StickyRow(stickyHeight)
        when (tab) {
            TAB_SHOWS -> if (s == null) rows += LoadingRow() else showRows(s, rows)
            TAB_MOVIES -> if (s == null) rows += LoadingRow() else movieRows(s, rows)
            TAB_CALENDAR -> calendarRows(rows)
            TAB_SEARCH -> searchRows(rows)
        }
        rows += SpaceRow("footer", NavBar.room(ui, insetBottom))
        adapter.submit(rows)
        list.post { placeChrome() }
    }

    private fun title() = getString(when (tab) {
        TAB_MOVIES -> R.string.tracker_tab_movies
        TAB_CALENDAR -> R.string.tracker_tab_calendar
        TAB_SEARCH -> R.string.tracker_tab_search
        else -> R.string.tracker_tab_shows
    })

    private fun subtitle(s: Snapshot?): String {
        if (updating) return getString(R.string.tracker_updating)
        if (s == null) return ""
        return when (tab) {
            TAB_SHOWS -> getString(R.string.tracker_shows_summary, s.shows(State.WATCHING).size, s.shows(State.UPCOMING).size,
                s.shows(State.WATCHLIST).size)
            TAB_MOVIES -> getString(R.string.tracker_movies_summary, s.movies(State.WATCHLIST).size, s.movies(State.COMPLETED).size)
            TAB_CALENDAR -> calendar?.let { resources.getQuantityString(R.plurals.tracker_month_summary, it.airing.size + it.movies.size,
                it.airing.size + it.movies.size) } ?: ""
            else -> getString(if (TrackerOnline.tmdbKey(this).isNotEmpty()) R.string.tracker_search_summary else R.string.tracker_search_summary_cinemeta)
        }
    }

    private fun showRows(s: Snapshot, rows: MutableList<Row>) {
        if (s.shows.isEmpty()) {
            rows += EmptyRow(getString(R.string.tracker_empty_library), getString(R.string.tracker_import)) { pickImport() }
            return
        }
        when (showSegment) {
            0 -> {
                val week = s.upcomingEpisodes.filter { (Dates.daysFromToday(it.nextAiring?.airDate) ?: 99) in 0..7 }
                if (s.upNext.isEmpty() && s.stale.isEmpty()) rows += EmptyRow(getString(R.string.tracker_empty_watching))
                if (s.upNext.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_recently_watched), s.upNext.size.toString())
                    s.upNext.forEach { rows += TileRow(it, false) }
                }
                if (week.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_this_week), null, getString(R.string.tracker_see_all)) {
                        ((sticky.getChildAt(0) as? ViewGroup)?.getChildAt(0) as? Segments)?.select(1, true)
                    }
                    week.take(airCols * 2).forEach { rows += airingRow(it) }
                }
                if (s.stale.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_not_in_a_while), s.stale.size.toString())
                    s.stale.forEach { rows += TileRow(it, true) }
                }
            }
            1 -> {
                val dated = s.upcomingEpisodes.filter { it.state == State.UPCOMING }
                val waiting = s.shows(State.UPCOMING).filter { it.nextAiring == null }
                if (dated.isEmpty() && waiting.isEmpty()) rows += EmptyRow(getString(R.string.tracker_empty_upcoming))
                if (dated.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_coming_up), dated.size.toString())
                    dated.forEach { rows += airingRow(it) }
                }
                if (waiting.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_waiting), waiting.size.toString())
                    waiting.forEach { rows += PosterRow(it.entry.title, statusLine(it), null, it.entry.title.id) }
                }
            }
            2 -> posterGrid(rows, s.shows(State.WATCHLIST), R.string.tracker_empty_watchlist) { it.entry.title.year }
            3 -> posterGrid(rows, s.shows(State.COMPLETED), R.string.tracker_empty_completed) {
                resources.getQuantityString(R.plurals.tracker_episodes, it.watched, it.watched)
            }
            else -> {
                val stopped = s.shows.filter { it.state == State.DROPPED || it.state == State.HOLD }.sortedByDescending { it.lastWatchedAt }
                if (stopped.isEmpty()) rows += EmptyRow(getString(R.string.tracker_empty_stopped))
                stopped.forEach {
                    rows += PosterRow(it.entry.title, getString(R.string.tracker_watched_of, it.watched, it.aired),
                        if (it.state == State.HOLD) getString(R.string.tracker_on_hold) else null, it.entry.title.id)
                }
            }
        }
    }

    private fun posterGrid(rows: MutableList<Row>, shows: List<ShowSummary>, empty: Int, line: (ShowSummary) -> String?) {
        if (shows.isEmpty()) rows += EmptyRow(getString(empty))
        shows.forEach { rows += PosterRow(it.entry.title, line(it), if (it.entry.title.anime) getString(R.string.tracker_anime) else null, it.entry.title.id) }
    }

    private fun statusLine(show: ShowSummary): String = when {
        TrackerStore.ended(show.entry.title.status) -> getString(R.string.tracker_ended)
        show.aired == 0 -> getString(R.string.tracker_not_premiered)
        else -> getString(R.string.tracker_returning)
    }

    private fun airingRow(show: ShowSummary): Row {
        val e = show.nextAiring!!
        return AiringRow("air:${show.entry.title.id}", show.entry.title, episodeLine(e), Dates.day(e.airDate), Dates.relative(this, e.airDate),
            (Dates.daysFromToday(e.airDate) ?: 99) <= 7, null)
    }

    private fun episodeLine(e: Episode): String = if (e.title.isNullOrBlank()) e.label else "${e.label} · ${e.title}"

    private fun movieRows(s: Snapshot, rows: MutableList<Row>) {
        when (movieSegment) {
            0 -> {
                val movies = s.movies(State.WATCHLIST)
                if (movies.isEmpty()) rows += EmptyRow(getString(if (s.movies.isEmpty()) R.string.tracker_empty_library else R.string.tracker_empty_movies),
                    if (s.movies.isEmpty()) getString(R.string.tracker_import) else null) { pickImport() }
                movies.forEach { rows += PosterRow(it.entry.title, it.entry.title.year, null, it.entry.title.id) }
            }
            1 -> {
                val movies = s.movies(State.UPCOMING)
                if (movies.isEmpty()) rows += EmptyRow(getString(R.string.tracker_empty_upcoming_movies))
                movies.forEach {
                    val date = it.entry.title.releaseDate
                    rows += PosterRow(it.entry.title, if (date != null) Dates.date(date) else getString(R.string.tracker_no_date),
                        if (date != null) Dates.relative(this, date) else null, it.entry.title.id)
                }
            }
            else -> {
                val movies = s.movies(State.COMPLETED)
                if (movies.isEmpty()) rows += EmptyRow(getString(R.string.tracker_empty_watched_movies))
                movies.forEach {
                    rows += PosterRow(it.entry.title, if (it.entry.watchedAt > 0) Dates.date(it.entry.watchedAt) else it.entry.title.year, null,
                        it.entry.title.id)
                }
            }
        }
    }

    /**
     * The month at the top, then what's on: today and what's still to come before what's been, or the one day
     * tapped.
     */
    private fun calendarRows(rows: MutableList<Row>) {
        val data = calendar
        if (data == null) {
            rows += LoadingRow()
            return
        }
        class On(val day: Int, val title: Title, val movie: Boolean, val row: Row)

        val all = ArrayList<On>()
        for (a in data.airing) {
            val day = Dates.parse(a.episode.airDate)?.get(Calendar.DAY_OF_MONTH) ?: continue
            all += On(day, a.title, false, AiringRow("cal:${a.title.id}:${a.episode.season}:${a.episode.number}", a.title, episodeLine(a.episode),
                Dates.day(a.episode.airDate), Dates.relative(this, a.episode.airDate), Dates.daysFromToday(a.episode.airDate) == 0, a.watched))
        }
        for (m in data.movies) {
            val day = Dates.parse(m.releaseDate)?.get(Calendar.DAY_OF_MONTH) ?: continue
            all += On(day, m, true, AiringRow("cal:${m.id}", m, getString(R.string.tracker_movie_release), Dates.day(m.releaseDate),
                Dates.relative(this, m.releaseDate), Dates.daysFromToday(m.releaseDate) == 0, null))
        }
        all.sortBy { it.day }
        rows += MonthRow(month.clone() as Calendar, all.groupBy({ it.day }, { MonthView.Mark(it.title, it.movie) }), selectedDay)
        if (selectedDay > 0) {
            val date = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, selectedDay) }
            val on = all.filter { it.day == selectedDay }
            rows += SectionRow(Dates.day(Dates.iso(date)), if (on.isEmpty()) null else on.size.toString(), getString(R.string.tracker_whole_month)) {
                selectedDay = 0
                rebuild()
            }
            if (on.isEmpty()) rows += EmptyRow(getString(R.string.tracker_empty_day)) else on.forEach { rows += it.row }
            return
        }
        if (all.isEmpty()) {
            rows += EmptyRow(getString(R.string.tracker_empty_month))
            return
        }
        fun section(title: String, on: List<On>) {
            if (on.isEmpty()) return
            rows += SectionRow(title, on.size.toString())
            on.forEach { rows += it.row }
        }

        val now = Calendar.getInstance()
        if (now.get(Calendar.YEAR) == month.get(Calendar.YEAR) && now.get(Calendar.MONTH) == month.get(Calendar.MONTH)) {
            val today = now.get(Calendar.DAY_OF_MONTH)
            section(getString(R.string.tracker_today), all.filter { it.day == today })
            section(getString(R.string.tracker_later_month), all.filter { it.day > today })
            section(getString(R.string.tracker_earlier_month), all.filter { it.day < today }.sortedByDescending { it.day })
        } else {
            section(Dates.month(month), all)
        }
    }

    private fun searchRows(rows: MutableList<Row>) {
        val asked = wish
        if (asked != null) {
            rows += SectionRow(getString(R.string.tracker_ai_for, asked), null, getString(R.string.tracker_ai_search_instead)) {
                wish = null
                toTop()
            }
            pickRows(rows, wished, "wish", { askAi(asked) })
            return
        }
        if (query.isEmpty()) {
            suggestionRows(rows)
            return
        }
        if (AiPicks.key(this).isNotEmpty() && snapshot != null) rows += AskRow(query)
        val found = results
        when {
            searching && found == null -> rows += LoadingRow()
            found.isNullOrEmpty() -> rows += EmptyRow(getString(R.string.tracker_no_results, query))
            else -> found.forEachIndexed { index, f ->
                val t = f.title
                val type = getString(if (t.isShow) R.string.tracker_tv else R.string.tracker_movie)
                rows += PosterRow(t, listOfNotNull(t.year, type).joinToString(" · "),
                    if (f.libraryId != null) getString(R.string.tracker_in_library) else if (t.anime) getString(R.string.tracker_anime) else null,
                    f.libraryId, if (f.libraryId == null) t else null, "search:$index:${t.id}")
            }
        }
    }

    /** With nothing typed: what to watch next. */
    private fun suggestionRows(rows: MutableList<Row>) {
        val s = snapshot
        if (s == null) {
            rows += LoadingRow()
            return
        }
        val hasTmdb = TrackerOnline.tmdbKey(this).isNotEmpty()
        val hasAi = AiPicks.key(this).isNotEmpty()
        if (!hasTmdb) rows += NoteRow("tmdb", getString(R.string.tracker_tmdb_note), getString(R.string.tracker_add_key)) { openKeys("tmdbKey") }
        if (s.shows.isEmpty() && s.movies.isEmpty()) {
            rows += EmptyRow(getString(R.string.tracker_search_empty))
            return
        }
        if (hasAi) {
            rows += SectionRow(getString(R.string.tracker_ai_picks), null, if (ai.loading) null else getString(R.string.tracker_new_picks), R.drawable.tracker_sparkle) { newAiPicks() }
            pickRows(rows, ai, "ai", { newAiPicks() })
        } else {
            rows += NoteRow("ai", getString(R.string.tracker_ai_note), getString(R.string.tracker_ai_add), R.drawable.tracker_sparkle) { openKeys(AiPicks.KEY) }
        }
        if (!hasTmdb) return
        val picks = wanted(forYou.picks.orEmpty())
        rows += SectionRow(getString(R.string.tracker_for_you), null, if (forYou.loading) null else getString(R.string.tracker_refresh_short)) { loadSuggestions(true) }
        when {
            picks.isNotEmpty() -> picks.take(posterCols * 8).forEachIndexed { i, p ->
                rows += PosterRow(p.title, because(p), if (p.title.anime) getString(R.string.tracker_anime) else null, null, p.title, "you:$i:${p.title.id}", true)
            }
            forYou.loading -> rows += LoadingRow()
            forYou.error != null -> rows += NoteRow("failed", forYou.error!!, getString(R.string.tracker_try_again)) { loadSuggestions(true) }
            else -> rows += EmptyRow(getString(R.string.tracker_empty_for_you))
        }
    }

    private fun newAiPicks() {
        val s = snapshot ?: return
        suggest(ai, "ai", 0, true) { AiPicks.ask(it, s, null) }
    }

    private fun pickRows(rows: MutableList<Row>, from: Suggestions, key: String, again: () -> Unit) {
        val picks = wanted(from.picks.orEmpty())
        picks.forEachIndexed { i, p -> rows += PickRow("$key:$i:${p.title.id}", p) }
        if (from.loading) {
            rows += LoadingRow(getString(if (picks.isEmpty()) R.string.tracker_ai_thinking else R.string.tracker_ai_thinking_more))
        } else if (from.error != null) {
            rows += NoteRow("$key:failed", from.error!!, getString(R.string.tracker_try_again), 0, again)
        } else if (picks.isEmpty()) {
            rows += EmptyRow(getString(R.string.tracker_empty_kind))
        }
    }

    /** Less what's been added (or said no to) since, and of the kind chosen at the top. */
    private fun wanted(picks: List<Recommender.Pick>): List<Recommender.Pick> {
        val s = snapshot ?: return picks
        val mine = HashSet<String>()
        for (t in s.shows.map { it.entry.title } + s.movies.map { it.entry.title }) {
            t.tmdb?.let { mine += "${t.type}:$it" }
            t.imdb?.let { mine += "${t.type}:$it" }
        }
        val hidden = Recommender.hidden(this)
        val kind = TrackerOnline.Kind.values()[searchKind]
        return picks.filter { p ->
            val t = p.title
            "${t.type}:${t.tmdb}" !in mine && "${t.type}:${t.imdb}" !in mine && !Recommender.isHidden(hidden, t) && ofKind(t, kind)
        }
    }

    private fun because(p: Recommender.Pick): String = when (p.because.size) {
        0 -> p.title.year ?: ""
        1 -> getString(R.string.tracker_because, p.because[0])
        else -> getString(R.string.tracker_because_two, p.because[0], p.because[1])
    }

    // ---- Actions

    private fun open(id: String?, found: Title?) {
        val intent = Intent(this, TitleActivity::class.java)
        if (id != null) intent.putExtra(TitleActivity.EXTRA_ID, id)
        if (found != null) intent.putExtra(TitleActivity.EXTRA_TITLE, Library.toJson(found))
        startActivity(intent)
    }

    private fun markNext(show: ShowSummary) {
        val next = show.next ?: return
        val id = show.entry.title.id
        val episode = listOf(next.season to next.number)
        Library.watched(id, episode, true)
        snack(getString(R.string.tracker_marked, show.entry.title.title, next.label)) { Library.watched(id, episode, false) }
    }

    private fun glassMenu() = GlassMenu(ui, root, list, backs)

    /** A long press on a title: what can be done with it, without opening it. */
    private fun quickMenu(anchor: View, title: Title, id: String?, suggested: Boolean) {
        val menu = glassMenu()
        val now = System.currentTimeMillis()
        // (in the search, its "In library" shows once it's in)
        val added: (String) -> Unit = { if (tab == TAB_SEARCH && query.isNotEmpty() && wish == null) search() }
        if (id == null) {
            menu.add(getString(R.string.tracker_add_watchlist), R.drawable.tracker_list_add) { Library.add(this, title, TrackerStore.WATCHLIST, 0L, added) }
            if (!title.isShow) menu.add(getString(R.string.tracker_mark_watched), R.drawable.tracker_check) { Library.add(this, title, TrackerStore.WATCHED, now, added) }
            if (suggested) menu.add(getString(R.string.tracker_not_interested), R.drawable.tracker_no) {
                Recommender.hide(this, title)
                rebuild()
            }
        } else {
            if (title.isShow) {
                menu.add(getString(R.string.tracker_put_on_hold), R.drawable.tracker_hold) { Library.setList(id, TrackerStore.HOLD) }
                menu.add(getString(R.string.tracker_stop_watching), R.drawable.tracker_stop) { Library.setList(id, TrackerStore.DROPPED) }
                menu.add(getString(R.string.tracker_move_watchlist), R.drawable.tracker_list_add) { Library.setList(id, TrackerStore.TRACKING) }
            } else {
                menu.add(getString(R.string.tracker_mark_watched), R.drawable.tracker_check) { Library.setList(id, TrackerStore.WATCHED, now) }
                menu.add(getString(R.string.tracker_move_watchlist), R.drawable.tracker_list_add) { Library.setList(id, TrackerStore.WATCHLIST) }
            }
            menu.add(getString(R.string.tracker_remove), R.drawable.tracker_delete) { confirmRemove(title.title) { Library.remove(id) } }
        }
        menu.show(anchor)
    }

    private fun confirmRemove(name: String, remove: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tracker_remove_title, name))
            .setMessage(R.string.tracker_remove_message)
            .setPositiveButton(R.string.tracker_remove) { _, _ -> remove() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun menu(anchor: View) {
        val menu = glassMenu()
        menu.add(getString(R.string.tracker_colors), R.drawable.tracker_palette) { colors() }
        menu.add(getString(R.string.tracker_import), R.drawable.tracker_download) { pickImport() }
        menu.add(getString(R.string.tracker_export), R.drawable.tracker_upload) { pickExport() }
        menu.add(getString(R.string.tracker_refresh), R.drawable.tracker_refresh) {
            if (TrackerOnline.tmdbKey(this).isEmpty()) askForKey() else refreshFromDatabases(true)
        }
        menu.add(getString(R.string.tracker_keys), R.drawable.tracker_key) { openKeys("tmdbKey") }
        menu.add(getString(R.string.tracker_player_settings), R.drawable.tracker_settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
        menu.show(anchor)
    }

    private fun colors() {
        val menu = glassMenu()
        fun choice(label: Int, look: String, swatch: Long) = menu.add(getString(label), 0, swatch.toInt(), ui.look == look) {
            if (ui.look != look) {
                Look.set(this, look)
                recreate()
            }
        }
        choice(R.string.tracker_colors_default, Look.DEFAULT, 0xFF5A9CFF)
        choice(R.string.tracker_colors_sand, Look.SAND, 0xFFCDA476)
        menu.show(more)
    }

    private fun askForKey() {
        AlertDialog.Builder(this)
            .setTitle(R.string.tracker_key_needed)
            .setMessage(R.string.tracker_tmdb_note)
            .setPositiveButton(R.string.tracker_add_key) { _, _ -> openKeys("tmdbKey") }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openKeys(key: String) {
        // (whatever is added there is used as soon as it's back)
        forYou.asked = false
        ai.asked = false
        startActivity(Intent(this, SettingsActivity::class.java).putExtra("scrollTo", key))
    }

    private fun pickImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.tracker_no_files_app, Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
            .putExtra(Intent.EXTRA_TITLE, "prism-player-library-${TrackerStore.today()}.zip")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.tracker_no_files_app, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQUEST_IMPORT -> importFrom(uri)
            REQUEST_EXPORT -> {
                val app = applicationContext
                TrackerStore.run({ runCatching { TrackerBackup.export(app, uri) } }) { result ->
                    result.onSuccess { count ->
                        Toast.makeText(this, resources.getQuantityString(R.plurals.tracker_exported, count, count), Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(this, getString(R.string.tracker_export_failed, it.message ?: ""), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun importFrom(uri: Uri) {
        val app = applicationContext
        val progress = AlertDialog.Builder(this).setMessage(R.string.tracker_importing).setCancelable(false).show()
        TrackerStore.run({ runCatching { TrackerBackup.import(app, uri) } }) { result ->
            if (isDestroyed) return@run
            progress.dismiss()
            result.onSuccess { r ->
                val message = StringBuilder(getString(R.string.tracker_imported, r.movies, r.shows, r.episodes))
                if (r.fixed > 0) message.append("\n\n").append(resources.getQuantityString(R.plurals.tracker_import_fixed, r.fixed, r.fixed))
                if (TrackerOnline.tmdbKey(this).isEmpty()) message.append("\n\n").append(getString(R.string.tracker_tmdb_note))
                AlertDialog.Builder(this)
                    .setTitle(R.string.tracker_imported_title)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                getSharedPreferences("tracker", MODE_PRIVATE).edit().putLong("refreshedAt", 0L).apply()
                refreshFromDatabases(false)
            }.onFailure {
                AlertDialog.Builder(this)
                    .setTitle(R.string.tracker_import_failed)
                    .setMessage(it.message ?: it.javaClass.simpleName)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun snack(message: String, undo: (() -> Unit)?) {
        snack?.let { root.removeView(it) }
        val panel = GlassPanel(ui, list, 26f, Glass.MENU)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(20), ui.dp(4), ui.dp(6), ui.dp(4))
        val text = ui.text(14f, ui.text, ui.medium, 2)
        text.text = message
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        if (undo != null) {
            row.addView(ui.link(getString(R.string.tracker_undo)) {
                undo()
                hideSnack(panel)
            })
        }
        panel.addView(row, FrameLayout.LayoutParams(-1, -1))
        val width = minOf(root.width - ui.dp(32), ui.dp(520))
        root.addView(panel, FrameLayout.LayoutParams(width, ui.dp(52), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = snackBottom() })
        snack = panel
        panel.alpha = 0f
        panel.translationY = ui.dp(12).toFloat()
        panel.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(Ui.EASE).start()
        main.postDelayed({ hideSnack(panel) }, 4500)
    }

    private fun hideSnack(panel: View) {
        if (snack !== panel) return
        snack = null
        panel.animate().alpha(0f).setDuration(180).withEndAction { root.removeView(panel) }.start()
    }

    // ---- The rows

    private enum class Span { FULL, TILE, POSTER, WIDE }

    private abstract class Row(val key: String, val type: Int, val span: Span = Span.FULL) {
        open fun same(other: Row): Boolean = false
    }

    private class HeaderRow(val title: String, val subtitle: String) : Row("header", 0) {
        override fun same(other: Row) = other is HeaderRow && other.title == title && other.subtitle == subtitle
    }

    private class StickyRow(val height: Int) : Row("sticky", 1) {
        override fun same(other: Row) = other is StickyRow && other.height == height
    }

    private class SpaceRow(key: String, val height: Int) : Row(key, 1) {
        override fun same(other: Row) = other is SpaceRow && other.height == height
    }

    private class SectionRow(val title: String, val count: String?, val action: String? = null, val icon: Int = 0, val onAction: (() -> Unit)? = null) :
        Row("section:$title", 2) {
        override fun same(other: Row) = other is SectionRow && other.title == title && other.count == count && other.action == action
    }

    private class TileRow(val show: ShowSummary, val stale: Boolean) : Row("show:${show.entry.title.id}", 3, Span.TILE) {
        override fun same(other: Row) = other is TileRow && other.show == show && other.stale == stale
    }

    private class AiringRow(key: String, val title: Title, val line: String, val date: String?, val relative: String?,
                            val highlight: Boolean, val watched: Boolean?) : Row(key, 4, Span.WIDE) {
        override fun same(other: Row) = other is AiringRow && other.title == title && other.line == line && other.date == date &&
            other.relative == relative && other.watched == watched
    }

    private class PosterRow(val title: Title, val line: String?, val badge: String?, val libraryId: String?, val found: Title? = null,
                            key: String = "poster:${libraryId ?: title.id}", val suggested: Boolean = false) : Row(key, 5, Span.POSTER) {
        override fun same(other: Row) = other is PosterRow && other.title == title && other.line == line && other.badge == badge &&
            other.libraryId == libraryId
    }

    private class EmptyRow(val message: String, val button: String? = null, val action: (() -> Unit)? = null) : Row("empty", 6) {
        override fun same(other: Row) = other is EmptyRow && other.message == message && other.button == button
    }

    private class MonthRow(val month: Calendar, val marks: Map<Int, List<MonthView.Mark>>, val selected: Int) : Row("month", 7)

    private class NoteRow(key: String, val text: String, val button: String?, val icon: Int = 0, val action: (() -> Unit)?) : Row("note:$key", 8) {
        override fun same(other: Row) = other is NoteRow && other.text == text
    }

    private class LoadingRow(val text: String? = null) : Row("loading", 9) {
        override fun same(other: Row) = other is LoadingRow && other.text == text
    }

    private class PickRow(key: String, val pick: Recommender.Pick) : Row(key, 10, Span.WIDE) {
        override fun same(other: Row) = other is PickRow && other.pick.title == pick.title && other.pick.reason == pick.reason
    }

    private class AskRow(val text: String) : Row("ask", 11) {
        override fun same(other: Row) = other is AskRow && other.text == text
    }

    private class Holder(view: View, val bind: (Row) -> Unit) : RecyclerView.ViewHolder(view)

    private inner class Rows : RecyclerView.Adapter<Holder>() {

        var rows: List<Row> = emptyList()
            private set

        init {
            setHasStableIds(true)
        }

        fun submit(next: List<Row>) {
            val old = rows
            rows = next
            val sameKeys = old.size == next.size && old.indices.all { old[it].key == next[it].key }
            if (sameKeys) {
                for (i in next.indices) if (!next[i].same(old[i])) notifyItemChanged(i)
            } else {
                @Suppress("NotifyDataSetChanged")
                notifyDataSetChanged()
            }
        }

        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = rows[position].type
        override fun getItemId(position: Int): Long {
            val key = rows[position].key
            var h = 1125899906842597L
            for (c in key) h = 31 * h + c.code
            return h
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = when (viewType) {
            0 -> header()
            1 -> space()
            2 -> section()
            3 -> tile()
            4 -> airing()
            5 -> poster()
            6 -> empty()
            7 -> month()
            8 -> note()
            9 -> loading()
            10 -> pick()
            else -> ask()
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(rows[position])
    }

    private fun lp(height: Int = -2) = RecyclerView.LayoutParams(-1, height)

    private fun header(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.BOTTOM
        // (the menu is at the right)
        box.setPadding(ui.dp(4), 0, ui.dp(56), ui.dp(8))
        val title = ui.text(30f, ui.text, ui.bold)
        val sub = ui.text(14f, ui.secondary, ui.regular)
        box.addView(title)
        box.addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(5) })
        box.layoutParams = lp(ui.dp(HEADER))
        return Holder(box) { row ->
            row as HeaderRow
            title.text = row.title
            sub.text = row.subtitle
        }
    }

    private fun space(): Holder {
        val view = View(this)
        view.layoutParams = lp(0)
        return Holder(view) { row ->
            val h = when (row) {
                is StickyRow -> row.height
                is SpaceRow -> row.height
                else -> 0
            }
            if (view.layoutParams.height != h) view.layoutParams = view.layoutParams.apply { height = h }
        }
    }

    private fun section(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.minimumHeight = ui.dp(46)
        box.setPadding(ui.dp(4), ui.dp(8), 0, ui.dp(8))
        val icon = ui.icon(R.drawable.tracker_sparkle, ui.accent, 20)
        val title = ui.text(17f, ui.text, ui.bold)
        val count = ui.text(15f, ui.secondary, ui.medium)
        box.addView(icon, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { marginEnd = ui.dp(8) })
        box.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val action = ui.link("") {}
        box.addView(action)
        box.layoutParams = lp()
        return Holder(box) { row ->
            row as SectionRow
            icon.visibility = if (row.icon != 0) View.VISIBLE else View.GONE
            if (row.icon != 0) icon.setImageResource(row.icon)
            title.text = if (row.count == null) row.title else android.text.SpannableStringBuilder(row.title).append("  ")
                .append(row.count, android.text.style.ForegroundColorSpan(ui.secondary), 0)
            count.visibility = View.GONE
            action.visibility = if (row.action != null) View.VISIBLE else View.GONE
            action.text = row.action
            action.setOnClickListener { row.onAction?.invoke() }
        }
    }

    /** A show being watched: a picture of its next episode, and on frosted glass over it which one, and its tick. */
    private fun tile(): Holder {
        val frame = AspectFrame(this, 4f / 3f)
        ui.pressable(frame, ui.surface(20f), 20f)
        GlassDrawable.makePressable(frame)
        ui.clip(frame, 20f)
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        val badge = ui.badge("", 0xFFF4F4F4.toInt(), 0x99101012.toInt())
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(ui.dp(8), ui.dp(8), ui.dp(8), 0) })
        val fresh = ui.badge(getString(R.string.tracker_new), ui.onAccent, ui.accent)
        frame.addView(fresh, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(ui.dp(8), ui.dp(8), 0, 0) })
        val caption = LinearLayout(this)
        caption.orientation = LinearLayout.VERTICAL
        val frost = Frost(ui, 15f)
        caption.background = frost
        val line = LinearLayout(this)
        line.orientation = LinearLayout.HORIZONTAL
        line.gravity = Gravity.CENTER_VERTICAL
        line.setPadding(ui.dp(11), ui.dp(6), ui.dp(5), ui.dp(4))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val name = ui.text(14f, Color.WHITE, ui.semibold)
        val episode = ui.text(12f, 0xD9FFFFFF.toInt(), ui.regular)
        texts.addView(name)
        texts.addView(episode, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(3) })
        line.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val check = ui.checkCircle(false, 36)
        check.contentDescription = getString(R.string.tracker_mark_watched)
        check.imageTintList = ColorStateList.valueOf(Color.WHITE)
        check.background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x4DFFFFFF), ui.surface(18f, 0x33FFFFFF), null)
        line.addView(check, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { marginStart = ui.dp(6) })
        caption.addView(line, LinearLayout.LayoutParams(-1, -2))
        val bar = ui.progress(0f, true)
        caption.addView(bar, LinearLayout.LayoutParams(-1, ui.dp(3)).apply { setMargins(ui.dp(11), ui.dp(1), ui.dp(11), ui.dp(8)) })
        frame.addView(caption, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(ui.dp(6), 0, ui.dp(6), ui.dp(6)) })
        caption.addOnLayoutChangeListener { v, l, t, _, _, _, _, _, _ -> frost.at(l, t); v.invalidate() }
        frame.layoutParams = lp()
        return Holder(frame) { row ->
            row as TileRow
            val s = row.show
            val t = s.entry.title
            val next = s.next
            frame.fixedHeight = tileHeight
            Posters.load(image, next?.still ?: TrackerOnline.backdrop(t) ?: t.poster, "w780", minOf(780, tileWidth), Color.TRANSPARENT) {
                frost.picture(it, tileWidth, tileHeight)
            }
            name.text = t.title
            episode.text = if (next != null) episodeLine(next) else ""
            val left = getString(R.string.tracker_left_short, s.left)
            badge.text = if (row.stale && s.lastWatchedAt > 0) "$left · ${Dates.ago(this, s.lastWatchedAt)}"
            else listOf(left, Dates.duration(this, s.minutesLeft)).filter { it.isNotEmpty() }.joinToString(" · ")
            fresh.visibility = if (next?.airDate?.let { Dates.daysFromToday(it) }?.let { it in -7..0 } == true) View.VISIBLE else View.GONE
            bar.value = if (s.aired > 0) s.watched / s.aired.toFloat() else 0f
            check.setOnClickListener { markNext(s) }
            frame.setOnClickListener { open(t.id, null) }
            frame.setOnLongClickListener {
                quickMenu(it, t, t.id, false)
                true
            }
        }
    }

    private fun airing(): Holder {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(10), ui.dp(10), ui.dp(16), ui.dp(10))
        ui.pressable(row, ui.surface(20f), 20f)
        val poster = ImageView(this)
        poster.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.clip(poster, 11f)
        row.addView(poster, LinearLayout.LayoutParams(ui.dp(46), ui.dp(69)))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val name = ui.text(15.5f, ui.text, ui.semibold)
        val line = ui.text(13.5f, ui.secondary, ui.regular, 2)
        texts.addView(name)
        texts.addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(ui.dp(14), 0, ui.dp(10), 0) })
        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        right.gravity = Gravity.END
        val date = ui.text(14f, ui.text, ui.semibold)
        val relative = ui.text(12.5f, ui.secondary, ui.regular)
        right.addView(date, LinearLayout.LayoutParams(-2, -2))
        right.addView(relative, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })
        row.addView(right)
        val check = ui.checkCircle(true, 28)
        check.isClickable = false
        check.isFocusable = false
        row.addView(check, LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)).apply { marginStart = ui.dp(10) })
        row.layoutParams = lp()
        return Holder(row) { r ->
            r as AiringRow
            Posters.load(poster, TrackerOnline.poster(r.title), "w154", ui.dp(46), ui.raised)
            name.text = r.title.title
            line.text = r.line
            date.text = r.date
            date.setTextColor(if (r.highlight) ui.accent else ui.text)
            relative.text = r.relative
            check.visibility = if (r.watched == true) View.VISIBLE else View.GONE
            row.setOnClickListener { open(r.title.id, null) }
        }
    }

    private fun poster(): Holder {
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        val frame = AspectFrame(this, 2f / 3f)
        ui.pressable(frame, ui.surface(15f, ui.raised), 15f)
        GlassDrawable.makePressable(frame)
        ui.clip(frame, 15f)
        val fallback = ui.text(13f, ui.secondary, ui.medium, 4)
        fallback.gravity = Gravity.CENTER
        fallback.setPadding(ui.dp(10), 0, ui.dp(10), 0)
        frame.addView(fallback, FrameLayout.LayoutParams(-1, -1))
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        // (the picture's edge catches the light as the cards do)
        val rim = View(this)
        rim.background = ui.surface(15f, Color.TRANSPARENT)
        frame.addView(rim, FrameLayout.LayoutParams(-1, -1))
        val badge = ui.badge("", 0xFFF4F4F4.toInt(), 0xB3101012.toInt())
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(ui.dp(8), 0, ui.dp(8), ui.dp(8)) })
        cell.addView(frame, LinearLayout.LayoutParams(-1, -2))
        val name = ui.text(13.5f, ui.text, ui.medium, 2)
        val line = ui.text(12f, ui.secondary, ui.regular)
        cell.addView(name, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(2), ui.dp(8), ui.dp(2), 0) })
        cell.addView(line, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(2), ui.dp(3), ui.dp(2), 0) })
        cell.layoutParams = lp()
        return Holder(cell) { r ->
            r as PosterRow
            frame.fixedHeight = posterHeight
            fallback.text = r.title.title
            Posters.load(image, TrackerOnline.poster(r.title), "w342", ui.dp(160), Color.TRANSPARENT)
            name.text = r.title.title
            line.maxLines = if (r.suggested) 2 else 1
            line.text = r.line ?: ""
            line.visibility = if (r.line.isNullOrEmpty()) View.GONE else View.VISIBLE
            badge.text = r.badge ?: ""
            badge.visibility = if (r.badge.isNullOrEmpty()) View.GONE else View.VISIBLE
            frame.setOnClickListener { open(r.libraryId, r.found ?: if (r.libraryId == null) r.title else null) }
            frame.setOnLongClickListener {
                quickMenu(it, r.title, r.libraryId, r.suggested)
                true
            }
        }
    }

    /** A pick of the AI's: the title, and why. */
    private fun pick(): Holder {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(10), ui.dp(10), ui.dp(14), ui.dp(10))
        ui.pressable(row, ui.surface(20f), 20f)
        val poster = ImageView(this)
        poster.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.clip(poster, 12f)
        row.addView(poster, LinearLayout.LayoutParams(ui.dp(72), ui.dp(108)))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val name = ui.text(15.5f, ui.text, ui.semibold, 2)
        val meta = ui.text(12.5f, ui.secondary, ui.regular)
        val reason = ui.text(13.5f, ui.onGlass, ui.regular, 4)
        reason.setLineSpacing(ui.dp(1.5f).toFloat(), 1f)
        texts.addView(name)
        texts.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(3) })
        texts.addView(reason, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(6) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(14) })
        row.layoutParams = lp(ui.dp(128))
        return Holder(row) { r ->
            r as PickRow
            val t = r.pick.title
            Posters.load(poster, TrackerOnline.poster(t), "w185", ui.dp(72), ui.raised)
            name.text = t.title
            meta.text = listOfNotNull(t.year, getString(if (t.anime) R.string.tracker_anime else if (t.isShow) R.string.tracker_tv else R.string.tracker_movie),
                t.genres.firstOrNull()).joinToString(" · ")
            reason.text = r.pick.reason ?: ""
            row.setOnClickListener { open(null, t) }
            row.setOnLongClickListener {
                quickMenu(it, t, null, true)
                true
            }
        }
    }

    /** "Ask AI for ..." above what the search found. */
    private fun ask(): Holder {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(16), 0, ui.dp(14), 0)
        ui.pressable(row, ui.surface(24f, ui.accentSoft), 24f)
        row.addView(ui.icon(R.drawable.tracker_sparkle, ui.accent, 20), LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))
        val text = ui.text(14.5f, ui.accent, ui.semibold)
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10) })
        row.addView(ui.icon(R.drawable.tracker_chevron_right, ui.accent, 20), LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))
        row.layoutParams = lp(ui.dp(48))
        return Holder(row) { r ->
            r as AskRow
            text.text = getString(R.string.tracker_ai_ask, r.text)
            row.setOnClickListener { askAi(r.text) }
        }
    }

    private fun empty(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(ui.dp(24), ui.dp(48), ui.dp(24), ui.dp(24))
        val text = ui.text(15f, ui.secondary, ui.regular, 0)
        text.gravity = Gravity.CENTER
        box.addView(text, LinearLayout.LayoutParams(-2, -2))
        val slot = FrameLayout(this)
        box.addView(slot, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(20) })
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as EmptyRow
            text.text = r.message
            slot.removeAllViews()
            if (r.button != null) slot.addView(ui.button(r.button, true) { r.action?.invoke() })
        }
    }

    private fun note(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.background = ui.surface(22f)
        box.setPadding(ui.dp(18), ui.dp(12), ui.dp(8), ui.dp(12))
        val icon = ui.icon(R.drawable.tracker_sparkle, ui.accent, 22)
        box.addView(icon, LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)).apply { marginEnd = ui.dp(14) })
        val text = ui.text(14f, ui.secondary, ui.regular, 0)
        text.setLineSpacing(ui.dp(2).toFloat(), 1f)
        box.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        val button = ui.link("") {}
        box.addView(button, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.dp(8) })
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as NoteRow
            icon.visibility = if (r.icon != 0) View.VISIBLE else View.GONE
            if (r.icon != 0) icon.setImageResource(r.icon)
            text.text = r.text
            button.text = r.button
            button.visibility = if (r.button != null) View.VISIBLE else View.GONE
            button.setOnClickListener { r.action?.invoke() }
        }
    }

    private fun loading(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(0, ui.dp(32), 0, ui.dp(32))
        val spinner = android.widget.ProgressBar(this)
        spinner.indeterminateTintList = ColorStateList.valueOf(ui.accent)
        box.addView(spinner, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)))
        val text = ui.text(14f, ui.secondary, ui.regular, 2)
        text.gravity = Gravity.CENTER
        box.addView(text, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(14) })
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as LoadingRow
            text.text = r.text
            text.visibility = if (r.text == null) View.GONE else View.VISIBLE
        }
    }

    private fun month(): Holder {
        val view = MonthView(this, ui)
        val box = FrameLayout(this)
        box.background = ui.surface(24f)
        box.setPadding(ui.dp(8), ui.dp(12), ui.dp(8), ui.dp(8))
        box.addView(view, FrameLayout.LayoutParams(-1, -2))
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as MonthRow
            view.set(r.month, r.marks, r.selected) { day ->
                selectedDay = if (day == selectedDay) 0 else day
                rebuild()
            }
        }
    }

    /** Spaces around the rows: margins at the sides, even gaps between columns. */
    private inner class Spacing : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val position = parent.getChildAdapterPosition(view)
            val row = adapter.rows.getOrNull(position) ?: return
            val m = margin()
            val left = m + insetLeft
            val right = m + insetRight
            if (row.span == Span.FULL) {
                if (row is StickyRow || row is SpaceRow) return
                outRect.left = left
                outRect.right = right
                if (row is NoteRow || row is AskRow || row is MonthRow) outRect.bottom = ui.dp(12)
                return
            }
            val params = view.layoutParams as GridLayoutManager.LayoutParams
            val n = columns(row.span)
            val gap = ui.dp(GAP)
            val column = if (params.spanSize > 0) params.spanIndex / params.spanSize else 0
            // (each column's share of the margins and gaps, so all are as wide)
            val share = (left + right + (n - 1) * gap) / n.toFloat()
            val l = left + column * (gap - share)
            outRect.left = Math.round(l)
            outRect.right = Math.round(share - l)
            outRect.bottom = if (row.span == Span.POSTER) ui.dp(18) else gap
        }
    }

    companion object {
        /** The tab to open on. */
        const val EXTRA_TAB = "tab"
        const val TAB_SHOWS = 0
        const val TAB_MOVIES = 1
        const val TAB_CALENDAR = 2
        const val TAB_SEARCH = 3
        const val TAB_FILES = 4
        private const val REQUEST_IMPORT = 1
        private const val REQUEST_EXPORT = 2
        private const val HEADER = 78
        private const val BAR = 64
        private const val GAP = 12
    }
}
