package com.vitalsoft.showzam.core

const val DAY_MS = 86_400_000L

/** Persistent string key/value storage, so policies can be tested without Android. */
interface KeyValueStore {
    suspend fun get(key: String): String?
    suspend fun put(key: String, value: String)
    /** Writes only if absent and returns the stored value. */
    suspend fun putIfAbsent(key: String, value: String): String
}

class InstallClock(private val store: KeyValueStore, private val now: () -> Long = System::currentTimeMillis) {
    /** Created once on first launch and never overwritten. */
    suspend fun firstInstall(): Long = store.putIfAbsent(KEY, now().toString()).toLong()

    companion object {
        const val KEY = "first_install_timestamp"
    }
}

enum class UpdateDecision { NONE, OPTIONAL, REQUIRED }

object UpdatePolicy {
    const val DEFAULT_THRESHOLD_DAYS = 90

    /** A required update needs BOTH an old installation AND a newer release confirmed by a fresh check. */
    fun decide(
        firstInstall: Long,
        now: Long,
        installedCode: Long,
        latestCode: Long?,
        checkedAt: Long?,
        thresholdDays: Int = DEFAULT_THRESHOLD_DAYS,
    ): UpdateDecision {
        if (latestCode == null || latestCode <= installedCode) return UpdateDecision.NONE
        val fresh = checkedAt != null && now - checkedAt in 0..DAY_MS
        val old = now - firstInstall >= thresholdDays * DAY_MS
        return if (old && fresh) UpdateDecision.REQUIRED else UpdateDecision.OPTIONAL
    }
}

object AdPolicy {
    const val FREE_SESSIONS = 3
    const val INTERSTITIAL_EVERY = 3
    const val INTERSTITIAL_MIN_GAP_MS = 3 * 60_000L

    /** [session] is the 1-based number of the current identification attempt. */
    fun adsAllowed(session: Int) = session > FREE_SESSIONS

    fun interstitialAllowed(session: Int, lastShownSession: Int, lastShownAt: Long, now: Long): Boolean =
        adsAllowed(session) &&
            (lastShownSession == 0 || session - lastShownSession >= INTERSTITIAL_EVERY) &&
            now - lastShownAt >= INTERSTITIAL_MIN_GAP_MS
}

class SessionCounter(private val store: KeyValueStore) {
    suspend fun count(): Int = store.get(KEY)?.toIntOrNull() ?: 0

    /** Persisted before the attempt runs, so force-closing cannot reset it. */
    suspend fun startSession(): Int {
        val next = count() + 1
        store.put(KEY, next.toString())
        return next
    }

    companion object {
        const val KEY = "session_count"
    }
}

object NotificationPolicy {
    /** Quiet hours may wrap midnight, e.g. 22 to 7. Equal values disable them. */
    fun quiet(hour: Int, start: Int, end: Int): Boolean = when {
        start == end -> false
        start < end -> hour >= start && hour < end
        else -> hour >= start || hour < end
    }

    fun allowed(hour: Int, quietStart: Int, quietEnd: Int, sentToday: Int, dailyCap: Int) =
        sentToday < dailyCap && !quiet(hour, quietStart, quietEnd)
}

object Backoff {
    const val MAX_ATTEMPTS = 8

    fun delayMs(attempt: Int, random: Double = Math.random()): Long {
        val base = minOf(60_000L shl attempt.coerceIn(0, 10), 6 * 3_600_000L)
        return base / 2 + (base / 2 * random).toLong()
    }
}
