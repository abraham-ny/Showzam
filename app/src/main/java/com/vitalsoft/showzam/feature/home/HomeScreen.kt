package com.vitalsoft.showzam.feature.home

import android.app.Application
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.R
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.ConfigParser
import com.vitalsoft.showzam.core.UpdateDecision
import com.vitalsoft.showzam.core.design.*
import com.vitalsoft.showzam.data.metadata.image
import com.vitalsoft.showzam.feature.listening.Stage
import kotlinx.coroutines.delay
import com.vitalsoft.showzam.feature.results.openDiscovery
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.container
    val recent = app.db.history().unique().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val config = app.config.flow
    val update = app.updates.flow
}

@Composable
fun HomeScreen(activity: MainActivity, onResult: () -> Unit, onType: () -> Unit, vm: HomeViewModel = viewModel()) {
    val recent by vm.recent.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    var dismissed by remember { mutableStateOf(false) }
    val app = LocalContext.current.container
    val state by app.session.state.collectAsStateWithLifecycle()
    val busy = state.stage in setOf(Stage.LISTENING, Stage.TRANSCRIBING, Stage.SEARCHING)
    val listening = state.stage == Stage.LISTENING
    BackHandler(enabled = busy) { app.session.cancel() }

    var elapsed by remember { mutableLongStateOf(0) }
    LaunchedEffect(state.stage, state.startedAt) {
        elapsed = 0
        while (listening) {
            elapsed = (SystemClock.elapsedRealtime() - state.startedAt) / 1000
            delay(500)
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().then(if (busy) Modifier.navigationBarsPadding() else Modifier).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        if (!busy && update.decision == UpdateDecision.OPTIONAL && !dismissed) {
            val release = update.release
            val unsupported = release != null && BuildConfig.VERSION_CODE <
                maxOf(release.minimumSupportedVersionCode, config.minimumSupportedVersionCode)
            Glass(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(
                    if (unsupported) "This version is no longer supported. Please update."
                    else "Version ${release?.versionName} is available.",
                )
                Row {
                    TextButton(onClick = { uri.openUri(app.updates.releasesPage) }) { Text("Update") }
                    TextButton(onClick = { dismissed = true }) { Text("Later") }
                }
            }
        } else if (!busy) {
            val today = LocalDate.now().toString()
            config.announcements.firstOrNull { ConfigParser.active(it.startDate, it.endDate, today) }?.let {
                Glass(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(it.title, style = MaterialTheme.typography.titleSmall)
                    Text(it.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            LiquidButton(
                size = minOf(maxWidth, maxHeight),
                active = listening,
                level = state.level,
                label = when (state.stage) {
                    Stage.LISTENING -> "Done"
                    Stage.TRANSCRIBING, Stage.SEARCHING -> "Working"
                    else -> "Listen"
                },
            ) {
                if (listening) app.session.finishListening() else if (!busy) activity.listen()
            }
        }

        Text(
            when (state.stage) {
                Stage.LISTENING -> "Listening… %d:%02d".format(elapsed / 60, elapsed % 60)
                Stage.TRANSCRIBING -> state.message.ifEmpty { "Transcribing…" }
                Stage.SEARCHING -> "Searching for a match…"
                Stage.FOUND -> "Found it"
                else -> "Tap to identify what's playing"
            },
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
        )
        if (busy) {
            val heard = state.partial.ifBlank { state.utterances.lastOrNull()?.text.orEmpty() }
            Text(
                heard, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp),
            )
            if (listening) Text(
                if (state.onDevice) "Using on-device speech recognition."
                else "Your device's speech service may process audio on its servers.",
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            )
            TextButton(onClick = { app.session.cancel() }) { Text("Cancel") }
        } else {
            Text(
                "Movies and TV episodes, found from their dialogue.",
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { activity.importMedia() }) { Text("Import a file") }
                OutlinedButton(onClick = onType) { Text("Type a line") }
            }
            recent.firstOrNull()?.let { d ->
                Glass(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { openDiscovery(app, d); onResult() }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(image(d.posterPath, 154), null, Modifier.size(40.dp, 56.dp), contentScale = ContentScale.Crop)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("Last found", style = MaterialTheme.typography.labelSmall)
                            Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            AdBanner()
        }
    }
}

@Composable
fun AdBanner() {
    val enabled by LocalContext.current.container.ads.enabled.collectAsStateWithLifecycle()
    if (!enabled || BuildConfig.AD_BANNER_ID.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Advertisement", style = MaterialTheme.typography.labelSmall)
        AndroidView(
            factory = { context ->
                AdView(context).apply {
                    setAdSize(AdSize.BANNER)
                    adUnitId = BuildConfig.AD_BANNER_ID
                    loadAd(AdRequest.Builder().build())
                }
            },
            onRelease = { it.destroy() },
        )
    }
}
