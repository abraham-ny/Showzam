package com.vitalsoft.showzam.core

/**
 * Parser for Yarn's quote-search results (yarn.co/yarn-find), written against a page saved in December 2026.
 * Only titles and quotes are read; no video is fetched.
 */
object Yarn {
    const val ID = "yarn"

    fun searchUrl(line: String) = "https://yarn.co/yarn-find?text=" + Urls.encode(line)

    fun isSite(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return false
        return url.startsWith("https://") && listOf("yarn.co", "getyarn.io").any { host == it || host.endsWith(".$it") }
    }

    private val clipLink = Regex("""href\s*=\s*["']/yarn-clip/[0-9a-fA-F-]{36}[^"']*["']""")

    private fun block(name: String) =
        Regex("""<div[^>]*class\s*=\s*["'](?:[^"']*\s)?$name(?:\s[^"']*)?["'][^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)

    private val titleBlock = block("title")
    private val quoteBlock = block("transcript")

    // Both "Show (2016) S02E02 Name" and "Show (1987) - S03E11 Name" occur.
    private val heading = Regex("""^(.*?)(?:\s*\((\d{4})\))?(?:\s*(?:-\s*)?[Ss](\d{1,2})[Ee](\d{1,3})\b.*)?$""")

    /** [query] is the searched line; results sharing less than half its words are dropped. */
    fun parse(status: Int, html: String, query: String = ""): ProviderResult {
        if (status != 200) {
            val kind = when (status) {
                403, 503 -> FailureKind.UNAVAILABLE // Usually the site's browser check.
                429 -> FailureKind.RATE_LIMITED
                404 -> FailureKind.NO_MATCH
                else -> FailureKind.SERVER_ERROR
            }
            return ProviderResult.Failure(kind)
        }
        val starts = clipLink.findAll(html).map { it.range.first }.toList()
        if (starts.isEmpty()) return ProviderResult.Failure(FailureKind.NO_MATCH)
        // Each clip has two links: the first block holds the title, the second the quote.
        val byClip = starts.indices.groupBy { i -> clipLink.matchAt(html, starts[i])!!.value }
        val wanted = words(query)
        val wantedPairs = wanted.zipWithNext().toSet()
        var titles = 0
        val found = byClip.values.mapNotNull { indexes ->
            val text = indexes.joinToString("") { i ->
                html.substring(starts[i], starts.getOrNull(i + 1) ?: minOf(html.length, starts[i] + 4000))
            }
            val candidate = titleBlock.find(text)?.let { candidate(plain(it.groupValues[1])) } ?: return@mapNotNull null
            titles++
            val quote = words(quoteBlock.find(text)?.let { plain(it.groupValues[1]) }.orEmpty())
            if (wanted.isEmpty() || quote.isEmpty()) return@mapNotNull candidate to 0.0
            val overlap = wanted.distinct().count { it in quote }.toDouble() / wanted.distinct().size
            // Word pairs in the same order count most: "I am the danger" beats "I am a dangerous man".
            val order = if (wantedPairs.isEmpty()) 0.0
            else wantedPairs.count { it in quote.zipWithNext() }.toDouble() / wantedPairs.size
            if (overlap >= 0.5) candidate to overlap + order else null
        }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.key }
            // One long-running show must not crowd out every other title.
            .let { ranked ->
                val perShow = HashMap<String, Int>()
                ranked.filter { perShow.merge(it.title, 1, Int::plus)!! <= 2 }
            }.take(6)
        return when {
            found.isNotEmpty() -> ProviderResult.Success(found)
            // Clip links without readable titles mean the page layout changed.
            titles == 0 -> ProviderResult.Failure(FailureKind.SERVER_ERROR)
            else -> ProviderResult.Failure(FailureKind.NO_MATCH)
        }
    }

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }

    private fun plain(raw: String) = unescape(raw.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    private fun candidate(text: String): Candidate? {
        if (text.isEmpty() || text.length > 200) return null
        val m = heading.find(text) ?: return null
        val title = m.groupValues[1].trim().takeIf { it.isNotEmpty() } ?: return null
        val year = m.groupValues[2].toIntOrNull()
        // Yarn gives no IMDb id, so a placeholder id is built from the title.
        val slug = title.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
        return Candidate(
            imdbId = "yarn:$slug-${year ?: ""}", title = title, year = year,
            season = m.groupValues[3].toIntOrNull(), episode = m.groupValues[4].toIntOrNull(),
            providers = setOf(ID),
        )
    }

    private fun unescape(s: String) = s
        .replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'")
        .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
