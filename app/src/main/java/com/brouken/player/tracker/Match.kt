package com.brouken.player.tracker

import com.brouken.player.info.TitleLookup

/** How well a title answers what was typed: "fools night" is "Fool Night", "demon slyer" is "Demon Slayer". */
object Match {

    /** As good as the same. */
    const val SAME = 0.97

    private val POSSESSIVE = Regex("['’`]s\\b", RegexOption.IGNORE_CASE)

    /** The words, in lower case, without plurals and possessives. */
    fun words(text: String): List<String> =
        TitleLookup.normalize(text.replace(POSSESSIVE, "")).split(' ').filter { it.isNotEmpty() }.map(::singular)

    fun folded(text: String): String = words(text).joinToString(" ")

    private fun singular(word: String): String = when {
        word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
        word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
        else -> word
    }

    /** 1: the same, but for plurals, accents and punctuation. Lower: less alike. */
    fun score(typed: String, title: String): Double {
        val a = words(typed)
        val b = words(title)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val q = a.joinToString(" ")
        val t = b.joinToString(" ")
        if (q == t) return 1.0
        if (t.startsWith("$q ")) return 0.95
        if (b.containsAll(a)) return 0.84 + 0.1 * a.size / b.size
        val whole = alike(q, t)
        // (the start of a long title, typed with a slip)
        val start = if (b.size > a.size && q.length >= 5) alike(q, b.take(a.size).joinToString(" ")) * 0.95 else 0.0
        return maxOf(whole, start) * 0.96
    }

    private fun alike(a: String, b: String): Double = 1.0 - distance(a, b).toDouble() / maxOf(a.length, b.length)

    /** Letters to add, drop, change or swap to get from one to the other. */
    private fun distance(a: String, b: String): Int {
        var before = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                val same = if (a[i - 1] == b[j - 1]) 0 else 1
                row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + same)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
            }
            before = last
            last = row
        }
        return last[b.length]
    }
}
