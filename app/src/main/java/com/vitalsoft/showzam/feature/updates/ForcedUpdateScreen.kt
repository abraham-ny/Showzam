package com.vitalsoft.showzam.feature.updates

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.core.ReleaseInfo
import com.vitalsoft.showzam.core.design.Glass

@Composable
fun ForcedUpdateScreen(release: ReleaseInfo, releasesPage: String) {
    val uri = LocalUriHandler.current
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glass(Modifier.fillMaxWidth()) {
            Text("Update required", style = MaterialTheme.typography.headlineSmall)
            Text("This installation is more than 90 days old and a newer version is available. Update to keep identifying dialogue.")
            Text("Installed: ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 12.dp))
            Text("Available: ${release.versionName}")
            if (release.releaseNotes.isNotBlank()) Text(release.releaseNotes, Modifier.padding(top = 8.dp))
            Text(
                "Download the APK from the release page and open it. Android may ask you to allow installs from your browser.",
                Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
            )
            // Always the official release page, whatever the manifest says.
            Button(onClick = { uri.openUri(releasesPage) }) { Text("Update") }
        }
    }
}
