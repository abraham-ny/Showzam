package com.vitalsoft.showzam.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

private class MemoryStore : KeyValueStore {
    val map = HashMap<String, String>()
    override suspend fun get(key: String) = map[key]
    override suspend fun put(key: String, value: String) { map[key] = value }
    override suspend fun putIfAbsent(key: String, value: String) = map.getOrPut(key) { value }
}

private class Fake(override val id: String, val answer: suspend () -> ProviderResult) : DialogueIdentificationProvider {
    var calls = 0
    override suspend fun identify(lines: List<String>): ProviderResult { calls++; return answer() }
}

private fun c(imdb: String, score: Double? = null, lines: Int = 1, p: String = "a") =
    Candidate(imdb, title = imdb, score = score, matchedLines = lines, providers = setOf(p))

class PolicyTest {
    @Test fun installTimestampIsCreatedOnce() = runBlocking {
        val store = MemoryStore()
        assertEquals(1000L, InstallClock(store) { 1000 }.firstInstall())
        assertEquals(1000L, InstallClock(store) { 999_999 }.firstInstall())
    }

    private fun decide(ageDays: Long, latest: Long?, checkedAgo: Long = 0): UpdateDecision {
        val now = 1000 * DAY_MS
        return UpdatePolicy.decide(now - ageDays * DAY_MS, now, 5, latest, now - checkedAgo)
    }

    @Test fun ninetyDayPolicy() {
        assertEquals(UpdateDecision.OPTIONAL, decide(89, 6))
        assertEquals(UpdateDecision.REQUIRED, decide(90, 6))
        assertEquals(UpdateDecision.REQUIRED, decide(400, 6))
    }

    @Test fun noNewerReleaseNeverForces() {
        assertEquals(UpdateDecision.NONE, decide(400, 5))
        assertEquals(UpdateDecision.NONE, decide(400, 4))
        assertEquals(UpdateDecision.NONE, decide(400, null))
    }

    @Test fun staleCheckNeverForces() = assertEquals(UpdateDecision.OPTIONAL, decide(400, 6, 2 * DAY_MS))

    @Test fun firstThreeSessionsHaveNoAds() = runBlocking {
        val store = MemoryStore()
        val seen = (1..4).map { AdPolicy.adsAllowed(SessionCounter(store).startSession()) }
        assertEquals(listOf(false, false, false, true), seen)
        assertEquals(4, SessionCounter(store).count())
    }

    @Test fun interstitialIsCapped() {
        val t = 10_000_000L
        assertFalse(AdPolicy.interstitialAllowed(3, 0, 0, t))
        assertTrue(AdPolicy.interstitialAllowed(4, 0, 0, t))
        assertFalse(AdPolicy.interstitialAllowed(5, 4, 0, t))
        assertTrue(AdPolicy.interstitialAllowed(7, 4, 0, t))
        assertFalse(AdPolicy.interstitialAllowed(7, 4, t - 1000, t))
    }

    @Test fun quietHoursWrapMidnight() {
        assertTrue(NotificationPolicy.quiet(23, 22, 7))
        assertTrue(NotificationPolicy.quiet(3, 22, 7))
        assertFalse(NotificationPolicy.quiet(12, 22, 7))
        assertFalse(NotificationPolicy.allowed(12, 22, 7, sentToday = 2, dailyCap = 2))
    }

    @Test fun backoffGrowsAndIsBounded() {
        assertTrue(Backoff.delayMs(3, 0.5) > Backoff.delayMs(1, 0.5))
        assertTrue(Backoff.delayMs(100, 1.0) <= 6 * 3_600_000L)
    }
}

class IdentificationTest {
    private fun run(vararg providers: Fake, breaker: CircuitBreaker = CircuitBreaker(), timeout: Long = 1000) =
        runBlocking { IdentificationOrchestrator({ providers.toList() }, breaker, timeout).identify(listOf("a line")) }

    @Test fun fallsBackOnFailure() {
        val bad = Fake("a") { ProviderResult.Failure(FailureKind.SERVER_ERROR) }
        val good = Fake("b") { ProviderResult.Success(listOf(c("tt1"))) }
        assertEquals("tt1", run(bad, good).candidates.single().imdbId)
    }

    @Test fun strongMatchSkipsFallback() {
        val first = Fake("a") { ProviderResult.Success(listOf(c("tt1", 0.9, 3))) }
        val second = Fake("b") { ProviderResult.Success(listOf(c("tt2"))) }
        run(first, second)
        assertEquals(0, second.calls)
    }

    @Test fun exhaustedQuotaCoolsDown() {
        var now = 0L
        val breaker = CircuitBreaker { now }
        val p = Fake("a") { ProviderResult.Failure(FailureKind.QUOTA_EXHAUSTED) }
        assertEquals(FailureKind.QUOTA_EXHAUSTED, run(p, breaker = breaker).failure)
        assertEquals(FailureKind.UNAVAILABLE, run(p, breaker = breaker).failure)
        assertEquals(1, p.calls)
        now = 2 * 3_600_000L
        run(p, breaker = breaker)
        assertEquals(2, p.calls)
    }

    @Test fun slowProviderTimesOut() {
        val slow = Fake("a") { delay(5000); ProviderResult.Success(emptyList()) }
        assertEquals(FailureKind.TIMEOUT, run(slow, timeout = 50).failure)
    }

    @Test fun offlineIsUnavailable() {
        val offline = Fake("a") { throw java.io.IOException("offline") }
        assertEquals(FailureKind.UNAVAILABLE, run(offline).failure)
    }

    @Test fun rankingMergesAndPrefersEvidence() {
        val ranked = Ranker.rank(listOf(c("tt1", p = "a"), c("tt2", 0.6, 3, "a"), c("tt1", p = "b")))
        assertEquals("tt2", ranked[0].imdbId)
        assertEquals(2, ranked.size)
        assertEquals(setOf("a", "b"), ranked[1].providers)
        assertNull(ranked[1].score)
    }

    @Test fun parsesIdentifyAndNoMatchCandidates() {
        val body = """{"match":{"imdbId":"tt0903747","tmdbId":1396,"title":"Breaking Bad","year":2008,
            "season":5,"episode":7,"offsetMs":null,"confidence":0.93,"matchedLines":3},"candidates":[],"cost":6}"""
        val top = (Wyzie.parseIdentify(200, body) as ProviderResult.Success).candidates.single()
        assertEquals(MediaType.TV, top.type)
        assertEquals(Confidence.STRONG, top.confidence)
        val miss = """{"candidates":[{"imdbId":"tt0133093","title":"The Matrix","season":null,"episode":null,"confidence":0.2,"matchedLines":1}]}"""
        assertEquals(Confidence.WEAK, (Wyzie.parseIdentify(404, miss) as ProviderResult.Success).candidates[0].confidence)
        assertEquals(ProviderResult.Failure(FailureKind.QUOTA_EXHAUSTED), Wyzie.parseIdentify(402, ""))
        assertEquals(ProviderResult.Failure(FailureKind.SERVER_ERROR), Wyzie.parseIdentify(200, "<html>"))
    }

    @Test fun quoteLinesAreCounted() {
        val a = c("tt1234567"); val b = c("tt7654321")
        assertEquals(2, Wyzie.combineQuotes(listOf(listOf(a), listOf(a, b)))[0].matchedLines)
    }

    @Test fun transcriptDropsNoiseAndRepeats() {
        val lines = Transcript.lines(listOf(Utterance("Um. I am your father. I am your father!"), Utterance((1..90).joinToString(" ") { "w$it" })))
        assertEquals("I am your father.", lines[0])
        assertTrue(lines.all { it.length <= Transcript.MAX_CHARS })
        assertTrue(lines.size >= 3)
    }
}

class ConfigTest {
    @Test fun rejectsUnsafeUrls() {
        assertTrue(Urls.safeTemplate("https://example.com/s?q={title}"))
        listOf("http://example.com", "javascript:alert(1)", "https://{title}.evil.com/", "https://u:p@example.com", "intent://x")
            .forEach { assertFalse(it, Urls.safeTemplate(it)) }
        assertEquals("https://e.com/?q=A%20%26%20B", Urls.fill("https://e.com/?q={title}", "A & B", "tt1", null))
    }

    @Test fun parsesAndFiltersConfig() {
        val body = """{"ok":true,"data":{"config":{"flag_clips":"false","update_threshold_days":"1"},
          "affiliates":[{"name":"Ok","url_template":"https://e.com/{title}","countries":"ke","enabled":true},
                        {"name":"Bad","url_template":"http://e.com","enabled":true}]}}"""
        val cfg = ConfigParser.parse(body)!!
        assertEquals(30, cfg.updateThresholdDays)
        assertEquals(false, cfg.flags["clips"])
        assertEquals(1, cfg.affiliates.size)
        assertEquals(1, ConfigParser.affiliatesFor(cfg.affiliates, "KE", MediaType.MOVIE, "2027-01-01").size)
        assertEquals(0, ConfigParser.affiliatesFor(cfg.affiliates, "US", MediaType.MOVIE, "2027-01-01").size)
        assertNull(ConfigParser.parse("""{"ok":false}"""))
        assertNull(ConfigParser.parse("nonsense"))
    }

    @Test fun campaignsNeedAKnownCategory() {
        val body = """{"ok":true,"data":{"campaigns":[{"campaign_id":"a","title":"T","category":"product","enabled":"true"},
                      {"campaign_id":"b","title":"T","category":"spam","enabled":"true"}]}}"""
        assertEquals(listOf("a"), ConfigParser.parse(body)!!.campaigns.map { it.id })
    }

    @Test fun releaseManifestNeedsSafeUrl() {
        val ok = """{"latestVersion":"1.1.0","versionCode":10100,"downloadUrl":"https://github.com/o/r/releases"}"""
        assertEquals(10100L, ReleaseInfo.parse(ok)!!.versionCode)
        assertNull(ReleaseInfo.parse(ok.replace("https", "http")))
    }
}

/** Markup copied from a real results page; the titles and quotes are made up. */
class YarnTest {
    private fun card(id: Int, title: String, quote: String): String {
        val href = "/yarn-clip/00000000-0000-0000-0000-" + id.toString().padStart(12, '0')
        return """<div class="card tight bg-w" data-v-1><a href="$href" class="p" data-v-1><div class="rel"><img src="x.jpg" alt="t"></div>""" +
            """<div class="title ab fw5 p025 px05 tal" data-v-1>$title</div><div class="meta-line ab wsn">2010s</div></a>""" +
            """<a href="$href" data-v-1><div class="bg-w transcript db fwb p05 tal" data-v-1>$quote</div></a></div>"""
    }

    private val page = """<a class="title-card" href="/video/1"><span>Some Film (2013)</span></a>""" +
        card(1, "Some Show (2016) S02E02 The Name", "open the red door") +
        card(2, "Other Show (1987) - S03E11 Hunted", "open the door now please") +
        card(3, "Ocean&#39;s Film (1999) ", "please open the red door") +
        card(4, "Unrelated (2001)", "something else entirely")

    private fun parse(query: String = "") = (Yarn.parse(200, page, query) as ProviderResult.Success).candidates

    @Test fun readsBothEpisodeFormatsAndMovies() {
        val found = parse()
        assertEquals(listOf("Some Show", "Other Show", "Ocean's Film", "Unrelated"), found.map { it.title })
        assertEquals(listOf(2, 3, null, null), found.map { it.season })
        assertEquals(listOf(2, 11, null, null), found.map { it.episode })
        assertEquals(MediaType.MOVIE, found[2].type)
    }

    @Test fun ranksByWordsSharedWithTheQuery() {
        val found = parse("please open the red door")
        assertEquals("Ocean's Film", found.first().title)
        assertFalse(found.any { it.title == "Unrelated" })
    }

    @Test fun oneShowCannotCrowdOutTheRest() {
        val html = (1..5).joinToString("") { card(it, "Long Show (2000) S01E0$it", "i am a man") } +
            card(9, "Exact Film (2001)", "i am the man")
        val found = (Yarn.parse(200, html, "i am the man") as ProviderResult.Success).candidates
        assertEquals(listOf("Exact Film", "Long Show", "Long Show"), found.map { it.title })
    }

    @Test fun distinguishesNoResultsBlocksAndLayoutChange() {
        assertEquals(ProviderResult.Failure(FailureKind.NO_MATCH), Yarn.parse(200, "<html></html>"))
        assertEquals(ProviderResult.Failure(FailureKind.UNAVAILABLE), Yarn.parse(403, ""))
        val changed = """<a href="/yarn-clip/00000000-0000-0000-0000-000000000001">new layout</a>"""
        assertEquals(ProviderResult.Failure(FailureKind.SERVER_ERROR), Yarn.parse(200, changed))
    }

    @Test fun onlyYarnPagesAreAllowedInTheApp() {
        assertTrue(Yarn.isSite("https://yarn.co/yarn-find?text=a"))
        assertFalse(Yarn.isSite("https://notyarn.co/"))
        assertFalse(Yarn.isSite("http://yarn.co/"))
    }

    @Test fun mergesWithTheSameTitleFromWyzie() {
        val wyzie = Candidate("tt0000001", title = "Some Show", season = 2, episode = 2, score = 0.5, providers = setOf("wyzie"))
        val ranked = Ranker.rank(parse() + wyzie)
        assertEquals("tt0000001", ranked[0].imdbId)
        assertEquals(setOf("wyzie", "yarn"), ranked[0].providers)
    }
}
