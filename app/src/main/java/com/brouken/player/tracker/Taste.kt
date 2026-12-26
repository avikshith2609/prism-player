package com.brouken.player.tracker

import kotlin.math.exp

/** What someone likes, from what they watched: how much, how lately, how they rated it, what they gave up on. */
object Taste {

    /** A title that says something about their taste, and how much. */
    class Liked(val title: Title, val weight: Double, val rating: Int, val lastWatchedAt: Long)

    class Candidate(val title: Title, val rating: Double, val votes: Int)

    /** A title to recommend, and the ones watched that led to it (the strongest first). */
    class Pick(val title: Title, val because: List<String>, val score: Double)

    private const val DAY = 86_400_000.0

    /** What they liked, the most telling first. */
    fun liked(snapshot: Snapshot, now: Long): List<Liked> {
        val shows = snapshot.shows.filter { it.watched > 0 && it.state != State.DROPPED }.map { s ->
            // (one episode of a show watched says little; all of it, a lot)
            val part = if (s.aired > 0) s.watched / s.aired.toDouble() else 0.0
            val much = 0.3 + 0.7 * maxOf(part, minOf(1.0, s.watched / 24.0))
            Liked(s.entry.title, much * recency(s.lastWatchedAt, now) * rated(s.entry.rating), s.entry.rating, s.lastWatchedAt)
        }
        val movies = snapshot.movies.filter { it.state == State.COMPLETED }.map { m ->
            Liked(m.entry.title, 0.75 * recency(m.entry.watchedAt, now) * rated(m.entry.rating), m.entry.rating, m.entry.watchedAt)
        }
        return (shows + movies).filter { it.weight > 0 }.sortedByDescending { it.weight }
    }

    /** Lately counts the most, long ago still does. */
    private fun recency(at: Long, now: Long): Double =
        if (at <= 0) 0.35 else 0.35 + 0.65 * exp(-maxOf(0.0, (now - at) / DAY) / 150.0)

    private fun rated(rating: Int): Double = when {
        rating <= 0 -> 1.0
        rating <= 4 -> 0.0
        else -> 0.6 + 0.1 * (rating - 5) * 2
    }

    /**
     * The titles recommendations are asked for: mostly the most telling ones, and some others that change
     * with the [day], so there's something new to see. Movies and shows both.
     */
    fun seeds(liked: List<Liked>, day: Long, most: Int = 20): List<Liked> {
        val steady = most * 2 / 3
        val shows = liked.filter { it.title.isShow }.take(steady * 2 / 3)
        val movies = liked.filter { !it.title.isShow }.take(steady - shows.size)
        val chosen = (shows + movies).toMutableList()
        val rest = liked.filter { it !in chosen }.take(120)
        chosen += rest.shuffled(kotlin.random.Random(day)).take(most - chosen.size)
        return chosen
    }

    /** How much of each genre there is in what they liked (1: the most), less what they gave up on. */
    fun genres(liked: List<Liked>, droppedTitles: List<Title>): Map<String, Double> {
        val sums = HashMap<String, Double>()
        for (l in liked) for (g in tokens(l.title)) sums[g] = (sums[g] ?: 0.0) + l.weight
        for (t in droppedTitles) for (g in tokens(t)) sums[g] = (sums[g] ?: 0.0) - 0.12
        val most = sums.values.maxOrNull()?.takeIf { it > 0 } ?: return emptyMap()
        return sums.mapValues { (it.value / most).coerceIn(0.0, 1.0) }
    }

    /** Its genres, shows' double ones ("Sci-Fi & Fantasy") as the movies' two. */
    fun tokens(title: Title): Set<String> {
        val set = title.genres.flatMap { it.split('&', '/', ',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.map {
            when (it) {
                "sci-fi", "science-fiction" -> "science fiction"
                "suspense" -> "thriller"
                else -> it
            }
        }.toMutableSet()
        if (title.anime) set += "anime"
        return set
    }

    /**
     * The best of what was recommended for each seed: what several lead to, well rated, in genres they like.
     * [skip] says what's in the library (or not wanted) already.
     */
    fun rank(found: List<Pair<Liked, List<Candidate>>>, genres: Map<String, Double>, skip: (Title) -> Boolean, today: String): List<Pick> {
        class Sum(val candidate: Candidate) {
            var score = 0.0
            val from = ArrayList<Pair<String, Double>>()
        }

        val sums = LinkedHashMap<String, Sum>()
        for ((seed, candidates) in found) {
            candidates.forEachIndexed { i, c ->
                if (skip(c.title)) return@forEachIndexed
                // (not out yet, or hardly known: nothing to go by)
                if (c.title.releaseDate == null || c.title.releaseDate > today || c.votes < 25) return@forEachIndexed
                val add = seed.weight * (1.0 - 0.025 * i).coerceAtLeast(0.4)
                val sum = sums.getOrPut("${c.title.type}:${c.title.tmdb}") { Sum(c) }
                sum.score += add
                sum.from += seed.title.title to add
            }
        }
        val picks = sums.values.map { sum ->
            val c = sum.candidate
            val mine = tokens(c.title).mapNotNull { genres[it] ?: 0.0 }
            val fits = if (mine.isEmpty()) 0.4 else (mine.average() + mine.max()) / 2
            // (few votes count less: towards an average title's)
            val rating = (c.votes * c.rating + 150 * 6.4) / (c.votes + 150)
            val good = ((rating - 4.5) / 4.0).coerceIn(0.05, 1.0)
            Pick(c.title, sum.from.sortedByDescending { it.second }.map { it.first }.distinct().take(2),
                sum.score * (0.45 + 0.55 * fits) * good *
                // (several of what they watched agree on it)
                (1 + 0.15 * (sum.from.size - 1).coerceAtMost(4)))
        }.sortedByDescending { it.score }
        // No more than a few from the same one, so one show doesn't fill the page
        val per = HashMap<String, Int>()
        val (first, later) = picks.partition { p ->
            val n = (per[p.because.first()] ?: 0) + 1
            per[p.because.first()] = n
            n <= 4
        }
        return first + later
    }
}
