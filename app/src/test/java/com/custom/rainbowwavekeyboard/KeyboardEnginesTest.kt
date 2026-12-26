package com.custom.rainbowwavekeyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardEnginesTest {

    @Test
    fun hsvRoundTripAndHueShift() {
        val red = 0xFFFF0000.toInt()
        val hsv = RainbowColorEngine.colorToHsv(red)
        assertEquals(0f, hsv[0], 0.5f)
        assertEquals(1f, hsv[1], 0.01f)
        assertEquals(1f, hsv[2], 0.01f)

        val shifted = RainbowColorEngine.shiftHue(red, 120f)
        assertEquals(0xFF00FF00.toInt(), shifted)

        val shade = RainbowColorEngine.vividShade(0xFFFFA000.toInt(), 16f, 0.78f)
        val shadeHsv = RainbowColorEngine.colorToHsv(shade)
        assertTrue("vividShade should preserve high saturation: ${shadeHsv[1]}", shadeHsv[1] >= 0.70f)

        val wrapped = RainbowColorEngine.samplePalette(intArrayOf(red, 0xFF0000FF.toInt()), -0.1f)
        assertEquals(255, (wrapped ushr 24) and 0xFF)
    }

    @Test
    fun distinctKeysProduceDifferentColorsAndTapShiftChangesThem() {
        val palette = KbTheme.RAINBOW_WAVE.colors
        val c1 = RainbowColorEngine.keyColor(palette, WaveStyle.KEY_BY_KEY, 0.1f, 0.2f, 0, 0f, 0f, true)
        val c2 = RainbowColorEngine.keyColor(palette, WaveStyle.KEY_BY_KEY, 0.2f, 0.2f, 1, 0f, 0f, true)
        val c1Shifted = RainbowColorEngine.keyColor(palette, WaveStyle.KEY_BY_KEY, 0.1f, 0.2f, 0, 0f, 60f, true)
        assertNotEquals("Adjacent keys should differ", c1, c2)
        assertNotEquals("Tap hue shift should change key color", c1, c1Shifted)
    }

    @Test
    fun contrastTextSelectsReadableInk() {
        val brightYellow = 0xFFFFEA00.toInt()
        val deepNavy = 0xFF0B0D1E.toInt()
        assertEquals(0xFF0E101E.toInt(), RainbowColorEngine.contrastTextColor(brightYellow))
        assertEquals(0xFFFFFFFF.toInt(), RainbowColorEngine.contrastTextColor(deepNavy))
    }

    @Test
    fun wordSuggestionsCoverEnglishHinglishEmojiAndFuzzy() {
        val en = WordEngine.suggest("hel")
        assertTrue("Expected hello in $en", en.contains("hello"))

        val love = WordEngine.suggest("love")
        assertTrue("Expected heart emoji in $love", love.contains("❤️"))

        val cap = WordEngine.suggest("Nam")
        assertTrue("Expected capitalized Namaste in $cap", cap.any { it == "Namaste" })

        val typo = WordEngine.suggest("hte")
        assertTrue("Expected transposition fix 'the' in $typo", typo.contains("the"))
    }

    @Test
    fun glideMatchingFindsExpectedWords() {
        val hello = WordEngine.matchGlide("hetrlo")
        assertEquals("hello", hello)

        val rainbow = WordEngine.matchGlide("rasinbow")
        assertEquals("rainbow", rainbow)

        val custom = WordEngine.matchGlide("qwzxk", setOf("qwzxk"))
        assertEquals("qwzxk", custom)
    }

    @Test
    fun nextWordAndCustomPaletteWork() {
        val next = WordEngine.nextWords("good")
        assertTrue(next.contains("morning"))

        val custom = KeyboardSettings(
            theme = KbTheme.CUSTOM_MAKER,
            customColors = listOf(0xFF112233.toInt(), 0xFF445566.toInt())
        )
        assertEquals(2, custom.activePalette().size)
        assertEquals(0xFF112233.toInt(), custom.activePalette()[0])
    }

    @Test
    fun hinglishTransliterationWorksForNamesAndDailyWords() {
        assertEquals("जवाहर", HinglishEngine.primary("jawahar"))
        assertEquals("नमस्ते", HinglishEngine.primary("namaste"))
        assertEquals("रिचा", HinglishEngine.primary("richa"))
        // Matra regression checks (word-final 'i' -> badi ई 'ी', no stray halants!)
        assertEquals("करोगी", HinglishEngine.primary("karogi"))
        assertEquals("जाओगी", HinglishEngine.primary("jaogi"))
        assertEquals("बोलोगी", HinglishEngine.primary("bologi"))
        assertEquals("लड़की", HinglishEngine.primary("ladki"))
        assertEquals("शादी", HinglishEngine.primary("shadi"))
        assertEquals("चलेगी", HinglishEngine.primary("chalegi"))
        val phonUnseen = HinglishEngine.transliterate("pakaogi")
        assertTrue("Expected badi-i matra 'ी' in '$phonUnseen'", phonUnseen.endsWith("ी"))
        val cands = HinglishEngine.candidates("jawahar")
        assertTrue("Expected जवाहर first in $cands", cands.first() == "जवाहर")
        assertTrue("Expected raw roman kept in $cands", cands.contains("jawahar"))
        val continuous = WordEngine.continuousNextWords("करोगी", null, KeyboardLang.HINGLISH)
        assertEquals(3, continuous.size)
        val unseen = HinglishEngine.transliterate("kisan")
        assertTrue("Expected Devanagari for unseen word 'kisan', got '$unseen'", unseen.any { it in '\u0900'..'\u097F' })

        // Backspace crash regressions (must NEVER throw NoSuchElementException on Devanagari/matras/empty!)
        val devaBack = HinglishEngine.candidates("करोग", listOf("करोगी", "करोगे"))
        assertTrue("Expected Hindi completions after Backspace, got $devaBack", devaBack.contains("करोगी"))
        assertTrue(HinglishEngine.candidates("ी").isNotEmpty())
        assertTrue(HinglishEngine.candidates("्").isNotEmpty())
        assertTrue(HinglishEngine.candidates("").isEmpty())
    }

    @Test
    fun grammarAutoCorrectAndDialectWork() {
        assertEquals("the", GrammarEngine.autoCorrectWord("teh", EnglishDialect.US))
        assertEquals("I'm", GrammarEngine.autoCorrectWord("im", EnglishDialect.US))
        assertEquals("colour", GrammarEngine.autoCorrectWord("color", EnglishDialect.UK))
        assertEquals("color", GrammarEngine.autoCorrectWord("colour", EnglishDialect.US))
        assertEquals("I am", GrammarEngine.checkSentence("i is happy")?.replacement)
        assertEquals("an apple", GrammarEngine.checkSentence("eat a apple")?.replacement)
        assertEquals("the", GrammarEngine.checkSentence("open the the")?.replacement)
        assertEquals("didn't go", GrammarEngine.checkSentence("he didn't went")?.replacement)
    }

    @Test
    fun fancyFontsAndEmojiSearchWork() {
        val bold = FontStyle.BOLD.transform("Hi")
        assertNotEquals("Hi", bold)
        val hindiUnchanged = FontStyle.BOLD.transform("जवाहर")
        assertEquals("जवाहर", hindiUnchanged)
        assertTrue(EmojiSearch.search("pyar").contains("❤️"))
        assertTrue(EmojiSearch.search("aag").contains("🔥"))
        assertTrue(KbTheme.values().size >= 15)
    }

    @Test
    fun updaterValidationWorks() {
        val validSha = "a".repeat(64)
        val parsed = AppUpdater.validateUpdateInfo(
            versionCode = 3,
            versionName = "1.2",
            apkUrl = "https://example.com/jk.apk",
            sha256 = validSha.uppercase(),
            notes = "Fixes",
            currentVersionCode = 2
        )
        assertEquals(3, parsed?.versionCode)
        assertEquals("1.2", parsed?.versionName)
        assertEquals(validSha, parsed?.sha256)

        // Same version should return null (already up to date)
        assertEquals(null, AppUpdater.validateUpdateInfo(2, "1.1", "https://example.com/jk.apk", validSha, "", 2))
        // Non-HTTPS APK URL must be rejected
        assertEquals(null, AppUpdater.validateUpdateInfo(5, "2.0", "http://example.com/jk.apk", validSha, "", 1))
        // Missing or invalid SHA-256 checksum must be rejected
        assertEquals(null, AppUpdater.validateUpdateInfo(5, "2.0", "https://example.com/jk.apk", "", "", 1))
        assertEquals(null, AppUpdater.validateUpdateInfo(5, "2.0", "https://example.com/jk.apk", "abc123", "", 1))
        // Empty version name must be rejected
        assertEquals(null, AppUpdater.validateUpdateInfo(5, "  ", "https://example.com/jk.apk", validSha, "", 1))

        // Meme pagination returns bounded pages cleanly
        val page1 = MemeStore.getCardsPaged("", 12)
        assertEquals(12, page1.items.size)
        assertTrue(page1.hasMore)
        val pageAll = MemeStore.getCardsPaged("", 100)
        assertTrue(!pageAll.hasMore)
    }

    @Test
    fun fatFingerProximityAndClipboardRetentionWork() {
        // g is right next to f on QWERTY -> "gile" MUST auto-correct to "file"!
        assertEquals("file", WordEngine.bestAutoCorrect("gile", EnglishDialect.US, emptySet()))
        assertEquals("give", WordEngine.bestAutoCorrect("gice", EnglishDialect.US, emptySet()))
        assertEquals("world", WordEngine.bestAutoCorrect("wprld", EnglishDialect.US, emptySet()))
        assertEquals(null, WordEngine.bestAutoCorrect("file", EnglishDialect.US, emptySet()))
        // 48 hours = 2 full days retention
        assertEquals(48L * 60L * 60L * 1000L, ClipboardStore.RETENTION_MS)
        assertTrue(WordEngine.emailDomains.contains("@gmail.com"))
        assertTrue(WordEngine.emailDomains.contains("@hotmail.com"))
    }

    @Test
    fun precisionHitboxTouchLockAndBorderTieBreakWork() {
        val row = listOf(
            KeyHitbox("a_0", "a", "TXT:a", 0f, 0f, 100f, 120f, isLetter = true),
            KeyHitbox("s_1", "s", "TXT:s", 104f, 0f, 204f, 120f, isLetter = true),
            KeyHitbox("d_2", "d", "TXT:d", 208f, 0f, 308f, 120f, isLetter = true),
            KeyHitbox("n_3", "n", "TXT:n", 600f, 124f, 700f, 244f, isLetter = true),
            KeyHitbox("m_4", "m", "TXT:m", 704f, 124f, 804f, 244f, isLetter = true)
        )
        // Core tap on M always hits M cleanly; core tap on S hits S.
        assertEquals("m", TypingAccuracyEngine.resolveKey(754f, 184f, row, true)?.label)
        assertEquals("s", TypingAccuracyEngine.resolveKey(154f, 60f, row, true)?.label)

        // Border tap right between N (right=700) and M (left=704) uses dictionary prefix tie-break invisibly!
        val biasedToM = TypingAccuracyEngine.resolveKey(701f, 184f, row, true) { c1, c2 ->
            if (c1 == 'm') 1 else if (c2 == 'm') -1 else 0
        }
        assertEquals("m", biasedToM?.label)

        // Touch-lock rejects tiny thumb micro-slide (< 12dp -> 36px at 3x) even near neighbor border!
        val lockedM = row.last()
        val candN = row[3]
        assertTrue(!TypingAccuracyEngine.shouldBreakTouchLock(740f, 184f, 718f, 184f, lockedM, candN, 36f))
        // Deliberate drag past touchSlop into N's core center breaks lock cleanly.
        assertTrue(TypingAccuracyEngine.shouldBreakTouchLock(754f, 184f, 650f, 184f, lockedM, candN, 36f))

        // Border tap between A and S stays deterministic on closest center when tie-break is 0.
        assertEquals("a", TypingAccuracyEngine.resolveKey(99f, 60f, row, true) { _, _ -> 0 }?.label)
        assertEquals("d", TypingAccuracyEngine.resolveKey(212f, 60f, row, true) { _, _ -> 0 }?.label)
    }

    @Test
    fun englishAndHinglishProximityAndAnimationOffWork() {
        // Adjacent-key English & Hinglish corrections (M<->N, J<->K, transposition)
        assertEquals("file", WordEngine.bestAutoCorrect("gile", EnglishDialect.US, emptySet()))
        assertEquals("karogi", HinglishEngine.proximityFix("jarogi"))
        assertEquals("करोगी", HinglishEngine.primary("jarogi", smartProximity = true))
        assertEquals("namaste", HinglishEngine.proximityFix("namaset"))
        assertEquals("नमस्ते", HinglishEngine.primary("namaset", smartProximity = true))
        assertEquals("namaste", HinglishEngine.proximityFix("namste"))
        assertEquals("mujhe", HinglishEngine.proximityFix("nujhe"))
        // Valid Hinglish words are never mangled
        assertEquals(null, HinglishEngine.proximityFix("kal"))
        assertEquals(null, HinglishEngine.proximityFix("kam"))

        // Master animation OFF guarantees zero active loops & zero effects!
        val offState = AnimationState.from(
            KeyboardSettings(
                animationsEnabled = false,
                animWaveRipple = true,
                animSparkles = true,
                animBgMotion = true,
                animKeyPop = true,
                animSpeed = 2.0f,
                animIntensity = 100
            )
        )
        assertTrue(!offState.isMasterOn)
        assertTrue(!offState.waveRippleActive)
        assertTrue(!offState.sparklesActive)
        assertTrue(!offState.bgMotionActive)
        assertTrue(!offState.keyPopActive)
        assertEquals(0f, offState.effectiveSpeed, 0.001f)
        assertEquals(0f, offState.effectiveIntensity, 0.001f)
        assertTrue(!offState.needsFrameLoop(hasTransientEffects = true))

        // Master ON with BG motion OFF stops background loop when no transient effects are active.
        val quietState = AnimationState.from(
            KeyboardSettings(animationsEnabled = true, animBgMotion = false, animWaveRipple = true)
        )
        assertTrue(quietState.waveRippleActive)
        assertTrue(!quietState.bgMotionActive)
        assertTrue(!quietState.needsFrameLoop(hasTransientEffects = false))
        assertTrue(quietState.needsFrameLoop(hasTransientEffects = true))
    }

    @Test
    fun splitKeyboardLandscapeBoundsAndDualRowSplitWork() {
        // Auto-split activates ONLY in real landscape orientation (never misfires on 1080x800 portrait keyboard strip!).
        assertTrue(KeyboardGeometry.isSplitActive(SplitMode.AUTO_LANDSCAPE, isLandscape = true))
        assertTrue(!KeyboardGeometry.isSplitActive(SplitMode.AUTO_LANDSCAPE, isLandscape = false))
        assertTrue(KeyboardGeometry.isSplitActive(SplitMode.ON, isLandscape = false))
        assertTrue(!KeyboardGeometry.isSplitActive(SplitMode.OFF, isLandscape = true))

        // Middle gap leaves a wide empty corridor (28% in landscape, 14% forced portrait).
        val (lB, rB) = KeyboardGeometry.splitBounds(2400f, isLandscape = true, sidePad = 0f)
        assertTrue(rB.first - lB.second >= 670f)
        assertEquals(lB.second - lB.first, rB.second - rB.first, 1f)

        // Balanced QWERTY split: q-t | y-p, a-g | h-l, SHIFT z-v | b-m DEL, 1-5 | 6-0.
        val (qL, qR) = KeyboardGeometry.splitRowTokens(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"))
        assertEquals(listOf("q", "w", "e", "r", "t"), qL)
        assertEquals(listOf("y", "u", "i", "o", "p"), qR)
        val (aL, aR) = KeyboardGeometry.splitRowTokens(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"))
        assertEquals(listOf("a", "s", "d", "f", "g"), aL)
        assertEquals(listOf("h", "j", "k", "l"), aR)
        val (zL, zR) = KeyboardGeometry.splitRowTokens(listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"))
        assertEquals(listOf("SHIFT", "z", "x", "c", "v"), zL)
        assertEquals(listOf("b", "n", "m", "DEL"), zR)
    }

    @Test
    fun floatingDualPanelMathAndIndependentResizeWork() {
        val sw = 2412f
        val sh = 1000f
        val d = 2.625f
        val def = FloatingPanelMath.defaultRects(sw, sh, d)
        // Symmetrical bottom-left and bottom-right defaults with empty open gap between!
        assertEquals(def.left.width, def.right.width, 1f)
        assertEquals(def.left.height, def.right.height, 1f)
        assertEquals(def.left.y, def.right.y, 1f)
        assertTrue(def.right.x - (def.left.x + def.left.width) > 300f)

        // Move clamps safely within screen bounds.
        val movedFar = FloatingPanelMath.resizeFromHandle(def.left, ResizeHandle.MOVE, -500f, -9999f, sw, sh, d)
        assertEquals(0f, movedFar.x, 0.5f)
        assertEquals(0f, movedFar.y, 0.5f)

        // Independent edge & corner resizing (Right grows wider+taller while Left stays unchanged!).
        val widenedR = FloatingPanelMath.resizeFromHandle(def.right, ResizeHandle.LEFT, -80f, 0f, sw, sh, d)
        assertEquals(def.right.width + 80f, widenedR.width, 1f)
        assertEquals(def.right.height, widenedR.height, 1f)
        val resizedCornerL = FloatingPanelMath.resizeFromHandle(def.left, ResizeHandle.TR, 60f, -70f, sw, sh, d)
        assertEquals(def.left.width + 60f, resizedCornerL.width, 1f)
        assertEquals(def.left.height + 70f, resizedCornerL.height, 1f)

        // Min-size guardrail prevents broken/tiny keys.
        val shrunk = FloatingPanelMath.resizeFromHandle(def.left, ResizeHandle.BR, -900f, -900f, sw, sh, d)
        assertTrue(shrunk.width >= FloatingPanelMath.MIN_WIDTH_DP * d - 1f)
        assertTrue(shrunk.height >= FloatingPanelMath.MIN_HEIGHT_DP * d - 1f)

        // Exact Q(1)-T(5) / Y(6)-P(0) split rows + digit hints!
        assertEquals(listOf("q", "w", "e", "r", "t"), FloatingPanelMath.leftAlphaRows[0])
        assertEquals(listOf("y", "u", "i", "o", "p"), FloatingPanelMath.rightAlphaRows[0])
        assertEquals("1", FloatingPanelMath.digitHintMap["q"])
        assertEquals("5", FloatingPanelMath.digitHintMap["t"])
        assertEquals("6", FloatingPanelMath.digitHintMap["y"])
        assertEquals("0", FloatingPanelMath.digitHintMap["p"])

        // Default Spacebar ratio makes Right Spacebar larger than Left Spacebar & both configurable!
        val defaults = KeyboardSettings()
        assertTrue(defaults.rightSplitSpacePct > defaults.leftSplitSpacePct)
        assertEquals(56, defaults.leftSplitSpacePct)
        assertEquals(68, defaults.rightSplitSpacePct)

        // Touch-through verification: center gap is EXCLUDED from touchable region, panels are INCLUDED.
        val midX = (def.left.x + def.left.width + def.right.x) / 2f
        val midY = def.left.y + def.left.height / 2f
        assertTrue(!FloatingPanelMath.isPointInTouchable(midX, midY, def.left, def.right))
        assertTrue(FloatingPanelMath.isPointInTouchable(def.left.x + 20f, midY, def.left, def.right))
        assertTrue(FloatingPanelMath.isPointInTouchable(def.right.x + 20f, midY, def.left, def.right))
        assertTrue(!FloatingPanelMath.isPointInTouchable(midX, 10f, def.left, def.right))

        // Reset restores exact symmetrical placement regardless of prior independent resize.
        val reset = FloatingPanelMath.defaultRects(sw, sh, d)
        assertEquals(def, reset)
    }

    @Test
    fun liquidGlassPhysicsAndGameTranslatorWork() {
        // Master OFF guarantees zero jelly wobble, zero shader wave ripple, zero frame loops.
        val off = AnimationState.from(
            KeyboardSettings(
                animationsEnabled = false,
                animLiquidWobble = true,
                animWaterRipple = true,
                waveStrength = 100
            )
        )
        assertTrue(!off.liquidWobbleActive)
        assertTrue(!off.waterRippleActive)
        assertEquals(0f, off.effectiveWaveStrength, 0.001f)
        assertEquals(1f to 1f, LiquidGlassPhysics.jellyScale(0.05f, enabled = false, strength = 1f))

        // Enabled jelly wobble squishes/rebounds cleanly and settles to (1,1) after ~0.28s.
        val (sx0, sy0) = LiquidGlassPhysics.jellyScale(0.0f, enabled = true, strength = 1f)
        assertTrue(sx0 > 1.0f && sy0 < 1.0f)
        assertEquals(1f to 1f, LiquidGlassPhysics.jellyScale(0.32f, enabled = true, strength = 1f))
        assertTrue(LiquidGlassPhysics.rippleRadiusFrac(0.25f, 1.0f) in 0.2f..0.7f)

        // Instant offline Hinglish/English -> Urdu gaming translator & JSON parser.
        assertEquals("بھائی ریوائیو دو", GameTranslatorEngine.offlineInstant("bhai revive do", TranslatePair.EN_UR))
        assertEquals("آگے دشمن ہے", GameTranslatorEngine.offlineInstant("aage enemy hai", TranslatePair.EN_UR))
        assertEquals("بائیں طرف سے کور دو", GameTranslatorEngine.offlineInstant("cover left", TranslatePair.EN_UR))
        assertTrue(TranslatePair.EN_UR.isRtlDst)
        assertTrue(!TranslatePair.UR_EN.isRtlDst)
        assertEquals(
            "میرا انتظار کرو",
            GameTranslatorEngine.parseTranslateJson("""[[["میرا انتظار کرو","wait for me",null,null,1]],null,"en"]""")
        )
        // Offline word-by-word fallback handles mixed Roman Hinglish gracefully.
        val mixed = GameTranslatorEngine.offlineWordFallback("bhai hurry cover", TranslatePair.EN_UR)
        assertTrue(mixed.contains("بھائی") && mixed.contains("کور"))
        assertTrue(GameTranslatorEngine.defaultUrduCallouts.contains("ریوائیو دو"))
    }

    @Test
    fun bottomRowBackspaceAndLiquidGlassThemesVerified() {
        // Bottom row must contain ONLY [?123], [, (long-press Emoji)], [Wide+Tall SPACE], [Enter]
        assertEquals(listOf("PAGE:SYM1", "TXT:,", "SPACE", "ENTER"), KeyboardGeometry.bottomRowTokens)
        assertTrue(!KeyboardGeometry.bottomRowTokens.contains("LANG"))
        assertTrue(!KeyboardGeometry.bottomRowTokens.contains("EMOJI"))
        assertTrue(!KeyboardGeometry.bottomRowTokens.contains("TXT:."))

        // Enlarged Backspace (1.55x-1.75x) & Spacebar (50%-58% width, taller height weight)
        assertTrue(KeyboardGeometry.BACKSPACE_UNITS in 1.55f..1.75f)
        val spaceRatio = KeyboardGeometry.BOTTOM_SPACE_UNITS / KeyboardGeometry.BOTTOM_ROW_TOTAL_UNITS
        assertTrue(spaceRatio in 0.50f..0.58f)
        assertTrue(KeyboardGeometry.BOTTOM_ROW_HEIGHT_WEIGHT >= 1.15f)

        // All 6 Glass themes present & Liquid Glass is active default with spec slider defaults
        assertEquals(6, GlassPreset.values().size)
        val defaults = KeyboardSettings()
        assertEquals(GlassPreset.LIQUID_GLASS, defaults.glassPreset)
        assertEquals(75, defaults.blurStrength)
        assertEquals(55, defaults.glassOpacity)
        assertEquals(80, defaults.glossIntensity)
        assertTrue(defaults.doubleSpacePeriod)
    }
}
