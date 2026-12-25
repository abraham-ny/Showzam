package com.vitalsoft.showzam.core

enum class MediaType { MOVIE, TV }

enum class Confidence { STRONG, POSSIBLE, WEAK }

/** One possible identification, normalised from any provider. */
data class Candidate(
    val imdbId: String,
    val tmdbId: Long? = null,
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Provider-supplied 0..1 score. Null when the provider gives none; never invented. */
    val score: Double? = null,
    val matchedLines: Int = 1,
    val providers: Set<String> = emptySet(),
) {
    val type: MediaType get() = if (season != null || episode != null) MediaType.TV else MediaType.MOVIE
    val key: String get() = "$imdbId:${season ?: "-"}:${episode ?: "-"}"

    val confidence: Confidence
        get() = when {
            score != null && score >= 0.75 && matchedLines >= 2 -> Confidence.STRONG
            (score != null && score >= 0.45) || matchedLines >= 2 -> Confidence.POSSIBLE
            else -> Confidence.WEAK
        }
}

enum class FailureKind {
    NO_MATCH, RATE_LIMITED, QUOTA_EXHAUSTED, TIMEOUT, SERVER_ERROR,
    INVALID_REQUEST, CONFIGURATION, UNAVAILABLE
}

sealed interface ProviderResult {
    data class Success(val candidates: List<Candidate>) : ProviderResult
    data class Failure(val kind: FailureKind) : ProviderResult
}

interface DialogueIdentificationProvider {
    val id: String
    suspend fun identify(lines: List<String>): ProviderResult
}
