package com.vitalsoft.showzam.feature.home

import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdView
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.design.Glass

/** A labelled native ad for list screens. Falls back to the banner when no native unit is configured. */
@Composable
fun NativeAdCard() {
    val context = LocalContext.current
    val enabled by context.container.ads.enabled.collectAsStateWithLifecycle()
    if (!enabled) return
    if (BuildConfig.AD_NATIVE_ID.isEmpty()) {
        AdBanner()
        return
    }
    var ad by remember { mutableStateOf<NativeAd?>(null) }
    DisposableEffect(Unit) {
        var disposed = false
        AdLoader.Builder(context, BuildConfig.AD_NATIVE_ID)
            .forNativeAd { loaded ->
                if (disposed) loaded.destroy() else {
                    ad?.destroy()
                    ad = loaded
                }
            }
            .build()
            .loadAd(AdRequest.Builder().build())
        onDispose {
            disposed = true
            ad?.destroy()
        }
    }
    val current = ad ?: return
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    Glass(Modifier.fillMaxWidth()) {
        AndroidView(
            factory = { c ->
                NativeAdView(c).apply {
                    val column = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                    val label = TextView(c).apply { text = "Advertisement"; textSize = 11f }
                    val headline = TextView(c).apply { textSize = 16f }
                    val body = TextView(c).apply { textSize = 13f; maxLines = 2 }
                    val action = Button(c)
                    listOf(label, headline, body, action).forEach(column::addView)
                    addView(column)
                    headlineView = headline
                    bodyView = body
                    callToActionView = action
                }
            },
            update = { view ->
                val column = view.headlineView?.parent as LinearLayout
                (column.getChildAt(0) as TextView).setTextColor(color)
                (view.headlineView as TextView).apply { text = current.headline; setTextColor(color) }
                (view.bodyView as TextView).apply { text = current.body.orEmpty(); setTextColor(color) }
                (view.callToActionView as Button).text = current.callToAction ?: "Open"
                view.setNativeAd(current)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
