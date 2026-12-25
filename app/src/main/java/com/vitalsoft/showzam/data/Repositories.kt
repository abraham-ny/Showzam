package com.vitalsoft.showzam.data

import android.content.Context
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.core.database.*
import com.vitalsoft.showzam.core.network.Gateway
import com.vitalsoft.showzam.core.network.http
import com.vitalsoft.showzam.core.network.send
import com.vitalsoft.showzam.core.preferences.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.*
import okhttp3.Request
import java.util.UUID

/** Remote configuration with a cached fallback. Failures leave the last valid copy in place. */
class ConfigRepository(private val gateway: Gateway, private val kv: KvDao) {
    private val state = MutableStateFlow(RemoteConfig())
    val flow: StateFlow<RemoteConfig> = state
    val value: RemoteConfig get() = state.value

    suspend fun load() {
        kv.get("config")?.let(ConfigParser::parse)?.let { state.value = it }
    }

    suspend fun refresh() = quietly {
        val reply = gateway.config() ?: return@quietly
        val parsed = if (reply.status == 200) ConfigParser.parse(reply.body) else null
        if (parsed != null) {
            kv.put(Entry("config", reply.body))
            state.value = parsed
        }
    }
}

data class UpdateState(val decision: UpdateDecision = UpdateDecision.NONE, val release: ReleaseInfo? = null)

class UpdateRepository(private val kv: KvDao, private val clock: InstallClock, private val config: ConfigRepository) {
    private val state = MutableStateFlow(UpdateState())
    val flow: StateFlow<UpdateState> = state
    val releasesPage = "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest"

    /** Returns false when GitHub could not be reached or no release manifest exists. */
    suspend fun check(): Boolean {
        val installed = clock.firstInstall()
        var reached = false
        if (BuildConfig.GITHUB_REPO.matches(Regex("[\\w.-]+/[\\w.-]+"))) quietly {
            val request = Request.Builder()
                .url("https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest/download/release-manifest.json")
            kv.get("update.etag")?.let { request.header("If-None-Match", it) }
            val reply = http.send(request.build())
            if (reply.status == 200 && ReleaseInfo.parse(reply.body) != null) {
                kv.put(Entry("update.manifest", reply.body))
                kv.put(Entry("update.etag", reply.etag.orEmpty()))
                reached = true
            } else if (reply.status == 304) reached = true
            if (reached) kv.put(Entry("update.checkedAt", System.currentTimeMillis().toString()))
        }
        val release = kv.get("update.manifest")?.let(ReleaseInfo::parse)
        state.value = UpdateState(
            UpdatePolicy.decide(
                installed, System.currentTimeMillis(), BuildConfig.VERSION_CODE.toLong(), release?.versionCode,
                kv.get("update.checkedAt")?.toLongOrNull(), config.value.updateThresholdDays,
            ),
            release,
        )
        return reached
    }
}

/** Anonymous, opt-in events kept in an outbox until the backend accepts them. */
class Telemetry(
    private val dao: OutboxDao,
    private val gateway: Gateway,
    private val settings: SettingsStore,
    private val schedule: () -> Unit,
) {
    suspend fun record(type: String, detail: Map<String, String> = emptyMap()) {
        if (!settings.value.telemetry || gateway.backend == null) return
        val metadata = buildJsonObject { detail.forEach { (k, v) -> put(k, v) } }.toString()
        dao.add(OutboxEvent(UUID.randomUUID().toString(), type, System.currentTimeMillis(), metadata))
        dao.trim()
        schedule()
    }

    /** True when nothing due remains. */
    suspend fun flush(): Boolean {
        if (!settings.value.telemetry) {
            dao.clear()
            return true
        }
        val due = dao.due(System.currentTimeMillis())
        if (due.isEmpty()) return true
        var ok = false
        quietly {
            val reply = gateway.proxy("telemetry", buildJsonObject {
                put("appVersion", BuildConfig.VERSION_NAME)
                putJsonArray("events") {
                    due.forEach { e ->
                        addJsonObject {
                            put("eventId", e.eventId)
                            put("type", e.type)
                            put("timestamp", e.timestamp)
                            put("metadata", e.metadata)
                        }
                    }
                }
            })
            ok = reply?.status == 200
        }
        if (ok) dao.remove(due.map { it.eventId }) else {
            val (drop, retry) = due.partition { it.attempts + 1 >= Backoff.MAX_ATTEMPTS }
            dao.remove(drop.map { it.eventId })
            dao.update(retry.map {
                it.copy(attempts = it.attempts + 1, nextAttemptAt = System.currentTimeMillis() + Backoff.delayMs(it.attempts))
            })
        }
        return ok
    }
}

suspend fun installationId(context: Context, store: KeyValueStore): String =
    store.putIfAbsent("installation_id", UUID.randomUUID().toString())

/** Runs optional work without letting it break the caller. */
inline fun quietly(block: () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Showzam", "Optional task failed: ${e.javaClass.simpleName}")
    }
}
