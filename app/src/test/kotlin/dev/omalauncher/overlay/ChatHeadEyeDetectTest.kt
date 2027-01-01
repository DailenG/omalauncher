package dev.omalauncher.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ChatHeadEyeDetectTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private class Img(val w: Int, val h: Int) {
        val px = IntArray(w * h) { 0xFF000000.toInt() }

        fun circle(
            cx: Float,
            cy: Float,
            r: Float,
            color: Int,
        ) {
            for (y in 0 until h) for (x in 0 until w) {
                val dx = x + 0.5f - cx
                val dy = y + 0.5f - cy
                if (dx * dx + dy * dy <= r * r) px[y * w + x] = color
            }
        }

        fun rotatedPill(
            cx: Float,
            cy: Float,
            halfLength: Float,
            radius: Float,
            angleDeg: Float,
            color: Int,
        ) {
            val a = Math.toRadians(angleDeg.toDouble())
            val ux = Math.cos(a).toFloat()
            val uy = Math.sin(a).toFloat()
            for (y in 0 until h) for (x in 0 until w) {
                val dx = x + 0.5f - cx
                val dy = y + 0.5f - cy
                val along = (dx * ux + dy * uy).coerceIn(-halfLength, halfLength)
                val ex = dx - along * ux
                val ey = dy - along * uy
                if (ex * ex + ey * ey <= radius * radius) px[y * w + x] = color
            }
        }
    }

    private fun face(): Img {
        val img = Img(128, 128)
        img.circle(64f, 64f, 60f, 0xFFFFFFFF.toInt())
        return img
    }

    @Test
    fun detectsTwoDiagonalEyesAndErasesThem() {
        val img = face()
        img.rotatedPill(50f, 70f, 12f, 7f, 60f, black)
        img.rotatedPill(86f, 54f, 12f, 6f, 60f, black)
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        assertEquals(d.summary, 2, d.eyes.size)
        val left = d.eyes[0]
        val right = d.eyes[1]
        assertTrue(abs(left.centerX - 50f) < 1.5f && abs(left.centerY - 70f) < 1.5f)
        assertTrue(abs(right.centerX - 86f) < 1.5f && abs(right.centerY - 54f) < 1.5f)
        assertTrue(left.height > left.width)
        for (i in img.px.indices) {
            val x = i % img.w
            val y = i / img.w
            val dx = x + 0.5f - 64f
            val dy = y + 0.5f - 64f
            if (dx * dx + dy * dy < 50f * 50f) assertEquals("pixel $x,$y", white, d.erased[i])
        }
        assertEquals(black, img.px[70 * 128 + 50])
    }

    @Test
    fun spritesReproduceTheOriginalEyes() {
        val img = face()
        img.rotatedPill(50f, 70f, 12f, 7f, 60f, black)
        img.rotatedPill(86f, 54f, 12f, 6f, 60f, black)
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        val composed = d.erased.copyOf()
        for (eye in d.eyes) {
            for (sy in 0 until eye.spriteHeight) for (sx in 0 until eye.spriteWidth) {
                val c = eye.sprite[sy * eye.spriteWidth + sx]
                if ((c ushr 24) == 0xFF) composed[(eye.spriteTop + sy) * img.w + eye.spriteLeft + sx] = c or (0xFF shl 24).toInt()
            }
            assertEquals(black, eye.color)
            assertEquals(white, eye.faceColor)
        }
        var mismatched = 0
        for (i in img.px.indices) if ((composed[i] and 0xFFFFFF) != (img.px[i] and 0xFFFFFF)) mismatched++
        assertEquals(0, mismatched)
    }

    @Test
    fun plainCircleHasNoEyes() {
        val img = face()
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        assertTrue(d.eyes.isEmpty())
        assertTrue(d.erased.contentEquals(img.px))
    }

    @Test
    fun singleBlobIsNotAFace() {
        val img = face()
        img.rotatedPill(64f, 64f, 14f, 7f, 60f, black)
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        assertEquals(1, d.candidateCount)
        assertTrue(d.eyes.isEmpty())
    }

    @Test
    fun stackedBlobsAreNotSideBySide() {
        val img = face()
        img.circle(64f, 44f, 7f, black)
        img.circle(66f, 84f, 7f, black)
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        assertTrue(d.eyes.isEmpty())
    }

    @Test
    fun veryDifferentBlobsAreRejected() {
        val img = face()
        img.circle(44f, 64f, 4f, black)
        img.rotatedPill(84f, 64f, 22f, 12f, 0f, black)
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        assertTrue(d.eyes.isEmpty())
    }

    @Test
    fun darkBlobsOnDarkBackgroundAreRejected() {
        val img = Img(128, 128)
        img.circle(64f, 64f, 60f, 0xFF202020.toInt())
        img.circle(48f, 64f, 7f, black)
        img.circle(80f, 64f, 7f, black)
        val d = ChatHeadEyeDetect.detect(img.w, img.h, img.px)
        assertTrue(d.eyes.isEmpty())
    }

    @Test
    fun gazeOffsetStaysWithinThirtyPercentOfEyeWidth() {
        assertEquals(28f, ChatHeadEyeDetect.gazeOffset(1f, 100), 0.001f)
        assertEquals(-14f, ChatHeadEyeDetect.gazeOffset(-0.5f, 100), 0.001f)
        assertEquals(28f, ChatHeadEyeDetect.gazeOffset(4f, 100), 0.001f)
        assertTrue(ChatHeadEyeDetect.MAX_GAZE_FRACTION in 0.25f..0.30f)
    }
}
