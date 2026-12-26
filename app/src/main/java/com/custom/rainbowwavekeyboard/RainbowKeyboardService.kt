package com.custom.rainbowwavekeyboard

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Rect
import android.graphics.Region
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.emoji2.emojipicker.EmojiPickerView

private enum class ActivePanel { KEYS, EMOJI, MEME, FONTS, CLIPBOARD, EDIT, THEME, QUICK_SETTINGS }

class RainbowKeyboardService : InputMethodService(), KeyboardActionListener {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var clipboardStore: ClipboardStore
    private lateinit var settings: KeyboardSettings
    private lateinit var userWords: MutableSet<String>

    private var imeRoot: FrameLayout? = null
    private var rootContainer: LinearLayout? = null
    private var floatingContainer: FrameLayout? = null
    private var floatingMenuStrip: LinearLayout? = null
    private var leftFloatingPanel: FloatingPanelFrame? = null
    private var rightFloatingPanel: FloatingPanelFrame? = null
    private var leftKeysView: RainbowKeysView? = null
    private var rightKeysView: RainbowKeysView? = null
    private var floatingLayoutState: FloatingLayoutState? = null
    private var adjustLayoutMode = false
    private var gestureStartState: FloatingLayoutState? = null
    private var gestureHandle = ResizeHandle.NONE
    private var lastFloatingW = 0
    private var lastFloatingH = 0
    private var topGlowDivider: View? = null
    private var footerBar: FrameLayout? = null
    private var footerLabel: TextView? = null
    private var toolsScroll: HorizontalScrollView? = null
    private var toolsRow: LinearLayout? = null
    private var suggestRow: LinearLayout? = null
    private var panelStack: FrameLayout? = null

    private var keysView: RainbowKeysView? = null
    private var emojiPanel: LinearLayout? = null
    private var emojiPickerLoaded = false
    private var emojiSearchRow: LinearLayout? = null
    private var emojiSearchQuery: String = ""
    private var memePanel: LinearLayout? = null
    private var memeListContainer: LinearLayout? = null
    private var memeSearchQuery: String = ""
    private var memePageLimit: Int = 12
    private var emojiSearchRunnable: Runnable? = null
    private var memeSearchRunnable: Runnable? = null
    private var fontsPanel: LinearLayout? = null
    private var fontsContent: LinearLayout? = null
    private var clipboardPanel: LinearLayout? = null
    private var clipboardListContainer: LinearLayout? = null
    private var editPanel: LinearLayout? = null
    private var themePanel: LinearLayout? = null
    private var themeContentContainer: LinearLayout? = null
    private var quickSettingsPanel: LinearLayout? = null
    private var quickSettingsContainer: LinearLayout? = null
    private var backdropView: View? = null

    // Live Game-Chat Translator (EN / Hinglish -> Proper Urdu)
    private var translatorStrip: LinearLayout? = null
    private var translatorInputTv: TextView? = null
    private var translatorOutputTv: TextView? = null
    private var translatorPairBtn: TextView? = null
    private var translatorStatusTv: TextView? = null
    private var translatorCalloutsRow: HorizontalScrollView? = null
    private val translatorBuffer = StringBuilder()
    private var translatorOutput = ""
    private var translatorPair = TranslatePair.EN_UR
    private var translatorOpen = false
    private var translatorCalloutsVisible = true
    private var translatorUndoOrig: String? = null
    private var translatorUndoRepl: String? = null
    private var translatorRunnable: Runnable? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "user_words") return@OnSharedPreferenceChangeListener
        handler.post {
            settings = KeyboardConfigStore.load(this)
            applyThemeChrome()
            syncSettingsToAllKeyViews()
            if (activePanel == ActivePanel.QUICK_SETTINGS) refreshQuickSettingsPanel()
            if (activePanel == ActivePanel.THEME) refreshThemePanel()
            rebuildToolbar()
            refreshSuggestionsBar()
        }
    }

    private var activePanel = ActivePanel.KEYS
    private var showingToolsOverride = false
    private var isPasswordField = false
    private var isEmailField = false
    private var isNoSuggestionsField = false
    private var emailTypedSinceOpen = false
    private var currentImeAction = EditorInfo.IME_ACTION_NONE
    private var currentWord = StringBuilder()
    private var lastSpaceMs = 0L
    private var selectMode = false

    // Allows instant 1-tap Backspace undo right after an auto-correction or Hinglish conversion.
    private var lastAutoOrig: String? = null
    private var lastAutoReplaced: String? = null
    private var currentGrammarFix: GrammarEngine.GrammarSuggestion? = null

    override fun onCreate() {
        super.onCreate()
        settings = KeyboardConfigStore.load(this)
        userWords = KeyboardConfigStore.loadUserWords(this)
        WordEngine.initAsync(this)
        clipboardStore = ClipboardStore(this)
        KeyboardConfigStore.registerListener(this, prefListener)
        clipboardStore.startListening {
            if (activePanel == ActivePanel.CLIPBOARD) {
                handler.post { refreshClipboardPanel() }
            }
        }
    }

    override fun onCreateInputView(): View {
        settings = KeyboardConfigStore.load(this)
        WordEngine.initAsync(this)
        val d = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val top = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (54 * d).toInt())
            setBackgroundColor(Color.TRANSPARENT)
        }
        val glowDivider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (1f * d).toInt().coerceAtLeast(1))
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x33FFFFFF, 0x88FFFFFF.toInt(), 0x33FFFFFF))
        }

        val tScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val tRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        tScroll.addView(tRow)

        val sRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        top.addView(tScroll)
        top.addView(sRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val stack = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeightPx(ActivePanel.KEYS))
        }

        val kv = RainbowKeysView(this, this).apply {
            this.settings = this@RainbowKeyboardService.settings
            this.borderTieProvider = { a, b ->
                WordEngine.borderPrefixTieScore(
                    prefixRaw = currentWord.toString(),
                    a = a,
                    b = b,
                    language = settings.language,
                    dialect = settings.englishDialect,
                    userWords = userWords
                )
            }
        }
        val blurBackdrop = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, settings.activePalette())
        }
        val ePanel = buildEmojiPanel()
        val mPanel = buildMemePanel()
        val fPanel = buildFontsPanel()
        val cPanel = buildClipboardPanel()
        val edPanel = buildEditPanel()
        val thPanel = buildThemePanel()
        val qsPanel = buildQuickSettingsPanel()

        stack.addView(blurBackdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(kv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(ePanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(mPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(fPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(cPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(edPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(thPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        stack.addView(qsPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Bottom system-gesture spacer only (extra branding bar removed to maximize key height;
        // credit now lives cleanly in the app header: "Richa Infotech • Made by Jawahar with ❤").
        val footer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)
            setBackgroundColor(Color.TRANSPARENT)
        }
        val brandTv = TextView(this).apply {
            text = "Made by Jawahar with ❤"
            visibility = View.GONE
        }
        footer.addView(brandTv, FrameLayout.LayoutParams(0, 0))

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            footer.layoutParams = footer.layoutParams.apply { height = nav.bottom }
            v.setPadding(nav.left, 0, nav.right, 0)
            insets
        }

        root.addView(top)
        root.addView(glowDivider)
        root.addView(stack)
        root.addView(footer)

        // Full-screen transparent root hosting BOTH untouched Portrait shell & Dual-Floating Landscape panels.
        val outerRoot = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val floatLayer = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
            isMotionEventSplittingEnabled = true
        }

        fun makeFloatingKeys(side: FloatingSide): RainbowKeysView = RainbowKeysView(this, this).apply {
            this.panelSide = side
            this.settings = this@RainbowKeyboardService.settings
            this.borderTieProvider = { a, b ->
                WordEngine.borderPrefixTieScore(
                    prefixRaw = currentWord.toString(),
                    a = a, b = b,
                    language = settings.language,
                    dialect = settings.englishDialect,
                    userWords = userWords
                )
            }
            this.onSharedStateChanged = { pg, sh, hi ->
                syncDualState(pg, sh, hi, source = this)
            }
        }

        val lkv = makeFloatingKeys(FloatingSide.LEFT)
        val rkv = makeFloatingKeys(FloatingSide.RIGHT)
        val lPanel = FloatingPanelFrame(this, FloatingSide.LEFT, lkv)
        val rPanel = FloatingPanelFrame(this, FloatingSide.RIGHT, rkv)
        val floatMenu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(0xEE0B1630.toInt(), 0xFF00E5FF.toInt(), 14f)
        }

        fun wirePanel(panel: FloatingPanelFrame) {
            panel.onMenuClick = {
                floatMenu.visibility = if (floatMenu.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (floatMenu.visibility == View.VISIBLE) rebuildFloatingMenuStrip()
                positionFloatingMenu()
                invalidateTouchableRegion()
            }
            panel.onEnterAdjustMode = {
                floatMenu.visibility = View.GONE
                setAdjustLayoutMode(!adjustLayoutMode)
            }
            panel.onToggleSync = {
                floatingLayoutState?.let { cur ->
                    val next = cur.copy(syncSize = !cur.syncSize)
                    floatingLayoutState = next
                    SplitLayoutStore.save(this, next)
                    lPanel.setAdjustMode(adjustLayoutMode, next.syncSize)
                    rPanel.setAdjustMode(adjustLayoutMode, next.syncSize)
                }
            }
            panel.onResetLayout = {
                val fw = floatingScreenWidth()
                val fh = floatingScreenHeight()
                val def = FloatingPanelMath.defaultRects(fw, fh, d)
                floatingLayoutState = def
                SplitLayoutStore.save(this, def)
                applyFloatingPanelLayout()
                lPanel.setAdjustMode(adjustLayoutMode, def.syncSize)
                rPanel.setAdjustMode(adjustLayoutMode, def.syncSize)
            }
            panel.onDoneAdjust = {
                floatingLayoutState?.let { SplitLayoutStore.save(this, it) }
                setAdjustLayoutMode(false)
            }
            panel.onPanelGestureStart = { _, handle ->
                gestureStartState = floatingLayoutState
                gestureHandle = handle
            }
            panel.onPanelGestureMove = { side, dx, dy ->
                handleFloatingGestureMove(side, dx, dy)
            }
            panel.onPanelGestureEnd = {
                gestureStartState = null
                gestureHandle = ResizeHandle.NONE
                floatingLayoutState?.let { SplitLayoutStore.save(this, it) }
                invalidateTouchableRegion()
            }
        }
        wirePanel(lPanel)
        wirePanel(rPanel)

        floatLayer.addView(lPanel)
        floatLayer.addView(rPanel)
        floatLayer.addView(floatMenu, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (38 * d).toInt()))

        outerRoot.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        outerRoot.addView(floatLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val tStrip = buildTranslatorStrip()
        outerRoot.addView(tStrip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            leftMargin = (6 * d).toInt()
            rightMargin = (6 * d).toInt()
            topMargin = (6 * d).toInt()
        })
        translatorStrip = tStrip
        translatorPair = GameTranslatorEngine.loadPair(this)
        updateTranslatorUi()

        imeRoot = outerRoot
        rootContainer = root
        floatingContainer = floatLayer
        floatingMenuStrip = floatMenu
        leftFloatingPanel = lPanel
        rightFloatingPanel = rPanel
        leftKeysView = lkv
        rightKeysView = rkv
        topGlowDivider = glowDivider
        footerBar = footer
        footerLabel = brandTv
        toolsScroll = tScroll
        toolsRow = tRow
        suggestRow = sRow
        panelStack = stack
        keysView = kv
        emojiPanel = ePanel
        memePanel = mPanel
        fontsPanel = fPanel
        clipboardPanel = cPanel
        editPanel = edPanel
        themePanel = thPanel
        quickSettingsPanel = qsPanel
        backdropView = blurBackdrop

        applyBackdropBlur()
        applyFooterRainbowShader()
        rebuildToolbar()
        switchPanel(ActivePanel.KEYS)
        return outerRoot
    }

    private fun applyFooterRainbowShader() {
        val tv = footerLabel ?: return
        tv.post {
            val w = tv.paint.measureText(tv.text.toString()).coerceAtLeast(120f)
            tv.paint.shader = LinearGradient(0f, 0f, w, 0f, settings.activePalette(), null, Shader.TileMode.CLAMP)
            tv.invalidate()
        }
    }

    private fun isDualFloatingActive(): Boolean =
        activePanel == ActivePanel.KEYS && isSplitLandscapeNow()

    private fun floatingScreenWidth(): Float {
        val w = floatingContainer?.width ?: 0
        return if (w > 200) w.toFloat() else resources.displayMetrics.widthPixels.toFloat()
    }

    private fun floatingScreenHeight(): Float {
        val h = floatingContainer?.height ?: 0
        if (h > 180) return h.toFloat()
        val d = resources.displayMetrics.density
        return (resources.displayMetrics.heightPixels - (32f * d)).coerceAtLeast(240f * d)
    }

    private fun syncSettingsToAllKeyViews() {
        keysView?.settings = settings
        leftKeysView?.settings = settings
        rightKeysView?.settings = settings
        leftFloatingPanel?.styleForPreset(settings.glassPreset)
        rightFloatingPanel?.styleForPreset(settings.glassPreset)
    }

    private fun syncDualState(page: KeyboardPage, shift: ShiftState, hindi: Int, source: RainbowKeysView? = null) {
        listOfNotNull(keysView, leftKeysView, rightKeysView).forEach { v ->
            if (v !== source) {
                if (v.page != page) v.page = page
                if (v.shiftState != shift) v.shiftState = shift
                if (v.hindiPage != hindi) {
                    v.hindiPage = hindi
                    v.invalidate()
                }
            }
        }
    }

    private fun setAdjustLayoutMode(enabled: Boolean) {
        adjustLayoutMode = enabled
        val sync = floatingLayoutState?.syncSize ?: false
        leftFloatingPanel?.setAdjustMode(enabled, sync)
        rightFloatingPanel?.setAdjustMode(enabled, sync)
        invalidateTouchableRegion()
    }

    private fun handleFloatingGestureMove(side: FloatingSide, dx: Float, dy: Float) {
        val start = gestureStartState ?: return
        val d = resources.displayMetrics.density
        val sw = floatingScreenWidth()
        val sh = floatingScreenHeight()
        val startTarget = if (side == FloatingSide.LEFT) start.left else start.right
        val updated = FloatingPanelMath.resizeFromHandle(startTarget, gestureHandle, dx, dy, sw, sh, d)

        val next = if (side == FloatingSide.LEFT) {
            if (start.syncSize && gestureHandle != ResizeHandle.MOVE) {
                val syncedR = FloatingPanelMath.clamp(
                    FloatingPanelRect(start.right.x, start.right.y, updated.width, updated.height),
                    sw, sh, d
                )
                start.copy(left = updated, right = syncedR)
            } else start.copy(left = updated)
        } else {
            if (start.syncSize && gestureHandle != ResizeHandle.MOVE) {
                val syncedL = FloatingPanelMath.clamp(
                    FloatingPanelRect(start.left.x, start.left.y, updated.width, updated.height),
                    sw, sh, d
                )
                start.copy(left = syncedL, right = updated)
            } else start.copy(right = updated)
        }
        floatingLayoutState = next
        applyFloatingPanelLayout()
    }

    private fun applyFloatingPanelLayout() {
        val d = resources.displayMetrics.density
        val sw = floatingScreenWidth()
        val sh = floatingScreenHeight()
        val state = floatingLayoutState ?: SplitLayoutStore.load(this, sw, sh, d).also { floatingLayoutState = it }
        val clampedL = FloatingPanelMath.clamp(state.left, sw, sh, d)
        val clampedR = FloatingPanelMath.clamp(state.right, sw, sh, d)
        floatingLayoutState = state.copy(left = clampedL, right = clampedR)

        fun place(v: FloatingPanelFrame?, r: FloatingPanelRect) {
            v ?: return
            val lp = (v.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(r.width.toInt(), r.height.toInt())
            lp.width = r.width.toInt()
            lp.height = r.height.toInt()
            lp.leftMargin = r.x.toInt()
            lp.topMargin = r.y.toInt()
            v.layoutParams = lp
        }
        place(leftFloatingPanel, clampedL)
        place(rightFloatingPanel, clampedR)
        positionFloatingMenu()
        invalidateTouchableRegion()
    }

    private fun positionFloatingMenu() {
        val menu = floatingMenuStrip ?: return
        val mlp = (menu.layoutParams as? FrameLayout.LayoutParams) ?: return
        val d = resources.displayMetrics.density
        val r = floatingLayoutState?.left ?: return
        mlp.leftMargin = r.x.toInt().coerceAtLeast((6 * d).toInt())
        val aboveY = (r.y - 44f * d).toInt()
        mlp.topMargin = if (aboveY >= 4) aboveY else (r.y + 38f * d).toInt()
        menu.layoutParams = mlp
    }

    private fun rebuildFloatingMenuStrip() {
        val row = floatingMenuStrip ?: return
        val d = resources.displayMetrics.density
        row.removeAllViews()
        listOf(
            "🌐 ${translatorPair.label}" to {
                row.visibility = View.GONE
                toggleTranslatorStrip()
            },
            "⚡ ${translatorPair.dstCode.uppercase()}" to {
                row.visibility = View.GONE
                triggerDirectTranslate()
            },
            "✥ Adjust" to {
                row.visibility = View.GONE
                setAdjustLayoutMode(!adjustLayoutMode)
            },
            "😊" to { row.visibility = View.GONE; switchPanel(ActivePanel.EMOJI) },
            "🎨" to { row.visibility = View.GONE; switchPanel(ActivePanel.THEME) },
            "📋" to { row.visibility = View.GONE; switchPanel(ActivePanel.CLIPBOARD) },
            settings.language.shortLabel to {
                val vals = KeyboardLang.values()
                onToggleLanguage(vals[(vals.indexOf(settings.language) + 1) % vals.size])
                rebuildFloatingMenuStrip()
            },
            "L␣${settings.leftSplitSpacePct}%" to {
                val next = if (settings.leftSplitSpacePct >= 70) 40 else settings.leftSplitSpacePct + 8
                settings = settings.copy(leftSplitSpacePct = next.coerceIn(35, 72))
                persistAndApplySettings()
                rebuildFloatingMenuStrip()
            },
            "R␣${settings.rightSplitSpacePct}%" to {
                val next = if (settings.rightSplitSpacePct >= 76) 44 else settings.rightSplitSpacePct + 8
                settings = settings.copy(rightSplitSpacePct = next.coerceIn(40, 78))
                persistAndApplySettings()
                rebuildFloatingMenuStrip()
            },
            "⚙" to { row.visibility = View.GONE; switchPanel(ActivePanel.QUICK_SETTINGS) },
            "Full" to {
                row.visibility = View.GONE
                settings = settings.copy(splitMode = SplitMode.OFF)
                persistAndApplySettings()
            }
        ).forEach { (label, act) ->
            val tv = TextView(this).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding((9 * d).toInt(), (4 * d).toInt(), (9 * d).toInt(), (4 * d).toInt())
                background = pillDrawable(0x441B2D52, 0x7700E5FF, 10f)
                setOnClickListener { act() }
            }
            row.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (29 * d).toInt()).apply {
                marginEnd = (4 * d).toInt()
            })
        }
    }

    private fun invalidateTouchableRegion() {
        imeRoot?.invalidate()
        imeRoot?.requestLayout()
    }

    override fun onComputeInsets(outInsets: Insets) {
        if (!isDualFloatingActive()) {
            super.onComputeInsets(outInsets)
            return
        }
        val root = imeRoot ?: run { super.onComputeInsets(outInsets); return }
        val h = root.height
        if (h <= 0) {
            super.onComputeInsets(outInsets)
            return
        }
        // Full app visibility behind both floating panels (zero black area!).
        outInsets.contentTopInsets = h
        outInsets.visibleTopInsets = h
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.setEmpty()

        val rootLoc = IntArray(2)
        val childLoc = IntArray(2)
        root.getLocationInWindow(rootLoc)
        val r = Rect()
        listOfNotNull(leftFloatingPanel, rightFloatingPanel, floatingMenuStrip, translatorStrip).forEach { v ->
            if (v.visibility == View.VISIBLE && v.width > 0 && v.height > 0) {
                v.getLocationInWindow(childLoc)
                r.set(
                    childLoc[0] - rootLoc[0],
                    childLoc[1] - rootLoc[1],
                    childLoc[0] - rootLoc[0] + v.width,
                    childLoc[1] - rootLoc[1] + v.height
                )
                outInsets.touchableRegion.op(r, Region.Op.UNION)
            }
        }
    }

    private fun isSplitLandscapeNow(): Boolean =
        settings.splitMode == SplitMode.ON ||
            (settings.splitMode == SplitMode.AUTO_LANDSCAPE &&
                resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        floatingLayoutState = null
        applyThemeChrome()
        syncSettingsToAllKeyViews()
        keysView?.requestLayout()
        leftKeysView?.requestLayout()
        rightKeysView?.requestLayout()
    }

    private fun panelHeightPx(panel: ActivePanel): Int {
        val d = resources.displayMetrics.density
        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val baseDp = if (isLand) {
            if (settings.showNumberRow) 198f else 172f
        } else {
            if (settings.showNumberRow) 268f else 232f
        }
        val extra = if (!isLand && (panel == ActivePanel.EMOJI || panel == ActivePanel.MEME)) 56f else 0f
        return ((baseDp * (settings.heightPercent / 100f) + extra) * d).toInt()
    }

    override fun onDestroy() {
        emojiSearchRunnable?.let { handler.removeCallbacks(it) }
        memeSearchRunnable?.let { handler.removeCallbacks(it) }
        translatorRunnable?.let { handler.removeCallbacks(it) }
        KeyboardConfigStore.unregisterListener(this, prefListener)
        PersonalCacheStore.saveNow(this)
        clipboardStore.stopListening()
        super.onDestroy()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        settings = KeyboardConfigStore.load(this)
        userWords = KeyboardConfigStore.loadUserWords(this)
        applyThemeChrome()
        syncSettingsToAllKeyViews()

        val inputType = info?.inputType ?: 0
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        isPasswordField = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val hintLower = info?.hintText?.toString()?.lowercase() ?: ""
        isEmailField = !isPasswordField && (
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                hintLower.contains("email") || hintLower.contains("gmail") || hintLower.contains("e-mail")
            )
        isNoSuggestionsField = isPasswordField ||
            variation == InputType.TYPE_TEXT_VARIATION_URI ||
            ((inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0 && !isEmailField)
        emailTypedSinceOpen = false
        clipboardStore.capturePrimaryClip()

        listOfNotNull(keysView, leftKeysView, rightKeysView).forEach { v ->
            v.showPopupOverride = !isPasswordField
            v.page = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) {
                KeyboardPage.NUMERIC
            } else {
                KeyboardPage.ALPHA
            }
        }

        val imeOptions = info?.imeOptions ?: 0
        val hasNoEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val actionId = imeOptions and EditorInfo.IME_MASK_ACTION
        currentImeAction = if (hasNoEnterAction) EditorInfo.IME_ACTION_NONE else actionId
        val resolvedEnter = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "Done"
            EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
            else -> "↵"
        }
        keysView?.enterLabel = resolvedEnter
        leftKeysView?.enterLabel = resolvedEnter
        rightKeysView?.enterLabel = resolvedEnter

        VoiceInputActivity.pendingVoiceText?.let { spoken ->
            VoiceInputActivity.pendingVoiceText = null
            currentInputConnection?.commitText(spoken, 1)
        }

        currentWord.clear()
        lastAutoOrig = null
        lastAutoReplaced = null
        currentGrammarFix = null
        showingToolsOverride = false
        switchPanel(ActivePanel.KEYS)
        updateShiftFromContext()
        rebuildToolbar()
        refreshSuggestionsBar()
        rootContainer?.let { ViewCompat.requestApplyInsets(it) }
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (newSelStart == newSelEnd && activePanel == ActivePanel.KEYS) {
            syncCurrentWordFromCursor()
            updateShiftFromContext()
            refreshSuggestionsBar()
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        applyThemeChrome()
        clipboardStore.capturePrimaryClip()
        refreshSuggestionsBar()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun applyBackdropBlur() {
        val bv = backdropView ?: return
        val isSplit = isSplitLandscapeNow() && activePanel == ActivePanel.KEYS
        if (isSplit) {
            // Keep the middle gap 100% transparent so the game/app behind shows cleanly!
            bv.visibility = View.GONE
            runCatching {
                window?.window?.apply {
                    setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        attributes = attributes.apply { blurBehindRadius = 0 }
                        setBackgroundBlurRadius(0)
                    }
                }
            }
            return
        }
        bv.visibility = View.VISIBLE
        val isGlass = settings.glassPreset != GlassPreset.CLEAN_MINIMAL
        val isRainbow = settings.glassPreset == GlassPreset.RAINBOW_WAVE_GLASS
        val blurNorm = (settings.blurStrength / 100f).coerceIn(0f, 1f)
        val radius = blurNorm * 40f

        bv.background = when (settings.glassPreset) {
            GlassPreset.RAINBOW_WAVE_GLASS -> GradientDrawable(GradientDrawable.Orientation.TL_BR, settings.activePalette())
            GlassPreset.MIDNIGHT_DARK_GLASS -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x881A2238.toInt(), 0x770E1322.toInt(), 0x991C2742.toInt())
            )
            GlassPreset.LIQUID_GLASS -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x1EFFFFFF, 0x10D8EEFF, 0x1AF5E6FF)
            )
            GlassPreset.FROSTED_BLUR -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x98EEF2F7.toInt(), 0x8CE2E8F0.toInt(), 0x98D2DCE8.toInt())
            )
            GlassPreset.GLOSSY_CRYSTAL -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x99194480.toInt(), 0x990A1F42.toInt(), 0x99143973.toInt())
            )
            GlassPreset.CLEAN_MINIMAL -> GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xEE141726.toInt(), 0xEE0E111E.toInt())
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bv.setRenderEffect(
                if (radius >= 1f && isGlass) RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) else null
            )
            bv.alpha = if (!isGlass) 0f else if (isRainbow) 0.55f else (0.35f + blurNorm * 0.45f)
        } else {
            bv.alpha = if (!isGlass) 0f else (0.28f + blurNorm * 0.42f)
        }

        // Unblock real behind-keyboard transparency & Android 12+ cross-window blur!
        runCatching {
            window?.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val blurPx = if (!isGlass) 0 else (blurNorm * 56f).toInt().coerceIn(0, 64)
                    if (blurPx > 0) {
                        addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    } else {
                        clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    }
                    attributes = attributes.apply { blurBehindRadius = blurPx }
                    setBackgroundBlurRadius(blurPx)
                }
            }
        }
    }

    private fun isLightGlass(): Boolean =
        settings.glassPreset == GlassPreset.FROSTED_BLUR

    private fun buildTranslatorStrip(): LinearLayout {
        val d = resources.displayMetrics.density
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = 14f * d
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 15f * d
                setColor(0xD80A162C.toInt())
                setStroke((1.2f * d).toInt().coerceAtLeast(1), 0xCC70E8FF.toInt())
            }
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val pairBtn = TextView(this).apply {
            text = translatorPair.label
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            setPadding((8 * d).toInt(), (5 * d).toInt(), (8 * d).toInt(), (5 * d).toInt())
            background = pillDrawable(0xFF6FE8FF.toInt(), Color.WHITE, 10f)
            setOnClickListener {
                val vals = TranslatePair.values()
                translatorPair = vals[(vals.indexOf(translatorPair) + 1) % vals.size]
                GameTranslatorEngine.savePair(this@RainbowKeyboardService, translatorPair)
                scheduleTranslation(immediate = true)
                updateTranslatorUi()
            }
        }
        translatorPairBtn = pairBtn

        val inTv = TextView(this).apply {
            hint = "Type EN/Hinglish…"
            textSize = 12.5f
            maxLines = 2
            setTextColor(Color.WHITE)
            setHintTextColor(0x99DCE8FF.toInt())
            setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(0x28FFFFFF, 0x44FFFFFF, 9f)
        }
        translatorInputTv = inTv

        val outTv = TextView(this).apply {
            hint = "اردو ترجمہ"
            textSize = 13.5f
            maxLines = 2
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9BF0FF.toInt())
            setHintTextColor(0x889BF0FF.toInt())
            setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(0x331668B8, 0x776FE8FF, 9f)
            setOnClickListener { commitTranslatorResult() }
        }
        translatorOutputTv = outTv

        val calloutBtn = TextView(this).apply {
            text = "⚡"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = pillDrawable(0x33FFFFFF, 0x66FFFFFF, 9f)
            setOnClickListener {
                translatorCalloutsVisible = !translatorCalloutsVisible
                translatorCalloutsRow?.visibility = if (translatorCalloutsVisible) View.VISIBLE else View.GONE
                invalidateTouchableRegion()
            }
        }

        val sendBtn = TextView(this).apply {
            text = "✓"
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            background = pillDrawable(0xFF00E676.toInt(), Color.WHITE, 10f)
            setOnClickListener { commitTranslatorResult() }
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = pillDrawable(0x44FF5252, 0x88FF8A80.toInt(), 9f)
            setOnClickListener {
                translatorOpen = false
                translatorStrip?.visibility = View.GONE
                invalidateTouchableRegion()
            }
        }

        topRow.addView(pairBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * d).toInt()).apply { marginEnd = (5 * d).toInt() })
        topRow.addView(inTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (5 * d).toInt() })
        topRow.addView(outTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f).apply { marginEnd = (5 * d).toInt() })
        topRow.addView(calloutBtn, LinearLayout.LayoutParams((30 * d).toInt(), (32 * d).toInt()).apply { marginEnd = (4 * d).toInt() })
        topRow.addView(sendBtn, LinearLayout.LayoutParams((34 * d).toInt(), (32 * d).toInt()).apply { marginEnd = (4 * d).toInt() })
        topRow.addView(closeBtn, LinearLayout.LayoutParams((28 * d).toInt(), (32 * d).toInt()))

        val statusTv = TextView(this).apply {
            textSize = 9.8f
            setTextColor(0xBB9ED8FF.toInt())
            text = "Type on keyboard • ✓ sends directly into game chat"
            setPadding((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt())
        }
        translatorStatusTv = statusTv

        // Instant Urdu game callout chips (1-tap send mid-match!)
        val calloutScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val calloutRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        GameTranslatorEngine.loadCallouts(this).forEach { phrase ->
            calloutRow.addView(TextView(this).apply {
                text = phrase
                textSize = 12.5f
                textDirection = View.TEXT_DIRECTION_RTL
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                background = pillDrawable(0x44225599, 0x886FE8FF.toInt(), 11f)
                setOnClickListener {
                    currentInputConnection?.commitText("$phrase ", 1)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (28 * d).toInt()).apply { marginEnd = (5 * d).toInt() })
        }
        calloutScroll.addView(calloutRow)
        translatorCalloutsRow = calloutScroll

        wrap.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wrap.addView(statusTv)
        wrap.addView(calloutScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (3 * d).toInt() })
        return wrap
    }

    private fun toggleTranslatorStrip() {
        translatorOpen = !translatorOpen
        translatorStrip?.visibility = if (translatorOpen) View.VISIBLE else View.GONE
        if (translatorOpen) updateTranslatorUi()
        invalidateTouchableRegion()
    }

    private fun updateTranslatorUi() {
        translatorPairBtn?.text = translatorPair.label
        translatorInputTv?.text = translatorBuffer.toString()
        translatorOutputTv?.apply {
            text = translatorOutput
            textDirection = if (translatorPair.isRtlDst) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            gravity = if (translatorPair.isRtlDst) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.START or Gravity.CENTER_VERTICAL
        }
    }

    private fun scheduleTranslation(immediate: Boolean = false) {
        translatorRunnable?.let { handler.removeCallbacks(it) }
        val src = translatorBuffer.toString().trim()
        if (src.isEmpty()) {
            translatorOutput = ""
            translatorStatusTv?.text = "Type on keyboard • ✓ sends directly into game chat"
            updateTranslatorUi()
            return
        }
        // Instant local offline lookup before debounced async call
        GameTranslatorEngine.offlineInstant(src, translatorPair)?.let { hit ->
            translatorOutput = hit
            translatorStatusTv?.text = "⚡ Instant offline match • tap ✓ to send"
            updateTranslatorUi()
            return
        }
        val r = Runnable {
            translatorStatusTv?.text = "Translating (${translatorPair.label})…"
            GameTranslatorEngine.translateAsync(src, translatorPair) { out, tag ->
                translatorOutput = out
                translatorStatusTv?.text = when (tag) {
                    "instant" -> "⚡ Instant offline • tap ✓ to send"
                    "online" -> "✓ Live hybrid (${translatorPair.label}) • tap ✓ to send"
                    "offline-ml" -> "✓ Offline ML Kit • tap ✓ to send"
                    "offline-dict" -> "Offline phrasebook • download pack in app for full sentences"
                    else -> "Offline • download Urdu pack in App → Features"
                }
                updateTranslatorUi()
            }
        }
        translatorRunnable = r
        handler.postDelayed(r, if (immediate) 0L else 260L)
    }

    private fun commitTranslatorResult() {
        val out = translatorOutput.ifBlank { translatorBuffer.toString() }.trim()
        if (out.isEmpty()) return
        currentInputConnection?.commitText("$out ", 1)
        translatorBuffer.clear()
        translatorOutput = ""
        updateTranslatorUi()
    }

    /** Workflow A: One-tap direct translation replacing current text in chat box (with ↩ Undo). */
    private fun triggerDirectTranslate() {
        val ic = currentInputConnection ?: run {
            toggleTranslatorStrip(); return
        }
        val before = runCatching { ic.getTextBeforeCursor(160, 0)?.toString() ?: "" }.getOrDefault("")
        val clean = before.trim()
        if (clean.isEmpty()) {
            // Game blocked getTextBeforeCursor() or field empty -> open guaranteed mini translator bar!
            toggleTranslatorStrip()
            return
        }
        val srcRaw = before.takeLastWhile { it != '\n' }
        val target = srcRaw.trim()
        if (target.isEmpty()) { toggleTranslatorStrip(); return }
        GameTranslatorEngine.translateAsync(target, translatorPair) { translated, _ ->
            if (translated.isNotBlank() && translated != target) {
                val activeIc = currentInputConnection ?: return@translateAsync
                activeIc.deleteSurroundingText(target.length, 0)
                activeIc.commitText(translated, 1)
                translatorUndoOrig = target
                translatorUndoRepl = translated
                Toast.makeText(this, "${translatorPair.label} ✓ (tap ↩ to undo)", Toast.LENGTH_SHORT).show()
                rebuildToolbar()
            }
        }
    }

    private fun applyThemeChrome() {
        val isSplit = isSplitLandscapeNow() && activePanel == ActivePanel.KEYS
        val topTint = when {
            isSplit -> Color.TRANSPARENT
            settings.glassPreset == GlassPreset.CLEAN_MINIMAL -> 0xEE111422.toInt()
            settings.glassPreset == GlassPreset.MIDNIGHT_DARK_GLASS -> 0x66121726
            settings.glassPreset == GlassPreset.RAINBOW_WAVE_GLASS -> 0x44121528
            settings.glassPreset == GlassPreset.LIQUID_GLASS -> 0x44D2E8FF
            settings.glassPreset == GlassPreset.FROSTED_BLUR -> 0x80EAEFF5.toInt()
            else -> 0x880D244B.toInt()
        }
        rootContainer?.setBackgroundColor(topTint)
        footerBar?.setBackgroundColor(Color.TRANSPARENT)
        topGlowDivider?.background = if (isSplit) {
            null
        } else when (settings.glassPreset) {
            GlassPreset.RAINBOW_WAVE_GLASS -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, settings.activePalette())
            GlassPreset.LIQUID_GLASS -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x66A8E4FF, 0xDDFFFFFF.toInt(), 0x88E5B8FF.toInt()))
            GlassPreset.GLOSSY_CRYSTAL -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x3320D8FF, 0xCCFFFFFF.toInt(), 0x3320D8FF))
            GlassPreset.FROSTED_BLUR -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x3394A4BC, 0x77FFFFFF, 0x3394A4BC))
            else -> GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x28FFFFFF, 0x99FFFFFF.toInt(), 0x28FFFFFF))
        }
        applyBackdropBlur()
        applyFooterRainbowShader()
        val dual = isDualFloatingActive()
        rootContainer?.visibility = if (dual) View.GONE else View.VISIBLE
        floatingContainer?.visibility = if (dual) View.VISIBLE else View.GONE
        imeRoot?.let { ir ->
            val targetH = if (dual) {
                val d = resources.displayMetrics.density
                (resources.displayMetrics.heightPixels - (30f * d)).toInt().coerceAtLeast(320)
            } else ViewGroup.LayoutParams.WRAP_CONTENT
            if (ir.layoutParams?.height != targetH) {
                ir.layoutParams = (ir.layoutParams ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, targetH)).apply {
                    height = targetH
                }
            }
        }
        if (dual) {
            val fw = resources.displayMetrics.widthPixels
            val fh = (resources.displayMetrics.heightPixels - (30f * resources.displayMetrics.density)).toInt().coerceAtLeast(320)
            if (floatingLayoutState == null || fw != lastFloatingW || fh != lastFloatingH) {
                lastFloatingW = fw
                lastFloatingH = fh
                floatingLayoutState = SplitLayoutStore.load(this, fw.toFloat(), fh.toFloat(), resources.displayMetrics.density)
            }
            leftFloatingPanel?.styleForPreset(settings.glassPreset)
            rightFloatingPanel?.styleForPreset(settings.glassPreset)
            leftFloatingPanel?.setAdjustMode(adjustLayoutMode, floatingLayoutState?.syncSize ?: false)
            rightFloatingPanel?.setAdjustMode(adjustLayoutMode, floatingLayoutState?.syncSize ?: false)
            applyFloatingPanelLayout()
            runCatching {
                window?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                window?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        } else {
            adjustLayoutMode = false
            floatingMenuStrip?.visibility = View.GONE
            runCatching {
                window?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        panelStack?.layoutParams = panelStack?.layoutParams?.apply {
            height = panelHeightPx(activePanel)
        }
        invalidateTouchableRegion()
    }

    private fun accentColor(offset: Int = 0): Int {
        val pal = settings.activePalette()
        return pal[offset % pal.size]
    }

    private fun switchPanel(panel: ActivePanel) {
        activePanel = panel
        keysView?.visibility = if (panel == ActivePanel.KEYS) View.VISIBLE else View.GONE
        emojiPanel?.visibility = if (panel == ActivePanel.EMOJI) View.VISIBLE else View.GONE
        memePanel?.visibility = if (panel == ActivePanel.MEME) View.VISIBLE else View.GONE
        fontsPanel?.visibility = if (panel == ActivePanel.FONTS) View.VISIBLE else View.GONE
        clipboardPanel?.visibility = if (panel == ActivePanel.CLIPBOARD) View.VISIBLE else View.GONE
        editPanel?.visibility = if (panel == ActivePanel.EDIT) View.VISIBLE else View.GONE
        themePanel?.visibility = if (panel == ActivePanel.THEME) View.VISIBLE else View.GONE
        quickSettingsPanel?.visibility = if (panel == ActivePanel.QUICK_SETTINGS) View.VISIBLE else View.GONE
        panelStack?.layoutParams = panelStack?.layoutParams?.apply {
            height = panelHeightPx(panel)
        }
        when (panel) {
            ActivePanel.EMOJI -> ensureEmojiPickerLoaded()
            ActivePanel.CLIPBOARD -> {
                clipboardStore.capturePrimaryClip()
                refreshClipboardPanel()
            }
            ActivePanel.THEME -> refreshThemePanel()
            ActivePanel.QUICK_SETTINGS -> refreshQuickSettingsPanel()
            ActivePanel.FONTS -> refreshFontsPanel()
            ActivePanel.MEME -> {
                MemeStore.ensureRemoteLoaded {
                    handler.post { if (activePanel == ActivePanel.MEME) refreshMemePanel() }
                }
                refreshMemePanel()
            }
            else -> Unit
        }
        rebuildToolbar()
        applyThemeChrome()
    }

    private fun pillDrawable(fill: Int, stroke: Int = 0x44FFFFFF, radiusDp: Float = 14f): GradientDrawable {
        val d = resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * d
            setStroke((1f * d).toInt().coerceAtLeast(1), stroke)
        }
    }

    private fun rebuildToolbar() {
        val row = toolsRow ?: return
        val d = resources.displayMetrics.density
        row.removeAllViews()

        val items = listOf(
            Triple(if (activePanel == ActivePanel.KEYS) "😊" else "ABC", "Emoji") {
                switchPanel(if (activePanel == ActivePanel.EMOJI) ActivePanel.KEYS else ActivePanel.EMOJI)
            },
            Triple("MEME", "Meme") {
                switchPanel(if (activePanel == ActivePanel.MEME) ActivePanel.KEYS else ActivePanel.MEME)
            },
            Triple("Aa", "Font") {
                switchPanel(if (activePanel == ActivePanel.FONTS) ActivePanel.KEYS else ActivePanel.FONTS)
            },
            Triple(settings.language.shortLabel, "Lang") {
                val vals = KeyboardLang.values()
                val next = vals[(vals.indexOf(settings.language) + 1) % vals.size]
                onToggleLanguage(next)
            },
            Triple("🎨", "Color") {
                switchPanel(if (activePanel == ActivePanel.THEME) ActivePanel.KEYS else ActivePanel.THEME)
            },
            Triple(if (translatorUndoOrig != null) "↩" else "🌐", "Trans") {
                if (translatorUndoOrig != null && translatorUndoRepl != null) {
                    val ic = currentInputConnection
                    val orig = translatorUndoOrig!!
                    val repl = translatorUndoRepl!!
                    if (ic != null) {
                        ic.deleteSurroundingText(repl.length, 0)
                        ic.commitText(orig, 1)
                    }
                    translatorUndoOrig = null
                    translatorUndoRepl = null
                    rebuildToolbar()
                } else {
                    toggleTranslatorStrip()
                }
            },
            Triple(translatorPair.label, "TransGo") { triggerDirectTranslate() },
            Triple("📋", "Clip") {
                switchPanel(if (activePanel == ActivePanel.CLIPBOARD) ActivePanel.KEYS else ActivePanel.CLIPBOARD)
            },
            Triple("⇄", "Edit") {
                switchPanel(if (activePanel == ActivePanel.EDIT) ActivePanel.KEYS else ActivePanel.EDIT)
            },
            Triple("🎤", "Voice") { triggerVoiceInput() },
            Triple(if (settings.showNumberRow) "123✓" else "123", "Nums") {
                settings = settings.copy(showNumberRow = !settings.showNumberRow)
                persistAndApplySettings()
            },
            Triple(if (settings.oneHandedMode == OneHandedMode.OFF) "1H" else "Full", "Hand") {
                val next = when (settings.oneHandedMode) {
                    OneHandedMode.OFF -> OneHandedMode.RIGHT
                    OneHandedMode.RIGHT -> OneHandedMode.LEFT
                    OneHandedMode.LEFT -> OneHandedMode.OFF
                }
                settings = settings.copy(oneHandedMode = next)
                persistAndApplySettings()
            },
            Triple(if (settings.soundEnabled) "♪ ON" else "♪ OFF", "Sound") {
                settings = settings.copy(soundEnabled = !settings.soundEnabled)
                persistAndApplySettings()
            },
            Triple("✥", "SplitAdj") {
                if (settings.splitMode == SplitMode.OFF) {
                    settings = settings.copy(splitMode = SplitMode.ON)
                    persistAndApplySettings()
                }
                setAdjustLayoutMode(true)
            },
            Triple("⚙", "Quick") {
                switchPanel(if (activePanel == ActivePanel.QUICK_SETTINGS) ActivePanel.KEYS else ActivePanel.QUICK_SETTINGS)
            }
        )

        items.forEachIndexed { idx, (label, tag, onClick) ->
            val accent = accentColor(idx)
            val active = (tag == "Emoji" && activePanel == ActivePanel.EMOJI) ||
                (tag == "Meme" && activePanel == ActivePanel.MEME) ||
                (tag == "Font" && (activePanel == ActivePanel.FONTS || settings.fontStyle != FontStyle.NORMAL)) ||
                (tag == "Color" && activePanel == ActivePanel.THEME) ||
                (tag == "Clip" && activePanel == ActivePanel.CLIPBOARD) ||
                (tag == "Edit" && activePanel == ActivePanel.EDIT) ||
                (tag == "Quick" && activePanel == ActivePanel.QUICK_SETTINGS) ||
                (tag == "Lang" && settings.language != KeyboardLang.ENGLISH)

            val light = isLightGlass()
            val chip = TextView(this).apply {
                text = label
                textSize = if (label.length >= 3) 10.8f else 14f
                gravity = Gravity.CENTER
                setTextColor(if (active) RainbowColorEngine.contrastTextColor(accent) else if (light) 0xFF1E3D63.toInt() else Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                background = pillDrawable(
                    fill = if (active) accent else if (light) 0x90FFFFFF.toInt() else 0xFF12152B.toInt(),
                    stroke = if (active) RainbowColorEngine.withAlpha(accent, 255) else if (light) 0xB8FFFFFF.toInt() else RainbowColorEngine.withAlpha(accent, 175),
                    radiusDp = 16f
                )
                setOnClickListener { onClick() }
            }
            row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (38 * d).toInt()).apply {
                marginEnd = (5 * d).toInt()
            })
        }
    }

    private fun refreshSuggestionsBar() {
        val sRow = suggestRow ?: return
        val tScroll = toolsScroll ?: return
        if (activePanel != ActivePanel.KEYS || !settings.showSuggestions || isPasswordField || isNoSuggestionsField || showingToolsOverride || settings.fontStyle != FontStyle.NORMAL) {
            sRow.visibility = View.GONE
            tScroll.visibility = View.VISIBLE
            return
        }

        val word = currentWord.toString()
        val beforeTail = runCatching { currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() ?: "" }.getOrDefault("")
        val lastToken = beforeTail.substringAfterLast(' ').substringAfterLast('\n')
        val inEmailToken = !isPasswordField && (isEmailField || lastToken.contains("@"))

        // 1) Smart Email & Domain Bar (saved emails + @gmail.com / @hotmail.com / @yahoo.com / @outlook.com!)
        if (inEmailToken && activePanel == ActivePanel.KEYS && !showingToolsOverride) {
            val d = resources.displayMetrics.density
            tScroll.visibility = View.GONE
            sRow.visibility = View.VISIBLE
            sRow.removeAllViews()

            val toolsBtn = TextView(this).apply {
                text = "⊞"
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = pillDrawable(0x33FFFFFF, 0x55FFFFFF, 14f)
                setOnClickListener { showingToolsOverride = true; refreshSuggestionsBar() }
            }
            sRow.addView(toolsBtn, LinearLayout.LayoutParams((38 * d).toInt(), (40 * d).toInt()).apply { marginEnd = (6 * d).toInt() })

            val emailChips = mutableListOf<Pair<String, () -> Unit>>()
            // Saved email auto-fill first if empty or matching prefix
            clipboardStore.getSavedEmails()
                .filter { lastToken.isEmpty() || it.startsWith(lastToken.lowercase()) }
                .take(2)
                .forEach { saved ->
                    emailChips.add(saved to {
                        val ic = currentInputConnection
                        if (ic != null) {
                            if (lastToken.isNotEmpty()) ic.deleteSurroundingText(lastToken.length, 0)
                            ic.commitText(saved, 1)
                            currentWord.clear()
                            emailTypedSinceOpen = true
                            refreshSuggestionsBar()
                        }
                    })
                }
            val domainFilter = if (lastToken.contains("@")) "@" + lastToken.substringAfter("@").lowercase() else ""
            WordEngine.emailDomains
                .filter { domainFilter.isEmpty() || it.startsWith(domainFilter) }
                .forEach { dom ->
                    if (emailChips.size < 3) {
                        emailChips.add(dom to {
                            val ic = currentInputConnection
                            if (ic != null) {
                                if (lastToken.contains("@")) {
                                    val afterAt = lastToken.substringAfter("@")
                                    ic.deleteSurroundingText(afterAt.length + 1, 0)
                                }
                                ic.commitText(dom, 1)
                                val full = (lastToken.substringBefore("@") + dom)
                                clipboardStore.recordEmail(full)
                                currentWord.clear()
                                refreshSuggestionsBar()
                            }
                        })
                    }
                }
            if (emailChips.isNotEmpty()) {
                emailChips.forEachIndexed { idx, (label, act) ->
                    val accent = accentColor(idx * 2)
                    val tv = TextView(this).apply {
                        text = label
                        textSize = 13.5f
                        gravity = Gravity.CENTER
                        maxLines = 1
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        background = pillDrawable(
                            fill = if (idx == 0) RainbowColorEngine.withAlpha(accent, 115) else 0x2A1A2844,
                            stroke = RainbowColorEngine.withAlpha(accent, 215),
                            radiusDp = 12f
                        )
                        setOnClickListener { act() }
                    }
                    sRow.addView(tv, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                        if (idx < emailChips.lastIndex) marginEnd = (5 * d).toInt()
                    })
                }
                return
            }
        }

        // Check sentence grammar when word just ended.
        currentGrammarFix = if (settings.grammarCheck && word.isEmpty() && settings.language == KeyboardLang.ENGLISH) {
            GrammarEngine.checkSentence(beforeTail)
        } else null

        val suggestions: List<String> = runCatching {
            when {
                currentGrammarFix != null -> emptyList()
                word.isNotEmpty() -> when (settings.language) {
                    KeyboardLang.HINGLISH -> HinglishEngine.candidates(word, WordEngine.getHindiDict(), maxResults = 3)
                    KeyboardLang.HINDI -> WordEngine.suggestHindi(word, userWords, maxResults = 3)
                    KeyboardLang.ENGLISH -> WordEngine.suggest(word, userWords, settings.englishDialect, maxResults = 3)
                }
                else -> {
                    val toks = beforeTail.trimEnd().split(Regex("""[\s,।!?;:]+""")).filter { it.isNotEmpty() }
                    val p1 = toks.lastOrNull()
                    val p2 = if (toks.size >= 2) toks[toks.size - 2] else null
                    WordEngine.continuousNextWords(p1, p2, settings.language, maxResults = 3)
                }
            }
        }.getOrDefault(emptyList())

        val latestClip = if (word.isEmpty() && currentGrammarFix == null) clipboardStore.latest() else null
        leftFloatingPanel?.suggestionChip?.apply {
            val lTxt = when {
                currentGrammarFix != null -> "✓ ${currentGrammarFix!!.replacement}"
                latestClip != null && latestClip.kind == ClipKind.TEXT -> "📋 ${latestClip.text.replace('\n', ' ').take(10)}"
                latestClip != null -> "🖼 Paste"
                suggestions.isNotEmpty() -> suggestions[0]
                else -> ""
            }
            text = lTxt
            setOnClickListener {
                when {
                    currentGrammarFix != null -> applyGrammarFix(currentGrammarFix!!)
                    latestClip != null -> pasteClipEntry(latestClip)
                    suggestions.isNotEmpty() -> acceptSuggestion(suggestions[0])
                }
            }
        }
        rightFloatingPanel?.suggestionChip?.apply {
            val rIdx = if (latestClip != null || currentGrammarFix != null) 0 else 1
            val rTxt = suggestions.getOrNull(rIdx) ?: ""
            text = rTxt
            setOnClickListener { if (rTxt.isNotEmpty()) acceptSuggestion(rTxt) }
        }
        if (currentGrammarFix == null && suggestions.isEmpty() && latestClip == null) {
            sRow.visibility = View.GONE
            tScroll.visibility = View.VISIBLE
            return
        }

        val d = resources.displayMetrics.density
        tScroll.visibility = View.GONE
        sRow.visibility = View.VISIBLE
        sRow.removeAllViews()

        val light = isLightGlass()
        val isLiquid = settings.glassPreset == GlassPreset.LIQUID_GLASS
        val isGlossy = settings.glassPreset == GlassPreset.GLOSSY_CRYSTAL
        val toolsBtn = TextView(this).apply {
            text = "⊞"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(if (light) 0xFF1E3D63.toInt() else Color.WHITE)
            background = pillDrawable(
                fill = if (isLiquid) 0x70E8F4FF else if (light) 0xB8F5F7FA.toInt() else if (isGlossy) 0x991C4280.toInt() else 0x33FFFFFF,
                stroke = if (isLiquid) 0xDDFFFFFF.toInt() else if (light) 0x66FFFFFF else 0x55FFFFFF,
                radiusDp = 14f
            )
            setOnClickListener {
                showingToolsOverride = true
                refreshSuggestionsBar()
            }
        }
        sRow.addView(toolsBtn, LinearLayout.LayoutParams((38 * d).toInt(), (40 * d).toInt()).apply { marginEnd = (6 * d).toInt() })

        val gf = currentGrammarFix
        if (gf != null) {
            val pill = TextView(this).apply {
                text = "Did you mean: \"${gf.replacement}\" ?  (${gf.reason})"
                textSize = 13.5f
                gravity = Gravity.CENTER
                maxLines = 1
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = pillDrawable(0xCC00838F.toInt(), 0xFF00E5FF.toInt(), 14f)
                setOnClickListener { applyGrammarFix(gf) }
            }
            sRow.addView(pill, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f))
            return
        }

        // Front-row smart Paste chip (copied Text OR copied Image, retained for 48 hours!).
        if (latestClip != null) {
            val label = if (latestClip.kind == ClipKind.IMAGE) {
                "🖼 Paste Img"
            } else {
                val snippet = latestClip.text.replace('\n', ' ').take(16)
                "📋 $snippet${if (latestClip.text.length > 16) "…" else ""}"
            }
            val pasteChip = TextView(this).apply {
                text = label
                textSize = 13.5f
                gravity = Gravity.CENTER
                maxLines = 1
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = pillDrawable(0xCC1B2A4A.toInt(), 0xFF00E5FF.toInt(), 13f)
                setOnClickListener { pasteClipEntry(latestClip) }
            }
            sRow.addView(pasteChip, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1.3f).apply {
                marginEnd = (5 * d).toInt()
            })
        }

        val showCount = if (latestClip != null) 2 else 3
        suggestions.take(showCount).forEachIndexed { idx, sug ->
            val accent = accentColor(idx * 2)
            val isFirst = idx == 0 && latestClip == null
            val tv = TextView(this).apply {
                text = sug
                textSize = 15.5f
                gravity = Gravity.CENTER
                maxLines = 1
                typeface = if (isFirst) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val fillCol = when {
                    isLiquid -> if (isFirst) 0xA8C8B4FF.toInt() else 0x66EDF6FF
                    light -> if (isFirst) 0xD8607899.toInt() else 0xCCF5F7FA.toInt()
                    isGlossy -> if (isFirst) 0xB80098FF.toInt() else 0x88143875.toInt()
                    else -> if (isFirst) RainbowColorEngine.withAlpha(accent, 118) else 0x24FFFFFF
                }
                val strokeCol = when {
                    isLiquid -> if (isFirst) 0xEEFFFFFF.toInt() else 0xAAFFFFFF.toInt()
                    light -> 0x77FFFFFF
                    isGlossy -> if (isFirst) 0xDD7CEAFF.toInt() else 0x88A8E4FF.toInt()
                    else -> RainbowColorEngine.withAlpha(accent, if (isFirst) 235 else 115)
                }
                val txtCol = when {
                    light && !isLiquid && isFirst -> Color.WHITE
                    isLiquid -> 0xFF1E3D63.toInt()
                    light -> 0xFF222C3D.toInt()
                    else -> Color.WHITE
                }
                setTextColor(txtCol)
                background = pillDrawable(fill = fillCol, stroke = strokeCol, radiusDp = 12f)
                setOnClickListener { acceptSuggestion(sug) }
            }
            sRow.addView(tv, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                if (idx < suggestions.take(showCount).lastIndex) marginEnd = (5 * d).toInt()
            })
        }
    }

    private fun applyGrammarFix(gf: GrammarEngine.GrammarSuggestion) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(80, 0)?.toString() ?: return
        val idx = before.lastIndexOf(gf.badPhrase)
        if (idx >= 0) {
            val tailAfter = before.substring(idx + gf.badPhrase.length)
            ic.deleteSurroundingText(before.length - idx, 0)
            ic.commitText(gf.replacement + tailAfter, 1)
        }
        currentGrammarFix = null
        currentWord.clear()
        refreshSuggestionsBar()
    }

    private fun acceptSuggestion(sug: String) {
        val ic = currentInputConnection ?: return
        val isEmojiOnly = sug.any { Character.getType(it) == Character.OTHER_SYMBOL.toInt() || it.code > 0x2000 } &&
            sug.none { it in '\u0900'..'\u097F' }
        if (isEmojiOnly) {
            ic.commitText(" $sug ", 1)
        } else {
            val len = currentWord.length
            if (len > 0) ic.deleteSurroundingText(len, 0)
            ic.commitText("$sug ", 1)
            learnWord(sug)
        }
        lastAutoOrig = null
        lastAutoReplaced = null
        currentWord.clear()
        showingToolsOverride = false
        updateShiftFromContext()
        refreshSuggestionsBar()
    }

    private fun learnWord(word: String) {
        if (isPasswordField || isNoSuggestionsField || settings.fontStyle != FontStyle.NORMAL) return
        val cleaned = word.trim()
        if (cleaned.length >= 2 && cleaned.all { it.isLetter() || it == '\'' || it in '\u0900'..'\u097F' }) {
            val stored = if (cleaned.any { it in '\u0900'..'\u097F' }) cleaned else cleaned.lowercase()
            userWords.add(stored)
            // Extract previous 1–2 words from cursor to learn recurring phrases & sentences (saved throttled async!).
            val before = runCatching { currentInputConnection?.getTextBeforeCursor(64, 0)?.toString() ?: "" }.getOrDefault("")
            val toks = before.trimEnd().split(Regex("""[\s,।!?;:]+""")).filter { it.isNotEmpty() }
            val filtered = if (toks.lastOrNull()?.equals(stored, ignoreCase = true) == true) toks.dropLast(1) else toks
            val p1 = filtered.lastOrNull()
            val p2 = if (filtered.size >= 2) filtered[filtered.size - 2] else null
            PersonalCacheStore.record(this, stored, p1, p2)
        }
    }

    private fun isWordChar(c: Char): Boolean = c.isLetter() || c == '\'' || c in '\u0900'..'\u097F'

    private fun syncCurrentWordFromCursor() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(32, 0)?.toString() ?: ""
        val sb = StringBuilder()
        for (i in before.length - 1 downTo 0) {
            val c = before[i]
            if (isWordChar(c)) sb.append(c) else break
        }
        currentWord.clear()
        currentWord.append(sb.reverse())
    }

    private fun updateShiftFromContext() {
        if (!settings.autoCapitalize || settings.language == KeyboardLang.HINDI) return
        val kv = keysView ?: return
        if (kv.shiftState == ShiftState.CAPS_LOCK) return
        val caps = runCatching {
            currentInputConnection?.getCursorCapsMode(currentInputEditorInfo?.inputType ?: 0) ?: 0
        }.getOrDefault(0)
        val target = if (caps != 0) ShiftState.ON else ShiftState.OFF
        kv.shiftState = target
        syncDualState(kv.page, target, kv.hindiPage, source = kv)
    }

    private fun persistAndApplySettings() {
        KeyboardConfigStore.save(this, settings)
        applyThemeChrome()
        syncSettingsToAllKeyViews()
        rebuildToolbar()
        refreshSuggestionsBar()
    }

    // ---- Emoji Panel (Search + Quick Bar + Full Android EmojiPickerView) ----

    private fun buildEmojiPanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF0A0C1B.toInt())
        }

        val searchBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), (5 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
        }
        val searchBox = EditText(this).apply {
            hint = "Search emojis (love, pyar, fire, happy…)"
            textSize = 12.5f
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8B94B5.toInt())
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            background = pillDrawable(0xFF141830.toInt(), accentColor(0), 16f)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        searchBar.addView(searchBox, LinearLayout.LayoutParams(0, (34 * d).toInt(), 1f))

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), (2 * d).toInt(), (6 * d).toInt(), (3 * d).toInt())
        }
        emojiSearchRow = quickRow
        populateEmojiQuickRow("")

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                emojiSearchQuery = s?.toString() ?: ""
                emojiSearchRunnable?.let { handler.removeCallbacks(it) }
                val r = Runnable { populateEmojiQuickRow(emojiSearchQuery) }
                emojiSearchRunnable = r
                handler.postDelayed(r, 180L)
            }
        })

        // Placeholder slot; EmojiPickerView is lazy-loaded on first tap to keep keyboard lightweight & low-RAM.
        val pickerSlot = FrameLayout(this).apply { tag = "emoji_slot" }

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF070815.toInt())
            setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
        }
        val abcBtn = TextView(this).apply {
            text = "ABC"
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = pillDrawable(accentColor(0), 0x88FFFFFF.toInt(), 16f)
            setOnClickListener { switchPanel(ActivePanel.KEYS) }
        }
        val delBtn = TextView(this).apply {
            text = "⌫"
            textSize = 17f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = pillDrawable(accentColor(3), 0x88FFFFFF.toInt(), 16f)
            setOnClickListener { onDeleteChar() }
        }
        bottomBar.addView(abcBtn, LinearLayout.LayoutParams(0, (34 * d).toInt(), 1f).apply { marginEnd = (8 * d).toInt() })
        bottomBar.addView(delBtn, LinearLayout.LayoutParams(0, (34 * d).toInt(), 1f))

        container.addView(searchBar)
        container.addView(quickRow)
        container.addView(pickerSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        container.addView(bottomBar)
        return container
    }

    private fun ensureEmojiPickerLoaded() {
        if (emojiPickerLoaded) return
        val slot = emojiPanel?.findViewWithTag<FrameLayout>("emoji_slot") ?: return
        runCatching {
            val themedCtx = ContextThemeWrapper(this, androidx.appcompat.R.style.Theme_AppCompat_DayNight_NoActionBar)
            val picker = EmojiPickerView(themedCtx).apply {
                setBackgroundColor(0xFF0E1022.toInt())
                setOnEmojiPickedListener { item ->
                    currentInputConnection?.commitText(item.emoji, 1)
                }
            }
            slot.addView(picker, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            emojiPickerLoaded = true
        }
    }

    private fun populateEmojiQuickRow(query: String) {
        val row = emojiSearchRow ?: return
        val d = resources.displayMetrics.density
        row.removeAllViews()
        val found = if (query.isBlank()) {
            listOf("😂", "❤️", "🔥", "😍", "🙏", "🌈", "💦", "✨", "🎉", "😎")
        } else {
            EmojiSearch.search(query).take(10)
        }
        if (found.isEmpty()) {
            row.addView(TextView(this).apply {
                text = "No matching emojis for \"${query.trim()}\""
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(0xFF9AA4C4.toInt())
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (36 * d).toInt()))
            return
        }
        found.forEachIndexed { idx, em ->
            val tv = TextView(this).apply {
                text = em
                textSize = 21f
                gravity = Gravity.CENTER
                background = pillDrawable(RainbowColorEngine.withAlpha(accentColor(idx), 48), 0x33FFFFFF, 10f)
                setOnClickListener { currentInputConnection?.commitText(em, 1) }
            }
            row.addView(tv, LinearLayout.LayoutParams(0, (36 * d).toInt(), 1f).apply {
                marginEnd = (3 * d).toInt()
            })
        }
    }

    // ---- Meme & GIF Card Panel (Offline Hindi/Hinglish Cards + Custom Card + Imgflip Online!) ----

    private fun buildMemePanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF0A0C1B.toInt())
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        val searchBox = EditText(this).apply {
            hint = "Search / create meme card…"
            textSize = 12.5f
            isSingleLine = true
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8B94B5.toInt())
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            background = pillDrawable(0xFF141830.toInt(), accentColor(1), 16f)
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                memeSearchQuery = s?.toString() ?: ""
                memePageLimit = 12
                memeSearchRunnable?.let { handler.removeCallbacks(it) }
                val r = Runnable { refreshMemePanel() }
                memeSearchRunnable = r
                handler.postDelayed(r, 180L)
            }
        })
        val abcBtn = TextView(this).apply {
            text = "ABC"
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(accentColor(0), 0x88FFFFFF.toInt(), 14f)
            setOnClickListener { switchPanel(ActivePanel.KEYS) }
        }
        hdr.addView(searchBox, LinearLayout.LayoutParams(0, (34 * d).toInt(), 1f).apply { marginEnd = (6 * d).toInt() })
        hdr.addView(abcBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * d).toInt()))

        val scroll = ScrollView(this)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(grid)
        root.addView(hdr)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        memeListContainer = grid
        return root
    }

    private fun refreshMemePanel() {
        val box = memeListContainer ?: return
        val d = resources.displayMetrics.density
        box.removeAllViews()
        val page = MemeStore.getCardsPaged(memeSearchQuery, memePageLimit)
        val cards = page.items

        if (cards.isEmpty() && !MemeStore.isLoadingRemote) {
            box.addView(TextView(this).apply {
                text = "No memes found. Type anything above to create a custom card!"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(0xFFB0B7D1.toInt())
                setPadding(0, (36 * d).toInt(), 0, 0)
            })
            return
        }

        cards.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { cIdx, card ->
                val bg = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(card.colorA, card.colorB)
                ).apply {
                    cornerRadius = 14f * d
                    setStroke((1.4f * d).toInt().coerceAtLeast(1), 0x99FFFFFF.toInt())
                }
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding((8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt())
                    background = bg
                    setOnClickListener { sendMemeCard(card) }
                }
                item.addView(TextView(this).apply {
                    text = card.emoji
                    textSize = 24f
                    gravity = Gravity.CENTER
                })
                item.addView(TextView(this).apply {
                    text = if (card.isCustom) "Create: ${card.title}" else card.title
                    textSize = 12f
                    maxLines = 2
                    gravity = Gravity.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    setShadowLayer(4f, 0f, 1.5f, 0xCC000000.toInt())
                })
                row.addView(item, LinearLayout.LayoutParams(0, (82 * d).toInt(), 1f).apply {
                    if (cIdx == 0) marginEnd = (6 * d).toInt()
                })
            }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }

        // Pulsing skeleton placeholder while Imgflip online meme templates finish loading.
        if (MemeStore.isLoadingRemote) {
            val skelRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(2) { i ->
                val skel = View(this).apply {
                    background = pillDrawable(0xFF1E2440.toInt(), 0x33FFFFFF, 14f)
                    alpha = 0.5f
                }
                android.animation.ObjectAnimator.ofFloat(skel, "alpha", 0.35f, 0.85f).apply {
                    duration = 650L
                    repeatMode = android.animation.ValueAnimator.REVERSE
                    repeatCount = android.animation.ValueAnimator.INFINITE
                    start()
                }
                skelRow.addView(skel, LinearLayout.LayoutParams(0, (82 * d).toInt(), 1f).apply {
                    if (i == 0) marginEnd = (6 * d).toInt()
                })
            }
            box.addView(skelRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }

        if (page.hasMore) {
            val moreBtn = TextView(this).apply {
                text = "Load more memes (+12)"
                textSize = 12.5f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = pillDrawable(0x33FFFFFF, accentColor(0), 14f)
                setOnClickListener {
                    memePageLimit += 12
                    refreshMemePanel()
                }
            }
            box.addView(moreBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (38 * d).toInt()).apply {
                bottomMargin = (6 * d).toInt()
            })
        }
    }

    private fun sendMemeCard(card: MemeCard) {
        val ic = currentInputConnection ?: return
        val editorInfo = currentInputEditorInfo
        val mime = MemeStore.mimeTypeFor(card)
        val supportsImg = editorInfo != null && EditorInfoCompat.getContentMimeTypes(editorInfo).any { m ->
            ClipDescription.compareMimeTypes(m, mime) || ClipDescription.compareMimeTypes(m, "image/*")
        }

        if (!supportsImg) {
            // Host field (like plain EditText) doesn't accept rich images -> send crisp text + emoji cleanly.
            ic.commitText("${card.title} ${card.emoji} ", 1)
            switchPanel(ActivePanel.KEYS)
            return
        }

        Toast.makeText(this, "Sending meme…", Toast.LENGTH_SHORT).show()
        Thread {
            val uri = MemeStore.prepareShareUri(this, card)
            handler.post {
                if (uri != null) {
                    val info = InputContentInfoCompat(uri, ClipDescription(card.title, arrayOf(mime)), null)
                    val ok = InputConnectionCompat.commitContent(
                        ic, editorInfo, info,
                        InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null
                    )
                    if (!ok) ic.commitText("${card.title} ${card.emoji} ", 1)
                } else {
                    ic.commitText("${card.title} ${card.emoji} ", 1)
                }
                switchPanel(ActivePanel.KEYS)
            }
        }.start()
    }

    // ---- Stylish Fancy Fonts Drawer ----

    private fun buildFontsPanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF0A0C1B.toInt())
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        hdr.addView(TextView(this).apply {
            text = "Stylish Font Styles (WhatsApp / Insta)"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hdr.addView(TextView(this).apply {
            text = "Done"
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(accentColor(0), 0x88FFFFFF.toInt(), 12f)
            setOnClickListener { switchPanel(ActivePanel.KEYS) }
        })
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(hdr)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        fontsContent = content
        return root
    }

    private fun refreshFontsPanel() {
        val box = fontsContent ?: return
        val d = resources.displayMetrics.density
        box.removeAllViews()
        FontStyle.values().toList().chunked(2).forEachIndexed { rIdx, pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { cIdx, fs ->
                val isSel = settings.fontStyle == fs
                val accent = accentColor(rIdx * 2 + cIdx)
                val btn = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                    background = pillDrawable(
                        fill = if (isSel) RainbowColorEngine.withAlpha(accent, 115) else 0xFF141830.toInt(),
                        stroke = if (isSel) Color.WHITE else RainbowColorEngine.withAlpha(accent, 160),
                        radiusDp = 12f
                    )
                    setOnClickListener {
                        settings = settings.copy(fontStyle = fs)
                        persistAndApplySettings()
                        refreshFontsPanel()
                    }
                }
                btn.addView(TextView(this).apply {
                    text = fs.transform("Jawahar")
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    maxLines = 1
                })
                btn.addView(TextView(this).apply {
                    text = if (isSel) "✓ ${fs.label}" else fs.label
                    textSize = 10.5f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFB8C0DE.toInt())
                })
                row.addView(btn, LinearLayout.LayoutParams(0, (52 * d).toInt(), 1f).apply {
                    if (cIdx == 0) marginEnd = (6 * d).toInt()
                })
            }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }
    }

    // ---- Clipboard Panel ----

    private fun buildClipboardPanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF0A0C1B.toInt())
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        header.addView(TextView(this).apply {
            text = "Clipboard History"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(this).apply {
            text = "Clear"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(0x44FF1744, 0x99FF1744.toInt(), 12f)
            setOnClickListener {
                clipboardStore.clearUnpinned()
                refreshClipboardPanel()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (30 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
        header.addView(TextView(this).apply {
            text = "ABC"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(accentColor(0), 0x88FFFFFF.toInt(), 12f)
            setOnClickListener { switchPanel(ActivePanel.KEYS) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (30 * d).toInt()))

        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        container.addView(header)
        container.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        clipboardListContainer = list
        return container
    }

    private fun refreshClipboardPanel() {
        val list = clipboardListContainer ?: return
        val d = resources.displayMetrics.density
        list.removeAllViews()
        val entries = clipboardStore.getAll()
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Nothing copied yet. Copy text or images to keep them for 48h (passwords are never saved)."
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(0xFFB0B7D1.toInt())
                setPadding(0, (48 * d).toInt(), 0, 0)
            })
            return
        }
        entries.forEachIndexed { idx, entry ->
            val accent = accentColor(idx)
            val ageHrs = ((System.currentTimeMillis() - entry.timestampMs) / 3600000L).coerceAtLeast(0L)
            val statusTxt = if (entry.pinned) "Pinned" else if (ageHrs < 1) "Just now • 2d kept" else "${ageHrs}h ago • ${48 - ageHrs}h left"
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
                background = pillDrawable(RainbowColorEngine.withAlpha(accent, 42), RainbowColorEngine.withAlpha(accent, 140), 12f)
                setOnClickListener {
                    pasteClipEntry(entry)
                    switchPanel(ActivePanel.KEYS)
                }
            }
            if (entry.kind == ClipKind.IMAGE && entry.imagePath != null) {
                val thumb = clipboardStore.loadThumbnail(entry, (46 * d).toInt())
                if (thumb != null) {
                    val iv = android.widget.ImageView(this).apply {
                        setImageBitmap(thumb)
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    }
                    card.addView(iv, LinearLayout.LayoutParams((46 * d).toInt(), (46 * d).toInt()).apply { marginEnd = (8 * d).toInt() })
                }
            }
            val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(TextView(this).apply {
                text = if (entry.kind == ClipKind.IMAGE) "Copied Image" else entry.text
                textSize = 13f
                maxLines = 2
                setTextColor(Color.WHITE)
            })
            textCol.addView(TextView(this).apply {
                text = statusTxt
                textSize = 10f
                setTextColor(0xFF9AA4C4.toInt())
            })
            card.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(TextView(this).apply {
                text = if (entry.pinned) "📌" else "📍"
                textSize = 15f
                setPadding((8 * d).toInt(), 0, (4 * d).toInt(), 0)
                setOnClickListener {
                    clipboardStore.togglePin(entry.id)
                    refreshClipboardPanel()
                }
            })
            card.addView(TextView(this).apply {
                text = "✕"
                textSize = 14f
                setTextColor(0xFFFF8A80.toInt())
                setPadding((6 * d).toInt(), 0, (4 * d).toInt(), 0)
                setOnClickListener {
                    clipboardStore.delete(entry.id)
                    refreshClipboardPanel()
                }
            })
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }
    }

    private fun pasteClipEntry(entry: ClipEntry) {
        val ic = currentInputConnection ?: return
        if (entry.kind == ClipKind.IMAGE) {
            val editorInfo = currentInputEditorInfo
            val imgMime = if (entry.imagePath?.endsWith(".webp", true) == true) "image/webp" else "image/png"
            val supportsImg = editorInfo != null && EditorInfoCompat.getContentMimeTypes(editorInfo).any { mime ->
                ClipDescription.compareMimeTypes(mime, imgMime) || ClipDescription.compareMimeTypes(mime, "image/*")
            }
            if (!supportsImg) {
                Toast.makeText(this, "This box does not accept image paste", Toast.LENGTH_SHORT).show()
                return
            }
            val uri = clipboardStore.getShareUri(entry)
            if (uri != null) {
                val info = InputContentInfoCompat(uri, ClipDescription("Copied image", arrayOf(imgMime)), null)
                val ok = InputConnectionCompat.commitContent(
                    ic, editorInfo, info, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null
                )
                if (!ok) Toast.makeText(this, "Could not paste image here", Toast.LENGTH_SHORT).show()
            }
            return
        }
        ic.commitText(entry.text, 1)
        if (!isPasswordField && entry.text.contains("@")) {
            Regex("""[a-zA-Z0-9._%+\-]{2,}@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""").findAll(entry.text).forEach {
                clipboardStore.recordEmail(it.value)
            }
        }
        currentWord.clear()
        refreshSuggestionsBar()
    }

    // ---- Text Edit D-Pad Panel ----

    private fun buildEditPanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF0A0C1B.toInt())
            setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            gravity = Gravity.CENTER
        }

        fun mkBtn(label: String, colIdx: Int, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            val c = accentColor(colIdx)
            background = pillDrawable(RainbowColorEngine.withAlpha(c, 80), c, 12f)
            setOnClickListener { onClick() }
        }

        val rows = listOf(
            listOf(
                Triple("Select All", 0) { currentInputConnection?.performContextMenuAction(android.R.id.selectAll); Unit },
                Triple("↑", 1) { sendDpad(KeyEvent.KEYCODE_DPAD_UP) },
                Triple("Copy", 2) { currentInputConnection?.performContextMenuAction(android.R.id.copy); Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show() }
            ),
            listOf(
                Triple("←", 3) { sendDpad(KeyEvent.KEYCODE_DPAD_LEFT) },
                Triple("Select", 4) {
                    selectMode = !selectMode
                    Toast.makeText(this, if (selectMode) "Select mode ON" else "Select mode OFF", Toast.LENGTH_SHORT).show()
                },
                Triple("→", 5) { sendDpad(KeyEvent.KEYCODE_DPAD_RIGHT) }
            ),
            listOf(
                Triple("Cut", 1) { currentInputConnection?.performContextMenuAction(android.R.id.cut); Unit },
                Triple("↓", 2) { sendDpad(KeyEvent.KEYCODE_DPAD_DOWN) },
                Triple("Paste", 3) { currentInputConnection?.performContextMenuAction(android.R.id.paste); Unit }
            ),
            listOf(
                Triple("Home", 4) { sendDpad(KeyEvent.KEYCODE_MOVE_HOME) },
                Triple("ABC", 0) { switchPanel(ActivePanel.KEYS) },
                Triple("End", 5) { sendDpad(KeyEvent.KEYCODE_MOVE_END) },
                Triple("⌫", 2) { onDeleteChar() }
            )
        )

        rows.forEach { r ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r.forEachIndexed { idx, (lbl, cIdx, act) ->
                line.addView(mkBtn(lbl, cIdx, act), LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).apply {
                    if (idx < r.lastIndex) marginEnd = (6 * d).toInt()
                })
            }
            container.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }
        return container
    }

    private fun sendDpad(keyCode: Int) {
        val ic = currentInputConnection ?: return
        val meta = if (selectMode) KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, keyCode, 0, meta))
    }

    // ---- In-Keyboard Quick Color Maker Panel ----

    private fun buildThemePanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF0A0C1B.toInt())
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        hdr.addView(TextView(this).apply {
            text = "Jawahar Color Maker (16 Themes)"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hdr.addView(TextView(this).apply {
            text = "Full Studio"
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(0x447C4DFF, 0xAA7C4DFF.toInt(), 12f)
            setOnClickListener { openStudioSettings() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (28 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
        hdr.addView(TextView(this).apply {
            text = "Done"
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(accentColor(0), 0x88FFFFFF.toInt(), 12f)
            setOnClickListener { switchPanel(ActivePanel.KEYS) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (28 * d).toInt()))

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(hdr)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        themeContentContainer = content
        return root
    }

    private fun refreshThemePanel() {
        val box = themeContentContainer ?: return
        val d = resources.displayMetrics.density
        box.removeAllViews()

        fun addSection(title: String) {
            box.addView(TextView(this).apply {
                text = title
                textSize = 11.5f
                setTextColor(0xFFB5BDD8.toInt())
                setPadding(0, (6 * d).toInt(), 0, (4 * d).toInt())
            })
        }

        fun <T> addChipRow(items: List<Pair<String, T>>, selected: T, onPick: (T) -> Unit) {
            val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            items.forEachIndexed { idx, (label, value) ->
                val isSel = value == selected
                val c = accentColor(idx)
                val chip = TextView(this).apply {
                    text = label
                    textSize = 12f
                    gravity = Gravity.CENTER
                    typeface = if (isSel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(if (isSel) RainbowColorEngine.contrastTextColor(c) else Color.WHITE)
                    setPadding((11 * d).toInt(), (5 * d).toInt(), (11 * d).toInt(), (5 * d).toInt())
                    background = pillDrawable(if (isSel) c else 0x26FFFFFF, RainbowColorEngine.withAlpha(c, 160), 14f)
                    setOnClickListener {
                        onPick(value)
                        refreshThemePanel()
                    }
                }
                line.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (30 * d).toInt()).apply {
                    marginEnd = (6 * d).toInt()
                })
            }
            hs.addView(line)
            box.addView(hs)
        }

        addSection("✨ Glass & Blur Themes (Default: Liquid Glass)")
        val gGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        GlassPreset.values().toList().chunked(2).forEach { pair ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { idx, gp ->
                val sel = settings.glassPreset == gp
                val card = TextView(this).apply {
                    text = if (sel) "✓ ${gp.label}\n${gp.subtitle}" else "${gp.label}\n${gp.subtitle}"
                    textSize = 11.5f
                    gravity = Gravity.CENTER_VERTICAL
                    typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setTextColor(Color.WHITE)
                    setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
                    background = pillDrawable(
                        if (sel) 0x882E7DFF.toInt() else 0x33FFFFFF,
                        if (sel) Color.WHITE else 0x66FFFFFF,
                        12f
                    )
                    setOnClickListener {
                        settings = settings.copy(glassPreset = gp)
                        persistAndApplySettings()
                        refreshThemePanel()
                    }
                }
                line.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx == 0) marginEnd = (6 * d).toInt()
                })
            }
            gGrid.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }
        box.addView(gGrid)

        fun addLiveSlider(label: String, value: Int, minVal: Int, maxVal: Int, onChange: (Int) -> Unit) {
            val tv = TextView(this).apply {
                text = "$label: $value%"
                textSize = 11.5f
                setTextColor(0xFFDCE4FA.toInt())
            }
            val sb = android.widget.SeekBar(this).apply {
                max = maxVal - minVal
                progress = (value - minVal).coerceIn(0, max)
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                        val v = minVal + p
                        tv.text = "$label: $v%"
                        if (fromUser) onChange(v)
                    }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) = Unit
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) = Unit
                })
            }
            box.addView(tv)
            box.addView(sb)
        }

        addLiveSlider("Blur Intensity", settings.blurStrength, 0, 100) {
            settings = settings.copy(blurStrength = it); persistAndApplySettings()
        }
        addLiveSlider("Frosted Opacity", settings.glassOpacity, 15, 90) {
            settings = settings.copy(glassOpacity = it); persistAndApplySettings()
        }
        addLiveSlider("Liquid Gloss / Rim Shine", settings.glossIntensity, 0, 100) {
            settings = settings.copy(glossIntensity = it); persistAndApplySettings()
        }

        addSection("Rainbow Palette (for Rainbow Glass)")
        addChipRow(KbTheme.values().map { it.label to it }, settings.theme) { t ->
            settings = settings.copy(theme = t)
            persistAndApplySettings()
        }

        addSection("Wave Style")
        addChipRow(WaveStyle.values().map { it.label to it }, settings.waveStyle) { ws ->
            settings = settings.copy(waveStyle = ws)
            persistAndApplySettings()
        }

        addSection("Key Color Style")
        addChipRow(KeyColorMode.values().map { it.label to it }, settings.keyColorMode) { km ->
            settings = settings.copy(keyColorMode = km)
            persistAndApplySettings()
        }

        addSection("Water Splash Effect")
        addChipRow(SplashStyle.values().map { it.label to it }, settings.splashStyle) { sp ->
            settings = settings.copy(splashStyle = sp)
            persistAndApplySettings()
        }
    }

    // ---- In-Keyboard Quick Settings Drawer (Animations ON/OFF + Glass/Blur + Accuracy) ----

    private fun buildQuickSettingsPanel(): LinearLayout {
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xE80A0C1B.toInt())
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (4 * d).toInt())
        }
        hdr.addView(TextView(this).apply {
            text = "Quick Controls (Glass • Anim • Accuracy)"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        hdr.addView(TextView(this).apply {
            text = "Studio ↗"
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(0x447C4DFF, 0xAA7C4DFF.toInt(), 12f)
            setOnClickListener { openStudioSettings() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (28 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
        hdr.addView(TextView(this).apply {
            text = "Done"
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
            background = pillDrawable(accentColor(0), 0x88FFFFFF.toInt(), 12f)
            setOnClickListener { switchPanel(ActivePanel.KEYS) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (28 * d).toInt()))
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(hdr)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        quickSettingsContainer = content
        return root
    }

    private fun refreshQuickSettingsPanel() {
        val box = quickSettingsContainer ?: return
        val d = resources.displayMetrics.density
        box.removeAllViews()

        fun addToggle(label: String, active: Boolean, onTap: () -> Unit) {
            val row = TextView(this).apply {
                text = if (active) "✓ $label  (ON)" else "○ $label  (OFF)"
                textSize = 12.5f
                gravity = Gravity.CENTER_VERTICAL
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else 0xFFA5AECB.toInt())
                setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
                background = pillDrawable(
                    if (active) 0x8800B8D4.toInt() else 0xFF141830.toInt(),
                    if (active) 0xFF00E5FF.toInt() else 0x44FFFFFF,
                    12f
                )
                setOnClickListener { onTap(); refreshQuickSettingsPanel() }
            }
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (6 * d).toInt()
            })
        }

        addToggle("Enable Animations (Master Switch)", settings.animationsEnabled) {
            settings = settings.copy(animationsEnabled = !settings.animationsEnabled)
            persistAndApplySettings()
        }

        val splitScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val splitRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        SplitMode.values().forEach { sm ->
            val sel = settings.splitMode == sm
            splitRow.addView(TextView(this).apply {
                text = if (sel) "✓ Split: ${sm.label}" else "Split: ${sm.label}"
                textSize = 11.5f
                gravity = Gravity.CENTER
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (sel) Color.BLACK else Color.WHITE)
                setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
                background = pillDrawable(if (sel) 0xFF00E5FF.toInt() else 0x26FFFFFF, 0x9900E5FF.toInt(), 14f)
                setOnClickListener {
                    settings = settings.copy(splitMode = sm)
                    persistAndApplySettings()
                    refreshQuickSettingsPanel()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
        }
        splitScroll.addView(splitRow)
        box.addView(splitScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        })

        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val glassRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        GlassPreset.values().forEachIndexed { idx, gp ->
            val sel = settings.glassPreset == gp
            val c = accentColor(idx)
            glassRow.addView(TextView(this).apply {
                text = gp.label
                textSize = 12f
                gravity = Gravity.CENTER
                typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (sel) RainbowColorEngine.contrastTextColor(c) else Color.WHITE)
                setPadding((11 * d).toInt(), (6 * d).toInt(), (11 * d).toInt(), (6 * d).toInt())
                background = pillDrawable(if (sel) c else 0x26FFFFFF, RainbowColorEngine.withAlpha(c, 165), 14f)
                setOnClickListener {
                    settings = settings.copy(glassPreset = gp)
                    persistAndApplySettings()
                    refreshQuickSettingsPanel()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
        }
        hs.addView(glassRow)
        box.addView(hs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (6 * d).toInt()
        })

        if (settings.animationsEnabled) {
            addToggle("Wave / Ripple Effect", settings.animWaveRipple) {
                settings = settings.copy(animWaveRipple = !settings.animWaveRipple); persistAndApplySettings()
            }
            addToggle("Sparkles / Particles", settings.animSparkles) {
                settings = settings.copy(animSparkles = !settings.animSparkles); persistAndApplySettings()
            }
            addToggle("Background Rainbow Motion", settings.animBgMotion) {
                settings = settings.copy(animBgMotion = !settings.animBgMotion); persistAndApplySettings()
            }
            addToggle("Key Press Pop / Glow", settings.animKeyPop) {
                settings = settings.copy(animKeyPop = !settings.animKeyPop); persistAndApplySettings()
            }
        }
        addToggle("Precision Touch (Fix M↔N)", settings.precisionTouchMode) {
            settings = settings.copy(precisionTouchMode = !settings.precisionTouchMode); persistAndApplySettings()
        }
        addToggle("Smart Proximity Auto-Correct", settings.smartProximityAutoCorrect) {
            settings = settings.copy(smartProximityAutoCorrect = !settings.smartProximityAutoCorrect); persistAndApplySettings()
        }
    }

    private fun triggerVoiceInput() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val i = Intent(this, VoiceInputActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("locale", if (settings.language != KeyboardLang.ENGLISH) "hi-IN" else if (settings.englishDialect == EnglishDialect.UK) "en-GB" else "en-US")
        }
        runCatching { startActivity(i) }.onFailure {
            runCatching { imm?.showInputMethodPicker() }
        }
    }

    private fun openStudioSettings() {
        val i = Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { startActivity(i) }
    }

    // ---- KeyboardActionListener ----

    override fun onCommitText(text: String) {
        if (translatorOpen) {
            translatorBuffer.append(text)
            scheduleTranslation()
            updateTranslatorUi()
            return
        }
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()

        // Apply stylish Unicode font transform when enabled on English text (never in passwords/Hindi).
        if (!isPasswordField && settings.language == KeyboardLang.ENGLISH &&
            settings.fontStyle != FontStyle.NORMAL && text.length == 1 && text[0].isLetterOrDigit()
        ) {
            ic.commitText(settings.fontStyle.transform(text), 1)
            return
        }

        // Double-space period shortcut ("  " -> ". ")
        if (text == " " && settings.doubleSpacePeriod && settings.language != KeyboardLang.HINDI &&
            !isPasswordField && currentWord.isEmpty() && now - lastSpaceMs < 360L
        ) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.endsWith(" ") && before.length >= 2 && before[before.length - 2].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpaceMs = 0L
                updateShiftFromContext()
                refreshSuggestionsBar()
                return
            }
        }

        // Word boundary (Space or punctuation): run Hinglish conversion OR English auto-correct!
        val isBoundary = text == " " || text in listOf(".", ",", "!", "?", ";", ":")
        if (isBoundary && currentWord.isNotEmpty() && !isPasswordField && !isNoSuggestionsField && settings.fontStyle == FontStyle.NORMAL) {
            val raw = currentWord.toString()
            if (settings.language == KeyboardLang.HINGLISH) {
                val hindi = HinglishEngine.primary(raw, settings.smartProximityAutoCorrect)
                if (hindi != raw) {
                    ic.deleteSurroundingText(raw.length, 0)
                    ic.commitText(hindi + text, 1)
                    lastAutoOrig = raw
                    lastAutoReplaced = hindi + text
                    learnWord(hindi)
                    currentWord.clear()
                    if (text == " ") lastSpaceMs = now
                    showingToolsOverride = false
                    updateShiftFromContext()
                    refreshSuggestionsBar()
                    return
                }
            } else if (settings.language == KeyboardLang.ENGLISH && settings.autoCorrect && settings.smartProximityAutoCorrect && !isEmailField) {
                val fixed = WordEngine.bestAutoCorrect(raw, settings.englishDialect, userWords)
                if (fixed != null && fixed != raw) {
                    ic.deleteSurroundingText(raw.length, 0)
                    ic.commitText(fixed + text, 1)
                    lastAutoOrig = raw
                    lastAutoReplaced = fixed + text
                    currentWord.clear()
                    if (text == " ") lastSpaceMs = now
                    showingToolsOverride = false
                    updateShiftFromContext()
                    refreshSuggestionsBar()
                    return
                }
            }
        }

        ic.commitText(text, 1)
        // Auto-save typed email addresses (never in password fields) for future 1-tap email auto-fill.
        if (!isPasswordField && (text == " " || text == "\n")) {
            val tail = runCatching { ic.getTextBeforeCursor(64, 0)?.toString() ?: "" }.getOrDefault("")
            Regex("""[a-zA-Z0-9._%+\-]{2,}@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""").findAll(tail).forEach {
                clipboardStore.recordEmail(it.value)
            }
        }
        lastAutoOrig = null
        lastAutoReplaced = null
        if (text == " ") {
            lastSpaceMs = now
            if (currentWord.isNotEmpty()) {
                learnWord(currentWord.toString())
                currentWord.clear()
            }
            showingToolsOverride = false
        } else if (text.length == 1 && isWordChar(text[0])) {
            currentWord.append(text)
            showingToolsOverride = false
        } else {
            if (currentWord.isNotEmpty()) {
                learnWord(currentWord.toString())
                currentWord.clear()
            }
        }
        updateShiftFromContext()
        refreshSuggestionsBar()
    }

    override fun onDeleteChar() {
        if (translatorOpen) {
            if (translatorBuffer.isNotEmpty()) {
                val last = translatorBuffer.last()
                val drop = if (translatorBuffer.length >= 2 && last.isLowSurrogate()) 2 else 1
                translatorBuffer.delete(translatorBuffer.length - drop, translatorBuffer.length)
                scheduleTranslation()
                updateTranslatorUi()
            }
            return
        }
        val ic = currentInputConnection ?: return
        // Instant Gboard-style Backspace undo right after an auto-correction or Hinglish conversion!
        val orig = lastAutoOrig
        val repl = lastAutoReplaced
        if (orig != null && repl != null) {
            val beforeCheck = ic.getTextBeforeCursor(repl.length, 0)?.toString()
            if (beforeCheck == repl) {
                ic.deleteSurroundingText(repl.length, 0)
                ic.commitText(orig, 1)
                lastAutoOrig = null
                lastAutoReplaced = null
                syncCurrentWordFromCursor()
                refreshSuggestionsBar()
                return
            }
            lastAutoOrig = null
            lastAutoReplaced = null
        }

        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            syncCurrentWordFromCursor()
            refreshSuggestionsBar()
            return
        }
        val before = ic.getTextBeforeCursor(2, 0)
        if (before.isNullOrEmpty()) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
            return
        }
        val deleteLen = if (before.length >= 2 && Character.isLowSurrogate(before[before.length - 1]) && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
        ic.deleteSurroundingText(deleteLen, 0)
        syncCurrentWordFromCursor()
        updateShiftFromContext()
        refreshSuggestionsBar()
    }

    override fun onDeleteWord() {
        if (translatorOpen) {
            val trimmed = translatorBuffer.toString().trimEnd().substringBeforeLast(' ', "")
            translatorBuffer.clear()
            translatorBuffer.append(trimmed)
            scheduleTranslation()
            updateTranslatorUi()
            return
        }
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(40, 0)?.toString() ?: return
        if (before.isEmpty()) return
        var idx = before.length
        while (idx > 0 && before[idx - 1].isWhitespace()) idx--
        while (idx > 0 && !before[idx - 1].isWhitespace()) idx--
        val count = before.length - idx
        if (count > 0) ic.deleteSurroundingText(count, 0)
        lastAutoOrig = null
        lastAutoReplaced = null
        syncCurrentWordFromCursor()
        updateShiftFromContext()
        refreshSuggestionsBar()
    }

    override fun onEnter() {
        if (translatorOpen) {
            commitTranslatorResult()
            return
        }
        val ic = currentInputConnection ?: return
        if (currentWord.isNotEmpty() && settings.language == KeyboardLang.HINGLISH && !isPasswordField) {
            val raw = currentWord.toString()
            val hindi = HinglishEngine.primary(raw, settings.smartProximityAutoCorrect)
            if (hindi != raw) {
                ic.deleteSurroundingText(raw.length, 0)
                ic.commitText(hindi, 1)
            }
            currentWord.clear()
        } else if (currentWord.isNotEmpty()) {
            learnWord(currentWord.toString())
            currentWord.clear()
        }
        if (currentImeAction != EditorInfo.IME_ACTION_NONE && currentImeAction != EditorInfo.IME_ACTION_UNSPECIFIED) {
            val handled = ic.performEditorAction(currentImeAction)
            if (!handled) ic.commitText("\n", 1)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        updateShiftFromContext()
        refreshSuggestionsBar()
    }

    override fun onMoveCursor(steps: Int) {
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted != null && extracted.selectionStart >= 0) {
            val target = (extracted.selectionStart + steps).coerceIn(0, extracted.text.length)
            ic.setSelection(target, target)
        } else {
            val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            repeat(kotlin.math.abs(steps).coerceAtMost(8)) {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
        }
    }

    override fun onOpenEmoji() {
        switchPanel(if (activePanel == ActivePanel.EMOJI) ActivePanel.KEYS else ActivePanel.EMOJI)
    }

    override fun onSwitchInputMethod() {
        runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
    }

    override fun onToggleLanguage(newLang: KeyboardLang) {
        settings = settings.copy(language = newLang)
        KeyboardConfigStore.save(this, settings)
        syncSettingsToAllKeyViews()
        syncDualState(KeyboardPage.ALPHA, ShiftState.OFF, 0)
        currentWord.clear()
        lastAutoOrig = null
        lastAutoReplaced = null
        rebuildToolbar()
        refreshSuggestionsBar()
        Toast.makeText(this, newLang.label, Toast.LENGTH_SHORT).show()
    }

    override fun onGlideWord(visitedChars: String) {
        val ic = currentInputConnection ?: return
        val match = WordEngine.matchGlide(visitedChars, userWords, settings.englishDialect) ?: return
        val prefix = currentWord.toString()
        if (prefix.isNotEmpty()) ic.deleteSurroundingText(prefix.length, 0)

        val out = when {
            settings.language == KeyboardLang.HINGLISH -> HinglishEngine.primary(match)
            settings.fontStyle != FontStyle.NORMAL && !isPasswordField -> settings.fontStyle.transform(match)
            keysView?.shiftState == ShiftState.ON -> {
                keysView?.shiftState = ShiftState.OFF
                match.replaceFirstChar { it.uppercase() }
            }
            keysView?.shiftState == ShiftState.CAPS_LOCK -> match.uppercase()
            else -> match
        }
        ic.commitText("$out ", 1)
        learnWord(out)
        currentWord.clear()
        updateShiftFromContext()
        refreshSuggestionsBar()
    }

    override fun onOneHandedChanged(mode: OneHandedMode) {
        settings = settings.copy(oneHandedMode = mode)
        KeyboardConfigStore.save(this, settings)
    }
}
