package com.custom.rainbowwavekeyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

enum class FloatingSide { LEFT, RIGHT }

enum class ResizeHandle {
    NONE, MOVE,
    TL, TR, BL, BR,
    TOP, BOTTOM, LEFT, RIGHT
}

data class FloatingPanelRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
) {
    fun toIntRect(): Rect = Rect(
        x.toInt(),
        y.toInt(),
        (x + width).toInt(),
        (y + height).toInt()
    )
}

data class FloatingLayoutState(
    val left: FloatingPanelRect,
    val right: FloatingPanelRect,
    val syncSize: Boolean = false
)

/** Pure-Kotlin geometry, clamping, 8-handle resize & persistence math (covered by JVM unit tests). */
object FloatingPanelMath {
    const val MIN_WIDTH_DP = 148f
    const val MAX_WIDTH_FRAC = 0.62f
    const val MIN_HEIGHT_DP = 140f
    const val MAX_HEIGHT_FRAC = 0.88f

    fun defaultRects(screenW: Float, screenH: Float, density: Float): FloatingLayoutState {
        val safeW = screenW.coerceAtLeast(320f * density)
        val safeH = screenH.coerceAtLeast(220f * density)
        val margin = 10f * density
        val bottomMargin = 10f * density
        val panelW = (safeW * 0.36f).coerceIn(MIN_WIDTH_DP * density, safeW * 0.45f)
        val panelH = (safeH * 0.62f).coerceIn(MIN_HEIGHT_DP * density, (safeH - bottomMargin - margin).coerceAtLeast(MIN_HEIGHT_DP * density))
        val y = (safeH - panelH - bottomMargin).coerceAtLeast(margin)
        val left = FloatingPanelRect(margin, y, panelW, panelH)
        val right = FloatingPanelRect((safeW - panelW - margin).coerceAtLeast(margin), y, panelW, panelH)
        return FloatingLayoutState(left, right, syncSize = false)
    }

    fun clamp(
        r: FloatingPanelRect,
        screenW: Float,
        screenH: Float,
        density: Float
    ): FloatingPanelRect {
        val minW = min(MIN_WIDTH_DP * density, screenW * 0.48f)
        val maxW = (screenW * MAX_WIDTH_FRAC).coerceAtLeast(minW)
        val minH = min(MIN_HEIGHT_DP * density, screenH * 0.82f)
        val maxH = (screenH * MAX_HEIGHT_FRAC).coerceAtLeast(minH)
        val w = r.width.coerceIn(minW, maxW)
        val h = r.height.coerceIn(minH, maxH)
        val x = r.x.coerceIn(0f, (screenW - w).coerceAtLeast(0f))
        val y = r.y.coerceIn(0f, (screenH - h).coerceAtLeast(0f))
        return FloatingPanelRect(x, y, w, h)
    }

    fun resizeFromHandle(
        start: FloatingPanelRect,
        handle: ResizeHandle,
        dx: Float,
        dy: Float,
        screenW: Float,
        screenH: Float,
        density: Float
    ): FloatingPanelRect {
        val minW = min(MIN_WIDTH_DP * density, screenW * 0.48f)
        val maxW = (screenW * MAX_WIDTH_FRAC).coerceAtLeast(minW)
        val minH = min(MIN_HEIGHT_DP * density, screenH * 0.82f)
        val maxH = (screenH * MAX_HEIGHT_FRAC).coerceAtLeast(minH)

        var l = start.x
        var t = start.y
        var r = start.x + start.width
        var b = start.y + start.height

        if (handle == ResizeHandle.MOVE) {
            return clamp(FloatingPanelRect(start.x + dx, start.y + dy, start.width, start.height), screenW, screenH, density)
        }
        when (handle) {
            ResizeHandle.TL, ResizeHandle.LEFT, ResizeHandle.BL -> l += dx
            ResizeHandle.TR, ResizeHandle.RIGHT, ResizeHandle.BR -> r += dx
            else -> Unit
        }
        when (handle) {
            ResizeHandle.TL, ResizeHandle.TOP, ResizeHandle.TR -> t += dy
            ResizeHandle.BL, ResizeHandle.BOTTOM, ResizeHandle.BR -> b += dy
            else -> Unit
        }

        // Clamp width anchoring the opposite edge.
        var w = r - l
        if (w < minW) {
            if (handle == ResizeHandle.TL || handle == ResizeHandle.LEFT || handle == ResizeHandle.BL) l = r - minW
            else r = l + minW
            w = minW
        } else if (w > maxW) {
            if (handle == ResizeHandle.TL || handle == ResizeHandle.LEFT || handle == ResizeHandle.BL) l = r - maxW
            else r = l + maxW
            w = maxW
        }

        // Clamp height anchoring the opposite edge.
        var h = b - t
        if (h < minH) {
            if (handle == ResizeHandle.TL || handle == ResizeHandle.TOP || handle == ResizeHandle.TR) t = b - minH
            else b = t + minH
            h = minH
        } else if (h > maxH) {
            if (handle == ResizeHandle.TL || handle == ResizeHandle.TOP || handle == ResizeHandle.TR) t = b - maxH
            else b = t + maxH
            h = maxH
        }

        return clamp(FloatingPanelRect(l, t, w, h), screenW, screenH, density)
    }

    /** True only inside Left or Right floating panel rects — center gap returns false for pass-through! */
    fun isPointInTouchable(x: Float, y: Float, left: FloatingPanelRect, right: FloatingPanelRect): Boolean {
        val inLeft = x >= left.x && x <= left.x + left.width && y >= left.y && y <= left.y + left.height
        val inRight = x >= right.x && x <= right.x + right.width && y >= right.y && y <= right.y + right.height
        return inLeft || inRight
    }

    /** Dual-panel QWERTY split rows matching exact requested keys with corner digit hints. */
    val leftAlphaRows: List<List<String>> = listOf(
        listOf("q", "w", "e", "r", "t"),
        listOf("a", "s", "d", "f", "g"),
        listOf("SHIFT", "z", "x", "c", "v")
    )
    val rightAlphaRows: List<List<String>> = listOf(
        listOf("y", "u", "i", "o", "p"),
        listOf("h", "j", "k", "l"),
        listOf("b", "n", "m", "DEL")
    )
    val digitHintMap: Map<String, String> = mapOf(
        "q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5",
        "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0"
    )
}

object SplitLayoutStore {
    private const val PREFS = "rainbow_kb_split_landscape_v1"
    private const val K_LX = "leftX"
    private const val K_LY = "leftY"
    private const val K_LW = "leftWidth"
    private const val K_LH = "leftHeight"
    private const val K_RX = "rightX"
    private const val K_RY = "rightY"
    private const val K_RW = "rightWidth"
    private const val K_RH = "rightHeight"
    private const val K_SYNC = "syncSize"

    fun load(ctx: Context, screenW: Float, screenH: Float, density: Float): FloatingLayoutState {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val def = FloatingPanelMath.defaultRects(screenW, screenH, density)
        if (!p.contains(K_LW) || !p.contains(K_RW)) return def
        val left = FloatingPanelMath.clamp(
            FloatingPanelRect(
                p.getFloat(K_LX, def.left.x),
                p.getFloat(K_LY, def.left.y),
                p.getFloat(K_LW, def.left.width),
                p.getFloat(K_LH, def.left.height)
            ),
            screenW, screenH, density
        )
        val right = FloatingPanelMath.clamp(
            FloatingPanelRect(
                p.getFloat(K_RX, def.right.x),
                p.getFloat(K_RY, def.right.y),
                p.getFloat(K_RW, def.right.width),
                p.getFloat(K_RH, def.right.height)
            ),
            screenW, screenH, density
        )
        return FloatingLayoutState(left, right, p.getBoolean(K_SYNC, false))
    }

    fun save(ctx: Context, state: FloatingLayoutState) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(K_LX, state.left.x)
            .putFloat(K_LY, state.left.y)
            .putFloat(K_LW, state.left.width)
            .putFloat(K_LH, state.left.height)
            .putFloat(K_RX, state.right.x)
            .putFloat(K_RY, state.right.y)
            .putFloat(K_RW, state.right.width)
            .putFloat(K_RH, state.right.height)
            .putBoolean(K_SYNC, state.syncSize)
            .apply()
    }
}

/**
 * Glowing cyan-blue border frame + 4 bold L-shaped corner handles + 4 edge pill handles
 * shown independently on each floating panel during Adjust Layout Mode.
 */
class AdjustOverlayView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * d
        color = 0xFF1EC2FF.toInt()
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.6f * d
        color = 0x441EC2FF
    }
    private val cyanHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5.0f * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFF28BFFF.toInt()
    }
    private val path = Path()
    private val rect = RectF()

    var onGestureStart: ((ResizeHandle, Float, Float) -> Unit)? = null
    var onGestureMove: ((Float, Float) -> Unit)? = null
    var onGestureEnd: (() -> Unit)? = null

    private var activeHandle = ResizeHandle.NONE
    private var startRawX = 0f
    private var startRawY = 0f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 10f || h <= 10f) return
        val inset = 2.8f * d
        val r = 13f * d
        rect.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(rect, r, r, glowPaint)
        canvas.drawRoundRect(rect, r, r, borderPaint)

        // 4 bold rounded cyan L-shaped corner handles (exact match to reference!)
        val len = 18f * d
        fun drawCorner(cx: Float, cy: Float, sx: Float, sy: Float) {
            path.reset()
            path.moveTo(cx + sx * len, cy)
            path.lineTo(cx, cy)
            path.lineTo(cx, cy + sy * len)
            canvas.drawPath(path, cyanHandlePaint)
        }
        drawCorner(rect.left, rect.top, 1f, 1f)
        drawCorner(rect.right, rect.top, -1f, 1f)
        drawCorner(rect.left, rect.bottom, 1f, -1f)
        drawCorner(rect.right, rect.bottom, -1f, -1f)

        // 4 bold cyan pill edge handles (top, bottom, left, right)
        val eh = 13f * d
        canvas.drawLine(w / 2f - eh, rect.top, w / 2f + eh, rect.top, cyanHandlePaint)
        canvas.drawLine(w / 2f - eh, rect.bottom, w / 2f + eh, rect.bottom, cyanHandlePaint)
        canvas.drawLine(rect.left, h / 2f - eh, rect.left, h / 2f + eh, cyanHandlePaint)
        canvas.drawLine(rect.right, h / 2f - eh, rect.right, h / 2f + eh, cyanHandlePaint)
    }

    private fun hitHandle(x: Float, y: Float): ResizeHandle {
        val w = width.toFloat()
        val h = height.toFloat()
        val cornerZone = 34f * d
        val edgeZone = 24f * d
        return when {
            hypot(x, y) <= cornerZone -> ResizeHandle.TL
            hypot(w - x, y) <= cornerZone -> ResizeHandle.TR
            hypot(x, h - y) <= cornerZone -> ResizeHandle.BL
            hypot(w - x, h - y) <= cornerZone -> ResizeHandle.BR
            y <= edgeZone -> ResizeHandle.TOP
            y >= h - edgeZone -> ResizeHandle.BOTTOM
            x <= edgeZone -> ResizeHandle.LEFT
            x >= w - edgeZone -> ResizeHandle.RIGHT
            else -> ResizeHandle.MOVE
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeHandle = hitHandle(event.x, event.y)
                startRawX = event.rawX
                startRawY = event.rawY
                onGestureStart?.invoke(activeHandle, startRawX, startRawY)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHandle != ResizeHandle.NONE) {
                    onGestureMove?.invoke(event.rawX - startRawX, event.rawY - startRawY)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeHandle = ResizeHandle.NONE
                onGestureEnd?.invoke()
                return true
            }
        }
        return false
    }
}

/**
 * Self-contained floating thumb panel holding a compact suggestion/menu header,
 * a shared-state RainbowKeysView half, and the Adjust Layout overlay toolbar + 8 handles.
 */
class FloatingPanelFrame(
    context: Context,
    val side: FloatingSide,
    val keysView: RainbowKeysView
) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private val uiHandler = Handler(Looper.getMainLooper())
    val headerBar: LinearLayout
    val menuBtn: TextView?
    val dragHandle: TextView
    val suggestionChip: TextView
    val adjustToolbar: LinearLayout
    val syncBtn: TextView
    val overlayView: AdjustOverlayView

    var onMenuClick: (() -> Unit)? = null
    var onEnterAdjustMode: (() -> Unit)? = null
    var onToggleSync: (() -> Unit)? = null
    var onResetLayout: (() -> Unit)? = null
    var onDoneAdjust: (() -> Unit)? = null
    var onPanelGestureStart: ((FloatingSide, ResizeHandle) -> Unit)? = null
    var onPanelGestureMove: ((FloatingSide, Float, Float) -> Unit)? = null
    var onPanelGestureEnd: (() -> Unit)? = null

    private var adjustMode = false

    init {
        clipChildren = false
        clipToPadding = false
        elevation = 10f * d
        background = GradientDrawable().apply {
            cornerRadius = 15f * d
            setColor(0x18000000)
        }

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
        }

        headerBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (3 * d).toInt())
        }

        fun makeBtn(label: String, bg: Int = 0x55121B33, fg: Int = Color.WHITE, wDp: Float = 30f): TextView =
            TextView(context).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(fg)
                background = GradientDrawable().apply {
                    cornerRadius = 10f * d
                    setColor(bg)
                    setStroke((0.9f * d).toInt().coerceAtLeast(1), 0x66FFFFFF)
                }
                layoutParams = LinearLayout.LayoutParams((wDp * d).toInt(), (28 * d).toInt()).apply {
                    marginEnd = (4 * d).toInt()
                }
            }

        menuBtn = if (side == FloatingSide.LEFT) {
            makeBtn("⊞").apply { setOnClickListener { onMenuClick?.invoke() } }
        } else null

        suggestionChip = TextView(context).apply {
            text = ""
            textSize = 12.5f
            gravity = Gravity.CENTER
            maxLines = 1
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(0x48102145)
                setStroke((0.8f * d).toInt().coerceAtLeast(1), 0x55FFFFFF)
            }
            layoutParams = LinearLayout.LayoutParams(0, (28 * d).toInt(), 1f).apply {
                marginEnd = (4 * d).toInt()
            }
        }

        dragHandle = makeBtn("✥", bg = 0x4400B8D4, fg = Color.WHITE, wDp = 30f).apply {
            layoutParams = LinearLayout.LayoutParams((30 * d).toInt(), (28 * d).toInt())
        }
        var longPressTriggered = false
        var startX = 0f
        var startY = 0f
        var dragStarted = false
        val longRun = Runnable {
            longPressTriggered = true
            onEnterAdjustMode?.invoke()
        }
        dragHandle.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    longPressTriggered = false
                    dragStarted = false
                    startX = ev.rawX
                    startY = ev.rawY
                    uiHandler.postDelayed(longRun, 340L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - startX
                    val dy = ev.rawY - startY
                    if (!dragStarted && hypot(dx, dy) > 8f * d) {
                        uiHandler.removeCallbacks(longRun)
                        dragStarted = true
                        onPanelGestureStart?.invoke(side, ResizeHandle.MOVE)
                    }
                    if (dragStarted) onPanelGestureMove?.invoke(side, dx, dy)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    uiHandler.removeCallbacks(longRun)
                    if (dragStarted) {
                        onPanelGestureEnd?.invoke()
                    } else if (!longPressTriggered) {
                        onEnterAdjustMode?.invoke()
                    }
                    true
                }
                else -> false
            }
        }

        menuBtn?.let { headerBar.addView(it) }
        headerBar.addView(suggestionChip)
        headerBar.addView(dragHandle)

        // Full-width integrated Adjust Toolbar stacked CLEANLY above headerBar (exact match to reference!)
        adjustToolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (3 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(13f * d, 13f * d, 13f * d, 13f * d, 0f, 0f, 0f, 0f)
                setColor(0xD80A182E.toInt())
            }
        }

        val moveChip = TextView(context).apply {
            text = "✥"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, (30 * d).toInt(), 1f)
        }
        var mvX = 0f
        var mvY = 0f
        moveChip.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    mvX = ev.rawX; mvY = ev.rawY
                    onPanelGestureStart?.invoke(side, ResizeHandle.MOVE)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    onPanelGestureMove?.invoke(side, ev.rawX - mvX, ev.rawY - mvY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    onPanelGestureEnd?.invoke()
                    true
                }
                else -> false
            }
        }

        syncBtn = TextView(context).apply {
            text = "⤢"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, (30 * d).toInt(), 1f)
            setOnClickListener { onToggleSync?.invoke() }
        }
        val resetBtn = TextView(context).apply {
            text = "↺"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, (30 * d).toInt(), 1f)
            setOnClickListener { onResetLayout?.invoke() }
        }
        val doneBtn = TextView(context).apply {
            text = "✓"
            textSize = 18f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, (30 * d).toInt(), 1f)
            setOnClickListener { onDoneAdjust?.invoke() }
        }

        adjustToolbar.addView(moveChip)
        adjustToolbar.addView(syncBtn)
        adjustToolbar.addView(resetBtn)
        adjustToolbar.addView(doneBtn)

        body.addView(adjustToolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (34 * d).toInt()))
        body.addView(headerBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (34 * d).toInt()))
        body.addView(keysView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        overlayView = AdjustOverlayView(context).apply {
            visibility = View.GONE
            onGestureStart = { h, _, _ -> onPanelGestureStart?.invoke(side, h) }
            onGestureMove = { dx, dy -> onPanelGestureMove?.invoke(side, dx, dy) }
            onGestureEnd = { onPanelGestureEnd?.invoke() }
        }
        addView(overlayView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Keep adjustToolbar on top of overlayView so Move/Sync/Reset/Done buttons stay clickable!
        adjustToolbar.bringToFront()
    }

    fun setAdjustMode(enabled: Boolean, syncSize: Boolean) {
        adjustMode = enabled
        overlayView.visibility = if (enabled) View.VISIBLE else View.GONE
        adjustToolbar.visibility = if (enabled) View.VISIBLE else View.GONE
        headerBar.visibility = View.VISIBLE
        syncBtn.setTextColor(if (syncSize) 0xFF1EC2FF.toInt() else Color.WHITE)
        syncBtn.text = if (syncSize) "⚏" else "⤢"
        // Raise Adjust toolbar inside overlay hit-testing so toolbar buttons always respond first.
        overlayView.setPadding(0, if (enabled) (34 * d).toInt() else 0, 0, 0)
        if (enabled) adjustToolbar.bringToFront()
    }

    fun styleForPreset(preset: GlassPreset) {
        val light = preset == GlassPreset.LIQUID_GLASS || preset == GlassPreset.FROSTED_BLUR
        val isLiquid = preset == GlassPreset.LIQUID_GLASS
        val isGlossy = preset == GlassPreset.GLOSSY_CRYSTAL
        val pillFill = when {
            isLiquid -> if (side == FloatingSide.LEFT) 0xB8B8A4FF.toInt() else 0x78E8F4FF
            light -> if (side == FloatingSide.LEFT) 0xD8607899.toInt() else 0xC4F5F7FA.toInt()
            isGlossy -> if (side == FloatingSide.LEFT) 0xEE0F7DD6.toInt() else 0xCC0D2347.toInt()
            else -> if (side == FloatingSide.LEFT) 0xBB1976D2.toInt() else 0x88121B33.toInt()
        }
        val pillStroke = if (isLiquid) 0xDDFFFFFF.toInt() else if (isGlossy && side == FloatingSide.LEFT) 0xAA68CFFF.toInt() else 0x55FFFFFF
        val fg = when {
            light && !isLiquid && side == FloatingSide.LEFT -> Color.WHITE
            light -> 0xFF1E3D63.toInt()
            else -> Color.WHITE
        }

        menuBtn?.apply {
            setTextColor(if (light) 0xFF1E3D63.toInt() else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 14f * d
                setColor(if (isLiquid) 0x78E8F4FF else if (light) 0xC4F5F7FA.toInt() else 0xB80E2142.toInt())
                setStroke((0.9f * d).toInt().coerceAtLeast(1), pillStroke)
            }
        }
        dragHandle.apply {
            setTextColor(if (light) 0xFF1E3D63.toInt() else 0xAAFFFFFF.toInt())
            background = GradientDrawable().apply {
                cornerRadius = 9f * d
                setColor(if (isLiquid) 0x55D8EAFF else 0x33142C54)
            }
        }
        suggestionChip.apply {
            setTextColor(fg)
            background = GradientDrawable().apply { cornerRadius = 14f * d; setColor(pillFill); setStroke((0.9f * d).toInt().coerceAtLeast(1), pillStroke) }
        }
        headerBar.background = GradientDrawable().apply {
            setColor(
                when {
                    isLiquid -> 0x44CBE6FF
                    light -> 0x88EAEFF5.toInt()
                    isGlossy -> 0xB80D1B33.toInt()
                    else -> 0x880E1528.toInt()
                }
            )
        }
    }
}
