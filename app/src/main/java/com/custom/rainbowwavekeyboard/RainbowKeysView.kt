package com.custom.rainbowwavekeyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class KeyboardPage { ALPHA, SYMBOLS_1, SYMBOLS_2, NUMERIC }
enum class ShiftState { OFF, ON, CAPS_LOCK }

interface KeyboardActionListener {
    fun onCommitText(text: String)
    fun onDeleteChar()
    fun onDeleteWord()
    fun onEnter()
    fun onMoveCursor(steps: Int)
    fun onOpenEmoji()
    fun onSwitchInputMethod()
    fun onToggleLanguage(newLang: KeyboardLang)
    fun onGlideWord(visitedChars: String)
    fun onOneHandedChanged(mode: OneHandedMode)
}

private data class KeyDef(
    val rect: RectF,
    val label: String,
    val action: String,
    val hint: String? = null,
    val alternates: List<String> = emptyList(),
    val isSpecial: Boolean = false,
    val isLetter: Boolean = false,
    val index: Int = 0
)

private data class SplashRipple(
    val x: Float,
    val y: Float,
    val startMs: Long,
    val durationMs: Long,
    val baseColor: Int,
    val maxRadius: Float,
    val seed: Float
)

private data class WaterParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val color: Int,
    val size: Float,
    val startMs: Long,
    val lifeMs: Long,
    val kind: Int // 0=droplet, 1=sparkle, 2=streak
)

private data class KeyFlash(
    val keyId: String,
    val color: Int,
    val startMs: Long
)

private data class NeighborWave(
    val x: Float,
    val y: Float,
    val color: Int,
    val startMs: Long,
    val maxDist: Float
)

private data class TrailPoint(val x: Float, val y: Float, val timeMs: Long, val hue: Float)

private class ActivePointer(
    val id: Int,
    var downX: Float,
    var downY: Float,
    var curX: Float,
    var curY: Float,
    val downTimeMs: Long,
    var key: KeyDef?
) {
    var mode: Int = 0 // 0=normal, 1=glide, 2=space_cursor, 3=del_swipe, 4=alt_popup
    var lastStepX: Float = downX
    var glideChars: StringBuilder = StringBuilder()
    var lastGlideChar: Char = '\u0000'
    var altIndex: Int = -1
    var altRunnable: Runnable? = null
    var delRunnable: Runnable? = null
    var longPressFired: Boolean = false
    var delRepeatCount: Int = 0
}

class RainbowKeysView(
    context: Context,
    var listener: KeyboardActionListener? = null
) : View(context) {

    var settings: KeyboardSettings = KeyboardConfigStore.load(context)
        set(value) {
            field = value
            if (width > 0 && height > 0) buildKeys()
            postInvalidateOnAnimation()
        }

    var page: KeyboardPage = KeyboardPage.ALPHA
        set(value) {
            if (field != value) {
                field = value
                if (width > 0 && height > 0) buildKeys()
                invalidate()
            }
        }

    var shiftState: ShiftState = ShiftState.OFF
        set(value) {
            if (field != value) {
                field = value
                if (width > 0 && height > 0) buildKeys()
                invalidate()
            }
        }

    var enterLabel: String = "↵"
        set(value) {
            if (field != value) {
                field = value
                if (width > 0 && height > 0) buildKeys()
                invalidate()
            }
        }

    var showPopupOverride: Boolean = true
    var hindiPage: Int = 0

    private val d = resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val keys = mutableListOf<KeyDef>()
    private val sideControls = mutableListOf<KeyDef>()
    private val pointers = HashMap<Int, ActivePointer>()
    private val ripples = mutableListOf<SplashRipple>()
    private val particles = mutableListOf<WaterParticle>()
    private val flashes = HashMap<String, KeyFlash>()
    private val neighborWaves = mutableListOf<NeighborWave>()
    private val glideTrail = mutableListOf<TrailPoint>()

    private var targetTapHueShift = 0f
    private var displayedTapHueShift = 0f
    private var lastTapNx = 0.5f
    private var lastTapNy = 0.5f
    private var lastShiftTapMs = 0L
    private var cursorSwipeBadgeText: String? = null
    private var cursorSwipeBadgeUntil = 0L
    private var popupKey: KeyDef? = null
    private var popupColor: Int = Color.CYAN
    private var altPopupKey: KeyDef? = null
    private var altPopupRects = mutableListOf<RectF>()
    private var altPopupIndex = -1
    private var altPopupPointerId = -1

    // Fixed seed tables for ambient theme effects (zero per-frame allocations).
    private val ambientSeeds = FloatArray(48) { Random.nextFloat() }
    private val ambientSeeds2 = FloatArray(48) { Random.nextFloat() }
    private val ambientSeeds3 = FloatArray(48) { Random.nextFloat() }
    private var animTimeSec = 0f
    private var lastFrameMs = System.currentTimeMillis()
    private var loopScheduled = false

    // Reusable drawing objects to avoid GC churn at 60fps.
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val waveRibbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val waveCrestPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val waveRibbonPath = Path()
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconPath = Path()
    private val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }
    private val splashFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ripplePath = Path()
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tempRect = RectF()

    private val alternatesMap: Map<String, List<String>> = mapOf(
        "q" to listOf("1"),
        "w" to listOf("2"),
        "e" to listOf("3", "è", "é", "ê", "ë"),
        "r" to listOf("4"),
        "t" to listOf("5"),
        "y" to listOf("6", "ý"),
        "u" to listOf("7", "ù", "ú", "û", "ü"),
        "i" to listOf("8", "ì", "í", "î", "ï"),
        "o" to listOf("9", "ò", "ó", "ô", "ö", "õ"),
        "p" to listOf("0"),
        "a" to listOf("@", "à", "á", "â", "ä", "ã"),
        "s" to listOf("$", "ß", "ś", "š"),
        "d" to listOf("#"),
        "f" to listOf("_"),
        "g" to listOf("&"),
        "h" to listOf("-"),
        "j" to listOf("+"),
        "k" to listOf("("),
        "l" to listOf(")"),
        "z" to listOf("*"),
        "x" to listOf("\""),
        "c" to listOf("'", "ç"),
        "v" to listOf(":"),
        "b" to listOf(";"),
        "n" to listOf("!", "ñ"),
        "m" to listOf("?"),
        "." to listOf(",", "?", "!", "@", "#", "…", "/", ":", ";"),
        "," to listOf(";", ":", "₹", "$"),
        "₹" to listOf("$", "€", "£", "¥", "¢"),
        "-" to listOf("_", "—", "–", "•"),
        "?" to listOf("¿"),
        "!" to listOf("¡"),
        "0" to listOf("°", "+"),
        "1" to listOf("¹", "½", "¼"),
        "2" to listOf("²"),
        "3" to listOf("³")
    )

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) buildKeys()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) {
            lastFrameMs = System.currentTimeMillis()
            scheduleNextFrame()
        } else {
            cancelAllPointers()
        }
    }

    override fun onDetachedFromWindow() {
        cancelAllPointers()
        super.onDetachedFromWindow()
    }

    /** External trigger to preview a splash wave directly (used in Color Maker studio!). */
    fun demoSplash() {
        if (width <= 0 || height <= 0) return
        val x = width * (0.25f + Random.nextFloat() * 0.5f)
        val y = height * (0.28f + Random.nextFloat() * 0.44f)
        spawnSplash(x, y, advanceColor = true)
    }

    fun resetColorPhase() {
        targetTapHueShift = 0f
        displayedTapHueShift = 0f
        postInvalidateOnAnimation()
    }

    private fun keyboardBounds(): RectF {
        val w = width.toFloat()
        val h = height.toFloat()
        return when (settings.oneHandedMode) {
            OneHandedMode.OFF -> RectF(0f, 0f, w, h)
            OneHandedMode.LEFT -> RectF(0f, 0f, w * 0.84f, h)
            OneHandedMode.RIGHT -> RectF(w * 0.16f, 0f, w, h)
        }
    }

    private fun buildKeys() {
        keys.clear()
        sideControls.clear()
        val totalW = width.toFloat()
        val totalH = height.toFloat()
        if (totalW <= 10f || totalH <= 10f) return

        val kb = keyboardBounds()
        val kwTotal = kb.width() - 6f * d
        val kbLeft = kb.left + 3f * d
        val padX = 2.8f * d
        val padY = 3.5f * d
        val topPad = 6f * d
        val botPad = 5f * d

        // Build side controls when one-handed mode is active.
        if (settings.oneHandedMode != OneHandedMode.OFF) {
            val sx1 = if (settings.oneHandedMode == OneHandedMode.LEFT) kb.right + 4f * d else 4f * d
            val sx2 = if (settings.oneHandedMode == OneHandedMode.LEFT) totalW - 4f * d else kb.left - 4f * d
            val midY = totalH * 0.5f
            val btnH = 44f * d
            sideControls.add(
                KeyDef(RectF(sx1, midY - btnH - 6f * d, sx2, midY - 6f * d), "⤢", "ONEHAND:OFF", isSpecial = true, index = 90)
            )
            val flipTarget = if (settings.oneHandedMode == OneHandedMode.LEFT) "ONEHAND:RIGHT" else "ONEHAND:LEFT"
            val flipIcon = if (settings.oneHandedMode == OneHandedMode.LEFT) "▶" else "◀"
            sideControls.add(
                KeyDef(RectF(sx1, midY + 6f * d, sx2, midY + btnH + 6f * d), flipIcon, flipTarget, isSpecial = true, index = 91)
            )
        }

        if (page == KeyboardPage.NUMERIC) {
            buildNumericPad(kb, padX, padY, topPad, botPad)
            return
        }

        val rowsSpec = mutableListOf<Pair<List<String>, Float>>()
        if (settings.showNumberRow) {
            val numTokens = if (page == KeyboardPage.ALPHA && settings.language == KeyboardLang.HINDI && hindiPage == 1) {
                listOf("१", "२", "३", "४", "५", "६", "७", "८", "९", "०")
            } else {
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
            }
            rowsSpec.add(numTokens to 0.78f)
        }

        val isLatinAlpha = settings.language != KeyboardLang.HINDI
        when (page) {
            KeyboardPage.ALPHA -> {
                if (isLatinAlpha) {
                    rowsSpec.add(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p") to 1f)
                    rowsSpec.add(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l") to 1f)
                    rowsSpec.add(listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL") to 1f)
                } else {
                    if (hindiPage == 0) {
                        rowsSpec.add(listOf("क", "ख", "ग", "घ", "च", "छ", "ज", "झ", "ट", "ठ") to 1f)
                        rowsSpec.add(listOf("त", "थ", "द", "ध", "न", "प", "फ", "ब", "भ", "म") to 1f)
                        rowsSpec.add(listOf("HIMORE", "य", "र", "ल", "व", "श", "स", "ह", "DEL") to 1f)
                    } else {
                        rowsSpec.add(listOf("अ", "आ", "इ", "ई", "उ", "ऊ", "ए", "ऐ", "ओ", "औ") to 1f)
                        rowsSpec.add(listOf("ा", "ि", "ी", "ु", "ू", "े", "ै", "ो", "ौ", "्") to 1f)
                        rowsSpec.add(listOf("HIMORE", "ं", "ँ", "ः", "ड", "ढ", "ष", "क्ष", "DEL") to 1f)
                    }
                }
            }
            KeyboardPage.SYMBOLS_1 -> {
                rowsSpec.add(listOf("@", "#", "₹", "_", "&", "-", "+", "(", ")", "/") to 1f)
                rowsSpec.add(listOf("*", "\"", "'", ":", ";", "!", "?", "=", "~", "%") to 1f)
                rowsSpec.add(listOf("SYM2", "\\", "|", "[", "]", "{", "}", "<", "DEL") to 1f)
            }
            KeyboardPage.SYMBOLS_2 -> {
                rowsSpec.add(listOf("`", "•", "√", "π", "÷", "×", "§", "Δ", "°", "^") to 1f)
                rowsSpec.add(listOf("€", "£", "$", "¢", "¥", "©", "®", "™", "✓", "★") to 1f)
                rowsSpec.add(listOf("SYM1", "♥", "♦", "♪", "→", "←", "↑", "↓", "DEL") to 1f)
            }
            KeyboardPage.NUMERIC -> Unit
        }

        val bottomWeight = 1.02f
        val totalWeight = rowsSpec.sumOf { it.second.toDouble() }.toFloat() + bottomWeight
        val usableH = totalH - topPad - botPad
        var curY = topPad
        var keyIdx = 0

        rowsSpec.forEachIndexed { rIdx, (tokens, weight) ->
            val rh = usableH * (weight / totalWeight)
            val y1 = curY + padY
            val y2 = curY + rh - padY

            val isHomeRowEn = page == KeyboardPage.ALPHA &&
                isLatinAlpha &&
                tokens.size == 9 && tokens.first() == "a"
            val sideInset = if (isHomeRowEn) kwTotal * 0.048f else 0f
            val rowW = kwTotal - sideInset * 2f

            fun tokenUnits(tok: String): Float = when (tok) {
                "SHIFT", "DEL", "SYM1", "SYM2", "HIMORE" -> 1.48f
                else -> 1f
            }

            val totalUnits = tokens.sumOf { tokenUnits(it).toDouble() }.toFloat()
            var curX = kbLeft + sideInset

            tokens.forEach { tok ->
                val kw = rowW * (tokenUnits(tok) / totalUnits)
                val rect = RectF(curX + padX, y1, curX + kw - padX, y2)
                val key = when (tok) {
                    "SHIFT" -> {
                        val lbl = when (shiftState) {
                            ShiftState.OFF -> "⇧"
                            ShiftState.ON -> "⬆"
                            ShiftState.CAPS_LOCK -> "⇪"
                        }
                        KeyDef(rect, lbl, "SHIFT", isSpecial = true, index = keyIdx++)
                    }
                    "HIMORE" -> KeyDef(rect, if (hindiPage == 0) "अआ" else "कख", "HIMORE", isSpecial = true, index = keyIdx++)
                    "DEL" -> KeyDef(rect, "⌫", "DEL", isSpecial = true, index = keyIdx++)
                    "SYM1" -> KeyDef(rect, "?123", "PAGE:SYM1", isSpecial = true, index = keyIdx++)
                    "SYM2" -> KeyDef(rect, "=\\<", "PAGE:SYM2", isSpecial = true, index = keyIdx++)
                    else -> {
                        val disp = if (page == KeyboardPage.ALPHA &&
                            isLatinAlpha &&
                            shiftState != ShiftState.OFF &&
                            tok.length == 1 && tok[0].isLetter()
                        ) tok.uppercase() else tok
                        val alts = alternatesMap[tok.lowercase()]?.let { list ->
                            if (shiftState != ShiftState.OFF) list.map { it.uppercase() } else list
                        } ?: emptyList()
                        val showHint = !settings.showNumberRow && page == KeyboardPage.ALPHA &&
                            isLatinAlpha &&
                            tok in listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
                        val hintText = if (showHint) alts.firstOrNull() else null
                        KeyDef(
                            rect = rect,
                            label = disp,
                            action = "TXT:$disp",
                            hint = hintText,
                            alternates = alts,
                            isSpecial = false,
                            isLetter = page == KeyboardPage.ALPHA && tok.length == 1 && (tok[0].isLetter() || settings.language == KeyboardLang.HINDI),
                            index = keyIdx++
                        )
                    }
                }
                keys.add(key)
                curX += kw
            }
            curY += rh
        }

        // Bottom row (Gboard layout: ?123 | , | 😊 | Space | 🌐 | . | Enter)
        val bTop = curY + padY
        val bBot = totalH - botPad
        val spaceTitle = when (settings.language) {
            KeyboardLang.ENGLISH -> if (settings.englishDialect == EnglishDialect.UK) "English (UK)" else "English (US)"
            KeyboardLang.HINGLISH -> "Hinglish (EN→हि)"
            KeyboardLang.HINDI -> "हिन्दी"
        }
        val bottomSpecs = listOf(
            Triple(if (page == KeyboardPage.ALPHA) "?123" else "ABC", if (page == KeyboardPage.ALPHA) "PAGE:SYM1" else "PAGE:ALPHA", 1.35f),
            Triple(",", "TXT:,", 0.85f),
            Triple("😊", "EMOJI", 0.9f),
            Triple(spaceTitle, "SPACE", 3.65f),
            Triple("🌐", "LANG", 0.85f),
            Triple(if (settings.language == KeyboardLang.HINDI) "।" else ".", if (settings.language == KeyboardLang.HINDI) "TXT:।" else "TXT:.", 0.85f),
            Triple(enterLabel, "ENTER", 1.45f)
        )
        val totalBUnits = bottomSpecs.sumOf { it.third.toDouble() }.toFloat()
        var bx = kbLeft
        bottomSpecs.forEach { (lbl, act, u) ->
            val bw = kwTotal * (u / totalBUnits)
            val rect = RectF(bx + padX, bTop, bx + bw - padX, bBot)
            val alts = when (act) {
                "TXT:." -> alternatesMap["."] ?: emptyList()
                "TXT:," -> alternatesMap[","] ?: emptyList()
                "TXT:।" -> listOf(".", ",", "?", "!")
                else -> emptyList()
            }
            keys.add(
                KeyDef(
                    rect = rect,
                    label = lbl,
                    action = act,
                    alternates = alts,
                    isSpecial = act != "TXT:," && act != "TXT:." && act != "TXT:।",
                    index = keyIdx++
                )
            )
            bx += bw
        }
    }

    private fun buildNumericPad(kb: RectF, padX: Float, padY: Float, topPad: Float, botPad: Float) {
        val grid = listOf(
            listOf("1" to "TXT:1", "2" to "TXT:2", "3" to "TXT:3", "⌫" to "DEL"),
            listOf("4" to "TXT:4", "5" to "TXT:5", "6" to "TXT:6", "-" to "TXT:-"),
            listOf("7" to "TXT:7", "8" to "TXT:8", "9" to "TXT:9", "." to "TXT:."),
            listOf("ABC" to "PAGE:ALPHA", "0" to "TXT:0", "␣" to "SPACE", enterLabel to "ENTER")
        )
        val rh = (kb.height() - topPad - botPad) / 4f
        val cw = kb.width() / 4f
        var idx = 0
        grid.forEachIndexed { r, row ->
            row.forEachIndexed { c, (lbl, act) ->
                val rect = RectF(
                    kb.left + c * cw + padX * 1.4f,
                    topPad + r * rh + padY * 1.3f,
                    kb.left + (c + 1) * cw - padX * 1.4f,
                    topPad + (r + 1) * rh - padY * 1.3f
                )
                keys.add(
                    KeyDef(
                        rect = rect,
                        label = lbl,
                        action = act,
                        alternates = alternatesMap[lbl] ?: emptyList(),
                        isSpecial = act == "DEL" || act == "ENTER" || act == "PAGE:ALPHA" || act == "SPACE",
                        index = idx++
                    )
                )
            }
        }
    }

    private fun keyUniqueId(k: KeyDef): String = "${k.action}_${k.index}"

    private fun spawnSplash(x: Float, y: Float, key: KeyDef? = null, advanceColor: Boolean = true) {
        val now = System.currentTimeMillis()
        lastTapNx = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        lastTapNy = (y / height.coerceAtLeast(1)).coerceIn(0f, 1f)

        if (advanceColor && settings.tapColorShift) {
            targetTapHueShift += settings.tapShiftStep
        }

        val palette = settings.activePalette()
        val splashColor = RainbowColorEngine.keyColor(
            palette = palette,
            waveStyle = settings.waveStyle,
            nx = lastTapNx,
            ny = lastTapNy,
            keyIndex = key?.index ?: Random.nextInt(30),
            timeSec = animTimeSec,
            tapHueShift = targetTapHueShift + 22f,
            distinctKeys = settings.distinctKeyColors,
            lastTapNx = lastTapNx,
            lastTapNy = lastTapNy
        )

        if (key != null) {
            flashes[keyUniqueId(key)] = KeyFlash(keyUniqueId(key), splashColor, now)
        }

        val intensity = settings.splashIntensity
        val maxR = (130f + 70f * intensity) * d
        val dur = when (settings.splashStyle) {
            SplashStyle.WATER_DROP -> 760L
            SplashStyle.WAVE_PULSE -> 820L
            SplashStyle.RAINBOW_RING -> 700L
            SplashStyle.NEON_BURST -> 620L
        }
        ripples.add(SplashRipple(x, y, now, dur, splashColor, maxR, Random.nextFloat() * 100f))
        if (ripples.size > 8) ripples.removeAt(0)

        if (settings.splashStyle == SplashStyle.WAVE_PULSE || settings.splashStyle == SplashStyle.WATER_DROP) {
            val waveMax = width * (if (settings.splashStyle == SplashStyle.WAVE_PULSE) 0.85f else 0.40f)
            neighborWaves.add(NeighborWave(x, y, splashColor, now, waveMax))
            if (neighborWaves.size > 4) neighborWaves.removeAt(0)
        }

        val count = when (settings.splashStyle) {
            SplashStyle.WATER_DROP -> (11 * intensity).toInt().coerceIn(6, 18)
            SplashStyle.WAVE_PULSE -> (8 * intensity).toInt().coerceIn(5, 14)
            SplashStyle.RAINBOW_RING -> (12 * intensity).toInt().coerceIn(6, 18)
            SplashStyle.NEON_BURST -> (14 * intensity).toInt().coerceIn(8, 22)
        }
        val kind = when (settings.splashStyle) {
            SplashStyle.WATER_DROP, SplashStyle.WAVE_PULSE -> 0
            SplashStyle.RAINBOW_RING -> 1
            SplashStyle.NEON_BURST -> 2
        }

        for (i in 0 until count) {
            val ang = (2.0 * PI * i / count) + Random.nextDouble(-0.22, 0.22)
            val spd = (2.2f + Random.nextFloat() * 5.2f * intensity) * d
            val pColor = if (i % 3 == 0) splashColor else RainbowColorEngine.shiftHue(splashColor, (i * 29f) % 360f)
            particles.add(
                WaterParticle(
                    x = x + (cos(ang) * 4f * d).toFloat(),
                    y = y + (sin(ang) * 4f * d).toFloat(),
                    vx = (cos(ang) * spd).toFloat(),
                    vy = (sin(ang) * spd - (if (kind == 0) 2.2f else 0.6f) * d).toFloat(),
                    color = pColor,
                    size = (2.8f + Random.nextFloat() * 3.8f) * d,
                    startMs = now,
                    lifeMs = (500L + Random.nextLong(260L)),
                    kind = if (kind == 2 && i % 2 == 0) 0 else kind
                )
            )
        }
        if (particles.size > 85) {
            repeat(particles.size - 85) { particles.removeAt(0) }
        }
        scheduleNextFrame()
    }

    private fun performFeedback() {
        if (settings.hapticEnabled) {
            val dur = when (settings.hapticStrength) {
                0 -> 10L
                2 -> 28L
                else -> 18L
            }
            val amp = when (settings.hapticStrength) {
                0 -> 60
                2 -> 220
                else -> 130
            }
            runCatching {
                if (vibrator?.hasVibrator() == true) {
                    vibrator.vibrate(VibrationEffect.createOneShot(dur, amp))
                }
            }
        }
        if (settings.soundEnabled) {
            runCatching { audioManager?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.5f) }
        }
    }

    private fun executeKeyAction(action: String) {
        when {
            action.startsWith("TXT:") -> {
                val txt = action.removePrefix("TXT:")
                listener?.onCommitText(txt)
                if (shiftState == ShiftState.ON && txt.length == 1 && txt[0].isLetter()) {
                    shiftState = ShiftState.OFF
                }
            }
            action == "SPACE" -> listener?.onCommitText(" ")
            action == "DEL" -> listener?.onDeleteChar()
            action == "ENTER" -> listener?.onEnter()
            action == "EMOJI" -> listener?.onOpenEmoji()
            action == "SHIFT" -> {
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == ShiftState.CAPS_LOCK -> ShiftState.OFF
                    shiftState == ShiftState.ON && now - lastShiftTapMs < 380L -> ShiftState.CAPS_LOCK
                    shiftState == ShiftState.ON -> ShiftState.OFF
                    else -> ShiftState.ON
                }
                lastShiftTapMs = now
            }
            action == "HIMORE" -> {
                hindiPage = if (hindiPage == 0) 1 else 0
                buildKeys()
                invalidate()
            }
            action == "LANG" -> {
                val vals = KeyboardLang.values()
                val next = vals[(vals.indexOf(settings.language) + 1) % vals.size]
                settings = settings.copy(language = next)
                page = KeyboardPage.ALPHA
                listener?.onToggleLanguage(next)
            }
            action == "PAGE:ALPHA" -> page = KeyboardPage.ALPHA
            action == "PAGE:SYM1" -> page = KeyboardPage.SYMBOLS_1
            action == "PAGE:SYM2" -> page = KeyboardPage.SYMBOLS_2
            action == "ONEHAND:OFF" -> {
                settings = settings.copy(oneHandedMode = OneHandedMode.OFF)
                listener?.onOneHandedChanged(OneHandedMode.OFF)
            }
            action == "ONEHAND:LEFT" -> {
                settings = settings.copy(oneHandedMode = OneHandedMode.LEFT)
                listener?.onOneHandedChanged(OneHandedMode.LEFT)
            }
            action == "ONEHAND:RIGHT" -> {
                settings = settings.copy(oneHandedMode = OneHandedMode.RIGHT)
                listener?.onOneHandedChanged(OneHandedMode.RIGHT)
            }
        }
    }

    private fun findKeyAt(x: Float, y: Float): KeyDef? {
        sideControls.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        keys.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        // Nearest key fallback within a small margin so fast taps on gutters still register.
        val kb = keyboardBounds()
        if (!kb.contains(x, y)) return null
        return keys.minByOrNull { k ->
            val dx = x - k.rect.centerX()
            val dy = y - k.rect.centerY()
            dx * dx + dy * dy
        }?.takeIf { k ->
            abs(x - k.rect.centerX()) <= k.rect.width() * 0.8f &&
                abs(y - k.rect.centerY()) <= k.rect.height() * 0.8f
        }
    }

    private fun showAltPopup(p: ActivePointer, key: KeyDef) {
        if (key.alternates.isEmpty()) return
        p.mode = 4
        p.longPressFired = true
        altPopupKey = key
        altPopupPointerId = p.id
        altPopupRects.clear()
        val cellW = 38f * d
        val cellH = 44f * d
        val totalAltW = key.alternates.size * cellW
        val startX = (key.rect.centerX() - totalAltW / 2f).coerceIn(6f * d, (width - totalAltW - 6f * d).coerceAtLeast(6f * d))
        val topY = (key.rect.top - cellH - 8f * d).coerceAtLeast(2f * d)
        key.alternates.forEachIndexed { idx, _ ->
            altPopupRects.add(RectF(startX + idx * cellW, topY, startX + (idx + 1) * cellW, topY + cellH))
        }
        altPopupIndex = key.alternates.indices.minByOrNull { abs(altPopupRects[it].centerX() - p.curX) } ?: 0
        popupKey = null
        performFeedback()
        scheduleNextFrame()
    }

    private fun dismissAltPopup() {
        altPopupKey = null
        altPopupRects.clear()
        altPopupIndex = -1
        altPopupPointerId = -1
    }

    private fun cancelAllPointers() {
        pointers.values.forEach { p ->
            p.altRunnable?.let { handler.removeCallbacks(it) }
            p.delRunnable?.let { handler.removeCallbacks(it) }
        }
        pointers.clear()
        popupKey = null
        dismissAltPopup()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(actionIndex)
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)
                val hit = findKeyAt(x, y)
                val p = ActivePointer(pid, x, y, x, y, System.currentTimeMillis(), hit)
                pointers[pid] = p

                spawnSplash(x, y, hit, advanceColor = true)
                if (hit != null) {
                    performFeedback()
                    if (!hit.isSpecial && showPopupOverride && settings.keyPopupPreview) {
                        popupKey = hit
                        popupColor = flashes[keyUniqueId(hit)]?.color ?: Color.CYAN
                    }
                    when (hit.action) {
                        "DEL" -> {
                            listener?.onDeleteChar()
                            val delLoop = object : Runnable {
                                override fun run() {
                                    if (pointers[pid]?.mode == 0) {
                                        p.delRepeatCount++
                                        if (p.delRepeatCount > 16) listener?.onDeleteWord()
                                        else listener?.onDeleteChar()
                                        spawnSplash(hit.rect.centerX(), hit.rect.centerY(), hit, advanceColor = true)
                                        handler.postDelayed(this, 68L)
                                    }
                                }
                            }
                            p.delRunnable = delLoop
                            handler.postDelayed(delLoop, 360L)
                        }
                        "SPACE" -> {
                            val alt = Runnable {
                                if (pointers[pid]?.mode == 0) {
                                    p.longPressFired = true
                                    listener?.onSwitchInputMethod()
                                }
                            }
                            p.altRunnable = alt
                            handler.postDelayed(alt, 520L)
                        }
                        else -> {
                            if (hit.alternates.isNotEmpty()) {
                                val alt = Runnable {
                                    if (pointers[pid]?.mode == 0) showAltPopup(p, hit)
                                }
                                p.altRunnable = alt
                                handler.postDelayed(alt, 380L)
                            }
                        }
                    }
                }
                scheduleNextFrame()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val now = System.currentTimeMillis()
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val p = pointers[pid] ?: continue
                    val x = event.getX(i)
                    val y = event.getY(i)
                    p.curX = x
                    p.curY = y
                    val dx = x - p.downX
                    val dy = y - p.downY
                    val key = p.key

                    // 1) Alternate popup selection drag
                    if (p.mode == 4 && altPopupPointerId == pid && altPopupRects.isNotEmpty()) {
                        altPopupIndex = altPopupRects.indices.minByOrNull { abs(altPopupRects[it].centerX() - x) } ?: 0
                        scheduleNextFrame()
                        continue
                    }

                    // 2) Spacebar cursor swipe
                    if (key?.action == "SPACE" && settings.spaceCursorSwipe && abs(dx) > 12f * d) {
                        if (p.mode != 2) {
                            p.mode = 2
                            p.altRunnable?.let { handler.removeCallbacks(it) }
                            p.lastStepX = x
                        }
                        val stepPx = 14f * d
                        val diff = x - p.lastStepX
                        if (abs(diff) >= stepPx) {
                            val steps = (diff / stepPx).toInt()
                            listener?.onMoveCursor(steps)
                            p.lastStepX += steps * stepPx
                            cursorSwipeBadgeText = if (steps > 0) "Cursor ›" else "‹ Cursor"
                            cursorSwipeBadgeUntil = now + 500L
                            if (settings.hapticEnabled) performFeedback()
                        }
                        scheduleNextFrame()
                        continue
                    }

                    // 3) Backspace swipe-left delete word
                    if (key?.action == "DEL" && settings.swipeDeleteWord && dx < -22f * d) {
                        if (p.mode != 3) {
                            p.mode = 3
                            p.delRunnable?.let { handler.removeCallbacks(it) }
                            p.lastStepX = x
                        }
                        val stepPx = 30f * d
                        if (p.lastStepX - x >= stepPx) {
                            listener?.onDeleteWord()
                            p.lastStepX -= stepPx
                            spawnSplash(x, y, key, advanceColor = true)
                            performFeedback()
                        }
                        scheduleNextFrame()
                        continue
                    }

                    // 4) Cancel long-press if user moved away
                    if (p.mode == 0 && hypot(dx, dy) > 16f * d) {
                        p.altRunnable?.let { handler.removeCallbacks(it) }
                    }

                    // 5) Glide typing across letter keys (English + Hinglish!)
                    if (settings.glideTyping &&
                        page == KeyboardPage.ALPHA &&
                        settings.language != KeyboardLang.HINDI &&
                        key?.isLetter == true &&
                        (p.mode == 1 || hypot(dx, dy) > 22f * d)
                    ) {
                        if (p.mode != 1) {
                            p.mode = 1
                            popupKey = null
                            p.altRunnable?.let { handler.removeCallbacks(it) }
                            val firstChar = key.label.lowercase().firstOrNull()
                            if (firstChar != null && firstChar.isLetter()) {
                                p.glideChars.append(firstChar)
                                p.lastGlideChar = firstChar
                            }
                        }
                        glideTrail.add(TrailPoint(x, y, now, (targetTapHueShift + now * 0.25f) % 360f))
                        if (glideTrail.size > 60) glideTrail.removeAt(0)
                        val over = findKeyAt(x, y)
                        if (over != null && over.isLetter) {
                            val ch = over.label.lowercase().firstOrNull()
                            if (ch != null && ch.isLetter() && ch != p.lastGlideChar) {
                                p.glideChars.append(ch)
                                p.lastGlideChar = ch
                                flashes[keyUniqueId(over)] = KeyFlash(
                                    keyUniqueId(over),
                                    RainbowColorEngine.hsvToColor((targetTapHueShift + p.glideChars.length * 32f) % 360f, 0.9f, 1f),
                                    now
                                )
                            }
                        }
                        scheduleNextFrame()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(actionIndex)
                val p = pointers.remove(pid) ?: return true
                p.altRunnable?.let { handler.removeCallbacks(it) }
                p.delRunnable?.let { handler.removeCallbacks(it) }
                if (pointers.isEmpty()) popupKey = null

                when (p.mode) {
                    4 -> {
                        val key = altPopupKey
                        if (key != null && altPopupIndex in key.alternates.indices) {
                            val chosen = key.alternates[altPopupIndex]
                            listener?.onCommitText(chosen)
                            if (shiftState == ShiftState.ON && chosen.length == 1 && chosen[0].isLetter()) {
                                shiftState = ShiftState.OFF
                            }
                        }
                        dismissAltPopup()
                    }
                    1 -> {
                        val visited = p.glideChars.toString()
                        if (visited.length >= 2) {
                            listener?.onGlideWord(visited)
                        } else if (p.key != null) {
                            executeKeyAction(p.key!!.action)
                        }
                    }
                    2, 3 -> Unit // Already handled continuously during drag
                    else -> {
                        val key = p.key
                        if (key != null && !p.longPressFired && key.action != "DEL") {
                            executeKeyAction(key.action)
                        }
                    }
                }
                scheduleNextFrame()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelAllPointers()
                scheduleNextFrame()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun scheduleNextFrame() {
        if (!loopScheduled && isShown) {
            loopScheduled = true
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(canvas: Canvas) {
        loopScheduled = false
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val now = System.currentTimeMillis()
        val dtSec = ((now - lastFrameMs).coerceIn(0L, 64L)) / 1000f
        lastFrameMs = now
        animTimeSec += dtSec * settings.waveSpeed

        // Exponentially ease tap hue shift so continuous clicking cascades smoothly.
        val shiftDelta = targetTapHueShift - displayedTapHueShift
        val shiftAnimating = abs(shiftDelta) > 0.25f
        if (shiftAnimating) {
            displayedTapHueShift += shiftDelta * (dtSec * 11f).coerceAtMost(1f)
        } else {
            displayedTapHueShift = targetTapHueShift
        }

        val palette = settings.activePalette()
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Wavy animated rainbow background
        drawWavyBackground(canvas, w, h, palette)

        // 2. Keys (each key has its own distinct color + wave pulse + liquid splash flash)
        val radius = settings.keyCornerRadiusDp * d
        val allKeys = if (sideControls.isEmpty()) keys else keys + sideControls
        for (k in allKeys) {
            drawKey(canvas, k, w, h, palette, radius, now)
        }

        // 3. Water splash fills & undulating concentric ripples
        val hasRipples = drawRipples(canvas, now)

        // 4. Water droplets / sparkles / neon streaks
        val hasParticles = drawParticles(canvas, now, dtSec)

        // 5. Glide typing rainbow ribbon trail
        val hasTrail = drawGlideTrail(canvas, now)

        // 6. Floating magnified key preview popup
        drawKeyPopup(canvas, w, radius)

        // 7. Long-press alternates strip
        drawAltPopup(canvas, palette)

        // 8. Spacebar cursor swipe badge
        if (cursorSwipeBadgeText != null && now < cursorSwipeBadgeUntil) {
            val badgeW = 92f * d
            val badgeH = 28f * d
            tempRect.set((w - badgeW) / 2f, 6f * d, (w + badgeW) / 2f, 6f * d + badgeH)
            popupPaint.shader = null
            popupPaint.color = 0xE614182E.toInt()
            canvas.drawRoundRect(tempRect, 14f * d, 14f * d, popupPaint)
            rimPaint.color = RainbowColorEngine.hsvToColor(displayedTapHueShift % 360f, 0.9f, 1f)
            rimPaint.strokeWidth = 1.4f * d
            canvas.drawRoundRect(tempRect, 14f * d, 14f * d, rimPaint)
            txtPaint.color = Color.WHITE
            txtPaint.textSize = 12f * d
            val fm = txtPaint.fontMetrics
            canvas.drawText(cursorSwipeBadgeText!!, tempRect.centerX(), tempRect.centerY() - (fm.ascent + fm.descent) / 2f, txtPaint)
        }

        // Clean expired neighbor waves & flashes
        neighborWaves.removeAll { (now - it.startMs) > 900L }
        val fi = flashes.iterator()
        while (fi.hasNext()) {
            if ((now - fi.next().value.startMs) > 460L) fi.remove()
        }

        val needsNextFrame = settings.waveSpeed > 0.01f ||
            hasRipples || hasParticles || hasTrail || shiftAnimating ||
            flashes.isNotEmpty() || neighborWaves.isNotEmpty() ||
            (cursorSwipeBadgeText != null && now < cursorSwipeBadgeUntil)

        if (isShown && needsNextFrame) {
            scheduleNextFrame()
        }
    }

    private fun drawWavyBackground(canvas: Canvas, w: Float, h: Float, palette: IntArray) {
        val deepBase = settings.theme.bgBase
        val cA = RainbowColorEngine.vividShade(
            RainbowColorEngine.shiftHue(RainbowColorEngine.samplePalette(palette, animTimeSec * 0.08f), displayedTapHueShift),
            0f, 0.24f, satFloor = 0.85f
        )
        val cB = RainbowColorEngine.vividShade(
            RainbowColorEngine.shiftHue(RainbowColorEngine.samplePalette(palette, animTimeSec * 0.08f + 0.52f), displayedTapHueShift),
            0f, 0.22f, satFloor = 0.85f
        )
        bgPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(cA, deepBase, cB), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Ambient floating neon bokeh orbs behind keys for lush depth.
        for (i in 0..2) {
            val ox = w * (0.2f + 0.3f * i) + sin(animTimeSec * (0.55 + i * 0.2) + i * 2.1).toFloat() * w * 0.11f
            val oy = h * (0.28f + 0.22f * i) + cos(animTimeSec * (0.45 + i * 0.18) + i * 1.4).toFloat() * h * 0.12f
            val orbR = w * (0.24f + i * 0.04f)
            val orbCol = RainbowColorEngine.shiftHue(RainbowColorEngine.samplePalette(palette, animTimeSec * 0.11f + i * 0.33f), displayedTapHueShift)
            orbPaint.shader = RadialGradient(
                ox, oy, orbR,
                intArrayOf(RainbowColorEngine.withAlpha(orbCol, 56), RainbowColorEngine.withAlpha(orbCol, 0)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(ox, oy, orbR, orbPaint)
        }

        // Three flowing liquid-aurora wave ribbons with luminous crest edges.
        for (layer in 0..2) {
            waveRibbonPath.reset()
            val baseY = h * (0.28f + layer * 0.26f)
            val amp = h * (0.11f - layer * 0.015f)
            val freq = 2.0f + layer * 0.55f
            val speed = (if (layer % 2 == 0) 1.35f else -1.1f) + layer * 0.18f
            val steps = 26

            val rc1 = RainbowColorEngine.withAlpha(
                RainbowColorEngine.shiftHue(RainbowColorEngine.samplePalette(palette, animTimeSec * 0.13f + layer * 0.28f), displayedTapHueShift),
                44 + layer * 10
            )
            val rc2 = RainbowColorEngine.withAlpha(
                RainbowColorEngine.shiftHue(RainbowColorEngine.samplePalette(palette, animTimeSec * 0.13f + layer * 0.28f + 0.45f), displayedTapHueShift),
                18
            )

            // Draw glowing crest line first along the wave contour.
            waveRibbonPath.moveTo(0f, baseY + sin(animTimeSec * speed + layer * 1.8).toFloat() * amp)
            for (s in 1..steps) {
                val fx = s.toFloat() / steps
                val px = fx * w
                val py = baseY + sin(fx * PI * freq + animTimeSec * speed + layer * 1.8).toFloat() * amp
                waveRibbonPath.lineTo(px, py)
            }
            waveCrestPaint.strokeWidth = (1.6f * d)
            waveCrestPaint.color = RainbowColorEngine.withAlpha(rc1, 88)
            canvas.drawPath(waveRibbonPath, waveCrestPaint)

            // Close downward to fill ribbon softly.
            waveRibbonPath.lineTo(w, h)
            waveRibbonPath.lineTo(0f, h)
            waveRibbonPath.close()
            waveRibbonPaint.shader = LinearGradient(0f, baseY - amp, w, h, rc1, rc2, Shader.TileMode.CLAMP)
            canvas.drawPath(waveRibbonPath, waveRibbonPaint)
        }

        // Theme-specific live atmospheric effects (Fire flames/embers, Space stars/meteors, Matrix, Sakura, Snow, Bubbles, Lava)!
        when (settings.theme.bgEffect) {
            BgEffect.FIRE, BgEffect.LAVA -> {
                val t = animTimeSec * 2.2f
                // Rising flickering flame tongues along bottom edge
                waveRibbonPath.reset()
                waveRibbonPath.moveTo(0f, h)
                val segs = 28
                for (s in 0..segs) {
                    val fx = s.toFloat() / segs
                    val flicker = sin(fx * 19f + t * 2.7f).toFloat() * 0.5f +
                        cos(fx * 31f - t * 3.8f).toFloat() * 0.35f
                    val flameH = h * (if (settings.theme.bgEffect == BgEffect.FIRE) 0.42f else 0.30f) + flicker * h * 0.14f
                    waveRibbonPath.lineTo(fx * w, h - flameH)
                }
                waveRibbonPath.lineTo(w, h)
                waveRibbonPath.close()
                waveRibbonPaint.shader = LinearGradient(
                    0f, h * 0.45f, 0f, h,
                    if (settings.theme.bgEffect == BgEffect.FIRE) 0x00FF1700 else 0x00D50000,
                    if (settings.theme.bgEffect == BgEffect.FIRE) 0xCCFF6D00.toInt() else 0xBBFF3D00.toInt(),
                    Shader.TileMode.CLAMP
                )
                canvas.drawPath(waveRibbonPath, waveRibbonPaint)

                // Rising glowing fire embers & sparks
                for (i in 0 until 28) {
                    val prog = ((animTimeSec * (0.28f + ambientSeeds2[i] * 0.35f) + ambientSeeds[i]) % 1f + 1f) % 1f
                    val ex = ambientSeeds3[i] * w + sin(t + i * 1.9f).toFloat() * 14f * d
                    val ey = h * (1f - prog)
                    val er = (1.6f + ambientSeeds2[i] * 3.2f) * d * (1f - prog * 0.6f)
                    val col = if (i % 3 == 0) 0xFFFFEA00.toInt() else if (i % 2 == 0) 0xFFFF6D00.toInt() else 0xFFFF1700.toInt()
                    orbPaint.shader = null
                    orbPaint.color = RainbowColorEngine.withAlpha(col, ((1f - prog) * 235f).toInt().coerceIn(0, 255))
                    canvas.drawCircle(ex, ey, er, orbPaint)
                }
            }
            BgEffect.SPACE -> {
                // Twinkling cosmic starfield
                for (i in 0 until 36) {
                    val sx = ambientSeeds[i] * w
                    val sy = ambientSeeds2[i] * h
                    val twinkle = 0.35f + 0.65f * ((sin(animTimeSec * (2.2f + ambientSeeds3[i] * 3f) + i) + 1f) * 0.5f)
                    val sr = (0.9f + ambientSeeds3[i] * 2.1f) * d
                    orbPaint.shader = null
                    orbPaint.color = RainbowColorEngine.withAlpha(
                        if (i % 5 == 0) 0xFF80D8FF.toInt() else if (i % 7 == 0) 0xFFFFD54F.toInt() else Color.WHITE,
                        (twinkle * 230f).toInt().coerceIn(0, 255)
                    )
                    canvas.drawCircle(sx, sy, sr, orbPaint)
                }
                // Occasional diagonal shooting meteor streaking across the galaxy!
                val mp = (animTimeSec * 0.34f) % 1f
                if (mp < 0.28f) {
                    val k = mp / 0.28f
                    val mx = w * (0.15f + k * 0.78f)
                    val my = h * (0.05f + k * 0.62f)
                    waveCrestPaint.strokeWidth = 2.2f * d
                    waveCrestPaint.color = RainbowColorEngine.withAlpha(0xFFFFFFFF.toInt(), ((1f - k) * 220f).toInt().coerceIn(0, 255))
                    canvas.drawLine(mx, my, mx - 58f * d, my - 32f * d, waveCrestPaint)
                }
            }
            BgEffect.MATRIX -> {
                txtPaint.textSize = 11f * d
                for (i in 0 until 20) {
                    val colX = (i + 0.5f) * (w / 20f)
                    val fall = ((animTimeSec * (0.35f + ambientSeeds2[i] * 0.4f) + ambientSeeds[i]) % 1f + 1f) % 1f
                    val headY = fall * (h + 60f * d) - 30f * d
                    for (tIdx in 0..4) {
                        val cy = headY - tIdx * 16f * d
                        if (cy < 0f || cy > h) continue
                        val ch = if ((i + tIdx + (animTimeSec * 4).toInt()) % 2 == 0) "1" else "0"
                        txtPaint.color = if (tIdx == 0) 0xFFE8FFE8.toInt()
                        else RainbowColorEngine.withAlpha(0xFF00E676.toInt(), (185 - tIdx * 36).coerceIn(20, 200))
                        canvas.drawText(ch, colX, cy, txtPaint)
                    }
                }
            }
            BgEffect.SAKURA -> {
                for (i in 0 until 18) {
                    val prog = ((animTimeSec * (0.16f + ambientSeeds2[i] * 0.14f) + ambientSeeds[i]) % 1f + 1f) % 1f
                    val px = ((ambientSeeds3[i] * w) + prog * 70f * d + sin(animTimeSec * 1.8f + i).toFloat() * 14f * d) % w
                    val py = prog * h
                    orbPaint.shader = null
                    orbPaint.color = RainbowColorEngine.withAlpha(0xFFFF80AB.toInt(), 175)
                    canvas.save()
                    canvas.rotate(animTimeSec * 45f + i * 27f, px, py)
                    tempRect.set(px - 4.5f * d, py - 2.4f * d, px + 4.5f * d, py + 2.4f * d)
                    canvas.drawOval(tempRect, orbPaint)
                    canvas.restore()
                }
            }
            BgEffect.SNOW -> {
                for (i in 0 until 26) {
                    val prog = ((animTimeSec * (0.14f + ambientSeeds2[i] * 0.14f) + ambientSeeds[i]) % 1f + 1f) % 1f
                    val sx = ambientSeeds3[i] * w + sin(animTimeSec * 1.4f + i * 1.7f).toFloat() * 10f * d
                    val sy = prog * h
                    val sr = (1.6f + ambientSeeds2[i] * 2.4f) * d
                    orbPaint.shader = null
                    orbPaint.color = RainbowColorEngine.withAlpha(0xFFE1F5FE.toInt(), 185)
                    canvas.drawCircle(sx, sy, sr, orbPaint)
                }
            }
            BgEffect.BUBBLES -> {
                for (i in 0 until 16) {
                    val prog = ((animTimeSec * (0.16f + ambientSeeds2[i] * 0.18f) + ambientSeeds[i]) % 1f + 1f) % 1f
                    val bx = ambientSeeds3[i] * w + sin(animTimeSec * 1.2f + i).toFloat() * 12f * d
                    val by = h * (1f - prog)
                    val br = (4f + ambientSeeds2[i] * 8f) * d
                    waveCrestPaint.strokeWidth = 1.2f * d
                    waveCrestPaint.color = RainbowColorEngine.withAlpha(Color.WHITE, 90)
                    canvas.drawCircle(bx, by, br, waveCrestPaint)
                    orbPaint.shader = null
                    orbPaint.color = RainbowColorEngine.withAlpha(Color.WHITE, 110)
                    canvas.drawCircle(bx - br * 0.35f, by - br * 0.35f, br * 0.22f, orbPaint)
                }
            }
            BgEffect.WAVES -> Unit
        }
    }

    private fun drawKey(
        canvas: Canvas,
        k: KeyDef,
        w: Float,
        h: Float,
        palette: IntArray,
        radius: Float,
        now: Long
    ) {
        val nx = (k.rect.centerX() / w).coerceIn(0f, 1f)
        val ny = (k.rect.centerY() / h).coerceIn(0f, 1f)
        var baseColor = RainbowColorEngine.keyColor(
            palette = palette,
            waveStyle = settings.waveStyle,
            nx = nx,
            ny = ny,
            keyIndex = k.index,
            timeSec = animTimeSec,
            tapHueShift = displayedTapHueShift,
            distinctKeys = settings.distinctKeyColors,
            lastTapNx = lastTapNx,
            lastTapNy = lastTapNy
        )

        // Apply propagating color wave pulse from recent clicks on neighboring keys!
        var waveBoost = 0f
        for (nw in neighborWaves) {
            val age = (now - nw.startMs) / 760f
            if (age < 1f) {
                val dist = hypot(k.rect.centerX() - nw.x, k.rect.centerY() - nw.y)
                val front = nw.maxDist * age
                val band = 68f * d
                val proximity = (1f - abs(dist - front) / band).coerceIn(0f, 1f)
                if (proximity > 0f) {
                    val strength = proximity * (1f - age)
                    baseColor = RainbowColorEngine.lerpColor(baseColor, nw.color, strength * 0.65f)
                    waveBoost = maxOf(waveBoost, strength)
                }
            }
        }

        val id = keyUniqueId(k)
        val flash = flashes[id]
        val flashAge = if (flash != null) ((now - flash.startMs) / 440f).coerceIn(0f, 1f) else 1f
        val flashStrength = if (flash != null && flashAge < 1f) (1f - flashAge) * (1f - flashAge) else 0f
        if (flash != null && flashStrength > 0f) {
            baseColor = RainbowColorEngine.lerpColor(baseColor, flash.color, flashStrength * 0.85f)
        }

        // Tactile spring bounce on pressed key + tiny wave lift
        val isPressed = pointers.values.any { it.key?.index == k.index && it.mode == 0 }
        val scale = when {
            isPressed -> 0.92f
            flashStrength > 0.4f -> 1f + (flashStrength - 0.4f) * 0.08f
            waveBoost > 0.05f -> 1f + waveBoost * 0.035f
            else -> 1f
        }

        canvas.save()
        if (scale != 1f) {
            canvas.scale(scale, scale, k.rect.centerX(), k.rect.centerY())
        }
        tempRect.set(k.rect)

        val capsActive = k.action == "SHIFT" && shiftState != ShiftState.OFF
        val isActionKey = k.action == "ENTER"
        val isSpace = k.action == "SPACE"
        val isMutedSpecial = k.isSpecial && !isActionKey && !capsActive && !isSpace
        val r = min(radius, min(tempRect.width(), tempRect.height()) * 0.44f)

        val labelColor: Int
        when (settings.keyColorMode) {
            KeyColorMode.DISTINCT_FILL -> {
                if (isMutedSpecial) {
                    // Sleek obsidian-glass utility keycap with glowing rainbow rim -> instant pro hierarchy!
                    shadowPaint.color = 0xAA000000.toInt()
                    canvas.drawRoundRect(tempRect.left, tempRect.top + 2.6f * d, tempRect.right, tempRect.bottom + 2.6f * d, r, r, shadowPaint)

                    val darkTop = RainbowColorEngine.withAlpha(RainbowColorEngine.lerpColor(0xFF171B34.toInt(), baseColor, if (isPressed) 0.58f else 0.22f), 232)
                    val darkBot = RainbowColorEngine.withAlpha(RainbowColorEngine.lerpColor(0xFF0B0E20.toInt(), baseColor, if (isPressed) 0.42f else 0.14f), 245)
                    keyPaint.shader = LinearGradient(tempRect.left, tempRect.top, tempRect.left, tempRect.bottom, darkTop, darkBot, Shader.TileMode.CLAMP)
                    canvas.drawRoundRect(tempRect, r, r, keyPaint)

                    rimPaint.color = RainbowColorEngine.withAlpha(if (isPressed) Color.WHITE else baseColor, if (isPressed) 255 else 188)
                    rimPaint.strokeWidth = (if (isPressed) 1.9f else 1.25f) * d
                    canvas.drawRoundRect(tempRect, r, r, rimPaint)
                    labelColor = Color.WHITE
                } else {
                    // Sculpted 3D liquid-glass rainbow keycap (vivid hue-shift prevents muddy brown shading!).
                    val lipCol = RainbowColorEngine.withAlpha(RainbowColorEngine.vividShade(baseColor, 14f, 0.42f, satFloor = 0.85f), 235)
                    shadowPaint.color = lipCol
                    canvas.drawRoundRect(tempRect.left, tempRect.top + 3.0f * d, tempRect.right, tempRect.bottom + 2.4f * d, r, r, shadowPaint)

                    // Outer soft neon bloom on press, flash, or wave pulse.
                    if (isPressed || flashStrength > 0.15f || waveBoost > 0.22f || isActionKey) {
                        val glowA = (if (isActionKey) 62 else 0) + (flashStrength * 110).toInt() + (waveBoost * 70).toInt()
                        haloPaint.color = RainbowColorEngine.withAlpha(baseColor, glowA.coerceIn(0, 185))
                        haloPaint.strokeWidth = (4.8f + flashStrength * 2.5f) * d
                        canvas.drawRoundRect(tempRect, r, r, haloPaint)
                    }

                    val topCol = RainbowColorEngine.vividShade(baseColor, -12f, if (isPressed || capsActive) 1.12f else 1.0f, satFloor = 0.80f)
                    val botCol = RainbowColorEngine.vividShade(baseColor, +16f, if (isSpace) 0.66f else 0.78f, satFloor = 0.85f)
                    keyPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.right, tempRect.bottom,
                        RainbowColorEngine.withAlpha(topCol, if (isSpace) 210 else 238),
                        RainbowColorEngine.withAlpha(botCol, if (isSpace) 225 else 246),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(tempRect, r, r, keyPaint)

                    // Top crystal specular sheen.
                    val glossH = tempRect.height() * 0.40f
                    glossPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.top + glossH,
                        0x5AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(
                        tempRect.left + 1.8f * d, tempRect.top + 1.4f * d,
                        tempRect.right - 1.8f * d, tempRect.top + glossH,
                        r * 0.78f, r * 0.78f, glossPaint
                    )

                    // Subtle glowing rim bevel.
                    rimPaint.color = if (isPressed || flashStrength > 0.3f || waveBoost > 0.35f) {
                        RainbowColorEngine.withAlpha(Color.WHITE, (185 + 70 * maxOf(flashStrength, waveBoost)).toInt().coerceIn(0, 255))
                    } else {
                        0x66FFFFFF
                    }
                    rimPaint.strokeWidth = (if (isPressed || flashStrength > 0.3f) 1.9f else 1.0f) * d
                    canvas.drawRoundRect(tempRect, r, r, rimPaint)
                    labelColor = RainbowColorEngine.contrastTextColor(RainbowColorEngine.lerpColor(topCol, botCol, 0.5f))
                }
            }

            KeyColorMode.GLOW_GLASS -> {
                shadowPaint.color = 0x99000000.toInt()
                canvas.drawRoundRect(tempRect.left, tempRect.top + 2.4f * d, tempRect.right, tempRect.bottom + 2.4f * d, r, r, shadowPaint)

                keyPaint.shader = null
                val tintAlpha = (if (isMutedSpecial) 46 else 86) + (flashStrength * 115).toInt() + (waveBoost * 58).toInt()
                keyPaint.color = RainbowColorEngine.withAlpha(0xFF0A0D1E.toInt(), 218)
                canvas.drawRoundRect(tempRect, r, r, keyPaint)
                keyPaint.color = RainbowColorEngine.withAlpha(baseColor, tintAlpha.coerceIn(0, 235))
                canvas.drawRoundRect(tempRect, r, r, keyPaint)

                haloPaint.color = RainbowColorEngine.withAlpha(baseColor, (44 + flashStrength * 110 + waveBoost * 75).toInt().coerceIn(0, 175))
                haloPaint.strokeWidth = 3.8f * d
                canvas.drawRoundRect(tempRect, r, r, haloPaint)

                rimPaint.color = RainbowColorEngine.withAlpha(
                    if (isPressed) Color.WHITE else baseColor,
                    (195 + (flashStrength * 60) + (waveBoost * 50)).toInt().coerceIn(0, 255)
                )
                rimPaint.strokeWidth = (1.5f + flashStrength * 0.9f + waveBoost * 0.5f) * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                labelColor = Color.WHITE
            }

            KeyColorMode.NEON_OUTLINE -> {
                keyPaint.shader = null
                keyPaint.color = if (isPressed || flashStrength > 0.35f) {
                    RainbowColorEngine.withAlpha(baseColor, (125 + flashStrength * 115).toInt().coerceIn(0, 240))
                } else {
                    0xDC060711.toInt()
                }
                canvas.drawRoundRect(tempRect, r, r, keyPaint)
                haloPaint.color = RainbowColorEngine.withAlpha(baseColor, (90 + waveBoost * 105 + flashStrength * 120).toInt().coerceIn(0, 225))
                haloPaint.strokeWidth = (4.6f + flashStrength * 2.2f) * d
                canvas.drawRoundRect(tempRect, r, r, haloPaint)
                rimPaint.color = if (isPressed) Color.WHITE else RainbowColorEngine.withAlpha(baseColor, 250)
                rimPaint.strokeWidth = 1.65f * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                labelColor = if (isPressed) Color.WHITE else RainbowColorEngine.lerpColor(baseColor, Color.WHITE, 0.48f)
            }
        }

        // Sleek glowing wave bar accent on the spacebar (zero per-frame list allocations)
        if (isSpace) {
            val barW = tempRect.width() * 0.46f
            val barY = tempRect.bottom - 5.5f * d
            keyPaint.shader = LinearGradient(
                tempRect.centerX() - barW / 2f, barY, tempRect.centerX() + barW / 2f, barY,
                RainbowColorEngine.shiftHue(palette[0], displayedTapHueShift),
                RainbowColorEngine.shiftHue(palette[palette.size / 2], displayedTapHueShift),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                tempRect.centerX() - barW / 2f, barY - 1.4f * d,
                tempRect.centerX() + barW / 2f, barY + 1.4f * d,
                2f * d, 2f * d, keyPaint
            )
        }

        // Caps lock glowing LED bar
        if (k.action == "SHIFT" && shiftState == ShiftState.CAPS_LOCK) {
            val dotW = tempRect.width() * 0.36f
            keyPaint.shader = null
            keyPaint.color = Color.WHITE
            canvas.drawRoundRect(
                tempRect.centerX() - dotW / 2f, tempRect.bottom - 6.2f * d,
                tempRect.centerX() + dotW / 2f, tempRect.bottom - 3.4f * d,
                2f * d, 2f * d, keyPaint
            )
        }

        // Crisp custom vector icons for utility keys (never muddy platform emoji!).
        val iconR = min(tempRect.width(), tempRect.height()) * 0.24f
        when {
            k.action == "LANG" -> drawGlobeIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR, labelColor)
            k.action == "EMOJI" -> drawSmileyIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR, labelColor)
            k.action == "SHIFT" -> drawShiftIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR, labelColor, shiftState != ShiftState.OFF)
            k.action == "DEL" -> drawBackspaceIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR * 1.15f, labelColor)
            k.action == "ENTER" && k.label == "↵" -> drawEnterIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR * 1.1f, labelColor)
            else -> {
                val textSizeDp = when {
                    k.action == "SPACE" -> 11.5f
                    k.label.length >= 4 -> 11.5f
                    k.label.length >= 2 -> 13.5f
                    k.rect.height() < 36f * d -> 15.5f
                    else -> 18.8f
                }
                txtPaint.textSize = textSizeDp * d
                val fm = txtPaint.fontMetrics
                val baseline = tempRect.centerY() - (fm.ascent + fm.descent) / 2f
                if (labelColor == Color.WHITE) {
                    txtPaint.color = 0x66000000
                    canvas.drawText(k.label, tempRect.centerX(), baseline + 1.0f * d, txtPaint)
                }
                txtPaint.color = if (k.action == "SPACE") RainbowColorEngine.withAlpha(labelColor, 232) else labelColor
                canvas.drawText(k.label, tempRect.centerX(), baseline, txtPaint)
            }
        }

        // Subtle top-right number/alternate hint when number row is hidden
        if (k.hint != null) {
            hintPaint.textSize = 9.5f * d
            hintPaint.color = RainbowColorEngine.withAlpha(labelColor, 175)
            canvas.drawText(k.hint, tempRect.right - 4f * d, tempRect.top + 10.5f * d, hintPaint)
        }
        canvas.restore()
    }

    private fun drawGlobeIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        rimPaint.strokeWidth = 1.6f * d
        rimPaint.color = if (color == Color.WHITE) 0x77000000 else 0x44FFFFFF
        canvas.drawCircle(cx, cy + 0.9f * d, r, rimPaint)
        rimPaint.color = color
        canvas.drawCircle(cx, cy, r, rimPaint)
        tempRect.set(cx - r * 0.46f, cy - r, cx + r * 0.46f, cy + r)
        canvas.drawOval(tempRect, rimPaint)
        canvas.drawLine(cx - r, cy, cx + r, cy, rimPaint)
        canvas.drawLine(cx - r * 0.85f, cy - r * 0.48f, cx + r * 0.85f, cy - r * 0.48f, rimPaint)
        canvas.drawLine(cx - r * 0.85f, cy + r * 0.48f, cx + r * 0.85f, cy + r * 0.48f, rimPaint)
    }

    private fun drawSmileyIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = 1.7f * d
        iconPaint.color = color
        canvas.drawCircle(cx, cy, r, iconPaint)
        tempRect.set(cx - r * 0.56f, cy - r * 0.52f, cx + r * 0.56f, cy + r * 0.54f)
        canvas.drawArc(tempRect, 20f, 140f, false, iconPaint)
        iconPaint.style = Paint.Style.FILL
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.24f, r * 0.13f, iconPaint)
        canvas.drawCircle(cx + r * 0.34f, cy - r * 0.24f, r * 0.13f, iconPaint)
    }

    private fun drawShiftIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int, filled: Boolean) {
        iconPath.reset()
        iconPath.moveTo(cx, cy - r)
        iconPath.lineTo(cx + r * 0.96f, cy + r * 0.08f)
        iconPath.lineTo(cx + r * 0.42f, cy + r * 0.08f)
        iconPath.lineTo(cx + r * 0.42f, cy + r * 0.85f)
        iconPath.lineTo(cx - r * 0.42f, cy + r * 0.85f)
        iconPath.lineTo(cx - r * 0.42f, cy + r * 0.08f)
        iconPath.lineTo(cx - r * 0.96f, cy + r * 0.08f)
        iconPath.close()
        iconPaint.color = color
        iconPaint.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        iconPaint.strokeWidth = 1.8f * d
        canvas.drawPath(iconPath, iconPaint)
    }

    private fun drawBackspaceIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        iconPath.reset()
        iconPath.moveTo(cx - r * 1.0f, cy)
        iconPath.lineTo(cx - r * 0.42f, cy - r * 0.68f)
        iconPath.lineTo(cx + r * 0.96f, cy - r * 0.68f)
        iconPath.lineTo(cx + r * 0.96f, cy + r * 0.68f)
        iconPath.lineTo(cx - r * 0.42f, cy + r * 0.68f)
        iconPath.close()
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = 1.75f * d
        iconPaint.color = color
        canvas.drawPath(iconPath, iconPaint)
        val xr = r * 0.28f
        val xx = cx + r * 0.22f
        canvas.drawLine(xx - xr, cy - xr, xx + xr, cy + xr, iconPaint)
        canvas.drawLine(xx + xr, cy - xr, xx - xr, cy + xr, iconPaint)
    }

    private fun drawEnterIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        iconPaint.style = Paint.Style.STROKE
        iconPaint.strokeWidth = 2.0f * d
        iconPaint.color = color
        iconPath.reset()
        iconPath.moveTo(cx + r * 0.85f, cy - r * 0.55f)
        iconPath.lineTo(cx + r * 0.85f, cy + r * 0.2f)
        iconPath.lineTo(cx - r * 0.72f, cy + r * 0.2f)
        canvas.drawPath(iconPath, iconPaint)
        iconPath.reset()
        iconPath.moveTo(cx - r * 0.34f, cy - r * 0.22f)
        iconPath.lineTo(cx - r * 0.8f, cy + r * 0.2f)
        iconPath.lineTo(cx - r * 0.34f, cy + r * 0.62f)
        canvas.drawPath(iconPath, iconPaint)
    }

    private fun drawRipples(canvas: Canvas, now: Long): Boolean {
        val it = ripples.iterator()
        var active = false
        while (it.hasNext()) {
            val rp = it.next()
            val age = (now - rp.startMs).toFloat() / rp.durationMs
            if (age >= 1f) {
                it.remove()
                continue
            }
            active = true
            val eased = 1f - (1f - age) * (1f - age) * (1f - age)
            val intensity = settings.splashIntensity

            // Liquid translucent splash pool at the tap point.
            val fillR = rp.maxRadius * 0.62f * eased
            if (fillR > 2f) {
                val fillA = ((1f - age) * 115f * intensity).toInt().coerceIn(0, 160)
                splashFillPaint.shader = RadialGradient(
                    rp.x, rp.y, fillR,
                    intArrayOf(
                        RainbowColorEngine.withAlpha(Color.WHITE, (fillA * 0.7f).toInt()),
                        RainbowColorEngine.withAlpha(rp.baseColor, fillA),
                        RainbowColorEngine.withAlpha(rp.baseColor, 0)
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(rp.x, rp.y, fillR, splashFillPaint)
            }

            // Concentric undulating water ripples / rainbow rings.
            val ringCount = if (settings.splashStyle == SplashStyle.RAINBOW_RING) 4 else 3
            val wobbleAmp = when (settings.splashStyle) {
                SplashStyle.WATER_DROP -> 3.8f * d * (1f - age) * intensity
                SplashStyle.WAVE_PULSE -> 2.8f * d * (1f - age) * intensity
                else -> 0f
            }
            for (ring in 0 until ringCount) {
                val prog = ((age - ring * 0.11f) / (1f - ring * 0.08f)).coerceIn(0f, 1f)
                if (prog <= 0f) continue
                val ringEase = 1f - (1f - prog) * (1f - prog)
                val rad = rp.maxRadius * ringEase
                val ringColor = RainbowColorEngine.shiftHue(rp.baseColor, ring * 52f + age * 125f)
                val alpha = ((1f - prog) * 230f * intensity).toInt().coerceIn(0, 255)
                ripplePaint.color = RainbowColorEngine.withAlpha(ringColor, alpha)
                ripplePaint.strokeWidth = ((4.8f - ring * 0.9f) * d * (1f - prog * 0.55f)).coerceAtLeast(1.1f)

                if (wobbleAmp > 0.2f) {
                    ripplePath.reset()
                    val segs = 28
                    for (s in 0..segs) {
                        val theta = (2.0 * PI * s / segs).toFloat()
                        val rr = rad + sin(theta * 6f + rp.seed + age * 12f) * wobbleAmp
                        val px = rp.x + cos(theta) * rr
                        val py = rp.y + sin(theta) * rr
                        if (s == 0) ripplePath.moveTo(px, py) else ripplePath.lineTo(px, py)
                    }
                    ripplePath.close()
                    canvas.drawPath(ripplePath, ripplePaint)
                } else {
                    canvas.drawCircle(rp.x, rp.y, rad, ripplePaint)
                }

                // Glossy white water highlight arc on outermost splash ring
                if (ring == 0 && settings.splashStyle == SplashStyle.WATER_DROP) {
                    ripplePaint.color = RainbowColorEngine.withAlpha(Color.WHITE, (alpha * 0.6f).toInt())
                    ripplePaint.strokeWidth = (1.6f * d).coerceAtLeast(1f)
                    tempRect.set(rp.x - rad, rp.y - rad, rp.x + rad, rp.y + rad)
                    canvas.drawArc(tempRect, 205f, 75f, false, ripplePaint)
                }
            }
        }
        return active
    }

    private fun drawParticles(canvas: Canvas, now: Long, dtSec: Float): Boolean {
        val it = particles.iterator()
        var active = false
        val step = dtSec * 60f
        while (it.hasNext()) {
            val pt = it.next()
            val age = (now - pt.startMs).toFloat() / pt.lifeMs
            if (age >= 1f) {
                it.remove()
                continue
            }
            active = true
            pt.x += pt.vx * step
            pt.y += pt.vy * step
            pt.vx *= 0.96f
            pt.vy += (if (pt.kind == 0) 0.24f else 0.08f) * d * step

            val alpha = ((1f - age * age) * 255f).toInt().coerceIn(0, 255)
            val rad = pt.size * (1f - age * 0.45f)

            when (pt.kind) {
                0 -> {
                    // Glossy water droplet with directional tail & white specular glint
                    particlePaint.color = RainbowColorEngine.withAlpha(pt.color, alpha)
                    canvas.drawCircle(pt.x, pt.y, rad, particlePaint)
                    particlePaint.strokeWidth = rad * 1.15f
                    particlePaint.strokeCap = Paint.Cap.ROUND
                    canvas.drawLine(pt.x, pt.y, pt.x - pt.vx * 1.6f, pt.y - pt.vy * 1.6f, particlePaint)
                    particlePaint.color = RainbowColorEngine.withAlpha(Color.WHITE, (alpha * 0.85f).toInt())
                    canvas.drawCircle(pt.x - rad * 0.3f, pt.y - rad * 0.3f, rad * 0.32f, particlePaint)
                }
                1 -> {
                    // Crisp 4-point rainbow sparkle star
                    particlePaint.color = RainbowColorEngine.withAlpha(pt.color, alpha)
                    particlePaint.strokeWidth = (rad * 0.55f).coerceAtLeast(1.2f)
                    particlePaint.strokeCap = Paint.Cap.ROUND
                    val arm = rad * 1.9f
                    canvas.drawLine(pt.x - arm, pt.y, pt.x + arm, pt.y, particlePaint)
                    canvas.drawLine(pt.x, pt.y - arm, pt.x, pt.y + arm, particlePaint)
                    particlePaint.color = RainbowColorEngine.withAlpha(Color.WHITE, alpha)
                    canvas.drawCircle(pt.x, pt.y, rad * 0.45f, particlePaint)
                }
                else -> {
                    // High-energy neon streak
                    particlePaint.color = RainbowColorEngine.withAlpha(pt.color, alpha)
                    particlePaint.strokeWidth = (rad * 0.85f).coerceAtLeast(1.5f)
                    particlePaint.strokeCap = Paint.Cap.ROUND
                    canvas.drawLine(pt.x, pt.y, pt.x - pt.vx * 3.0f, pt.y - pt.vy * 3.0f, particlePaint)
                }
            }
        }
        return active
    }

    private fun drawGlideTrail(canvas: Canvas, now: Long): Boolean {
        glideTrail.removeAll { now - it.timeMs > 280L }
        if (glideTrail.size < 2) return glideTrail.isNotEmpty()
        for (i in 1 until glideTrail.size) {
            val a = glideTrail[i - 1]
            val b = glideTrail[i]
            val ratio = i.toFloat() / glideTrail.size
            val age = (1f - (now - b.timeMs) / 280f).coerceIn(0f, 1f)
            val col = RainbowColorEngine.hsvToColor(b.hue, 0.92f, 1f, (age * ratio * 230f).toInt().coerceIn(0, 255))
            trailPaint.color = col
            trailPaint.strokeWidth = (2.5f + ratio * 8.5f) * d * age
            canvas.drawLine(a.x, a.y, b.x, b.y, trailPaint)
        }
        return true
    }

    private fun drawKeyPopup(canvas: Canvas, w: Float, radius: Float) {
        val k = popupKey ?: return
        val pw = (k.rect.width() * 1.28f).coerceAtLeast(44f * d)
        val ph = 52f * d
        val left = (k.rect.centerX() - pw / 2f).coerceIn(4f * d, (w - pw - 4f * d).coerceAtLeast(4f * d))
        val top = (k.rect.top - ph - 6f * d).coerceAtLeast(2f * d)
        tempRect.set(left, top, left + pw, top + ph)

        popupPaint.shader = LinearGradient(left, top, left, top + ph, popupColor, RainbowColorEngine.lerpColor(popupColor, 0xFF0E1020.toInt(), 0.35f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(tempRect, radius * 1.15f, radius * 1.15f, popupPaint)
        rimPaint.color = Color.WHITE
        rimPaint.strokeWidth = 1.8f * d
        canvas.drawRoundRect(tempRect, radius * 1.15f, radius * 1.15f, rimPaint)

        txtPaint.textSize = 24f * d
        txtPaint.color = RainbowColorEngine.contrastTextColor(popupColor)
        val fm = txtPaint.fontMetrics
        canvas.drawText(k.label, tempRect.centerX(), tempRect.centerY() - (fm.ascent + fm.descent) / 2f, txtPaint)
    }

    private fun drawAltPopup(canvas: Canvas, palette: IntArray) {
        val key = altPopupKey ?: return
        if (altPopupRects.isEmpty()) return
        val bg = RectF(
            altPopupRects.first().left - 4f * d,
            altPopupRects.first().top - 4f * d,
            altPopupRects.last().right + 4f * d,
            altPopupRects.last().bottom + 4f * d
        )
        popupPaint.shader = null
        popupPaint.color = 0xF012152A.toInt()
        canvas.drawRoundRect(bg, 12f * d, 12f * d, popupPaint)
        rimPaint.color = RainbowColorEngine.shiftHue(palette.first(), displayedTapHueShift)
        rimPaint.strokeWidth = 1.6f * d
        canvas.drawRoundRect(bg, 12f * d, 12f * d, rimPaint)

        key.alternates.forEachIndexed { idx, txt ->
            val r = altPopupRects[idx]
            val selected = idx == altPopupIndex
            if (selected) {
                keyPaint.shader = null
                keyPaint.color = RainbowColorEngine.shiftHue(
                    RainbowColorEngine.samplePalette(palette, idx.toFloat() / key.alternates.size.coerceAtLeast(1)),
                    displayedTapHueShift
                )
                canvas.drawRoundRect(r, 9f * d, 9f * d, keyPaint)
                txtPaint.color = RainbowColorEngine.contrastTextColor(keyPaint.color)
            } else {
                txtPaint.color = Color.WHITE
            }
            txtPaint.textSize = 18f * d
            val fm = txtPaint.fontMetrics
            canvas.drawText(txt, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, txtPaint)
        }
    }
}
