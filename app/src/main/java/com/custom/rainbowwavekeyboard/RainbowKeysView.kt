package com.custom.rainbowwavekeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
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
    val startMs: Long,
    val tapX: Float = 0f,
    val tapY: Float = 0f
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
    var committedOnRollover: Boolean = false
    var delRepeatCount: Int = 0
}

class RainbowKeysView(
    context: Context,
    var listener: KeyboardActionListener? = null
) : View(context) {

    var settings: KeyboardSettings = KeyboardConfigStore.load(context)
        set(value) {
            val prev = field
            field = value
            animState = AnimationState.from(value)
            if (!animState.isMasterOn) clearTransientEffects()
            else {
                if (!animState.waveRippleActive) { ripples.clear(); neighborWaves.clear() }
                if (!animState.sparklesActive) particles.clear()
                if (!animState.keyPopActive) flashes.clear()
            }
            val layoutChanged = prev.showNumberRow != value.showNumberRow ||
                prev.oneHandedMode != value.oneHandedMode ||
                prev.splitMode != value.splitMode ||
                prev.leftSplitSpacePct != value.leftSplitSpacePct ||
                prev.rightSplitSpacePct != value.rightSplitSpacePct ||
                prev.language != value.language ||
                prev.englishDialect != value.englishDialect
            if (layoutChanged && width > 0 && height > 0) buildKeys()
            if (animState.needsFrameLoop(hasTransientEffects())) scheduleNextFrame()
            else invalidate()
        }

    /** When non-null, renders as an independent floating left/right split panel filling 100% of its view bounds. */
    var panelSide: FloatingSide? = null
        set(value) {
            if (field != value) {
                field = value
                if (width > 0 && height > 0) buildKeys()
                invalidate()
            }
        }

    /** Fires whenever Shift, ?123/Symbols page, or Hindi page changes so dual floating panels stay 100% synced. */
    var onSharedStateChanged: ((KeyboardPage, ShiftState, Int) -> Unit)? = null

    /** Optional dynamic border tie-breaker supplied by RainbowKeyboardService. */
    var borderTieProvider: ((Char, Char) -> Int)? = null

    private var animState: AnimationState = AnimationState.from(settings)
    private val liquidGlassShader: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) LiquidGlassShaderHolder() else null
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
    private val keyHitboxes = mutableListOf<KeyHitbox>()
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
    private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val touchSlopPx = 12f * d

    // Pre-baked 96x96 frosted glass noise tile (zero per-frame allocations on API 29-30 fallback).
    private val frostedGrainShader: BitmapShader by lazy {
        val sz = 96
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val rng = Random(42)
        val px = IntArray(sz * sz) {
            val v = rng.nextInt(190, 256)
            val a = rng.nextInt(4, 15)
            Color.argb(a, v, v, v)
        }
        bmp.setPixels(px, 0, sz, 0, 0, sz, sz)
        BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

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
            if (animState.needsFrameLoop(hasTransientEffects())) scheduleNextFrame()
            else invalidate()
        } else {
            cancelAllPointers()
        }
    }

    private fun clearTransientEffects() {
        ripples.clear()
        particles.clear()
        neighborWaves.clear()
        flashes.clear()
        glideTrail.clear()
        targetTapHueShift = displayedTapHueShift
    }

    private fun hasTransientEffects(): Boolean =
        ripples.isNotEmpty() || particles.isNotEmpty() || neighborWaves.isNotEmpty() ||
            flashes.isNotEmpty() || glideTrail.isNotEmpty() ||
            abs(targetTapHueShift - displayedTapHueShift) > 0.25f ||
            (cursorSwipeBadgeText != null && System.currentTimeMillis() < cursorSwipeBadgeUntil)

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

    private fun isLandscapeNow(): Boolean =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun isSplitActiveNow(): Boolean =
        panelSide == null && width > 20 && height > 20 && KeyboardGeometry.isSplitActive(settings.splitMode, isLandscapeNow())

    private fun buildKeys() {
        keys.clear()
        keyHitboxes.clear()
        sideControls.clear()
        val totalW = width.toFloat()
        val totalH = height.toFloat()
        if (totalW <= 10f || totalH <= 10f) return

        // Independent dual-floating half panel mode (each FloatingPanelFrame owns its own full bounds!).
        panelSide?.let { side ->
            buildFloatingSideKeys(side, totalW, totalH)
            return
        }

        val split = isSplitActiveNow()
        val kb = if (split) RectF(0f, 0f, totalW, totalH) else keyboardBounds()
        val kwTotal = kb.width() - 6f * d
        val kbLeft = kb.left + 3f * d
        val padX = if (split) 2.2f * d else 2.8f * d
        val padY = 3.5f * d
        val topPad = 6f * d
        val botPad = 5f * d

        // Build side controls when one-handed mode is active (ignored while split is active).
        if (!split && settings.oneHandedMode != OneHandedMode.OFF) {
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
            buildNumericPad(kb, padX, padY, topPad, botPad, split)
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
                rowsSpec.add(listOf("*", "\"", "'", ":", ";", "!", "?", ".", "~", "%") to 1f)
                rowsSpec.add(listOf("SYM2", "\\", "|", "[", "]", "{", "}", "<", "DEL") to 1f)
            }
            KeyboardPage.SYMBOLS_2 -> {
                rowsSpec.add(listOf("`", "•", "√", "π", "÷", "×", "§", "Δ", "°", "^") to 1f)
                rowsSpec.add(listOf("€", "£", "$", "¢", "¥", "©", "®", "™", "✓", "★") to 1f)
                rowsSpec.add(listOf("SYM1", "♥", "♦", "♪", "→", "←", "↑", "↓", "DEL") to 1f)
            }
            KeyboardPage.NUMERIC -> Unit
        }

        val bottomWeight = KeyboardGeometry.BOTTOM_ROW_HEIGHT_WEIGHT
        val totalWeight = rowsSpec.sumOf { it.second.toDouble() }.toFloat() + bottomWeight
        val usableH = totalH - topPad - botPad
        var curY = topPad
        var keyIdx = 0
        val (leftBounds, rightBounds) = KeyboardGeometry.splitBounds(totalW, isLandscapeNow(), 3f * d)

        fun emitToken(tok: String, rect: RectF) {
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
        }

        rowsSpec.forEach { (tokens, weight) ->
            val rh = usableH * (weight / totalWeight)
            val y1 = curY + padY
            val y2 = curY + rh - padY

            val isBottomAlphaEn = page == KeyboardPage.ALPHA &&
                isLatinAlpha &&
                tokens.size == 9 && tokens.first() == "SHIFT"

            fun tokenUnits(tok: String): Float = when {
                split && tok == "SHIFT" -> 1.25f
                split && tok == "DEL" -> 1.55f
                isBottomAlphaEn && tok == "SHIFT" -> KeyboardGeometry.SHIFT_UNITS
                isBottomAlphaEn && tok == "DEL" -> KeyboardGeometry.BACKSPACE_UNITS
                isBottomAlphaEn -> KeyboardGeometry.LETTER_UNITS
                tok == "DEL" -> KeyboardGeometry.BACKSPACE_UNITS
                tok in listOf("SHIFT", "SYM1", "SYM2", "HIMORE") -> 1.35f
                else -> 1f
            }

            if (split) {
                val (leftToks, rightToks) = KeyboardGeometry.splitRowTokens(tokens)
                val lUnits = leftToks.sumOf { tokenUnits(it).toDouble() }.toFloat()
                var lx = leftBounds.first
                val lwTotal = leftBounds.second - leftBounds.first
                leftToks.forEach { tok ->
                    val kw = lwTotal * (tokenUnits(tok) / lUnits)
                    emitToken(tok, RectF(lx + padX, y1, lx + kw - padX, y2))
                    lx += kw
                }
                val rUnits = rightToks.sumOf { tokenUnits(it).toDouble() }.toFloat()
                var rx = rightBounds.first
                val rwTotal = rightBounds.second - rightBounds.first
                rightToks.forEach { tok ->
                    val kw = rwTotal * (tokenUnits(tok) / rUnits)
                    emitToken(tok, RectF(rx + padX, y1, rx + kw - padX, y2))
                    rx += kw
                }
            } else {
                val isHomeRowEn = page == KeyboardPage.ALPHA &&
                    isLatinAlpha &&
                    tokens.size == 9 && tokens.first() == "a"
                val sideInset = if (isHomeRowEn) kwTotal * 0.050f else 0f
                val rowW = kwTotal - sideInset * 2f
                val totalUnits = tokens.sumOf { tokenUnits(it).toDouble() }.toFloat()
                var curX = kbLeft + sideInset
                tokens.forEach { tok ->
                    val kw = rowW * (tokenUnits(tok) / totalUnits)
                    emitToken(tok, RectF(curX + padX, y1, curX + kw - padX, y2))
                    curX += kw
                }
            }
            curY += rh
        }

        val bTop = curY + padY
        val bBot = totalH - botPad
        val spaceTitle = when (settings.language) {
            KeyboardLang.ENGLISH -> if (settings.englishDialect == EnglishDialect.UK) "English (UK)" else "English (US)"
            KeyboardLang.HINGLISH -> "Hinglish (EN→हि)"
            KeyboardLang.HINDI -> "हिन्दी"
        }

        if (split) {
            // Dual-thumb Split bottom row: BOTH halves have their own Spacebar + empty gap between!
            val leftBottom = listOf(
                Triple(if (page == KeyboardPage.ALPHA) "?123" else "ABC", if (page == KeyboardPage.ALPHA) "PAGE:SYM1" else "PAGE:ALPHA", 1.25f),
                Triple(",", "TXT:,", 0.90f),
                Triple("Space", "SPACE", 2.35f)
            )
            val rightBottom = listOf(
                Triple(if (settings.language == KeyboardLang.HINGLISH) "EN→हि" else "Space", "SPACE", 2.55f),
                Triple(enterLabel, "ENTER", 1.45f)
            )
            val lUnits = leftBottom.sumOf { it.third.toDouble() }.toFloat()
            var lx = leftBounds.first
            val lwTotal = leftBounds.second - leftBounds.first
            leftBottom.forEach { (lbl, act, u) ->
                val bw = lwTotal * (u / lUnits)
                keys.add(KeyDef(RectF(lx + padX, bTop, lx + bw - padX, bBot), lbl, act, hint = if (act == "TXT:,") "☺" else null, isSpecial = act != "TXT:,", index = keyIdx++))
                lx += bw
            }
            val rUnits = rightBottom.sumOf { it.third.toDouble() }.toFloat()
            var rx = rightBounds.first
            val rwTotal = rightBounds.second - rightBounds.first
            rightBottom.forEach { (lbl, act, u) ->
                val bw = rwTotal * (u / rUnits)
                keys.add(KeyDef(RectF(rx + padX, bTop, rx + bw - padX, bBot), lbl, act, isSpecial = true, index = keyIdx++))
                rx += bw
            }
        } else {
            val bottomSpecs = listOf(
                Triple(if (page == KeyboardPage.ALPHA) "?123" else "ABC", if (page == KeyboardPage.ALPHA) "PAGE:SYM1" else "PAGE:ALPHA", KeyboardGeometry.BOTTOM_SYM_UNITS),
                Triple(",", "TXT:,", KeyboardGeometry.BOTTOM_COMMA_UNITS),
                Triple(spaceTitle, "SPACE", KeyboardGeometry.BOTTOM_SPACE_UNITS),
                Triple(enterLabel, "ENTER", KeyboardGeometry.BOTTOM_ENTER_UNITS)
            )
            val totalBUnits = bottomSpecs.sumOf { it.third.toDouble() }.toFloat()
            var bx = kbLeft
            bottomSpecs.forEach { (lbl, act, u) ->
                val bw = kwTotal * (u / totalBUnits)
                val rect = RectF(bx + padX, bTop, bx + bw - padX, bBot)
                keys.add(
                    KeyDef(
                        rect = rect,
                        label = lbl,
                        action = act,
                        hint = if (act == "TXT:,") "☺" else null,
                        alternates = emptyList(),
                        isSpecial = act != "TXT:,",
                        index = keyIdx++
                    )
                )
                bx += bw
            }
        }

        // Sync pure-Kotlin precision hitboxes with exact rendered rectangles.
        keys.forEach { k ->
            keyHitboxes.add(KeyHitbox(keyUniqueId(k), k.label, k.action, k.rect.left, k.rect.top, k.rect.right, k.rect.bottom, k.isLetter))
        }
    }

    /**
     * Exact Dual-Floating Split Panel layout matching user spec:
     * Left:  Q(1) W(2) E(3) R(4) T(5) | A S D F G | Shift Z X C V | ?123 , Space
     * Right: Y(6) U(7) I(8) O(9) P(0) | H J K L   | B N M Backspace | Space Enter
     */
    private fun buildFloatingSideKeys(side: FloatingSide, totalW: Float, totalH: Float) {
        val padX = (totalW * 0.008f).coerceIn(1.6f * d, 3.6f * d)
        val padY = (totalH * 0.013f).coerceIn(2.0f * d, 4.2f * d)
        val topPad = 4f * d
        val botPad = 4f * d
        val usableW = totalW - 6f * d
        val usableH = totalH - topPad - botPad
        val leftEdge = 3f * d
        val isLatinAlpha = settings.language != KeyboardLang.HINDI
        var keyIdx = 0

        val rowsSpec: List<List<String>> = when (page) {
            KeyboardPage.ALPHA -> if (isLatinAlpha) {
                if (side == FloatingSide.LEFT) FloatingPanelMath.leftAlphaRows else FloatingPanelMath.rightAlphaRows
            } else {
                val all = if (hindiPage == 0) listOf(
                    listOf("क", "ख", "ग", "घ", "च", "छ", "ज", "झ", "ट", "ठ"),
                    listOf("त", "थ", "द", "ध", "न", "प", "फ", "ब", "भ", "म"),
                    listOf("HIMORE", "य", "र", "ल", "व", "श", "स", "ह", "DEL")
                ) else listOf(
                    listOf("अ", "आ", "इ", "ई", "उ", "ऊ", "ए", "ऐ", "ओ", "औ"),
                    listOf("ा", "ि", "ी", "ु", "ू", "े", "ै", "ो", "ौ", "्"),
                    listOf("HIMORE", "ं", "ँ", "ः", "ड", "ढ", "ष", "क्ष", "DEL")
                )
                all.map { r -> val (l, rt) = KeyboardGeometry.splitRowTokens(r); if (side == FloatingSide.LEFT) l else rt }
            }
            KeyboardPage.SYMBOLS_1 -> listOf(
                listOf("@", "#", "₹", "_", "&", "-", "+", "(", ")", "/"),
                listOf("*", "\"", "'", ":", ";", "!", "?", ".", "~", "%"),
                listOf("SYM2", "\\", "|", "[", "]", "{", "}", "<", "DEL")
            ).map { r -> val (l, rt) = KeyboardGeometry.splitRowTokens(r); if (side == FloatingSide.LEFT) l else rt }
            KeyboardPage.SYMBOLS_2 -> listOf(
                listOf("`", "•", "√", "π", "÷", "×", "§", "Δ", "°", "^"),
                listOf("€", "£", "$", "¢", "¥", "©", "®", "™", "✓", "★"),
                listOf("SYM1", "♥", "♦", "♪", "→", "←", "↑", "↓", "DEL")
            ).map { r -> val (l, rt) = KeyboardGeometry.splitRowTokens(r); if (side == FloatingSide.LEFT) l else rt }
            KeyboardPage.NUMERIC -> if (side == FloatingSide.LEFT) {
                listOf(listOf("1", "2"), listOf("4", "5"), listOf("7", "8"))
            } else {
                listOf(listOf("3", "DEL"), listOf("6", "-"), listOf("9", "."))
            }
        }

        val bottomWeight = 1.16f
        val totalWeight = rowsSpec.size.toFloat() + bottomWeight
        var curY = topPad

        rowsSpec.forEach { tokens ->
            val rh = usableH * (1f / totalWeight)
            val y1 = curY + padY
            val y2 = curY + rh - padY
            fun u(tok: String): Float = when (tok) {
                "SHIFT" -> 1.18f
                "DEL" -> 1.50f
                "SYM1", "SYM2", "HIMORE" -> 1.22f
                else -> 1f
            }
            val rowUnits = tokens.sumOf { u(it).toDouble() }.toFloat()
            var cx = leftEdge
            tokens.forEach { tok ->
                val kw = usableW * (u(tok) / rowUnits)
                val rect = RectF(cx + padX, y1, cx + kw - padX, y2)
                val key = when (tok) {
                    "SHIFT" -> KeyDef(rect, if (shiftState == ShiftState.CAPS_LOCK) "⇪" else if (shiftState == ShiftState.ON) "⬆" else "⇧", "SHIFT", isSpecial = true, index = keyIdx++)
                    "DEL" -> KeyDef(rect, "⌫", "DEL", isSpecial = true, index = keyIdx++)
                    "HIMORE" -> KeyDef(rect, if (hindiPage == 0) "अआ" else "कख", "HIMORE", isSpecial = true, index = keyIdx++)
                    "SYM1" -> KeyDef(rect, "?123", "PAGE:SYM1", isSpecial = true, index = keyIdx++)
                    "SYM2" -> KeyDef(rect, "=\\<", "PAGE:SYM2", isSpecial = true, index = keyIdx++)
                    else -> {
                        val disp = if (page == KeyboardPage.ALPHA && isLatinAlpha && shiftState != ShiftState.OFF && tok.length == 1 && tok[0].isLetter()) tok.uppercase() else tok
                        val alts = alternatesMap[tok.lowercase()]?.let { list -> if (shiftState != ShiftState.OFF) list.map { it.uppercase() } else list } ?: emptyList()
                        val hintText = if (page == KeyboardPage.ALPHA && isLatinAlpha) FloatingPanelMath.digitHintMap[tok.lowercase()] else null
                        KeyDef(rect, disp, "TXT:$disp", hint = hintText, alternates = alts, isSpecial = false, isLetter = page == KeyboardPage.ALPHA && tok.length == 1 && (tok[0].isLetter() || settings.language == KeyboardLang.HINDI), index = keyIdx++)
                    }
                }
                keys.add(key)
                cx += kw
            }
            curY += rh
        }

        val bTop = curY + padY
        val bBot = totalH - botPad
        val bottomSpecs = if (page == KeyboardPage.NUMERIC) {
            if (side == FloatingSide.LEFT) listOf(Triple("ABC", "PAGE:ALPHA", 1.3f), Triple("Space", "SPACE", 2.0f))
            else listOf(Triple("0", "TXT:0", 1.2f), Triple(enterLabel, "ENTER", 1.8f))
        } else if (side == FloatingSide.LEFT) {
            val sp = (settings.leftSplitSpacePct / 100f).coerceIn(0.35f, 0.72f)
            val rest = (1f - sp).coerceAtLeast(0.28f)
            listOf(
                Triple(if (page == KeyboardPage.ALPHA) "?123" else "ABC", if (page == KeyboardPage.ALPHA) "PAGE:SYM1" else "PAGE:ALPHA", rest * 0.56f),
                Triple(",", "TXT:,", rest * 0.44f),
                Triple("Space", "SPACE", sp)
            )
        } else {
            val sp = (settings.rightSplitSpacePct / 100f).coerceIn(0.40f, 0.78f)
            val rest = (1f - sp).coerceAtLeast(0.22f)
            listOf(
                Triple(if (settings.language == KeyboardLang.HINGLISH) "EN→हि" else "Space", "SPACE", sp),
                Triple(enterLabel, "ENTER", rest)
            )
        }
        val bUnits = bottomSpecs.sumOf { it.third.toDouble() }.toFloat()
        var bx = leftEdge
        bottomSpecs.forEach { (lbl, act, u) ->
            val bw = usableW * (u / bUnits)
            keys.add(KeyDef(RectF(bx + padX, bTop, bx + bw - padX, bBot), lbl, act, hint = if (act == "TXT:,") "☺" else null, isSpecial = act != "TXT:,", index = keyIdx++))
            bx += bw
        }

        keys.forEach { k ->
            keyHitboxes.add(KeyHitbox(keyUniqueId(k), k.label, k.action, k.rect.left, k.rect.top, k.rect.right, k.rect.bottom, k.isLetter))
        }
    }

    private fun buildNumericPad(kb: RectF, padX: Float, padY: Float, topPad: Float, botPad: Float, split: Boolean = false) {
        if (split) {
            val leftGrid = listOf(listOf("1" to "TXT:1", "2" to "TXT:2"), listOf("4" to "TXT:4", "5" to "TXT:5"), listOf("7" to "TXT:7", "8" to "TXT:8"), listOf("ABC" to "PAGE:ALPHA", "␣" to "SPACE"))
            val rightGrid = listOf(listOf("3" to "TXT:3", "⌫" to "DEL"), listOf("6" to "TXT:6", "-" to "TXT:-"), listOf("9" to "TXT:9", "." to "TXT:."), listOf("0" to "TXT:0", enterLabel to "ENTER"))
            val (lB, rB) = KeyboardGeometry.splitBounds(kb.width(), isLandscapeNow(), 3f * d)
            val rh = (kb.height() - topPad - botPad) / 4f
            var idx = 0
            listOf(lB to leftGrid, rB to rightGrid).forEach { (bounds, grid) ->
                val cw = (bounds.second - bounds.first) / 2f
                grid.forEachIndexed { r, row ->
                    row.forEachIndexed { c, (lbl, act) ->
                        val rect = RectF(bounds.first + c * cw + padX, topPad + r * rh + padY, bounds.first + (c + 1) * cw - padX, topPad + (r + 1) * rh - padY)
                        keys.add(KeyDef(rect, lbl, act, alternates = alternatesMap[lbl] ?: emptyList(), isSpecial = act in listOf("DEL", "ENTER", "PAGE:ALPHA", "SPACE"), index = idx++))
                    }
                }
            }
            keys.forEach { k ->
                keyHitboxes.add(KeyHitbox(keyUniqueId(k), k.label, k.action, k.rect.left, k.rect.top, k.rect.right, k.rect.bottom, k.isLetter))
            }
            return
        }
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
        keys.forEach { k ->
            keyHitboxes.add(KeyHitbox(keyUniqueId(k), k.label, k.action, k.rect.left, k.rect.top, k.rect.right, k.rect.bottom, k.isLetter))
        }
    }

    private fun keyUniqueId(k: KeyDef): String = "${k.action}_${k.index}"

    private fun spawnSplash(x: Float, y: Float, key: KeyDef? = null, advanceColor: Boolean = true) {
        if (!animState.isMasterOn) return
        val now = System.currentTimeMillis()
        lastTapNx = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        lastTapNy = (y / height.coerceAtLeast(1)).coerceIn(0f, 1f)

        if (advanceColor && settings.tapColorShift && animState.bgMotionActive) {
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

        if (key != null && (animState.keyPopActive || animState.liquidWobbleActive || animState.waterRippleActive)) {
            flashes[keyUniqueId(key)] = KeyFlash(keyUniqueId(key), splashColor, now, x, y)
        }

        val intensity = settings.splashIntensity * animState.effectiveIntensity
        if (animState.waveRippleActive && intensity > 0.02f) {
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
        }

        if (animState.sparklesActive && intensity > 0.02f) {
            val count = when (settings.splashStyle) {
                SplashStyle.WATER_DROP -> (11 * intensity).toInt().coerceIn(4, 18)
                SplashStyle.WAVE_PULSE -> (8 * intensity).toInt().coerceIn(4, 14)
                SplashStyle.RAINBOW_RING -> (12 * intensity).toInt().coerceIn(5, 18)
                SplashStyle.NEON_BURST -> (14 * intensity).toInt().coerceIn(6, 22)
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
        }
        if (animState.needsFrameLoop(hasTransientEffects())) scheduleNextFrame()
        else invalidate()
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
                    onSharedStateChanged?.invoke(page, shiftState, hindiPage)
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
                onSharedStateChanged?.invoke(page, shiftState, hindiPage)
            }
            action == "HIMORE" -> {
                hindiPage = if (hindiPage == 0) 1 else 0
                buildKeys()
                invalidate()
                onSharedStateChanged?.invoke(page, shiftState, hindiPage)
            }
            action == "LANG" -> {
                val vals = KeyboardLang.values()
                val next = vals[(vals.indexOf(settings.language) + 1) % vals.size]
                settings = settings.copy(language = next)
                page = KeyboardPage.ALPHA
                listener?.onToggleLanguage(next)
                onSharedStateChanged?.invoke(page, shiftState, hindiPage)
            }
            action == "PAGE:ALPHA" -> { page = KeyboardPage.ALPHA; onSharedStateChanged?.invoke(page, shiftState, hindiPage) }
            action == "PAGE:SYM1" -> { page = KeyboardPage.SYMBOLS_1; onSharedStateChanged?.invoke(page, shiftState, hindiPage) }
            action == "PAGE:SYM2" -> { page = KeyboardPage.SYMBOLS_2; onSharedStateChanged?.invoke(page, shiftState, hindiPage) }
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

    private fun findKeyAt(x: Float, y: Float, useBias: Boolean = true): KeyDef? {
        sideControls.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        if (isSplitActiveNow()) {
            val (lB, rB) = KeyboardGeometry.splitBounds(width.toFloat(), isLandscapeNow(), 3f * d)
            if (x > lB.second && x < rB.first) return null
        } else if (panelSide == null) {
            val kb = keyboardBounds()
            if (!kb.contains(x, y)) return null
        }
        val hit = TypingAccuracyEngine.resolveKey(
            x = x,
            y = y,
            keys = keyHitboxes,
            precisionMode = settings.precisionTouchMode,
            prefixTieScore = if (useBias && settings.smartProximityAutoCorrect) borderTieProvider else null
        ) ?: return null
        return keys.firstOrNull { keyUniqueId(it) == hit.id }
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

                // HeliBoard-style fast multi-touch rollover: commit already-pressed text keys in exact order!
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && pointers.isNotEmpty()) {
                    val ordered = pointers.values
                        .filter { !it.committedOnRollover && !it.longPressFired && it.mode == 0 && it.key?.action?.startsWith("TXT:") == true }
                        .sortedBy { it.downTimeMs }
                    for (prev in ordered) {
                        prev.altRunnable?.let { handler.removeCallbacks(it) }
                        prev.committedOnRollover = true
                        prev.key?.let { executeKeyAction(it.action) }
                    }
                }

                val hit = findKeyAt(x, y, useBias = true)
                if (hit == null && isSplitActiveNow()) {
                    // Empty middle gap stays totally inert so games/apps aren't visually splashed over.
                    return true
                }
                val p = ActivePointer(pid, x, y, x, y, System.currentTimeMillis(), hit)
                pointers[pid] = p

                spawnSplash(x, y, hit, advanceColor = true)
                if (hit != null) {
                    performFeedback()
                    if (!hit.isSpecial && showPopupOverride && settings.keyPopupPreview) {
                        popupKey = hit
                        popupColor = flashes[keyUniqueId(hit)]?.color ?: accentColorForKey(hit)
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
                        "TXT:," -> {
                            // Dual-function comma key: tap inserts ',', long-press (~370ms) opens Emoji picker!
                            val emojiAlt = Runnable {
                                if (pointers[pid]?.mode == 0 && !p.committedOnRollover) {
                                    p.longPressFired = true
                                    popupKey = null
                                    performFeedback()
                                    listener?.onOpenEmoji()
                                }
                            }
                            p.altRunnable = emojiAlt
                            handler.postDelayed(emojiAlt, 370L)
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

                    // 4) Cancel long-press if user moved away beyond micro-slide touch slop
                    val moveDist = hypot(dx, dy)
                    if (p.mode == 0 && moveDist > touchSlopPx) {
                        p.altRunnable?.let { handler.removeCallbacks(it) }
                        // Touch-lock: only switch key on deliberate drag well into another key's core center.
                        if (key != null && !p.committedOnRollover && key.action.startsWith("TXT:") &&
                            (!settings.glideTyping || page != KeyboardPage.ALPHA || settings.language == KeyboardLang.HINDI)
                        ) {
                            val cand = findKeyAt(x, y, useBias = false)
                            if (cand != null) {
                                val lockHb = KeyHitbox(keyUniqueId(key), key.label, key.action, key.rect.left, key.rect.top, key.rect.right, key.rect.bottom, key.isLetter)
                                val candHb = KeyHitbox(keyUniqueId(cand), cand.label, cand.action, cand.rect.left, cand.rect.top, cand.rect.right, cand.rect.bottom, cand.isLetter)
                                if (TypingAccuracyEngine.shouldBreakTouchLock(p.downX, p.downY, x, y, lockHb, candHb, touchSlopPx)) {
                                    p.key = cand
                                    if (!cand.isSpecial && showPopupOverride && settings.keyPopupPreview) popupKey = cand
                                    invalidate()
                                }
                            }
                        }
                    }

                    // 5) Glide typing across letter keys (English + Hinglish!) - guarded by deliberate drag threshold
                    if (settings.glideTyping &&
                        !p.committedOnRollover &&
                        page == KeyboardPage.ALPHA &&
                        settings.language != KeyboardLang.HINDI &&
                        key?.isLetter == true &&
                        (p.mode == 1 || moveDist > 24f * d)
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
                        if (key != null && !p.longPressFired && !p.committedOnRollover && key.action != "DEL") {
                            executeKeyAction(key.action)
                        }
                    }
                }
                if (animState.needsFrameLoop(hasTransientEffects())) scheduleNextFrame()
                else invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelAllPointers()
                if (animState.needsFrameLoop(hasTransientEffects())) scheduleNextFrame()
                else invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun accentColorForKey(k: KeyDef): Int {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()
        return RainbowColorEngine.keyColor(
            palette = settings.activePalette(),
            waveStyle = settings.waveStyle,
            nx = (k.rect.centerX() / w).coerceIn(0f, 1f),
            ny = (k.rect.centerY() / h).coerceIn(0f, 1f),
            keyIndex = k.index,
            timeSec = animTimeSec,
            tapHueShift = displayedTapHueShift,
            distinctKeys = settings.distinctKeyColors,
            lastTapNx = lastTapNx,
            lastTapNy = lastTapNy
        )
    }

    private fun scheduleNextFrame() {
        if (!animState.isMasterOn) return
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
        if (animState.bgMotionActive) {
            animTimeSec += dtSec * animState.effectiveSpeed
        }

        val shiftDelta = targetTapHueShift - displayedTapHueShift
        val shiftAnimating = animState.bgMotionActive && abs(shiftDelta) > 0.25f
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
        val hasRipples = if (animState.waveRippleActive) drawRipples(canvas, now) else false

        // 4. Water droplets / sparkles / neon streaks
        val hasParticles = if (animState.sparklesActive) drawParticles(canvas, now, dtSec) else false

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

        val needsNextFrame = animState.needsFrameLoop(
            hasRipples || hasParticles || hasTrail || shiftAnimating ||
                flashes.isNotEmpty() || neighborWaves.isNotEmpty() ||
                (cursorSwipeBadgeText != null && now < cursorSwipeBadgeUntil)
        )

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
        // True frosted translucent glass backdrop: lets Android 12+ real cross-window blur shine through!
        val op = (settings.glassOpacity / 100f).coerceIn(0.15f, 0.90f)
        val blurNorm = (settings.blurStrength / 100f).coerceIn(0f, 1f)
        val gloss = (settings.glossIntensity / 100f).coerceIn(0f, 1f)

        val bgAlpha = when (settings.glassPreset) {
            GlassPreset.CLEAN_MINIMAL -> 236
            GlassPreset.MIDNIGHT_DARK_GLASS -> (96 + op * 128).toInt().coerceIn(75, 224)
            GlassPreset.FROSTED_BLUR -> (112 + op * 104).toInt().coerceIn(96, 220)
            GlassPreset.GLOSSY_CRYSTAL -> (96 + op * 108).toInt().coerceIn(82, 212)
            GlassPreset.RAINBOW_WAVE_GLASS -> (58 + op * 106).toInt().coerceIn(44, 176)
            // Pure Apple iOS 26 clear Liquid Glass: ultra-low transparent tint so background & blur shine right through!
            GlassPreset.LIQUID_GLASS -> (14 + op * 28).toInt().coerceIn(10, 44)
        }

        val (topTint, midTint, botTint) = when (settings.glassPreset) {
            GlassPreset.LIQUID_GLASS -> Triple(0xFFFFFFFF.toInt(), 0xFFEAF4FF.toInt(), 0xFFF5EEFF.toInt())
            GlassPreset.FROSTED_BLUR -> Triple(0xFFEEF2F7.toInt(), 0xFFDCE3EC.toInt(), 0xFFCBD5E3.toInt())
            GlassPreset.GLOSSY_CRYSTAL -> Triple(0xFF1A4380.toInt(), 0xFF0C224A.toInt(), 0xFF12366E.toInt())
            GlassPreset.MIDNIGHT_DARK_GLASS -> Triple(0xFF283048.toInt(), 0xFF141827.toInt(), 0xFF0A0D18.toInt())
            GlassPreset.RAINBOW_WAVE_GLASS -> Triple(cA, deepBase, cB)
            GlassPreset.CLEAN_MINIMAL -> Triple(0xFF141726.toInt(), 0xFF111422.toInt(), 0xFF0E111E.toInt())
        }

        if (panelSide != null) {
            canvas.save()
            iconPath.reset()
            iconPath.addRoundRect(0f, 0f, w, h, 14f * d, 14f * d, Path.Direction.CW)
            canvas.clipPath(iconPath)
            drawSingleBackdrop(canvas, 0f, w, h, palette, bgAlpha, topTint, midTint, botTint, blurNorm, gloss)
            canvas.restore()
            return
        }
        if (isSplitActiveNow()) {
            val (lB, rB) = KeyboardGeometry.splitBounds(w, isLandscapeNow(), 3f * d)
            val panelR = 14f * d
            listOf(lB, rB).forEach { (px1, px2) ->
                canvas.save()
                iconPath.reset()
                iconPath.addRoundRect(px1, 2f * d, px2, h - 2f * d, panelR, panelR, Path.Direction.CW)
                canvas.clipPath(iconPath)
                drawSingleBackdrop(canvas, px1, px2, h, palette, bgAlpha, topTint, midTint, botTint, blurNorm, gloss)
                canvas.restore()
            }
            return
        }
        drawSingleBackdrop(canvas, 0f, w, h, palette, bgAlpha, topTint, midTint, botTint, blurNorm, gloss)
    }

    private fun drawSingleBackdrop(
        canvas: Canvas,
        left: Float,
        right: Float,
        h: Float,
        palette: IntArray,
        bgAlpha: Int,
        topTint: Int,
        midTint: Int,
        botTint: Int,
        blurNorm: Float,
        gloss: Float
    ) {
        val w = right - left
        bgPaint.shader = LinearGradient(
            left, 0f, right, h,
            intArrayOf(
                RainbowColorEngine.withAlpha(topTint, bgAlpha),
                RainbowColorEngine.withAlpha(midTint, (bgAlpha * 0.90f).toInt()),
                RainbowColorEngine.withAlpha(botTint, bgAlpha)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(left, 0f, right, h, bgPaint)

        // Distinct surface finish per theme:
        // - LIQUID_GLASS: luminous pastel caustic pools + thick 3D molded double-bevel glass frame
        // - FROSTED_BLUR: heavy sandblasted matte micro-grain (zero shiny streaks!)
        // - GLOSSY_CRYSTAL: mirror-smooth wet sapphire lacquer top sheen (zero grain!)
        when (settings.glassPreset) {
            GlassPreset.LIQUID_GLASS -> {
                // Pure crystal-clear iOS 26 optical frame: crisp white/cyan/magenta prismatic rim only (zero milky wash!)
                val frameR = 14f * d
                val pad = 1.4f * d
                rimPaint.shader = LinearGradient(
                    left, 0f, right, h,
                    intArrayOf(0xD8FFFFFF.toInt(), 0x886FE8FF.toInt(), 0x88FF9CE8.toInt(), 0xB8FFFFFF.toInt()),
                    floatArrayOf(0f, 0.35f, 0.72f, 1f), Shader.TileMode.CLAMP
                )
                rimPaint.strokeWidth = 1.4f * d
                canvas.drawRoundRect(left + pad, pad, right - pad, h - pad, frameR, frameR, rimPaint)
                rimPaint.shader = null
                return
            }
            GlassPreset.FROSTED_BLUR -> {
                grainPaint.shader = frostedGrainShader
                grainPaint.alpha = (165 + blurNorm * 82).toInt().coerceIn(135, 248)
                canvas.drawRect(left, 0f, right, h, grainPaint)
                return
            }
            GlassPreset.GLOSSY_CRYSTAL -> {
                if (gloss > 0.05f) {
                    glossPaint.shader = LinearGradient(
                        left, 0f, left + w * 0.4f, h * 0.52f,
                        RainbowColorEngine.withAlpha(Color.WHITE, (76 * gloss).toInt()),
                        0x00FFFFFF,
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(left, 0f, right, h * 0.52f, glossPaint)
                }
                return
            }
            GlassPreset.MIDNIGHT_DARK_GLASS -> {
                grainPaint.shader = frostedGrainShader
                grainPaint.alpha = (72 + blurNorm * 95).toInt().coerceIn(42, 185)
                canvas.drawRect(left, 0f, right, h, grainPaint)
                orbPaint.shader = RadialGradient(
                    left + w * 0.3f, h * 0.38f, w * 0.36f,
                    intArrayOf(RainbowColorEngine.withAlpha(0xFF9FB8FF.toInt(), (30 + 30 * gloss).toInt()), 0x00FFFFFF),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(left + w * 0.3f, h * 0.38f, w * 0.36f, orbPaint)
                return
            }
            GlassPreset.CLEAN_MINIMAL -> return
            GlassPreset.RAINBOW_WAVE_GLASS -> {
                grainPaint.shader = frostedGrainShader
                grainPaint.alpha = (55 + blurNorm * 80).toInt().coerceIn(32, 155)
                canvas.drawRect(left, 0f, right, h, grainPaint)
            }
        }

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

        // Tactile jelly droplet spring wobble (scaleX/scaleY squish-and-rebound ~240ms) + press feedback
        val isPressed = pointers.values.any { it.key?.index == k.index && it.mode == 0 }
        val flashElapsedSec = if (flash != null) ((now - flash.startMs) / 1000f).coerceAtLeast(0f) else 1f
        val (jellyX, jellyY) = if (animState.liquidWobbleActive && flash != null) {
            LiquidGlassPhysics.jellyScale(flashElapsedSec, enabled = true, strength = animState.effectiveWaveStrength)
        } else 1f to 1f
        val baseScale = when {
            !animState.keyPopActive -> 1f
            isPressed -> 0.93f
            flashStrength > 0.4f -> 1f + (flashStrength - 0.4f) * 0.06f
            waveBoost > 0.05f -> 1f + waveBoost * 0.03f
            else -> 1f
        }
        val sx = baseScale * jellyX
        val sy = baseScale * jellyY

        canvas.save()
        if (sx != 1f || sy != 1f) {
            canvas.scale(sx, sy, k.rect.centerX(), k.rect.centerY())
        }
        tempRect.set(k.rect)

        val capsActive = k.action == "SHIFT" && shiftState != ShiftState.OFF
        val isActionKey = k.action == "ENTER"
        val isSpace = k.action == "SPACE"
        val isMutedSpecial = k.isSpecial && !isActionKey && !capsActive && !isSpace
        val r = min(radius, min(tempRect.width(), tempRect.height()) * 0.44f)
        val glassOp = (settings.glassOpacity / 100f).coerceIn(0.15f, 0.90f)
        val gloss = (settings.glossIntensity / 100f).coerceIn(0f, 1f)

        val labelColor: Int
        when {
            settings.glassPreset == GlassPreset.CLEAN_MINIMAL -> {
                val fill = if (isPressed) RainbowColorEngine.lerpColor(0xFF283052.toInt(), baseColor, 0.35f)
                else if (isMutedSpecial) 0xFF13172A.toInt()
                else 0xFF1E2440.toInt()
                shadowPaint.color = 0x55000000
                canvas.drawRoundRect(tempRect.left, tempRect.top + 1.6f * d, tempRect.right, tempRect.bottom + 1.6f * d, r, r, shadowPaint)
                keyPaint.shader = null
                keyPaint.color = RainbowColorEngine.withAlpha(fill, (175 + glassOp * 75).toInt().coerceIn(140, 250))
                canvas.drawRoundRect(tempRect, r, r, keyPaint)
                rimPaint.shader = null
                rimPaint.color = if (isPressed) Color.WHITE else 0x33FFFFFF
                rimPaint.strokeWidth = 0.8f * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                labelColor = Color.WHITE
            }

            settings.glassPreset == GlassPreset.LIQUID_GLASS -> {
                // Pure crystal-clear Apple iOS 26 Liquid Glass lens:
                // API 33+: live AGSL RuntimeShader (SDF Fresnel + prismatic chromatic rim + caustic bounce + water ripple)
                // API <=32: cached multi-layer transparent optical gradients + hairline chromatic edge strokes
                val pillR = min(radius + 4.5f * d, min(tempRect.width(), tempRect.height()) * 0.48f)
                val waveAge = if (flash != null && animState.waterRippleActive) {
                    LiquidGlassPhysics.rippleRadiusFrac(flashElapsedSec, animState.effectiveSpeed.coerceAtLeast(0.5f))
                } else 0f
                val waveAmp = if (flash != null && animState.waterRippleActive && waveAge < 1f) animState.effectiveWaveStrength else 0f
                val tapLX = if (flash != null && flash.tapX > 0f) (flash.tapX - tempRect.left).coerceIn(0f, tempRect.width()) else tempRect.width() * 0.5f
                val tapLY = if (flash != null && flash.tapY > 0f) (flash.tapY - tempRect.top).coerceIn(0f, tempRect.height()) else tempRect.height() * 0.5f

                // Ultra-soft ambient shadow only along lower edge (keeps glass bright & transparent!)
                shadowPaint.color = if (isActionKey) 0x380088FF else 0x26000000
                canvas.drawRoundRect(tempRect.left, tempRect.top + 1.8f * d, tempRect.right, tempRect.bottom + 1.8f * d, pillR, pillR, shadowPaint)

                val agsl = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    (liquidGlassShader as? LiquidGlassShaderHolder)?.configureKeycap(
                        left = tempRect.left, top = tempRect.top,
                        width = tempRect.width(), height = tempRect.height(),
                        radius = pillR,
                        glassAlpha = glassOp,
                        gloss = gloss,
                        isAction = isActionKey,
                        tapLocalX = tapLX, tapLocalY = tapLY,
                        waveAge = waveAge, waveAmp = waveAmp
                    )
                } else null

                if (agsl != null) {
                    keyPaint.shader = agsl
                    canvas.drawRoundRect(tempRect, pillR, pillR, keyPaint)
                    keyPaint.shader = null
                } else {
                    // Android 12 and below smooth zero-jank optical fallback
                    val bodyA = if (isActionKey) (84 + glassOp * 62).toInt().coerceIn(72, 160)
                    else (16 + glassOp * 28 + (if (isPressed || capsActive) 34 else 0)).toInt().coerceIn(14, 78)
                    val topCol = if (isActionKey) 0xFF3DA8FF.toInt() else 0xFFFFFFFF.toInt()
                    val botCol = if (isActionKey) 0xFF0078FF.toInt() else 0xFFD8EAFF.toInt()
                    keyPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.bottom,
                        RainbowColorEngine.withAlpha(topCol, bodyA + 14),
                        RainbowColorEngine.withAlpha(botCol, bodyA),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(tempRect, pillR, pillR, keyPaint)
                    if (gloss > 0.04f) {
                        val sheenH = tempRect.height() * 0.36f
                        glossPaint.shader = LinearGradient(
                            tempRect.left, tempRect.top, tempRect.left, tempRect.top + sheenH,
                            RainbowColorEngine.withAlpha(Color.WHITE, (96 * gloss).toInt().coerceIn(0, 140)),
                            0x00FFFFFF, Shader.TileMode.CLAMP
                        )
                        canvas.drawRoundRect(tempRect.left + 2f * d, tempRect.top + 1.2f * d, tempRect.right - 2f * d, tempRect.top + sheenH, pillR * 0.8f, pillR * 0.8f, glossPaint)
                        // Subtle bottom caustic bounce
                        val bounceH = tempRect.height() * 0.16f
                        glossPaint.shader = LinearGradient(
                            tempRect.left, tempRect.bottom - bounceH, tempRect.left, tempRect.bottom,
                            0x00FFFFFF, RainbowColorEngine.withAlpha(0xFFC8F4FF.toInt(), (78 * gloss).toInt()), Shader.TileMode.CLAMP
                        )
                        canvas.drawRoundRect(tempRect.left + 2.5f * d, tempRect.bottom - bounceH, tempRect.right - 2.5f * d, tempRect.bottom - 1f * d, pillR * 0.6f, pillR * 0.6f, glossPaint)
                    }
                    // Expanding translucent water-ripple ring inside the key on tap
                    if (waveAmp > 0.02f && waveAge in 0.01f..0.99f) {
                        val rr = hypot(tempRect.width(), tempRect.height()) * 0.72f * (1f - (1f - waveAge) * (1f - waveAge))
                        ripplePaint.color = RainbowColorEngine.withAlpha(Color.WHITE, ((1f - waveAge) * 195f * waveAmp).toInt().coerceIn(0, 210))
                        ripplePaint.strokeWidth = (2.4f * d * (1f - waveAge * 0.5f)).coerceAtLeast(1f)
                        canvas.save()
                        iconPath.reset()
                        iconPath.addRoundRect(tempRect, pillR, pillR, Path.Direction.CW)
                        canvas.clipPath(iconPath)
                        canvas.drawCircle(tempRect.left + tapLX, tempRect.top + tapLY, rr, ripplePaint)
                        canvas.restore()
                    }
                }

                // Crisp prismatic chromatic edge rim (cyan -> white -> magenta -> white, matching iOS 26 reference!)
                rimPaint.shader = LinearGradient(
                    tempRect.left, tempRect.top, tempRect.right, tempRect.bottom,
                    intArrayOf(
                        RainbowColorEngine.withAlpha(Color.WHITE, if (isPressed) 255 else (195 + 55 * gloss).toInt().coerceIn(155, 250)),
                        RainbowColorEngine.withAlpha(0xFF6FE8FF.toInt(), (110 + 95 * gloss).toInt().coerceIn(90, 225)),
                        RainbowColorEngine.withAlpha(0xFFFFA8EE.toInt(), (95 + 88 * gloss).toInt().coerceIn(80, 208)),
                        RainbowColorEngine.withAlpha(Color.WHITE, (150 + 75 * gloss).toInt().coerceIn(120, 235))
                    ),
                    floatArrayOf(0f, 0.36f, 0.72f, 1f), Shader.TileMode.CLAMP
                )
                rimPaint.strokeWidth = (if (isPressed) 1.5f else 1.05f) * d
                canvas.drawRoundRect(tempRect, pillR, pillR, rimPaint)
                rimPaint.shader = null

                // Pure white floating glyphs (high contrast scrim only right behind each character, never darkening glass!)
                labelColor = Color.WHITE
            }

            settings.glassPreset == GlassPreset.FROSTED_BLUR -> {
                // True Matte Sandblasted Frosted Glass: dense velvety diffusion, NO glossy streak, NO double-bevel!
                val fr = min(radius, min(tempRect.width(), tempRect.height()) * 0.34f)
                shadowPaint.color = 0x262B3A52
                canvas.drawRoundRect(tempRect.left, tempRect.top + 1.4f * d, tempRect.right, tempRect.bottom + 1.4f * d, fr, fr, shadowPaint)

                val frostA = ((if (isMutedSpecial) 142 else 166) + glassOp * 68).toInt().coerceIn(130, 236)
                if (isActionKey) {
                    keyPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.bottom,
                        RainbowColorEngine.withAlpha(0xFF607899.toInt(), (188 + glassOp * 55).toInt().coerceIn(170, 244)),
                        RainbowColorEngine.withAlpha(0xFF4A6182.toInt(), (200 + glassOp * 46).toInt().coerceIn(182, 248)),
                        Shader.TileMode.CLAMP
                    )
                } else {
                    val baseTop = if (isPressed || capsActive) 0xFFFFFFFF.toInt() else if (isMutedSpecial) 0xFFD9E1EB.toInt() else 0xFFF5F7FA.toInt()
                    val baseBot = if (isPressed || capsActive) 0xFFE6ECF5.toInt() else if (isMutedSpecial) 0xFFCDD6E3.toInt() else 0xFFE6ECF3.toInt()
                    keyPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.bottom,
                        RainbowColorEngine.withAlpha(baseTop, frostA),
                        RainbowColorEngine.withAlpha(baseBot, frostA),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(tempRect, fr, fr, keyPaint)

                // Soft etched matte hairline border (zero glossy top shine!)
                rimPaint.shader = null
                rimPaint.color = if (isPressed) 0xAAFFFFFF.toInt() else if (isActionKey) 0x44FFFFFF else 0x66FFFFFF
                rimPaint.strokeWidth = 0.8f * d
                canvas.drawRoundRect(tempRect, fr, fr, rimPaint)
                rimPaint.color = 0x246A7A94
                rimPaint.strokeWidth = 0.5f * d
                canvas.drawRoundRect(tempRect.left, tempRect.top + 0.6f * d, tempRect.right, tempRect.bottom + 0.6f * d, fr, fr, rimPaint)

                labelColor = if (isActionKey) Color.WHITE else 0xFF222C3D.toInt()
            }

            settings.glassPreset == GlassPreset.GLOSSY_CRYSTAL -> {
                // True High-Shine Wet Lacquer / Aqua Glossy Effect:
                // Rich dark sapphire jewel body + HARD-EDGED mirror reflection dome + bright caustic bounce!
                shadowPaint.color = 0x80000818.toInt()
                canvas.drawRoundRect(tempRect.left, tempRect.top + 2.8f * d, tempRect.right, tempRect.bottom + 2.8f * d, r, r, shadowPaint)

                val bodyA = (170 + glassOp * 76).toInt().coerceIn(145, 246)
                val topColor: Int
                val botColor: Int
                if (isActionKey) {
                    topColor = RainbowColorEngine.withAlpha(0xFF1EE2FF.toInt(), bodyA)
                    botColor = RainbowColorEngine.withAlpha(0xFF006EFF.toInt(), (bodyA + 12).coerceAtMost(250))
                } else if (isPressed || capsActive) {
                    topColor = RainbowColorEngine.withAlpha(0xFF4CA4FF.toInt(), bodyA)
                    botColor = RainbowColorEngine.withAlpha(0xFF1C56BF.toInt(), bodyA)
                } else if (isMutedSpecial) {
                    topColor = RainbowColorEngine.withAlpha(0xFF1C3A6E.toInt(), bodyA)
                    botColor = RainbowColorEngine.withAlpha(0xFF0B1C3D.toInt(), bodyA)
                } else {
                    topColor = RainbowColorEngine.withAlpha(0xFF3372CC.toInt(), bodyA)
                    botColor = RainbowColorEngine.withAlpha(0xFF10326E.toInt(), bodyA)
                }
                if ((isPressed && animState.keyPopActive) || flashStrength > 0.12f || isActionKey) {
                    haloPaint.color = RainbowColorEngine.withAlpha(0xFF40D8FF.toInt(), ((if (isActionKey) 66 else 56) + flashStrength * 110).toInt().coerceIn(0, 178))
                    haloPaint.strokeWidth = (3.4f + flashStrength * 1.8f) * d
                    canvas.drawRoundRect(tempRect, r, r, haloPaint)
                }
                keyPaint.shader = LinearGradient(tempRect.left, tempRect.top, tempRect.left, tempRect.bottom, topColor, botColor, Shader.TileMode.CLAMP)
                canvas.drawRoundRect(tempRect, r, r, keyPaint)

                // Signature HARD-EDGED wet mirror reflection dome across upper 47% (unmistakably glossy!)
                if (gloss > 0.04f) {
                    val splitY = tempRect.top + tempRect.height() * 0.47f
                    canvas.save()
                    iconPath.reset()
                    iconPath.addRoundRect(tempRect.left + 1.0f * d, tempRect.top + 1.0f * d, tempRect.right - 1.0f * d, tempRect.bottom - 1.0f * d, r, r, Path.Direction.CW)
                    canvas.clipPath(iconPath)
                    glossPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, splitY,
                        RainbowColorEngine.withAlpha(Color.WHITE, ((if (isPressed) 242 else 218) * gloss).toInt().coerceIn(0, 248)),
                        RainbowColorEngine.withAlpha(Color.WHITE, ((if (isPressed) 98 else 72) * gloss).toInt().coerceIn(0, 128)),
                        Shader.TileMode.CLAMP
                    )
                    // Sharp glossy horizon arc cut at 47% height
                    iconPath.reset()
                    iconPath.moveTo(tempRect.left - 2f * d, tempRect.top - 2f * d)
                    iconPath.lineTo(tempRect.right + 2f * d, tempRect.top - 2f * d)
                    iconPath.lineTo(tempRect.right + 2f * d, splitY - 2f * d)
                    iconPath.quadTo(tempRect.centerX(), splitY + 4.5f * d, tempRect.left - 2f * d, splitY - 2f * d)
                    iconPath.close()
                    canvas.drawPath(iconPath, glossPaint)

                    // Bright bottom wet caustic bounce arc
                    val bounceH = tempRect.height() * 0.22f
                    glossPaint.shader = LinearGradient(
                        tempRect.left, tempRect.bottom - bounceH, tempRect.left, tempRect.bottom,
                        0x0080ECFF,
                        RainbowColorEngine.withAlpha(0xFF8BEFFF.toInt(), (115 * gloss).toInt().coerceIn(0, 145)),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(
                        tempRect.left + 2.5f * d, tempRect.bottom - bounceH,
                        tempRect.right - 2.5f * d, tempRect.bottom - 1.0f * d,
                        r * 0.5f, r * 0.5f, glossPaint
                    )
                    canvas.restore()
                }

                rimPaint.shader = LinearGradient(
                    tempRect.left, tempRect.top, tempRect.left, tempRect.bottom,
                    RainbowColorEngine.withAlpha(Color.WHITE, (185 + 65 * gloss).toInt().coerceIn(140, 252)),
                    RainbowColorEngine.withAlpha(0xFF42C8FF.toInt(), (120 + 80 * gloss).toInt().coerceIn(90, 215)),
                    Shader.TileMode.CLAMP
                )
                rimPaint.strokeWidth = (if (isPressed) 1.45f else 1.05f) * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                rimPaint.shader = null
                labelColor = Color.WHITE
            }

            settings.glassPreset == GlassPreset.MIDNIGHT_DARK_GLASS -> {
                shadowPaint.color = 0x6A000000
                canvas.drawRoundRect(tempRect.left, tempRect.top + 2.5f * d, tempRect.right, tempRect.bottom + 2.2f * d, r, r, shadowPaint)
                val base = if (isMutedSpecial) 0xFF151929.toInt() else 0xFF252C44.toInt()
                val lift = if (isPressed || capsActive) 0xFF47547A.toInt() else base
                val keyTopColor = if (isActionKey) {
                    RainbowColorEngine.withAlpha(0xFF3E68E6.toInt(), (176 + glassOp * 65).toInt().coerceIn(145, 244))
                } else {
                    RainbowColorEngine.withAlpha(RainbowColorEngine.lerpColor(lift, Color.WHITE, if (isPressed) 0.25f else 0.10f), (118 + glassOp * 120).toInt().coerceIn(88, 238))
                }
                val keyBotColor = if (isActionKey) {
                    RainbowColorEngine.withAlpha(0xFF213C9E.toInt(), (192 + glassOp * 55).toInt().coerceIn(160, 246))
                } else {
                    RainbowColorEngine.withAlpha(lift, (136 + glassOp * 108).toInt().coerceIn(104, 244))
                }
                keyPaint.shader = LinearGradient(tempRect.left, tempRect.top, tempRect.left, tempRect.bottom, keyTopColor, keyBotColor, Shader.TileMode.CLAMP)
                canvas.drawRoundRect(tempRect, r, r, keyPaint)
                if (gloss > 0.04f) {
                    val glossH = tempRect.height() * 0.36f
                    glossPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.top + glossH,
                        RainbowColorEngine.withAlpha(Color.WHITE, (92 * gloss).toInt()), 0x00FFFFFF, Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(tempRect.left + 1.5f * d, tempRect.top + 1.2f * d, tempRect.right - 1.5f * d, tempRect.top + glossH, r * 0.78f, r * 0.78f, glossPaint)
                }
                rimPaint.shader = LinearGradient(
                    tempRect.left, tempRect.top, tempRect.right, tempRect.bottom,
                    RainbowColorEngine.withAlpha(Color.WHITE, (150 * (0.45f + 0.55f * gloss)).toInt().coerceIn(75, 210)),
                    RainbowColorEngine.withAlpha(0xFF9FB0D8.toInt(), 48), Shader.TileMode.CLAMP
                )
                rimPaint.strokeWidth = 0.95f * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                rimPaint.shader = null
                labelColor = Color.WHITE
            }

            settings.keyColorMode == KeyColorMode.DISTINCT_FILL -> {
                shadowPaint.color = 0x6A000000
                canvas.drawRoundRect(tempRect.left, tempRect.top + 2.8f * d, tempRect.right, tempRect.bottom + 2.8f * d, r, r, shadowPaint)

                if (isMutedSpecial) {
                    val darkTop = RainbowColorEngine.withAlpha(RainbowColorEngine.lerpColor(0xFF1C213D.toInt(), baseColor, if (isPressed) 0.50f else 0.18f), (132 + glassOp * 95).toInt().coerceIn(80, 235))
                    val darkBot = RainbowColorEngine.withAlpha(RainbowColorEngine.lerpColor(0xFF0D1023.toInt(), baseColor, if (isPressed) 0.36f else 0.10f), (148 + glassOp * 90).toInt().coerceIn(92, 240))
                    keyPaint.shader = LinearGradient(tempRect.left, tempRect.top, tempRect.left, tempRect.bottom, darkTop, darkBot, Shader.TileMode.CLAMP)
                    canvas.drawRoundRect(tempRect, r, r, keyPaint)
                    labelColor = Color.WHITE
                } else {
                    val topTint = RainbowColorEngine.vividShade(baseColor, -10f, if (isPressed || capsActive) 1.12f else 1.0f, satFloor = 0.72f)
                    val botTint = RainbowColorEngine.vividShade(baseColor, +14f, if (isSpace) 0.68f else 0.78f, satFloor = 0.78f)
                    val topA = 108 + (glassOp * 115).toInt()
                    val botA = 122 + (glassOp * 108).toInt()
                    if ((isPressed && animState.keyPopActive) || flashStrength > 0.15f || waveBoost > 0.22f || isActionKey) {
                        val glowA = (if (isActionKey) 54 else 0) + (flashStrength * 105).toInt() + (waveBoost * 65).toInt()
                        haloPaint.color = RainbowColorEngine.withAlpha(baseColor, glowA.coerceIn(0, 175))
                        haloPaint.strokeWidth = (4.2f + flashStrength * 2.2f) * d
                        canvas.drawRoundRect(tempRect, r, r, haloPaint)
                    }
                    keyPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.right, tempRect.bottom,
                        RainbowColorEngine.withAlpha(topTint, topA.coerceIn(72, 240)),
                        RainbowColorEngine.withAlpha(botTint, botA.coerceIn(82, 244)),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(tempRect, r, r, keyPaint)
                    labelColor = RainbowColorEngine.contrastTextColor(RainbowColorEngine.lerpColor(topTint, botTint, 0.5f))
                }

                if (gloss > 0.04f) {
                    val glossH = tempRect.height() * 0.40f
                    val topAlpha = ((if (isPressed) 155 else 118) * gloss).toInt().coerceIn(0, 195)
                    glossPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.top + glossH,
                        RainbowColorEngine.withAlpha(Color.WHITE, topAlpha),
                        0x00FFFFFF,
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(
                        tempRect.left + 1.5f * d, tempRect.top + 1.2f * d,
                        tempRect.right - 1.5f * d, tempRect.top + glossH,
                        r * 0.80f, r * 0.80f, glossPaint
                    )
                }

                val rimTopA = if (isPressed || flashStrength > 0.3f) 245 else (115 + 95 * gloss).toInt().coerceIn(60, 225)
                val rimBotA = if (isPressed) 190 else (38 + 40 * gloss).toInt().coerceIn(25, 110)
                rimPaint.shader = LinearGradient(
                    tempRect.left, tempRect.top, tempRect.right, tempRect.bottom,
                    RainbowColorEngine.withAlpha(Color.WHITE, rimTopA),
                    RainbowColorEngine.withAlpha(baseColor, rimBotA),
                    Shader.TileMode.CLAMP
                )
                rimPaint.strokeWidth = (if (isPressed || flashStrength > 0.3f) 1.5f else 0.95f) * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                rimPaint.shader = null
            }

            settings.keyColorMode == KeyColorMode.GLOW_GLASS -> {
                shadowPaint.color = 0x77000000
                canvas.drawRoundRect(tempRect.left, tempRect.top + 2.4f * d, tempRect.right, tempRect.bottom + 2.4f * d, r, r, shadowPaint)

                keyPaint.shader = null
                val baseA = (120 + glassOp * 95).toInt().coerceIn(80, 225)
                val tintAlpha = (if (isMutedSpecial) 42 else 82) + (flashStrength * 110).toInt() + (waveBoost * 56).toInt()
                keyPaint.color = RainbowColorEngine.withAlpha(0xFF0A0D1E.toInt(), baseA)
                canvas.drawRoundRect(tempRect, r, r, keyPaint)
                keyPaint.color = RainbowColorEngine.withAlpha(baseColor, tintAlpha.coerceIn(0, 220))
                canvas.drawRoundRect(tempRect, r, r, keyPaint)

                if (gloss > 0.04f) {
                    val glossH = tempRect.height() * 0.40f
                    glossPaint.shader = LinearGradient(
                        tempRect.left, tempRect.top, tempRect.left, tempRect.top + glossH,
                        RainbowColorEngine.withAlpha(Color.WHITE, (96 * gloss).toInt()), 0x00FFFFFF, Shader.TileMode.CLAMP
                    )
                    canvas.drawRoundRect(tempRect.left + 1.5f * d, tempRect.top + 1.2f * d, tempRect.right - 1.5f * d, tempRect.top + glossH, r * 0.78f, r * 0.78f, glossPaint)
                }

                rimPaint.shader = LinearGradient(
                    tempRect.left, tempRect.top, tempRect.right, tempRect.bottom,
                    RainbowColorEngine.withAlpha(Color.WHITE, (145 + 80 * gloss).toInt().coerceIn(90, 245)),
                    RainbowColorEngine.withAlpha(baseColor, 145),
                    Shader.TileMode.CLAMP
                )
                rimPaint.strokeWidth = (if (isPressed) 1.6f else 1.0f) * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                rimPaint.shader = null
                labelColor = Color.WHITE
            }

            else -> {
                keyPaint.shader = null
                keyPaint.color = if (isPressed || flashStrength > 0.35f) {
                    RainbowColorEngine.withAlpha(baseColor, (125 + flashStrength * 115).toInt().coerceIn(0, 240))
                } else {
                    RainbowColorEngine.withAlpha(0xFF060711.toInt(), (135 + glassOp * 95).toInt().coerceIn(90, 230))
                }
                canvas.drawRoundRect(tempRect, r, r, keyPaint)
                haloPaint.color = RainbowColorEngine.withAlpha(baseColor, (90 + waveBoost * 105 + flashStrength * 120).toInt().coerceIn(0, 225))
                haloPaint.strokeWidth = (4.2f + flashStrength * 2.0f) * d
                canvas.drawRoundRect(tempRect, r, r, haloPaint)
                rimPaint.shader = null
                rimPaint.color = if (isPressed) Color.WHITE else RainbowColorEngine.withAlpha(baseColor, 250)
                rimPaint.strokeWidth = 1.45f * d
                canvas.drawRoundRect(tempRect, r, r, rimPaint)
                labelColor = if (isPressed) Color.WHITE else RainbowColorEngine.lerpColor(baseColor, Color.WHITE, 0.48f)
            }
        }

        // Sleek spacebar accent bar (subtle silver/blue pill on glass themes, rainbow on Rainbow Glass)
        if (isSpace) {
            val barW = tempRect.width() * 0.42f
            val barY = tempRect.bottom - 5.5f * d
            if (settings.glassPreset == GlassPreset.RAINBOW_WAVE_GLASS) {
                keyPaint.shader = LinearGradient(
                    tempRect.centerX() - barW / 2f, barY, tempRect.centerX() + barW / 2f, barY,
                    RainbowColorEngine.shiftHue(palette[0], displayedTapHueShift),
                    RainbowColorEngine.shiftHue(palette[palette.size / 2], displayedTapHueShift),
                    Shader.TileMode.CLAMP
                )
            } else {
                keyPaint.shader = null
                keyPaint.color = when (settings.glassPreset) {
                    GlassPreset.MIDNIGHT_DARK_GLASS, GlassPreset.CLEAN_MINIMAL, GlassPreset.GLOSSY_CRYSTAL, GlassPreset.LIQUID_GLASS -> 0x77FFFFFF
                    else -> 0x44222C3D
                }
            }
            canvas.drawRoundRect(
                tempRect.centerX() - barW / 2f, barY - 1.3f * d,
                tempRect.centerX() + barW / 2f, barY + 1.3f * d,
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

        // Scale font, corner radius, and icons dynamically with resized panel dimensions!
        val minKeyDim = min(tempRect.width(), tempRect.height())
        val iconR = (minKeyDim * 0.25f).coerceIn(5.5f * d, 13f * d)
        val scaleBase = (minKeyDim / (42f * d)).coerceIn(0.68f, 1.38f)
        val textSizeDp = when {
            k.action == "SPACE" -> 11.2f * scaleBase
            k.label.length >= 4 -> 11.0f * scaleBase
            k.label.length >= 2 -> 13.0f * scaleBase
            k.rect.height() < 36f * d -> 14.8f * scaleBase
            else -> 18.2f * scaleBase
        }
        when {
            k.action == "SHIFT" -> drawShiftIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR, labelColor, shiftState != ShiftState.OFF)
            k.action == "DEL" -> drawBackspaceIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR * 1.18f, labelColor)
            k.action == "ENTER" && k.label == "↵" -> drawEnterIcon(canvas, tempRect.centerX(), tempRect.centerY(), iconR * 1.12f, labelColor)
            else -> {
                txtPaint.textSize = textSizeDp * d
                val fm = txtPaint.fontMetrics
                val baseline = tempRect.centerY() - (fm.ascent + fm.descent) / 2f
                // Tight contrast shadow ONLY directly behind glyph (never darkens clear Liquid Glass body!)
                txtPaint.color = if (labelColor == Color.WHITE) {
                    if (settings.glassPreset == GlassPreset.LIQUID_GLASS) 0xB8000000.toInt() else 0x66000000
                } else 0x55FFFFFF
                canvas.drawText(k.label, tempRect.centerX(), baseline + 1.0f * d, txtPaint)
                txtPaint.color = if (k.action == "SPACE") RainbowColorEngine.withAlpha(labelColor, 232) else labelColor
                canvas.drawText(k.label, tempRect.centerX(), baseline, txtPaint)
            }
        }

        // Subtle top-right number/alternate hint (scales cleanly when floating panel resizes)
        if (k.hint != null) {
            hintPaint.textSize = (9.2f * scaleBase).coerceIn(7.0f, 12.5f) * d
            if (labelColor == Color.WHITE) {
                hintPaint.color = 0xAA000A20.toInt()
                canvas.drawText(k.hint, tempRect.right - 4f * d, tempRect.top + hintPaint.textSize + 2.2f * d, hintPaint)
            }
            hintPaint.color = RainbowColorEngine.withAlpha(labelColor, if (labelColor == Color.WHITE) 225 else 185)
            canvas.drawText(k.hint, tempRect.right - 4f * d, tempRect.top + hintPaint.textSize + 1.4f * d, hintPaint)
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

        popupPaint.shader = LinearGradient(
            left, top, left, top + ph,
            RainbowColorEngine.withAlpha(popupColor, 225),
            RainbowColorEngine.withAlpha(RainbowColorEngine.lerpColor(popupColor, 0xFF0E1020.toInt(), 0.40f), 240),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(tempRect, radius * 1.15f, radius * 1.15f, popupPaint)
        glossPaint.shader = LinearGradient(left, top, left, top + ph * 0.42f, 0x80FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(left + 2f * d, top + 1.5f * d, left + pw - 2f * d, top + ph * 0.42f, radius, radius, glossPaint)
        rimPaint.shader = LinearGradient(left, top, left + pw, top + ph, Color.WHITE, 0x88FFFFFF.toInt(), Shader.TileMode.CLAMP)
        rimPaint.strokeWidth = 1.15f * d
        canvas.drawRoundRect(tempRect, radius * 1.15f, radius * 1.15f, rimPaint)
        rimPaint.shader = null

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
