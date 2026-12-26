package com.brouken.player.tracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** What the screens do to the library: each off the main thread, the screens told when done. */
object Library {

    /** For the databases (slow), apart from the library's own thread. */
    val net = Executors.newFixedThreadPool(3)

    /**
     * Puts a title (from a search, or the library) on [list]: first with what's known, then with its details
     * and episodes from the databases. [done] gets the id it's kept by.
     */
    fun add(context: Context, found: Title, list: String, watchedAt: Long = 0L, done: (String) -> Unit = {}) {
        val app = context.applicationContext
        net.execute {
            val title = try {
                TrackerOnline.resolve(app, found)
            } catch (_: Exception) {
                found
            }
            TrackerStore.putTitle(title)
            TrackerStore.setList(title.id, list, watchedAt)
            TrackerStore.changed()
            TrackerStore.run({}, { done(title.id) })
            if (title.detailsAt == 0L || title.isShow) {
                try {
                    if (TrackerOnline.update(app, title)) TrackerStore.changed()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun setList(id: String, list: String, watchedAt: Long = 0L) = TrackerStore.run({
        TrackerStore.setList(id, list, watchedAt)
        TrackerStore.changed()
    })

    fun remove(id: String) = TrackerStore.run({
        TrackerStore.remove(id)
        TrackerStore.changed()
    })

    fun watched(id: String, episodes: Collection<Pair<Int, Int>>, watched: Boolean, done: () -> Unit = {}) = TrackerStore.run({
        TrackerStore.setWatched(id, episodes, watched)
        TrackerStore.changed()
    }, { done() })

    // ---- A title in an intent

    fun toJson(t: Title): String = JSONObject().apply {
        put("id", t.id)
        put("type", t.type)
        t.tmdb?.let { put("tmdb", it) }
        t.imdb?.let { put("imdb", it) }
        put("title", t.title)
        t.originalTitle?.let { put("originalTitle", it) }
        t.releaseDate?.let { put("releaseDate", it) }
        t.poster?.let { put("poster", it) }
        t.backdrop?.let { put("backdrop", it) }
        put("genres", JSONArray(t.genres))
        put("runtime", t.runtime)
        t.status?.let { put("status", it) }
        put("anime", t.anime)
        t.overview?.let { put("overview", it) }
    }.toString()

    fun fromJson(text: String): Title? = try {
        val o = JSONObject(text)
        val genres = o.optJSONArray("genres")
        Title(
            id = o.getString("id"),
            type = o.getString("type"),
            tmdb = o.optInt("tmdb").takeIf { it > 0 },
            imdb = o.optString("imdb").takeIf { it.isNotBlank() },
            title = o.optString("title"),
            originalTitle = o.optString("originalTitle").takeIf { it.isNotBlank() },
            releaseDate = o.optString("releaseDate").takeIf { it.isNotBlank() },
            poster = o.optString("poster").takeIf { it.isNotBlank() },
            backdrop = o.optString("backdrop").takeIf { it.isNotBlank() },
            genres = if (genres == null) emptyList() else (0 until genres.length()).map { genres.getString(it) },
            runtime = o.optInt("runtime"),
            status = o.optString("status").takeIf { it.isNotBlank() },
            anime = o.optBoolean("anime"),
            overview = o.optString("overview").takeIf { it.isNotBlank() },
        )
    } catch (_: Exception) {
        null
    }
}
