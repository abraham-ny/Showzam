package com.vitalsoft.showzam.feature.results

import android.net.ConnectivityManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage

/**
 * Plays only clips the developer lists in the Clips sheet and is licensed to use.
 * Muted by default; on metered networks nothing loads until the user asks.
 */
@Composable
fun ClipPlayer(url: String, poster: String?, autoplay: Boolean) {
    val context = LocalContext.current
    val metered = remember { context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }
    var wanted by remember(url) { mutableStateOf(autoplay && !metered) }
    var failed by remember(url) { mutableStateOf(false) }
    var muted by remember(url) { mutableStateOf(true) }
    var expanded by remember(url) { mutableStateOf(false) }
    val height = if (expanded) 420.dp else 260.dp

    if (!wanted || failed) {
        Column {
            AsyncImage(poster, null, Modifier.fillMaxWidth().height(height), contentScale = ContentScale.Crop)
            if (!failed) TextButton(onClick = { wanted = true }) { Text("Play clip") }
        }
        return
    }
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url))
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failed = true }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    Column {
        AndroidView(
            factory = { PlayerView(it).apply { this.player = player } },
            modifier = Modifier.fillMaxWidth().height(height),
        )
        Row {
            TextButton(onClick = { muted = !muted; player.volume = if (muted) 0f else 1f }) {
                Text(if (muted) "Unmute" else "Mute")
            }
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Collapse" else "Expand") }
        }
    }
}
