package com.custom.rainbowwavekeyboard

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pure-Kotlin ARGB / HSV color math so rendering & unit tests share the exact same formulas. */
object RainbowColorEngine {

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or
            ((r.coerceIn(0, 255)) shl 16) or
            ((g.coerceIn(0, 255)) shl 8) or
            b.coerceIn(0, 255)

    fun red(c: Int): Int = (c ushr 16) and 0xFF
    fun green(c: Int): Int = (c ushr 8) and 0xFF
    fun blue(c: Int): Int = c and 0xFF
    fun withAlpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    fun lerpColor(c1: Int, c2: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val r = (red(c1) + (red(c2) - red(c1)) * f).roundToInt()
        val g = (green(c1) + (green(c2) - green(c1)) * f).roundToInt()
        val b = (blue(c1) + (blue(c2) - blue(c1)) * f).roundToInt()
        return argb(255, r, g, b)
    }

    fun colorToHsv(color: Int, out: FloatArray = FloatArray(3)): FloatArray {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val h = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        out[0] = ((h % 360f) + 360f) % 360f
        out[1] = if (max == 0f) 0f else delta / max
        out[2] = max
        return out
    }

    fun hsvToColor(h: Float, s: Float, v: Float, alpha: Int = 255): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val valC = v.coerceIn(0f, 1f)
        val c = valC * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = valC - c
        val (rf, gf, bf) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(
            alpha,
            ((rf + m) * 255f).roundToInt(),
            ((gf + m) * 255f).roundToInt(),
            ((bf + m) * 255f).roundToInt()
        )
    }

    fun shiftHue(color: Int, degrees: Float, satBoost: Float = 0f, valScale: Float = 1f): Int {
        val hsv = colorToHsv(color)
        return hsvToColor(
            hsv[0] + degrees,
            (hsv[1] + satBoost).coerceIn(0f, 1f),
            (hsv[2] * valScale).coerceIn(0f, 1f)
        )
    }

    /** Creates a vivid hue-shifted neighbor color without graying/browning out into dark mud. */
    fun vividShade(color: Int, hueDelta: Float, valueScale: Float, satFloor: Float = 0.72f): Int {
        val hsv = colorToHsv(color)
        return hsvToColor(
            hsv[0] + hueDelta,
            maxOf(hsv[1], satFloor).coerceIn(0f, 1f),
            (hsv[2] * valueScale).coerceIn(0.18f, 1f)
        )
    }

    /** Wraps cleanly across palette colors so gradients never hard-jump at the seam. */
    fun samplePalette(palette: IntArray, rawT: Float): Int {
        if (palette.isEmpty()) return 0xFF00E5FF.toInt()
        if (palette.size == 1) return palette[0]
        val t = ((rawT % 1f) + 1f) % 1f
        val scaled = t * palette.size
        val idx = scaled.toInt() % palette.size
        val next = (idx + 1) % palette.size
        val frac = scaled - scaled.toInt()
        // Smoothstep avoids flat linear bands.
        val smooth = frac * frac * (3f - 2f * frac)
        return lerpColor(palette[idx], palette[next], smooth)
    }

    /**
     * Returns the base rainbow color for a key at normalized position (nx, ny) in [0, 1].
     * Each key gets a genuinely distinct color when [distinctKeys] is enabled.
     */
    fun keyColor(
        palette: IntArray,
        waveStyle: WaveStyle,
        nx: Float,
        ny: Float,
        keyIndex: Int,
        timeSec: Float,
        tapHueShift: Float,
        distinctKeys: Boolean,
        lastTapNx: Float = 0.5f,
        lastTapNy: Float = 0.5f
    ): Int {
        val phase = timeSec * 0.16f
        val rawT = when (waveStyle) {
            WaveStyle.HORIZONTAL -> nx * 0.85f + sin(ny * PI.toFloat() * 1.4f + timeSec * 1.8f) * 0.08f - phase
            WaveStyle.DIAGONAL -> nx * 0.62f + ny * 0.48f - phase
            WaveStyle.PLASMA -> {
                val w1 = sin((nx * 4.5f + timeSec * 1.7f).toDouble()).toFloat()
                val w2 = cos((ny * 3.8f - timeSec * 1.3f).toDouble()).toFloat()
                val w3 = sin(((nx + ny) * 3.2f + timeSec * 1.1f).toDouble()).toFloat()
                0.5f + (w1 + w2 + w3) * 0.18f + phase * 0.55f
            }
            WaveStyle.RADIAL -> {
                val dist = hypot(nx - lastTapNx, (ny - lastTapNy) * 0.72f)
                dist * 1.25f - phase * 1.5f
            }
            WaveStyle.KEY_BY_KEY -> {
                // Golden-angle spread guarantees adjacent keys always pop with distinct hues.
                (keyIndex * 0.173f) + (nx * 0.25f) + (ny * 0.12f) - phase * 0.65f
            }
        }
        val t = if (distinctKeys) rawT + (keyIndex % 11) * 0.041f else rawT
        val base = samplePalette(palette, t)
        return if (tapHueShift != 0f) shiftHue(base, tapHueShift) else base
    }

    /** Picks dark ink on bright yellow/pastel keys and crisp white on deep saturated keys. */
    fun contrastTextColor(bgColor: Int): Int {
        val lum = (0.299f * red(bgColor) + 0.587f * green(bgColor) + 0.114f * blue(bgColor)) / 255f
        return if (lum > 0.66f) 0xFF0E101E.toInt() else 0xFFFFFFFF.toInt()
    }
}
