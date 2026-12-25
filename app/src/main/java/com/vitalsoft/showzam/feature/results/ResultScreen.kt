package com.vitalsoft.showzam.feature.results

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.vitalsoft.showzam.AppContainer
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.*
import com.vitalsoft.showzam.core.database.Discovery
import com.vitalsoft.showzam.core.database.Favorite
import com.vitalsoft.showzam.core.design.*
import com.vitalsoft.showzam.data.metadata.Streaming
import com.vitalsoft.showzam.data.metadata.image
import com.vitalsoft.showzam.data.quietly
import kotlinx.coroutines.launch
import java.time.LocalDate

fun openDiscovery(app: AppContainer, d: Discovery) = app.session.open(
    Candidate(
        imdbId = d.imdbId, tmdbId = d.tmdbId, title = d.title, year = d.year, season = d.season,
        episode = d.episode, score = d.score, providers = d.provider.split('+').toSet(),
    ),
)

class ResultViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.container
    val result = app.session.result
    val config = app.config.flow
    fun favorite(key: String) = app.db.history().isFavorite(key)

    fun toggleFavorite(current: Boolean) = viewModelScope.launch {
        val r = result.value ?: return@launch
        val c = r.selected
        if (current) app.db.history().unfavorite(c.key) else app.db.history().save(
            Favorite(
                c.key, c.imdbId, r.metadata?.tmdbId ?: c.tmdbId, c.type.name, c.season, c.episode,
                r.metadata?.title ?: c.title, r.metadata?.year ?: c.year, r.metadata?.poster,
                r.metadata?.seasons, System.currentTimeMillis(),
            ),
        )
    }

    suspend fun streaming(tmdbId: Long, type: MediaType): Streaming? {
        var found: Streaming? = null
        quietly { found = app.tmdb.availability(tmdbId, type, app.settings.value.country) }
        return found
    }

    val country get() = app.settings.value.country
    val autoplay get() = app.settings.value.autoplay
    fun select(c: Candidate) = app.session.select(c)
    fun editTranscript(text: String) = app.session.editTranscript(text)
}

@Composable
fun ResultScreen(activity: MainActivity, vm: ResultViewModel = viewModel(), onBack: () -> Unit) {
    val result by vm.result.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val r = result ?: run {
        Text("Nothing to show yet.", Modifier.statusBarsPadding().padding(24.dp))
        return
    }
    val c = r.selected
    val m = r.metadata
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val favorites by remember(c.key) { vm.favorite(c.key) }.collectAsStateWithLifecycle(0)
    var streaming by remember(c.key) { mutableStateOf<Streaming?>(null) }
    LaunchedEffect(m?.tmdbId, c.key) { streaming = m?.let { vm.streaming(it.tmdbId, c.type) } }
    val title = m?.title ?: c.title
    val year = m?.year ?: c.year

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val poster = image(m?.backdrop, 780) ?: image(m?.poster, 780)
        val clip = config.clips[c.imdbId]?.takeIf { config.flags["clips"] != false }
        if (clip != null) ClipPlayer(clip, poster, vm.autoplay)
        else AsyncImage(poster, title, Modifier.fillMaxWidth().height(260.dp), contentScale = ContentScale.Crop)

        Column(Modifier.padding(16.dp)) {
            Row {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { vm.toggleFavorite(favorites > 0) }) {
                    Icon(if (favorites > 0) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favourite")
                }
                IconButton(onClick = { scope.launch { quietly { ShareImage.share(context, c, m) } } }) {
                    Icon(Icons.Filled.Share, "Share")
                }
            }
            Text(title, style = MaterialTheme.typography.headlineMedium)
            val kind = if (c.type == MediaType.TV) "TV episode" else "Movie"
            Text(listOfNotNull(year?.toString(), kind).joinToString(" · "))
            if (c.season != null) Text(
                "Season ${c.season}, episode ${c.episode ?: "?"}" + (m?.episodeTitle?.let { " · $it" } ?: ""),
            )
            val confidence = when (c.confidence) {
                Confidence.STRONG -> "Strong match"
                Confidence.POSSIBLE -> "Possible match"
                Confidence.WEAK -> "Weak match. Check the alternatives or record more dialogue."
            }
            AssistChip(onClick = {}, label = { Text(confidence) })
            if (r.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (m == null) Text("Details are unavailable right now.", style = MaterialTheme.typography.bodySmall)

            if (m != null) {
                if (m.genres.isNotEmpty()) Text(m.genres.joinToString(" · "))
                m.rating?.let { Text("TMDB rating %.1f / 10".format(it)) }
                m.director?.let { Text((if (c.type == MediaType.TV) "Created or directed by " else "Directed by ") + it) }
                if (m.overview.isNotBlank()) Glass(Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(m.overview) }
                m.trailerUrl?.let { url ->
                    Button(onClick = { uri.openUri(url) }, Modifier.padding(top = 8.dp)) { Text("Watch official trailer") }
                }
                if (m.cast.isNotEmpty()) {
                    SectionTitle("Cast")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(m.cast) { p ->
                            Glass(Modifier.width(120.dp)) {
                                AsyncImage(image(p.photo, 185), p.name, Modifier.fillMaxWidth().height(120.dp), contentScale = ContentScale.Crop)
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(p.role, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            if (r.transcript.isNotEmpty()) TextButton(onClick = {
                vm.editTranscript(r.transcript)
                activity.routeRequests.value = "listen"
            }) { Text("View transcript and search again") }

            val alternatives = r.candidates.filter { it.key != c.key }
            if (alternatives.isNotEmpty()) {
                SectionTitle("Other possible matches")
                alternatives.forEach { a ->
                    Glass(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { vm.select(a) }) {
                        Text(a.title + (a.season?.let { " · S${it}E${a.episode ?: "?"}" } ?: ""))
                    }
                }
            }

            streaming?.let { s ->
                SectionTitle("Where to watch (${vm.country})")
                if (s.services.isEmpty()) Text("No services are listed for this country.")
                else {
                    Text(s.services.joinToString(" · "))
                    s.link?.let { link -> TextButton(onClick = { uri.openUri(link) }) { Text("View options") } }
                    Text("Availability data from JustWatch via TMDB.", style = MaterialTheme.typography.labelSmall)
                }
            }

            val buttons = ConfigParser.affiliatesFor(config.affiliates, vm.country, c.type, LocalDate.now().toString())
            buttons.forEach { a ->
                val open = { uri.openUri(Urls.fill(a.urlTemplate, title, c.imdbId, year)) }
                val content: @Composable RowScope.() -> Unit = {
                    a.logoUrl?.let { AsyncImage(it, null, Modifier.padding(end = 8.dp).size(20.dp)) }
                    Text(a.name)
                }
                if (a.filled) Button(onClick = open, Modifier.fillMaxWidth(), content = content)
                else OutlinedButton(onClick = open, Modifier.fillMaxWidth(), content = content)
                if (a.affiliate) Text(
                    a.disclosure.ifBlank { "Affiliate link: we may earn a commission." },
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            // Recommendations are deliberately separate from identification candidates.
            if (!m?.related.isNullOrEmpty()) {
                SectionTitle("You might also like (not matches)")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(m!!.related) { rel ->
                        val page = "https://www.themoviedb.org/${if (rel.type == MediaType.TV) "tv" else "movie"}/${rel.tmdbId}"
                        Glass(Modifier.width(140.dp), onClick = { uri.openUri(page) }) {
                            AsyncImage(image(rel.poster, 342), rel.title, Modifier.fillMaxWidth().height(160.dp), contentScale = ContentScale.Crop)
                            Text(rel.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (m != null) Text(
                "This product uses the TMDB API but is not endorsed or certified by TMDB.",
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 20.dp),
            )
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}
