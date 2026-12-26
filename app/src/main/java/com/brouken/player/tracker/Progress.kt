package com.brouken.player.tracker

/** Works out where a show or a movie stands. No database, no Android: what decides which list a title is on. */
object Progress {

    /**
     * @param episodes the show's episodes, in order
     * @param seen the episodes watched, (season, number) to when
     * @param today "yyyy-MM-dd"
     */
    fun show(entry: Entry, episodes: List<Episode>, seen: Map<Pair<Int, Int>, Long>, today: String): ShowSummary {
        val title = entry.title
        // (specials don't count: a show is finished without them)
        val numbered = episodes.filter { it.season > 0 }
        val watched = seen.filterKeys { it.first > 0 }
        val aired = numbered.filter { it.airDate != null && it.airDate <= today }
        // What's next comes after the last one watched: an episode skipped on the way isn't asked for again
        val last = watched.keys.maxOfOrNull { it.first * 10_000 + it.second } ?: -1
        val toWatch = aired.filter { it.order > last && (it.season to it.number) !in watched }
        val nextAiring = numbered.filter { it.airDate != null && it.airDate > today }.minByOrNull { it.airDate!! }
        val state = when {
            entry.list == TrackerStore.DROPPED -> State.DROPPED
            entry.list == TrackerStore.HOLD -> State.HOLD
            watched.isEmpty() ->
                if (aired.isEmpty() && (nextAiring != null || (title.releaseDate ?: "9999") > today)) State.UPCOMING else State.WATCHLIST
            toWatch.isNotEmpty() -> State.WATCHING
            ended(title.status) -> State.COMPLETED
            else -> State.UPCOMING
        }
        return ShowSummary(
            entry = entry,
            aired = aired.size,
            watched = aired.count { (it.season to it.number) in watched },
            next = toWatch.firstOrNull(),
            left = toWatch.size,
            minutesLeft = toWatch.sumOf { if (it.runtime > 0) it.runtime else title.runtime },
            nextAiring = nextAiring,
            lastWatchedAt = watched.values.maxOrNull() ?: 0L,
            state = state,
        )
    }

    /** A movie is on one list only: watched is watched, whatever else it was on before. */
    fun movie(entry: Entry, today: String): MovieSummary {
        val date = entry.title.releaseDate
        return MovieSummary(entry, when {
            entry.list == TrackerStore.WATCHED -> State.COMPLETED
            entry.list == TrackerStore.DROPPED -> State.DROPPED
            date == null || date > today -> State.UPCOMING
            else -> State.WATCHLIST
        })
    }

    fun ended(status: String?): Boolean = when (status?.lowercase()) {
        "ended", "canceled", "cancelled" -> true
        else -> false
    }
}
