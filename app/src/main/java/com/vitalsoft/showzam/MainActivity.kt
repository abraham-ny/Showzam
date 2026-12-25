package com.vitalsoft.showzam

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.vitalsoft.showzam.core.UpdateDecision
import com.vitalsoft.showzam.core.navigation.AppNavigation
import com.vitalsoft.showzam.feature.listening.ListeningService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** One-shot navigation requests raised by intents and permission results. */
    val routeRequests = MutableStateFlow<String?>(null)

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMicrophone()) listenNow()
        else Toast.makeText(this, R.string.mic_denied, Toast.LENGTH_LONG).show()
    }

    private val mediaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            container.session.importFile(uri)
            routeRequests.value = "home"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppNavigation(this) }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            container.updates.check()
            container.ads.prepare(this@MainActivity)
        }
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_LISTEN -> {
                // Posted so that the activity counts as foreground when the microphone service starts.
                window.decorView.post { listen() }
            }
            ACTION_LATEST -> routeRequests.value = "latest"
        }
    }

    private fun hasMicrophone() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun listen() {
        if (container.updates.flow.value.decision == UpdateDecision.REQUIRED) return
        // The tile and widgets must not record before the first-run explanation.
        if (!container.settings.value.onboarded) return
        if (hasMicrophone()) listenNow() else microphone.launch(
            if (Build.VERSION.SDK_INT >= 33) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            } else arrayOf(Manifest.permission.RECORD_AUDIO),
        )
    }

    private fun listenNow() {
        ListeningService.start(this)
        routeRequests.value = "home"
    }

    fun importMedia() = mediaPicker.launch(arrayOf("audio/*", "video/*"))

    companion object {
        const val ACTION_LISTEN = "com.vitalsoft.showzam.LISTEN"
        const val ACTION_LATEST = "com.vitalsoft.showzam.LATEST"
    }
}
