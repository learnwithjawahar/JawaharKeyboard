package com.custom.rainbowwavekeyboard

import android.content.Context
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Offline dictionary & continuous sentence-prediction engine backed by:
 * - 20k English (US) words (assets/dict_en.txt)
 * - 20k English (UK) words (assets/dict_en_uk.txt)
 * - 12k Hindi Devanagari words (assets/dict_hi.txt)
 * - Hinglish lexicon (assets/dict_hinglish.txt + HinglishEngine)
 * - PersonalCacheStore (on-device frequency + bigram + trigram chat history!)
 */
object WordEngine {

    private val fallbackCore: List<String> = listOf(
        "the", "you", "I", "to", "and", "a", "in", "that", "have", "it", "for", "not", "on", "with",
        "is", "are", "was", "were", "hello", "hi", "hey", "bye", "thanks", "thank", "please", "sorry",
        "good", "morning", "afternoon", "evening", "night", "today", "tomorrow", "yesterday", "love",
        "happy", "birthday", "awesome", "amazing", "great", "nice", "cool", "best", "friend", "family",
        "home", "phone", "mobile", "video", "photo", "music", "song", "food", "water", "coffee", "tea",
        "file", "give", "girl", "world", "time", "work", "send", "mail", "email", "gmail", "form",
        "rainbow", "wave", "splash", "keyboard", "typing", "theme", "color", "colour", "fire", "space",
        "jawahar", "richa", "infotech", "india", "bharat", "namaste", "kya", "hai", "hain", "hoon",
        "karogi", "karoge", "karegi", "karunga", "jaogi", "aaogi", "bologi", "sunogi", "dekhogi",
        "whatsapp", "youtube", "instagram", "google", "download", "upload", "local", "location", "lock",
        "centre", "center", "favour", "favor", "favourite", "favorite", "organise", "organize"
    )

    @Volatile private var enUsDict: List<String> = fallbackCore
    @Volatile private var enUkDict: List<String> = fallbackCore
    @Volatile private var enUsSet: Set<String> = fallbackCore.map { it.lowercase() }.toHashSet()
    @Volatile private var enUkSet: Set<String> = fallbackCore.map { it.lowercase() }.toHashSet()
    @Volatile private var enRank: Map<String, Int> = fallbackCore.withIndex().associate { it.value.lowercase() to it.index }
    @Volatile private var hiDict: List<String> = emptyList()
    @Volatile private var loaded = false

    val emailDomains: List<String> = listOf("@gmail.com", "@hotmail.com", "@yahoo.com", "@outlook.com", "@icloud.com")

    private val qwertyCoords: Map<Char, Pair<Float, Float>> get() = TypingAccuracyEngine.qwertyCoords

    // Rich conversational next-word chains so tapping suggestions builds complete sentences non-stop!
    private val nextWordMap: Map<String, List<String>> = mapOf(
        // English chains
        "hello" to listOf("how", "my", "bro"),
        "hi" to listOf("how", "there", "bro"),
        "hey" to listOf("how", "what's", "bro"),
        "how" to listOf("are", "is", "about"),
        "are" to listOf("you", "we", "they"),
        "you" to listOf("doing", "are", "want"),
        "doing" to listOf("today", "now", "great"),
        "today" to listOf("I", "and", "is"),
        "good" to listOf("morning", "night", "evening"),
        "morning" to listOf("have", "everyone", "bro"),
        "night" to listOf("sweet", "take", "bro"),
        "sweet" to listOf("dreams", "home", "heart"),
        "have" to listOf("a", "to", "you"),
        "a" to listOf("great", "nice", "good"),
        "nice" to listOf("day", "to", "one"),
        "great" to listOf("day", "job", "time"),
        "day" to listOf("today", "ahead", "with"),
        "i" to listOf("am", "will", "love"),
        "am" to listOf("fine", "going", "coming"),
        "fine" to listOf("thank", "how", "and"),
        "thank" to listOf("you", "god", "so"),
        "thanks" to listOf("a", "for", "bro"),
        "so" to listOf("much", "good", "happy"),
        "love" to listOf("you", "this", "it"),
        "will" to listOf("call", "send", "be"),
        "call" to listOf("you", "me", "later"),
        "send" to listOf("me", "location", "photo"),
        "see" to listOf("you", "later", "soon"),
        "take" to listOf("care", "it", "time"),
        "what" to listOf("are", "is", "about"),
        "where" to listOf("are", "is", "you"),
        "happy" to listOf("birthday", "new", "to"),
        "birthday" to listOf("to", "party", "bro"),
        "jawahar" to listOf("keyboard", "kumar", "prajapati"),
        "richa" to listOf("infotech", "ji", "keyboard"),
        // Hindi Devanagari chains (non-stop sentence builder!)
        "आप" to listOf("कैसे", "कहाँ", "क्या"),
        "कैसे" to listOf("हैं", "हो", "रहा"),
        "कैसी" to listOf("हो", "हैं", "लग"),
        "हैं" to listOf("मैं", "सब", "आप"),
        "हो" to listOf("भाई", "तुम", "सब"),
        "मैं" to listOf("ठीक", "घर", "अभी"),
        "ठीक" to listOf("हूँ", "है", "था"),
        "हूँ" to listOf("और", "आप", "मैं"),
        "क्या" to listOf("करोगी", "हाल", "कर"),
        "करोगी" to listOf("आज", "कल", "अब"),
        "करोगे" to listOf("आज", "कल", "अब"),
        "हाल" to listOf("है", "चाल", "हैं"),
        "है" to listOf("और", "भाई", "सब"),
        "सब" to listOf("ठीक", "बढ़िया", "अच्छा"),
        "बहुत" to listOf("अच्छा", "बढ़िया", "धन्यवाद"),
        "अच्छा" to listOf("है", "लगा", "भाई"),
        "नमस्ते" to listOf("जी", "भाई", "कैसे"),
        "शुभ" to listOf("प्रभात", "रात्रि", "दिन"),
        "मेरा" to listOf("नाम", "घर", "काम"),
        "नाम" to listOf("जवाहर", "क्या", "है"),
        "तुम" to listOf("कहाँ", "क्या", "कब"),
        "कहाँ" to listOf("हो", "जा", "से"),
        "कल" to listOf("मिलते", "आना", "सुबह"),
        "मिलते" to listOf("हैं", "कल", "जल्दी"),
        "गुड" to listOf("मॉर्निंग", "नाइट", "इवनिंग"),
        // Hinglish chains
        "kya" to listOf("karogi", "haal", "hai"),
        "kaise" to listOf("ho", "hain", "lag"),
        "theek" to listOf("hai", "hoon", "tha"),
        "good" to listOf("morning", "night", "evening"),
        "mera" to listOf("naam", "ghar", "bhai"),
        "kal" to listOf("milte", "subah", "aana"),
        "bahut" to listOf("accha", "badiya", "pyar")
    )

    private val emojiHints: Map<String, String> = mapOf(
        "love" to "❤️", "pyar" to "❤️", "pyaar" to "❤️", "dil" to "💖", "heart" to "💖",
        "happy" to "😊", "khush" to "😄", "smile" to "😊", "laugh" to "😂", "funny" to "😂",
        "haha" to "😂", "fire" to "🔥", "aag" to "🔥", "mast" to "🔥", "awesome" to "🤩",
        "cool" to "😎", "nice" to "👍", "good" to "👍", "ok" to "👌", "okay" to "👌",
        "thanks" to "🙏", "thank" to "🙏", "namaste" to "🙏", "shukriya" to "🙏", "dhanyawad" to "🙏",
        "party" to "🎉", "birthday" to "🎂", "cake" to "🎂", "gift" to "🎁", "congrats" to "🎊",
        "rainbow" to "🌈", "color" to "🎨", "colour" to "🎨", "rang" to "🌈",
        "water" to "💧", "pani" to "💧", "paani" to "💧", "splash" to "💦", "wave" to "🌊",
        "space" to "🚀", "star" to "⭐", "moon" to "🌙", "sun" to "☀️", "sparkle" to "✨",
        "sad" to "😢", "sorry" to "😔", "cry" to "😭", "angry" to "😠", "miss" to "🥺",
        "hi" to "👋", "hello" to "👋", "hey" to "👋", "bye" to "👋",
        "music" to "🎵", "song" to "🎶", "food" to "🍕", "tea" to "☕", "chai" to "☕",
        "coffee" to "☕", "money" to "💰", "paisa" to "💰", "home" to "🏠", "ghar" to "🏠",
        "car" to "🚗", "bike" to "🏍️", "phone" to "📱", "keyboard" to "⌨️",
        "india" to "🇮🇳", "bharat" to "🇮🇳", "morning" to "🌅", "night" to "🌃",
        "प्यार" to "❤️", "दिल" to "💖", "खुश" to "😊", "नमस्ते" to "🙏", "धन्यवाद" to "🙏",
        "चाय" to "☕", "आग" to "🔥", "पानी" to "💧", "शुक्रिया" to "🙏"
    )

    fun initAsync(ctx: Context) {
        if (loaded) return
        val app = ctx.applicationContext
        Thread {
            if (loaded) return@Thread
            PersonalCacheStore.init(app)
            HinglishEngine.loadFromAsset(app)
            runCatching {
                val usLines = app.assets.open("dict_en.txt").bufferedReader(Charsets.UTF_8).useLines { it.map(String::trim).filter(String::isNotEmpty).toList() }
                val mergedUs = LinkedHashSet<String>(usLines.size + fallbackCore.size).apply {
                    addAll(usLines); addAll(fallbackCore)
                }.toList()
                enUsDict = mergedUs
                enUsSet = mergedUs.map { it.lowercase() }.toHashSet()
                enRank = mergedUs.withIndex().associate { it.value.lowercase() to it.index }
            }
            runCatching {
                val ukLines = app.assets.open("dict_en_uk.txt").bufferedReader(Charsets.UTF_8).useLines { it.map(String::trim).filter(String::isNotEmpty).toList() }
                val mergedUk = LinkedHashSet<String>(ukLines.size + fallbackCore.size).apply {
                    addAll(ukLines); addAll(fallbackCore)
                }.toList()
                enUkDict = mergedUk
                enUkSet = mergedUk.map { it.lowercase() }.toHashSet()
            }
            runCatching {
                hiDict = app.assets.open("dict_hi.txt").bufferedReader(Charsets.UTF_8).useLines { it.map(String::trim).filter(String::isNotEmpty).toList() }
            }
            loaded = true
        }.start()
    }

    fun getHindiDict(): List<String> = hiDict

    fun isKnownWord(wordRaw: String, dialect: EnglishDialect = EnglishDialect.US, userWords: Set<String> = emptySet()): Boolean {
        val w = wordRaw.trim().lowercase()
        if (w.isEmpty()) return false
        val dictSet = if (dialect == EnglishDialect.UK) enUkSet else enUsSet
        return w in dictSet || userWords.any { it.equals(w, ignoreCase = true) }
    }

    /**
     * QWERTY fat-finger proximity matcher: fixes typos like "gile" -> "file" (g sits right next to f!),
     * "gice" -> "give", "wprld" -> "world", "tine" -> "time". Returns ranked real words.
     */
    fun proximityMatches(rawWord: String, dialect: EnglishDialect = EnglishDialect.US, maxResults: Int = 3): List<String> {
        val w = rawWord.trim().lowercase()
        if (w.length < 2 || w.any { it !in 'a'..'z' }) return emptyList()
        val dict = if (dialect == EnglishDialect.UK) enUkDict else enUsDict
        val scanLimit = dict.size.coerceAtMost(14000)
        val scored = mutableListOf<Pair<String, Float>>()

        for (idx in 0 until scanLimit) {
            val cand = dict[idx]
            val lw = cand.lowercase()
            if (lw == w || lw.any { it !in 'a'..'z' }) continue
            val lenDiff = abs(lw.length - w.length)
            if (lenDiff > 1) continue

            val score = proximityEditScore(w, lw, idx)
            if (score > 0f) {
                scored.add(cand to score)
            }
        }
        scored.sortByDescending { it.second }
        return scored.take(maxResults).map { it.first }
    }

    /** High score = adjacent-key substitution / transposition + high real-world word frequency. */
    private fun proximityEditScore(typed: String, cand: String, rankIdx: Int): Float {
        if (typed.length == cand.length) {
            val diffs = mutableListOf<Int>()
            for (i in typed.indices) if (typed[i] != cand[i]) diffs.add(i)
            val freqBonus = (1f - (rankIdx / 16000f).coerceIn(0f, 1f)) * 2.2f
            return when (diffs.size) {
                1 -> {
                    val i = diffs[0]
                    val dKey = keyDistance(typed[i], cand[i])
                    when {
                        dKey <= 0.145f -> 6.0f + freqBonus // Direct neighbor key (g<->f, e<->r, s<->d, etc.!)
                        dKey <= 0.25f -> 4.0f + freqBonus
                        else -> 2.4f + freqBonus
                    }
                }
                2 -> {
                    val (a, b) = diffs[0] to diffs[1]
                    when {
                        // Adjacent letter swap ("hte" -> "the", "flie" -> "file")
                        b == a + 1 && typed[a] == cand[b] && typed[b] == cand[a] -> 5.2f + freqBonus
                        // Two direct-neighbor fat-finger keys (e.g. "gice" -> "give" is 1; "gile" -> "give" is 2!)
                        keyDistance(typed[a], cand[a]) <= 0.16f && keyDistance(typed[b], cand[b]) <= 0.16f -> 3.0f + freqBonus
                        else -> 0f
                    }
                }
                else -> 0f
            }
        }
        // Length off by 1 (accidental extra/missed key)
        if (!isEditDistanceOne(typed, cand)) return 0f
        val freqBonus = (1f - (rankIdx / 16000f).coerceIn(0f, 1f)) * 1.8f
        return 3.4f + freqBonus
    }

    private fun keyDistance(a: Char, b: Char): Float = TypingAccuracyEngine.keyDistance(a, b)

    /** Returns >0 if prefix+a beats prefix+b in the active dictionary/Hinglish lexicon, <0 if prefix+b wins. */
    fun borderPrefixTieScore(
        prefixRaw: String,
        a: Char,
        b: Char,
        language: KeyboardLang,
        dialect: EnglishDialect,
        userWords: Set<String>
    ): Int {
        val p = prefixRaw.trim().lowercase()
        if (p.isEmpty()) return 0
        val pa = p + a.lowercaseChar()
        val pb = p + b.lowercaseChar()
        fun score(cand: String): Int {
            if (language == KeyboardLang.HINGLISH) {
                if (HinglishEngine.hasExactOrPrefix(cand)) return 3
            }
            val dictSet = if (dialect == EnglishDialect.UK) enUkSet else enUsSet
            if (cand in dictSet || userWords.any { it.equals(cand, ignoreCase = true) }) return 3
            val dict = if (dialect == EnglishDialect.UK) enUkDict else enUsDict
            if (dict.take(6000).any { it.lowercase().startsWith(cand) }) return 2
            return 0
        }
        return score(pa) - score(pb)
    }

    /** Returns best automatic typo fix on Space when typed word isn't a valid dictionary word (e.g. "gile" -> "file"). */
    fun bestAutoCorrect(rawWord: String, dialect: EnglishDialect = EnglishDialect.US, userWords: Set<String> = emptySet()): String? {
        val trimmed = rawWord.trim()
        if (trimmed.length < 3 || trimmed.any { !it.isLetter() }) return null
        val fixedKnown = GrammarEngine.autoCorrectWord(trimmed, dialect)
        if (fixedKnown != null && fixedKnown != trimmed) return fixedKnown
        if (isKnownWord(trimmed, dialect, userWords)) return null

        val match = proximityMatches(trimmed, dialect, maxResults = 1).firstOrNull() ?: return null
        val isAllCaps = trimmed.length > 1 && trimmed.all { it.isUpperCase() }
        val isCapFirst = trimmed.first().isUpperCase() && !isAllCaps
        return when {
            isAllCaps -> match.uppercase()
            isCapFirst -> match.replaceFirstChar { it.uppercase() }
            else -> match
        }
    }

    fun suggest(
        prefixRaw: String,
        userWords: Set<String> = emptySet(),
        dialect: EnglishDialect = EnglishDialect.US,
        maxResults: Int = 3
    ): List<String> {
        val prefix = prefixRaw.trim().lowercase()
        if (prefix.isEmpty()) return emptyList()

        val capFirst = prefixRaw.firstOrNull()?.isUpperCase() == true
        val allCaps = prefixRaw.length > 1 && prefixRaw.all { !it.isLetter() || it.isUpperCase() }

        fun applyCase(word: String): String = when {
            word.startsWith("i'") -> "I" + word.substring(1)
            word == "i" -> "I"
            allCaps -> word.uppercase()
            capFirst -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }

        val results = mutableListOf<String>()
        // 1. Personal frequent words FIRST (what the user chats repeatedly!).
        PersonalCacheStore.suggestPrefix(prefixRaw, maxResults = maxResults).forEach { pw ->
            val f = applyCase(pw)
            if (f !in results) results.add(f)
        }
        // 2. Auto-correction fix right up top if prefix is a known typo.
        GrammarEngine.autoCorrectWord(prefixRaw, dialect)?.let { fix ->
            if (!fix.equals(prefixRaw, ignoreCase = false) && fix !in results) {
                results.add(0, fix)
            }
        }

        val prefMatches = mutableListOf<Pair<String, Int>>()
        val fuzzyMatches = mutableListOf<Pair<String, Int>>()
        var exactHit: String? = null

        for (uw in userWords) {
            val lw = uw.lowercase()
            if (lw == prefix) exactHit = uw
            else if (lw.startsWith(prefix)) prefMatches.add(uw to -100)
        }

        val dict = if (dialect == EnglishDialect.UK) enUkDict else enUsDict
        val scanLimit = dict.size.coerceAtMost(20500)
        for (idx in 0 until scanLimit) {
            val w = dict[idx]
            val lw = w.lowercase()
            when {
                lw == prefix -> if (exactHit == null) exactHit = w
                lw.startsWith(prefix) -> prefMatches.add(w to idx)
            }
            if (prefMatches.size >= 14 && exactHit != null) break
        }

        // If the typed word isn't in the dictionary, prioritize QWERTY fat-finger proximity matches (e.g. "gile" -> "file", "give"!)
        if (exactHit == null && prefix.length >= 2) {
            proximityMatches(prefix, dialect, maxResults = 3).forEach { pm ->
                val f = applyCase(pm)
                if (f !in results && results.size < maxResults) results.add(f)
            }
        }

        prefMatches.sortBy { it.second }
        fuzzyMatches.sortBy { it.second }

        exactHit?.let { w ->
            val f = applyCase(w)
            if (f !in results) results.add(f)
        }
        for ((w, _) in prefMatches) {
            if (results.size >= maxResults) break
            val f = applyCase(w)
            if (f !in results) results.add(f)
        }
        for ((w, _) in fuzzyMatches) {
            if (results.size >= maxResults) break
            val f = applyCase(w)
            if (f !in results) results.add(f)
        }

        val emoji = emojiHints[prefix]
        if (emoji != null && emoji !in results) {
            if (results.size < maxResults) results.add(emoji)
            else if (maxResults >= 3) results[maxResults - 1] = emoji
        }
        return results.take(maxResults)
    }

    fun suggestHindi(prefixRaw: String, userWords: Set<String> = emptySet(), maxResults: Int = 3): List<String> {
        val prefix = prefixRaw.trim()
        if (prefix.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        PersonalCacheStore.suggestPrefix(prefix, maxResults = maxResults).forEach { out.add(it) }
        for (uw in userWords) {
            if (uw.startsWith(prefix) && out.size < maxResults) out.add(uw)
        }
        for (hw in hiDict) {
            if (hw.startsWith(prefix) && out.size < maxResults) out.add(hw)
            if (out.size >= maxResults) break
        }
        emojiHints[prefix]?.let { em -> if (out.size < maxResults) out.add(em) }
        return out.toList().take(maxResults)
    }

    /**
     * Non-stop sentence builder: ALWAYS returns 3 smart next-word chips!
     * Priority: personal trigram -> personal bigram -> built-in EN/HI/Hinglish chains -> top personal words -> starters.
     */
    fun continuousNextWords(
        prev1Raw: String?,
        prev2Raw: String? = null,
        language: KeyboardLang = KeyboardLang.ENGLISH,
        maxResults: Int = 3
    ): List<String> {
        val out = LinkedHashSet<String>()
        // 1. Personal chat memory (trigrams + bigrams!)
        PersonalCacheStore.predictNext(prev1Raw, prev2Raw, maxResults).forEach { out.add(it) }
        // 2. Built-in conversational sentence chains
        val key = prev1Raw?.trim()?.let { if (it.any { c -> c in '\u0900'..'\u097F' }) it else it.lowercase() }
        if (key != null && out.size < maxResults) {
            nextWordMap[key]?.forEach { if (out.size < maxResults) out.add(it) }
        }
        // 3. Personal top used words
        val wantHindi = language == KeyboardLang.HINDI || (language == KeyboardLang.HINGLISH && key?.any { it in '\u0900'..'\u097F' } == true)
        if (out.size < maxResults) {
            PersonalCacheStore.topWords(wantHindi, maxResults * 2).forEach {
                if (out.size < maxResults && it != key) out.add(it)
            }
        }
        // 4. Natural starter fallback so suggestion strip NEVER goes blank!
        val starters = when {
            wantHindi -> listOf("नमस्ते", "कैसे", "क्या")
            language == KeyboardLang.HINGLISH -> listOf("kya", "kaise", "accha")
            else -> listOf("I", "How", "Good")
        }
        starters.forEach { if (out.size < maxResults) out.add(it) }
        return out.toList().take(maxResults)
    }

    fun nextWords(previousWord: String, maxResults: Int = 3): List<String> =
        continuousNextWords(previousWord, null, KeyboardLang.ENGLISH, maxResults)

    fun matchGlide(visitedRaw: String, userWords: Set<String> = emptySet(), dialect: EnglishDialect = EnglishDialect.US): String? {
        val path = collapseDuplicates(visitedRaw.lowercase().filter { it.isLetter() })
        if (path.length < 2) return null

        val first = path.first()
        val last = path.last()
        val activeDict = if (dialect == EnglishDialect.UK) enUkDict else enUsDict
        val candidates = LinkedHashSet<String>(userWords.size + activeDict.size.coerceAtMost(10000))
        candidates.addAll(PersonalCacheStore.allWords())
        candidates.addAll(userWords)
        candidates.addAll(fallbackCore)
        val limit = activeDict.size.coerceAtMost(10000)
        for (i in 0 until limit) candidates.add(activeDict[i])

        var bestWord: String? = null
        var bestScore = Float.NEGATIVE_INFINITY

        val firstPt = qwertyCoords[first]
        val lastPt = qwertyCoords[last]

        for (candidate in candidates) {
            val w = candidate.lowercase()
            if (w.length < 2 || w.any { !it.isLetter() }) continue
            val cwFirst = qwertyCoords[w.first()]
            val cwLast = qwertyCoords[w.last()]
            val startDist = if (firstPt != null && cwFirst != null) hypot(firstPt.first - cwFirst.first, firstPt.second - cwFirst.second) else 1f
            val endDist = if (lastPt != null && cwLast != null) hypot(lastPt.first - cwLast.first, lastPt.second - cwLast.second) else 1f
            if (startDist > 0.16f || endDist > 0.16f) continue

            val collapsed = collapseDuplicates(w)
            val overlap = spatialOrderedOverlap(path, collapsed)
            if (overlap < 0.68f) continue

            val lenDiff = abs(collapsed.length - path.length).toFloat()
            val startEndBonus = (if (w.first() == first) 0.55f else 0.15f) + (if (w.last() == last) 0.55f else 0.15f)
            val freqBonus = when {
                candidate in userWords -> 0.45f
                else -> (1f - (enRank[w] ?: 10000) / 14000f) * 0.35f
            }
            val score = overlap * 2.4f + startEndBonus - lenDiff * 0.15f + freqBonus
            if (score > bestScore) {
                bestScore = score
                bestWord = candidate
            }
        }
        return if (bestScore >= 1.55f) bestWord else null
    }

    private fun collapseDuplicates(s: String): String {
        val sb = StringBuilder(s.length)
        var prev = '\u0000'
        for (c in s) {
            if (c != prev) { sb.append(c); prev = c }
        }
        return sb.toString()
    }

    private fun spatialOrderedOverlap(path: String, word: String): Float {
        var pi = 0
        var matched = 0f
        for (c in word) {
            val exactIdx = path.indexOf(c, startIndex = pi)
            if (exactIdx >= 0) {
                matched += 1f
                pi = exactIdx + 1
            } else {
                val cc = qwertyCoords[c] ?: continue
                var bestClose = 0f
                val lookStart = (pi - 1).coerceAtLeast(0)
                val lookEnd = (pi + 3).coerceAtMost(path.length)
                for (j in lookStart until lookEnd) {
                    val pc = qwertyCoords[path[j]] ?: continue
                    if (hypot(cc.first - pc.first, cc.second - pc.second) < 0.14f) {
                        bestClose = maxOf(bestClose, 0.72f)
                        pi = j
                    }
                }
                matched += bestClose
            }
        }
        return matched / word.length.coerceAtLeast(1)
    }

    internal fun isEditDistanceOne(a: String, b: String): Boolean {
        val la = a.length
        val lb = b.length
        if (abs(la - lb) > 1) return false
        var i = 0; var j = 0; var edits = 0
        while (i < la && j < lb) {
            if (a[i] == b[j]) { i++; j++ } else {
                if (++edits > 1) return false
                when {
                    la > lb -> i++
                    lb > la -> j++
                    else -> {
                        if (i + 1 < la && j + 1 < lb && a[i] == b[j + 1] && a[i + 1] == b[j]) { i += 2; j += 2 }
                        else { i++; j++ }
                    }
                }
            }
        }
        if (i < la || j < lb) edits++
        return edits <= 1
    }
}
