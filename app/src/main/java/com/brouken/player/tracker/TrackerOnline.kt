package com.brouken.player.tracker

import android.content.Context
import androidx.preference.PreferenceManager
import com.brouken.player.info.TitleLookup
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The movie databases: TMDB (with the key in the settings) for search, details, seasons and air dates, and
 * Cinemeta (no key) where there's no TMDB key. Everything here blocks: call it off the main thread.
 */
object TrackerOnline {

    enum class Kind { ALL, MOVIES, TV, ANIME }

    class Found(val title: Title, val rating: Double?)

    private const val TMDB = "https://api.themoviedb.org/3"
    private const val CINEMETA = "https://v3-cinemeta.strem.io"
    const val IMAGES = "https://image.tmdb.org/t/p/"

    fun tmdbKey(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString("tmdbKey", "")?.trim().orEmpty()

    fun mdbListKey(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString("mdblistKey", "")?.trim().orEmpty()

    /** A title's poster: its own, else (Sofa Time's movies come with none) the one Metahub has for its IMDb id. */
    fun poster(title: Title): String? = title.poster ?: title.imdb?.let { "https://images.metahub.space/poster/medium/$it/img" }

    /** Its wide picture, likewise. */
    fun backdrop(title: Title): String? = title.backdrop ?: title.imdb?.let { "https://images.metahub.space/background/medium/$it/img" }

    /** A picture's address: TMDB paths ("/abc.jpg") at a size, full addresses as they are. */
    fun image(path: String?, size: String = "w342"): String? = when {
        path.isNullOrBlank() -> null
        path.startsWith("http") -> path
        else -> IMAGES + size + path
    }

    // ---- Search

    fun search(context: Context, query: String, kind: Kind): List<Found> {
        if (query.isBlank()) return emptyList()
        val key = tmdbKey(context)
        return if (key.isNotEmpty()) tmdbSearch(key, query, kind) else cinemetaSearch(query, kind)
    }

    private fun tmdbSearch(key: String, query: String, kind: Kind): List<Found> {
        val q = "query=" + java.net.URLEncoder.encode(query, "UTF-8") + "&include_adult=false&language=" + language()
        fun results(path: String, type: String?): List<Found> {
            val body = tmdb(key, path, q) ?: return emptyList()
            val array = body.optJSONArray("results") ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val o = array.getJSONObject(i)
                val mediaType = type ?: o.str("media_type")
                if (mediaType != Title.MOVIE && mediaType != Title.TV) null else Found(tmdbSummary(o, mediaType), o.optDouble("vote_average").takeIf { it > 0 })
            }
        }
        return when (kind) {
            Kind.ALL -> results("/search/multi", null)
            Kind.MOVIES -> results("/search/movie", Title.MOVIE)
            Kind.TV -> results("/search/tv", Title.TV)
            Kind.ANIME -> (results("/search/tv", Title.TV) + results("/search/movie", Title.MOVIE)).filter { it.title.anime }
        }
    }

    private fun tmdbSummary(o: JSONObject, type: String): Title {
        val tmdb = o.optInt("id")
        val genreIds = o.optJSONArray("genre_ids")
        val animation = genreIds != null && (0 until genreIds.length()).any { genreIds.optInt(it) == 16 }
        val language = o.str("original_language")
        return Title(
            id = Title.idOf(type, null, tmdb),
            type = type,
            tmdb = tmdb,
            imdb = null,
            title = o.str(if (type == Title.TV) "name" else "title"),
            originalTitle = o.str(if (type == Title.TV) "original_name" else "original_title").takeIf { it.isNotBlank() },
            releaseDate = TrackerBackup.date(o.str(if (type == Title.TV) "first_air_date" else "release_date")),
            poster = o.str("poster_path").takeIf { it.isNotBlank() && it != "null" },
            backdrop = o.str("backdrop_path").takeIf { it.isNotBlank() && it != "null" },
            anime = animation && language in ANIME_LANGUAGES,
            overview = o.str("overview").takeIf { it.isNotBlank() },
        )
    }

    private val ANIME_LANGUAGES = setOf("ja", "ko", "zh")

    private fun cinemetaSearch(query: String, kind: Kind): List<Found> {
        val q = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        fun results(type: String): List<Found> {
            val path = if (type == Title.TV) "series" else "movie"
            val body = cinemetaGet("$CINEMETA/catalog/$path/top/search=$q.json", 24) ?: return emptyList()
            val metas = body.optJSONArray("metas") ?: return emptyList()
            return (0 until metas.length()).map { i -> metas.getJSONObject(i).let { Found(cinemetaSummary(it, type), it.str("imdbRating").toDoubleOrNull()) } }
        }
        return when (kind) {
            Kind.MOVIES -> results(Title.MOVIE)
            Kind.TV -> results(Title.TV)
            Kind.ALL -> interleave(results(Title.TV), results(Title.MOVIE))
            Kind.ANIME -> interleave(results(Title.TV), results(Title.MOVIE)).filter { f -> f.title.genres.any { it.equals("Animation", true) || it.equals("Anime", true) } }
        }
    }

    private fun <T> interleave(a: List<T>, b: List<T>): List<T> = buildList {
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let { add(it) }
            b.getOrNull(i)?.let { add(it) }
        }
    }

    private fun cinemetaSummary(o: JSONObject, type: String): Title {
        val imdb = o.str("imdb_id").ifBlank { o.str("id") }.takeIf { it.startsWith("tt") }
        val year = o.str("releaseInfo").take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }
        return Title(
            id = Title.idOf(type, imdb, null),
            type = type,
            tmdb = null,
            imdb = imdb,
            title = o.str("name"),
            releaseDate = TrackerBackup.date(o.str("released")) ?: year?.let { "$it-01-01" },
            poster = o.str("poster").takeIf { it.startsWith("http") },
            backdrop = o.str("background").takeIf { it.startsWith("http") },
            genres = strings(o.optJSONArray("genres") ?: o.optJSONArray("genre")),
            overview = o.str("description").takeIf { it.isNotBlank() },
        )
    }

    // ---- Details: everything about a title, its episodes too

    /**
     * The title's details from the databases, and its episodes for a show (null where they couldn't be
     * had). [title] is what's known so far (from a search, or the library).
     */
    fun details(context: Context, title: Title): Pair<Title, List<Episode>?>? {
        val key = tmdbKey(context)
        if (key.isNotEmpty()) {
            val tmdb = title.tmdb ?: title.imdb?.let { findTmdb(key, it, title.type) }
            if (tmdb != null) {
                return if (title.isShow) tmdbShow(key, tmdb, title) else tmdbMovie(key, tmdb, title)?.let { it to null }
            }
        }
        val imdb = title.imdb ?: return null
        return cinemeta(imdb, title)
    }

    private fun findTmdb(key: String, imdb: String, type: String): Int? {
        val body = tmdb(key, "/find/$imdb", "external_source=imdb_id") ?: return null
        val array = body.optJSONArray(if (type == Title.TV) "tv_results" else "movie_results") ?: return null
        return if (array.length() > 0) array.getJSONObject(0).optInt("id").takeIf { it > 0 } else null
    }

    private fun tmdbMovie(key: String, tmdb: Int, known: Title): Title? {
        val o = tmdb(key, "/movie/$tmdb", "append_to_response=external_ids&language=" + language()) ?: return null
        val imdb = o.str("imdb_id").takeIf { it.startsWith("tt") } ?: known.imdb
        val genres = names(o.optJSONArray("genres"))
        return Title(
            id = known.id.takeIf { known.imdb != null || imdb == null } ?: Title.idOf(Title.MOVIE, imdb, tmdb),
            type = Title.MOVIE,
            tmdb = tmdb,
            imdb = imdb,
            title = o.str("title").ifBlank { known.title },
            originalTitle = o.str("original_title").takeIf { it.isNotBlank() },
            releaseDate = TrackerBackup.date(o.str("release_date")) ?: known.releaseDate,
            poster = o.str("poster_path").takeIf { it.startsWith("/") } ?: known.poster,
            backdrop = o.str("backdrop_path").takeIf { it.startsWith("/") } ?: known.backdrop,
            genres = genres,
            runtime = o.optInt("runtime"),
            status = o.str("status").takeIf { it.isNotBlank() },
            anime = genres.any { it.equals("Animation", true) } && o.str("original_language") in ANIME_LANGUAGES,
            overview = o.str("overview").takeIf { it.isNotBlank() } ?: known.overview,
            detailsAt = System.currentTimeMillis(),
        )
    }

    private fun tmdbShow(key: String, tmdb: Int, known: Title): Pair<Title, List<Episode>?>? {
        val o = tmdb(key, "/tv/$tmdb", "append_to_response=external_ids&language=" + language()) ?: return null
        val imdb = o.optJSONObject("external_ids")?.str("imdb_id")?.takeIf { it.startsWith("tt") } ?: known.imdb
        val genres = names(o.optJSONArray("genres"))
        val runtimes = o.optJSONArray("episode_run_time")
        val runtime = if (runtimes != null && runtimes.length() > 0) runtimes.optInt(0) else known.runtime
        val title = Title(
            id = known.id.takeIf { known.imdb != null || imdb == null } ?: Title.idOf(Title.TV, imdb, tmdb),
            type = Title.TV,
            tmdb = tmdb,
            imdb = imdb,
            title = o.str("name").ifBlank { known.title },
            originalTitle = o.str("original_name").takeIf { it.isNotBlank() },
            releaseDate = TrackerBackup.date(o.str("first_air_date")) ?: known.releaseDate,
            poster = o.str("poster_path").takeIf { it.startsWith("/") } ?: known.poster,
            backdrop = o.str("backdrop_path").takeIf { it.startsWith("/") } ?: known.backdrop,
            genres = genres,
            runtime = runtime,
            status = o.str("status").takeIf { it.isNotBlank() },
            anime = genres.any { it.equals("Animation", true) } && o.str("original_language") in ANIME_LANGUAGES,
            overview = o.str("overview").takeIf { it.isNotBlank() } ?: known.overview,
            detailsAt = System.currentTimeMillis(),
        )
        // The seasons: only those that may have changed are asked for again (new ones, ones still airing, ones
        // whose episode count differs from what's kept)
        val kept = TrackerStore.episodes(known.id).groupBy { it.season }
        val today = TrackerStore.today()
        val seasons = o.optJSONArray("seasons") ?: JSONArray()
        val episodes = ArrayList<Episode>()
        for (i in 0 until seasons.length()) {
            val season = seasons.getJSONObject(i)
            val number = season.optInt("season_number")
            val count = season.optInt("episode_count")
            val have = kept[number].orEmpty()
            val settled = have.size == count && have.isNotEmpty() && have.all { it.airDate != null && it.airDate < today } &&
                (have.maxOf { it.airDate ?: "" }) < daysAgo(60)
            if (settled) {
                episodes += have
                continue
            }
            val body = tmdb(key, "/tv/$tmdb/season/$number", "language=" + language())
            if (body == null) {
                episodes += have
                continue
            }
            val list = body.optJSONArray("episodes") ?: continue
            for (j in 0 until list.length()) {
                val e = list.getJSONObject(j)
                episodes += Episode(
                    season = e.optInt("season_number", number),
                    number = e.optInt("episode_number"),
                    title = e.str("name").takeIf { it.isNotBlank() },
                    overview = e.str("overview").takeIf { it.isNotBlank() },
                    airDate = TrackerBackup.date(e.str("air_date")),
                    still = e.str("still_path").takeIf { it.startsWith("/") },
                    runtime = e.optInt("runtime"),
                )
            }
        }
        return title to episodes.takeIf { it.isNotEmpty() }
    }

    private fun cinemeta(imdb: String, known: Title): Pair<Title, List<Episode>?>? {
        val path = if (known.isShow) "series" else "movie"
        val meta = cinemetaGet("$CINEMETA/meta/$path/$imdb.json", 12)?.optJSONObject("meta") ?: return null
        val runtime = Regex("(\\d+)").find(meta.str("runtime"))?.groupValues?.get(1)?.toIntOrNull() ?: known.runtime
        val genres = strings(meta.optJSONArray("genres") ?: meta.optJSONArray("genre")).ifEmpty { known.genres }
        val title = known.copy(
            imdb = imdb,
            title = meta.str("name").ifBlank { known.title },
            releaseDate = TrackerBackup.date(meta.str("released")) ?: known.releaseDate,
            poster = known.poster ?: meta.str("poster").takeIf { it.startsWith("http") },
            backdrop = known.backdrop ?: meta.str("background").takeIf { it.startsWith("http") },
            genres = genres,
            runtime = runtime,
            status = meta.str("status").takeIf { it.isNotBlank() } ?: known.status,
            overview = known.overview ?: meta.str("description").takeIf { it.isNotBlank() },
            detailsAt = System.currentTimeMillis(),
        )
        if (!known.isShow) return title to null
        val videos = meta.optJSONArray("videos") ?: return title to null
        val episodes = (0 until videos.length()).mapNotNull { i ->
            val v = videos.getJSONObject(i)
            val season = v.optInt("season", -1)
            val number = v.optInt("episode", v.optInt("number", -1))
            if (season < 0 || number < 0) null else Episode(
                season = season,
                number = number,
                title = (v.str("name").ifBlank { v.str("title") }).takeIf { it.isNotBlank() },
                overview = (v.str("overview").ifBlank { v.str("description") }).takeIf { it.isNotBlank() },
                airDate = TrackerBackup.date(v.str("released").ifBlank { v.str("firstAired") }),
                still = v.str("thumbnail").takeIf { it.startsWith("http") },
            )
        }
        return title to episodes.takeIf { it.isNotEmpty() }
    }

    // ---- Keeping the library up to date

    private const val AT_ONCE = 6

    /**
     * Asks the databases again about the shows that may have new episodes (still airing, or not asked about
     * for a long time), the movies still to come out, and whatever has no poster yet: at most [most] of them,
     * the longest unasked first. Returns how many were updated.
     */
    fun refresh(context: Context, most: Int = 40): Int {
        val now = System.currentTimeMillis()
        val day = 24L * 3600 * 1000
        val today = TrackerStore.today()
        val due = TrackerStore.allEntries().filter { e ->
            val t = e.title
            val age = now - t.detailsAt
            when {
                t.detailsAt == 0L && t.poster == null -> true
                e.list == TrackerStore.DROPPED -> false
                t.isShow -> age > (if (TrackerStore.ended(t.status)) 30 * day else day / 2)
                e.list == TrackerStore.WATCHLIST -> (t.releaseDate == null || t.releaseDate > today) && age > 3 * day
                else -> false
            }
            // (what's being followed before the rest)
        }.sortedWith(compareBy({ it.title.detailsAt }, { it.list != TrackerStore.TRACKING })).take(most)
        if (due.isEmpty()) return 0
        val updated = AtomicInteger()
        val pool = Executors.newFixedThreadPool(AT_ONCE)
        for (entry in due) {
            pool.execute {
                try {
                    // (shown as they come in, a batch at a time)
                    if (update(context, entry.title) && updated.incrementAndGet() % 60 == 0) TrackerStore.changed()
                } catch (_: Exception) {
                }
            }
        }
        pool.shutdown()
        pool.awaitTermination(15, TimeUnit.MINUTES)
        if (updated.get() > 0) TrackerStore.changed()
        return updated.get()
    }

    /** Gets [title]'s details again and keeps them (its episodes too). */
    fun update(context: Context, title: Title): Boolean {
        val (fresh, episodes) = details(context, title) ?: return false
        // (kept under the id it's known by in the library)
        val kept = fresh.copy(id = title.id)
        TrackerStore.putTitle(kept, keepDetails = false)
        // Cinemeta numbers some shows' seasons its own way: it fills in a show with no episodes, but never
        // replaces TMDB's, which what's watched goes by
        val fromTmdb = tmdbKey(context).isNotEmpty()
        if (episodes != null && (fromTmdb || TrackerStore.episodes(title.id).isEmpty())) {
            TrackerStore.putEpisodes(title.id, episodes, replace = true)
        }
        return true
    }

    /**
     * A search result as it goes into the library: with its IMDb id (which the library keeps titles by), and
     * under the id it already has there if it's in it.
     */
    fun resolve(context: Context, found: Title): Title {
        TrackerStore.existingId(found.type, found.imdb, found.tmdb)?.let { return TrackerStore.title(it) ?: found }
        val key = tmdbKey(context)
        var imdb = found.imdb
        if (imdb == null && found.tmdb != null && key.isNotEmpty()) {
            val path = if (found.isShow) "/tv/${found.tmdb}/external_ids" else "/movie/${found.tmdb}/external_ids"
            imdb = tmdb(key, path)?.str("imdb_id")?.takeIf { it.startsWith("tt") }
            TrackerStore.existingId(found.type, imdb, null)?.let { return TrackerStore.title(it) ?: found }
        }
        return found.copy(id = Title.idOf(found.type, imdb, found.tmdb), imdb = imdb)
    }

    /** The id a search result is kept by in the library, if it's in it (no network). */
    fun libraryId(found: Title): String? =
        TrackerStore.existingId(found.type, found.imdb, found.tmdb)?.takeIf { TrackerStore.list(it) != null }

    // ---- Requests

    private fun tmdb(key: String, path: String, params: String = ""): JSONObject? {
        val bearer = key.startsWith("eyJ")
        val query = listOfNotNull(if (bearer) null else "api_key=$key", params.takeIf { it.isNotEmpty() }).joinToString("&")
        val request = Request.Builder().url("$TMDB$path?$query".toHttpUrl())
            .apply { if (bearer) header("Authorization", "Bearer $key") }
            .header("Accept", "application/json")
            .build()
        return try {
            TitleLookup.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else JSONObject(response.body.string())
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Cinemeta, no older than [hours]: the player keeps its answers a month (artwork and plots hardly
     * change), but new episodes and air dates come in all the time.
     */
    private fun cinemetaGet(url: String, hours: Int): JSONObject? {
        val request = Request.Builder().url(url).cacheControl(CacheControl.Builder().maxAge(hours, TimeUnit.HOURS).build()).build()
        return TitleLookup.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else JSONObject(response.body.string())
        }
    }

    /** A text, or "" when there's none (org.json reads a null as "null"). */
    private fun JSONObject.str(name: String): String = if (isNull(name)) "" else optString(name)

    private fun language(): String = Locale.getDefault().toLanguageTag()

    private fun daysAgo(days: Int): String = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        .format(java.util.Date(System.currentTimeMillis() - days * 24L * 3600 * 1000))

    private fun names(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it)?.str("name")?.takeIf { s -> s.isNotBlank() } }

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }
}
