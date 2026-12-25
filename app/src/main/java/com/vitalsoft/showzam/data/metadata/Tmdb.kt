package com.vitalsoft.showzam.data.metadata

import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.core.database.Entry
import com.vitalsoft.showzam.core.database.KvDao
import com.vitalsoft.showzam.core.network.Gateway
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

data class Person(val name: String, val role: String, val photo: String?)
data class Related(val tmdbId: Long, val title: String, val poster: String?, val type: MediaType)
data class Streaming(val link: String?, val services: List<String>)

data class Metadata(
    val tmdbId: Long, val title: String, val year: Int?, val overview: String,
    val poster: String?, val backdrop: String?, val genres: List<String>, val rating: Double?,
    val director: String?, val cast: List<Person>, val related: List<Related>,
    val episodeTitle: String?, val trailerUrl: String?, val seasons: Int?,
)

interface MetadataProvider {
    suspend fun lookup(candidate: Candidate): Metadata?
}

interface StreamingAvailabilityProvider {
    /** Null means unknown; an empty list means nothing is listed for that country. */
    suspend fun availability(tmdbId: Long, type: MediaType, country: String): Streaming?
}

fun image(path: String?, width: Int = 500): String? =
    path?.takeIf { it.matches(Regex("/[\\w.-]+")) }?.let { "https://image.tmdb.org/t/p/w$width$it" }

class TmdbRepository(private val gateway: Gateway, private val cache: KvDao) : MetadataProvider, StreamingAvailabilityProvider {

    override suspend fun lookup(candidate: Candidate): Metadata? {
        val kind = if (candidate.type == MediaType.TV) "tv" else "movie"
        val id = candidate.tmdbId
            ?: (if (candidate.imdbId.startsWith("tt")) findByImdb(candidate.imdbId, kind) else findByTitle(candidate, kind))
            ?: return null
        val o = fetch("$kind/$id", mapOf("append_to_response" to "credits,recommendations,videos")) ?: return null
        val episode = if (candidate.season != null && candidate.episode != null) {
            fetch("tv/$id/season/${candidate.season}/episode/${candidate.episode}")
        } else null
        val credits = o.obj("credits")
        val director = credits.list("crew").firstOrNull { it.str("job") == "Director" }?.str("name")
            ?: o.list("created_by").firstOrNull()?.str("name")
        val trailer = o.obj("videos").list("results")
            .filter { it.str("site") == "YouTube" && it.str("type") == "Trailer" }
            .sortedByDescending { it.bool("official") == true }
            .firstNotNullOfOrNull { v -> v.str("key")?.takeIf { it.matches(Regex("[\\w-]{5,20}")) } }
        return Metadata(
            tmdbId = id,
            title = o.str("title") ?: o.str("name") ?: candidate.title,
            year = (o.str("release_date") ?: o.str("first_air_date"))?.take(4)?.toIntOrNull(),
            overview = episode?.str("overview")?.takeIf { it.isNotBlank() } ?: o.str("overview").orEmpty(),
            poster = o.str("poster_path"),
            backdrop = episode?.str("still_path") ?: o.str("backdrop_path"),
            genres = o.list("genres").mapNotNull { it.str("name") },
            rating = (episode ?: o).num("vote_average")?.takeIf { it > 0 },
            director = director,
            cast = credits.list("cast").take(12).mapNotNull {
                Person(it.str("name") ?: return@mapNotNull null, it.str("character").orEmpty(), it.str("profile_path"))
            },
            related = o.obj("recommendations").list("results").take(12).mapNotNull {
                Related(
                    it.num("id")?.toLong() ?: return@mapNotNull null,
                    it.str("title") ?: it.str("name") ?: return@mapNotNull null,
                    it.str("poster_path"), candidate.type,
                )
            },
            episodeTitle = episode?.str("name"),
            trailerUrl = trailer?.let { "https://www.youtube.com/watch?v=$it" },
            seasons = o.num("number_of_seasons")?.toInt(),
        )
    }

    override suspend fun availability(tmdbId: Long, type: MediaType, country: String): Streaming? {
        val kind = if (type == MediaType.TV) "tv" else "movie"
        val o = fetch("$kind/$tmdbId/watch/providers") ?: return null
        // Only the selected country's entry is read; other regions are never substituted.
        val region = o.obj("results").obj(country.uppercase())
        val services = listOf("flatrate", "free", "ads", "rent", "buy")
            .flatMap { region.list(it) }.mapNotNull { it.str("provider_name") }.distinct()
        return Streaming(region.str("link")?.takeIf(Urls::safe), services)
    }

    /** Latest season count, bypassing the cache, for saved-show alerts. */
    suspend fun seasonCount(tmdbId: Long): Int? = fetch("tv/$tmdbId", fresh = true)?.num("number_of_seasons")?.toInt()

    private suspend fun findByTitle(c: Candidate, kind: String): Long? {
        val query = mutableMapOf("query" to c.title.take(100))
        c.year?.let { query[if (kind == "tv") "first_air_date_year" else "year"] = it.toString() }
        return fetch("search/$kind", query)?.list("results")?.firstOrNull()?.num("id")?.toLong()
    }

    private suspend fun findByImdb(imdb: String, kind: String): Long? =
        fetch("find/$imdb", mapOf("external_source" to "imdb_id"))
            ?.list("${kind}_results")?.firstOrNull()?.num("id")?.toLong()

    private suspend fun fetch(path: String, query: Map<String, String> = emptyMap(), fresh: Boolean = false): JsonObject? {
        val key = "tmdb:$path?$query"
        val cached = cache.get(key)?.let { entry ->
            val at = entry.substringBefore('|').toLongOrNull() ?: 0
            at to entry.substringAfter('|')
        }
        if (!fresh && cached != null && System.currentTimeMillis() - cached.first < 7 * DAY_MS) return parse(cached.second)
        return try {
            val reply = gateway.tmdb(path, query)
            if (reply != null && reply.status == 200) {
                parse(reply.body)?.also { cache.put(Entry(key, "${System.currentTimeMillis()}|${reply.body}")) }
            } else cached?.let { parse(it.second) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cached?.let { parse(it.second) }
        }
    }

    private fun parse(s: String) = runCatching { Json.parseToJsonElement(s) as JsonObject }.getOrNull()
    private fun JsonObject.obj(name: String) = this[name] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.list(name: String) = (this[name] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
}
