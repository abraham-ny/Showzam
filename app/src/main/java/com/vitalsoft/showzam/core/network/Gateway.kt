package com.vitalsoft.showzam.core.network

import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.core.Urls
import com.vitalsoft.showzam.core.num
import com.vitalsoft.showzam.core.preferences.SettingsStore
import com.vitalsoft.showzam.core.str
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Reply(val status: Int, val body: String, val etag: String? = null)

val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .callTimeout(40, TimeUnit.SECONDS)
    .build()

suspend fun OkHttpClient.send(request: Request): Reply = suspendCancellableCoroutine { cont ->
    val call = newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                response.use { cont.resume(Reply(it.code, it.body?.string().orEmpty(), it.header("ETag"))) }
            } catch (e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
    })
}

/**
 * Talks to Wyzie and TMDB. With the user's own key the call is direct; otherwise it goes
 * through the Apps Script proxy so that no developer key is ever inside the APK.
 */
class Gateway(private val settings: SettingsStore) {
    private val json = "application/json".toMediaType()
    val backend: String? get() = BuildConfig.BACKEND_URL.takeIf(Urls::safe)

    suspend fun identify(lines: List<String>): Reply? {
        val key = settings.value.wyzieKey
        val payload = buildJsonObject { putJsonArray("lines") { lines.take(20).forEach { add(it) } } }
        if (key.isNotBlank()) {
            val url = "https://sub.wyzie.io/identify".toHttp().addQueryParameter("key", key).build()
            return http.send(Request.Builder().url(url).post(payload.toString().toRequestBody(json)).build())
        }
        return proxy("identify", payload)
    }

    suspend fun quote(line: String): Reply? {
        val key = settings.value.wyzieKey
        if (key.isNotBlank()) {
            val url = "https://sub.wyzie.io/quote".toHttp()
                .addQueryParameter("q", line).addQueryParameter("limit", "5").addQueryParameter("key", key).build()
            return http.send(Request.Builder().url(url).build())
        }
        return proxy("quote", buildJsonObject { put("q", line) })
    }

    /** [path] is a TMDB v3 path such as "movie/603". */
    suspend fun tmdb(path: String, query: Map<String, String> = emptyMap()): Reply? {
        val token = settings.value.tmdbToken
        if (token.isNotBlank()) {
            val url = "https://api.themoviedb.org/3/$path".toHttp()
            query.forEach { (k, v) -> url.addQueryParameter(k, v) }
            return http.send(Request.Builder().url(url.build()).header("Authorization", "Bearer $token").build())
        }
        return proxy("tmdb", buildJsonObject {
            put("path", path)
            putJsonObject("query") { query.forEach { (k, v) -> put(k, v) } }
        })
    }

    private fun String.toHttp(): HttpUrl.Builder = toHttpUrl().newBuilder()

    /** Returns null when no backend is configured. */
    suspend fun proxy(action: String, payload: JsonObject): Reply? {
        val base = backend ?: return null
        val body = buildJsonObject {
            put("v", 1)
            put("action", action)
            put("payload", payload)
            put("installationId", installationId)
        }.toString()
        // Apps Script answers POST with a redirect that OkHttp follows as a GET, as intended.
        val reply = http.send(Request.Builder().url(base).post(body.toRequestBody(json)).build())
        if (reply.status != 200) return reply
        // Apps Script always returns HTTP 200, so the upstream status travels in the envelope.
        val envelope = runCatching { Json.parseToJsonElement(reply.body) as JsonObject }.getOrNull()
            ?: return Reply(502, "")
        return Reply(envelope.num("status")?.toInt() ?: 502, envelope.str("data").orEmpty())
    }

    var installationId: String = "unknown"

    suspend fun config(): Reply? {
        val base = backend ?: return null
        val url = base.toHttp().addQueryParameter("v", "1").addQueryParameter("action", "config").build()
        return http.send(Request.Builder().url(url).build())
    }
}
