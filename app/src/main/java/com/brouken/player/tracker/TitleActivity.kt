package com.brouken.player.tracker

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.brouken.player.AppLanguage
import com.brouken.player.GlassDrawable
import com.brouken.player.R
import com.brouken.player.SettingsActivity
import com.brouken.player.info.TitleDetails
import com.brouken.player.info.TitleLookup

/**
 * A show or a movie: its picture, scores (IMDb, Rotten Tomatoes' critics and audience), where it is in the
 * library, and for a show its seasons with every episode to tick off.
 */
class TitleActivity : Activity() {

    private lateinit var ui: Ui
    private lateinit var root: FrameLayout
    private lateinit var scroll: ScrollView
    private lateinit var column: LinearLayout
    private lateinit var backdrop: ImageView
    private lateinit var backdropFrame: FrameLayout
    private lateinit var page: FrameLayout
    private lateinit var topFade: View
    private lateinit var topRow: LinearLayout
    private lateinit var titlePill: GlassPanel
    private lateinit var smallTitle: TextView
    private val backs = Backs(this)

    private lateinit var poster: ImageView
    private lateinit var name: TextView
    private lateinit var meta: TextView
    private lateinit var badges: LinearLayout
    private lateinit var head: LinearLayout
    private lateinit var headTexts: LinearLayout
    private lateinit var ratings: GlassPanel
    private lateinit var ratingsRow: LinearLayout
    private lateinit var ratingsHint: View
    private lateinit var trailersBox: LinearLayout
    private lateinit var castBox: LinearLayout
    private lateinit var similarBox: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var nextBox: LinearLayout
    private lateinit var overview: TextView
    private lateinit var credits: LinearLayout
    private lateinit var seasonsBox: LinearLayout
    private lateinit var infoBox: LinearLayout

    private var id: String? = null
    private var title: Title? = null
    private var entry: Entry? = null
    private var episodes: List<Episode> = emptyList()
    private var watched: Map<Pair<Int, Int>, Long> = emptyMap()
    private var season = -1
    private var details: TitleDetails.Details? = null
    private var detailsFor: String? = null
    private var ratingsLoading = false
    private var extras: TrackerOnline.Extras? = null
    private var extrasAsked = false
    private var trailer: TrailerPanel? = null
    private var fetched = false
    private var insetTop = 0
    private var insetBottom = 0
    private var imagesFor: String? = null

    private val listener: () -> Unit = { load() }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Look.isSand(this)) setTheme(R.style.Theme_Prism_Tracker_Sand)
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        TrackerStore.init(this)
        TitleLookup.init(this)
        id = intent.getStringExtra(EXTRA_ID)
        title = intent.getStringExtra(EXTRA_TITLE)?.let { Library.fromJson(it) }
        season = savedInstanceState?.getInt("season", -1) ?: -1
        if (id == null && title == null) {
            finish()
            return
        }
        edgeToEdge()
        build()
        TrackerStore.addListener(listener)
        load()
    }

    override fun onPause() {
        super.onPause()
        trailer?.pause()
    }

    override fun onResume() {
        super.onResume()
        trailer?.resume()
        if (Look.current(this) != ui.look) recreate()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (!backs.handle()) super.onBackPressed()
    }

    override fun onDestroy() {
        trailer?.close()
        TrackerStore.removeListener(listener)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("season", season)
    }

    private fun edgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(ui.page))
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val light = if (ui.night) 0 else WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            // (the status bar is over the picture at first: light icons)
            window.decorView.windowInsetsController?.setSystemBarsAppearance(light, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private var lightStatus = false

    private fun statusIcons(light: Boolean) {
        if (ui.night || light == lightStatus || Build.VERSION.SDK_INT < 30) return
        lightStatus = light
        window.decorView.windowInsetsController?.setSystemBarsAppearance(if (light) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
    }

    // ---- The page

    private fun wide() = resources.configuration.screenWidthDp >= 600

    private fun build() {
        root = FrameLayout(this)
        root.setBackgroundColor(ui.page)
        scroll = ScrollView(this)
        scroll.isFillViewport = true
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        page = FrameLayout(this)
        scroll.addView(page, FrameLayout.LayoutParams(-1, -2))

        backdropFrame = FrameLayout(this)
        backdropFrame.setBackgroundColor(ui.raised)
        backdrop = ImageView(this)
        backdrop.scaleType = ImageView.ScaleType.CENTER_CROP
        backdropFrame.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        val fade = View(this)
        fade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x4D000000, 0x00000000, 0x00000000, ui.page and 0x00FFFFFF or (0x80 shl 24), ui.page))
        backdropFrame.addView(fade, FrameLayout.LayoutParams(-1, -1))
        page.addView(backdropFrame, FrameLayout.LayoutParams(-1, ui.dp(300)))

        column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.clipChildren = false
        column.clipToPadding = false
        page.addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))

        // The title beside its poster; on a tablet, its scores and buttons there too
        val tablet = wide()
        head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.BOTTOM
        poster = ImageView(this)
        poster.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.clip(poster, 18f)
        poster.elevation = ui.dp(4).toFloat()
        head.addView(poster, LinearLayout.LayoutParams(ui.dp(if (tablet) 156 else 116), ui.dp(if (tablet) 234 else 174)))
        headTexts = LinearLayout(this)
        headTexts.orientation = LinearLayout.VERTICAL
        name = ui.text(if (tablet) 32f else 26f, ui.text, ui.bold, 3)
        meta = ui.text(14.5f, ui.onGlass, ui.regular, 2)
        badges = LinearLayout(this)
        badges.orientation = LinearLayout.HORIZONTAL
        headTexts.addView(name)
        headTexts.addView(meta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
        headTexts.addView(badges, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(10) })
        head.addView(headTexts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(if (tablet) 24 else 18); bottomMargin = ui.dp(2) })
        column.addView(head, LinearLayout.LayoutParams(-1, -2))
        val under = if (tablet) headTexts else column

        // The scores in one capsule of glass, only as wide as they are
        ratings = GlassPanel(ui, backdropFrame, -1f, Glass.CONTROL)
        ratingsRow = LinearLayout(this)
        ratingsRow.orientation = LinearLayout.HORIZONTAL
        ratingsRow.gravity = Gravity.CENTER_VERTICAL
        ratingsRow.setPadding(ui.dp(16), 0, ui.dp(16), 0)
        ratings.addView(ratingsRow, FrameLayout.LayoutParams(-2, -1, Gravity.CENTER))
        ratings.visibility = View.GONE
        under.addView(ratings, LinearLayout.LayoutParams(-2, ui.dp(42)).apply { topMargin = ui.dp(14) })
        ratingsHint = ui.link(getString(R.string.tracker_mdblist_note)) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra("scrollTo", "mdblistKey"))
        }
        ratingsHint.visibility = View.GONE
        under.addView(ratingsHint, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })

        actions = LinearLayout(this)
        actions.orientation = LinearLayout.HORIZONTAL
        under.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(14) })

        fun box(top: Int = 0) = LinearLayout(this).also {
            it.orientation = LinearLayout.VERTICAL
            it.clipChildren = false
            column.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(top) })
        }
        nextBox = box()
        overview = ui.text(15.5f, ui.text, ui.regular, 5)
        overview.setLineSpacing(ui.dp(3).toFloat(), 1f)
        overview.setOnClickListener { overview.maxLines = if (overview.maxLines == 5) Int.MAX_VALUE else 5 }
        column.addView(overview, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(22) })
        credits = box(8)
        trailersBox = box()
        seasonsBox = box()
        castBox = box()
        similarBox = box()
        infoBox = box()

        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        topFade = View(this)
        topFade.alpha = 0f
        topFade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(ui.page and 0x00FFFFFF or (0xE6 shl 24),
            ui.page and 0x00FFFFFF or (0x99 shl 24), ui.page and 0x00FFFFFF))
        root.addView(topFade, FrameLayout.LayoutParams(-1, ui.dp(80)))
        topRow = LinearLayout(this)
        topRow.orientation = LinearLayout.HORIZONTAL
        topRow.gravity = Gravity.CENTER_VERTICAL
        topRow.clipChildren = false
        topRow.addView(ui.glassButton(scroll, R.drawable.tracker_back, getString(R.string.tracker_back), { finish() }))
        val middle = FrameLayout(this)
        titlePill = GlassPanel(ui, scroll, -1f, Glass.BAR)
        smallTitle = ui.text(16.5f, ui.text, ui.semibold)
        titlePill.addView(smallTitle, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { marginStart = ui.dp(18); marginEnd = ui.dp(18) })
        titlePill.visibility = View.INVISIBLE
        middle.addView(titlePill, FrameLayout.LayoutParams(-2, ui.dp(44), Gravity.CENTER_VERTICAL or Gravity.START))
        topRow.addView(middle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10); marginEnd = ui.dp(10) })
        topRow.addView(ui.glassButton(scroll, R.drawable.tracker_more, getString(R.string.tracker_more), { menu(it) }))
        root.addView(topRow, FrameLayout.LayoutParams(-1, ui.dp(60)))

        scroll.setOnScrollChangeListener { _, _, y, _, _ -> placeChrome(y) }
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                insetTop = bars.top
                insetBottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                insetTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                insetBottom = insets.systemWindowInsetBottom
            }
            layoutPage()
            insets
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) root.post { layoutPage() }
        }
        setContentView(root)
    }

    private fun layoutPage() {
        val width = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val height = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val backdropHeight = minOf((width * 9f / 16f).toInt(), (height * 0.44f).toInt()).coerceAtLeast(ui.dp(220))
        backdropFrame.layoutParams = (backdropFrame.layoutParams as FrameLayout.LayoutParams).apply { this.height = backdropHeight }
        val side = maxOf(ui.dp(if (wide()) 28 else 20), (width - ui.dp(1040)) / 2)
        column.setPadding(side, backdropHeight - ui.dp(if (wide()) 150 else 96), side, insetBottom + ui.dp(32))
        topRow.layoutParams = (topRow.layoutParams as FrameLayout.LayoutParams).apply { this.height = insetTop + ui.dp(64) }
        topRow.setPadding(ui.dp(14), insetTop, ui.dp(14), 0)
        topFade.layoutParams = (topFade.layoutParams as FrameLayout.LayoutParams).apply { this.height = insetTop + ui.dp(86) }
        placeChrome(scroll.scrollY)
    }

    private fun placeChrome(y: Int) {
        val h = backdropFrame.height.takeIf { it > 0 } ?: ui.dp(300)
        backdrop.translationY = y * 0.4f
        val past = (y - (h - insetTop - ui.dp(150))).toFloat()
        topFade.alpha = (past / ui.dp(60)).coerceIn(0f, 1f)
        val pill = ((past - ui.dp(40)) / ui.dp(40)).coerceIn(0f, 1f)
        titlePill.alpha = pill
        titlePill.visibility = if (pill > 0f) View.VISIBLE else View.INVISIBLE
        statusIcons(topFade.alpha >= 0.5f)
    }

    // ---- Data

    private class Loaded(val id: String?, val title: Title?, val entry: Entry?, val episodes: List<Episode>, val watched: Map<Pair<Int, Int>, Long>)

    private fun load() {
        val known = id
        val found = title
        TrackerStore.run({
            val key = known ?: found?.let { TrackerOnline.libraryId(it) }
            if (key == null) Loaded(null, null, null, emptyList(), emptyMap())
            else Loaded(key, TrackerStore.title(key), TrackerStore.entry(key), TrackerStore.episodes(key), TrackerStore.watched(key))
        }) { loaded -> loaded(loaded) }
    }

    private fun loaded(loaded: Loaded) {
        if (isDestroyed) return
        if (loaded.id != null) id = loaded.id
        loaded.title?.let { title = it }
        entry = loaded.entry
        if (loaded.episodes.isNotEmpty()) episodes = loaded.episodes
        watched = loaded.watched
        val t = title
        if (t == null) {
            finish()
            return
        }
        render()
        fetchRatings()
        fetchExtras()
        fetchIfStale(t)
    }

    /** Trailers, the cast and others like it. */
    private fun fetchExtras() {
        val t = title ?: return
        if (extrasAsked) return
        extrasAsked = true
        val app = applicationContext
        Library.net.execute {
            val found = try {
                TrackerOnline.extras(app, t)
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                extras = found
                renderExtras()
            }
        }
    }

    /** The details from the databases, when they're old (or the title isn't in the library). */
    private fun fetchIfStale(t: Title) {
        if (fetched) return
        val age = System.currentTimeMillis() - t.detailsAt
        val stale = entry == null || t.detailsAt == 0L || age > (if (t.isShow && !TrackerStore.ended(t.status)) 12 else 24 * 7) * 3600_000L ||
            (t.isShow && episodes.isEmpty())
        if (!stale) return
        fetched = true
        val app = applicationContext
        val inLibrary = entry != null
        Library.net.execute {
            val result = try {
                if (inLibrary) {
                    TrackerOnline.update(app, t)
                    null
                } else {
                    TrackerOnline.details(app, t)
                }
            } catch (_: Exception) {
                null
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (inLibrary) {
                    TrackerStore.changed()
                } else if (result != null) {
                    title = result.first.copy(id = t.id)
                    result.second?.let { episodes = it }
                    render()
                }
                fetchRatings()
            }
        }
    }

    private fun fetchRatings() {
        val t = title ?: return
        val imdb = t.imdb ?: return
        if (detailsFor == imdb) return
        detailsFor = imdb
        ratingsLoading = true
        renderRatings()
        TitleDetails.fetch(imdb, t.isShow, 0, 0, TrackerOnline.mdbListKey(this), TrackerOnline.tmdbKey(this)) { d ->
            if (isDestroyed) return@fetch
            details = d
            ratingsLoading = false
            renderRatings()
            renderCredits()
            renderInfo()
            if (overview.text.isNullOrEmpty() && !d?.summary.isNullOrEmpty()) {
                overview.text = d?.summary
                overview.visibility = View.VISIBLE
            }
        }
    }

    // ---- Showing it

    private fun render() {
        val t = title ?: return
        if (imagesFor != t.id + t.imdb + t.backdrop + t.poster) {
            imagesFor = t.id + t.imdb + t.backdrop + t.poster
            Posters.load(backdrop, TrackerOnline.backdrop(t) ?: t.poster, "w1280", resources.displayMetrics.widthPixels, Color.TRANSPARENT)
            Posters.load(poster, TrackerOnline.poster(t), "w342", ui.dp(116), ui.raised)
        }
        name.text = t.title
        smallTitle.text = t.title
        val parts = ArrayList<String>()
        t.year?.let { parts += it }
        parts += getString(if (t.isShow) R.string.tracker_tv else R.string.tracker_movie)
        if (t.isShow) {
            val seasons = episodes.filter { it.season > 0 }.map { it.season }.distinct().size
            if (seasons > 0) parts += resources.getQuantityString(R.plurals.tracker_seasons, seasons, seasons)
        } else if (t.runtime > 0) {
            parts += Dates.duration(this, t.runtime)
        }
        if (t.genres.isNotEmpty()) parts += t.genres.take(3).joinToString(", ")
        meta.text = parts.joinToString(" · ")
        badges.removeAllViews()
        stateLabel()?.let { badges.addView(ui.badge(it), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(6) }) }
        if (t.anime) badges.addView(ui.badge(getString(R.string.tracker_anime), ui.secondary, ui.raised))
        overview.text = t.overview ?: details?.summary ?: ""
        overview.visibility = if (overview.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        renderRatings()
        renderActions()
        renderNext()
        renderCredits()
        renderSeasons()
        renderInfo()
    }

    private fun summary(): ShowSummary? {
        val e = entry ?: return null
        return if (e.title.isShow) Progress.show(e, episodes, watched, TrackerStore.today()) else null
    }

    private fun stateLabel(): String? {
        val e = entry ?: return null
        val t = title ?: return null
        return getString(when (e.list) {
            TrackerStore.WATCHED -> R.string.tracker_watched
            TrackerStore.DROPPED -> R.string.tracker_stopped
            TrackerStore.HOLD -> R.string.tracker_on_hold
            TrackerStore.WATCHLIST -> if (t.isShow && watched.isEmpty() || !t.isShow) R.string.tracker_watchlist else R.string.tracker_watching
            else -> {
                val s = summary()
                when {
                    s == null || s.watched == 0 -> R.string.tracker_watchlist
                    s.left > 0 -> R.string.tracker_watching
                    TrackerStore.ended(t.status) -> R.string.tracker_completed
                    else -> R.string.tracker_up_to_date
                }
            }
        })
    }

    private fun renderRatings() {
        ratingsRow.removeAllViews()
        val d = details
        fun score(icon: Int, value: String, label: String) {
            if (ratingsRow.childCount > 0) {
                val line = View(this)
                line.setBackgroundColor(if (ui.night) 0x33FFFFFF else 0x26000000)
                ratingsRow.addView(line, LinearLayout.LayoutParams(maxOf(1, ui.dp(1)), ui.dp(18)).apply { marginStart = ui.dp(14); marginEnd = ui.dp(14) })
            }
            if (icon != 0) {
                val image = ImageView(this)
                image.setImageResource(icon)
                ratingsRow.addView(image, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))
            } else {
                val logo = ui.text(11f, Color.BLACK, ui.bold)
                logo.text = "IMDb"
                logo.setPadding(ui.dp(5), ui.dp(3), ui.dp(5), ui.dp(3))
                logo.background = ui.rounded(0xFFF5C518.toInt(), 4f)
                ratingsRow.addView(logo)
            }
            val number = ui.text(16.5f, ui.text, ui.bold)
            number.text = value
            ratingsRow.addView(number, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.dp(7) })
            // (a phone has no room for the words: the tomato and the popcorn say it)
            if (label.isNotEmpty() && wide()) {
                val words = ui.text(12.5f, ui.onGlass, ui.regular)
                words.text = label
                ratingsRow.addView(words, LinearLayout.LayoutParams(-2, -2).apply { marginStart = ui.dp(6) })
            }
        }
        d?.imdb?.let { score(0, it, "") }
        d?.critics?.let { score(R.drawable.ncp_rating_critics, "$it%", getString(R.string.tracker_critics)) }
        d?.audience?.let { score(R.drawable.ncp_rating_audience, "$it%", getString(R.string.tracker_audience)) }
        ratings.contentDescription = listOfNotNull(d?.imdb?.let { "IMDb $it" }, d?.critics?.let { "${getString(R.string.tracker_critics)} $it%" },
            d?.audience?.let { "${getString(R.string.tracker_audience)} $it%" }).joinToString(", ")
        ratings.visibility = if (ratingsRow.childCount > 0) View.VISIBLE else if (ratingsLoading) View.INVISIBLE else View.GONE
        // The audience score only comes with an MDBList key: say so where it's missing
        val missing = d != null && d.audience == null && TrackerOnline.mdbListKey(this).isEmpty()
        ratingsHint.visibility = if (missing) View.VISIBLE else View.GONE
    }

    private fun renderActions() {
        actions.removeAllViews()
        val t = title ?: return
        val e = entry
        // (side by side across a phone; their own size on a tablet)
        val tablet = wide()
        fun add(view: View) = actions.addView(view, LinearLayout.LayoutParams(if (tablet) -2 else 0, ui.dp(44), if (tablet) 0f else 1f).apply {
            if (actions.childCount > 0) marginStart = ui.dp(10)
        })
        fun main(text: Int, icon: Int, action: () -> Unit) = add(ui.button(getString(text), true, icon) { action() })
        fun other(text: String, icon: Int, action: () -> Unit) = add(ui.glassPill(backdropFrame, text, icon) { action() })
        if (!t.isShow) {
            when (e?.list) {
                null, TrackerStore.DROPPED -> {
                    main(R.string.tracker_add_watchlist, R.drawable.tracker_add) { addTo(TrackerStore.WATCHLIST) }
                    other(getString(R.string.tracker_mark_watched), R.drawable.tracker_check) { markMovie(true) }
                }
                TrackerStore.WATCHED -> other(getString(R.string.tracker_watched_on, Dates.date(e!!.watchedAt.takeIf { it > 0 } ?: e.addedAt)),
                    R.drawable.tracker_check) { markMovie(false) }
                else -> {
                    main(R.string.tracker_mark_watched, R.drawable.tracker_check) { markMovie(true) }
                    other(getString(R.string.tracker_on_watchlist), R.drawable.tracker_list_add) { confirmRemove { Library.remove(e!!.title.id) } }
                }
            }
            return
        }
        when (e?.list) {
            null -> {
                main(R.string.tracker_add_watchlist, R.drawable.tracker_add) { addTo(TrackerStore.WATCHLIST) }
                if (episodes.any { it.season > 0 }) other(getString(R.string.tracker_watched_all), R.drawable.tracker_check) { markAll() }
            }
            TrackerStore.DROPPED, TrackerStore.HOLD ->
                main(R.string.tracker_resume_watching, R.drawable.tracker_play) { Library.setList(e!!.title.id, TrackerStore.TRACKING) }
            else -> {
                // (the next episode is ticked off right below)
                if (watched.isEmpty()) {
                    other(getString(R.string.tracker_on_watchlist), R.drawable.tracker_list_add) { confirmRemove { Library.remove(e!!.title.id) } }
                    if (episodes.any { it.season > 0 }) other(getString(R.string.tracker_watched_all), R.drawable.tracker_check) { markAll() }
                } else if (summary()?.state != State.COMPLETED) {
                    other(getString(R.string.tracker_put_on_hold), R.drawable.tracker_hold) { Library.setList(e!!.title.id, TrackerStore.HOLD) }
                    other(getString(R.string.tracker_stop_watching), R.drawable.tracker_stop) { Library.setList(e!!.title.id, TrackerStore.DROPPED) }
                }
            }
        }
    }

    private fun renderNext() {
        nextBox.removeAllViews()
        val s = summary() ?: return
        val next = s.next
        val coming = s.nextAiring
        if (next == null && coming == null) return
        nextBox.addView(sectionTitle(getString(if (next != null) R.string.tracker_next_episode else R.string.tracker_next_airing)))
        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.background = ui.surface(22f)
        card.setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12))
        val episode = next ?: coming!!
        val still = ImageView(this)
        still.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.clip(still, 12f)
        Posters.load(still, episode.still ?: title?.let { TrackerOnline.backdrop(it) }, "w300", ui.dp(140), ui.raised)
        card.addView(still, LinearLayout.LayoutParams(ui.dp(128), ui.dp(72)))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val a = ui.text(15.5f, ui.text, ui.semibold, 2)
        a.text = if (episode.title.isNullOrBlank()) episode.label else "${episode.label} · ${episode.title}"
        val b = ui.text(13f, ui.secondary, ui.regular, 2)
        b.text = if (next != null) {
            listOf(resources.getQuantityString(R.plurals.tracker_left, s.left, s.left), Dates.duration(this, s.minutesLeft))
                .filter { it.isNotEmpty() }.joinToString(" · ")
        } else {
            "${Dates.day(episode.airDate)} · ${Dates.relative(this, episode.airDate)}"
        }
        texts.addView(a)
        texts.addView(b, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(4) })
        card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(14); marginEnd = ui.dp(8) })
        if (next != null) {
            val check = ui.checkCircle(false, 44)
            check.contentDescription = getString(R.string.tracker_mark_watched)
            check.setOnClickListener { markNext(s) }
            card.addView(check)
        }
        nextBox.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun renderCredits() {
        credits.removeAllViews()
        val d = details ?: return
        fun line(label: Int, names: List<String>) {
            if (names.isEmpty()) return
            val text = ui.text(14f, ui.secondary, ui.regular, 2)
            text.text = getString(label) + "  " + names.joinToString(", ")
            credits.addView(text, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(6) })
        }
        line(if (title?.isShow == true) R.string.tracker_created_by else R.string.tracker_directed_by,
            if (title?.isShow == true) d.creators else d.directors)
        // (with their pictures below, when TMDB has them)
        if (extras?.cast.isNullOrEmpty()) line(R.string.tracker_starring, d.cast)
    }

    // ---- Trailers, the cast, others like it

    /** A row that scrolls sideways, out to the page's edges. */
    private fun sideways(into: LinearLayout, title: String): LinearLayout {
        into.addView(sectionTitle(title))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.clipChildren = false
        val scroller = HorizontalScrollView(this)
        scroller.isHorizontalScrollBarEnabled = false
        scroller.clipToPadding = false
        scroller.clipChildren = false
        scroller.addView(row)
        into.addView(scroller, LinearLayout.LayoutParams(-1, -2))
        return row
    }

    private fun renderExtras() {
        val t = title ?: return
        val x = extras
        trailersBox.removeAllViews()
        castBox.removeAllViews()
        similarBox.removeAllViews()
        val height = ui.dp(if (wide()) 186 else 146)
        val row = sideways(trailersBox, getString(if ((x?.videos?.size ?: 0) > 1) R.string.tracker_trailers else R.string.tracker_trailer))
        for ((i, v) in x?.videos.orEmpty().withIndex()) {
            row.addView(videoCard(v), LinearLayout.LayoutParams(height * 16 / 9, height).apply { if (i > 0) marginStart = ui.dp(12) })
        }
        if (x == null || x.videos.isEmpty()) {
            // None known: YouTube has most
            row.addView(ui.button(getString(R.string.tracker_find_trailer), false, R.drawable.tracker_search) {
                val words = listOfNotNull(t.title, t.year, if (t.anime) "anime" else null, "trailer").joinToString(" ")
                TrailerPanel.openOutside(this, "https://www.youtube.com/results?search_query=" + android.net.Uri.encode(words))
            })
        }
        if (!x?.cast.isNullOrEmpty()) {
            val people = sideways(castBox, getString(R.string.tracker_cast))
            x!!.cast.forEachIndexed { i, p -> people.addView(personCard(p), LinearLayout.LayoutParams(ui.dp(92), -2).apply { if (i > 0) marginStart = ui.dp(12) }) }
        }
        if (!x?.similar.isNullOrEmpty()) {
            val others = sideways(similarBox, getString(R.string.tracker_similar))
            x!!.similar.forEachIndexed { i, o -> others.addView(similarCard(o), LinearLayout.LayoutParams(ui.dp(124), -2).apply { if (i > 0) marginStart = ui.dp(12) }) }
        }
        renderCredits()
    }

    private fun videoCard(v: TrackerOnline.Video): View {
        val card = FrameLayout(this)
        ui.pressable(card, ui.surface(20f), 20f)
        GlassDrawable.makePressable(card)
        ui.clip(card, 20f)
        val height = ui.dp(if (wide()) 186 else 146)
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        card.addView(image, FrameLayout.LayoutParams(-1, -1))
        val frost = Frost(ui, 14f)
        val caption = ui.text(12.5f, Color.WHITE, ui.medium)
        caption.text = v.name
        caption.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
        caption.background = frost
        caption.addOnLayoutChangeListener { view, l, top, _, _, _, _, _, _ -> frost.at(l, top); view.invalidate() }
        card.addView(caption, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(ui.dp(7), 0, ui.dp(7), ui.dp(7)) })
        val play = ImageView(this)
        play.setImageResource(R.drawable.tracker_play)
        play.imageTintList = ColorStateList.valueOf(Color.WHITE)
        play.setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
        val round = Frost(ui, 27f)
        play.background = round
        play.addOnLayoutChangeListener { view, l, top, _, _, _, _, _, _ -> round.at(l, top); view.invalidate() }
        card.addView(play, FrameLayout.LayoutParams(ui.dp(54), ui.dp(54), Gravity.CENTER).apply { bottomMargin = ui.dp(12) })
        Posters.load(image, "https://i.ytimg.com/vi/${v.key}/hqdefault.jpg", "", height * 16 / 9, Color.TRANSPARENT) {
            frost.picture(it, height * 16 / 9, height)
            round.picture(it, height * 16 / 9, height)
        }
        card.contentDescription = v.name
        card.setOnClickListener {
            trailer?.close()
            trailer = TrailerPanel(this, ui, root, scroll, backs, v) { trailer = null }
        }
        return card
    }

    private fun personCard(p: TrackerOnline.Person): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val photo = ImageView(this)
        photo.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.clip(photo, 38f)
        Posters.load(photo, p.photo, "w185", ui.dp(76), ui.raised)
        box.addView(photo, LinearLayout.LayoutParams(ui.dp(76), ui.dp(76)))
        val who = ui.text(12.5f, ui.text, ui.medium, 2)
        who.text = p.name
        who.gravity = Gravity.CENTER
        val role = ui.text(11.5f, ui.secondary, ui.regular, 2)
        role.text = p.role
        role.gravity = Gravity.CENTER
        box.addView(who, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        box.addView(role, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(3) })
        return box
    }

    private fun similarCard(o: Title): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val image = ImageView(this)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        ui.clip(image, 15f)
        GlassDrawable.makePressable(image)
        image.contentDescription = o.title
        image.setOnClickListener { startActivity(Intent(this, TitleActivity::class.java).putExtra(EXTRA_TITLE, Library.toJson(o))) }
        Posters.load(image, TrackerOnline.poster(o), "w342", ui.dp(124), ui.raised)
        box.addView(image, LinearLayout.LayoutParams(ui.dp(124), ui.dp(186)))
        val label = ui.text(13f, ui.text, ui.medium, 2)
        label.text = o.title
        box.addView(label, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        return box
    }

    private fun renderSeasons() {
        seasonsBox.removeAllViews()
        val t = title ?: return
        if (!t.isShow) return
        val seasons = episodes.map { it.season }.distinct().sortedWith(compareBy { if (it == 0) Int.MAX_VALUE else it })
        if (seasons.isEmpty()) {
            if (!fetched || TrackerOnline.tmdbKey(this).isEmpty()) {
                val note = ui.text(14f, ui.secondary, ui.regular, 0)
                note.text = getString(R.string.tracker_no_episodes)
                seasonsBox.addView(note, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(24) })
            }
            return
        }
        if (season !in seasons) {
            // The season being watched (else the first)
            val next = summary()?.next
            season = next?.season ?: seasons.first { it > 0 || seasons.size == 1 }
        }
        seasonsBox.addView(sectionTitle(getString(R.string.tracker_seasons)))
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        for (n in seasons) {
            val all = episodes.filter { it.season == n }
            val done = all.isNotEmpty() && all.all { (it.season to it.number) in watched }
            val chosen = n == season
            val chip = ui.text(14f, if (chosen) ui.onAccent else ui.text, ui.semibold)
            chip.text = if (n == 0) getString(R.string.tracker_specials) else getString(R.string.tracker_season_short, n)
            chip.gravity = Gravity.CENTER
            chip.minWidth = ui.dp(52)
            chip.setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9))
            ui.pressable(chip, if (chosen) ui.rounded(ui.accent, 18f) else ui.surface(18f, if (done) ui.accentSoft else ui.card), 18f)
            chip.setOnClickListener {
                season = n
                renderSeasons()
            }
            chips.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(8) })
        }
        val scroller = HorizontalScrollView(this)
        scroller.isHorizontalScrollBarEnabled = false
        scroller.clipToPadding = false
        scroller.addView(chips)
        seasonsBox.addView(scroller, LinearLayout.LayoutParams(-1, -2))

        val list = episodes.filter { it.season == season }
        val seen = list.count { (it.season to it.number) in watched }
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(ui.dp(4), ui.dp(16), 0, ui.dp(8))
        val label = ui.text(14f, ui.secondary, ui.medium)
        label.text = getString(R.string.tracker_season_progress, seen, list.size)
        header.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        val today = TrackerStore.today()
        val aired = list.filter { it.airDate != null && it.airDate <= today }
        if (aired.isNotEmpty()) {
            val all = aired.all { (it.season to it.number) in watched }
            header.addView(ui.link(getString(if (all) R.string.tracker_unmark_season else R.string.tracker_mark_season)) {
                setWatched(aired.map { it.season to it.number }, !all)
            })
        }
        seasonsBox.addView(header, LinearLayout.LayoutParams(-1, -2))

        val group = LinearLayout(this)
        group.orientation = LinearLayout.VERTICAL
        group.background = ui.surface(22f)
        ui.clip(group, 22f)
        list.forEachIndexed { index, e -> group.addView(episodeRow(e, index == list.lastIndex, today)) }
        seasonsBox.addView(group, LinearLayout.LayoutParams(-1, -2))
    }

    private fun episodeRow(e: Episode, last: Boolean, today: String): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(ui.dp(18), ui.dp(12), ui.dp(14), ui.dp(12))
        val number = ui.text(15f, ui.secondary, ui.semibold)
        number.text = e.number.toString()
        number.minWidth = ui.dp(28)
        row.addView(number)
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val aired = e.airDate != null && e.airDate <= today
        val a = ui.text(15f, if (aired) ui.text else ui.secondary, ui.medium, 2)
        a.text = e.title ?: getString(R.string.tracker_episode_n, e.number)
        val b = ui.text(12.5f, ui.secondary, ui.regular)
        b.text = listOf(if (e.airDate != null) (if (aired) Dates.date(e.airDate) else "${Dates.day(e.airDate)} · ${Dates.relative(this, e.airDate)}")
        else getString(R.string.tracker_no_date), Dates.duration(this, e.runtime)).filter { it.isNotEmpty() }.joinToString(" · ")
        texts.addView(a)
        texts.addView(b, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(3) })
        val summary = ui.text(13.5f, ui.secondary, ui.regular, 0)
        summary.text = e.overview ?: ""
        summary.visibility = View.GONE
        summary.setLineSpacing(ui.dp(2).toFloat(), 1f)
        texts.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(8) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(10); marginEnd = ui.dp(10) })
        val done = (e.season to e.number) in watched
        val check = ui.checkCircle(done, 36)
        check.contentDescription = getString(R.string.tracker_mark_watched)
        check.setOnClickListener {
            val now = (e.season to e.number) !in watched
            ui.setDone(check, now)
            setWatched(listOf(e.season to e.number), now)
        }
        row.addView(check)
        ui.pressable(row, null, 0f)
        row.setOnClickListener {
            if (!e.overview.isNullOrBlank()) summary.visibility = if (summary.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        row.setOnLongClickListener { v ->
            val menu = GlassMenu(ui, root, scroll, backs)
            menu.add(getString(R.string.tracker_watched_up_to_here), R.drawable.tracker_check) {
                val upTo = episodes.filter { it.season > 0 && it.order <= e.order && (it.airDate == null || it.airDate <= today) }
                setWatched(upTo.map { it.season to it.number }, true)
            }
            menu.show(v)
            true
        }
        box.addView(row)
        if (!last) {
            val line = View(this)
            line.setBackgroundColor(ui.divider)
            box.addView(line, LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.7f))).apply { marginStart = ui.dp(56); marginEnd = ui.dp(18) })
        }
        return box
    }

    private fun renderInfo() {
        infoBox.removeAllViews()
        val t = title ?: return
        val rows = ArrayList<Pair<String, String>>()
        t.status?.let { rows += getString(R.string.tracker_status) to it.replaceFirstChar { c -> c.titlecase() } }
        t.releaseDate?.let { rows += getString(if (t.isShow) R.string.tracker_first_aired else R.string.tracker_release_date) to Dates.date(it) }
        details?.ageRating?.let { rows += getString(R.string.tracker_rated) to it }
        t.originalTitle?.takeIf { it != t.title }?.let { rows += getString(R.string.tracker_original_title) to it }
        entry?.let { e -> if (e.rating > 0) rows += getString(R.string.tracker_your_rating) to "${e.rating}/10" }
        entry?.let { e -> if (e.addedAt > 0) rows += getString(R.string.tracker_added) to Dates.date(e.addedAt) }
        if (rows.isEmpty()) return
        infoBox.addView(sectionTitle(getString(R.string.tracker_about)))
        val group = LinearLayout(this)
        group.orientation = LinearLayout.VERTICAL
        group.background = ui.surface(22f)
        group.setPadding(ui.dp(18), ui.dp(6), ui.dp(18), ui.dp(6))
        rows.forEachIndexed { i, (label, value) ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(0, ui.dp(12), 0, ui.dp(12))
            val l = ui.text(14.5f, ui.text, ui.regular)
            l.text = label
            val v = ui.text(14.5f, ui.secondary, ui.regular, 2)
            v.text = value
            v.gravity = Gravity.END
            row.addView(l)
            row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(16) })
            group.addView(row)
            if (i < rows.lastIndex) {
                val line = View(this)
                line.setBackgroundColor(ui.divider)
                group.addView(line, LinearLayout.LayoutParams(-1, maxOf(1, ui.dp(0.7f))))
            }
        }
        infoBox.addView(group, LinearLayout.LayoutParams(-1, -2))
    }

    private fun sectionTitle(text: String): TextView = ui.text(18f, ui.text, ui.bold).apply {
        this.text = text
        setPadding(ui.dp(4), ui.dp(26), 0, ui.dp(10))
    }

    // ---- Doing things

    /** Puts the title in the library (if it isn't yet), then [then] with its id. */
    private fun inLibrary(list: String, watchedAt: Long = 0L, then: (String) -> Unit = {}) {
        val current = id?.takeIf { entry != null }
        if (current != null) {
            then(current)
            return
        }
        val t = title ?: return
        Library.add(this, t, list, watchedAt) { newId ->
            id = newId
            then(newId)
            load()
        }
    }

    private fun addTo(list: String) {
        val current = id?.takeIf { entry != null }
        if (current != null) Library.setList(current, list) else inLibrary(list)
    }

    private fun markMovie(watched: Boolean) {
        val current = id?.takeIf { entry != null }
        if (watched) {
            if (current != null) Library.setList(current, TrackerStore.WATCHED, System.currentTimeMillis())
            else inLibrary(TrackerStore.WATCHED, System.currentTimeMillis())
        } else if (current != null) {
            AlertDialog.Builder(this)
                .setTitle(R.string.tracker_unwatch_title)
                .setPositiveButton(R.string.tracker_move_watchlist) { _, _ -> Library.setList(current, TrackerStore.WATCHLIST) }
                .setNeutralButton(R.string.tracker_remove) { _, _ -> Library.remove(current) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun setWatched(list: List<Pair<Int, Int>>, done: Boolean) {
        if (list.isEmpty()) return
        inLibrary(TrackerStore.TRACKING) { key -> Library.watched(key, list, done) }
    }

    private fun markNext(s: ShowSummary) {
        val next = s.next ?: return
        setWatched(listOf(next.season to next.number), true)
    }

    private fun markAll() {
        val today = TrackerStore.today()
        val aired = episodes.filter { it.season > 0 && it.airDate != null && it.airDate <= today }
        setWatched(aired.map { it.season to it.number }, true)
    }

    private fun confirmRemove(remove: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tracker_remove_title, title?.title ?: ""))
            .setMessage(R.string.tracker_remove_message)
            .setPositiveButton(R.string.tracker_remove) { _, _ -> remove() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun menu(anchor: View) {
        val t = title ?: return
        val e = entry
        val key = e?.title?.id
        val menu = GlassMenu(ui, root, scroll, backs)
        if (e == null) {
            menu.add(getString(R.string.tracker_add_watchlist), R.drawable.tracker_list_add) { addTo(TrackerStore.WATCHLIST) }
        } else if (t.isShow) {
            if (e.list == TrackerStore.DROPPED || e.list == TrackerStore.HOLD) {
                menu.add(getString(R.string.tracker_resume_watching), R.drawable.tracker_play) { Library.setList(key!!, TrackerStore.TRACKING) }
            }
            if (e.list != TrackerStore.HOLD) menu.add(getString(R.string.tracker_put_on_hold), R.drawable.tracker_hold) { Library.setList(key!!, TrackerStore.HOLD) }
            if (e.list != TrackerStore.DROPPED) menu.add(getString(R.string.tracker_stop_watching), R.drawable.tracker_stop) { Library.setList(key!!, TrackerStore.DROPPED) }
        } else if (e.list != TrackerStore.WATCHLIST) {
            menu.add(getString(R.string.tracker_move_watchlist), R.drawable.tracker_list_add) { addTo(TrackerStore.WATCHLIST) }
        }
        menu.add(getString(R.string.tracker_refresh_title), R.drawable.tracker_refresh) {
            fetched = false
            detailsFor = null
            extrasAsked = false
            title = t.copy(detailsAt = 0L)
            fetchRatings()
            fetchExtras()
            fetchIfStale(title!!)
        }
        if (e != null) menu.add(getString(R.string.tracker_remove), R.drawable.tracker_delete) {
            confirmRemove {
                Library.remove(key!!)
                entry = null
            }
        }
        menu.show(anchor)
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
    }
}
