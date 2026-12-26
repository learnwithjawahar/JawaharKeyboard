package com.custom.rainbowwavekeyboard

import android.content.Context
import org.json.JSONArray

enum class BgEffect { WAVES, FIRE, SPACE, MATRIX, SAKURA, SNOW, BUBBLES, LAVA }

enum class KbTheme(
    val label: String,
    val colors: IntArray,
    val bgBase: Int,
    val bgEffect: BgEffect = BgEffect.WAVES
) {
    RAINBOW_WAVE(
        "Rainbow Wave",
        intArrayOf(
            0xFFFF1E78.toInt(), 0xFFFF6D00.toInt(), 0xFFFFD600.toInt(),
            0xFF00E676.toInt(), 0xFF00E5FF.toInt(), 0xFF2979FF.toInt(), 0xFFAA00FF.toInt()
        ),
        0xFF060714.toInt(),
        BgEffect.WAVES
    ),
    FIRE_BURN(
        "Fire Burn",
        intArrayOf(
            0xFFFF1700.toInt(), 0xFFFF5E00.toInt(), 0xFFFF9100.toInt(),
            0xFFFFD600.toInt(), 0xFFFF3D00.toInt()
        ),
        0xFF140502.toInt(),
        BgEffect.FIRE
    ),
    SPACE_GALAXY(
        "Space Galaxy",
        intArrayOf(
            0xFF5E35B1.toInt(), 0xFF3949AB.toInt(), 0xFF00E5FF.toInt(),
            0xFFD500F9.toInt(), 0xFF7C4DFF.toInt()
        ),
        0xFF040310.toInt(),
        BgEffect.SPACE
    ),
    LAVA_MAGMA(
        "Lava Magma",
        intArrayOf(
            0xFFD50000.toInt(), 0xFFFF3D00.toInt(), 0xFFFF6D00.toInt(),
            0xFFFFAB00.toInt(), 0xFF8E0000.toInt()
        ),
        0xFF120303.toInt(),
        BgEffect.LAVA
    ),
    NEON_CYBER(
        "Neon Cyber",
        intArrayOf(
            0xFF00F0FF.toInt(), 0xFF0091FF.toInt(), 0xFF7C4DFF.toInt(),
            0xFFE040FB.toInt(), 0xFFFF1E8E.toInt(), 0xFF18FFFF.toInt()
        ),
        0xFF050A1B.toInt(),
        BgEffect.WAVES
    ),
    OCEAN_SPLASH(
        "Ocean Splash",
        intArrayOf(
            0xFF2979FF.toInt(), 0xFF00B8D4.toInt(), 0xFF00F5FF.toInt(),
            0xFF64FFDA.toInt(), 0xFF40C4FF.toInt()
        ),
        0xFF04111D.toInt(),
        BgEffect.BUBBLES
    ),
    MATRIX_RAIN(
        "Matrix Code",
        intArrayOf(
            0xFF00E676.toInt(), 0xFF00C853.toInt(), 0xFF69F0AE.toInt(),
            0xFF1DE9B6.toInt(), 0xFF00A152.toInt()
        ),
        0xFF020C06.toInt(),
        BgEffect.MATRIX
    ),
    SAKURA_BREEZE(
        "Sakura Pink",
        intArrayOf(
            0xFFFF4081.toInt(), 0xFFFF80AB.toInt(), 0xFFF48FB1.toInt(),
            0xFFEA80FC.toInt(), 0xFFFF5C8D.toInt()
        ),
        0xFF170812.toInt(),
        BgEffect.SAKURA
    ),
    ICE_CRYSTAL(
        "Ice Snow",
        intArrayOf(
            0xFF80D8FF.toInt(), 0xFF40C4FF.toInt(), 0xFF00E5FF.toInt(),
            0xFFE1F5FE.toInt(), 0xFF448AFF.toInt()
        ),
        0xFF050E1C.toInt(),
        BgEffect.SNOW
    ),
    ROYAL_GOLD(
        "Royal Gold",
        intArrayOf(
            0xFFFFD700.toInt(), 0xFFFFC107.toInt(), 0xFFFFAB00.toInt(),
            0xFFFFE57F.toInt(), 0xFFFF8F00.toInt()
        ),
        0xFF110D04.toInt(),
        BgEffect.SPACE
    ),
    AURORA_BOREALIS(
        "Aurora Glow",
        intArrayOf(
            0xFF00F5A0.toInt(), 0xFF00D9F5.toInt(), 0xFF4FACFE.toInt(),
            0xFF7F00FF.toInt(), 0xFFE100FF.toInt()
        ),
        0xFF051118.toInt(),
        BgEffect.WAVES
    ),
    SUNSET_FLAME(
        "Sunset Flame",
        intArrayOf(
            0xFFFFEA00.toInt(), 0xFFFF9100.toInt(), 0xFFFF3D00.toInt(),
            0xFFFF006E.toInt(), 0xFFB5179E.toInt()
        ),
        0xFF14070D.toInt(),
        BgEffect.FIRE
    ),
    CANDY_PASTEL(
        "Candy Pastel",
        intArrayOf(
            0xFFFF75B5.toInt(), 0xFFFFB86C.toInt(), 0xFFFFF275.toInt(),
            0xFF72EFB2.toInt(), 0xFF70E4FF.toInt(), 0xFFC792EA.toInt()
        ),
        0xFF120E20.toInt(),
        BgEffect.BUBBLES
    ),
    POP_CHROME(
        "Pop Chrome",
        intArrayOf(
            0xFFFF007F.toInt(), 0xFFFFD000.toInt(), 0xFF52FF00.toInt(),
            0xFF00F0FF.toInt(), 0xFF7A00FF.toInt()
        ),
        0xFF0C0717.toInt(),
        BgEffect.WAVES
    ),
    MIDNIGHT_VIOLET(
        "Violet Nebula",
        intArrayOf(
            0xFF7C4DFF.toInt(), 0xFF9C27B0.toInt(), 0xFFE040FB.toInt(),
            0xFF651FFF.toInt(), 0xFFFF4081.toInt()
        ),
        0xFF0B0518.toInt(),
        BgEffect.SPACE
    ),
    CUSTOM_MAKER(
        "Color Maker",
        intArrayOf(
            0xFFFF2A85.toInt(), 0xFFFFA800.toInt(), 0xFF00E676.toInt(),
            0xFF00E5FF.toInt(), 0xFF9C27FF.toInt()
        ),
        0xFF070816.toInt(),
        BgEffect.WAVES
    )
}

enum class WaveStyle(val label: String) {
    HORIZONTAL("Wave Flow"),
    DIAGONAL("Diagonal RGB"),
    PLASMA("Liquid Wave"),
    RADIAL("Pulse Ripple"),
    KEY_BY_KEY("Rainbow Keys")
}

enum class KeyColorMode(val label: String) {
    DISTINCT_FILL("Full Color"),
    GLOW_GLASS("Glow Glass"),
    NEON_OUTLINE("Neon Border")
}

enum class GlassPreset(val label: String, val subtitle: String) {
    LIQUID_GLASS("Liquid Glass", "Clear iOS 26 lens"),
    FROSTED_BLUR("Frosted", "Matte • Grain • Blur"),
    GLOSSY_CRYSTAL("Glossy Effect", "Wet shine • Mirror"),
    RAINBOW_WAVE_GLASS("Rainbow Glass", "Liquid rainbow tint"),
    MIDNIGHT_DARK_GLASS("Midnight Glass", "Dark smoky + silver"),
    CLEAN_MINIMAL("Clean Minimal", "Flat zero-blur")
}

enum class SplashStyle(val label: String) {
    WATER_DROP("Water Splash"),
    WAVE_PULSE("Wave Pulse"),
    RAINBOW_RING("Rainbow Ring"),
    NEON_BURST("Sparkle Burst")
}

enum class OneHandedMode(val label: String) {
    OFF("Full"),
    LEFT("Left"),
    RIGHT("Right")
}

enum class SplitMode(val label: String) {
    AUTO_LANDSCAPE("Auto Landscape"),
    ON("Always Split"),
    OFF("Off")
}

enum class KeyboardLang(val label: String, val shortLabel: String) {
    ENGLISH("English", "EN"),
    HINGLISH("Hinglish (अ)", "EN→हि"),
    HINDI("हिन्दी", "हि")
}

enum class EnglishDialect(val label: String) {
    US("English (US)"),
    UK("English (UK)")
}

data class KeyboardSettings(
    val theme: KbTheme = KbTheme.RAINBOW_WAVE,
    val customColors: List<Int> = KbTheme.CUSTOM_MAKER.colors.toList(),
    val waveStyle: WaveStyle = WaveStyle.DIAGONAL,
    val keyColorMode: KeyColorMode = KeyColorMode.DISTINCT_FILL,
    val splashStyle: SplashStyle = SplashStyle.WATER_DROP,
    val waveSpeed: Float = 1.0f,
    val splashIntensity: Float = 1.0f,
    val tapColorShift: Boolean = true,
    val tapShiftStep: Float = 26f,
    val distinctKeyColors: Boolean = true,
    val keyCornerRadiusDp: Float = 11f,
    val heightPercent: Int = 105,
    val showNumberRow: Boolean = true,
    val showSuggestions: Boolean = true,
    val autoCorrect: Boolean = true,
    val grammarCheck: Boolean = true,
    val autoCapitalize: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val keyPopupPreview: Boolean = true,
    val glideTyping: Boolean = true,
    val spaceCursorSwipe: Boolean = true,
    val swipeDeleteWord: Boolean = true,
    val hapticEnabled: Boolean = true,
    val hapticStrength: Int = 1,
    val soundEnabled: Boolean = false,
    val oneHandedMode: OneHandedMode = OneHandedMode.OFF,
    val splitMode: SplitMode = SplitMode.AUTO_LANDSCAPE,
    val leftSplitSpacePct: Int = 56,
    val rightSplitSpacePct: Int = 68,
    val language: KeyboardLang = KeyboardLang.ENGLISH,
    val englishDialect: EnglishDialect = EnglishDialect.US,
    val fontStyle: FontStyle = FontStyle.NORMAL,
    // Frosted Liquid Glass & Blur styling (default active on fresh install & upgrade!)
    val glassPreset: GlassPreset = GlassPreset.LIQUID_GLASS,
    val blurStrength: Int = 75,
    val glassOpacity: Int = 55,
    val glossIntensity: Int = 80,
    // Complete animation controls (master OFF truly stops all loops)
    val animationsEnabled: Boolean = true,
    val animWaveRipple: Boolean = true,
    val animLiquidWobble: Boolean = true,
    val animWaterRipple: Boolean = true,
    val waveStrength: Int = 80,
    val animSparkles: Boolean = true,
    val animBgMotion: Boolean = true,
    val animKeyPop: Boolean = true,
    val animSpeed: Float = 1.0f,
    val animIntensity: Int = 85,
    // Precision typing accuracy controls
    val precisionTouchMode: Boolean = true,
    val smartProximityAutoCorrect: Boolean = true
) {
    fun activePalette(): IntArray {
        val src = if (theme == KbTheme.CUSTOM_MAKER && customColors.size >= 2) {
            customColors.toIntArray()
        } else {
            theme.colors
        }
        return if (src.size >= 2) src else KbTheme.RAINBOW_WAVE.colors
    }
}

object KeyboardConfigStore {
    private const val PREFS = "rainbow_kb_prefs_v3" // Auto-activates Liquid Glass default on upgrade!
    private const val K_THEME = "theme"
    private const val K_CUSTOM_COLORS = "custom_colors"
    private const val K_WAVE_STYLE = "wave_style"
    private const val K_KEY_COLOR_MODE = "key_color_mode"
    private const val K_SPLASH_STYLE = "splash_style"
    private const val K_WAVE_SPEED = "wave_speed"
    private const val K_SPLASH_INTENSITY = "splash_intensity"
    private const val K_TAP_SHIFT = "tap_shift"
    private const val K_TAP_STEP = "tap_step"
    private const val K_DISTINCT = "distinct_keys"
    private const val K_RADIUS = "corner_radius"
    private const val K_HEIGHT = "height_pct"
    private const val K_NUM_ROW = "show_num_row"
    private const val K_SUGGEST = "show_suggest"
    private const val K_AUTOCORRECT = "auto_correct"
    private const val K_GRAMMAR = "grammar_check"
    private const val K_AUTOCAP = "auto_cap"
    private const val K_DOUBLE_SPACE = "double_space"
    private const val K_POPUP = "key_popup"
    private const val K_GLIDE = "glide_typing"
    private const val K_SPACE_CURSOR = "space_cursor"
    private const val K_SWIPE_DEL = "swipe_del"
    private const val K_HAPTIC = "haptic"
    private const val K_HAPTIC_STR = "haptic_str"
    private const val K_SOUND = "sound"
    private const val K_ONE_HAND = "one_hand"
    private const val K_SPLIT_MODE = "split_mode"
    private const val K_SPLIT_L_SPACE = "split_left_space_pct"
    private const val K_SPLIT_R_SPACE = "split_right_space_pct"
    private const val K_LANG = "lang"
    private const val K_DIALECT = "dialect"
    private const val K_FONT = "font_style"
    private const val K_GLASS_PRESET = "glass_preset"
    private const val K_BLUR_STRENGTH = "blur_strength"
    private const val K_GLASS_OPACITY = "glass_opacity"
    private const val K_GLOSS_INTENSITY = "gloss_intensity"
    private const val K_ANIM_MASTER = "anim_master"
    private const val K_ANIM_WAVE = "anim_wave"
    private const val K_ANIM_LIQUID_WOBBLE = "anim_liquid_wobble"
    private const val K_ANIM_WATER_RIPPLE = "anim_water_ripple"
    private const val K_WAVE_STRENGTH = "wave_strength"
    private const val K_ANIM_SPARKLES = "anim_sparkles"
    private const val K_ANIM_BG = "anim_bg"
    private const val K_ANIM_KEY_POP = "anim_key_pop"
    private const val K_ANIM_SPEED = "anim_speed"
    private const val K_ANIM_INTENSITY = "anim_intensity"
    private const val K_PRECISION_TOUCH = "precision_touch"
    private const val K_SMART_PROX = "smart_prox"
    private const val K_USER_WORDS = "user_words"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun registerListener(ctx: Context, listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(ctx: Context, listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(ctx).unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun load(ctx: Context): KeyboardSettings {
        val p = prefs(ctx)
        val custom = runCatching {
            val raw = p.getString(K_CUSTOM_COLORS, null) ?: return@runCatching KbTheme.CUSTOM_MAKER.colors.toList()
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getInt(it) }.takeIf { it.size >= 2 }
                ?: KbTheme.CUSTOM_MAKER.colors.toList()
        }.getOrDefault(KbTheme.CUSTOM_MAKER.colors.toList())

        fun <T : Enum<T>> readEnum(key: String, default: T, values: Array<T>): T {
            val name = p.getString(key, default.name)
            return values.firstOrNull { it.name == name } ?: default
        }

        return KeyboardSettings(
            theme = readEnum(K_THEME, KbTheme.RAINBOW_WAVE, KbTheme.values()),
            customColors = custom,
            waveStyle = readEnum(K_WAVE_STYLE, WaveStyle.DIAGONAL, WaveStyle.values()),
            keyColorMode = readEnum(K_KEY_COLOR_MODE, KeyColorMode.DISTINCT_FILL, KeyColorMode.values()),
            splashStyle = readEnum(K_SPLASH_STYLE, SplashStyle.WATER_DROP, SplashStyle.values()),
            waveSpeed = p.getFloat(K_WAVE_SPEED, 1.0f).coerceIn(0f, 2.5f),
            splashIntensity = p.getFloat(K_SPLASH_INTENSITY, 1.0f).coerceIn(0.4f, 1.6f),
            tapColorShift = p.getBoolean(K_TAP_SHIFT, true),
            tapShiftStep = p.getFloat(K_TAP_STEP, 26f).coerceIn(8f, 90f),
            distinctKeyColors = p.getBoolean(K_DISTINCT, true),
            keyCornerRadiusDp = p.getFloat(K_RADIUS, 11f).coerceIn(2f, 20f),
            heightPercent = p.getInt(K_HEIGHT, 100).coerceIn(68, 135),
            showNumberRow = p.getBoolean(K_NUM_ROW, true),
            showSuggestions = p.getBoolean(K_SUGGEST, true),
            autoCorrect = p.getBoolean(K_AUTOCORRECT, true),
            grammarCheck = p.getBoolean(K_GRAMMAR, true),
            autoCapitalize = p.getBoolean(K_AUTOCAP, true),
            doubleSpacePeriod = p.getBoolean(K_DOUBLE_SPACE, true),
            keyPopupPreview = p.getBoolean(K_POPUP, true),
            glideTyping = p.getBoolean(K_GLIDE, true),
            spaceCursorSwipe = p.getBoolean(K_SPACE_CURSOR, true),
            swipeDeleteWord = p.getBoolean(K_SWIPE_DEL, true),
            hapticEnabled = p.getBoolean(K_HAPTIC, true),
            hapticStrength = p.getInt(K_HAPTIC_STR, 1).coerceIn(0, 2),
            soundEnabled = p.getBoolean(K_SOUND, false),
            oneHandedMode = readEnum(K_ONE_HAND, OneHandedMode.OFF, OneHandedMode.values()),
            splitMode = readEnum(K_SPLIT_MODE, SplitMode.AUTO_LANDSCAPE, SplitMode.values()),
            leftSplitSpacePct = p.getInt(K_SPLIT_L_SPACE, 56).coerceIn(35, 72),
            rightSplitSpacePct = p.getInt(K_SPLIT_R_SPACE, 68).coerceIn(40, 78),
            language = readEnum(K_LANG, KeyboardLang.ENGLISH, KeyboardLang.values()),
            englishDialect = readEnum(K_DIALECT, EnglishDialect.US, EnglishDialect.values()),
            fontStyle = readEnum(K_FONT, FontStyle.NORMAL, FontStyle.values()),
            glassPreset = readEnum(K_GLASS_PRESET, GlassPreset.LIQUID_GLASS, GlassPreset.values()),
            blurStrength = p.getInt(K_BLUR_STRENGTH, 75).coerceIn(0, 100),
            glassOpacity = p.getInt(K_GLASS_OPACITY, 55).coerceIn(15, 90),
            glossIntensity = p.getInt(K_GLOSS_INTENSITY, 80).coerceIn(0, 100),
            animationsEnabled = p.getBoolean(K_ANIM_MASTER, true),
            animWaveRipple = p.getBoolean(K_ANIM_WAVE, true),
            animLiquidWobble = p.getBoolean(K_ANIM_LIQUID_WOBBLE, true),
            animWaterRipple = p.getBoolean(K_ANIM_WATER_RIPPLE, true),
            waveStrength = p.getInt(K_WAVE_STRENGTH, 80).coerceIn(0, 100),
            animSparkles = p.getBoolean(K_ANIM_SPARKLES, true),
            animBgMotion = p.getBoolean(K_ANIM_BG, true),
            animKeyPop = p.getBoolean(K_ANIM_KEY_POP, true),
            animSpeed = p.getFloat(K_ANIM_SPEED, 1.0f).coerceIn(0.25f, 2.0f),
            animIntensity = p.getInt(K_ANIM_INTENSITY, 85).coerceIn(0, 100),
            precisionTouchMode = p.getBoolean(K_PRECISION_TOUCH, true),
            smartProximityAutoCorrect = p.getBoolean(K_SMART_PROX, true)
        )
    }

    fun save(ctx: Context, s: KeyboardSettings) {
        val arr = JSONArray().apply { s.customColors.forEach { put(it) } }
        prefs(ctx).edit()
            .putString(K_THEME, s.theme.name)
            .putString(K_CUSTOM_COLORS, arr.toString())
            .putString(K_WAVE_STYLE, s.waveStyle.name)
            .putString(K_KEY_COLOR_MODE, s.keyColorMode.name)
            .putString(K_SPLASH_STYLE, s.splashStyle.name)
            .putFloat(K_WAVE_SPEED, s.waveSpeed)
            .putFloat(K_SPLASH_INTENSITY, s.splashIntensity)
            .putBoolean(K_TAP_SHIFT, s.tapColorShift)
            .putFloat(K_TAP_STEP, s.tapShiftStep)
            .putBoolean(K_DISTINCT, s.distinctKeyColors)
            .putFloat(K_RADIUS, s.keyCornerRadiusDp)
            .putInt(K_HEIGHT, s.heightPercent)
            .putBoolean(K_NUM_ROW, s.showNumberRow)
            .putBoolean(K_SUGGEST, s.showSuggestions)
            .putBoolean(K_AUTOCORRECT, s.autoCorrect)
            .putBoolean(K_GRAMMAR, s.grammarCheck)
            .putBoolean(K_AUTOCAP, s.autoCapitalize)
            .putBoolean(K_DOUBLE_SPACE, s.doubleSpacePeriod)
            .putBoolean(K_POPUP, s.keyPopupPreview)
            .putBoolean(K_GLIDE, s.glideTyping)
            .putBoolean(K_SPACE_CURSOR, s.spaceCursorSwipe)
            .putBoolean(K_SWIPE_DEL, s.swipeDeleteWord)
            .putBoolean(K_HAPTIC, s.hapticEnabled)
            .putInt(K_HAPTIC_STR, s.hapticStrength)
            .putBoolean(K_SOUND, s.soundEnabled)
            .putString(K_ONE_HAND, s.oneHandedMode.name)
            .putString(K_SPLIT_MODE, s.splitMode.name)
            .putInt(K_SPLIT_L_SPACE, s.leftSplitSpacePct)
            .putInt(K_SPLIT_R_SPACE, s.rightSplitSpacePct)
            .putString(K_LANG, s.language.name)
            .putString(K_DIALECT, s.englishDialect.name)
            .putString(K_FONT, s.fontStyle.name)
            .putString(K_GLASS_PRESET, s.glassPreset.name)
            .putInt(K_BLUR_STRENGTH, s.blurStrength)
            .putInt(K_GLASS_OPACITY, s.glassOpacity)
            .putInt(K_GLOSS_INTENSITY, s.glossIntensity)
            .putBoolean(K_ANIM_MASTER, s.animationsEnabled)
            .putBoolean(K_ANIM_WAVE, s.animWaveRipple)
            .putBoolean(K_ANIM_LIQUID_WOBBLE, s.animLiquidWobble)
            .putBoolean(K_ANIM_WATER_RIPPLE, s.animWaterRipple)
            .putInt(K_WAVE_STRENGTH, s.waveStrength)
            .putBoolean(K_ANIM_SPARKLES, s.animSparkles)
            .putBoolean(K_ANIM_BG, s.animBgMotion)
            .putBoolean(K_ANIM_KEY_POP, s.animKeyPop)
            .putFloat(K_ANIM_SPEED, s.animSpeed)
            .putInt(K_ANIM_INTENSITY, s.animIntensity)
            .putBoolean(K_PRECISION_TOUCH, s.precisionTouchMode)
            .putBoolean(K_SMART_PROX, s.smartProximityAutoCorrect)
            .apply()
    }

    fun loadUserWords(ctx: Context): MutableSet<String> {
        val set = prefs(ctx).getStringSet(K_USER_WORDS, emptySet()) ?: emptySet()
        return set.toMutableSet()
    }

    fun saveUserWords(ctx: Context, words: Set<String>) {
        val trimmed = words.toList().takeLast(500).toSet()
        prefs(ctx).edit().putStringSet(K_USER_WORDS, trimmed).apply()
    }

    fun clearUserWords(ctx: Context) {
        prefs(ctx).edit().remove(K_USER_WORDS).apply()
    }
}
