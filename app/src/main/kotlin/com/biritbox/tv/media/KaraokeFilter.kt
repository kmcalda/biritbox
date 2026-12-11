package com.biritbox.tv.media

object KaraokeFilter {
    private val karaokeTerms = Regex(
        "(karaoke|instrumental|minus\\s*one|backing\\s*track|sing\\s*-?\\s*along|videoke|ktv|bitbox)",
        RegexOption.IGNORE_CASE,
    )
    private val badTerms = Regex(
        "(reaction|tutorial|lesson|how\\s+to|interview|behind\\s+the\\s+scenes|full\\s+album|concert|live\\s+performance|making\\s+of)",
        RegexOption.IGNORE_CASE,
    )

    fun isKaraoke(title: String, channel: String, durationSeconds: Int): Boolean {
        if (title.isBlank()) return false
        if (durationSeconds !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) return false
        val haystack = "$title $channel"
        if (!karaokeTerms.containsMatchIn(haystack)) return false
        if (badTerms.containsMatchIn(title)) return false
        return true
    }

    const val MIN_DURATION_SECONDS = 45
    const val MAX_DURATION_SECONDS = 20 * 60
}
