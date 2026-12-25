package com.vitalsoft.showzam.feature.history

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.Candidate
import com.vitalsoft.showzam.core.design.*
import com.vitalsoft.showzam.data.metadata.image
import com.vitalsoft.showzam.data.quietly
import com.vitalsoft.showzam.feature.home.NativeAdCard
import com.vitalsoft.showzam.feature.results.openDiscovery
import com.vitalsoft.showzam.feature.widgets.Widgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

class HistoryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.container
    private val dao = app.db.history()
    val discoveries = dao.unique().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favorites = dao.favorites().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun delete(key: String) = viewModelScope.launch { dao.delete(key); Widgets.refresh(app.context) }
    fun unfavorite(key: String) = viewModelScope.launch { dao.unfavorite(key) }
    fun clear() = viewModelScope.launch { dao.clear(); dao.clearFavorites(); Widgets.refresh(app.context) }

    fun export(uri: Uri) = viewModelScope.launch {
        quietly {
            val json = buildJsonArray {
                dao.all().forEach { d ->
                    addJsonObject {
                        put("imdbId", d.imdbId); put("tmdbId", d.tmdbId); put("type", d.type)
                        put("season", d.season); put("episode", d.episode); put("title", d.title)
                        put("year", d.year); put("genres", d.genres); put("discoveredAt", d.discoveredAt)
                        put("provider", d.provider); put("confidence", d.score); put("country", d.country)
                    }
                }
            }.toString()
            withContext(Dispatchers.IO) {
                app.context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
            }
        }
    }
}

@Composable
fun HistoryScreen(vm: HistoryViewModel = viewModel(), onOpen: () -> Unit) {
    val discoveries by vm.discoveries.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val app = LocalContext.current.container
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) vm.export(it)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        TabRow(tab, containerColor = androidx.compose.ui.graphics.Color.Transparent) {
            listOf("History", "Favourites").forEachIndexed { i, name -> Tab(tab == i, { tab = i }, text = { Text(name) }) }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search titles") }, singleLine = true)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { NativeAdCard() }
            if (tab == 0) {
                val shown = discoveries.filter { it.title.contains(query, ignoreCase = true) }
                if (shown.isEmpty()) item { Text("No discoveries yet.", Modifier.padding(16.dp)) }
                items(shown, key = { it.productionKey }) { d ->
                    Item(d.title, subtitle(d.year, d.season, d.episode), d.posterPath, { openDiscovery(app, d); onOpen() }) {
                        vm.delete(d.productionKey)
                    }
                }
            } else {
                val shown = favorites.filter { it.title.contains(query, ignoreCase = true) }
                if (shown.isEmpty()) item { Text("No favourites yet.", Modifier.padding(16.dp)) }
                items(shown, key = { it.productionKey }) { f ->
                    val open = {
                        app.session.open(Candidate(f.imdbId, f.tmdbId, f.title, f.year, f.season, f.episode))
                        onOpen()
                    }
                    Item(f.title, subtitle(f.year, f.season, f.episode), f.posterPath, open) { vm.unfavorite(f.productionKey) }
                }
            }
        }
        Row {
            TextButton(onClick = { export.launch("discoveries.json") }) { Text("Export") }
            TextButton(onClick = { confirm = true }) { Text("Clear all") }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Clear history and favourites?") },
        text = { Text("This removes them from this device and cannot be undone.") },
        confirmButton = { TextButton(onClick = { vm.clear(); confirm = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

private fun subtitle(year: Int?, season: Int?, episode: Int?) =
    listOfNotNull(year?.toString(), season?.let { "S${it}E${episode ?: "?"}" }).joinToString(" · ")

@Composable
private fun Item(title: String, subtitle: String, poster: String?, open: () -> Unit, remove: () -> Unit) {
    Glass(Modifier.fillMaxWidth(), onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(image(poster, 154), null, Modifier.size(56.dp, 80.dp), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = remove) { Icon(Icons.Filled.Delete, "Remove") }
        }
    }
}
