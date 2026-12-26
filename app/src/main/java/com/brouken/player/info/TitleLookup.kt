package com.brouken.player.info

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * The show or film behind a release name, from Stremio's Cinemeta catalogue: its IMDb id (for the
 * content warnings) and its logo and backdrop (for the loading screen, as in Nuvio). Nuvio doesn't send
 * these to external players. Only a title whose name matches exactly is used, and when the year is
 * known (from the release name), only one released that year (give or take one, as release dates differ
 * between countries): "Blade Runner 2049" is never taken for "Blade Runner" (1982).
 */
object TitleLookup {

    class Meta(
        @JvmField val imdbId: String,
        @JvmField val name: String,
        @JvmField val logoUrl: String,
        @JvmField val backgroundUrl: String,
        /** The catalogue's genres ("Animation", "Comedy"); empty when it has none. */
        @JvmField val genres: List<String> = emptyList(),
        /** Country of origin as the catalogue writes it ("Japan", "United States"); empty when unknown. */
        @JvmField val country: String = "",
    ) {
        /** Animation from Japan: anime (the upscaler picks Anime4K for it). */
        fun isJapaneseAnimation(): Boolean = isAnimation() && country.contains("Japan", ignoreCase = true)

        fun isAnimation(): Boolean = genres.any { it.equals("Animation", ignoreCase = true) || it.equals("Anime", ignoreCase = true) }
    }

    fun interface MetaCallback {
        fun onResult(meta: Meta?)
    }

    fun interface ImageCallback {
        fun onResult(bitmap: Bitmap?)
    }

    fun interface Handle {
        fun cancel()
    }

    private const val CINEMETA = "https://v3-cinemeta.strem.io"
    private const val METAHUB = "https://images.metahub.space"
    private const val IMDB_SUGGEST = "https://v3.sg.media-imdb.com/suggestion"
    private const val APP_AGENT = "PrismPlayer/1.0 (https://github.com/avikshith2609/prism-player) okhttp"
    // (IMDb's search answers browsers)
    private const val BROWSER_AGENT = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36"

    /** Where titles' pages, logos and artwork are kept between sessions (set by [init]). */
    private var cacheDir: java.io.File? = null

    /** Keeps what was looked up (a title's page, its logo) on the device, so the next time it's at hand at once. */
    @JvmStatic
    fun init(context: android.content.Context) {
        if (cacheDir == null) {
            cacheDir = java.io.File(context.applicationContext.cacheDir, "titles")
        }
    }

    // (titles' pages and artwork hardly change: kept a month, whatever the servers say)
    private val CACHED_HOSTS = setOf("images.metahub.space", "v3-cinemeta.strem.io", "v3.sg.media-imdb.com", "image.tmdb.org")
    private const val CACHE_SECONDS = 30 * 24 * 3600

    internal val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
        cacheDir?.let { dir ->
            // (room for a whole library's posters)
            builder.cache(okhttp3.Cache(dir, 200L * 1024 * 1024))
            builder.addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                val image = response.header("Content-Type")?.startsWith("image/") == true
                if (response.isSuccessful && (image || chain.request().url.host in CACHED_HOSTS)) {
                    response.newBuilder()
                        .header("Cache-Control", "public, max-age=$CACHE_SECONDS")
                        .removeHeader("Pragma")
                        .removeHeader("Expires")
                        .build()
                } else {
                    response
                }
            }
        }
        builder.build()
    }

    /** Logos and artwork decoded this session, by address and width (up to 32 MB of them). */
    private val images = object : android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lookups = HashMap<String, CompletableDeferred<Meta?>>()

    @JvmStatic
    fun find(title: String, year: String?, series: Boolean, callback: MetaCallback): Handle {
        val job = scope.launch {
            val meta = try {
                findMeta(title, year, series)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            callback.onResult(meta)
        }
        return Handle { job.cancel() }
    }

    /** Downloads an image, scaled down to at most [maxWidthPx] wide. */
    @JvmStatic
    fun loadImage(url: String, maxWidthPx: Int, callback: ImageCallback): Handle {
        val key = "$maxWidthPx|$url"
        images.get(key)?.let {
            callback.onResult(it)
            return Handle { }
        }
        val job = scope.launch {
            val bitmap = try {
                withContext(Dispatchers.IO) { downloadImage(url, maxWidthPx) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                images.put(key, bitmap)
            }
            callback.onResult(bitmap)
        }
        return Handle { job.cancel() }
    }

    /**
     * The title by its IMDb id, when the app that sent the video gave it (no search, so no wrong
     * match): its page from Cinemeta, or at least its artwork's addresses.
     */
    @JvmStatic
    fun findById(imdbId: String, title: String?, year: String?, series: Boolean, callback: MetaCallback): Handle {
        val job = scope.launch {
            val meta = try {
                withContext(Dispatchers.IO) {
                    (fullMeta(if (series) "series" else "movie", imdbId) ?: fullMeta(if (series) "movie" else "series", imdbId))
                        ?.let { toMeta(it) }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
                // (an episode's own id, say: the title's name finds the show)
                ?: (if (!title.isNullOrEmpty()) try { findMeta(title, year, series) } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                } else null)
                ?: Meta(
                imdbId = imdbId,
                name = "",
                logoUrl = "$METAHUB/logo/medium/$imdbId/img",
                backgroundUrl = "$METAHUB/background/medium/$imdbId/img",
            )
            callback.onResult(meta)
        }
        return Handle { job.cancel() }
    }

    /** One lookup per title, shared (the loading screen and the content warnings both ask). */
    internal suspend fun findMeta(title: String, year: String?, series: Boolean): Meta? {
        val key = "${if (series) "series" else "movie"}|${normalize(title)}|${year ?: ""}"
        val existing = lookups[key]
        if (existing != null) {
            return existing.await()
        }
        val deferred = CompletableDeferred<Meta?>()
        lookups[key] = deferred
        val meta = try {
            withContext(Dispatchers.IO) {
                (search(title, year, series)
                    // "Wonder Woman 1984" sent without a release year reads as "Wonder Woman" (1984):
                    // try the year as part of the name too
                    ?: if (year != null && !series) search("$title $year", null, false) else null)
                    ?.let { withOrigin(it, series) }
            }
        } catch (cancel: CancellationException) {
            lookups.remove(key)
            deferred.complete(null)
            throw cancel
        } catch (_: Exception) {
            null
        }
        if (meta == null) {
            // (not kept: a network error now shouldn't hide the title for the rest of the session)
            lookups.remove(key)
        }
        deferred.complete(meta)
        return meta
    }

    /** Search results may leave out the genres and the country (for anime): from the title's own page. */
    private fun withOrigin(meta: Meta, series: Boolean): Meta {
        if (meta.country.isNotEmpty() && meta.genres.isNotEmpty()) {
            return meta
        }
        val full = try {
            fullMeta(if (series) "series" else "movie", meta.imdbId)
        } catch (_: Exception) {
            null
        } ?: return meta
        return Meta(
            imdbId = meta.imdbId,
            name = meta.name,
            logoUrl = meta.logoUrl,
            backgroundUrl = meta.backgroundUrl,
            genres = meta.genres.ifEmpty { strings(full.optJSONArray("genres") ?: full.optJSONArray("genre")) },
            country = meta.country.ifEmpty { full.optString("country") },
        )
    }

    internal fun get(url: String, userAgent: String = APP_AGENT): String? {
        val request = Request.Builder().url(url).header("Accept", "application/json")
            // Wikimedia asks for a user agent that names the app
            .header("User-Agent", userAgent)
            .get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body.string()
        }
    }

    private fun search(title: String, year: String?, series: Boolean): Meta? {
        val type = if (series) "series" else "movie"
        val wantedYear = year?.toIntOrNull()
        val catalogue = searchCatalogue(title, wantedYear, series, type)
        if (catalogue.meta != null || catalogue.ambiguous) {
            return catalogue.meta
        }
        // Not in the catalogue under that name: IMDb's own search, which knows every name a title has
        // been released under ("Laapataa Ladies" is "Lost Ladies")
        return searchImdb(title, wantedYear, series, type)
    }

    private class Found(val meta: Meta?, val ambiguous: Boolean = false)

    private class Candidate(val id: String, val name: String, val year: Int?)

    private fun searchCatalogue(title: String, wantedYear: Int?, series: Boolean, type: String): Found {
        val query = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val body = get("$CINEMETA/catalog/$type/top/search=$query.json") ?: return Found(null)
        val metas = JSONObject(body).optJSONArray("metas") ?: return Found(null)
        val wanted = normalize(title)
        var nameOnly: JSONObject? = null
        var nameOnlyCount = 0
        var sameYearPrefix: JSONObject? = null
        val results = ArrayList<JSONObject>()
        for (i in 0 until metas.length()) {
            val meta = metas.optJSONObject(i) ?: continue
            if (!imdbId(meta).startsWith("tt")) continue
            results.add(meta)
            val name = normalize(meta.optString("name"))
            val releasedYear = yearOf(meta)
            val sameYear = wantedYear != null && releasedYear != null && kotlin.math.abs(releasedYear - wantedYear) <= 1
            if (name == wanted) {
                if (wantedYear == null || sameYear) {
                    return Found(toMeta(meta))
                }
                // The year doesn't match: only when the catalogue has no year for it (films), or for a
                // show whose release name carries an episode's year rather than the show's
                if (releasedYear == null || series) {
                    nameOnly = meta
                    nameOnlyCount++
                }
            } else if (!series && sameYear && sameYearPrefix == null && name.isNotEmpty()
                && (wanted.startsWith("$name ") || name.startsWith("$wanted "))
            ) {
                // A film of the same year whose name is the start of the other: the release says
                // "Dune Part One 2021", the catalogue "Dune" (2021)
                sameYearPrefix = meta
            }
        }
        sameYearPrefix?.let { return Found(toMeta(it)) }
        // Only if there's no doubt about which one
        if (nameOnlyCount == 1) return Found(toMeta(nameOnly!!))
        if (nameOnlyCount > 1) return Found(null, ambiguous = true)

        // Anime and foreign titles are often listed under their original name ("Fûru Naito" for "Fool
        // Night"): the first results' own pages give their English name
        var checked = 0
        for (meta in results) {
            if (checked >= 3) break
            if (normalize(meta.optString("name")) == wanted) continue
            checked++
            val full = fullMeta(type, imdbId(meta)) ?: continue
            if (normalize(full.optString("name")) == wanted && yearFits(yearOf(full), wantedYear, series)) {
                return Found(toMeta(full))
            }
        }

        // A name written another way: "Pushpa 2: The Rule" for "Pushpa: The Rule - Part 2"
        val close = closeMatch(title, wantedYear, series,
            results.map { Candidate(imdbId(it), it.optString("name"), yearOf(it)) })
        if (close != null) {
            return Found(toMeta(results.first { imdbId(it) == close.id }))
        }
        return Found(null)
    }

    private fun searchImdb(title: String, wantedYear: Int?, series: Boolean, type: String): Meta? {
        val query = URLEncoder.encode(title.lowercase(Locale.ROOT), "UTF-8").replace("+", "%20")
        val body = get("$IMDB_SUGGEST/x/$query.json", BROWSER_AGENT) ?: return null
        val results = JSONObject(body).optJSONArray("d") ?: return null
        val kinds = if (series) setOf("TV series", "TV mini-series") else setOf("feature", "TV movie")
        val candidates = ArrayList<Candidate>()
        var firstIsWanted = false
        for (i in 0 until results.length()) {
            val result = results.optJSONObject(i) ?: continue
            val id = result.optString("id")
            if (!id.startsWith("tt") || result.optString("q") !in kinds) continue
            if (i == 0) firstIsWanted = true
            candidates.add(Candidate(id, result.optString("l"), result.optInt("y").takeIf { it > 0 }))
        }
        val wanted = normalize(title)
        var pick = candidates.firstOrNull { normalize(it.name) == wanted && yearFits(it.year, wantedYear, series) }
            ?: closeMatch(title, wantedYear, series, candidates)
        if (pick == null && !series && wantedYear != null) {
            // A film known by another name: IMDb's first film for it, if it's from the same year
            val first = candidates.firstOrNull()
            val firstYear = first?.year
            if (firstYear != null && kotlin.math.abs(firstYear - wantedYear) <= 1) {
                pick = first
            }
        } else if (pick == null && series && firstIsWanted) {
            // A show known by another name ("La Casa de Papel" is "Money Heist"): IMDb's first result,
            // if it's a show
            pick = candidates.first().takeIf { yearFits(it.year, wantedYear, true) }
        }
        if (pick == null) return null
        val full = fullMeta(type, pick.id)
        return if (full != null && imdbId(full) == pick.id) toMeta(full) else Meta(
            imdbId = pick.id,
            name = pick.name,
            logoUrl = "$METAHUB/logo/medium/${pick.id}/img",
            backgroundUrl = "$METAHUB/background/medium/${pick.id}/img",
        )
    }

    /**
     * Names written differently: the same words in another order or without "the", "part"…, or run
     * together ("Dan Da Dan", "Dandadan"); for a film of the same year, also every word of one name
     * in the other ("Kantara: Chapter 1", "Kantara: A Legend - Chapter 1").
     */
    private fun closeMatch(title: String, wantedYear: Int?, series: Boolean, candidates: List<Candidate>): Candidate? {
        val wantedWords = words(title)
        val wantedJoined = normalize(title).replace(" ", "")
        if (wantedWords.isEmpty()) return null
        candidates.firstOrNull { candidate ->
            yearFits(candidate.year, wantedYear, series)
                && (normalize(candidate.name).replace(" ", "") == wantedJoined || words(candidate.name) == wantedWords)
        }?.let { return it }
        if (series || wantedYear == null) return null
        return candidates.firstOrNull { candidate ->
            val year = candidate.year
            if (year == null || kotlin.math.abs(year - wantedYear) > 1) return@firstOrNull false
            val other = words(candidate.name)
            val (small, big) = if (wantedWords.size <= other.size) wantedWords to other else other to wantedWords
            // (a word that isn't a number in common: "2" alone says nothing)
            small.isNotEmpty() && big.containsAll(small) && small.any { word -> word.any { !it.isDigit() } }
        }
    }

    private val STOP_WORDS = setOf("the", "a", "an", "and", "of", "part", "chapter")

    private fun words(name: String): Set<String> =
        normalize(name).split(' ').filter { it.isNotEmpty() && it !in STOP_WORDS }.toSet()

    /**
     * The year fits: give or take one for a film (release dates differ between countries); a show can't
     * have started after the year in the release name (an episode's year, or the show's).
     */
    private fun yearFits(year: Int?, wantedYear: Int?, series: Boolean): Boolean {
        if (year == null || wantedYear == null) return true
        return if (series) year <= wantedYear + 1 else kotlin.math.abs(year - wantedYear) <= 1
    }

    private fun yearOf(meta: JSONObject): Int? {
        val released = meta.optString("releaseInfo").ifEmpty { meta.optString("year") }
        return Regex("^(\\d{4})").find(released)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** The catalogue's page for one title (with its English name). */
    private fun fullMeta(type: String, id: String): JSONObject? {
        val body = try {
            get("$CINEMETA/meta/$type/$id.json")
        } catch (_: java.io.IOException) {
            null
        } ?: return null
        return try {
            JSONObject(body).optJSONObject("meta")
        } catch (_: org.json.JSONException) {
            null
        }
    }

    private fun imdbId(meta: JSONObject): String = meta.optString("imdb_id").ifEmpty { meta.optString("id") }

    private fun toMeta(meta: JSONObject): Meta {
        val id = imdbId(meta)
        return Meta(
            imdbId = id,
            name = meta.optString("name"),
            logoUrl = meta.optString("logo").ifEmpty { "$METAHUB/logo/medium/$id/img" },
            backgroundUrl = meta.optString("background").ifEmpty { "$METAHUB/background/medium/$id/img" },
            genres = strings(meta.optJSONArray("genres") ?: meta.optJSONArray("genre")),
            country = meta.optString("country"),
        )
    }

    private fun strings(array: org.json.JSONArray?): List<String> {
        if (array == null) {
            return emptyList()
        }
        return (0 until array.length()).mapNotNull { array.optString(it).takeIf { name -> name.isNotEmpty() } }
    }

    private fun downloadImage(url: String, maxWidthPx: Int): Bitmap? {
        val request = Request.Builder().url(url).get().build()
        val bytes = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body.bytes()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidthPx) {
            sample *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** "Dune: Part One" and "Dune Part One" alike. */
    internal fun normalize(name: String): String =
        java.text.Normalizer.normalize(name.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFKD)
            // "Amélie" and "Amelie", "Shōgun" and "Shogun"
            .replace(Regex("\\p{M}+"), "")
            .replace("&", " and ")
            // "Spy×Family"
            .replace("×", " x ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
}
