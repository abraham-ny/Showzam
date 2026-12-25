package com.vitalsoft.showzam.data.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.*
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.core.AdPolicy
import com.vitalsoft.showzam.core.KeyValueStore
import com.vitalsoft.showzam.core.SessionCounter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Nothing here touches the ads SDK until the free sessions are used up. */
class AdsManager(private val store: KeyValueStore, private val sessions: SessionCounter) {
    private val state = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = state
    private var interstitial: InterstitialAd? = null
    private var starting = false

    suspend fun prepare(activity: Activity) {
        if (!BuildConfig.ADS_CONFIGURED || !AdPolicy.adsAllowed(sessions.count())) return
        if (state.value) {
            load(activity.applicationContext)
            return
        }
        if (starting) return
        starting = true
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(
            activity, ConsentRequestParameters.Builder().build(),
            { UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { start(activity.applicationContext, consent) } },
            { start(activity.applicationContext, consent) },
        )
    }

    private fun start(context: Context, consent: ConsentInformation) {
        if (!consent.canRequestAds()) {
            starting = false
            return
        }
        MobileAds.initialize(context)
        state.value = true
        load(context)
    }

    private fun load(context: Context) {
        if (interstitial != null || BuildConfig.AD_INTERSTITIAL_ID.isEmpty()) return
        InterstitialAd.load(context, BuildConfig.AD_INTERSTITIAL_ID, AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) { interstitial = ad }
                override fun onAdFailedToLoad(error: LoadAdError) { interstitial = null }
            })
    }

    /** Always calls [then] exactly once, immediately if no ad is ready or due. */
    suspend fun showBeforeResult(activity: Activity, then: () -> Unit) {
        val ad = interstitial
        val session = sessions.count()
        val now = System.currentTimeMillis()
        val due = ad != null && AdPolicy.interstitialAllowed(
            session, store.get("ad.session")?.toIntOrNull() ?: 0, store.get("ad.at")?.toLongOrNull() ?: 0, now,
        )
        if (!due || ad == null) {
            then()
            return
        }
        store.put("ad.session", session.toString())
        store.put("ad.at", now.toString())
        interstitial = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                load(activity.applicationContext)
                then()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) = then()
        }
        ad.show(activity)
    }
}
