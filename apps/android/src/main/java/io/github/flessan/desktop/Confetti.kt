package io.github.flessan.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.random.Random

private const val CELEBRATION_MILLIS = 2400
private const val PARTICLE_COUNT = 110
/** Gravity in screen heights per second squared. */
private const val GRAVITY = 1.6f
/** The fraction of the burst after which particles start to fade out. */
private const val FADE_START = 0.6f

private val CONFETTI_COLORS = listOf(
    Color(0xFFF44336),
    Color(0xFFFFC107),
    Color(0xFF4CAF50),
    Color(0xFF2196F3),
    Color(0xFFE91E63),
    Color(0xFF9C27B0),
    Color(0xFF00BCD4),
)

/** One piece of confetti. Positions are fractions of the screen; sizes are fractions of its shorter side. */
private class Particle(
    val originX: Float,
    val originY: Float,
    val velocityX: Float,
    val velocityY: Float,
    val color: Color,
    val width: Float,
    val height: Float,
    val startAngle: Float,
    val spin: Float,
)

private fun Random.between(from: Float, until: Float): Float = from + nextFloat() * (until - from)

/** A burst from both bottom corners, generated from [seed] so each commit or push looks the same for its run. */
private fun burst(seed: Int): List<Particle> {
    val random = Random(seed)
    return List(PARTICLE_COUNT) { index ->
        val fromLeft = index % 2 == 0
        val direction = if (fromLeft) 1f else -1f
        Particle(
            originX = if (fromLeft) 0f else 1f,
            originY = 1f,
            velocityX = direction * random.between(0.35f, 0.8f),
            velocityY = -random.between(0.9f, 1.5f),
            color = CONFETTI_COLORS[random.nextInt(CONFETTI_COLORS.size)],
            width = random.between(0.012f, 0.022f),
            height = random.between(0.006f, 0.012f),
            startAngle = random.between(0f, 360f),
            spin = random.between(-540f, 540f),
        )
    }
}

/**
 * A short confetti burst that plays when [trigger] increases, for example after a successful commit or push.
 *
 * It draws on top of the screen but has no pointer input, so taps and scrolling pass straight through.
 * Nothing is composed while it is idle. When [enabled] is false the counter still advances, but no burst plays.
 */
@Composable
fun CelebrationOverlay(trigger: Int, enabled: Boolean, modifier: Modifier = Modifier) {
    // The last trigger that was handled. It is saved, so a rotation does not replay a burst.
    var seen by rememberSaveable { mutableStateOf(trigger) }
    var active by remember { mutableStateOf(false) }
    val progress = remember { Animatable(1f) }
    val particles = remember(trigger) { if (trigger > 0) burst(trigger) else emptyList() }

    LaunchedEffect(trigger) {
        if (trigger == seen) return@LaunchedEffect
        seen = trigger
        if (!enabled || trigger <= 0) return@LaunchedEffect
        active = true
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = CELEBRATION_MILLIS, easing = LinearEasing))
        active = false
    }

    if (active) {
        Canvas(modifier = modifier.fillMaxSize()) {
            val elapsed = progress.value * CELEBRATION_MILLIS / 1000f
            val unit = size.minDimension
            particles.forEach { particle ->
                val x = (particle.originX + particle.velocityX * elapsed) * size.width
                val y = (particle.originY + particle.velocityY * elapsed + 0.5f * GRAVITY * elapsed * elapsed) * size.height
                val fraction = progress.value
                val alpha = if (fraction < FADE_START) 1f else ((1f - fraction) / (1f - FADE_START)).coerceIn(0f, 1f)
                if (alpha <= 0f || y > size.height + unit) return@forEach
                val width = particle.width * unit
                val height = particle.height * unit
                rotate(degrees = particle.startAngle + particle.spin * elapsed, pivot = Offset(x, y)) {
                    drawRect(
                        color = particle.color.copy(alpha = alpha),
                        topLeft = Offset(x - width / 2f, y - height / 2f),
                        size = Size(width, height),
                    )
                }
            }
        }
    }
}
