package com.vitalsoft.showzam.feature.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitalsoft.showzam.R
import com.vitalsoft.showzam.core.design.Glass

private val pages = listOf(
    "Name that line" to "Tap the big button while a film or show is playing. The dialogue is turned into text and matched to a movie or episode.",
    "What happens to audio" to "The microphone is on only while you listen. Your device's speech service may process audio online. " +
        "Lines of dialogue are sent to identification services. Recordings are not saved.",
    "No account" to "Your history stays on this device. Your first three identifications are ad-free.",
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val (title, body) = pages[page]
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
        Glass(Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, Modifier.padding(top = 8.dp))
        }
        Text("${page + 1} of ${pages.size}", textAlign = TextAlign.Center)
        Button(
            onClick = { if (page == pages.lastIndex) onDone() else page++ },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        ) { Text(if (page == pages.lastIndex) "Get started" else "Next") }
        if (page > 0) TextButton(onClick = { page-- }) { Text("Back") }
    }
}
