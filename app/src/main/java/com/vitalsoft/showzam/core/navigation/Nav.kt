package com.vitalsoft.showzam.core.navigation

import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import com.vitalsoft.showzam.MainActivity
import com.vitalsoft.showzam.container
import com.vitalsoft.showzam.core.UpdateDecision
import com.vitalsoft.showzam.core.design.*
import com.vitalsoft.showzam.feature.history.HistoryScreen
import com.vitalsoft.showzam.feature.home.HomeScreen
import com.vitalsoft.showzam.feature.listening.ListeningScreen
import com.vitalsoft.showzam.feature.listening.Stage
import com.vitalsoft.showzam.feature.results.ResultScreen
import com.vitalsoft.showzam.feature.results.openDiscovery
import com.vitalsoft.showzam.feature.settings.SettingsScreen
import com.vitalsoft.showzam.feature.yarn.YarnScreen
import com.vitalsoft.showzam.feature.onboarding.OnboardingScreen
import com.vitalsoft.showzam.feature.updates.ForcedUpdateScreen

@Composable
fun AppNavigation(activity: MainActivity) {
    val app = activity.container
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val update by app.updates.flow.collectAsStateWithLifecycle()

    ShowzamTheme(settings) {
        Backdrop {
            val release = update.release
            if (update.decision == UpdateDecision.REQUIRED && release != null) {
                ForcedUpdateScreen(release, app.updates.releasesPage)
                return@Backdrop
            }
            if (!settings.onboarded) {
                OnboardingScreen { app.settings.update { it.copy(onboarded = true) } }
                return@Backdrop
            }
            val nav = rememberNavController()
            val session by app.session.state.collectAsStateWithLifecycle()
            val request by activity.routeRequests.collectAsStateWithLifecycle()
            val current = nav.currentBackStackEntryAsState().value?.destination?.route

            fun go(route: String) = nav.navigate(route) {
                popUpTo("home")
                launchSingleTop = true
            }

            // The graph is ready once there is a current destination.
            val ready = current != null
            LaunchedEffect(request, ready) {
                if (!ready) return@LaunchedEffect
                when (request) {
                    null -> return@LaunchedEffect
                    "latest" -> app.db.history().latest()?.let {
                        openDiscovery(app, it)
                        go("result")
                    }
                    else -> go(request!!)
                }
                activity.routeRequests.value = null
            }
            // Show the result (and possibly an interstitial) only after identification has finished.
            LaunchedEffect(session.stage, ready) {
                if (!ready) return@LaunchedEffect
                when (session.stage) {
                    Stage.FOUND -> app.ads.showBeforeResult(activity) {
                        app.session.acknowledge()
                        go("result")
                    }
                    Stage.REVIEW -> go("listen")
                    Stage.LISTENING, Stage.TRANSCRIBING, Stage.SEARCHING -> go("home")
                    Stage.IDLE -> {}
                }
            }
            val busy = session.stage in setOf(Stage.LISTENING, Stage.TRANSCRIBING, Stage.SEARCHING)

            val result by app.session.result.collectAsStateWithLifecycle()
            Scaffold(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                bottomBar = {
                    if (!busy && current in listOf("home", "history", "settings")) Column {
                        val found = result
                        if (found != null && current != "home") Glass(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp), onClick = { go("result") },
                        ) {
                            Text(found.metadata?.title ?: found.selected.title, maxLines = 1)
                            Text("Last result · tap to open", style = MaterialTheme.typography.labelSmall)
                        }
                        Glass(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), radius = 40.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                listOf(
                                    Triple("home", "Listen", Icons.Filled.Home),
                                    Triple("history", "History", Icons.Filled.List),
                                    Triple("settings", "Settings", Icons.Filled.Settings),
                                ).forEach { (route, label, icon) ->
                                    TextButton(onClick = { go(route) }) {
                                        val color = if (current == route) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                        Icon(icon, null, tint = color)
                                        Spacer(Modifier.width(6.dp))
                                        Text(label, color = color)
                                    }
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                val duration = if (settings.performance) 0 else (250 * settings.animation).toInt()
                NavHost(
                    nav, "home", Modifier.padding(padding).fillMaxSize(),
                    enterTransition = { fadeIn(tween(duration)) },
                    exitTransition = { fadeOut(tween(duration)) },
                ) {
                    composable("home") { HomeScreen(activity, onResult = { go("result") }, onType = { go("listen") }) }
                    composable("listen") {
                        ListeningScreen(activity, onYarn = { nav.navigate("yarn/" + Uri.encode(it)) }, onClose = { go("home") })
                    }
                    composable("yarn/{line}") { entry ->
                        YarnScreen(entry.arguments?.getString("line").orEmpty()) { nav.popBackStack() }
                    }
                    composable("result") { ResultScreen(activity) { nav.popBackStack() } }
                    composable("history") { HistoryScreen { go("result") } }
                    composable("settings") { SettingsScreen(activity) }
                }
            }
        }
    }
}
