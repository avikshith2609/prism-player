package com.brouken.player.tracker

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RenderNode
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import com.brouken.player.FilesActivity
import com.brouken.player.SettingsActivity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A library brought in, taken out and brought in again, and every page of the tracker opened with it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class TrackerScreensTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun libraryAndScreens() {
        TrackerStore.init(context)
        val result = TrackerBackup.import(context, input(sofaExport()))
        assertEquals("the film watched and still on the watchlist", 2, result.fixed)
        assertEquals(3, result.movies)
        assertEquals(5, result.shows)
        checkLibrary()

        // Out, and in again: the same
        val out = ByteArrayOutputStream()
        val uri = Uri.parse("content://test/out.zip")
        shadowOf(context.contentResolver).registerOutputStream(uri, out)
        assertEquals(8, TrackerBackup.export(context, uri))
        for (entry in TrackerStore.allEntries()) TrackerStore.remove(entry.title.id)
        assertEquals(0, TrackerStore.allEntries().size)
        val again = TrackerBackup.import(context, input(out.toByteArray()))
        assertEquals(result.episodes, again.episodes)
        checkLibrary()
        // The old export once more: nothing twice, nothing watched back on the watchlist
        TrackerBackup.import(context, input(sofaExport()))
        assertEquals(8, TrackerStore.allEntries().size)
        checkLibrary()

        // (a phone or tablet: with an app to choose files, which TV boxes don't have)
        val files = ActivityInfo().apply {
            packageName = "com.android.documentsui"
            name = "Picker"
            applicationInfo = ApplicationInfo().apply { packageName = "com.android.documentsui" }
        }
        @Suppress("DEPRECATION")
        shadowOf(context.packageManager).addResolveInfoForIntent(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"),
            ResolveInfo().apply { activityInfo = files })

        // Recommendations worked out before, so none are asked for
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString("tmdbKey", "test").putString("geminiKey", "test").commit()
        context.getSharedPreferences("tracker", Context.MODE_PRIVATE).edit().putLong("refreshedAt", System.currentTimeMillis()).commit()
        val film = Title("movie:tmdb900", Title.MOVIE, 900, null, "A Suggested Film", releaseDate = "2019-05-01")
        Recommender.save(context, "for_you", listOf(Recommender.Pick(film, listOf("Lately", "Weekly"), null)))
        Recommender.save(context, "ai", listOf(Recommender.Pick(film.copy(id = "tv:tmdb901", type = Title.TV, tmdb = 901, title = "A Suggested Show"),
            emptyList(), "You finished Lately in days, and this has the same slow dread.")))

        for ((i, screen) in listOf("w1691dp-h1056dp-xlarge-land-night-xhdpi", "w1056dp-h1691dp-xlarge-port-notnight-xhdpi", "w1056dp-h1691dp-xlarge-port-night-xhdpi",
            "w384dp-h832dp-port-night-xxhdpi").withIndex()) {
            Look.set(context, if (i % 2 == 0) Look.SAND else Look.DEFAULT)
            RuntimeEnvironment.setQualifiers(screen)
            screens(screen)
        }
    }

    private fun checkLibrary() {
        val s = snapshot()
        assertEquals(listOf("Seen Film"), s.movies(State.COMPLETED).map { it.entry.title.title })
        assertEquals(listOf("Film To See"), s.movies(State.WATCHLIST).map { it.entry.title.title })
        assertEquals(listOf("Film To Come"), s.movies(State.UPCOMING).map { it.entry.title.title })
        assertEquals(listOf("Lately"), s.upNext.map { it.entry.title.title })
        assertEquals(2, s.upNext[0].next!!.number)
        assertEquals(listOf("Long Ago"), s.stale.map { it.entry.title.title })
        assertEquals(listOf("Weekly"), s.shows(State.UPCOMING).map { it.entry.title.title })
        assertEquals(listOf("Never Started"), s.shows(State.WATCHLIST).map { it.entry.title.title })
        assertEquals(listOf("Given Up"), s.shows(State.DROPPED).map { it.entry.title.title })
    }

    private fun snapshot(): Snapshot {
        var s: Snapshot? = null
        TrackerStore.snapshot { s = it }
        until { s != null }
        return s!!
    }

    private fun screens(name: String) {
        val controller = Robolectric.buildActivity(TrackerActivity::class.java).setup()
        val activity = controller.get()
        settle(activity)
        until { layout(activity); texts(activity).any { it.text.toString() == "Lately" } }
        dump("$name shows", activity)
        for (tab in listOf("Upcoming", "Watchlist", "Completed", "Stopped")) {
            click(activity, tab)
            dump("$name shows/$tab", activity)
        }
        click(activity, "Movies")
        dump("$name movies", activity)
        assertTrue(texts(activity).any { it.text.toString() == "Film To See" })
        assertTrue("a watched film isn't to watch", texts(activity).none { it.text.toString() == "Seen Film" })
        click(activity, "Watched")
        dump("$name movies/Watched", activity)
        assertTrue(texts(activity).any { it.text.toString() == "Seen Film" })
        click(activity, "Calendar")
        until { layout(activity); all(activity).any { it is MonthView } }
        settle(activity)
        dump("$name calendar", activity)
        val list = all(activity).first { it is RecyclerView } as RecyclerView
        assertEquals("the calendar opens at its top", 0, list.computeVerticalScrollOffset())
        click(activity, "Search")
        until { layout(activity); texts(activity).any { it.text.toString() == "A Suggested Show" } && texts(activity).any { it.text.toString() == "A Suggested Film" } }
        dump("$name search", activity)
        // Named with a slip, and in the library: found with no database at all
        val field = all(activity).first { it is EditText } as EditText
        field.setText("latelys")
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        until { layout(activity); texts(activity).any { it.text.toString() == "Lately" } }
        dump("$name search/latelys", activity)
        click(activity, "More options")
        dump("$name menu", activity)
        click(activity, "Colors")
        assertTrue(texts(activity).any { it.text.toString() == "Sand" })
        dump("$name colors", activity)
        controller.pause().stop().destroy()

        val files = Robolectric.buildActivity(FilesActivity::class.java).setup()
        settle(files.get())
        dump("$name files", files.get())
        assertTrue(texts(files.get()).any { it.text.toString() == "Open a link" })
        click(files.get(), "Movies")
        val next = shadowOf(files.get()).nextStartedActivity
        assertEquals(TrackerActivity::class.java.name, next.component!!.className)
        assertEquals(TrackerActivity.TAB_MOVIES, next.getIntExtra(TrackerActivity.EXTRA_TAB, -1))
        assertTrue("Files gives way to the tab", files.get().isFinishing)
        files.pause().stop().destroy()

        val settings = Robolectric.buildActivity(SettingsActivity::class.java, Intent().putExtra("scrollTo", AiPicks.KEY)).setup()
        settle(settings.get())
        dump("$name settings", settings.get())
        settings.pause().stop().destroy()

        for (id in listOf("tv:tt99999911", "movie:tt99999901")) {
            val title = Robolectric.buildActivity(TitleActivity::class.java, Intent().putExtra(TitleActivity.EXTRA_ID, id)).setup()
            settle(title.get())
            until { layout(title.get()); texts(title.get()).any { it.text.toString() == "About" } }
            dump("$name $id", title.get())
            title.pause().stop().destroy()
        }
    }

    private fun click(activity: Activity, name: String) {
        val view = all(activity).firstOrNull { it.isShown && it.isClickable && (it.contentDescription?.toString() == name || (it as? TextView)?.text?.toString() == name) }
        assertNotNull("$name to tap", view)
        view!!.performClick()
        settle(activity)
    }

    private fun settle(activity: Activity) {
        repeat(6) {
            Thread.sleep(25)
            shadowOf(Looper.getMainLooper()).idle()
            layout(activity)
        }
    }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!what()) {
            assertTrue("took too long", System.currentTimeMillis() < end)
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun layout(activity: Activity) {
        val view = activity.window.decorView
        val metrics = activity.resources.displayMetrics
        view.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun all(activity: Activity): List<View> {
        val list = ArrayList<View>()
        fun walk(view: View) {
            list += view
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        return list
    }

    private fun texts(activity: Activity) = all(activity).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }

    /** Draws the page (which must not fail), and lists where its texts are, cut off ones marked. */
    private fun dump(name: String, activity: Activity) {
        val root = activity.window.decorView
        root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)))
        // As on a device too, where the bars' glass blurs what's under it
        root.viewTreeObserver.dispatchOnPreDraw()
        val node = RenderNode("page")
        node.setPosition(0, 0, root.width, root.height)
        root.draw(node.beginRecording(root.width, root.height))
        node.endRecording()
        val density = activity.resources.displayMetrics.density
        println("PAGE $name")
        val at = IntArray(2)
        for (view in texts(activity)) {
            view.getLocationInWindow(at)
            val layout = view.layout
            val cut = layout != null && layout.lineCount > 0 && layout.getEllipsisCount(layout.lineCount - 1) > 0
            println("PAGE   %4d,%4d %4dx%-3d %s%s".format(Locale.ROOT, (at[0] / density).toInt(), (at[1] / density).toInt(),
                (view.width / density).toInt(), (view.height / density).toInt(), if (cut) "[CUT] " else "", view.text.toString().take(60)))
        }
    }

    // ---- An export like Sofa Time's

    private var inputs = 0

    private fun input(bytes: ByteArray): Uri {
        val uri = Uri.parse("content://test/in${inputs++}.zip")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        return uri
    }

    private fun day(offset: Int) = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(System.currentTimeMillis() + offset * 86_400_000L)) + "T12:00:00Z"

    private fun title(type: String, n: Int, name: String, release: Int, added: Int) = JSONObject()
        .put("type", type).put("tmdb", 100 + n).put("imdb", "tt${99999900 + n}").put("title", name)
        .put("release_date", day(release)).put("addedDate", day(added)).put("genres", JSONArray(listOf("Drama"))).put("runtime", 45)

    /** A show whose episodes aired on [airs] (days from today), the first [watched] of them watched on day [on]. */
    private fun show(n: Int, name: String, status: String, airs: List<Int>, watched: Int, on: Int): JSONObject {
        val episodes = JSONArray()
        airs.forEachIndexed { i, air ->
            episodes.put(JSONObject().put("season", 1).put("number", i + 1).put("title", "Part ${i + 1}").put("airDate", day(air)).put("runtime", 45)
                .put("description", JSONObject.NULL))
        }
        val o = title("tv", n, name, airs.first(), on)
        o.put("sofatime_catalog_v1", JSONObject().put("tmdbId", 100 + n).put("title", name).put("showStatus", status)
            .put("seasons", JSONArray().put(JSONObject().put("number", 1).put("episodes", episodes))))
        if (watched > 0) {
            val seen = JSONArray()
            for (i in 1..watched) seen.put(JSONObject().put("number", i).put("addedDate", day(on)))
            o.put("seasons", JSONArray().put(JSONObject().put("number", 1).put("episodes", seen)))
        }
        return o
    }

    private fun sofaExport(): ByteArray {
        val seenFilm = title("movie", 1, "Seen Film", -4000, -100).put("watchedAt", day(-100)).put("rating", 7)
        val weekly = show(13, "Weekly", "returning series", listOf(-8, -1, 6), 2, -1)
        val files = mapOf(
            "watchedMovie" to listOf(seenFilm),
            "watchlistMovie" to listOf(title("movie", 1, "Seen Film", -4000, -300), title("movie", 2, "Film To See", -900, -20),
                title("movie", 3, "Film To Come", 40, -20)),
            "stopWatchingMovie" to emptyList(),
            "watchedShow" to listOf(show(11, "Lately", "ended", listOf(-900, -893, -886), 1, -10), show(12, "Long Ago", "ended", listOf(-900, -893, -886), 1, -400),
                weekly, show(14, "Given Up", "returning series", listOf(-900, -893), 1, -200)),
            "watchlistShow" to listOf(show(15, "Never Started", "ended", listOf(-900, -893), 0, -30), show(13, "Weekly", "returning series", listOf(-8, -1, 6), 0, -30)),
            "stopWatchingShow" to listOf(show(14, "Given Up", "returning series", listOf(-900, -893), 0, -200).put("archive_type", "dropped")),
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, list) in files) {
                zip.putNextEntry(ZipEntry("${name}_(2026_12_26_16_17_49).json"))
                zip.write(JSONArray(list).toString().toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
