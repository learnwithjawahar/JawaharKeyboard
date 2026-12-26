package com.custom.rainbowwavekeyboard

import kotlin.math.abs
import kotlin.math.hypot

data class KeyHitbox(
    val id: String,
    val label: String,
    val action: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val isLetter: Boolean
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun containsCore(x: Float, y: Float, innerFraction: Float = 0.72f): Boolean {
        val hx = width * innerFraction * 0.5f
        val hy = height * innerFraction * 0.5f
        return abs(x - centerX) <= hx && abs(y - centerY) <= hy
    }
}

/** Pure-Kotlin animation gate so Animation OFF truly halts all render loops & transient effects. */
data class AnimationState(
    val isMasterOn: Boolean,
    val waveRippleActive: Boolean,
    val liquidWobbleActive: Boolean,
    val waterRippleActive: Boolean,
    val sparklesActive: Boolean,
    val bgMotionActive: Boolean,
    val keyPopActive: Boolean,
    val effectiveSpeed: Float,
    val effectiveIntensity: Float,
    val effectiveWaveStrength: Float
) {
    fun needsFrameLoop(hasTransientEffects: Boolean): Boolean =
        isMasterOn && (bgMotionActive || hasTransientEffects)

    companion object {
        fun from(settings: KeyboardSettings): AnimationState {
            val master = settings.animationsEnabled
            val intensity = if (master) (settings.animIntensity / 100f).coerceIn(0f, 1f) else 0f
            val waveStr = if (master) (settings.waveStrength / 100f).coerceIn(0f, 1f) * intensity else 0f
            val speed = if (master && (settings.animBgMotion || settings.animWaterRipple || settings.animWaveRipple) && intensity > 0.01f) {
                settings.animSpeed.coerceIn(0.25f, 2.0f)
            } else 0f
            return AnimationState(
                isMasterOn = master,
                waveRippleActive = master && settings.animWaveRipple && intensity > 0.01f,
                liquidWobbleActive = master && settings.animLiquidWobble && intensity > 0.01f,
                waterRippleActive = master && settings.animWaterRipple && waveStr > 0.01f,
                sparklesActive = master && settings.animSparkles && intensity > 0.01f,
                bgMotionActive = master && settings.animBgMotion && speed > 0.01f && intensity > 0.01f,
                keyPopActive = master && settings.animKeyPop,
                effectiveSpeed = speed,
                effectiveIntensity = intensity,
                effectiveWaveStrength = waveStr
            )
        }
    }
}

/** Shared ergonomic keyboard proportions verified by JVM unit tests (Android & iOS mirror). */
object KeyboardGeometry {
    const val SHIFT_UNITS = 1.35f
    const val LETTER_UNITS = 1.00f
    const val BACKSPACE_UNITS = 1.65f // 1.65x standard letter key width

    const val BOTTOM_SYM_UNITS = 1.35f
    const val BOTTOM_COMMA_UNITS = 1.00f
    const val BOTTOM_SPACE_UNITS = 5.40f // 56.8% of bottom row (9.50u total)
    const val BOTTOM_ENTER_UNITS = 1.75f
    const val BOTTOM_ROW_TOTAL_UNITS = BOTTOM_SYM_UNITS + BOTTOM_COMMA_UNITS + BOTTOM_SPACE_UNITS + BOTTOM_ENTER_UNITS
    const val BOTTOM_ROW_HEIGHT_WEIGHT = 1.22f // noticeably taller than 1.0f letter rows (+8-11dp)

    val bottomRowTokens: List<String> = listOf("PAGE:SYM1", "TXT:,", "SPACE", "ENTER")

    /** Split keyboard activates automatically in real landscape orientation unless turned off. */
    fun isSplitActive(mode: SplitMode, isLandscape: Boolean): Boolean = when (mode) {
        SplitMode.ON -> true
        SplitMode.OFF -> false
        SplitMode.AUTO_LANDSCAPE -> isLandscape
    }

    /** Returns ((leftStart, leftEnd), (rightStart, rightEnd)) leaving a clean empty center gap. */
    fun splitBounds(totalW: Float, isLandscape: Boolean, sidePad: Float = 0f): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        val gapFrac = if (isLandscape) 0.28f else 0.14f
        val gapW = totalW * gapFrac
        val halfW = (totalW - gapW - sidePad * 2f) / 2f
        val leftStart = sidePad
        val leftEnd = leftStart + halfW
        val rightStart = leftEnd + gapW
        val rightEnd = totalW - sidePad
        return (leftStart to leftEnd) to (rightStart to rightEnd)
    }

    /** Balanced two-thumb row split (QWERTY: q-t|y-p, a-g|h-l, SHIFT z-v|b-m DEL, 1-5|6-0). */
    fun splitRowTokens(tokens: List<String>): Pair<List<String>, List<String>> {
        val mid = (tokens.size + 1) / 2
        return tokens.subList(0, mid) to tokens.subList(mid, tokens.size)
    }
}

/**
 * Shared pure-Kotlin precision touch resolver + QWERTY coordinate map modeled after
 * HeliBoard / LatinIME PointerTracker & ProximityInfo to stop adjacent-key mistypes (M <-> N).
 */
object TypingAccuracyEngine {

    /**
     * Calibrated 2D QWERTY centers matching our ergonomic row geometry:
     * Row 0 (Q-P): 10 x 1.00u
     * Row 1 (A-L): 9 x 1.00u with 0.50u side inset
     * Row 2 (Z-M): 1.35u SHIFT | 7 x 1.00u | 1.65u DEL (exact 10.00u)
     */
    val qwertyCoords: Map<Char, Pair<Float, Float>> = buildMap {
        "qwertyuiop".forEachIndexed { i, c -> put(c, ((i + 0.5f) / 10f) to 0.17f) }
        "asdfghjkl".forEachIndexed { i, c -> put(c, (0.05f + (i + 0.5f) * 0.90f / 9f) to 0.50f) }
        "zxcvbnm".forEachIndexed { i, c -> put(c, (0.135f + (i + 0.5f) * 0.700f / 7f) to 0.83f) }
    }

    fun keyDistance(a: Char, b: Char): Float {
        val pa = qwertyCoords[a.lowercaseChar()] ?: return 1f
        val pb = qwertyCoords[b.lowercaseChar()] ?: return 1f
        return hypot(pa.first - pb.first, pa.second - pb.second)
    }

    /**
     * Center-weighted precision key lookup with horizontal edge dead-zone and subtle
     * dictionary-prefix tie-breaking along borders between adjacent letter keys (e.g. M vs N).
     */
    fun resolveKey(
        x: Float,
        y: Float,
        keys: List<KeyHitbox>,
        precisionMode: Boolean,
        prefixTieScore: ((Char, Char) -> Int)? = null
    ): KeyHitbox? {
        if (keys.isEmpty()) return null

        if (!precisionMode) {
            keys.firstOrNull { it.contains(x, y) }?.let { return it }
            return nearestWithinMargin(x, y, keys)
        }

        // 1) Direct hit well inside the key's core (outside horizontal 10% edge dead-zone) wins immediately.
        val deadZoneFrac = 0.10f
        keys.firstOrNull { k ->
            val dxInset = k.width * deadZoneFrac
            y in k.top..k.bottom && x in (k.left + dxInset)..(k.right - dxInset)
        }?.let { return it }

        // 2) Touch landed in a narrow edge dead-zone or inter-key gutter -> inspect nearest 2 candidates.
        val candidates = keys
            .filter { y in (it.top - it.height * 0.28f)..(it.bottom + it.height * 0.28f) }
            .filter { abs(x - it.centerX) <= it.width * 0.90f }
            .sortedBy { k ->
                val dx = (x - k.centerX) / (k.width.coerceAtLeast(1f) * 0.5f)
                val dy = (y - k.centerY) / (k.height.coerceAtLeast(1f) * 0.5f)
                dx * dx + dy * dy
            }

        val first = candidates.firstOrNull() ?: return nearestWithinMargin(x, y, keys)
        val second = candidates.getOrNull(1)

        // Subtle dynamic border tie-breaking between adjacent letters (never moves keys visually).
        if (second != null && first.isLetter && second.isLetter && prefixTieScore != null) {
            val d1 = abs(x - first.centerX)
            val d2 = abs(x - second.centerX)
            val span = (d1 + d2).coerceAtLeast(1f)
            val balance = abs(d1 - d2) / span
            if (balance <= 0.24f) {
                val c1 = first.label.lowercase().firstOrNull()
                val c2 = second.label.lowercase().firstOrNull()
                if (c1 != null && c2 != null && c1 != c2) {
                    val delta = prefixTieScore(c1, c2)
                    if (delta < 0) return second
                }
            }
        }
        return first
    }

    /**
     * Touch-lock / micro-slide rejection: once finger lands on a key (e.g. M), ignore tiny thumb
     * wobble (< touchSlopPx) so it never drifts to N. Only switch on a deliberate drag into the new core.
     */
    fun shouldBreakTouchLock(
        downX: Float,
        downY: Float,
        curX: Float,
        curY: Float,
        lockedKey: KeyHitbox,
        candidateKey: KeyHitbox?,
        touchSlopPx: Float
    ): Boolean {
        if (candidateKey == null || candidateKey.id == lockedKey.id) return false
        if (hypot(curX - downX, curY - downY) < touchSlopPx) return false
        return candidateKey.containsCore(curX, curY, innerFraction = 0.72f)
    }

    private fun nearestWithinMargin(x: Float, y: Float, keys: List<KeyHitbox>): KeyHitbox? =
        keys.minByOrNull { k ->
            val dx = x - k.centerX
            val dy = y - k.centerY
            dx * dx + dy * dy
        }?.takeIf { k ->
            abs(x - k.centerX) <= k.width * 0.8f && abs(y - k.centerY) <= k.height * 0.8f
        }
}
