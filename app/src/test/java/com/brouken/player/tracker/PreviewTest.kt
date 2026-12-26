package com.brouken.player.tracker

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.preference.PreferenceManager
import com.brouken.player.FilesActivity
import com.brouken.player.widget.WatchHistory
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

/** TEMPORARY: pictures of the pages, to look at. Not for main. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class PreviewTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun day(offset: Int) = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(System.currentTimeMillis() + offset * 86_400_000L))

    private fun show(imdb: String, name: String, anime: Boolean, airs: List<Int>, watched: Int, on: Int, status: String = "ended", genres: List<String> = listOf("Drama")) {
        val t = Title("tv:$imdb", Title.TV, null, imdb, name, releaseDate = day(airs.first()), genres = genres, runtime = 45, status = status, anime = anime, detailsAt = System.currentTimeMillis())
        TrackerStore.putTitle(t)
        TrackerStore.putEpisodes(t.id, airs.mapIndexed { i, a -> Episode(1, i + 1, "Part ${i + 1}", "What happens in it.", day(a), null, 45) }, true)
        TrackerStore.putEntry(t.id, if (watched > 0) "tracking" else "watchlist", System.currentTimeMillis() - 90 * 86_400_000L, 0, 0)
        TrackerStore.setWatched(t.id, (1..watched).map { 1 to it }, true, System.currentTimeMillis() - on * 86_400_000L)
    }

    private fun movie(imdb: String, name: String, year: Int, list: String, release: String? = null) {
        val t = Title("movie:$imdb", Title.MOVIE, null, imdb, name, releaseDate = release ?: "$year-05-01", genres = listOf("Drama"), runtime = 120, detailsAt = System.currentTimeMillis())
        TrackerStore.putTitle(t)
        TrackerStore.putEntry(t.id, list, System.currentTimeMillis(), if (list == "watched") System.currentTimeMillis() else 0, 0)
    }

    @Test
    fun pictures() {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        TrackerStore.init(context)
        val old = List(10) { -900 + it * 7 }
        show("tt11280740", "Severance", false, old, 6, 4)
        show("tt14452776", "The Bear", false, old, 3, 9)
        show("tt22248376", "Frieren: Beyond Journey's End", true, listOf(-20, -13, -6, 1, 8), 2, 12, "returning series")
        show("tt2788316", "Shōgun", false, old, 2, 20)
        show("tt5753856", "Dark", false, old, 5, 30)
        for ((id, n) in listOf("tt14688458" to "Silo", "tt12637874" to "Fallout", "tt7366338" to "Chernobyl", "tt0903747" to "Breaking Bad", "tt2861424" to "Rick and Morty",
            "tt4574334" to "Stranger Things", "tt0944947" to "Game of Thrones", "tt1475582" to "Sherlock", "tt2356777" to "True Detective", "tt5290382" to "Mindhunter", "tt7049682" to "Watchmen",
            "tt4158110" to "Mr. Robot", "tt3032476" to "Better Call Saul", "tt0141842" to "The Sopranos", "tt0306414" to "The Wire", "tt4786824" to "The Crown", "tt6468322" to "Money Heist",
            "tt0386676" to "The Office", "tt0098904" to "Seinfeld", "tt2442560" to "Peaky Blinders", "tt5491994" to "Planet Earth II")) show(id, n, false, old, 2, 300)
        show("tt11126994", "Arcane", false, listOf(-30, -9, -2, 4, 6), 3, 1, "returning series")
        show("tt3581920", "The Last of Us", false, listOf(-40, -8, 2, 3), 2, 5, "returning series")
        show("tt7660850", "Succession", false, listOf(-900), 0, 0)
        for ((id, n) in listOf("tt1160419" to "Dune", "tt0816692" to "Interstellar", "tt1375666" to "Inception", "tt6751668" to "Parasite")) movie(id, n, 2014, "watchlist")
        movie("tt15239678", "Dune: Part Two", 2024, "watchlist", day(3))
        fun t(imdb: String, n: String, type: String, y: Int) = Title("$type:$imdb", type, null, imdb, n, releaseDate = "$y-01-01", genres = listOf("Crime"))
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        context.getSharedPreferences("tracker", Context.MODE_PRIVATE).edit().putLong("refreshedAt", System.currentTimeMillis()).commit()
        Recommender.save(context, "for_you", listOf(t("tt2356777", "True Detective", "tv", 2014), t("tt4574334", "Stranger Things", "tv", 2016), t("tt0114369", "Se7en", "movie", 1995),
            t("tt0944947", "Game of Thrones", "tv", 2011), t("tt0468569", "The Dark Knight", "movie", 2008), t("tt8579674", "1917", "movie", 2019), t("tt1475582", "Sherlock", "tv", 2010),
            t("tt7049682", "Watchmen", "tv", 2019), t("tt0110912", "Pulp Fiction", "movie", 1994)).map { Recommender.Pick(it, listOf("Severance", "Dark"), null) })
        Recommender.save(context, "ai", listOf(t("tt5290382", "Mindhunter", "tv", 2017) to "You tore through Dark; this one builds dread just as patiently, one interview at a time.",
            t("tt0245429", "Spirited Away", "movie", 2001) to "Frieren's quiet wonder, in a bathhouse for spirits.", t("tt4158110", "Mr. Robot", "tv", 2015) to "For the mystery-box side of Severance.")
            .map { Recommender.Pick(it.first, emptyList(), it.second) })
        TrackerStore.changed()
        phone(context)
        val still = Bitmap.createBitmap(800, 450, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(still).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 800f, 450f, intArrayOf(0xFF2E5C7A.toInt(), 0xFFE0B070.toInt(), 0xFF6A2B3A.toInt()), null, android.graphics.Shader.TileMode.CLAMP) })
        WatchHistory.record(context, WatchHistory.Entry("k", "Severance", "S1 E7", 1_500_000, 2_700_000, false, "com.nuvio"))
        WatchHistory.saveStill(context, "k", still)
        Thread.sleep(500)

        for ((screen, look) in listOf("w1056dp-h1691dp-xlarge-port-night-hdpi" to Look.SAND, "w1056dp-h1691dp-xlarge-port-night-hdpi" to Look.DEFAULT, "w1691dp-h1056dp-xlarge-land-night-hdpi" to Look.SAND, "w384dp-h832dp-port-night-xhdpi" to Look.SAND)) {
            Look.set(context, look)
            RuntimeEnvironment.setQualifiers(screen)
            val tag = "${if ("w384" in screen) "phone" else if ("land" in screen) "land" else "port"}-$look"
            prefs.edit().putString("tmdbKey", "").putString("geminiKey", "").commit()
            val c = Robolectric.buildActivity(TrackerActivity::class.java).setup()
            val a = c.get()
            settle(a, 40)
            shot("$tag-shows", a)
            scroll(a, 500)
            settle(a, 20)
            shot("$tag-shows-scrolled", a)
            if (look == Look.DEFAULT) { c.pause().stop().destroy(); continue }
            click(a, "Calendar"); settle(a, 30); shot("$tag-calendar", a)
            click(a, "Movies"); settle(a, 30); shot("$tag-movies", a)
            prefs.edit().putString("tmdbKey", "x").putString("geminiKey", "x").commit()
            click(a, "Search"); settle(a, 40); shot("$tag-search", a)
            click(a, "More options"); settle(a, 8); shot("$tag-menu", a)
            c.pause().stop().destroy()
            prefs.edit().putString("tmdbKey", "").putString("geminiKey", "").commit()
            for (id in listOf("tv:tt11280740", "movie:tt1160419")) {
                val d = Robolectric.buildActivity(TitleActivity::class.java, Intent().putExtra(TitleActivity.EXTRA_ID, id)).setup()
                settle(d.get(), 90)
                shot("$tag-${id.take(5)}", d.get())
                d.pause().stop().destroy()
            }
            val f = Robolectric.buildActivity(FilesActivity::class.java).setup()
            settle(f.get(), 45)
            shot("$tag-files", f.get())
            f.pause().stop().destroy()
            val g = Robolectric.buildActivity(com.brouken.player.SettingsActivity::class.java, Intent().putExtra("scrollTo", "geminiKey")).setup()
            settle(g.get(), 20)
            shot("$tag-settings", g.get())
            g.pause().stop().destroy()
        }
        for (entry in TrackerStore.allEntries()) TrackerStore.remove(entry.title.id)
        TrackerStore.changed()
        prefs.edit().clear().commit()
    }

    private fun phone(context: Context) {
        val info = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.android.documentsui"; name = "x"; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.android.documentsui" } }
        }
        for (type in listOf("video/*", "*/*")) {
            @Suppress("DEPRECATION")
            shadowOf(context.packageManager).addResolveInfoForIntent(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type), info)
        }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions("android.permission.READ_MEDIA_VIDEO")
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media", object : android.content.ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: android.net.Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): android.database.Cursor =
                android.database.MatrixCursor(arrayOf("_id", "_display_name", "duration")).apply { for (i in 1..6) addRow(arrayOf<Any>(i.toLong(), "Holiday clip $i.mp4", 60_000L * i)) }
            override fun getType(uri: android.net.Uri): String? = null
            override fun insert(uri: android.net.Uri, v: android.content.ContentValues?): android.net.Uri? = null
            override fun delete(uri: android.net.Uri, s: String?, a: Array<String>?) = 0
            override fun update(uri: android.net.Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
        })
    }

    private fun scroll(a: Activity, dp: Int) {
        val list = all(a).first { it is androidx.recyclerview.widget.RecyclerView }
        list.scrollBy(0, (dp * a.resources.displayMetrics.density).toInt())
    }

    private fun all(a: Activity): List<View> {
        val out = ArrayList<View>()
        fun walk(v: View) { out += v; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(a.window.decorView)
        return out
    }

    private fun click(a: Activity, name: String) {
        all(a).first { it.isShown && it.isClickable && (it.contentDescription?.toString() == name || (it as? TextView)?.text?.toString() == name) }.performClick()
    }

    private fun settle(a: Activity, times: Int) = repeat(times) {
        Thread.sleep(60)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(60))
    }

    private fun shot(name: String, a: Activity) {
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        var how = "hardware"
        try {
            var result = -1
            v.viewTreeObserver.dispatchOnPreDraw()
            PixelCopy.request(a.window, b, { result = it }, Handler(Looper.getMainLooper()))
            shadowOf(Looper.getMainLooper()).idle()
            how = "hardware $result"
        } catch (e: Throwable) {
            how = "software: $e"
            v.draw(android.graphics.Canvas(b))
        }
        val w = 760
        val small = Bitmap.createScaledBitmap(b, w, v.height * w / v.width, true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 72, out)
        println("SHOTBEGIN $name $how")
        Base64.getEncoder().encodeToString(out.toByteArray()).chunked(3000).forEach { println("SHOTDATA $name $it") }
    }
}
