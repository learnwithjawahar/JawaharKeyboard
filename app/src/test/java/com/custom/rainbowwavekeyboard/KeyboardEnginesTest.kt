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
}
