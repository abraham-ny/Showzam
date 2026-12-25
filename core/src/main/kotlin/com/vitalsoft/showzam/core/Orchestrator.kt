package com.vitalsoft.showzam.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Skips a provider for a while after quota, configuration or repeated transient failures. */
class CircuitBreaker(private val clock: () -> Long = System::currentTimeMillis) {
    private val openUntil = HashMap<String, Long>()
    private val strikes = HashMap<String, Int>()

    @Synchronized
    fun isOpen(id: String) = clock() < (openUntil[id] ?: 0L)

    @Synchronized
    fun success(id: String) {
        strikes.remove(id)
        openUntil.remove(id)
    }

    @Synchronized
    fun failure(id: String, kind: FailureKind) {
        val cooldown = when (kind) {
            FailureKind.QUOTA_EXHAUSTED -> 60 * 60_000L
            FailureKind.RATE_LIMITED -> 60_000L
            FailureKind.CONFIGURATION -> 5 * 60_000L
            FailureKind.TIMEOUT, FailureKind.SERVER_ERROR, FailureKind.UNAVAILABLE -> {
                val n = (strikes[id] ?: 0) + 1
                strikes[id] = n
                if (n >= 3) 2 * 60_000L else 0L
            }
            FailureKind.NO_MATCH, FailureKind.INVALID_REQUEST -> 0L
        }
        if (cooldown > 0) openUntil[id] = clock() + cooldown
    }

    /** Called when the user changes keys or endpoints. */
    @Synchronized
    fun reset() {
        openUntil.clear()
        strikes.clear()
    }
}

object Ranker {
    /** Merges duplicates across providers and orders them by the evidence available. */
    fun rank(all: List<Candidate>, hasMetadata: (Candidate) -> Boolean = { it.tmdbId != null }): List<Candidate> {
        // Providers without IMDb ids (Yarn) adopt the id of the same title found elsewhere.
        fun name(c: Candidate) = Triple(c.title.lowercase().filter { it.isLetterOrDigit() }, c.season, c.episode)
        val known = all.filter { it.imdbId.startsWith("tt") }.associateBy(::name)
        val aligned = all.map { c ->
            val twin = if (c.imdbId.startsWith("tt")) null else known[name(c)]
            if (twin != null && (c.year == null || twin.year == null || c.year == twin.year)) c.copy(imdbId = twin.imdbId) else c
        }
        val merged = aligned.groupBy { it.key }.values.map { group ->
            val best = group.maxByOrNull { it.score ?: -1.0 }!!
            best.copy(
                tmdbId = group.firstNotNullOfOrNull { it.tmdbId },
                year = group.firstNotNullOfOrNull { it.year },
                matchedLines = group.maxOf { it.matchedLines },
                providers = group.flatMap { it.providers }.toSet(),
            )
        }
        val perTitle = merged.groupingBy { it.imdbId }.eachCount()
        fun weight(c: Candidate): Double =
            (c.score ?: 0.0) * 5 +
                minOf(c.matchedLines, 6) +
                (c.providers.size - 1).coerceAtLeast(0) * 1.5 +
                // Several different episodes of one show means the episode is less certain.
                -(perTitle.getValue(c.imdbId) - 1) * 0.25 +
                if (hasMetadata(c)) 0.1 else 0.0
        return merged.sortedByDescending(::weight)
    }
}

data class Outcome(
    val candidates: List<Candidate>,
    /** Set only when there are no candidates. */
    val failure: FailureKind? = null,
)

class IdentificationOrchestrator(
    private val providers: () -> List<DialogueIdentificationProvider>,
    private val breaker: CircuitBreaker,
    private val timeoutMs: Long = 25_000,
) {
    suspend fun identify(lines: List<String>): Outcome {
        if (lines.isEmpty()) return Outcome(emptyList(), FailureKind.INVALID_REQUEST)
        val found = ArrayList<Candidate>()
        val failures = ArrayList<FailureKind>()
        for (provider in providers()) {
            if (breaker.isOpen(provider.id)) {
                failures += FailureKind.UNAVAILABLE
                continue
            }
            val result = try {
                withTimeoutOrNull(timeoutMs) { provider.identify(lines) }
                    ?: ProviderResult.Failure(FailureKind.TIMEOUT)
            } catch (e: CancellationException) {
                throw e
            } catch (e: java.io.IOException) {
                ProviderResult.Failure(FailureKind.UNAVAILABLE)
            } catch (e: Exception) {
                ProviderResult.Failure(FailureKind.SERVER_ERROR)
            }
            when (result) {
                is ProviderResult.Success -> {
                    breaker.success(provider.id)
                    found += result.candidates
                }
                is ProviderResult.Failure -> {
                    breaker.failure(provider.id, result.kind)
                    failures += result.kind
                }
            }
            if (found.any { it.confidence == Confidence.STRONG }) break
        }
        if (found.isNotEmpty()) return Outcome(Ranker.rank(found))
        // Report the most actionable failure; "no match" only if nothing went wrong.
        val failure = failures.firstOrNull { it != FailureKind.NO_MATCH }
            ?: if (failures.isEmpty()) FailureKind.UNAVAILABLE else FailureKind.NO_MATCH
        return Outcome(emptyList(), failure)
    }
}
