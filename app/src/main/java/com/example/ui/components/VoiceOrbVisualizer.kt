package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.model.VoiceEnginePhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun VoiceOrbVisualizer(
    phase: VoiceEnginePhase,
    rmsNormalized: Float,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh

    val infiniteTransition = rememberInfiniteTransition(label = "voice_orb")
    val breath by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave"
    )

    val smoothRms by animateFloatAsState(
        targetValue = if (phase == VoiceEnginePhase.LISTENING || phase == VoiceEnginePhase.RECORDING) {
            rmsNormalized.coerceIn(0.05f, 1f)
        } else {
            0f
        },
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 450f),
        label = "smooth_rms"
    )

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = min(size.width, size.height)
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = minDim * 0.25f

            val dynamicExpand = when (phase) {
                VoiceEnginePhase.IDLE -> baseRadius * (0.04f * breath)
                VoiceEnginePhase.LISTENING -> baseRadius * (0.14f + smoothRms * 0.34f)
                VoiceEnginePhase.RECORDING -> baseRadius * (0.16f + smoothRms * 0.36f)
                VoiceEnginePhase.THINKING -> baseRadius * (0.08f * breath)
                VoiceEnginePhase.SPEAKING -> baseRadius * (0.12f + 0.14f * sin(wavePhase))
            }

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        when (phase) {
                            VoiceEnginePhase.LISTENING -> primary.copy(alpha = 0.36f)
                            VoiceEnginePhase.RECORDING -> tertiary.copy(alpha = 0.42f)
                            VoiceEnginePhase.SPEAKING -> secondary.copy(alpha = 0.36f)
                            VoiceEnginePhase.THINKING -> tertiary.copy(alpha = 0.32f)
                            VoiceEnginePhase.IDLE -> primary.copy(alpha = 0.16f)
                        },
                        surfaceHigh.copy(alpha = 0f)
                    ),
                    center = center,
                    radius = baseRadius * 2.0f + dynamicExpand
                ),
                radius = baseRadius * 2.0f + dynamicExpand,
                center = center
            )

            // Concentric acoustic wave rings
            val ringCount = 3
            for (i in 1..ringCount) {
                val ringFactor = 1f + i * 0.28f
                val waveOffset = when (phase) {
                    VoiceEnginePhase.LISTENING,
                    VoiceEnginePhase.RECORDING -> smoothRms * (14f * i)
                    VoiceEnginePhase.SPEAKING -> (sin(wavePhase + i * 1.1f) * 10f * i)
                    else -> breath * 6f * i
                }
                val ringRadius = baseRadius * ringFactor + waveOffset
                val ringColor = when {
                    phase == VoiceEnginePhase.SPEAKING && i % 2 == 0 -> secondary
                    phase == VoiceEnginePhase.RECORDING || phase == VoiceEnginePhase.THINKING -> tertiary
                    i == 2 -> secondary
                    else -> primary
                }
                drawCircle(
                    color = ringColor.copy(alpha = (0.42f / i).coerceAtLeast(0.1f)),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = (3.5f - i * 0.6f).coerceAtLeast(1.2f) * density)
                )
            }

            // Orbital thinking arcs
            if (phase == VoiceEnginePhase.THINKING || phase == VoiceEnginePhase.SPEAKING) {
                val arcRadius = baseRadius * 1.38f
                val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                drawArc(
                    color = if (phase == VoiceEnginePhase.THINKING) tertiary else secondary,
                    startAngle = rotation,
                    sweepAngle = 95f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 4.5f * density, cap = StrokeCap.Round)
                )
                drawArc(
                    color = primary,
                    startAngle = rotation + 180f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 3.5f * density, cap = StrokeCap.Round)
                )
            }

            // Harmonic acoustic spokes when listening, recording, or speaking
            if (phase == VoiceEnginePhase.LISTENING ||
                phase == VoiceEnginePhase.RECORDING ||
                phase == VoiceEnginePhase.SPEAKING
            ) {
                val barCount = 24
                val innerR = baseRadius * 1.06f
                for (i in 0 until barCount) {
                    val angle = (2 * PI * i / barCount).toFloat()
                    val energy = if (phase == VoiceEnginePhase.LISTENING || phase == VoiceEnginePhase.RECORDING) {
                        0.25f + smoothRms * (0.5f + 0.5f * sin(wavePhase * 2f + i * 0.9f))
                    } else {
                        0.3f + 0.45f * kotlin.math.abs(sin(wavePhase + i * 0.55f))
                    }
                    val barLen = baseRadius * 0.36f * energy
                    val start = Offset(
                        center.x + cos(angle) * innerR,
                        center.y + sin(angle) * innerR
                    )
                    val end = Offset(
                        center.x + cos(angle) * (innerR + barLen),
                        center.y + sin(angle) * (innerR + barLen)
                    )
                    drawLine(
                        color = if (i % 2 == 0) primary else tertiary,
                        start = start,
                        end = end,
                        strokeWidth = 3f * density,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Core glowing sphere
            val coreRadius = baseRadius + dynamicExpand * 0.35f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        tertiary.copy(alpha = 0.95f),
                        primary,
                        secondary.copy(alpha = 0.85f)
                    ),
                    center = Offset(center.x - coreRadius * 0.22f, center.y - coreRadius * 0.22f),
                    radius = coreRadius * 1.35f
                ),
                radius = coreRadius,
                center = center
            )
        }
    }
}
