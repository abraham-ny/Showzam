package com.vitalsoft.showzam.core

data class Utterance(val text: String, val timeSec: Double? = null, val confidence: Float? = null)

object Transcript {
    const val MIN_CHARS = 3
    const val MAX_CHARS = 200

    /** Splits into sentences, drops fillers and repeats, keeps the original order. */
    fun lines(utterances: List<Utterance>, max: Int = 8): List<String> {
        val filler = setOf("um", "uh", "hmm", "mm", "ah", "oh", "music", "applause")
        val seen = HashSet<String>()
        val all = utterances
            .flatMap { it.text.split(Regex("(?<=[.!?])\\s+|\\n+")) }
            .flatMap(::wrap)
            .map { it.trim() }
            .filter { line ->
                val words = normalise(line).split(' ').filter { it.isNotEmpty() }
                line.length >= MIN_CHARS && words.any { it !in filler } && seen.add(words.joinToString(" "))
            }
        if (all.size <= max) return all
        // Keep the longest (most distinctive) lines, in spoken order.
        val keep = all.indices.sortedByDescending { all[it].length }.take(max).toSet()
        return all.filterIndexed { i, _ -> i in keep }
    }

    private fun normalise(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}']+"), " ").trim()

    private fun wrap(text: String): List<String> {
        var rest = text.trim()
        val out = ArrayList<String>()
        while (rest.length > MAX_CHARS) {
            var cut = rest.lastIndexOf(' ', MAX_CHARS)
            if (cut < MAX_CHARS / 2) cut = MAX_CHARS
            out += rest.substring(0, cut)
            rest = rest.substring(cut).trim()
        }
        out += rest
        return out
    }
}
