package com.vitalsoft.showzam.core

/**
 * Parser for Yarn's public quote-search page (getyarn.io/yarn-find).
 * UNVERIFIED against the live page: check [parse] with a saved copy of a real result before release.
 * Only titles are read; no video is fetched.
 */
object Yarn {
    const val ID = "yarn"

    fun searchUrl(line: String) = "https://getyarn.io/yarn-find?text=" + Urls.encode(line)

    private val clipLink = Regex("""href\s*=\s*["']/yarn-clip/[0-9a-fA-F-]{36}[^"']*["']""")
    private val titleBlock = Regex("""<div[^>]*class\s*=\s*["'](?:[^"']*\s)?title(?:\s[^"']*)?["'][^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val heading = Regex("""^(.*?)(?:\s*\((\d{4})\))?(?:\s*-\s*[Ss](\d{1,2})[Ee](\d{1,3}).*)?$""")

    fun parse(status: Int, html: String): ProviderResult {
        if (status != 200) {
            val kind = when (status) {
                403 -> FailureKind.CONFIGURATION // The site is refusing the app; stop asking for a while.
                429 -> FailureKind.RATE_LIMITED
                404 -> FailureKind.NO_MATCH
                else -> FailureKind.SERVER_ERROR
            }
            return ProviderResult.Failure(kind)
        }
        val starts = clipLink.findAll(html).map { it.range.first }.toList()
        if (starts.isEmpty()) return ProviderResult.Failure(FailureKind.NO_MATCH)
        val found = starts.mapIndexedNotNull { i, start ->
            val end = starts.getOrNull(i + 1) ?: minOf(html.length, start + 4000)
            titleBlock.find(html.substring(start, end))?.let { candidate(it.groupValues[1]) }
        }.distinctBy { it.key }.take(5)
        // Clip links without readable titles mean the page layout changed.
        return if (found.isEmpty()) ProviderResult.Failure(FailureKind.SERVER_ERROR) else ProviderResult.Success(found)
    }

    private fun candidate(raw: String): Candidate? {
        val text = unescape(raw.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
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
