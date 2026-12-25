package com.custom.rainbowwavekeyboard

/**
 * Unambiguous auto-correction (US & UK English dialects) + lightweight offline sentence grammar checker.
 * Returns "Did you mean...?" phrase fixes right inside the suggestion strip.
 */
object GrammarEngine {

    private val commonTypos: Map<String, String> = mapOf(
        "teh" to "the", "hte" to "the", "adn" to "and", "nad" to "and", "taht" to "that",
        "thta" to "that", "waht" to "what", "whta" to "what", "hwat" to "what", "jsut" to "just",
        "juts" to "just", "recieve" to "receive", "beleive" to "believe", "acheive" to "achieve",
        "freind" to "friend", "wierd" to "weird", "thier" to "their", "definately" to "definitely",
        "definitly" to "definitely", "seperate" to "separate", "becuase" to "because",
        "beacuse" to "because", "occured" to "occurred", "accomodate" to "accommodate",
        "adress" to "address", "untill" to "until", "wich" to "which", "whihc" to "which",
        "langauge" to "language", "mesage" to "message", "messge" to "message",
        "tommorow" to "tomorrow", "tomorow" to "tomorrow", "goverment" to "government",
        "enviroment" to "environment", "calender" to "calendar", "begining" to "beginning",
        "arguement" to "argument", "knowlege" to "knowledge", "neccessary" to "necessary",
        "necesary" to "necessary", "probablly" to "probably", "probly" to "probably",
        "realy" to "really", "raelly" to "really", "alwasy" to "always", "alwyas" to "always",
        "helo" to "hello", "helllo" to "hello", "hllo" to "hello", "thnks" to "thanks",
        "thanx" to "thanks", "thanku" to "thank you", "thankyou" to "thank you",
        "alot" to "a lot", "infact" to "in fact", "ofcourse" to "of course",
        "goodmorning" to "good morning", "goodnight" to "good night", "evry" to "every",
        "somthing" to "something", "somethng" to "something", "nothng" to "nothing",
        "anythng" to "anything", "becoz" to "because", "coz" to "because",
        // Contractions & standalone I
        "i" to "I", "im" to "I'm", "ive" to "I've", "ill" to "I'll", "id" to "I'd",
        "dont" to "don't", "cant" to "can't", "wont" to "won't", "didnt" to "didn't",
        "doesnt" to "doesn't", "isnt" to "isn't", "arent" to "aren't", "wasnt" to "wasn't",
        "werent" to "weren't", "havent" to "haven't", "hasnt" to "hasn't", "hadnt" to "hadn't",
        "couldnt" to "couldn't", "wouldnt" to "wouldn't", "shouldnt" to "shouldn't",
        "youre" to "you're", "theyre" to "they're", "thats" to "that's", "whats" to "what's",
        "whos" to "who's", "heres" to "here's", "theres" to "there's", "lets" to "let's",
        "youve" to "you've", "weve" to "we've", "youll" to "you'll", "well" to "well",
        // Easy Hinglish slips
        "kese" to "kaise", "nhi" to "nahi"
    )

    // Pair of (US, UK)
    private val dialectPairs: List<Pair<String, String>> = listOf(
        "color" to "colour", "colors" to "colours", "favor" to "favour", "favorite" to "favourite",
        "honor" to "honour", "humor" to "humour", "labor" to "labour", "neighbor" to "neighbour",
        "behavior" to "behaviour", "center" to "centre", "theater" to "theatre", "meter" to "metre",
        "liter" to "litre", "fiber" to "fibre", "organize" to "organise", "realize" to "realise",
        "recognize" to "recognise", "analyze" to "analyse", "apologize" to "apologise",
        "memorize" to "memorise", "specialize" to "specialise", "customize" to "customise",
        "personalize" to "personalise", "traveling" to "travelling", "canceled" to "cancelled",
        "program" to "programme", "catalog" to "catalogue", "dialog" to "dialogue",
        "defense" to "defence", "offense" to "offence", "license" to "licence",
        "gray" to "grey", "tire" to "tyre", "mom" to "mum", "check" to "cheque",
        "jewelry" to "jewellery", "enroll" to "enrol", "fulfill" to "fulfil"
    )
    private val usToUk = dialectPairs.toMap()
    private val ukToUs = dialectPairs.associate { (us, uk) -> uk to us }

    /** Auto-corrects a single completed word respecting US/UK dialect. Returns null if unchanged. */
    fun autoCorrectWord(rawWord: String, dialect: EnglishDialect): String? {
        val w = rawWord.trim()
        if (w.isEmpty() || w.length > 24 || w.any { it.isDigit() }) return null
        val lower = w.lowercase()
        val isAllCaps = w.length > 1 && w.all { !it.isLetter() || it.isUpperCase() }
        val isCapFirst = w.first().isUpperCase() && !isAllCaps

        val typoFix = commonTypos[lower]
        if (typoFix != null && typoFix != w) {
            return when {
                typoFix.startsWith("I") && (typoFix.length == 1 || typoFix[1] == '\'') -> typoFix
                isAllCaps -> typoFix.uppercase()
                isCapFirst -> typoFix.replaceFirstChar { it.uppercase() }
                else -> typoFix
            }
        }
        val dialectFix = if (dialect == EnglishDialect.UK) usToUk[lower] else ukToUs[lower]
        if (dialectFix != null && dialectFix != lower) {
            // Skip ambiguous everyday words like "check" -> "cheque" unless explicitly chosen
            if (lower == "check" || lower == "tire" || lower == "program") return null
            return when {
                isAllCaps -> dialectFix.uppercase()
                isCapFirst -> dialectFix.replaceFirstChar { it.uppercase() }
                else -> dialectFix
            }
        }
        return null
    }

    data class GrammarSuggestion(val badPhrase: String, val replacement: String, val reason: String)

    private val phraseRules: List<Triple<Regex, String, String>> = listOf(
        Triple(Regex("""\b(i)\s+(is|are)\b""", RegexOption.IGNORE_CASE), "I am", "Use \"I am\""),
        Triple(Regex("""\b(i)\s+(has)\b""", RegexOption.IGNORE_CASE), "I have", "Use \"I have\""),
        Triple(Regex("""\b(i)\s+am\s+go\b""", RegexOption.IGNORE_CASE), "I am going", "Verb tense"),
        Triple(Regex("""\b(i)\s+going\b""", RegexOption.IGNORE_CASE), "I am going", "Missing \"am\""),
        Triple(Regex("""\b(you|we|they)\s+is\b""", RegexOption.IGNORE_CASE), "$1 are", "Subject-verb"),
        Triple(Regex("""\b(you|we|they)\s+has\b""", RegexOption.IGNORE_CASE), "$1 have", "Subject-verb"),
        Triple(Regex("""\b(he|she|it)\s+are\b""", RegexOption.IGNORE_CASE), "$1 is", "Subject-verb"),
        Triple(Regex("""\b(he|she|it)\s+have\b""", RegexOption.IGNORE_CASE), "$1 has", "Subject-verb"),
        Triple(Regex("""\b(he|she)\s+go\b""", RegexOption.IGNORE_CASE), "$1 goes", "Use \"goes\""),
        Triple(Regex("""\b(didn'?t|did\s+not)\s+went\b""", RegexOption.IGNORE_CASE), "$1 go", "Use base verb"),
        Triple(Regex("""\bdid\s+you\s+went\b""", RegexOption.IGNORE_CASE), "did you go", "Use base verb"),
        Triple(Regex("""\b(doesn'?t|does\s+not)\s+goes\b""", RegexOption.IGNORE_CASE), "$1 go", "Use base verb"),
        Triple(Regex("""\b(have|has)\s+went\b""", RegexOption.IGNORE_CASE), "$1 gone", "Use \"gone\""),
        Triple(Regex("""\bmore\s+(better|faster|bigger|smaller|easier|harder|nicer|greater)\b""", RegexOption.IGNORE_CASE), "$1", "Double comparative"),
        Triple(Regex("""\bhow\s+is\s+you\b""", RegexOption.IGNORE_CASE), "how are you", "Grammar"),
        Triple(Regex("""\bwhat\s+is\s+you\s+doing\b""", RegexOption.IGNORE_CASE), "what are you doing", "Grammar"),
        Triple(Regex("""\bwhere\s+you\s+going\b""", RegexOption.IGNORE_CASE), "where are you going", "Missing \"are\""),
        Triple(Regex("""\btheir\s+(is|are)\b""", RegexOption.IGNORE_CASE), "there $1", "Spelling"),
        Triple(Regex("""\byour\s+welcome\b""", RegexOption.IGNORE_CASE), "you're welcome", "Contraction"),
        Triple(Regex("""\bits\s+a\s+good\b""", RegexOption.IGNORE_CASE), "it's a good", "Contraction"),
        Triple(Regex("""\bwill\s+goes\b""", RegexOption.IGNORE_CASE), "will go", "Use base verb"),
        Triple(Regex("""\bcan\s+you\s+sends\b""", RegexOption.IGNORE_CASE), "can you send", "Use base verb"),
        Triple(Regex("""\ba\s+(apple|orange|egg|elephant|umbrella|hour|idea|honest|answer|office|email|app)\b""", RegexOption.IGNORE_CASE), "an $1", "Use \"an\""),
        Triple(Regex("""\ban\s+(boy|girl|car|bike|book|dog|cat|phone|house|home|friend|video|photo|day)\b""", RegexOption.IGNORE_CASE), "a $1", "Use \"a\"")
    )

    private val dupWordRegex = Regex("""\b([a-zA-Z]{2,})\s+\1\b""", RegexOption.IGNORE_CASE)

    /** Inspects the tail of the current sentence before the cursor for a grammar or phrasing fix. */
    fun checkSentence(beforeCursor: String): GrammarSuggestion? {
        val tail = beforeCursor.takeLast(80).trimEnd()
        if (tail.length < 4) return null

        // Duplicate adjacent word (e.g. "the the" -> "the")
        dupWordRegex.findAll(tail).lastOrNull()?.let { m ->
            if (m.range.last >= tail.length - 12) {
                return GrammarSuggestion(m.value, m.groupValues[1], "Repeated word")
            }
        }

        for ((regex, repl, reason) in phraseRules) {
            val m = regex.findAll(tail).lastOrNull() ?: continue
            // Only flag near the end of the cursor so we don't keep nagging old sentences.
            if (m.range.last < tail.length - 16) continue
            val replaced = m.value.replace(regex, repl)
            val finalRepl = if (m.value.first().isUpperCase() && !replaced.first().isUpperCase()) {
                replaced.replaceFirstChar { it.uppercase() }
            } else replaced
            if (!finalRepl.equals(m.value, ignoreCase = false)) {
                return GrammarSuggestion(m.value, finalRepl, reason)
            }
        }
        return null
    }
}
