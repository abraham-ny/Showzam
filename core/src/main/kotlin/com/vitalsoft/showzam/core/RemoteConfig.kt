package com.vitalsoft.showzam.core

import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder

data class Affiliate(
    val id: String, val name: String, val urlTemplate: String, val countries: Set<String>,
    val contentTypes: Set<String>, val priority: Int, val filled: Boolean,
    val affiliate: Boolean, val disclosure: String, val startDate: String, val endDate: String,
    val logoUrl: String? = null,
)

data class Campaign(
    val id: String, val title: String, val message: String, val category: String,
    val startDate: String, val endDate: String,
)

data class Announcement(
    val id: String, val title: String, val message: String, val type: String,
    val startDate: String, val endDate: String, val priority: Int,
)

data class ProviderSetting(val id: String, val enabled: Boolean, val priority: Int)

data class RemoteConfig(
    val providers: List<ProviderSetting> = emptyList(),
    val affiliates: List<Affiliate> = emptyList(),
    val announcements: List<Announcement> = emptyList(),
    val flags: Map<String, Boolean> = emptyMap(),
    val minimumSupportedVersionCode: Long = 0,
    val updateThresholdDays: Int = UpdatePolicy.DEFAULT_THRESHOLD_DAYS,
    /** imdbId to a direct video URL the developer is licensed to play. */
    val clips: Map<String, String> = emptyMap(),
    val campaigns: List<Campaign> = emptyList(),
)

object Urls {
    /** HTTPS only, with a real host and no embedded credentials. */
    fun safe(url: String?): Boolean {
        if (url == null || url.length > 2000) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    private val placeholders = listOf("{title}", "{imdb}", "{year}")

    /** Placeholders may appear only in the path or query, never in the host. */
    fun safeTemplate(t: String): Boolean {
        if (!safe(placeholders.fold(t) { s, p -> s.replace(p, "x") })) return false
        val host = t.removePrefix("https://").substringBefore('/').substringBefore('?')
        return '{' !in host
    }

    fun fill(template: String, title: String, imdb: String, year: Int?): String = template
        .replace("{title}", encode(title)).replace("{imdb}", if (imdb.startsWith("tt")) encode(imdb) else "").replace("{year}", year?.toString() ?: "")

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

object ConfigParser {
    /** Returns null for an unusable response; invalid individual entries are dropped. */
    fun parse(body: String): RemoteConfig? {
        val root = runCatching { Json.parseToJsonElement(body) as JsonObject }.getOrNull() ?: return null
        if (root.bool("ok") != true) return null
        val data = root["data"] as? JsonObject ?: return null
        fun rows(name: String) = (data[name] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().take(100)
        fun list(s: String?) = s.orEmpty().split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()

        val providers = rows("providers").mapNotNull { o ->
            val id = o.str("provider_id")?.takeIf { it == Wyzie.IDENTIFY || it == Wyzie.QUOTE || it == Yarn.ID } ?: return@mapNotNull null
            ProviderSetting(id, o.bool("enabled") ?: true, o.num("priority")?.toInt() ?: 100)
        }
        val affiliates = rows("affiliates").mapNotNull { o ->
            val url = o.str("url_template")?.takeIf(Urls::safeTemplate) ?: return@mapNotNull null
            val name = o.str("name")?.trim()?.take(40)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (o.bool("enabled") != true) return@mapNotNull null
            Affiliate(
                o.str("service_id") ?: name, name, url, list(o.str("countries")), list(o.str("content_types")),
                o.num("priority")?.toInt() ?: 100, o.str("button_style") != "outline",
                o.bool("affiliate") ?: true, o.str("disclosure").orEmpty().take(200),
                o.str("start_date").orEmpty().take(10), o.str("end_date").orEmpty().take(10),
                o.str("logo_url")?.takeIf(Urls::safe),
            )
        }.sortedBy { it.priority }
        val announcements = rows("announcements").mapNotNull { o ->
            if (o.bool("enabled") != true) return@mapNotNull null
            val id = o.str("announcement_id")?.take(64)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = o.str("title")?.take(80)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Announcement(
                id, title, o.str("message").orEmpty().take(300), o.str("type") ?: "info",
                o.str("start_date").orEmpty().take(10), o.str("end_date").orEmpty().take(10),
                o.num("priority")?.toInt() ?: 100,
            )
        }.sortedBy { it.priority }
        val config = data["config"] as? JsonObject ?: JsonObject(emptyMap())
        val flags = config.keys.filter { it.startsWith("flag_") }
            .mapNotNull { k -> config.bool(k)?.let { k.removePrefix("flag_") to it } }.toMap()
        val clips = rows("clips").mapNotNull { o ->
            val imdb = o.str("imdb_id") ?: return@mapNotNull null
            val url = o.str("url")?.takeIf(Urls::safe) ?: return@mapNotNull null
            imdb to url
        }.toMap()
        val campaigns = rows("campaigns").mapNotNull { o ->
            if (o.bool("enabled") != true) return@mapNotNull null
            val id = o.str("campaign_id")?.take(64)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = o.str("title")?.take(80)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val category = o.str("category")?.takeIf { it == "product" || it == "recommendation" } ?: return@mapNotNull null
            Campaign(
                id, title, o.str("message").orEmpty().take(300), category,
                o.str("start_date").orEmpty().take(10), o.str("end_date").orEmpty().take(10),
            )
        }
        return RemoteConfig(
            providers, affiliates, announcements, flags,
            config.num("minimum_supported_version_code")?.toLong()?.coerceAtLeast(0) ?: 0,
            config.num("update_threshold_days")?.toInt()?.coerceIn(30, 3650) ?: UpdatePolicy.DEFAULT_THRESHOLD_DAYS,
            clips,
            campaigns,
        )
    }

    /** Dates are ISO yyyy-MM-dd strings, which sort chronologically. Blank means unbounded. */
    fun active(start: String, end: String, today: String) =
        (start.isBlank() || start <= today) && (end.isBlank() || today <= end)

    fun affiliatesFor(all: List<Affiliate>, country: String, type: MediaType, today: String) = all.filter {
        (it.countries.isEmpty() || country.uppercase() in it.countries) &&
            (it.contentTypes.isEmpty() || type.name in it.contentTypes) &&
            active(it.startDate, it.endDate, today)
    }
}

data class ReleaseInfo(
    val versionName: String, val versionCode: Long, val publishedAt: String,
    val minimumSupportedVersionCode: Long, val downloadUrl: String, val releaseNotes: String,
) {
    companion object {
        fun parse(body: String): ReleaseInfo? {
            val o = runCatching { Json.parseToJsonElement(body) as JsonObject }.getOrNull() ?: return null
            val url = o.str("downloadUrl")?.takeIf(Urls::safe) ?: return null
            val code = o.num("versionCode")?.toLong() ?: return null
            return ReleaseInfo(
                o.str("latestVersion") ?: return null, code, o.str("publishedAt").orEmpty(),
                o.num("minimumSupportedVersion")?.toLong() ?: 0, url, o.str("releaseNotes").orEmpty().take(2000),
            )
        }
    }
}
