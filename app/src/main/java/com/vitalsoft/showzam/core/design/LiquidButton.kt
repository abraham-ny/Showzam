package com.vitalsoft.showzam.core.design

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val TURN = (2 * PI).toFloat()

/** A closed, wobbling outline. Whole-number frequencies keep the animation loop seamless. */
private fun blob(path: Path, center: Offset, radius: Float, wobble: Float, phase: Float): Path {
    path.reset()
    val points = 72
    for (i in 0..points) {
        val a = i * TURN / points
        val r = radius * (1f + wobble * sin(3 * a + phase) + wobble * 0.6f * sin(5 * a - 2 * phase))
        val x = center.x + r * cos(a)
        val y = center.y + r * sin(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/**
 * The main Listen control: liquid shape, travelling ripples, a splash and haptic tick on tap,
 * a springy press, and movement that follows the microphone level.
 */
@Composable
fun LiquidButton(
    size: Dp,
    active: Boolean,
    level: Float,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val look = LocalLook.current
    val animated = look.motion > 0f
    // Read only while drawing, so each frame redraws without recomposing.
    val phase: State<Float>
    val wave: State<Float>
    if (animated) {
        val transition = rememberInfiniteTransition(label = "liquid")
        val speed = look.motion.coerceAtLeast(0.25f)
        phase = transition.animateFloat(
            0f, TURN, infiniteRepeatable(tween(((if (active) 2400 else 6000) / speed).toInt(), easing = LinearEasing)), "phase",
        )
        wave = transition.animateFloat(
            0f, 1f, infiniteRepeatable(tween(((if (active) 1800 else 3600) / speed).toInt(), easing = LinearEasing)), "wave",
        )
    } else {
        phase = remember { mutableFloatStateOf(0f) }
        wave = remember { mutableFloatStateOf(0.35f) }
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed) 0.9f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "press",
    )
    val loud = animateFloatAsState(if (active) level else 0f, spring(stiffness = Spring.StiffnessLow), label = "level")
    val splash = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val path = remember { Path() }

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val full = this.size.minDimension / 2
            val core = full * (0.6f + loud.value * 0.08f) * scale.value
            val wobble = 0.025f + loud.value * 0.07f

            for (i in 0..3) {
                val p = (wave.value + i / 4f) % 1f
                drawPath(
                    blob(path, center, core + (full * 0.94f - core) * p, wobble * (1f - p), phase.value + i),
                    look.second.copy(alpha = (1f - p) * if (active) 0.65f else 0.3f),
                    style = Stroke((1f + 3f * (1f - p)).dp.toPx()),
                )
            }
            val s = splash.value
            if (s < 1f) drawCircle(look.accent.copy(alpha = (1f - s) * 0.45f), core + (full - core) * s)

            drawCircle(
                Brush.radialGradient(listOf(look.accent.copy(alpha = 0.55f), Color.Transparent), center, full * 0.95f),
                full * 0.95f,
            )
            drawPath(
                blob(path, center, core * 1.07f, wobble * 1.6f, -phase.value),
                look.second.copy(alpha = 0.35f),
            )
            drawPath(blob(path, center, core, wobble, phase.value), Brush.linearGradient(listOf(look.accent, look.second)))
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.5f), Color.Transparent),
                    center + Offset(-core * 0.35f, -core * 0.45f), core * 0.8f,
                ),
                core * 0.9f,
            )
            bars(core, loud.value, if (active) phase.value else 0f)
        }
        Box(
            Modifier.fillMaxSize(0.66f).clip(CircleShape)
                .clickable(interaction, indication = null, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (animated) scope.launch {
                        splash.snapTo(0f)
                        splash.animateTo(1f, tween(600))
                    }
                    onClick()
                }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                label, color = Color.White, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = size * 0.12f),
            )
        }
    }
}

/** Waveform mark drawn above the label. */
private fun DrawScope.bars(core: Float, level: Float, phase: Float) {
    val heights = floatArrayOf(0.16f, 0.32f, 0.52f, 0.32f, 0.16f)
    val gap = core * 0.14f
    val middle = center.y - core * 0.1f
    heights.forEachIndexed { i, h ->
        val half = core * h * 0.5f * (1f + level * (0.6f + 0.4f * sin(phase * 3 + i)))
        val x = center.x + (i - 2) * gap
        drawLine(Color.White, Offset(x, middle - half), Offset(x, middle + half), core * 0.065f, StrokeCap.Round)
    }
}
