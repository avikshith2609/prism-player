package com.brouken.player.tracker

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Searching by a name typed with a slip, and what's recommended. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TasteTest {

    private val now = 1_798_300_000_000L
    private val day = 86_400_000L

    @Test
    fun aNameWithASlipIsStillFound() {
        assertEquals(1.0, Match.score("fools night", "Fool Night"), 0.0)
        assertEquals(1.0, Match.score("fool's night", "Fool Night"), 0.0)
        assertEquals("fool night", Match.folded("fools night"))
        assertTrue(Match.score("fools night", "Night of the Fools") < Match.SAME)
        assertTrue(Match.score("fools night", "All fools’ night") < Match.SAME)
        assertTrue(Match.score("demon slyer", "Demon Slayer: Kimetsu no Yaiba") >= 0.86)
        assertTrue(Match.score("severence", "Severance") >= 0.84)
        assertTrue(Match.score("bleach", "Bleach: Thousand-Year Blood War") >= 0.9)
        assertTrue(Match.score("the office", "The Offer") < 0.8)
        // (short words and double s keep theirs)
        assertEquals("us chess boss", Match.folded("Us, Chess Boss"))
    }

    private fun title(n: Int, name: String, type: String, vararg genres: String) =
        Title("$type:tt$n", type, n, "tt$n", name, releaseDate = "2020-01-01", genres = genres.toList())

    private fun show(title: Title, list: String, watched: Int, aired: Int, daysAgo: Int, state: State, rating: Int = 0) =
        ShowSummary(Entry(title, list, 0L, 0L, rating), aired, watched, null, aired - watched, 0, null, if (watched > 0) now - daysAgo * day else 0L, state)

    private val crime = title(1, "Crime Show", Title.TV, "Crime", "Drama")
    private val old = title(2, "Old Comedy", Title.TV, "Comedy")
    private val dropped = title(3, "Dropped", Title.TV, "Reality")
    private val hated = title(4, "Hated Film", Title.MOVIE, "Horror")

    private val snapshot = Snapshot(
        listOf(show(crime, "tracking", 20, 20, 5, State.COMPLETED), show(old, "tracking", 2, 40, 900, State.WATCHING),
            show(dropped, "dropped", 3, 10, 30, State.DROPPED), show(title(5, "Later", Title.TV, "Drama"), "watchlist", 0, 8, 0, State.WATCHLIST)),
        listOf(MovieSummary(Entry(hated, "watched", 0L, now - day, 2), State.COMPLETED)), "2026-12-26")

    @Test
    fun whatTheyLike() {
        val liked = Taste.liked(snapshot, now)
        // (not what they gave up on, haven't started or rated 2 of 10)
        assertEquals(listOf("Crime Show", "Old Comedy"), liked.map { it.title.title })
        assertTrue(liked[0].weight > 2 * liked[1].weight)
        val genres = Taste.genres(liked, listOf(dropped))
        assertEquals(1.0, genres["crime"]!!, 0.001)
        assertEquals(0.0, genres["reality"]!!, 0.001)
        assertEquals(setOf("science fiction", "fantasy"), Taste.tokens(title(9, "x", Title.TV, "Sci-Fi & Fantasy")))
        assertEquals(2, Taste.seeds(liked, 1L).size)
    }

    @Test
    fun theBestComeFirst() {
        val liked = Taste.liked(snapshot, now)
        val genres = Taste.genres(liked, emptyList())
        val good = Taste.Candidate(title(20, "Good Crime", Title.TV, "Crime"), 8.6, 3000)
        val poor = Taste.Candidate(title(21, "Poor Crime", Title.TV, "Crime"), 5.0, 3000)
        val both = Taste.Candidate(title(22, "Both Lead To It", Title.TV, "Crime", "Comedy"), 8.5, 3000)
        val unknown = Taste.Candidate(title(23, "Hardly Known", Title.TV, "Crime"), 9.9, 3)
        val mine = Taste.Candidate(crime, 9.0, 5000)
        val picks = Taste.rank(listOf(liked[0] to listOf(poor, good, both, unknown, mine), liked[1] to listOf(both)), genres,
            { it.tmdb == crime.tmdb }, "2026-12-26")
        assertEquals(listOf("Both Lead To It", "Good Crime", "Poor Crime"), picks.map { it.title.title })
        assertEquals(listOf("Crime Show", "Old Comedy"), picks[0].because)
    }

    @Test
    fun whatTheAiIsToldAndSays() {
        val prompt = AiPicks.prompt(snapshot, "something \"slow\"", now)
        assertTrue(prompt.contains("Crime Show (2020, TV, finished"))
        assertTrue(prompt.contains("GAVE UP ON") && prompt.contains("Dropped"))
        assertTrue(prompt.contains("ALREADY ON THEIR LIST") && prompt.contains("Later"))
        assertTrue(prompt.contains("\"something \\\"slow\\\"\""))
        assertFalse(AiPicks.prompt(snapshot, null, now).contains("They ask for"))

        fun answer(text: String) = JSONObject().put("candidates", JSONArray().put(JSONObject().put("content", JSONObject().put("parts",
            JSONArray().put(JSONObject().put("thought", true).put("text", "{hm}")).put(JSONObject().put("text", text)))))).toString()

        val named = AiPicks.read(answer("```json\n{\"picks\":[{\"title\":\"Dark\",\"year\":2017,\"type\":\"tv\",\"reason\":\"For Crime Show.\"},{\"title\":\"\"},{\"title\":\"Heat\",\"year\":1995,\"type\":\"movie\",\"reason\":\"\"}]}\n```"))
        assertEquals(listOf("Dark", "Heat"), named.map { it.title })
        assertEquals(listOf(Title.TV, Title.MOVIE), named.map { it.type })
        assertEquals("For Crime Show.", named[0].reason)
        assertTrue(AiPicks.read(answer("Sorry, no.")).isEmpty())
        assertTrue(AiPicks.read("{}").isEmpty())
    }
}
