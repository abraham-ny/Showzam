package com.vitalsoft.showzam.feature.listening

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.design.*
import com.vitalsoft.showzam.core.Yarn

@Composable
fun ListeningScreen(activity: MainActivity, onClose: () -> Unit) {
    val session = LocalContext.current.container.session
    val state by session.state.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    BackHandler { session.cancel(); onClose() }

    // Listening and searching are shown on the home screen; this one reviews and edits dialogue.
    if (session.busy) return

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).imePadding().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Dialogue", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
        var text by remember(state.transcript) { mutableStateOf(state.transcript) }
        if (state.message.isNotEmpty()) Glass(Modifier.fillMaxWidth()) { Text(state.message) }
        OutlinedTextField(
            text, { text = it.take(4000) }, Modifier.fillMaxWidth().padding(top = 12.dp),
            label = { Text("Dialogue, one line per row") }, minLines = 4,
        )
        Button(
            onClick = { session.searchText(text, countSession = state.transcript.isEmpty()) },
            enabled = text.isNotBlank(), modifier = Modifier.padding(top = 12.dp),
        ) { Text("Search") }
        OutlinedButton(onClick = { activity.listen() }) { Text("Record again") }
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }
        if (first != null) TextButton(onClick = { uri.openUri(Yarn.searchUrl(first)) }) {
            Text("Search this line on Yarn (opens browser)")
        }
        TextButton(onClick = { session.cancel(); onClose() }) { Text("Close") }
    }
}
