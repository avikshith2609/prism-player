package com.brouken.player.tracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * "For you": what TMDB recommends for what's been watched, put in order on the device by [Taste]. Worked out
 * once a day and kept. Titles said no to are left out for good.
 */
object Recommender {

    class Pick(val title: Title, val because: List<String>, val reason: String?)

    private const val AT_ONCE = 6

    private fun file(context: Context, name: String) = File(context.filesDir, "tracker_$name.json")

    private fun prefs(context: Context) = context.getSharedPreferences("tracker", Context.MODE_PRIVATE)

    // ---- Said no to

    private fun keyOf(title: Title) = "${title.type}:${title.tmdb ?: title.imdb}"

    fun hide(context: Context, title: Title) {
        val prefs = prefs(context)
        prefs.edit().putStringSet("hidden", prefs.getStringSet("hidden", emptySet()).orEmpty() + keyOf(title)).apply()
    }

    fun hidden(context: Context): Set<String> = prefs(context).getStringSet("hidden", emptySet()).orEmpty()

    fun isHidden(hidden: Set<String>, title: Title) = keyOf(title) in hidden

    // ---- Kept

    fun save(context: Context, name: String, picks: List<Pick>) {
        val array = JSONArray()
        for (p in picks) {
            array.put(JSONObject().put("title", JSONObject(Library.toJson(p.title))).put("because", JSONArray(p.because)).put("reason", p.reason ?: ""))
        }
        val file = file(context, name)
        val temp = File(file.path + ".tmp")
        temp.writeText(JSONObject().put("at", System.currentTimeMillis()).put("picks", array).toString())
        temp.renameTo(file)
    }

    /** What was kept under [name], and when. */
    fun kept(context: Context, name: String): Pair<List<Pick>, Long>? = try {
        val o = JSONObject(file(context, name).readText())
        val array = o.getJSONArray("picks")
        (0 until array.length()).mapNotNull { i ->
            val p = array.getJSONObject(i)
            val because = p.getJSONArray("because")
            Library.fromJson(p.getJSONObject("title").toString())?.let {
                Pick(it, (0 until because.length()).map { n -> because.getString(n) }, p.optString("reason").takeIf { r -> r.isNotEmpty() })
            }
        } to o.getLong("at")
    } catch (_: Exception) {
        null
    }

    // ---- Worked out

    /** Asks TMDB and puts it all in order. Blocks; empty when there's nothing to go by, null when it can't be reached. */
    fun work(context: Context, snapshot: Snapshot): List<Pick>? {
        val now = System.currentTimeMillis()
        val liked = Taste.liked(snapshot, now)
        val seeds = Taste.seeds(liked.filter { it.title.tmdb != null }, now / 86_400_000L)
        if (seeds.isEmpty()) return emptyList()
        val found = all(seeds.map { seed ->
            Callable { seed to TrackerOnline.recommendations(context, seed.title).map { Taste.Candidate(it.title, it.rating, it.votes) } }
        })
        if (found.all { it.second.isEmpty() }) return null
        val mine = (snapshot.shows.map { it.entry.title } + snapshot.movies.map { it.entry.title }).mapNotNull { t -> t.tmdb?.let { "${t.type}:$it" } }.toHashSet()
        val hidden = hidden(context)
        val genres = Taste.genres(liked, snapshot.shows.filter { it.state == State.DROPPED }.map { it.entry.title })
        val picks = Taste.rank(found, genres, { keyOf(it) in mine || keyOf(it) in hidden }, TrackerStore.today())
            .take(150).map { Pick(it.title, it.because, null) }
        save(context, "for_you", picks)
        return picks
    }

    /** Does them a few at a time; those that fail are left out. */
    fun <T> all(work: List<Callable<T>>): List<T> {
        val pool = Executors.newFixedThreadPool(AT_ONCE)
        try {
            return pool.invokeAll(work, 60, TimeUnit.SECONDS).mapNotNull {
                try {
                    if (it.isCancelled) null else it.get()
                } catch (_: Exception) {
                    null
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
