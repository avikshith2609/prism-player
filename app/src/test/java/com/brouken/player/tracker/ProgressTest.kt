package com.brouken.player.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressTest {

    private val today = "2026-12-26"

    private fun entry(type: String, list: String, status: String? = null, date: String? = "2020-01-01") =
        Entry(Title("$type:tt1", type, 1, "tt1", "A title", releaseDate = date, status = status, runtime = 30), list, 0L, 0L, 0)

    private fun episodes(vararg dates: String?) = dates.mapIndexed { i, date -> Episode(1, i + 1, airDate = date) }

    private fun seen(vararg numbers: Int) = numbers.associate { (1 to it) to it.toLong() }

    private fun show(list: String, status: String?, episodes: List<Episode>, seen: Map<Pair<Int, Int>, Long>, date: String? = "2020-01-01") =
        Progress.show(entry(Title.TV, list, status, date), episodes, seen, today)

    @Test
    fun aWatchedMovieIsNeverStillToWatch() {
        assertEquals(State.COMPLETED, Progress.movie(entry(Title.MOVIE, "watched"), today).state)
        assertEquals(State.WATCHLIST, Progress.movie(entry(Title.MOVIE, "watchlist"), today).state)
        assertEquals(State.UPCOMING, Progress.movie(entry(Title.MOVIE, "watchlist", date = "2027-02-12"), today).state)
        assertEquals(State.UPCOMING, Progress.movie(entry(Title.MOVIE, "watchlist", date = null), today).state)
        // (out today: out)
        assertEquals(State.WATCHLIST, Progress.movie(entry(Title.MOVIE, "watchlist", date = today), today).state)
    }

    @Test
    fun aShowBeingWatched() {
        val s = show("tracking", "ended", episodes("2020-01-01", "2020-01-08", "2020-01-15"), seen(1))
        assertEquals(State.WATCHING, s.state)
        assertEquals(2, s.next!!.number)
        assertEquals(2, s.left)
        assertEquals(60, s.minutesLeft)
        assertEquals(1, s.watched)
        assertEquals(1L, s.lastWatchedAt)
    }

    @Test
    fun aSkippedEpisodeIsNotAskedForAgain() {
        val s = show("tracking", "ended", episodes("2020-01-01", "2020-01-08", "2020-01-15"), seen(1, 3))
        assertEquals(State.COMPLETED, s.state)
        assertNull(s.next)
    }

    @Test
    fun caughtUpWithAShowStillAiring() {
        val s = show("tracking", "Returning Series", episodes("2026-12-17", "2026-12-24", "2027-01-07"), seen(1, 2))
        assertEquals(State.UPCOMING, s.state)
        assertEquals(3, s.nextAiring!!.number)
        // Its next episode airs: it's being watched again
        assertEquals(State.WATCHING, Progress.show(s.entry, episodes("2026-12-17", "2026-12-24", "2027-01-07"), seen(1, 2), "2027-01-07").state)
    }

    @Test
    fun notStarted() {
        assertEquals(State.WATCHLIST, show("watchlist", "ended", episodes("2020-01-01"), emptyMap()).state)
        assertEquals(State.UPCOMING, show("watchlist", "in production", episodes("2027-01-21"), emptyMap(), "2027-01-21").state)
        assertEquals(State.UPCOMING, show("watchlist", "in production", emptyList(), emptyMap(), null).state)
    }

    @Test
    fun specialsDoNotCount() {
        val special = Episode(0, 1, airDate = "2020-02-01")
        val s = show("tracking", "canceled", listOf(special) + episodes("2020-01-01"), seen(1))
        assertEquals(State.COMPLETED, s.state)
        assertEquals(1, s.aired)
    }

    @Test
    fun stoppedStaysStopped() {
        assertEquals(State.DROPPED, show("dropped", "returning series", episodes("2020-01-01", "2020-01-08"), seen(1)).state)
        assertEquals(State.HOLD, show("hold", "returning series", episodes("2020-01-01", "2020-01-08"), seen(1)).state)
    }
}
