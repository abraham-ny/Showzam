package com.vitalsoft.showzam

import android.app.Application
import android.content.Context
import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.core.database.AppDatabase
import com.vitalsoft.showzam.core.database.RoomKeyValueStore
import com.vitalsoft.showzam.core.network.Gateway
import com.vitalsoft.showzam.core.preferences.SettingsStore
import com.vitalsoft.showzam.core.workers.Workers
import com.vitalsoft.showzam.data.*
import com.vitalsoft.showzam.data.ads.AdsManager
import com.vitalsoft.showzam.data.identification.WyzieIdentifyProvider
import com.vitalsoft.showzam.data.identification.WyzieQuoteProvider
import com.vitalsoft.showzam.data.identification.YarnProvider
import com.vitalsoft.showzam.data.metadata.TmdbRepository
import com.vitalsoft.showzam.feature.listening.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual dependency container; one instance per process. */
class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db = AppDatabase.create(context)
    val settings = SettingsStore(context)
    val store = RoomKeyValueStore(db.kv())
    val gateway = Gateway(settings)
    val config = ConfigRepository(gateway, db.kv())
    val installClock = InstallClock(store)
    val sessions = SessionCounter(store)
    val updates = UpdateRepository(db.kv(), installClock, config)
    val telemetry = Telemetry(db.outbox(), gateway, settings) { Workers.flushTelemetry(context) }
    val tmdb = TmdbRepository(gateway, db.kv())
    val ads = AdsManager(store, sessions)
    val breaker = CircuitBreaker()
    private val providers = listOf(WyzieIdentifyProvider(gateway), WyzieQuoteProvider(gateway), YarnProvider())

    val orchestrator = IdentificationOrchestrator({
        val remote = config.value.providers.associateBy { it.id }
        providers.filter { remote[it.id]?.enabled != false }
            .sortedBy { remote[it.id]?.priority ?: (providers.indexOf(it) + 1) * 10 }
    }, breaker)

    val session = Session(this)
}

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Workers.createChannels(this)
        container.scope.launch {
            quietly {
                container.installClock.firstInstall()
                container.gateway.installationId = installationId(this@App, container.store)
                container.config.load()
                Workers.schedulePeriodic(this@App)
                container.config.refresh()
                container.updates.check()
                container.telemetry.record("app_open")
            }
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as App).container
