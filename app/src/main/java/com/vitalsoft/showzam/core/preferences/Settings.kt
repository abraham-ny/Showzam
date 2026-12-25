package com.vitalsoft.showzam.core.preferences

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val theme: String = "system",
    val palette: String = "Ocean",
    val accent: Long = 0,
    val backgroundImage: String = "",
    val solidColor: Long = 0,
    val glass: Float = 0.6f,
    val blur: Float = 0.4f,
    val animation: Float = 1f,
    val performance: Boolean = false,
    val autoplay: Boolean = false,
    val country: String = "KE",
    val language: String = "en-US",
    val telemetry: Boolean = false,
    val bubbleSize: Float = 64f,
    val bubbleOpacity: Float = 0.9f,
    val notifySaved: Boolean = false,
    val notifyRecommendations: Boolean = false,
    val notifyRecap: Boolean = false,
    val notifyProduct: Boolean = false,
    val notifyReminder: Boolean = false,
    val quietStart: Int = 22,
    val quietEnd: Int = 8,
    val dailyCap: Int = 1,
    /** Optional keys the user types in. Stored only on this device. */
    val wyzieKey: String = "",
    val tmdbToken: String = "",
    val onboarded: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val flow: StateFlow<Settings> = state
    val value: Settings get() = state.value

    private fun load(): Settings = with(prefs) {
        val d = Settings()
        Settings(
            getString("theme", d.theme)!!, getString("palette", d.palette)!!, getLong("accent", 0),
            getString("backgroundImage", "")!!, getLong("solidColor", 0), getFloat("glass", d.glass),
            getFloat("blur", d.blur), getFloat("animation", d.animation), getBoolean("performance", false),
            getBoolean("autoplay", false), getString("country", d.country)!!, getString("language", d.language)!!,
            getBoolean("telemetry", false), getFloat("bubbleSize", d.bubbleSize), getFloat("bubbleOpacity", d.bubbleOpacity),
            getBoolean("notifySaved", false), getBoolean("notifyRecommendations", false), getBoolean("notifyRecap", false),
            getBoolean("notifyProduct", false), getBoolean("notifyReminder", false),
            getInt("quietStart", d.quietStart), getInt("quietEnd", d.quietEnd), getInt("dailyCap", d.dailyCap),
            getString("wyzieKey", "")!!, getString("tmdbToken", "")!!,
            getBoolean("onboarded", false),
        )
    }

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val s = change(state.value)
        prefs.edit()
            .putString("theme", s.theme).putString("palette", s.palette).putLong("accent", s.accent)
            .putString("backgroundImage", s.backgroundImage).putLong("solidColor", s.solidColor)
            .putFloat("glass", s.glass).putFloat("blur", s.blur).putFloat("animation", s.animation)
            .putBoolean("performance", s.performance).putBoolean("autoplay", s.autoplay)
            .putString("country", s.country).putString("language", s.language).putBoolean("telemetry", s.telemetry)
            .putFloat("bubbleSize", s.bubbleSize).putFloat("bubbleOpacity", s.bubbleOpacity)
            .putBoolean("notifySaved", s.notifySaved).putBoolean("notifyRecommendations", s.notifyRecommendations)
            .putBoolean("notifyRecap", s.notifyRecap).putBoolean("notifyProduct", s.notifyProduct)
            .putBoolean("notifyReminder", s.notifyReminder)
            .putInt("quietStart", s.quietStart).putInt("quietEnd", s.quietEnd).putInt("dailyCap", s.dailyCap)
            .putString("wyzieKey", s.wyzieKey).putString("tmdbToken", s.tmdbToken)
            .putBoolean("onboarded", s.onboarded)
            .apply()
        state.value = s
    }
}
