package com.v2ray.ang.util

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Colour arithmetic on ARGB ints, free of Android types so that plain JVM tests cover it. */
object ImageColors {

    /** [h] in degrees, [s] and [l] from 0 to 1. */
    data class Hsl(val h: Float, val s: Float, val l: Float)

    private const val BINS = 24

    /** The colour that stands out most in a picture, or null when it is all shades of grey. */
    fun dominant(pixels: IntArray): Int? {
        val weight = FloatArray(BINS)
        val red = FloatArray(BINS)
        val green = FloatArray(BINS)
        val blue = FloatArray(BINS)
        for (p in pixels) {
            if ((p ushr 24) < 128) continue
            val c = toHsl(p)
            if (c.s < 0.15f || c.l < 0.08f || c.l > 0.94f) continue
            // Vivid middle tones say more about a picture than a large pale sky.
            val w = c.s * (1f - abs(2 * c.l - 1f)).coerceAtLeast(0.05f)
            val bin = (c.h / 360f * BINS).toInt().coerceIn(0, BINS - 1)
            weight[bin] += w
            red[bin] += w * (p shr 16 and 255)
            green[bin] += w * (p shr 8 and 255)
            blue[bin] += w * (p and 255)
        }
        val best = weight.indices.maxBy { weight[it] + 0.5f * (weight[(it + 1) % BINS] + weight[(it + BINS - 1) % BINS]) }
        val total = weight[best]
        if (total < pixels.size * 0.002f) return null
        return argb(red[best] / total, green[best] / total, blue[best] / total)
    }

    fun toHsl(color: Int): Hsl {
        val r = (color shr 16 and 255) / 255f
        val g = (color shr 8 and 255) / 255f
        val b = (color and 255) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2
        val d = hi - lo
        if (d < 1e-4f) return Hsl(0f, 0f, l)
        val s = d / (1 - abs(2 * l - 1)).coerceAtLeast(1e-4f)
        val h = when (hi) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return Hsl(h * 60f, s.coerceIn(0f, 1f), l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val c = (1 - abs(2 * l - 1)) * s
        val hp = h.mod(360f) / 60f
        val x = c * (1 - abs(hp.mod(2f) - 1))
        val (r, g, b) = when (hp.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = l - c / 2
        return argb((r + m) * 255, (g + m) * 255, (b + m) * 255)
    }

    /**
     * A colour of this hue whose relative luminance is [y]. Hues differ a lot in how bright they look
     * at the same lightness, so choosing by luminance keeps text readable whatever the picture is.
     */
    fun ofLuminance(h: Float, s: Float, y: Float): Int {
        var lo = 0f
        var hi = 1f
        repeat(20) {
            val mid = (lo + hi) / 2
            if (luminance(fromHsl(h, s, mid)) < y) lo = mid else hi = mid
        }
        return fromHsl(h, s, (lo + hi) / 2)
    }

    fun luminance(color: Int): Float {
        fun channel(v: Int): Float {
            val c = v / 255f
            return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        }
        return 0.2126f * channel(color shr 16 and 255) + 0.7152f * channel(color shr 8 and 255) + 0.0722f * channel(color and 255)
    }

    fun contrast(a: Int, b: Int): Float {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05f) / (min(x, y) + 0.05f)
    }

    private fun argb(r: Float, g: Float, b: Float): Int {
        fun part(v: Float) = Math.round(v).coerceIn(0, 255)
        return (255 shl 24) or (part(r) shl 16) or (part(g) shl 8) or part(b)
    }
}
