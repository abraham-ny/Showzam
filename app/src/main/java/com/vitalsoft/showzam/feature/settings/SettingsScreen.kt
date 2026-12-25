package com.vitalsoft.showzam.feature.settings

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.ump.UserMessagingPlatform
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.R
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.design.*
import com.vitalsoft.showzam.core.preferences.Settings
import com.vitalsoft.showzam.data.quietly
import com.vitalsoft.showzam.feature.overlay.BubbleService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.container
    val settings = app.settings.flow
    fun update(change: (Settings) -> Settings) {
        app.settings.update(change)
        app.breaker.reset()
    }

    var updateMessage by mutableStateOf("")
        private set

    fun checkUpdate() = viewModelScope.launch {
        updateMessage = "Checking…"
        val reached = app.updates.check()
        val release = app.updates.flow.value.release
        updateMessage = when {
            !reached -> "Couldn't check for updates."
            release != null && release.versionCode > BuildConfig.VERSION_CODE -> "Version ${release.versionName} is available."
            else -> "You're up to date."
        }
    }

    fun setBackground(source: Uri) = viewModelScope.launch {
        quietly {
            val path = withContext(Dispatchers.IO) {
                app.context.filesDir.listFiles { f -> f.name.startsWith("background") }?.forEach { it.delete() }
                val target = File(app.context.filesDir, "background-${System.currentTimeMillis()}")
                app.context.contentResolver.openInputStream(source)?.use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
                Uri.fromFile(target).toString()
            }
            update { it.copy(backgroundImage = path) }
        }
    }
}

@Composable
fun SettingsScreen(activity: MainActivity, vm: SettingsViewModel = viewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val image = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) vm.setBackground(it)
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var document by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun notify(on: Boolean, change: Settings.() -> Settings) {
        if (on && Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.update { it.change() }
    }

    fun show(title: String, asset: String) {
        document = title to context.assets.open(asset).bufferedReader().use { it.readText() }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Panel("Appearance") {
            Choices(listOf("system", "light", "dark"), s.theme) { v -> vm.update { it.copy(theme = v) } }
            Choices(palettes.keys.toList(), s.palette) { v -> vm.update { it.copy(palette = v, accent = 0) } }
            Text("Accent colour")
            Swatches(listOf(0L, 0xFF1E88C8, 0xFF8B5CF6, 0xFF2E9E6B, 0xFFE0901F, 0xFFE5484D), s.accent) { v ->
                vm.update { it.copy(accent = v) }
            }
            Text("Solid background")
            Swatches(listOf(0L, 0xFF000000, 0xFF101826, 0xFF1D1530, 0xFFF4F1EA), s.solidColor) { v ->
                vm.update {
                    // Keep text readable against the chosen colour.
                    val theme = when (v) { 0L -> it.theme; 0xFFF4F1EA -> "light"; else -> "dark" }
                    it.copy(solidColor = v, theme = theme, backgroundImage = "")
                }
            }
            Row {
                TextButton(onClick = {
                    image.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("Choose background image") }
                if (s.backgroundImage.isNotEmpty()) TextButton(onClick = { vm.update { it.copy(backgroundImage = "") } }) {
                    Text("Remove")
                }
            }
            Level("Glass opacity", s.glass, 0.15f..0.95f) { v -> vm.update { it.copy(glass = v) } }
            Level("Background blur (Android 12+)", s.blur, 0f..1f) { v -> vm.update { it.copy(blur = v) } }
            Level("Animation", s.animation, 0f..1.5f) { v -> vm.update { it.copy(animation = v) } }
            Toggle("Performance mode", s.performance) { v -> vm.update { it.copy(performance = v) } }
        }
        Panel("Identification") {
            Toggle("Autoplay clips (never on mobile data)", s.autoplay) { v -> vm.update { it.copy(autoplay = v) } }
            Field("Country code for streaming", s.country) { v -> vm.update { it.copy(country = v.uppercase().take(2)) } }
            Field("Speech language (e.g. en-US)", s.language) { v -> vm.update { it.copy(language = v.take(12)) } }
            Text("Optional: your own keys, stored only on this device.", style = MaterialTheme.typography.bodySmall)
            Field("Wyzie API key", s.wyzieKey, secret = true) { v -> vm.update { it.copy(wyzieKey = v.trim()) } }
            Field("TMDB read access token", s.tmdbToken, secret = true) { v -> vm.update { it.copy(tmdbToken = v.trim()) } }
        }
        Panel("Floating bubble and Quick Settings") {
            Text("The bubble needs permission to draw over other apps so it can sit above what you're watching.")
            Row {
                Button(onClick = {
                    if (SystemSettings.canDrawOverlays(context)) BubbleService.start(context)
                    else activity.startActivity(
                        Intent(SystemSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                    )
                }) { Text("Show bubble") }
                TextButton(onClick = { BubbleService.stop(context) }) { Text("Hide") }
            }
            Level("Bubble size", s.bubbleSize, 44f..96f) { v -> vm.update { it.copy(bubbleSize = v) } }
            Level("Bubble opacity", s.bubbleOpacity, 0.3f..1f) { v -> vm.update { it.copy(bubbleOpacity = v) } }
            Text("Size and opacity apply the next time the bubble is shown.", style = MaterialTheme.typography.bodySmall)
            Text("Quick Settings: swipe down twice, tap the edit button, then drag the ${stringResourceName()} tile into place.")
        }
        Panel("Notifications") {
            Toggle("Saved-show and new season updates", s.notifySaved) { v -> notify(v) { copy(notifySaved = v) } }
            Toggle("Recommendations", s.notifyRecommendations) { v -> notify(v) { copy(notifyRecommendations = v) } }
            Toggle("Weekly recap", s.notifyRecap) { v -> notify(v) { copy(notifyRecap = v) } }
            Toggle("Product announcements", s.notifyProduct) { v -> notify(v) { copy(notifyProduct = v) } }
            Toggle("Discovery reminders", s.notifyReminder) { v -> notify(v) { copy(notifyReminder = v) } }
            Level("Quiet from ${s.quietStart}:00", s.quietStart.toFloat(), 0f..23f) { v -> vm.update { it.copy(quietStart = v.toInt()) } }
            Level("Quiet until ${s.quietEnd}:00", s.quietEnd.toFloat(), 0f..23f) { v -> vm.update { it.copy(quietEnd = v.toInt()) } }
            Level("At most ${s.dailyCap} per day", s.dailyCap.toFloat(), 1f..3f) { v -> vm.update { it.copy(dailyCap = v.toInt()) } }
            Text("Delivery times are approximate.", style = MaterialTheme.typography.bodySmall)
        }
        Panel("Privacy and advertising") {
            Toggle("Send anonymous usage statistics", s.telemetry) { v -> vm.update { it.copy(telemetry = v) } }
            Text("Your first three identifications are ad-free. After that, ads may appear if this build has them configured.")
            TextButton(onClick = { show("Privacy policy", "PRIVACY.md") }) { Text("Privacy policy") }
            TextButton(onClick = { show("Terms of use", "TERMS.md") }) { Text("Terms of use") }
            TextButton(onClick = { UserMessagingPlatform.showPrivacyOptionsForm(activity) {} }) { Text("Ad privacy choices") }
        }
        Panel("About") {
            Text("${stringResourceName()} ${BuildConfig.VERSION_NAME}. No account needed.")
            Text("Manage history from the History tab. Purchases are not available yet.")
            TextButton(onClick = { vm.checkUpdate() }) { Text("Check for updates") }
            if (vm.updateMessage.isNotEmpty()) Text(vm.updateMessage)
            TextButton(onClick = { uri.openUri(context.container.updates.releasesPage) }) { Text("Release page") }
            TextButton(onClick = { show("Licences and attribution", "NOTICES.md") }) { Text("Licences and attribution") }
            Text("This product uses the TMDB API but is not endorsed or certified by TMDB.")
        }
    }
    document?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { document = null },
            title = { Text(title) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(body) } },
            confirmButton = { TextButton(onClick = { document = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun stringResourceName() = androidx.compose.ui.res.stringResource(R.string.app_name)

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionTitle(title)
    Glass(Modifier.fillMaxWidth(), content = content)
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }
}

@Composable
private fun Level(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Text(label)
    Slider(value, change, Modifier.semantics { contentDescription = label }, valueRange = range)
}

@Composable
private fun Field(label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    )
}

@Composable
private fun Choices(options: List<String>, selected: String, pick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(o == selected, { pick(o) }, label = { Text(o.replaceFirstChar { it.uppercase() }) }) }
    }
}

@Composable
private fun Swatches(colors: List<Long>, selected: Long, pick: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        colors.forEach { c ->
            Box(
                Modifier.size(if (c == selected) 40.dp else 32.dp).clip(CircleShape)
                    .background(if (c == 0L) Color.Gray else Color(c))
                    .clickable { pick(c) }
                    .semantics { contentDescription = if (c == 0L) "Default" else "Colour %06X".format(c and 0xFFFFFF) },
                contentAlignment = Alignment.Center,
            ) { if (c == 0L) Text("A", color = Color.White) }
        }
    }
}
