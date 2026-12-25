package com.vitalsoft.showzam.core.workers

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.R
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.data.quietly
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object Workers {
    const val LISTENING_CHANNEL = "listening"
    private const val NEWS_CHANNEL = "news"
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(LISTENING_CHANNEL, context.getString(R.string.channel_listening), NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(NEWS_CHANNEL, context.getString(R.string.channel_news), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun flushTelemetry(context: Context) {
        val request = OneTimeWorkRequestBuilder<TelemetryWorker>().setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniqueWork("telemetry", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<DailyWorker>(12, TimeUnit.HOURS).setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Restarted by each discovery, so it fires only after two quiet weeks. */
    fun scheduleReminder(context: Context) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(14, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("reminder", ExistingWorkPolicy.REPLACE, request)
    }

    /** Applies quiet hours and the daily cap. Returns true only when the notification was posted. */
    suspend fun post(context: Context, id: Int, title: String, text: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val app = context.container
        val s = app.settings.value
        val key = "notify.count.${LocalDate.now()}"
        val sent = app.store.get(key)?.toIntOrNull() ?: 0
        if (!NotificationPolicy.allowed(LocalDateTime.now().hour, s.quietStart, s.quietEnd, sent, s.dailyCap)) return false
        val open = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, NEWS_CHANNEL)
            .setSmallIcon(R.drawable.ic_wave).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build()
        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            app.store.put(key, (sent + 1).toString())
            true
        } catch (e: SecurityException) {
            false
        }
    }
}

class TelemetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when {
        applicationContext.container.telemetry.flush() -> Result.success()
        runAttemptCount < Backoff.MAX_ATTEMPTS -> Result.retry()
        else -> Result.failure()
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (applicationContext.container.settings.value.notifyReminder) {
            Workers.post(applicationContext, 40, "Heard something familiar?", "Tap Listen to find where a line comes from.")
        }
        return Result.success()
    }
}

/** Refreshes configuration and sends at most one of each kind of opted-in notification. */
class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.container
        app.config.load()
        app.config.refresh()
        quietly { app.updates.check() }
        quietly { app.telemetry.flush() }
        val s = app.settings.value
        val today = LocalDate.now().toString()
        val week = System.currentTimeMillis() / (7 * DAY_MS)

        quietly {
            // At most one campaign per run, only in a category the user switched on.
            val next = app.config.value.campaigns.firstOrNull {
                val wanted = if (it.category == "product") s.notifyProduct else s.notifyRecommendations
                wanted && ConfigParser.active(it.startDate, it.endDate, today) && app.store.get("notified.${it.id}") == null
            }
            if (next != null && Workers.post(applicationContext, 10, next.title, next.message)) {
                app.store.put("notified.${next.id}", today)
            }
        }
        if (s.notifySaved) quietly {
            // Only a real change in TMDB's season count triggers this.
            for (f in app.db.history().favoriteList().filter { it.type == "TV" }.take(10)) {
                val id = f.tmdbId ?: continue
                val latest = app.tmdb.seasonCount(id) ?: continue
                val known = f.knownSeasons
                if (known == null) app.db.history().save(f.copy(knownSeasons = latest))
                else if (latest > known && Workers.post(applicationContext, 20, f.title, "TMDB now lists season $latest.")) {
                    app.db.history().save(f.copy(knownSeasons = latest))
                }
            }
        }
        if (s.notifyRecommendations && app.store.get("recommended.week") != week.toString()) quietly {
            val f = app.db.history().favoriteList().firstOrNull()
            val pick = f?.let {
                val type = MediaType.valueOf(it.type)
                app.tmdb.lookup(Candidate(it.imdbId, it.tmdbId, it.title, season = if (type == MediaType.TV) it.season else null))
                    ?.related?.randomOrNull()
            }
            if (f != null && pick != null && Workers.post(applicationContext, 30, "Because you saved ${f.title}", pick.title)) {
                app.store.put("recommended.week", week.toString())
            }
        }
        if (s.notifyRecap && app.store.get("recap.week") != week.toString()) quietly {
            val count = app.db.history().uniqueSince(System.currentTimeMillis() - 7 * DAY_MS)
            if (count > 0 && Workers.post(applicationContext, 50, "Your week", "You discovered $count title(s).")) {
                app.store.put("recap.week", week.toString())
            }
        }
        return Result.success()
    }
}
