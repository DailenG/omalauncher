package dev.omalauncher.overlay

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

data class Gaze(
    val x: Float,
    val y: Float,
)

data class EyeStyle(
    val centerX: Float,
    val centerY: Float,
    val spacing: Float,
    val size: Float,
)

data class EyeFrame(
    val gaze: Gaze,
    val openness: Float,
    val bounce: Float,
)

object ChatHeadEyes {
    const val BLINK_MS = 160L
    const val ALERT_MS = 1400L
    const val EASE_PER_SECOND = 9f

    val DEFAULT_STYLE = EyeStyle(centerX = 0.5f, centerY = 0.36f, spacing = 0.24f, size = 0.11f)

    fun clampGaze(
        x: Float,
        y: Float,
    ): Gaze {
        val length = hypot(x, y)
        if (length <= 1f || length.isNaN()) return Gaze(if (x.isNaN()) 0f else x, if (y.isNaN()) 0f else y)
        return Gaze(x / length, y / length)
    }

    fun gazeToward(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        reach: Float,
    ): Gaze {
        val dx = toX - fromX
        val dy = toY - fromY
        val distance = hypot(dx, dy)
        if (distance < 1f || reach <= 0f) return Gaze(0f, 0f)
        val strength = (distance / reach).coerceIn(0f, 1f)
        return Gaze(dx / distance * strength, dy / distance * strength)
    }

    fun dragGaze(
        bubbleCenterX: Float,
        bubbleCenterY: Float,
        dragDx: Float,
        dragDy: Float,
        screenWidth: Float,
        screenHeight: Float,
    ): Gaze {
        val center = gazeToward(bubbleCenterX, bubbleCenterY, screenWidth / 2f, screenHeight / 2f, minOf(screenWidth, screenHeight) * 0.5f)
        val motion = clampGaze(dragDx / (screenWidth * 0.08f).coerceAtLeast(1f), dragDy / (screenHeight * 0.08f).coerceAtLeast(1f))
        return clampGaze(center.x * 0.7f + motion.x * 0.5f, center.y * 0.7f + motion.y * 0.5f)
    }

    fun idleGaze(random: Random): Gaze {
        if (random.nextFloat() < 0.25f) return Gaze(0f, 0f)
        val angle = random.nextFloat() * 2f * PI.toFloat()
        val radius = 0.35f + random.nextFloat() * 0.6f
        return clampGaze(kotlin.math.cos(angle) * radius, kotlin.math.sin(angle) * radius * 0.7f)
    }

    fun nextGlanceDelayMs(random: Random): Long = 1400L + (random.nextFloat() * 3200f).toLong()

    fun nextBlinkDelayMs(random: Random): Long = 2200L + (random.nextFloat() * 4200f).toLong()

    fun blinkOpenness(
        sinceBlinkMs: Long,
        blinkMs: Long = BLINK_MS,
    ): Float {
        if (sinceBlinkMs < 0L || sinceBlinkMs >= blinkMs) return 1f
        val t = sinceBlinkMs.toFloat() / blinkMs
        return (abs(t * 2f - 1f)).coerceIn(0.06f, 1f)
    }

    fun alertBounce(
        sinceAlertMs: Long,
        alertMs: Long = ALERT_MS,
    ): Float {
        if (sinceAlertMs < 0L || sinceAlertMs >= alertMs) return 0f
        val t = sinceAlertMs.toFloat() / alertMs
        return sin(t * PI.toFloat() * 3f) * (1f - t)
    }

    fun ease(
        current: Float,
        target: Float,
        dtSeconds: Float,
    ): Float {
        val k = (dtSeconds * EASE_PER_SECOND).coerceIn(0f, 1f)
        return current + (target - current) * k
    }

    fun style(
        centerX: Float,
        centerY: Float,
        spacing: Float,
        size: Float,
    ): EyeStyle =
        EyeStyle(
            centerX = centerX.coerceIn(0.1f, 0.9f),
            centerY = centerY.coerceIn(0.1f, 0.9f),
            spacing = spacing.coerceIn(0.05f, 0.6f),
            size = size.coerceIn(0.03f, 0.3f),
        )
}

object ChatHeadVisibility {
    fun hidden(
        immersiveAutoHide: Boolean,
        statusBarVisible: Boolean,
        foregroundPackage: String?,
        hiddenApps: Set<String>,
    ): Boolean {
        if (immersiveAutoHide && !statusBarVisible) return true
        val pkg = foregroundPackage?.trim().orEmpty()
        return pkg.isNotEmpty() && hiddenApps.any { it.equals(pkg, ignoreCase = true) }
    }

    fun parseApps(text: String?): Set<String> =
        text
            .orEmpty()
            .split(',', '\n', ' ', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '.' || c == '_' } }
            .toCollection(LinkedHashSet())

    fun serializeApps(apps: Set<String>): String = apps.joinToString("\n")
}
