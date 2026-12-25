package com.vitalsoft.showzam.core.design

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vitalsoft.showzam.core.preferences.Settings

val palettes: Map<String, Pair<Color, Color>> = linkedMapOf(
    "Ocean" to (Color(0xFF1E88C8) to Color(0xFF26C6B8)),
    "Amethyst" to (Color(0xFF8B5CF6) to Color(0xFFD96BD0)),
    "Forest" to (Color(0xFF2E9E6B) to Color(0xFF9CC45A)),
    "Midnight" to (Color(0xFF4C63D2) to Color(0xFF7B4FA8)),
    "Amber" to (Color(0xFFE0901F) to Color(0xFFE5603B)),
    "Pearl" to (Color(0xFF7C8CA8) to Color(0xFFC3A6C9)),
)

data class Look(val accent: Color, val second: Color, val dark: Boolean, val settings: Settings) {
    val motion: Float get() = if (settings.performance) 0f else settings.animation
}

val LocalLook = staticCompositionLocalOf { Look(Color(0xFF1E88C8), Color(0xFF26C6B8), true, Settings()) }

@Composable
fun ShowzamTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val pair = palettes[settings.palette] ?: palettes.getValue("Ocean")
    val accent = if (settings.accent != 0L) Color(settings.accent) else pair.first
    val scheme = if (dark) {
        darkColorScheme(
            primary = accent, onPrimary = Color.White, secondary = pair.second,
            background = Color(0xFF080B14), surface = Color(0xFF111625), onBackground = Color(0xFFF2F4FA),
            onSurface = Color(0xFFF2F4FA), onSurfaceVariant = Color(0xFFBAC2D4),
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = Color.White, secondary = pair.second,
            background = Color(0xFFF2F4FA), surface = Color.White, onBackground = Color(0xFF131726),
            onSurface = Color(0xFF131726), onSurfaceVariant = Color(0xFF4A5268),
        )
    }
    CompositionLocalProvider(LocalLook provides Look(accent, pair.second, dark, settings)) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Layered background. Blur is applied once, to the backdrop image only, and only on Android 12+. */
@Composable
fun Backdrop(content: @Composable BoxScope.() -> Unit) {
    val look = LocalLook.current
    val s = look.settings
    val base = if (s.solidColor != 0L) Color(s.solidColor) else MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(base)) {
        if (s.backgroundImage.isNotEmpty()) {
            var image: Modifier = Modifier.fillMaxSize()
            if (!s.performance && s.blur > 0f && Build.VERSION.SDK_INT >= 31) image = image.blur((s.blur * 30).dp)
            AsyncImage(s.backgroundImage, null, image, contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(base.copy(alpha = 0.55f)))
        } else if (s.solidColor == 0L) {
            Canvas(Modifier.fillMaxSize()) {
                fun glow(color: Color, center: Offset, radius: Float) = drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), center, radius), radius, center,
                )
                glow(look.accent, Offset(size.width * 0.1f, size.height * 0.1f), size.width * 0.9f)
                glow(look.second, Offset(size.width, size.height * 0.75f), size.width)
            }
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { content() }
    }
}

/** Translucent panel with a bright top edge. No per-card blur, so it stays cheap. */
@Composable
fun Glass(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val look = LocalLook.current
    val opacity = if (look.settings.performance) 0.95f else look.settings.glass.coerceIn(0.15f, 0.95f)
    val shape = RoundedCornerShape(radius)
    val surface = MaterialTheme.colorScheme.surface
    val edge = if (look.dark) Color.White else Color.Black
    var m = modifier.clip(shape)
        .background(Brush.verticalGradient(listOf(surface.copy(alpha = opacity), surface.copy(alpha = opacity * 0.75f))))
        .border(1.dp, Brush.verticalGradient(listOf(edge.copy(alpha = 0.22f), edge.copy(alpha = 0.04f))), shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(m.padding(16.dp), content = content)
    }
}

@Composable
fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
