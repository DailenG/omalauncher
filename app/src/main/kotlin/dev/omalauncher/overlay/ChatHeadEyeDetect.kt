package dev.omalauncher.overlay

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class DetectedEye(
    val centerX: Float,
    val centerY: Float,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val area: Int,
    val spriteLeft: Int,
    val spriteTop: Int,
    val spriteWidth: Int,
    val spriteHeight: Int,
    val sprite: IntArray,
    val color: Int,
    val faceColor: Int,
)

class EyeDetection(
    val width: Int,
    val height: Int,
    val erased: IntArray,
    val eyes: List<DetectedEye>,
    val candidateCount: Int,
    val componentCount: Int,
    val summary: String,
)

object ChatHeadEyeDetect {
    const val DARK_LUMINANCE = 100f
    const val FACE_LUMINANCE = 100f
    const val MIN_AREA_FRACTION = 0.002f
    const val MAX_AREA_FRACTION = 0.12f
    const val MIN_FACE_BORDER = 0.8f
    const val MAX_AREA_RATIO = 2.5f
    const val MAX_GAZE_FRACTION = 0.28f

    private class Component(
        val pixels: IntArray,
        val area: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val centerX: Float,
        val centerY: Float,
        val touchesBorder: Boolean,
        var faceBorder: Float = 0f,
    )

    fun luminance(color: Int): Float {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    private fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    fun detect(
        width: Int,
        height: Int,
        pixels: IntArray,
    ): EyeDetection {
        if (width <= 2 || height <= 2 || pixels.size < width * height) {
            return EyeDetection(width, height, pixels, emptyList(), 0, 0, "eyes: icon too small ${width}x$height")
        }
        val dark = BooleanArray(width * height) { i -> alpha(pixels[i]) > 128 && luminance(pixels[i]) < DARK_LUMINANCE }
        val components = components(width, height, dark)
        val total = width * height
        val candidates = ArrayList<Component>()
        for (c in components) {
            if (c.touchesBorder) continue
            if (c.area < total * MIN_AREA_FRACTION || c.area > total * MAX_AREA_FRACTION) continue
            c.faceBorder = faceBorderFraction(width, height, pixels, dark, c)
            if (c.faceBorder < MIN_FACE_BORDER) continue
            candidates += c
        }
        val pair = bestPair(candidates)
        if (pair == null) {
            val summary =
                "eyes: detection failed, components=${components.size} candidates=${candidates.size}" +
                    candidates.joinToString("") { " [area=${it.area} center=${it.centerX.roundToInt()},${it.centerY.roundToInt()} box=${it.right - it.left + 1}x${it.bottom - it.top + 1}]" }
            return EyeDetection(width, height, pixels, emptyList(), candidates.size, components.size, summary)
        }
        val radius = max(2, (max(width, height) / 128f).roundToInt())
        val erased = pixels.copyOf()
        val eyes = pair.sortedBy { it.centerX }.map { carve(width, height, pixels, erased, it, radius) }
        val summary =
            "eyes: detected ${eyes.size} blobs from ${candidates.size} candidates, " +
                eyes.joinToString("; ") {
                    "center=${"%.1f".format(java.util.Locale.ROOT, it.centerX)},${"%.1f".format(java.util.Locale.ROOT, it.centerY)} size=${it.width}x${it.height} area=${it.area}"
                } + " dilate=$radius"
        return EyeDetection(width, height, erased, eyes, candidates.size, components.size, summary)
    }

    private fun components(
        width: Int,
        height: Int,
        dark: BooleanArray,
    ): List<Component> {
        val seen = BooleanArray(dark.size)
        val stack = IntArray(dark.size)
        val out = ArrayList<Component>()
        for (start in dark.indices) {
            if (!dark[start] || seen[start]) continue
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            val pixels = ArrayList<Int>()
            var left = width
            var top = height
            var right = -1
            var bottom = -1
            var sx = 0L
            var sy = 0L
            var touches = false
            while (sp > 0) {
                val p = stack[--sp]
                pixels += p
                val x = p % width
                val y = p / width
                if (x == 0 || y == 0 || x == width - 1 || y == height - 1) touches = true
                left = min(left, x)
                right = max(right, x)
                top = min(top, y)
                bottom = max(bottom, y)
                sx += x
                sy += y
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue
                        val n = ny * width + nx
                        if (dark[n] && !seen[n]) {
                            seen[n] = true
                            stack[sp++] = n
                        }
                    }
                }
            }
            out +=
                Component(
                    pixels = pixels.toIntArray(),
                    area = pixels.size,
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    centerX = sx.toFloat() / pixels.size,
                    centerY = sy.toFloat() / pixels.size,
                    touchesBorder = touches,
                )
        }
        return out
    }

    private fun faceBorderFraction(
        width: Int,
        height: Int,
        pixels: IntArray,
        dark: BooleanArray,
        c: Component,
    ): Float {
        var border = 0
        var face = 0
        for (p in c.pixels) {
            val x = p % width
            val y = p / width
            val neighbors = intArrayOf(if (x > 0) p - 1 else -1, if (x < width - 1) p + 1 else -1, if (y > 0) p - width else -1, if (y < height - 1) p + width else -1)
            for (n in neighbors) {
                if (n < 0 || dark[n]) continue
                border++
                if (alpha(pixels[n]) > 128 && luminance(pixels[n]) >= FACE_LUMINANCE) face++
            }
        }
        return if (border == 0) 0f else face.toFloat() / border
    }

    private fun bestPair(candidates: List<Component>): List<Component>? {
        var best: List<Component>? = null
        var bestScore = Float.MAX_VALUE
        for (i in candidates.indices) {
            for (j in i + 1 until candidates.size) {
                val a = candidates[i]
                val b = candidates[j]
                val ratio = max(a.area, b.area).toFloat() / min(a.area, b.area)
                if (ratio > MAX_AREA_RATIO) continue
                val dx = abs(b.centerX - a.centerX)
                val dy = abs(b.centerY - a.centerY)
                if (dx <= dy) continue
                val avgHeight = ((a.bottom - a.top + 1) + (b.bottom - b.top + 1)) / 2f
                if (dy > avgHeight * 1.5f) continue
                val score = ratio + dy / dx
                if (score < bestScore) {
                    bestScore = score
                    best = listOf(a, b)
                }
            }
        }
        return best
    }

    private fun dilate(
        width: Int,
        height: Int,
        mask: BooleanArray,
        radius: Int,
    ): BooleanArray {
        var current = mask
        repeat(radius) {
            val next = current.copyOf()
            for (p in current.indices) {
                if (!current[p]) continue
                val x = p % width
                val y = p / width
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until width && ny in 0 until height) next[ny * width + nx] = true
                    }
                }
            }
            current = next
        }
        return current
    }

    private fun median(values: IntArray, count: Int): Int {
        val copy = values.copyOf(count)
        copy.sort()
        return copy[count / 2]
    }

    private fun medianColor(colors: List<Int>): Int {
        if (colors.isEmpty()) return 0xFFFFFFFF.toInt()
        val n = colors.size
        val r = median(IntArray(n) { (colors[it] shr 16) and 0xFF }, n)
        val g = median(IntArray(n) { (colors[it] shr 8) and 0xFF }, n)
        val b = median(IntArray(n) { colors[it] and 0xFF }, n)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun carve(
        width: Int,
        height: Int,
        pixels: IntArray,
        erased: IntArray,
        c: Component,
        radius: Int,
    ): DetectedEye {
        val blob = BooleanArray(width * height)
        for (p in c.pixels) blob[p] = true
        val grown = dilate(width, height, blob, radius)
        val outer = dilate(width, height, grown, radius * 2)
        val ring = ArrayList<Int>()
        for (p in outer.indices) {
            if (outer[p] && !grown[p] && alpha(pixels[p]) > 128 && luminance(pixels[p]) >= FACE_LUMINANCE) ring += pixels[p]
        }
        val face = medianColor(ring)
        for (p in grown.indices) if (grown[p]) erased[p] = face
        val eyeColor = medianColor(c.pixels.map { pixels[it] })
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (p in grown.indices) {
            if (!grown[p]) continue
            left = min(left, p % width)
            right = max(right, p % width)
            top = min(top, p / width)
            bottom = max(bottom, p / width)
        }
        left = max(0, left - 1)
        top = max(0, top - 1)
        right = min(width - 1, right + 1)
        bottom = min(height - 1, bottom + 1)
        val sw = right - left + 1
        val sh = bottom - top + 1
        val sprite = IntArray(sw * sh)
        val faceLum = luminance(face)
        val eyeLum = luminance(eyeColor)
        for (y in top..bottom) {
            for (x in left..right) {
                val p = y * width + x
                if (!grown[p]) continue
                val a = ((faceLum - luminance(pixels[p])) / max(1f, faceLum - eyeLum)).coerceIn(0f, 1f)
                sprite[(y - top) * sw + (x - left)] = ((a * 255f).roundToInt() shl 24) or (eyeColor and 0xFFFFFF)
            }
        }
        return DetectedEye(
            centerX = c.centerX,
            centerY = c.centerY,
            left = c.left,
            top = c.top,
            width = c.right - c.left + 1,
            height = c.bottom - c.top + 1,
            area = c.area,
            spriteLeft = left,
            spriteTop = top,
            spriteWidth = sw,
            spriteHeight = sh,
            sprite = sprite,
            color = eyeColor,
            faceColor = face,
        )
    }

    fun gazeOffset(
        gaze: Float,
        eyeExtent: Int,
    ): Float = gaze.coerceIn(-1f, 1f) * eyeExtent * MAX_GAZE_FRACTION
}
