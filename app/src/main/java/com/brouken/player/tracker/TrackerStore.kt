package com.brouken.player.tracker

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** A movie or a show, as the tracker knows it. Dates are "yyyy-MM-dd". Pictures are TMDB paths or full addresses. */
data class Title(
    val id: String,
    val type: String,
    val tmdb: Int?,
    val imdb: String?,
    val title: String,
    val originalTitle: String? = null,
    val releaseDate: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: Int = 0,
    val status: String? = null,
    val anime: Boolean = false,
    val overview: String? = null,
    val detailsAt: Long = 0L,
) {
    val isShow get() = type == TV
    val year get() = releaseDate?.take(4)?.takeIf { it.length == 4 }

    companion object {
        const val TV = "tv"
        const val MOVIE = "movie"

        /** The id a title is kept by: its type and IMDb id (which every source knows), else its TMDB id. */
        fun idOf(type: String, imdb: String?, tmdb: Int?): String =
            if (!imdb.isNullOrBlank()) "$type:$imdb" else "$type:tmdb$tmdb"
    }
}

data class Episode(
    val season: Int,
    val number: Int,
    val title: String? = null,
    val overview: String? = null,
    val airDate: String? = null,
    val still: String? = null,
    val runtime: Int = 0,
) {
    val order get() = season * 10_000 + number
    val label get() = "S$season E$number"
}

/** A title in the library and where it is in it. */
data class Entry(
    val title: Title,
    /** watchlist, watched (movies), tracking (shows), dropped, hold */
    val list: String,
    val addedAt: Long,
    val watchedAt: Long,
    val rating: Int,
)

enum class State { UPCOMING, WATCHLIST, WATCHING, COMPLETED, DROPPED, HOLD }

/** Where a show stands: how much of it is watched, what's next, what's coming. */
data class ShowSummary(
    val entry: Entry,
    val aired: Int,
    val watched: Int,
    /** The next episode to watch (aired, after the last one watched), or null. */
    val next: Episode?,
    /** Aired episodes still to watch, the next one included. */
    val left: Int,
    val minutesLeft: Int,
    /** The next episode to air, or null. */
    val nextAiring: Episode?,
    val lastWatchedAt: Long,
    val state: State,
)

data class MovieSummary(val entry: Entry, val state: State)

/** An episode on the calendar. */
data class Airing(val title: Title, val episode: Episode, val watched: Boolean)

/** Everything the screens show, worked out at once from the database. */
class Snapshot(
    val shows: List<ShowSummary>,
    val movies: List<MovieSummary>,
    val today: String,
) {
    private val staleAfter = 90L * 24 * 3600 * 1000

    /** Shows being watched, watched lately: the latest first. */
    val upNext: List<ShowSummary> by lazy {
        val now = System.currentTimeMillis()
        shows.filter { it.state == State.WATCHING && now - recent(it) < staleAfter }.sortedByDescending { recent(it) }
    }

    /** Shows being watched but not for a while. */
    val stale: List<ShowSummary> by lazy {
        val now = System.currentTimeMillis()
        shows.filter { it.state == State.WATCHING && now - recent(it) >= staleAfter }.sortedByDescending { recent(it) }
    }

    /** Episodes to come of the shows followed, the soonest first. */
    val upcomingEpisodes: List<ShowSummary> by lazy {
        shows.filter { it.nextAiring != null && it.state != State.DROPPED && it.state != State.HOLD }
            .sortedBy { it.nextAiring!!.airDate ?: "9999" }
    }

    fun shows(state: State) = shows.filter { it.state == state }.let { list ->
        when (state) {
            State.UPCOMING -> list.sortedBy { it.nextAiring?.airDate ?: it.entry.title.releaseDate ?: "9999" }
            State.WATCHING -> list.sortedByDescending { recent(it) }
            State.COMPLETED -> list.sortedByDescending { recent(it) }
            else -> list.sortedByDescending { it.entry.addedAt }
        }
    }

    fun movies(state: State) = movies.filter { it.state == state }.let { list ->
        when (state) {
            State.UPCOMING -> list.sortedBy { it.entry.title.releaseDate ?: "9999" }
            State.COMPLETED -> list.sortedByDescending { it.entry.watchedAt }
            else -> list.sortedByDescending { it.entry.addedAt }
        }
    }

    private fun recent(show: ShowSummary) = maxOf(show.lastWatchedAt, show.entry.addedAt)
}

/**
 * The tracker's database: titles, the library (what's on which list), every episode of the shows in it and
 * which ones are watched. Changes are made off the main thread; listeners hear of them on it.
 */
object TrackerStore {

    const val WATCHLIST = "watchlist"
    const val WATCHED = "watched"
    const val TRACKING = "tracking"
    const val DROPPED = "dropped"
    const val HOLD = "hold"

    private lateinit var helper: Helper
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    @Volatile
    private var cached: Snapshot? = null

    fun init(context: Context) {
        if (!::helper.isInitialized) {
            helper = Helper(context.applicationContext)
        }
    }

    val db: SQLiteDatabase get() = helper.writableDatabase

    fun addListener(listener: () -> Unit) = listeners.add(listener)
    fun removeListener(listener: () -> Unit) = listeners.remove(listener)

    /** Runs [work] on the database thread, then [done] with its result on the main thread. */
    fun <T> run(work: () -> T, done: (T) -> Unit = {}) {
        io.execute {
            val result = work()
            main.post { done(result) }
        }
    }

    /** Something changed: what's shown is worked out again, and the screens are told. */
    fun changed() {
        cached = null
        main.post { listeners.forEach { it() } }
    }

    /** The snapshot (worked out on the database thread when there's none yet). */
    fun snapshot(done: (Snapshot) -> Unit) {
        cached?.let { done(it); return }
        run({ cached ?: compute().also { cached = it } }, done)
    }

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    fun ended(status: String?): Boolean = Progress.ended(status)

    // ---- Reading

    private fun Cursor.str(name: String): String? = getColumnIndex(name).let { if (it < 0 || isNull(it)) null else getString(it) }
    private fun Cursor.int(name: String): Int = getColumnIndex(name).let { if (it < 0 || isNull(it)) 0 else getInt(it) }
    private fun Cursor.long(name: String): Long = getColumnIndex(name).let { if (it < 0 || isNull(it)) 0L else getLong(it) }

    private fun Cursor.title() = Title(
        id = str("id")!!,
        type = str("type") ?: Title.MOVIE,
        tmdb = getColumnIndex("tmdb").let { if (isNull(it)) null else getInt(it) },
        imdb = str("imdb"),
        title = str("title") ?: "",
        originalTitle = str("original_title"),
        releaseDate = str("release_date"),
        poster = str("poster"),
        backdrop = str("backdrop"),
        genres = str("genres")?.split('|')?.filter { it.isNotBlank() } ?: emptyList(),
        runtime = int("runtime"),
        status = str("status"),
        anime = int("anime") == 1,
        overview = str("overview"),
        detailsAt = long("details_at"),
    )

    private fun Cursor.episode() = Episode(
        season = int("season"), number = int("number"), title = str("title"), overview = str("overview"),
        airDate = str("air_date"), still = str("still"), runtime = int("runtime"),
    )

    /**
     * The id a title is already kept by, if it is: sources don't all know the same ids (one has only TMDB's,
     * another only IMDb's), and it mustn't be in the library twice.
     */
    fun existingId(type: String, imdb: String?, tmdb: Int?): String? {
        fun find(where: String, value: String) = db.rawQuery(
            "SELECT t.id FROM titles t LEFT JOIN library l ON l.id=t.id WHERE t.type=? AND $where=? ORDER BY l.id IS NULL LIMIT 1", arrayOf(type, value),
        ).use { if (it.moveToFirst()) it.getString(0) else null }
        if (imdb != null) find("t.imdb", imdb)?.let { return it }
        return if (tmdb != null) find("t.tmdb", tmdb.toString()) else null
    }

    fun list(id: String): String? = db.rawQuery("SELECT list FROM library WHERE id=?", arrayOf(id)).use {
        if (it.moveToFirst()) it.getString(0) else null
    }

    fun title(id: String): Title? = db.rawQuery("SELECT * FROM titles WHERE id=?", arrayOf(id)).use {
        if (it.moveToFirst()) it.title() else null
    }

    fun entry(id: String): Entry? = db.rawQuery(
        "SELECT t.*, l.list, l.added_at, l.watched_at, l.rating FROM library l JOIN titles t ON t.id=l.id WHERE l.id=?",
        arrayOf(id),
    ).use { if (it.moveToFirst()) Entry(it.title(), it.str("list") ?: WATCHLIST, it.long("added_at"), it.long("watched_at"), it.int("rating")) else null }

    fun episodes(id: String): List<Episode> = db.rawQuery(
        "SELECT * FROM episodes WHERE id=? ORDER BY season, number", arrayOf(id),
    ).use { c -> buildList { while (c.moveToNext()) add(c.episode()) } }

    /** The episodes watched: (season, number) to when. */
    fun watched(id: String): Map<Pair<Int, Int>, Long> = db.rawQuery(
        "SELECT season, number, watched_at FROM watched WHERE id=?", arrayOf(id),
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getInt(0) to c.getInt(1), c.getLong(2)) } }

    private fun compute(): Snapshot {
        val today = today()
        val entries = ArrayList<Entry>()
        db.rawQuery("SELECT t.*, l.list, l.added_at, l.watched_at, l.rating FROM library l JOIN titles t ON t.id=l.id", null).use { c ->
            while (c.moveToNext()) {
                entries += Entry(c.title(), c.str("list") ?: WATCHLIST, c.long("added_at"), c.long("watched_at"), c.int("rating"))
            }
        }
        val episodes = HashMap<String, MutableList<Episode>>()
        db.rawQuery(
            "SELECT e.id, e.season, e.number, e.title, e.air_date, e.still, e.runtime FROM episodes e JOIN library l ON l.id=e.id " +
                "WHERE e.season>0 ORDER BY e.id, e.season, e.number", null,
        ).use { c ->
            while (c.moveToNext()) episodes.getOrPut(c.str("id")!!) { ArrayList() }.add(c.episode())
        }
        val watched = HashMap<String, HashMap<Pair<Int, Int>, Long>>()
        db.rawQuery("SELECT id, season, number, watched_at FROM watched WHERE season>0", null).use { c ->
            while (c.moveToNext()) watched.getOrPut(c.getString(0)) { HashMap() }[c.getInt(1) to c.getInt(2)] = c.getLong(3)
        }

        val shows = ArrayList<ShowSummary>()
        val movies = ArrayList<MovieSummary>()
        for (entry in entries) {
            val id = entry.title.id
            if (entry.title.isShow) shows += Progress.show(entry, episodes[id].orEmpty(), watched[id].orEmpty(), today)
            else movies += Progress.movie(entry, today)
        }
        return Snapshot(shows, movies, today)
    }

    // ---- Writing (on the database thread)

    fun putTitle(title: Title, keepDetails: Boolean = true) {
        val values = ContentValues().apply {
            put("id", title.id)
            put("type", title.type)
            if (title.tmdb != null) put("tmdb", title.tmdb) else putNull("tmdb")
            put("imdb", title.imdb)
            put("title", title.title)
            put("original_title", title.originalTitle)
            put("release_date", title.releaseDate)
            put("poster", title.poster)
            put("backdrop", title.backdrop)
            put("genres", title.genres.joinToString("|"))
            put("runtime", title.runtime)
            put("status", title.status)
            put("anime", if (title.anime) 1 else 0)
            put("overview", title.overview)
            put("details_at", title.detailsAt)
        }
        val existing = title(title.id)
        if (existing == null) {
            db.insert("titles", null, values)
        } else {
            // (what the new one doesn't know is kept)
            if (title.poster == null) values.put("poster", existing.poster)
            if (title.backdrop == null) values.put("backdrop", existing.backdrop)
            if (title.overview == null) values.put("overview", existing.overview)
            if (title.releaseDate == null) values.put("release_date", existing.releaseDate)
            if (title.status == null) values.put("status", existing.status)
            if (title.genres.isEmpty()) values.put("genres", existing.genres.joinToString("|"))
            if (title.runtime == 0) values.put("runtime", existing.runtime)
            if (title.tmdb == null && existing.tmdb != null) values.put("tmdb", existing.tmdb)
            if (title.imdb == null) values.put("imdb", existing.imdb)
            if (title.title.isBlank() || title.title == "\u2014") values.put("title", existing.title)
            if (keepDetails && title.detailsAt == 0L) values.put("details_at", existing.detailsAt)
            db.update("titles", values, "id=?", arrayOf(title.id))
        }
    }

    fun putEpisodes(id: String, episodes: List<Episode>, replace: Boolean) {
        db.beginTransaction()
        try {
            if (replace) db.delete("episodes", "id=?", arrayOf(id))
            val values = ContentValues()
            for (e in episodes) {
                values.clear()
                values.put("id", id)
                values.put("season", e.season)
                values.put("number", e.number)
                values.put("title", e.title)
                values.put("overview", e.overview)
                values.put("air_date", e.airDate)
                values.put("still", e.still)
                values.put("runtime", e.runtime)
                db.insertWithOnConflict("episodes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** On a list (a movie marked watched leaves the watchlist: it's one list or the other). */
    fun setList(id: String, list: String, watchedAt: Long = 0L) {
        val values = ContentValues().apply {
            put("id", id)
            put("list", list)
        }
        val existing = db.rawQuery("SELECT added_at, watched_at FROM library WHERE id=?", arrayOf(id)).use {
            if (it.moveToFirst()) it.getLong(0) to it.getLong(1) else null
        }
        if (existing == null) {
            values.put("added_at", System.currentTimeMillis())
            values.put("watched_at", watchedAt)
            db.insert("library", null, values)
        } else {
            if (watchedAt > 0) values.put("watched_at", watchedAt)
            db.update("library", values, "id=?", arrayOf(id))
        }
    }

    fun putEntry(id: String, list: String, addedAt: Long, watchedAt: Long, rating: Int) {
        val values = ContentValues().apply {
            put("id", id); put("list", list); put("added_at", addedAt); put("watched_at", watchedAt); put("rating", rating)
        }
        db.insertWithOnConflict("library", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun remove(id: String) {
        db.delete("library", "id=?", arrayOf(id))
        db.delete("watched", "id=?", arrayOf(id))
    }

    fun setWatched(id: String, episodes: Collection<Pair<Int, Int>>, watched: Boolean, at: Long = System.currentTimeMillis()) {
        db.beginTransaction()
        try {
            for ((season, number) in episodes) {
                if (watched) {
                    val values = ContentValues().apply {
                        put("id", id); put("season", season); put("number", number); put("watched_at", at)
                    }
                    db.insertWithOnConflict("watched", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                } else {
                    db.delete("watched", "id=? AND season=? AND number=?", arrayOf(id, season.toString(), number.toString()))
                }
            }
            if (watched) {
                // (a show being watched isn't on the watchlist, or stopped, any more)
                db.execSQL("UPDATE library SET list='$TRACKING' WHERE id=? AND list IN ('$WATCHLIST','$DROPPED','$HOLD')", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Everything in the library, for the export. */
    fun allEntries(): List<Entry> = db.rawQuery(
        "SELECT t.*, l.list, l.added_at, l.watched_at, l.rating FROM library l JOIN titles t ON t.id=l.id", null,
    ).use { c -> buildList { while (c.moveToNext()) add(Entry(c.title(), c.str("list") ?: WATCHLIST, c.long("added_at"), c.long("watched_at"), c.int("rating"))) } }

    /** Episodes of shows in the library with an air date between [from] and [to] (both included). */
    fun airing(from: String, to: String): List<Airing> = db.rawQuery(
        "SELECT t.*, e.season AS e_season, e.number AS e_number, e.title AS e_title, e.air_date AS e_air, e.still AS e_still, " +
            "e.runtime AS e_runtime, w.watched_at AS w_at FROM episodes e JOIN titles t ON t.id=e.id JOIN library l ON l.id=e.id " +
            "LEFT JOIN watched w ON w.id=e.id AND w.season=e.season AND w.number=e.number " +
            "WHERE l.list NOT IN ('$DROPPED') AND e.season>0 AND e.air_date>=? AND e.air_date<=? ORDER BY e.air_date, t.title, e.season, e.number",
        arrayOf(from, to),
    ).use { c ->
        buildList {
            val watchedColumn = c.getColumnIndex("w_at")
            while (c.moveToNext()) {
                add(Airing(c.title(), Episode(c.int("e_season"), c.int("e_number"), c.str("e_title"), null, c.str("e_air"), c.str("e_still"),
                    c.int("e_runtime")), !c.isNull(watchedColumn)))
            }
        }
    }

    /** Movies on the watchlist coming out between [from] and [to]. */
    fun releasing(from: String, to: String): List<Title> = db.rawQuery(
        "SELECT t.* FROM titles t JOIN library l ON l.id=t.id WHERE t.type='movie' AND l.list='$WATCHLIST' " +
            "AND t.release_date>=? AND t.release_date<=? ORDER BY t.release_date", arrayOf(from, to),
    ).use { c -> buildList { while (c.moveToNext()) add(c.title()) } }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "tracker.db", null, 1) {
        override fun onConfigure(db: SQLiteDatabase) {
            // (the databases' updates and the screens' reading at once)
            db.enableWriteAheadLogging()
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE titles (id TEXT PRIMARY KEY, type TEXT NOT NULL, tmdb INTEGER, imdb TEXT, title TEXT NOT NULL, " +
                    "original_title TEXT, release_date TEXT, poster TEXT, backdrop TEXT, genres TEXT, runtime INTEGER DEFAULT 0, " +
                    "status TEXT, anime INTEGER DEFAULT 0, overview TEXT, details_at INTEGER DEFAULT 0)",
            )
            db.execSQL("CREATE INDEX titles_tmdb ON titles(type, tmdb)")
            db.execSQL("CREATE INDEX titles_imdb ON titles(type, imdb)")
            db.execSQL(
                "CREATE TABLE library (id TEXT PRIMARY KEY, list TEXT NOT NULL, added_at INTEGER DEFAULT 0, " +
                    "watched_at INTEGER DEFAULT 0, rating INTEGER DEFAULT 0)",
            )
            db.execSQL(
                "CREATE TABLE episodes (id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL, title TEXT, overview TEXT, " +
                    "air_date TEXT, still TEXT, runtime INTEGER DEFAULT 0, PRIMARY KEY (id, season, number))",
            )
            db.execSQL("CREATE INDEX episodes_air ON episodes(air_date)")
            db.execSQL(
                "CREATE TABLE watched (id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL, watched_at INTEGER DEFAULT 0, " +
                    "PRIMARY KEY (id, season, number))",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }
}
