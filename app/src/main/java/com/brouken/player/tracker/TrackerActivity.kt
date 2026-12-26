package com.brouken.player.tracker

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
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
import android.view.MotionEvent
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
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.brouken.player.AppLanguage
import com.brouken.player.FilesActivity
import com.brouken.player.R
import com.brouken.player.SettingsActivity
import com.brouken.player.Updater
import com.brouken.player.info.TitleLookup
import java.util.Calendar

/**
 * Prism Player's front page: the shows and movies being followed (Sofa Time's and TV Time's job), in
 * Samsung's One UI look, with glass bars. The player's own start page (files, the network) is a tab away.
 */
class TrackerActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var list: RecyclerView
    private lateinit var grid: GridLayoutManager
    private val adapter = Rows()
    private lateinit var topGlass: GlassPanel
    private lateinit var topRow: LinearLayout
    private lateinit var smallTitle: TextView
    private lateinit var sticky: FrameLayout
    private lateinit var nav: GlassPanel
    private val navItems = ArrayList<View>()
    private var snack: GlassPanel? = null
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

    private var insetTop = 0
    private var insetBottom = 0
    private var insetLeft = 0
    private var insetRight = 0
    private var stickyHeight = 0
    private var headerHeight = 0
    private var posterCols = 3
    private var cardCols = 1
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
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        TrackerStore.init(this)
        TitleLookup.init(this)
        savedInstanceState?.let {
            tab = it.getInt("tab", tab)
            showSegment = it.getInt("shows", 0)
            movieSegment = it.getInt("movies", 0)
            searchKind = it.getInt("kind", 0)
            query = it.getString("query", "") ?: ""
            month.timeInMillis = it.getLong("month", month.timeInMillis)
        }
        edgeToEdge()

        root = FrameLayout(this)
        root.setBackgroundColor(ui.page)

        grid = GridLayoutManager(this, 1)
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = when (adapter.rows.getOrNull(position)?.span) {
                Span.CARD -> posterCols
                Span.POSTER -> cardCols
                else -> grid.spanCount
            }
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
                columns()
                list.post { rebuild() }
            }
            placeChrome()
        }
        root.addView(list, FrameLayout.LayoutParams(-1, -1))

        topGlass = GlassPanel(ui, list, 0f, false)
        topGlass.glass = 0f
        root.addView(topGlass, FrameLayout.LayoutParams(-1, ui.dp(56)))

        topRow = LinearLayout(this)
        topRow.orientation = LinearLayout.HORIZONTAL
        topRow.gravity = Gravity.CENTER_VERTICAL
        smallTitle = ui.text(19f, ui.text, ui.semibold)
        smallTitle.alpha = 0f
        topRow.addView(smallTitle, LinearLayout.LayoutParams(0, -2, 1f))
        topRow.addView(ui.iconButton(R.drawable.tracker_more, getString(R.string.tracker_more)) { menu(it) })
        root.addView(topRow, FrameLayout.LayoutParams(-1, ui.dp(56)))

        sticky = FrameLayout(this)
        root.addView(sticky, FrameLayout.LayoutParams(-1, ui.dp(56), Gravity.TOP))

        nav = GlassPanel(ui, list, 32f, true)
        buildNav()
        root.addView(nav, FrameLayout.LayoutParams(ui.dp(480), ui.dp(66), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        root.setOnApplyWindowInsetsListener { _, insets ->
            readInsets(insets)
            layoutChrome()
            insets
        }
        setContentView(root)
        TrackerStore.addListener(listener)
        showTab(tab, false)
    }

    override fun onResume() {
        super.onResume()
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

    private val back: Any? = if (Build.VERSION.SDK_INT >= 33) android.window.OnBackInvokedCallback { showTab(TAB_SHOWS, true) } else null
    private var backRegistered = false

    /** Back goes to the first tab, then leaves. */
    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = tab != TAB_SHOWS
        if (want == backRegistered) return
        backRegistered = want
        val callback = back as android.window.OnBackInvokedCallback
        if (want) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tab != TAB_SHOWS) {
            showTab(TAB_SHOWS, true)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ---- The window

    private fun edgeToEdge() {
        val window = window
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(ui.page))
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val light = if (ui.night) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.decorView.windowInsetsController?.setSystemBarsAppearance(light, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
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

    private fun layoutChrome() {
        val bar = ui.dp(56)
        if (builtWidth > 0) columns()
        topRow.layoutParams = (topRow.layoutParams as FrameLayout.LayoutParams).apply { height = insetTop + bar }
        topRow.setPadding(margin() + insetLeft, insetTop, margin() - ui.dp(12) + insetRight, 0)
        topGlass.layoutParams = (topGlass.layoutParams as FrameLayout.LayoutParams).apply { height = insetTop + bar + stickyHeight }
        sticky.layoutParams = (sticky.layoutParams as FrameLayout.LayoutParams).apply { height = stickyHeight }
        val width = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        nav.layoutParams = (nav.layoutParams as FrameLayout.LayoutParams).apply {
            this.width = minOf(width - ui.dp(32) - insetLeft - insetRight, ui.dp(520))
            bottomMargin = insetBottom + ui.dp(14)
        }
        snack?.let { s ->
            s.layoutParams = (s.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = insetBottom + ui.dp(14 + 66 + 12) }
        }
        list.setPadding(0, insetTop + bar, 0, 0)
        val height = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val landscape = width > height
        val header = if (landscape) ui.dp(104) else (height * 0.24f).toInt().coerceIn(ui.dp(128), ui.dp(232))
        if (header != headerHeight) {
            headerHeight = header
            rebuild()
        }
        placeChrome()
    }

    private fun columns() {
        val usable = builtWidth / ui.density - 2 * (margin() + maxOf(insetLeft, insetRight)) / ui.density
        posterCols = maxOf(3, ((usable + 14) / (118 + 14)).toInt())
        cardCols = maxOf(1, ((usable + 14) / (330 + 14)).toInt())
        grid.spanCount = posterCols * cardCols
    }

    /** The tabs ride with the page until they reach the top bar, then stay; the glass shows once something's under it. */
    private fun placeChrome() {
        val bar = insetTop + ui.dp(56)
        val stickyIndex = adapter.rows.indexOfFirst { it is StickyRow }
        var y = bar
        if (stickyIndex >= 0) {
            val holder = list.findViewHolderForAdapterPosition(stickyIndex)
            if (holder != null) {
                y = maxOf(bar, holder.itemView.top)
            } else if (grid.findFirstVisibleItemPosition() in 0 until stickyIndex) {
                y = root.height
            }
        }
        sticky.translationY = y.toFloat()
        val stuck = y <= bar
        val scrolled = list.computeVerticalScrollOffset()
        topGlass.glass = scrolled / ui.dp(20f).toFloat()
        topGlass.glassBottom = if (stuck && stickyHeight > 0) bar + stickyHeight else bar
        val headerHolder = list.findViewHolderForAdapterPosition(0)
        val fade = if (headerHeight > 0) (scrolled / (headerHeight * 0.6f)).coerceIn(0f, 1f) else 1f
        headerHolder?.itemView?.alpha = 1f - fade
        smallTitle.alpha = ((scrolled - headerHeight * 0.55f) / (headerHeight * 0.3f)).coerceIn(0f, 1f)
    }

    // ---- The bottom bar

    private fun buildNav() {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        val items = listOf(
            R.drawable.tracker_tv to R.string.tracker_tab_shows,
            R.drawable.tracker_movie to R.string.tracker_tab_movies,
            R.drawable.tracker_calendar to R.string.tracker_tab_calendar,
            R.drawable.tracker_search to R.string.tracker_tab_search,
            R.drawable.tracker_folder to R.string.tracker_tab_files,
        )
        items.forEachIndexed { index, (icon, label) ->
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val image = ui.icon(icon, ui.secondary, 24)
            image.layoutParams = LinearLayout.LayoutParams(ui.dp(24), ui.dp(24))
            item.addView(image)
            val text = ui.text(11.5f, ui.secondary, ui.medium)
            text.text = getString(label)
            text.gravity = Gravity.CENTER
            item.addView(text, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(3) })
            ui.pressable(item, null, 26f)
            item.contentDescription = getString(label)
            item.setOnClickListener {
                if (index == TAB_FILES) {
                    startActivity(Intent(this, FilesActivity::class.java))
                } else if (index == tab) {
                    list.smoothScrollToPosition(0)
                } else {
                    showTab(index, true)
                }
            }
            navItems += item
            row.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        nav.addView(row, FrameLayout.LayoutParams(-1, -1))
    }

    private fun styleNav() {
        navItems.forEachIndexed { index, item ->
            val chosen = index == tab
            val color = if (chosen) ui.accent else ui.secondary
            val group = item as LinearLayout
            (group.getChildAt(0) as ImageView).imageTintList = android.content.res.ColorStateList.valueOf(color)
            (group.getChildAt(1) as TextView).apply {
                setTextColor(color)
                typeface = if (chosen) ui.bold else ui.medium
            }
            ui.pressable(item, if (chosen) ui.rounded(if (ui.night) 0x29FFFFFF else 0x14000000, 26f) else null, 26f)
        }
    }

    // ---- Tabs

    private fun showTab(index: Int, user: Boolean) {
        tab = index
        styleNav()
        updateBack()
        smallTitle.text = getString(when (tab) {
            TAB_MOVIES -> R.string.tracker_tab_movies
            TAB_CALENDAR -> R.string.tracker_tab_calendar
            TAB_SEARCH -> R.string.tracker_tab_search
            else -> R.string.tracker_tab_shows
        })
        sticky.removeAllViews()
        stickyHeight = ui.dp(60)
        val content: View = when (tab) {
            TAB_SHOWS -> ui.segments(listOf(getString(R.string.tracker_watching), getString(R.string.tracker_upcoming),
                getString(R.string.tracker_watchlist), getString(R.string.tracker_completed), getString(R.string.tracker_stopped)),
                showSegment) { showSegment = it; rebuild(); list.scrollToPosition(0) }
            TAB_MOVIES -> ui.segments(listOf(getString(R.string.tracker_watchlist), getString(R.string.tracker_upcoming),
                getString(R.string.tracker_watched)), movieSegment) { movieSegment = it; rebuild(); list.scrollToPosition(0) }
            TAB_CALENDAR -> monthBar()
            else -> {
                stickyHeight = ui.dp(60 + 52)
                searchBar(user)
            }
        }
        val frame = FrameLayout(this)
        val maxWidth = ui.dp(if (tab == TAB_SEARCH) 720 else 620)
        frame.addView(content, FrameLayout.LayoutParams(-1, if (tab == TAB_SEARCH) -1 else ui.dp(42), Gravity.CENTER).apply {
            if (tab == TAB_SEARCH) {
                topMargin = ui.dp(6)
                bottomMargin = ui.dp(8)
            }
        })
        sticky.addView(frame, FrameLayout.LayoutParams(-1, -1).apply {
            val side = margin()
            leftMargin = side + insetLeft
            rightMargin = side + insetRight
        })
        frame.addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
            val p = (v.layoutParams as FrameLayout.LayoutParams)
            val extra = maxOf(0, (r - l) - maxWidth) / 2
            if (extra > 0 && p.width == -1) {
                p.width = maxWidth
                p.gravity = Gravity.CENTER_HORIZONTAL
                v.post { v.layoutParams = p }
            }
        }
        layoutChrome()
        if (tab != TAB_SEARCH) hideKeyboard()
        list.scrollToPosition(0)
        load()
        rebuild()
    }

    private fun monthBar(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(ui.iconButton(R.drawable.tracker_chevron_left, getString(R.string.tracker_previous_month)) { moveMonth(-1) })
        val label = ui.text(18f, ui.text, ui.semibold)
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
        rebuild()
        list.scrollToPosition(0)
    }

    private fun searchBar(focus: Boolean): View {
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        val field = LinearLayout(this)
        field.orientation = LinearLayout.HORIZONTAL
        field.gravity = Gravity.CENTER_VERTICAL
        field.background = ui.rounded(ui.raised, 24f)
        field.setPadding(ui.dp(14), 0, ui.dp(4), 0)
        field.addView(ui.icon(R.drawable.tracker_search, ui.secondary, 22))
        val edit = EditText(this)
        edit.background = null
        edit.hint = getString(R.string.tracker_search_hint)
        edit.setHintTextColor(ui.secondary)
        edit.setTextColor(ui.text)
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        edit.isSingleLine = true
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        edit.imeOptions = EditorInfo.IME_ACTION_SEARCH
        edit.setText(query)
        edit.setSelection(query.length)
        edit.setPadding(ui.dp(10), 0, ui.dp(4), 0)
        field.addView(edit, LinearLayout.LayoutParams(0, -1, 1f))
        val clear = ui.iconButton(R.drawable.tracker_close, getString(R.string.tracker_clear), ui.secondary) { edit.setText("") }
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
        column.addView(field, LinearLayout.LayoutParams(-1, ui.dp(48)))
        val kinds = ui.segments(listOf(getString(R.string.tracker_all), getString(R.string.tracker_tab_movies),
            getString(R.string.tracker_tv), getString(R.string.tracker_anime)), searchKind) {
            searchKind = it
            search()
        }
        column.addView(kinds, LinearLayout.LayoutParams(-1, ui.dp(42)).apply { topMargin = ui.dp(10) })
        if (focus && query.isEmpty()) {
            edit.post {
                edit.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(edit, 0)
            }
        }
        return column
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)
    }

    // ---- Data

    private fun load() {
        if (snapshot == null) {
            TrackerStore.snapshot { s ->
                snapshot = s
                rebuild()
            }
        }
        if (tab == TAB_CALENDAR && calendar == null) loadCalendar()
        if (tab == TAB_SEARCH && results == null && query.isNotEmpty() && !searching) search()
    }

    private fun loadCalendar() {
        run {
            val first = calendar == null
            val start = month.clone() as Calendar
            val end = (month.clone() as Calendar).apply { add(Calendar.MONTH, 1); add(Calendar.DAY_OF_MONTH, -1) }
            val from = Dates.iso(start)
            val to = Dates.iso(end)
            TrackerStore.run({ CalendarData(from, TrackerStore.airing(from, to), TrackerStore.releasing(from, to)) }) { data ->
                if (data.from == Dates.iso(month)) {
                    calendar = data
                    rebuild()
                    if (first) scrollToToday()
                }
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
            rebuild()
            return
        }
        searching = true
        rebuild()
        Library.net.execute {
            val found = try {
                TrackerOnline.search(this, text, kind).map { Found(it.title, TrackerOnline.libraryId(it.title)) }
            } catch (_: Exception) {
                emptyList()
            }
            main.post {
                if (generation == searchGeneration && !isDestroyed) {
                    results = found
                    searching = false
                    rebuild()
                }
            }
        }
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
        rows += SpaceRow("footer", insetBottom + ui.dp(14 + 66 + 24))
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
                    s.upNext.forEach { rows += ShowCardRow(it, false) }
                }
                if (week.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_this_week), null, getString(R.string.tracker_see_all)) {
                        ((sticky.getChildAt(0) as? ViewGroup)?.getChildAt(0) as? Segments)?.select(1, true)
                    }
                    week.take(cardCols * 2).forEach { rows += airingRow(it) }
                }
                if (s.stale.isNotEmpty()) {
                    rows += SectionRow(getString(R.string.tracker_not_in_a_while), s.stale.size.toString())
                    s.stale.forEach { rows += ShowCardRow(it, true) }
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

    private fun calendarRows(rows: MutableList<Row>) {
        val data = calendar
        if (data == null) {
            rows += LoadingRow()
            return
        }
        val byDay = HashMap<Int, MutableList<Row>>()
        val counts = HashMap<Int, IntArray>()
        for (a in data.airing) {
            val day = Dates.parse(a.episode.airDate)?.get(Calendar.DAY_OF_MONTH) ?: continue
            byDay.getOrPut(day) { ArrayList() } += AiringRow("cal:${a.title.id}:${a.episode.season}:${a.episode.number}", a.title,
                episodeLine(a.episode), null, null, false, a.watched, true)
            counts.getOrPut(day) { IntArray(2) }[0]++
        }
        for (m in data.movies) {
            val day = Dates.parse(m.releaseDate)?.get(Calendar.DAY_OF_MONTH) ?: continue
            byDay.getOrPut(day) { ArrayList() } += AiringRow("cal:${m.id}", m, getString(R.string.tracker_movie_release), null, null, true, null, true)
            counts.getOrPut(day) { IntArray(2) }[1]++
        }
        rows += MonthRow(month.clone() as Calendar, counts, selectedDay)
        if (byDay.isEmpty()) {
            rows += EmptyRow(getString(R.string.tracker_empty_month))
            return
        }
        for (day in byDay.keys.sorted()) {
            val date = (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, day) }
            val iso = Dates.iso(date)
            val relative = Dates.daysFromToday(iso)
            rows += DayRow(day, Dates.day(iso), if (relative != null && relative in -1..1) Dates.relative(this, iso) else null, relative == 0)
            rows += byDay[day]!!
        }
    }

    private fun scrollToToday() {
        val now = Calendar.getInstance()
        if (now.get(Calendar.YEAR) != month.get(Calendar.YEAR) || now.get(Calendar.MONTH) != month.get(Calendar.MONTH)) return
        scrollToDay(now.get(Calendar.DAY_OF_MONTH), false)
    }

    private fun scrollToDay(day: Int, exact: Boolean) {
        val index = adapter.rows.indexOfFirst { it is DayRow && (if (exact) it.day == day else it.day >= day) }
        if (index < 0) return
        list.post { grid.scrollToPositionWithOffset(index, insetTop + ui.dp(56) + stickyHeight + ui.dp(4) - list.paddingTop) }
    }

    private fun searchRows(rows: MutableList<Row>) {
        if (TrackerOnline.tmdbKey(this).isEmpty()) {
            rows += NoteRow(getString(R.string.tracker_tmdb_note), getString(R.string.tracker_add_key)) { openKeys() }
        }
        val found = results
        when {
            query.isEmpty() -> rows += EmptyRow(getString(R.string.tracker_search_empty))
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

    /** A long press on a poster: what can be done with it, without opening it. */
    private fun quickMenu(anchor: View, row: PosterRow) {
        val id = row.libraryId
        val title = row.title
        val popup = PopupMenu(this, anchor)
        val m = popup.menu
        if (id == null) {
            m.add(0, 1, 0, R.string.tracker_add_watchlist)
            if (!title.isShow) m.add(0, 2, 0, R.string.tracker_mark_watched)
        } else if (title.isShow) {
            m.add(0, 3, 0, R.string.tracker_move_watchlist)
            m.add(0, 4, 0, R.string.tracker_stop_watching)
            m.add(0, 5, 0, R.string.tracker_put_on_hold)
            m.add(0, 9, 0, R.string.tracker_remove)
        } else {
            m.add(0, 2, 0, R.string.tracker_mark_watched)
            m.add(0, 3, 0, R.string.tracker_move_watchlist)
            m.add(0, 9, 0, R.string.tracker_remove)
        }
        val added: (String) -> Unit = { if (tab == TAB_SEARCH) search() }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> Library.add(this, title, TrackerStore.WATCHLIST, 0L, added)
                2 -> if (id == null) Library.add(this, title, TrackerStore.WATCHED, System.currentTimeMillis(), added)
                    else Library.setList(id, TrackerStore.WATCHED, System.currentTimeMillis())
                3 -> Library.setList(id!!, if (title.isShow) TrackerStore.TRACKING else TrackerStore.WATCHLIST)
                4 -> Library.setList(id!!, TrackerStore.DROPPED)
                5 -> Library.setList(id!!, TrackerStore.HOLD)
                9 -> confirmRemove(title.title) { Library.remove(id!!) }
            }
            true
        }
        popup.show()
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
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, R.string.tracker_import)
        popup.menu.add(0, 2, 0, R.string.tracker_export)
        popup.menu.add(0, 3, 0, R.string.tracker_refresh)
        popup.menu.add(0, 4, 0, R.string.tracker_keys)
        popup.menu.add(0, 5, 0, R.string.tracker_player_settings)
        popup.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> pickImport()
                2 -> pickExport()
                3 -> if (TrackerOnline.tmdbKey(this).isEmpty()) askForKey() else refreshFromDatabases(true)
                4 -> openKeys()
                5 -> startActivity(Intent(this, SettingsActivity::class.java))
            }
            true
        }
        popup.show()
    }

    private fun askForKey() {
        AlertDialog.Builder(this)
            .setTitle(R.string.tracker_key_needed)
            .setMessage(R.string.tracker_tmdb_note)
            .setPositiveButton(R.string.tracker_add_key) { _, _ -> openKeys() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openKeys() {
        startActivity(Intent(this, SettingsActivity::class.java).putExtra("scrollTo", "tmdbKey"))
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
            if (!isDestroyed) progress.dismiss()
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
        val panel = GlassPanel(ui, list, 24f, true)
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
        root.addView(panel, FrameLayout.LayoutParams(width, ui.dp(52), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = insetBottom + ui.dp(14 + 66 + 12)
        })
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

    private enum class Span { FULL, CARD, POSTER }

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

    private class SectionRow(val title: String, val count: String?, val action: String? = null, val onAction: (() -> Unit)? = null) :
        Row("section:$title", 2) {
        override fun same(other: Row) = other is SectionRow && other.title == title && other.count == count
    }

    private class ShowCardRow(val show: ShowSummary, val faded: Boolean) : Row("show:${show.entry.title.id}", 3, Span.CARD) {
        override fun same(other: Row) = other is ShowCardRow && other.show == show && other.faded == faded
    }

    private class AiringRow(key: String, val title: Title, val line: String, val date: String?, val relative: String?,
                            val highlight: Boolean, val watched: Boolean?, val compact: Boolean = false) : Row(key, 4, Span.CARD) {
        override fun same(other: Row) = other is AiringRow && other.title == title && other.line == line && other.date == date &&
            other.relative == relative && other.watched == watched && other.compact == compact
    }

    private class PosterRow(val title: Title, val line: String?, val badge: String?, val libraryId: String?, val found: Title? = null,
                            key: String = "poster:${libraryId ?: title.id}") : Row(key, 5, Span.POSTER) {
        override fun same(other: Row) = other is PosterRow && other.title == title && other.line == line && other.badge == badge &&
            other.libraryId == libraryId
    }

    private class EmptyRow(val message: String, val button: String? = null, val action: (() -> Unit)? = null) : Row("empty", 6) {
        override fun same(other: Row) = other is EmptyRow && other.message == message && other.button == button
    }

    private class MonthRow(val month: Calendar, val counts: Map<Int, IntArray>, val selected: Int) : Row("month", 7)

    private class DayRow(val day: Int, val label: String, val relative: String?, val today: Boolean) : Row("day:$day", 8) {
        override fun same(other: Row) = other is DayRow && other.day == day && other.label == label && other.relative == relative
    }

    private class NoteRow(val text: String, val button: String?, val action: (() -> Unit)?) : Row("note", 9) {
        override fun same(other: Row) = other is NoteRow && other.text == text
    }

    private class LoadingRow : Row("loading", 10) {
        override fun same(other: Row) = other is LoadingRow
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
            3 -> showCard()
            4 -> airing()
            5 -> poster()
            6 -> empty()
            7 -> month()
            8 -> day()
            9 -> note()
            else -> loading()
        }

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(rows[position])
    }

    private fun lp(height: Int = -2) = RecyclerView.LayoutParams(-1, height)

    private fun header(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.BOTTOM
        box.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(18))
        val title = ui.text(34f, ui.text, ui.bold)
        val sub = ui.text(14.5f, ui.secondary, ui.regular, 2)
        box.addView(title)
        box.addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        box.layoutParams = lp(headerHeight)
        return Holder(box) { row ->
            row as HeaderRow
            box.layoutParams = box.layoutParams.apply { height = headerHeight }
            title.text = row.title
            sub.text = row.subtitle
            sub.visibility = if (row.subtitle.isEmpty()) View.GONE else View.VISIBLE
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
        box.setPadding(ui.dp(6), ui.dp(18), 0, ui.dp(8))
        val title = ui.text(17f, ui.text, ui.bold)
        val count = ui.text(15f, ui.secondary, ui.medium)
        box.addView(title)
        box.addView(count, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.dp(8) })
        box.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val action = ui.link("") {}
        box.addView(action)
        box.layoutParams = lp()
        return Holder(box) { row ->
            row as SectionRow
            title.text = row.title
            count.text = row.count ?: ""
            action.visibility = if (row.action != null) View.VISIBLE else View.GONE
            action.text = row.action
            action.setOnClickListener { row.onAction?.invoke() }
        }
    }

    private fun showCard(): Holder {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        ui.pressable(card, ui.rounded(ui.card, 22f))
        ui.clip(card, 22f)
        val frame = AspectFrame(this, 16f / 9f)
        frame.setBackgroundColor(ui.raised)
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        val badge = ui.badge("", ui.onAccent, ui.accent)
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(ui.dp(12), ui.dp(12), 0, 0)
        })
        card.addView(frame, LinearLayout.LayoutParams(-1, -2))
        val body = LinearLayout(this)
        body.orientation = LinearLayout.HORIZONTAL
        body.gravity = Gravity.CENTER_VERTICAL
        body.setPadding(ui.dp(16), ui.dp(12), ui.dp(10), ui.dp(4))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val name = ui.text(16f, ui.text, ui.semibold)
        val episode = ui.text(14f, ui.secondary, ui.regular)
        val left = ui.text(12.5f, ui.tertiary, ui.regular)
        texts.addView(name)
        texts.addView(episode, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })
        texts.addView(left, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })
        body.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val check = ui.checkCircle(false, 44)
        check.contentDescription = getString(R.string.tracker_mark_watched)
        body.addView(check)
        card.addView(body, LinearLayout.LayoutParams(-1, -2))
        val bar = ui.progress(0f)
        card.addView(bar, LinearLayout.LayoutParams(-1, ui.dp(4)).apply { setMargins(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16)) })
        card.layoutParams = lp()
        return Holder(card) { row ->
            row as ShowCardRow
            val s = row.show
            val t = s.entry.title
            val next = s.next
            Posters.load(image, next?.still ?: TrackerOnline.backdrop(t) ?: t.poster, "w780", ui.dp(360), Color.TRANSPARENT)
            name.text = t.title
            episode.text = if (next != null) episodeLine(next) else ""
            val parts = ArrayList<String>()
            parts += resources.getQuantityString(R.plurals.tracker_left, s.left, s.left)
            // (how long it takes, or how long it's been)
            if (row.faded && s.lastWatchedAt > 0) parts += getString(R.string.tracker_last_watched, Dates.ago(this, s.lastWatchedAt))
            else Dates.duration(this, s.minutesLeft).takeIf { it.isNotEmpty() }?.let { parts += it }
            left.text = parts.joinToString(" · ")
            val fresh = next?.airDate?.let { Dates.daysFromToday(it) }?.let { it in -7..0 } == true
            badge.text = getString(R.string.tracker_new)
            badge.visibility = if (fresh) View.VISIBLE else View.GONE
            bar.value = if (s.aired > 0) s.watched / s.aired.toFloat() else 0f
            check.setOnClickListener { markNext(s) }
            card.setOnClickListener { open(t.id, null) }
        }
    }

    private fun airing(): Holder {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(12), ui.dp(12), ui.dp(16), ui.dp(12))
        ui.pressable(row, ui.rounded(ui.card, 20f), 20f)
        val poster = ImageView(this)
        poster.scaleType = ImageView.ScaleType.CENTER_CROP
        poster.background = ui.rounded(ui.raised, 10f)
        ui.clip(poster, 10f)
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
        date.gravity = Gravity.END
        val relative = ui.text(12.5f, ui.secondary, ui.regular)
        relative.gravity = Gravity.END
        right.addView(date, LinearLayout.LayoutParams(-2, -2))
        right.addView(relative, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })
        row.addView(right)
        val check = ui.checkCircle(true, 30)
        check.isClickable = false
        row.addView(check, LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)).apply { marginStart = ui.dp(10) })
        row.layoutParams = lp()
        return Holder(row) { r ->
            r as AiringRow
            Posters.load(poster, TrackerOnline.poster(r.title), "w154", ui.dp(46), ui.raised)
            name.text = r.title.title
            line.text = r.line
            right.visibility = if (r.compact) View.GONE else View.VISIBLE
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
        frame.background = ui.rounded(ui.raised, 14f)
        ui.clip(frame, 14f)
        val fallback = ui.text(13f, ui.secondary, ui.medium, 4)
        fallback.gravity = Gravity.CENTER
        fallback.setPadding(ui.dp(10), 0, ui.dp(10), 0)
        frame.addView(fallback, FrameLayout.LayoutParams(-1, -1))
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(image, FrameLayout.LayoutParams(-1, -1))
        val badge = ui.badge("", ui.onAccent, 0xCC000000.toInt())
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(ui.dp(8), 0, 0, ui.dp(8))
        })
        cell.addView(frame, LinearLayout.LayoutParams(-1, -2))
        val name = ui.text(13.5f, ui.text, ui.medium, 2)
        val line = ui.text(12f, ui.secondary, ui.regular)
        cell.addView(name, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(2), ui.dp(8), ui.dp(2), 0) })
        cell.addView(line, LinearLayout.LayoutParams(-1, -2).apply { setMargins(ui.dp(2), ui.dp(3), ui.dp(2), 0) })
        ui.pressable(frame, ui.rounded(ui.raised, 14f), 14f)
        cell.layoutParams = lp()
        return Holder(cell) { r ->
            r as PosterRow
            fallback.text = r.title.title
            Posters.load(image, TrackerOnline.poster(r.title), "w342", ui.dp(160), Color.TRANSPARENT)
            name.text = r.title.title
            line.text = r.line ?: ""
            line.visibility = if (r.line.isNullOrEmpty()) View.GONE else View.VISIBLE
            badge.text = r.badge ?: ""
            badge.visibility = if (r.badge.isNullOrEmpty()) View.GONE else View.VISIBLE
            frame.setOnClickListener { open(r.libraryId, r.found ?: if (r.libraryId == null) r.title else null) }
            frame.setOnLongClickListener {
                quickMenu(it, r)
                true
            }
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
        val button = ui.button("", true) {}
        box.addView(button, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(20) })
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as EmptyRow
            text.text = r.message
            button.visibility = if (r.button != null) View.VISIBLE else View.GONE
            button.text = r.button
            button.setOnClickListener { r.action?.invoke() }
        }
    }

    private fun note(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = ui.rounded(ui.card, 22f)
        box.setPadding(ui.dp(20), ui.dp(16), ui.dp(12), ui.dp(8))
        val text = ui.text(14f, ui.secondary, ui.regular, 0)
        box.addView(text, LinearLayout.LayoutParams(-1, -2).apply { marginEnd = ui.dp(8) })
        val button = ui.link("") {}
        box.addView(button, LinearLayout.LayoutParams(-2, -2, ).apply { gravity = Gravity.END; topMargin = ui.dp(4) })
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as NoteRow
            text.text = r.text
            button.text = r.button
            button.visibility = if (r.button != null) View.VISIBLE else View.GONE
            button.setOnClickListener { r.action?.invoke() }
        }
    }

    private fun loading(): Holder {
        val box = FrameLayout(this)
        box.setPadding(0, ui.dp(48), 0, ui.dp(48))
        val spinner = android.widget.ProgressBar(this)
        spinner.indeterminateTintList = android.content.res.ColorStateList.valueOf(ui.accent)
        box.addView(spinner, FrameLayout.LayoutParams(ui.dp(36), ui.dp(36), Gravity.CENTER))
        box.layoutParams = lp()
        return Holder(box) {}
    }

    private fun day(): Holder {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(ui.dp(6), ui.dp(20), ui.dp(6), ui.dp(8))
        val label = ui.text(16f, ui.text, ui.bold)
        val relative = ui.badge("")
        box.addView(label)
        box.addView(relative, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.dp(10) })
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as DayRow
            label.text = r.label
            label.setTextColor(if (r.today) ui.accent else ui.text)
            relative.text = r.relative ?: ""
            relative.visibility = if (r.relative != null) View.VISIBLE else View.GONE
        }
    }

    private fun month(): Holder {
        val view = MonthView(this, ui)
        val box = FrameLayout(this)
        box.background = ui.rounded(ui.card, 24f)
        box.setPadding(ui.dp(8), ui.dp(12), ui.dp(8), ui.dp(10))
        box.addView(view, FrameLayout.LayoutParams(-1, -2))
        box.layoutParams = lp()
        return Holder(box) { r ->
            r as MonthRow
            view.set(r.month, r.counts, r.selected) { day ->
                selectedDay = day
                view.selected = day
                view.invalidate()
                scrollToDay(day, false)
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
            when (row.span) {
                Span.FULL -> {
                    if (row is StickyRow || row is SpaceRow) return
                    outRect.left = left
                    outRect.right = right
                }
                else -> {
                    val params = view.layoutParams as GridLayoutManager.LayoutParams
                    val n = if (row.span == Span.CARD) cardCols else posterCols
                    val gap = ui.dp(if (row.span == Span.CARD) 14 else 14)
                    val column = if (params.spanSize > 0) params.spanIndex / params.spanSize else 0
                    // (each column's share of the margins and gaps, so all are as wide)
                    val share = (left + right + (n - 1) * gap) / n.toFloat()
                    val l = left + column * (gap - share)
                    outRect.left = l.toInt()
                    outRect.right = (share - l).toInt()
                    outRect.bottom = ui.dp(if (row.span == Span.CARD) 14 else 20)
                }
            }
        }
    }

    companion object {
        const val TAB_SHOWS = 0
        const val TAB_MOVIES = 1
        const val TAB_CALENDAR = 2
        const val TAB_SEARCH = 3
        const val TAB_FILES = 4
        private const val REQUEST_IMPORT = 1
        private const val REQUEST_EXPORT = 2
    }
}

/** A frame as wide as it's given, and as tall as its [ratio] (width / height) makes it. */
class AspectFrame(context: Context, private val ratio: Float) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (width / ratio).toInt()
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}

/** A month: the days in a grid, today ringed, a dot for each day with something on (episodes blue, movies amber). */
class MonthView(context: Context, private val ui: Ui) : View(context) {

    private var month: Calendar = Calendar.getInstance()
    private var counts: Map<Int, IntArray> = emptyMap()
    var selected = 0
    private var onPick: (Int) -> Unit = {}
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private val weekdays: List<String>
    private val firstDay = Calendar.getInstance().firstDayOfWeek

    init {
        val symbols = java.text.DateFormatSymbols.getInstance()
        val short = symbols.shortWeekdays
        weekdays = (0 until 7).map { short[(firstDay - 1 + it) % 7 + 1].take(3) }
    }

    fun set(month: Calendar, counts: Map<Int, IntArray>, selected: Int, onPick: (Int) -> Unit) {
        this.month = month
        this.counts = counts
        this.selected = selected
        this.onPick = onPick
        requestLayout()
        invalidate()
    }

    private fun weeks(): Int {
        val lead = lead()
        val days = month.getActualMaximum(Calendar.DAY_OF_MONTH)
        return (lead + days + 6) / 7
    }

    private fun lead() = (month.get(Calendar.DAY_OF_WEEK) - firstDay + 7) % 7

    private fun cell(): Float = minOf(width / 7f * 0.82f, ui.dp(62).toFloat())

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val cell = minOf(width / 7f * 0.82f, ui.dp(62).toFloat())
        setMeasuredDimension(width, (ui.dp(28) + cell * weeks()).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width / 7f
        val cell = cell()
        textPaint.textSize = ui.dp(12).toFloat()
        textPaint.typeface = ui.medium
        textPaint.color = ui.secondary
        for (i in 0 until 7) canvas.drawText(weekdays[i], w * i + w / 2, ui.dp(16).toFloat(), textPaint)
        val now = Calendar.getInstance()
        val thisMonth = now.get(Calendar.YEAR) == month.get(Calendar.YEAR) && now.get(Calendar.MONTH) == month.get(Calendar.MONTH)
        val today = if (thisMonth) now.get(Calendar.DAY_OF_MONTH) else -1
        val lead = lead()
        val days = month.getActualMaximum(Calendar.DAY_OF_MONTH)
        textPaint.textSize = ui.dp(15).toFloat()
        for (d in 1..days) {
            val index = lead + d - 1
            val cx = w * (index % 7) + w / 2
            val top = ui.dp(28) + cell * (index / 7)
            val cy = top + cell * 0.42f
            val r = minOf(w, cell) * 0.34f
            when {
                d == today -> {
                    ring.style = Paint.Style.FILL
                    ring.color = ui.accent
                    canvas.drawCircle(cx, cy, r, ring)
                }
                d == selected -> {
                    ring.style = Paint.Style.STROKE
                    ring.strokeWidth = ui.dp(1.5f).toFloat()
                    ring.color = ui.accent
                    canvas.drawCircle(cx, cy, r, ring)
                }
            }
            val weekday = (firstDay - 1 + index % 7) % 7 + 1
            textPaint.typeface = if (d == today) ui.bold else ui.regular
            textPaint.color = when {
                d == today -> ui.onAccent
                weekday == Calendar.SUNDAY -> 0xFFE0533F.toInt()
                else -> ui.text
            }
            canvas.drawText(d.toString(), cx, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
            val c = counts[d] ?: continue
            val dots = ArrayList<Int>()
            repeat(minOf(c[0], 3)) { dots += ui.accent }
            repeat(minOf(c[1], 2)) { dots += ui.warn }
            val shown = dots.take(4)
            val spacing = ui.dp(7f).toFloat()
            var x = cx - spacing * (shown.size - 1) / 2
            val y = cy + r + ui.dp(6)
            for (color in shown) {
                dot.color = color
                canvas.drawCircle(x, y, ui.dp(2.4f).toFloat(), dot)
                x += spacing
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) return true
        if (event.action == MotionEvent.ACTION_UP) {
            val w = width / 7f
            val row = ((event.y - ui.dp(28)) / cell()).toInt()
            val column = (event.x / w).toInt().coerceIn(0, 6)
            val day = row * 7 + column - lead() + 1
            if (row >= 0 && day in 1..month.getActualMaximum(Calendar.DAY_OF_MONTH)) {
                playSoundEffect(android.view.SoundEffectConstants.CLICK)
                onPick(day)
            }
            return true
        }
        return super.onTouchEvent(event)
    }
}
