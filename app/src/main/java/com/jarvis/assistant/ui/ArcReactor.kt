package com.jarvis.assistant.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.core.AssistantBus
import com.jarvis.assistant.ui.theme.JarvisAmber
import com.jarvis.assistant.ui.theme.JarvisBlue
import com.jarvis.assistant.ui.theme.JarvisCyan
import com.jarvis.assistant.ui.theme.JarvisGreen
import com.jarvis.assistant.ui.theme.JarvisMuted
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArcReactor(
    state: AssistantBus.State,
    level: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "reactor")
    val outerRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)),
        label = "outer"
    )
    val innerRotation by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing)),
        label = "inner"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            tween(1900, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val smoothLevel by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(110),
        label = "level"
    )

    val accent = when (state) {
        AssistantBus.State.AWAKE -> JarvisGreen
        AssistantBus.State.THINKING -> JarvisAmber
        AssistantBus.State.SPEAKING -> Color(0xFF9FE6FF)
        AssistantBus.State.LISTENING -> JarvisCyan
        AssistantBus.State.OFF -> JarvisMuted
    }
    val active = state != AssistantBus.State.OFF

    Canvas(modifier = modifier.size(248.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        val intensity = if (active) 1f else 0.45f

        // Outer halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.22f * intensity),
                    accent.copy(alpha = 0.07f * intensity),
                    Color.Transparent
                ),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )

        // Outer tick ring
        rotate(outerRotation, center) {
            drawCircle(
                color = accent.copy(alpha = 0.45f * intensity),
                radius = radius * 0.92f,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
            for (i in 0 until 72) {
                val angle = Math.toRadians(i * 5.0)
                val long = i % 6 == 0
                val inner = if (long) radius * 0.86f else radius * 0.895f
                val outer = radius * 0.925f
                drawLine(
                    color = accent.copy(alpha = (if (long) 0.72f else 0.28f) * intensity),
                    start = Offset(
                        center.x + cos(angle).toFloat() * inner,
                        center.y + sin(angle).toFloat() * inner
                    ),
                    end = Offset(
                        center.x + cos(angle).toFloat() * outer,
                        center.y + sin(angle).toFloat() * outer
                    ),
                    strokeWidth = if (long) 1.6.dp.toPx() else 1.dp.toPx()
                )
            }
        }

        // Inner segmented ring
        rotate(innerRotation, center) {
            val ringRadius = radius * 0.70f
            val topLeft = Offset(center.x - ringRadius, center.y - ringRadius)
            val ringSize = Size(ringRadius * 2f, ringRadius * 2f)
            for (i in 0 until 3) {
                drawArc(
                    color = accent.copy(alpha = 0.82f * intensity),
                    startAngle = i * 120f + 8f,
                    sweepAngle = 72f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = ringSize,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        // Reactor triangle
        val tri = Path().apply {
            moveTo(center.x, center.y - radius * 0.46f)
            lineTo(center.x + radius * 0.34f, center.y + radius * 0.26f)
            lineTo(center.x - radius * 0.34f, center.y + radius * 0.26f)
            close()
        }
        drawPath(
            path = tri,
            color = accent.copy(alpha = 0.10f * intensity)
        )
        drawPath(
            path = tri,
            color = accent.copy(alpha = 0.85f * intensity),
            style = Stroke(width = 2.dp.toPx())
        )

        // Glowing core
        val core = radius * (0.16f * pulse + smoothLevel * 0.06f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f * intensity),
                    accent.copy(alpha = 0.85f * intensity),
                    accent.copy(alpha = 0.25f * intensity),
                    Color.Transparent
                ),
                center = center,
                radius = core * 3.2f
            ),
            radius = core * 3.2f,
            center = center
        )
        drawCircle(color = Color.White.copy(alpha = intensity), radius = core * 0.62f, center = center)
        drawCircle(
            color = accent.copy(alpha = 0.55f * intensity),
            radius = core * 1.55f,
            center = center,
            style = Stroke(width = 1.dp.toPx())
        )

        // Mic level ring
        if (state == AssistantBus.State.LISTENING || state == AssistantBus.State.AWAKE) {
            val levelRadius = radius * (0.79f + smoothLevel * 0.10f)
            drawCircle(
                color = accent.copy(alpha = 0.18f + smoothLevel * 0.45f),
                radius = levelRadius,
                center = center,
                style = Stroke(width = (1f + smoothLevel * 2.5f).dp.toPx())
            )
        }

        // Pulsing inner dot
        drawCircle(
            color = JarvisBlue.copy(alpha = 0.35f * intensity),
            radius = radius * 0.56f,
            center = center,
            style = Stroke(width = 0.8.dp.toPx())
        )
    }
}
