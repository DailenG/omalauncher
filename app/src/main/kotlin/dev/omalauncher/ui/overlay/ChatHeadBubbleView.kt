package dev.omalauncher.ui.overlay

import dev.omalauncher.R

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Matrix
import android.graphics.RectF
import android.os.SystemClock
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

import dev.omalauncher.overlay.ChatHeadEyeDetect
import dev.omalauncher.overlay.ChatHeadEyes
import dev.omalauncher.overlay.EyeDetection
import dev.omalauncher.overlay.EyeStyle
import dev.omalauncher.overlay.Gaze

class ChatHeadBubbleView(
    context: Context,
) : View(context) {
    private val density = resources.displayMetrics.density

    private var phase = 0f
    private var pulseProgress = 1f
    private var hasUnreadPulse = false
    var inDismissZone = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private var appIcon: Bitmap? = null
    private var eyeDetection: EyeDetection? = null
    private var erasedIcon: Bitmap? = null
    private var eyeSprites: List<Bitmap> = emptyList()
    private var manualEyes = false
    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var eyesEnabled = true
    private var eyeStyle: EyeStyle = ChatHeadEyes.DEFAULT_STYLE
    private var animating = true
    private var dragging = false
    private var dragTarget = Gaze(0f, 0f)
    private var idleTarget = Gaze(0f, 0f)
    private var gaze = Gaze(0f, 0f)
    private var nextGlanceAt = 0L
    private var nextBlinkAt = 0L
    private var blinkStartedAt = -1L
    private var alertStartedAt = -1L
    private var lastFrameAt = 0L
    private val random = Random(SystemClock.uptimeMillis())
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val iconMatrix = Matrix()

    private val eyeTicker =
        object : Runnable {
            override fun run() {
                if (!animating || !eyesEnabled || !isAttachedToWindow) return
                stepEyes(SystemClock.uptimeMillis())
                invalidate()
                postOnAnimation(this)
            }
        }

    fun setAppIcon(
        icon: Bitmap?,
        detection: EyeDetection? = null,
    ) {
        appIcon = icon
        eyeDetection = detection?.takeIf { it.eyes.size == 2 && icon != null }
        val d = eyeDetection
        if (d != null) {
            erasedIcon = Bitmap.createBitmap(d.erased, d.width, d.height, Bitmap.Config.ARGB_8888)
            eyeSprites = d.eyes.map { Bitmap.createBitmap(it.sprite, it.spriteWidth, it.spriteHeight, Bitmap.Config.ARGB_8888) }
        } else {
            erasedIcon = null
            eyeSprites = emptyList()
        }
        invalidate()
    }

    fun setEyes(
        enabled: Boolean,
        style: EyeStyle,
        manual: Boolean,
    ) {
        eyesEnabled = enabled
        eyeStyle = style
        manualEyes = manual
        restartEyes()
        invalidate()
    }

    fun setAnimating(value: Boolean) {
        if (animating == value) return
        animating = value
        if (value) {
            if (!loopAnimator.isStarted) loopAnimator.start()
            restartEyes()
        } else {
            loopAnimator.cancel()
            removeCallbacks(eyeTicker)
        }
    }

    fun setDragging(
        active: Boolean,
        target: Gaze = Gaze(0f, 0f),
    ) {
        dragging = active
        dragTarget = target
    }

    private fun restartEyes() {
        removeCallbacks(eyeTicker)
        if (animating && eyesEnabled && isAttachedToWindow) {
            lastFrameAt = SystemClock.uptimeMillis()
            postOnAnimation(eyeTicker)
        }
    }

    private fun stepEyes(now: Long) {
        val dt = ((now - lastFrameAt).coerceIn(0L, 100L)) / 1000f
        lastFrameAt = now
        if (nextGlanceAt == 0L) {
            nextGlanceAt = now + ChatHeadEyes.nextGlanceDelayMs(random)
            nextBlinkAt = now + ChatHeadEyes.nextBlinkDelayMs(random)
        }
        val alert = alertStartedAt >= 0L && now - alertStartedAt < ChatHeadEyes.ALERT_MS
        if (!dragging && !alert && now >= nextGlanceAt) {
            idleTarget = ChatHeadEyes.idleGaze(random)
            nextGlanceAt = now + ChatHeadEyes.nextGlanceDelayMs(random)
        }
        if (now >= nextBlinkAt && blinkStartedAt < 0L) {
            blinkStartedAt = now
            nextBlinkAt = now + ChatHeadEyes.BLINK_MS + ChatHeadEyes.nextBlinkDelayMs(random)
        }
        val target =
            when {
                alert -> Gaze(0f, 0f)
                dragging -> dragTarget
                else -> idleTarget
            }
        gaze = Gaze(ChatHeadEyes.ease(gaze.x, target.x, dt), ChatHeadEyes.ease(gaze.y, target.y, dt))
    }

    var expanded = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val bgPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xF20D1117.toInt()
        }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val rimPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.75f * density
            color = 0x8058A6FF.toInt()
        }

    private val orbitPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * density
            strokeCap = Paint.Cap.ROUND
            color = 0xFFE6EDF3.toInt()
        }

    private val slashPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.8f * density
            strokeCap = Paint.Cap.ROUND
            color = 0xFFFFFFFF.toInt()
        }

    private val sparkPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFF79C0FF.toInt()
        }

    private val pulseRingPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
        }

    private val badgePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFF3FB950.toInt()
        }

    private val badgeBorderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = 0xFF0D1117.toInt()
        }

    private val orbitRect = RectF()
    private val clipPath = Path()
    private val slashPath = Path()

    private val loopAnimator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
        }

    private var pulseAnimator: ValueAnimator? = null

    init {
        elevation = 8f * density
        contentDescription = context.getString(R.string.chathead_bubble_desc)
    }

    fun triggerPulse() {
        hasUnreadPulse = true
        alertStartedAt = SystemClock.uptimeMillis()
        pulseAnimator?.cancel()
        pulseProgress = 0f
        pulseAnimator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1400L
                repeatCount = 2
                addUpdateListener {
                    pulseProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        invalidate()
    }

    fun clearPulse() {
        if (!hasUnreadPulse && pulseAnimator == null) return
        hasUnreadPulse = false
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulseProgress = 1f
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animating && !loopAnimator.isStarted) loopAnimator.start()
        restartEyes()
    }

    override fun onDetachedFromWindow() {
        loopAnimator.cancel()
        removeCallbacks(eyeTicker)
        pulseAnimator?.cancel()
        pulseAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val maxR = minOf(w, h) / 2f
        val badgeR = maxR * 0.78f

        if (pulseProgress < 1f) {
            val rippleR = badgeR + (maxR - badgeR) * pulseProgress
            val alpha = ((1f - pulseProgress) * 210f).toInt().coerceIn(0, 255)
            pulseRingPaint.color = Color.argb(alpha, 88, 166, 255)
            canvas.drawCircle(cx, cy, rippleR, pulseRingPaint)
        }

        val breath = 0.5f + 0.5f * sin(phase * 2.0 * PI).toFloat()
        val scale =
            when {
                inDismissZone -> 0.88f
                pulseProgress < 1f -> 1f + 0.06f * sin(pulseProgress * PI).toFloat()
                else -> 1f
            }

        canvas.save()
        canvas.scale(scale, scale, cx, cy)

        bgPaint.color = if (inDismissZone) 0xF23A1217.toInt() else 0xF20D1117.toInt()
        canvas.drawCircle(cx, cy, badgeR, bgPaint)

        val glowAlpha = (38 + (breath * 36).toInt()).coerceIn(0, 255)
        val glowColor = if (inDismissZone) Color.argb(glowAlpha, 248, 81, 73) else Color.argb(glowAlpha, 88, 166, 255)
        glowPaint.shader =
            RadialGradient(
                cx,
                cy,
                badgeR * 0.9f,
                intArrayOf(glowColor, Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(cx, cy, badgeR * 0.9f, glowPaint)

        rimPaint.color =
            when {
                inDismissZone -> 0xD9F85149.toInt()
                expanded -> 0xE679C0FF.toInt()
                hasUnreadPulse -> 0xE63FB950.toInt()
                else -> Color.argb(110 + (breath * 60).toInt(), 121, 192, 255)
            }
        canvas.drawCircle(cx, cy, badgeR - rimPaint.strokeWidth / 2f, rimPaint)

        val icon = appIcon
        val detected = eyeDetection
        val erased = erasedIcon
        val animateDetected = eyesEnabled && detected != null && erased != null && !erased.isRecycled && !manualEyes
        if (icon != null && !icon.isRecycled) {
            drawAppIcon(canvas, if (animateDetected) erased!! else icon, cx, cy, badgeR)
        } else {
            drawEmblem(canvas, cx, cy, badgeR, breath)
        }

        if (animateDetected) {
            drawDetectedEyes(canvas, detected!!, cx, cy, badgeR)
        } else if (eyesEnabled && manualEyes) {
            drawEyes(canvas, cx, cy, badgeR, icon != null)
        }

        canvas.restore()

        if (hasUnreadPulse && !inDismissZone) {
            val dotR = 4.5f * density
            val dx = cx + badgeR * 0.66f
            val dy = cy - badgeR * 0.66f
            canvas.drawCircle(dx, dy, dotR, badgePaint)
            canvas.drawCircle(dx, dy, dotR, badgeBorderPaint)
        }
    }

    private fun drawAppIcon(
        canvas: Canvas,
        icon: Bitmap,
        cx: Float,
        cy: Float,
        badgeR: Float,
    ) {
        val shader = BitmapShader(icon, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val side = minOf(icon.width, icon.height).toFloat().coerceAtLeast(1f)
        val scale = badgeR * 2f / side
        iconMatrix.reset()
        iconMatrix.setScale(scale, scale)
        iconMatrix.postTranslate(cx - icon.width * scale / 2f, cy - icon.height * scale / 2f)
        shader.setLocalMatrix(iconMatrix)
        iconPaint.shader = shader
        canvas.drawCircle(cx, cy, badgeR - rimPaint.strokeWidth, iconPaint)
    }

    private fun drawEmblem(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        badgeR: Float,
        breath: Float,
    ) {
        val orbitR = badgeR * 0.48f
        canvas.save()
        canvas.rotate(-28f, cx, cy)
        orbitRect.set(cx - orbitR, cy - orbitR * 0.86f, cx + orbitR, cy + orbitR * 0.86f)
        orbitPaint.shader =
            SweepGradient(
                cx,
                cy,
                intArrayOf(0x3379C0FF, 0xFF79C0FF.toInt(), 0xFFFFFFFF.toInt(), 0x3379C0FF),
                floatArrayOf(0f, 0.35f, 0.55f, 1f),
            )
        canvas.save()
        canvas.rotate(phase * 360f, cx, cy)
        canvas.drawArc(orbitRect, 20f, 275f, false, orbitPaint)
        canvas.restore()

        val angle = phase * 2.0 * PI
        val sx = cx + orbitR * cos(angle).toFloat()
        val sy = cy + orbitR * 0.86f * sin(angle).toFloat()
        sparkPaint.color = if (inDismissZone) 0xFFFF7B72.toInt() else 0xFF79C0FF.toInt()
        canvas.drawCircle(sx, sy, 2.5f * density, sparkPaint)
        canvas.restore()

        val slashLen = badgeR * 0.38f
        val slashShift = (breath - 0.5f) * 1.4f * density
        slashPath.reset()
        slashPath.moveTo(cx - slashLen * 0.65f, cy + slashLen * 0.72f + slashShift)
        slashPath.lineTo(cx + slashLen * 0.72f, cy - slashLen * 0.65f + slashShift)
        canvas.drawPath(slashPath, slashPaint)
    }

    private fun drawDetectedEyes(
        canvas: Canvas,
        detection: EyeDetection,
        cx: Float,
        cy: Float,
        badgeR: Float,
    ) {
        val now = SystemClock.uptimeMillis()
        val openness = if (blinkStartedAt >= 0L) ChatHeadEyes.blinkOpenness(now - blinkStartedAt) else 1f
        if (blinkStartedAt >= 0L && now - blinkStartedAt >= ChatHeadEyes.BLINK_MS) blinkStartedAt = -1L
        val bounce = if (alertStartedAt >= 0L) ChatHeadEyes.alertBounce(now - alertStartedAt) else 0f
        if (alertStartedAt >= 0L && now - alertStartedAt >= ChatHeadEyes.ALERT_MS) alertStartedAt = -1L
        val scale = badgeR * 2f / minOf(detection.width, detection.height).toFloat().coerceAtLeast(1f)
        val originX = cx - detection.width * scale / 2f
        val originY = cy - detection.height * scale / 2f
        canvas.save()
        clipPath.reset()
        clipPath.addCircle(cx, cy, badgeR - rimPaint.strokeWidth, Path.Direction.CW)
        canvas.clipPath(clipPath)
        detection.eyes.forEachIndexed { index, eye ->
            val sprite = eyeSprites.getOrNull(index) ?: return@forEachIndexed
            if (sprite.isRecycled) return@forEachIndexed
            val dx = ChatHeadEyeDetect.gazeOffset(gaze.x, eye.width)
            val dy = ChatHeadEyeDetect.gazeOffset(gaze.y, eye.height) * 0.6f - bounce * eye.height * 0.12f
            iconMatrix.reset()
            iconMatrix.setTranslate(eye.spriteLeft.toFloat(), eye.spriteTop.toFloat())
            iconMatrix.postScale(1f, openness, eye.centerX, eye.centerY)
            iconMatrix.postTranslate(dx, dy)
            iconMatrix.postScale(scale, scale)
            iconMatrix.postTranslate(originX, originY)
            canvas.drawBitmap(sprite, iconMatrix, spritePaint)
        }
        canvas.restore()
    }

    private fun drawEyes(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        badgeR: Float,
        onIcon: Boolean,
    ) {
        val now = SystemClock.uptimeMillis()
        val diameter = badgeR * 2f
        val left = cx - badgeR
        val top = cy - badgeR
        val eyeW = eyeStyle.size * diameter
        val eyeH = eyeW * 1.55f
        val openness = if (blinkStartedAt >= 0L) ChatHeadEyes.blinkOpenness(now - blinkStartedAt) else 1f
        if (blinkStartedAt >= 0L && now - blinkStartedAt >= ChatHeadEyes.BLINK_MS) blinkStartedAt = -1L
        val bounce = if (alertStartedAt >= 0L) ChatHeadEyes.alertBounce(now - alertStartedAt) else 0f
        if (alertStartedAt >= 0L && now - alertStartedAt >= ChatHeadEyes.ALERT_MS) alertStartedAt = -1L
        val alertScale = if (alertStartedAt >= 0L) 1.18f else 1f
        val baseY = top + eyeStyle.centerY * diameter + bounce * eyeH * 0.35f
        val shiftX = gaze.x * eyeW * 0.45f
        val shiftY = gaze.y * eyeH * 0.3f
        val eyeColor = if (onIcon) 0xFF111418.toInt() else 0xFFE6EDF3.toInt()
        for (side in intArrayOf(-1, 1)) {
            val ex = left + (eyeStyle.centerX + side * eyeStyle.spacing / 2f) * diameter
            val halfH = eyeH * openness * alertScale / 2f
            val halfW = eyeW * alertScale / 2f
            eyePaint.color = eyeColor
            val rect = RectF(ex - halfW + shiftX, baseY - halfH + shiftY, ex + halfW + shiftX, baseY + halfH + shiftY)
            canvas.drawOval(rect, eyePaint)
            if (openness > 0.5f) {
                eyePaint.color = if (onIcon) 0xCCFFFFFF.toInt() else 0xCC0D1117.toInt()
                canvas.drawCircle(rect.centerX() + halfW * 0.3f, rect.centerY() - halfH * 0.35f, halfW * 0.22f, eyePaint)
            }
        }
    }
}
