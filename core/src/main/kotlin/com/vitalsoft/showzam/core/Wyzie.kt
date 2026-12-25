package com.vitalsoft.showzam.core

import kotlinx.serialization.json.*

/** Parsers for the documented Wyzie responses: POST /identify and GET /quote. */
object Wyzie {
    const val IDENTIFY = "wyzie"
    const val QUOTE = "wyzie-quote"

    fun failureFor(status: Int): FailureKind = when (status) {
        401, 403 -> FailureKind.CONFIGURATION
        402 -> FailureKind.QUOTA_EXHAUSTED
        429 -> FailureKind.RATE_LIMITED
        404, 422 -> FailureKind.NO_MATCH
        400, 413 -> FailureKind.INVALID_REQUEST
        503 -> FailureKind.UNAVAILABLE
        504, 408 -> FailureKind.TIMEOUT
        else -> FailureKind.SERVER_ERROR
    }

    fun parseIdentify(status: Int, body: String): ProviderResult {
        // A 404 is "no confident match" but may still carry candidates.
        if (status != 200 && status != 404) return ProviderResult.Failure(failureFor(status))
        val root = parse(body) as? JsonObject
            ?: return ProviderResult.Failure(if (status == 404) FailureKind.NO_MATCH else FailureKind.SERVER_ERROR)
        val match = (root["match"] as? JsonObject)?.let { candidate(it, IDENTIFY) }
        val others = (root["candidates"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let { o -> candidate(o, IDENTIFY) } }
        val list = (listOfNotNull(match) + others).distinctBy { it.key }
        return if (list.isEmpty()) ProviderResult.Failure(FailureKind.NO_MATCH) else ProviderResult.Success(list)
    }

    fun parseQuote(status: Int, body: String): ProviderResult {
        if (status != 200) return ProviderResult.Failure(failureFor(status))
        val array = parse(body) as? JsonArray ?: return ProviderResult.Failure(FailureKind.SERVER_ERROR)
        // Quote search reports no score, so none is set.
        val list = array.mapNotNull { (it as? JsonObject)?.let { o -> candidate(o, QUOTE) } }.distinctBy { it.key }
        return if (list.isEmpty()) ProviderResult.Failure(FailureKind.NO_MATCH) else ProviderResult.Success(list)
    }

    /** Counts how many separate lines pointed at each title. */
    fun combineQuotes(perLine: List<List<Candidate>>): List<Candidate> =
        perLine.flatten().groupBy { it.key }.map { (key, group) ->
            group.first().copy(matchedLines = perLine.count { line -> line.any { it.key == key } })
        }.sortedByDescending { it.matchedLines }.take(6)

    private fun parse(body: String): JsonElement? = runCatching { Json.parseToJsonElement(body) }.getOrNull()

    private fun candidate(o: JsonObject, provider: String): Candidate? {
        val imdb = o.str("imdbId")?.takeIf { Regex("tt\\d{5,12}").matches(it) } ?: return null
        val title = o.str("title")?.takeIf { it.isNotBlank() } ?: return null
        return Candidate(
            imdbId = imdb,
            tmdbId = o.num("tmdbId")?.toLong(),
            title = title,
            year = o.num("year")?.toInt(),
            season = o.num("season")?.toInt(),
            episode = o.num("episode")?.toInt(),
            score = o.num("confidence")?.takeIf { it in 0.0..1.0 },
            matchedLines = o.num("matchedLines")?.toInt() ?: 1,
            providers = setOf(provider),
        )
    }
}

fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
fun JsonObject.num(name: String): Double? = str(name)?.toDoubleOrNull()
fun JsonObject.bool(name: String): Boolean? = str(name)?.lowercase()?.toBooleanStrictOrNull()
