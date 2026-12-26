package com.brouken.player.tracker

import android.content.Context
import androidx.preference.PreferenceManager
import com.brouken.player.R
import com.brouken.player.info.TitleLookup
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit

/**
 * Recommendations from an AI (Google's Gemini, with the user's own key): it's told what's been watched, and
 * says what to watch next and why, for what's asked ("a slow crime show") or in general. Each title it names is
 * looked up in the databases; one that isn't there isn't shown.
 */
object AiPicks {

    const val KEY = "geminiKey"

    /** Always Google's current Flash model (it has a free tier), so it doesn't stop as they're retired. */
    private const val MODEL = "gemini-flash-latest"
    private const val URL = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    fun key(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, "")?.trim().orEmpty()

    /** Couldn't, with something to tell the user. */
    class Failed(message: String) : Exception(message)

    private val client by lazy {
        TitleLookup.client.newBuilder().cache(null).readTimeout(100, TimeUnit.SECONDS).callTimeout(110, TimeUnit.SECONDS).build()
    }

    /** Asks for picks ([wish]: what they feel like, or null). Blocks. */
    fun ask(context: Context, snapshot: Snapshot, wish: String?): List<Recommender.Pick> {
        val prompt = prompt(snapshot, wish, System.currentTimeMillis())
        val key = key(context)
        val answer = try {
            request(key, prompt, true)
        } catch (e: Refused) {
            // (the form of the answer isn't something every version takes: it's asked for in words too)
            if (e.code != 400 || e.aboutKey) throw Failed(context.getString(R.string.tracker_ai_failed, e.message))
            try {
                request(key, prompt, false)
            } catch (again: Refused) {
                throw Failed(context.getString(R.string.tracker_ai_failed, again.message))
            }
        } catch (_: IOException) {
            throw Failed(context.getString(R.string.tracker_ai_offline))
        }
        val named = read(answer)
        val mine = (snapshot.shows.map { it.entry.title } + snapshot.movies.map { it.entry.title })
        val ids = mine.mapNotNull { t -> t.tmdb?.let { "${t.type}:$it" } }.toHashSet()
        val hidden = Recommender.hidden(context)
        val picks = Recommender.all(named.map { n -> Callable { find(context, n)?.let { Recommender.Pick(it, emptyList(), n.reason) } } })
            .filterNotNull()
            .filter { p -> "${p.title.type}:${p.title.tmdb}" !in ids && !Recommender.isHidden(hidden, p.title) && TrackerOnline.libraryId(p.title) == null }
            .distinctBy { it.title.id }
        if (picks.isEmpty()) throw Failed(context.getString(R.string.tracker_ai_nothing))
        if (wish == null) Recommender.save(context, "ai", picks)
        return picks
    }

    // ---- What it's told

    fun prompt(snapshot: Snapshot, wish: String?, now: Long): String {
        val month = SimpleDateFormat("MMM yyyy", Locale.ENGLISH)
        fun line(t: Title, rating: Int, at: Long, more: String? = null) = buildString {
            append(t.title)
            append(" (").append(listOfNotNull(t.year, if (t.anime) "anime" else if (t.isShow) "TV" else "movie", more,
                if (rating > 0) "rated $rating/10" else null, if (at > 0) month.format(Date(at)) else null).joinToString(", ")).append(')')
        }

        val shows = snapshot.shows.associateBy { it.entry.title.id }
        val watched = Taste.liked(snapshot, now).take(110).map { l ->
            val s = shows[l.title.id]
            line(l.title, l.rating, l.lastWatchedAt, s?.let { if (it.state == State.COMPLETED) "finished" else "${it.watched} episodes" })
        }
        val dropped = snapshot.shows.filter { it.state == State.DROPPED }.sortedByDescending { it.lastWatchedAt }.take(40).map { it.entry.title.title }
        val list = (snapshot.shows.filter { it.state == State.WATCHLIST || it.state == State.UPCOMING }.map { it.entry.title.title } +
            snapshot.movies.filter { it.state == State.WATCHLIST || it.state == State.UPCOMING }.sortedByDescending { it.entry.addedAt }
                .map { it.entry.title.title }).take(160)
        return buildString {
            append("You recommend movies, TV shows and anime to one person, from their viewing history.\n\n")
            append("WATCHED (the most telling first; the date is when they last watched it):\n").append(watched.joinToString("\n")).append("\n\n")
            if (dropped.isNotEmpty()) append("GAVE UP ON (a sign of what they don't like):\n").append(dropped.joinToString("; ")).append("\n\n")
            if (list.isNotEmpty()) append("ALREADY ON THEIR LIST (don't recommend these):\n").append(list.joinToString("; ")).append("\n\n")
            if (wish != null) {
                append("They ask for: ").append(JSONObject.quote(wish.take(300))).append('\n')
                append("Everything you recommend must fit that request; use the history to choose what they'd like among it.\n")
            } else {
                append("Mix movies, shows and anime in the proportion they watch them, some well known and some they may have missed.\n")
            }
            append("Recommend 18 titles that exist, are already released, and aren't in any list above. ")
            append("For each: \"title\" (its usual English title), \"year\" (first released), \"type\" (\"movie\" or \"tv\"; anime series are \"tv\"), ")
            append("and \"reason\": one short sentence (at most 18 words) to them, naming what in their history it's for. No spoilers.\n")
            append("Answer with only a JSON object: {\"picks\": [{\"title\": \"\", \"year\": 2020, \"type\": \"tv\", \"reason\": \"\"}]}")
        }
    }

    // ---- The request

    private class Refused(val code: Int, message: String) : Exception(message) {
        val aboutKey get() = message.orEmpty().contains("API key", true)
    }

    private fun request(key: String, prompt: String, formed: Boolean): String {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        if (formed) {
            val text = JSONObject().put("type", "string")
            val pick = JSONObject().put("type", "object").put("properties", JSONObject().put("title", text)
                .put("year", JSONObject().put("type", "integer"))
                .put("type", JSONObject().put("type", "string").put("enum", JSONArray(listOf("movie", "tv")))).put("reason", text))
                .put("required", JSONArray(listOf("title", "year", "type", "reason")))
            val schema = JSONObject().put("type", "object").put("properties", JSONObject().put("picks", JSONObject().put("type", "array").put("items", pick)))
                .put("required", JSONArray(listOf("picks")))
            body.put("generationConfig", JSONObject().put("responseFormat", JSONObject().put("text",
                JSONObject().put("mimeType", "APPLICATION_JSON").put("schema", schema))))
        }
        // (the key goes in a header, never in the address)
        val request = Request.Builder().url(URL).header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            val answer = response.body.string()
            if (!response.isSuccessful) {
                val message = try {
                    JSONObject(answer).getJSONObject("error").getString("message").lineSequence().first().take(200)
                } catch (_: Exception) {
                    "HTTP ${response.code}"
                }
                throw Refused(response.code, message)
            }
            return answer
        }
    }

    class Named(val title: String, val year: Int, val type: String, val reason: String)

    /** The titles in Gemini's answer (its thoughts aside). */
    fun read(answer: String): List<Named> = try {
        val parts = JSONObject(answer).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        val text = (0 until parts.length()).map { parts.getJSONObject(it) }.filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
        val picks = JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)).getJSONArray("picks")
        (0 until picks.length()).mapNotNull { i ->
            val o = picks.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").trim()
            if (title.isEmpty()) null else Named(title, o.optInt("year"), if (o.optString("type") == "movie") Title.MOVIE else Title.TV, o.optString("reason").trim())
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** The title it means, from the databases: by name, and within a year of its date. */
    private fun find(context: Context, named: Named): Title? {
        val kind = if (named.type == Title.MOVIE) TrackerOnline.Kind.MOVIES else TrackerOnline.Kind.TV
        return TrackerOnline.search(context, named.title, kind).map { it.title }.filter { t ->
            val year = t.year?.toIntOrNull()
            TrackerOnline.matches(named.title, t) >= 0.9 && (named.year == 0 || year == null || Math.abs(year - named.year) <= 1)
        }.maxByOrNull { TrackerOnline.matches(named.title, it) }
    }
}
