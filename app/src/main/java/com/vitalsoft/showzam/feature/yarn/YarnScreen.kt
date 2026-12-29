package com.vitalsoft.showzam.feature.yarn

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.ProviderResult
import com.vitalsoft.showzam.core.Yarn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

/**
 * Yarn's own search page, shown to the user. Nothing is read until they tap the button,
 * and then only the result titles and quotes already on screen.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YarnScreen(line: String, onBack: () -> Unit) {
    val session = LocalContext.current.container.session
    var web by remember { mutableStateOf<WebView?>(null) }
    var message by remember { mutableStateOf("When results appear, tap the button below.") }
    BackHandler { web?.takeIf { it.canGoBack() }?.goBack() ?: onBack() }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Close") }
            Text("Yarn search", style = MaterialTheme.typography.titleMedium)
        }
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        // Keep the screen on Yarn; other top-level destinations are ignored.
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                            request.isForMainFrame && !Yarn.isSite(request.url.toString())
                    }
                    loadUrl(Yarn.searchUrl(line))
                    web = this
                }
            },
            onRelease = { it.destroy() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        Text(message, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                val view = web ?: return@Button
                val searched = view.url?.let { Uri.parse(it).getQueryParameter("text") } ?: line
                view.evaluateJavascript("document.documentElement.outerHTML") { encoded ->
                    val html = runCatching { Json.parseToJsonElement(encoded).jsonPrimitive.content }.getOrNull()
                    val result = Yarn.parse(200, html.orEmpty(), searched)
                    if (result is ProviderResult.Success) session.showCandidates(result.candidates, searched)
                    else message = "No titles found on this page. Open a search results page and try again."
                }
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text("Identify from these results") }
    }
}
