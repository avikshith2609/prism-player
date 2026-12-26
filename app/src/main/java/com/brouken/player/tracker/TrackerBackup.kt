package com.brouken.player.tracker

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Bringing a library in (Sofa Time's export, or Prism Player's own) and taking it out (Prism Player's
 * export: a zip with everything, the episodes of each show included, so it restores without the internet).
 */
object TrackerBackup {

    class Result(val movies: Int, val shows: Int, val episodes: Int, val fixed: Int)

    private const val OWN_FILE = "prism_tracker.json"
    private val SOFA_FILES = setOf("watchedMovie", "watchlistMovie", "stopWatchingMovie", "watchedShow", "watchlistShow", "stopWatchingShow")

    /** Reads the zip at [uri] (on the database thread). Merges into what's there. */
    fun import(context: Context, uri: Uri): Result {
        val sofa = HashMap<String, MutableList<JSONObject>>()
        var own: List<JSONObject>? = null
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Can't open the file" }
            val zip = ZipInputStream(input)
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.substringAfterLast('/')
                if (entry.isDirectory || !name.endsWith(".json")) continue
                val reader = JsonReader(InputStreamReader(object : java.io.FilterInputStream(zip) {
                    override fun close() {}
                }, Charsets.UTF_8))
                if (name == OWN_FILE) {
                    own = readOwn(reader)
                } else {
                    val kind = name.substringBefore('_')
                    sofa.getOrPut(kind) { ArrayList() }.addAll(readArray(reader))
                }
            }
        }
        val db = TrackerStore.db
        db.beginTransaction()
        try {
            val result = own?.let { importOwn(it) } ?: run {
                require(sofa.keys.any { it in SOFA_FILES }) { context.getString(com.brouken.player.R.string.tracker_import_unknown) }
                importSofa(sofa)
            }
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
            TrackerStore.changed()
        }
    }

    // ---- Sofa Time

    private fun importSofa(files: Map<String, List<JSONObject>>): Result {
        var movies = 0
        var shows = 0
        var episodes = 0
        var fixed = 0
        val watchedMovies = HashSet<String>()
        for (o in files["watchedMovie"].orEmpty()) {
            val title = sofaTitle(o, Title.MOVIE)
            TrackerStore.putTitle(title)
            TrackerStore.putEntry(title.id, TrackerStore.WATCHED, time(o.optString("addedDate")), time(o.optString("watchedAt")), o.optInt("rating"))
            watchedMovies += title.id
            movies++
        }
        for (o in files["watchlistMovie"].orEmpty()) {
            val title = sofaTitle(o, Title.MOVIE)
            if (title.id in watchedMovies) {
                // Sofa Time keeps a movie on the watchlist after it's watched: it's one or the other
                fixed++
                continue
            }
            // (watched here since the export was made: it stays watched)
            if (TrackerStore.list(title.id).let { it != null && it != TrackerStore.WATCHLIST }) continue
            TrackerStore.putTitle(title)
            TrackerStore.putEntry(title.id, TrackerStore.WATCHLIST, time(o.optString("addedDate").ifBlank { o.optString("listedAt") }), 0L, o.optInt("rating"))
            movies++
        }
        for (o in files["stopWatchingMovie"].orEmpty()) {
            val title = sofaTitle(o, Title.MOVIE)
            if (title.id in watchedMovies) continue
            TrackerStore.putTitle(title)
            TrackerStore.putEntry(title.id, TrackerStore.DROPPED, time(o.optString("addedDate")), 0L, o.optInt("rating"))
        }

        val tracked = HashSet<String>()
        for (o in files["watchedShow"].orEmpty()) {
            val title = sofaTitle(o, Title.TV)
            TrackerStore.putTitle(title)
            TrackerStore.putEpisodes(title.id, sofaEpisodes(o), replace = true)
            val seen = ArrayList<Triple<Int, Int, Long>>()
            val seasons = o.optJSONArray("seasons")
            for (i in 0 until (seasons?.length() ?: 0)) {
                val season = seasons!!.getJSONObject(i)
                val list = season.optJSONArray("episodes") ?: continue
                for (j in 0 until list.length()) {
                    val e = list.getJSONObject(j)
                    seen += Triple(season.optInt("number"), e.optInt("number"), time(e.optString("addedDate")))
                }
            }
            for ((s, n, at) in seen) {
                TrackerStore.db.execSQL(
                    "INSERT OR REPLACE INTO watched (id, season, number, watched_at) VALUES (?,?,?,?)",
                    arrayOf<Any>(title.id, s, n, at),
                )
            }
            episodes += seen.size
            TrackerStore.putEntry(title.id, TrackerStore.TRACKING, time(o.optString("addedDate")), time(o.optString("watchedAt")), o.optInt("rating"))
            tracked += title.id
            shows++
        }
        for (o in files["watchlistShow"].orEmpty()) {
            val title = sofaTitle(o, Title.TV)
            if (title.id in tracked) {
                // (watched, so not "to watch" any more)
                fixed++
                continue
            }
            if (TrackerStore.list(title.id).let { it != null && it != TrackerStore.WATCHLIST }) continue
            TrackerStore.putTitle(title)
            TrackerStore.putEpisodes(title.id, sofaEpisodes(o), replace = true)
            TrackerStore.putEntry(title.id, TrackerStore.WATCHLIST, time(o.optString("addedDate")), 0L, o.optInt("rating"))
            shows++
        }
        for (o in files["stopWatchingShow"].orEmpty()) {
            val title = sofaTitle(o, Title.TV)
            val list = if (o.optString("archive_type") == "hold") TrackerStore.HOLD else TrackerStore.DROPPED
            if (title.id !in tracked) {
                TrackerStore.putTitle(title)
                TrackerStore.putEpisodes(title.id, sofaEpisodes(o), replace = true)
                shows++
            }
            TrackerStore.db.execSQL(
                "INSERT OR REPLACE INTO library (id, list, added_at, watched_at, rating) VALUES (?,?,?,?,?)",
                arrayOf<Any>(title.id, list, time(o.optString("addedDate")), time(o.optString("watchedAt")), o.optInt("rating")),
            )
        }
        return Result(movies, shows, episodes, fixed)
    }

    private fun sofaTitle(o: JSONObject, type: String): Title {
        val catalog = o.optJSONObject("sofatime_catalog_v1")
        val tmdb = o.optInt("tmdb").takeIf { it > 0 } ?: catalog?.optInt("tmdbId")?.takeIf { it > 0 }
        val imdb = o.optString("imdb").takeIf { it.startsWith("tt") } ?: catalog?.optString("imdbId")?.takeIf { it.startsWith("tt") }
        val genres = o.optJSONArray("genres").strings()
        val original = catalog?.optString("originalTitle")?.takeIf { it.isNotBlank() }
        return Title(
            id = TrackerStore.existingId(type, imdb, tmdb) ?: Title.idOf(type, imdb, tmdb),
            type = type,
            tmdb = tmdb,
            imdb = imdb,
            title = o.optString("title").ifBlank { catalog?.optString("title") ?: "" },
            originalTitle = original,
            releaseDate = date(o.optString("release_date").ifBlank { catalog?.optString("releaseDate") ?: "" }),
            poster = catalog?.optString("posterPath")?.takeIf { it.isNotBlank() },
            backdrop = catalog?.optString("backdropPath")?.takeIf { it.isNotBlank() },
            genres = genres,
            runtime = o.optInt("runtime"),
            status = catalog?.optString("showStatus")?.takeIf { it.isNotBlank() },
            anime = isAnime(genres, original),
        )
    }

    private fun sofaEpisodes(o: JSONObject): List<Episode> {
        val seasons = o.optJSONObject("sofatime_catalog_v1")?.optJSONArray("seasons") ?: return emptyList()
        val list = ArrayList<Episode>()
        for (i in 0 until seasons.length()) {
            val episodes = seasons.getJSONObject(i).optJSONArray("episodes") ?: continue
            for (j in 0 until episodes.length()) {
                val e = episodes.getJSONObject(j)
                list += Episode(
                    season = e.optInt("season"),
                    number = e.optInt("number"),
                    title = e.optString("title").takeIf { it.isNotBlank() },
                    overview = e.optString("description").takeIf { it.isNotBlank() },
                    airDate = date(e.optString("airDate")),
                    still = e.optString("imagePath").takeIf { it.isNotBlank() },
                    runtime = e.optInt("runtime"),
                )
            }
        }
        return list
    }

    /** Animation from Japan (or Korea, China), going by the original title's script. */
    fun isAnime(genres: List<String>, original: String?): Boolean =
        genres.any { it.equals("Animation", true) || it.equals("Anime", true) } &&
            original?.any { Character.UnicodeScript.of(it.code) in ASIAN } == true

    private val ASIAN = setOf(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HAN,
        Character.UnicodeScript.HANGUL)

    // ---- Prism Player's own format

    /** Writes everything to [uri] as a zip (on the database thread). Returns how many titles. */
    fun export(context: Context, uri: Uri): Int {
        val entries = TrackerStore.allEntries()
        context.contentResolver.openOutputStream(uri, "wt").use { out ->
            requireNotNull(out) { "Can't write the file" }
            val zip = ZipOutputStream(out)
            zip.putNextEntry(ZipEntry(OWN_FILE))
            val writer = JsonWriter(OutputStreamWriter(zip, Charsets.UTF_8))
            writer.setIndent("")
            writer.beginObject()
            writer.name("format").value("prism-player-tracker")
            writer.name("version").value(1)
            writer.name("exportedAt").value(iso(System.currentTimeMillis()))
            writer.name("titles").beginArray()
            for (entry in entries) {
                val t = entry.title
                writer.beginObject()
                writer.name("id").value(t.id)
                writer.name("type").value(t.type)
                t.tmdb?.let { writer.name("tmdb").value(it.toLong()) }
                t.imdb?.let { writer.name("imdb").value(it) }
                writer.name("title").value(t.title)
                t.originalTitle?.let { writer.name("originalTitle").value(it) }
                t.releaseDate?.let { writer.name("releaseDate").value(it) }
                t.poster?.let { writer.name("poster").value(it) }
                t.backdrop?.let { writer.name("backdrop").value(it) }
                writer.name("genres").beginArray().also { t.genres.forEach { g -> writer.value(g) } }.endArray()
                writer.name("runtime").value(t.runtime.toLong())
                t.status?.let { writer.name("status").value(it) }
                writer.name("anime").value(t.anime)
                t.overview?.let { writer.name("overview").value(it) }
                writer.name("list").value(entry.list)
                writer.name("addedAt").value(iso(entry.addedAt))
                if (entry.watchedAt > 0) writer.name("watchedAt").value(iso(entry.watchedAt))
                if (entry.rating > 0) writer.name("rating").value(entry.rating.toLong())
                if (t.isShow) {
                    writer.name("episodes").beginArray()
                    for (e in TrackerStore.episodes(t.id)) {
                        writer.beginObject()
                        writer.name("s").value(e.season.toLong()).name("e").value(e.number.toLong())
                        e.title?.let { writer.name("title").value(it) }
                        e.airDate?.let { writer.name("airDate").value(it) }
                        e.still?.let { writer.name("still").value(it) }
                        if (e.runtime > 0) writer.name("runtime").value(e.runtime.toLong())
                        e.overview?.let { writer.name("overview").value(it) }
                        writer.endObject()
                    }
                    writer.endArray()
                    writer.name("watched").beginArray()
                    for ((key, at) in TrackerStore.watched(t.id).entries.sortedBy { it.key.first * 10_000 + it.key.second }) {
                        writer.beginArray().value(key.first.toLong()).value(key.second.toLong()).value(iso(at)).endArray()
                    }
                    writer.endArray()
                }
                writer.endObject()
            }
            writer.endArray()
            writer.endObject()
            writer.flush()
            zip.closeEntry()
            zip.finish()
        }
        return entries.size
    }

    private fun readOwn(reader: JsonReader): List<JSONObject> {
        val titles = ArrayList<JSONObject>()
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() == "titles") titles += readArray(reader) else reader.skipValue()
        }
        reader.endObject()
        return titles
    }

    private fun importOwn(titles: List<JSONObject>): Result {
        var movies = 0
        var shows = 0
        var episodes = 0
        for (o in titles) {
            val type = o.optString("type")
            val title = Title(
                id = o.optString("id"),
                type = type,
                tmdb = o.optInt("tmdb").takeIf { it > 0 },
                imdb = o.optString("imdb").takeIf { it.isNotBlank() },
                title = o.optString("title"),
                originalTitle = o.optString("originalTitle").takeIf { it.isNotBlank() },
                releaseDate = o.optString("releaseDate").takeIf { it.isNotBlank() },
                poster = o.optString("poster").takeIf { it.isNotBlank() },
                backdrop = o.optString("backdrop").takeIf { it.isNotBlank() },
                genres = o.optJSONArray("genres").strings(),
                runtime = o.optInt("runtime"),
                status = o.optString("status").takeIf { it.isNotBlank() },
                anime = o.optBoolean("anime"),
                overview = o.optString("overview").takeIf { it.isNotBlank() },
            )
            if (title.id.isBlank()) continue
            TrackerStore.putTitle(title)
            TrackerStore.putEntry(title.id, o.optString("list", TrackerStore.WATCHLIST), time(o.optString("addedAt")),
                time(o.optString("watchedAt")), o.optInt("rating"))
            if (title.isShow) {
                shows++
                val list = o.optJSONArray("episodes")
                if (list != null) {
                    TrackerStore.putEpisodes(title.id, (0 until list.length()).map { i ->
                        val e = list.getJSONObject(i)
                        Episode(e.optInt("s"), e.optInt("e"), e.optString("title").takeIf { it.isNotBlank() },
                            e.optString("overview").takeIf { it.isNotBlank() }, e.optString("airDate").takeIf { it.isNotBlank() },
                            e.optString("still").takeIf { it.isNotBlank() }, e.optInt("runtime"))
                    }, replace = true)
                }
                val seen = o.optJSONArray("watched")
                for (i in 0 until (seen?.length() ?: 0)) {
                    val w = seen!!.getJSONArray(i)
                    TrackerStore.db.execSQL(
                        "INSERT OR REPLACE INTO watched (id, season, number, watched_at) VALUES (?,?,?,?)",
                        arrayOf<Any>(title.id, w.getInt(0), w.getInt(1), time(w.optString(2))),
                    )
                    episodes++
                }
            } else {
                movies++
            }
        }
        return Result(movies, shows, episodes, 0)
    }

    // ---- JSON, read as it streams

    private fun readArray(reader: JsonReader): List<JSONObject> {
        val list = ArrayList<JSONObject>()
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return list
        }
        reader.beginArray()
        while (reader.hasNext()) {
            val value = readValue(reader)
            if (value is JSONObject) list += value
        }
        reader.endArray()
        return list
    }

    private fun readValue(reader: JsonReader): Any? = when (reader.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val o = JSONObject()
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                // (a null is left out: optString would read it as "null")
                readValue(reader)?.let { o.put(name, it) }
            }
            reader.endObject()
            o
        }
        JsonToken.BEGIN_ARRAY -> {
            val a = JSONArray()
            reader.beginArray()
            while (reader.hasNext()) a.put(readValue(reader) ?: JSONObject.NULL)
            reader.endArray()
            a
        }
        JsonToken.STRING -> reader.nextString()
        JsonToken.NUMBER -> reader.nextString().let { it.toLongOrNull() ?: it.toDoubleOrNull() ?: 0 }
        JsonToken.BOOLEAN -> reader.nextBoolean()
        JsonToken.NULL -> { reader.nextNull(); null }
        else -> { reader.skipValue(); null }
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

    // ---- Dates

    /** "2020-01-13T00:00:00Z" (or "2020-01-13") to "2020-01-13". */
    fun date(text: String?): String? = text?.takeIf { it.length >= 10 && it[4] == '-' }?.substring(0, 10)

    private val ISO = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    fun time(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        return try {
            synchronized(ISO) { ISO.parse(text.substring(0, minOf(19, text.length)) + "Z")?.time ?: 0L }
        } catch (_: Exception) {
            0L
        }
    }

    fun iso(time: Long): String = synchronized(ISO) { ISO.format(Date(time)) }
}
