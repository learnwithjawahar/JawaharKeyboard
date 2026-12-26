package com.custom.rainbowwavekeyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

enum class TranslatePair(
    val label: String,
    val srcCode: String,
    val dstCode: String,
    val mlSrc: String,
    val mlDst: String,
    val isRtlDst: Boolean
) {
    EN_UR("EN→UR", "en", "ur", TranslateLanguage.ENGLISH, TranslateLanguage.URDU, true),
    UR_EN("UR→EN", "ur", "en", TranslateLanguage.URDU, TranslateLanguage.ENGLISH, false),
    HI_UR("HI→UR", "hi", "ur", TranslateLanguage.HINDI, TranslateLanguage.URDU, true),
    EN_HI("EN→HI", "en", "hi", TranslateLanguage.ENGLISH, TranslateLanguage.HINDI, false),
    EN_AR("EN→AR", "en", "ar", TranslateLanguage.ENGLISH, TranslateLanguage.ARABIC, true)
}

/**
 * Zero-paid-API Hybrid Game-Chat Translator:
 * 1) Instant offline Roman Hinglish/Gaming -> Urdu dictionary (~0ms)
 * 2) Lightweight HTTPS free fallback (2.5s strict timeout) for Roman Hinglish & full sentences
 * 3) Google ML Kit On-Device Translation (~20ms offline once Urdu/English pack downloaded)
 * 4) Editable instant Urdu quick-callout chips for mid-match sending
 */
object GameTranslatorEngine {
    private const val PREFS = "rainbow_kb_translator_v1"
    private const val K_PAIR = "translate_pair"
    private const val K_CALLOUTS = "urdu_callouts"

    val defaultUrduCallouts: List<String> = listOf(
        "ریوائیو دو",
        "رک جاؤ",
        "دشمن آگے ہے",
        "شکریہ بھائی",
        "کور دو",
        "جلدی آؤ"
    )

    // Instant offline Roman Hinglish & gaming phrasebook (always works mid-match, even with zero network!)
    val offlineHinglishToUrdu: Map<String, String> = mapOf(
        "bhai revive do" to "بھائی ریوائیو دو",
        "revive do" to "ریوائیو دو",
        "revive me" to "مجھے ریوائیو دو",
        "aage enemy hai" to "آگے دشمن ہے",
        "enemy ahead" to "دشمن آگے ہے",
        "enemy left" to "دشمن بائیں طرف ہے",
        "enemy right" to "دشمن دائیں طرف ہے",
        "enemy behind" to "دشمن پیچھے ہے",
        "peeche enemy hai" to "پیچھے دشمن ہے",
        "cover left" to "بائیں طرف سے کور دو",
        "cover right" to "دائیں طرف سے کور دو",
        "cover me" to "مجھے کور دو",
        "cover do" to "کور دو",
        "wait for me" to "میرا انتظار کرو",
        "wait" to "رک جاؤ",
        "ruko" to "رکو",
        "ruk jao" to "رک جاؤ",
        "jaldi aao" to "جلدی آؤ",
        "come fast" to "جلدی آؤ",
        "come here" to "یہاں آؤ",
        "idhar aao" to "ادھر آؤ",
        "shukriya bhai" to "شکریہ بھائی",
        "thank you" to "شکریہ",
        "thanks" to "شکریہ",
        "thanks bro" to "شکریہ بھائی",
        "sorry" to "معاف کرنا",
        "sorry bro" to "معاف کرنا بھائی",
        "good game" to "اچھا کھیلا",
        "nice play" to "بہت اچھا کھیلا",
        "help me" to "میری مدد کرو",
        "madad karo" to "مدد کرو",
        "heal me" to "مجھے ہیل دو",
        "need ammo" to "گولیاں چاہئیں",
        "no ammo" to "گولیاں ختم ہو گئیں",
        "bande hain" to "بندے ہیں",
        "rush karo" to "رش کرو",
        "hold karo" to "ہولڈ کرو",
        "safe zone" to "سیف زون",
        "zone me aao" to "زون میں آؤ",
        "bhai" to "بھائی",
        "dost" to "دوست",
        "haan" to "ہاں",
        "nahi" to "نہیں",
        "thik hai" to "ٹھیک ہے",
        "theek hai" to "ٹھیک ہے",
        "kahan ho" to "کہاں ہو؟",
        "kya hal hai" to "کیا حال ہے؟",
        "kaise ho" to "کیسے ہو؟",
        "assalam o alaikum" to "السلام علیکم",
        "salam" to "سلام",
        "allah hafiz" to "اللہ حافظ",
        "ok" to "ٹھیک ہے",
        "yes" to "ہاں",
        "no" to "نہیں",
        "go" to "چلو",
        "chalo" to "چلو",
        "run" to "بھاگو",
        "bhago" to "بھاگو",
        "enemy" to "دشمن",
        "revive" to "ریوائیو",
        "hello" to "ہیلو",
        "hi" to "سلام"
    )

    private val offlineWordMap: Map<String, String> = mapOf(
        "bhai" to "بھائی", "bro" to "بھائی", "please" to "برائے مہربانی", "plz" to "برائے مہربانی",
        "me" to "مجھے", "my" to "میرا", "i" to "میں", "you" to "آپ", "we" to "ہم",
        "need" to "چاہیے", "help" to "مدد", "fast" to "جلدی", "jaldi" to "جلدی", "now" to "ابھی",
        "here" to "یہاں", "there" to "وہاں", "left" to "بائیں", "right" to "دائیں",
        "front" to "آگے", "aage" to "آگے", "back" to "پیچھے", "peeche" to "پیچھے",
        "come" to "آؤ", "aao" to "آؤ", "stay" to "رکو", "stop" to "رک جاؤ", "go" to "جاؤ",
        "wait" to "انتظار کرو", "cover" to "کور", "enemy" to "دشمن", "enemies" to "دشمن",
        "revive" to "ریوائیو", "heal" to "ہیل", "ammo" to "گولیاں", "gun" to "بندوق",
        "good" to "اچھا", "nice" to "بہت اچھا", "win" to "جیت", "sorry" to "معاف کرنا",
        "do" to "دو", "hai" to "ہے", "hain" to "ہیں", "karo" to "کرو", "mat" to "مت",
        "nahi" to "نہیں", "haan" to "ہاں", "for" to "کے لیے", "to" to "کو", "in" to "میں",
        "is" to "ہے", "are" to "ہیں", "and" to "اور", "aur" to "اور", "with" to "کے ساتھ",
        "ready" to "تیار", "push" to "رش", "rush" to "رش", "attack" to "حملہ", "defend" to "دفاع",
        "watch" to "دیکھو", "look" to "دیکھو", "dekho" to "دیکھو", "kill" to "مارو", "maro" to "مارو",
        "thanks" to "شکریہ", "shukriya" to "شکریہ", "loot" to "لوٹ", "zone" to "زون",
        "car" to "گاڑی", "gaadi" to "گاڑی", "smoke" to "سموک", "nade" to "گرینیڈ"
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val memCache = ConcurrentHashMap<String, String>()
    private val translators = ConcurrentHashMap<String, Translator>()

    fun loadPair(ctx: Context): TranslatePair {
        val name = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_PAIR, TranslatePair.EN_UR.name)
        return TranslatePair.values().firstOrNull { it.name == name } ?: TranslatePair.EN_UR
    }

    fun savePair(ctx: Context, pair: TranslatePair) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_PAIR, pair.name).apply()
    }

    fun loadCallouts(ctx: Context): List<String> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_CALLOUTS, null)
            ?: return defaultUrduCallouts
        return raw.split("||").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { defaultUrduCallouts }
    }

    fun saveCallouts(ctx: Context, items: List<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(K_CALLOUTS, items.filter { it.isNotBlank() }.joinToString("||"))
            .apply()
    }

    /** Pure-Kotlin fast lookup (used synchronously & covered directly by JVM unit tests!). */
    fun offlineInstant(text: String, pair: TranslatePair): String? {
        val norm = text.trim().lowercase().replace(Regex("""\s+"""), " ")
        if (norm.isEmpty()) return ""
        if (pair == TranslatePair.EN_UR || pair == TranslatePair.HI_UR) {
            offlineHinglishToUrdu[norm]?.let { return it }
            // Check exact cached result
            memCache["${pair.name}:$norm"]?.let { return it }
        } else {
            memCache["${pair.name}:$norm"]?.let { return it }
        }
        return null
    }

    /** Word-by-word offline Hinglish/English -> Urdu fallback when network + ML Kit model are both unavailable. */
    fun offlineWordFallback(text: String, pair: TranslatePair): String {
        if (pair != TranslatePair.EN_UR && pair != TranslatePair.HI_UR) return text
        val tokens = text.trim().split(Regex("""\s+"""))
        var matched = 0
        val mapped = tokens.map { tok ->
            val key = tok.lowercase().trim(',', '.', '!', '?', ';', ':')
            val hit = offlineWordMap[key]
            if (hit != null) { matched++; hit } else tok
        }
        return if (matched > 0) mapped.joinToString(" ") else text
    }

    /** Pure-Kotlin parser for free Google translate_a JSON (zero Android stub dependency for JVM tests!). */
    fun parseTranslateJson(json: String): String? = runCatching {
        val trimmed = json.trim()
        if (!trimmed.startsWith("[[[")) return@runCatching null
        val sb = StringBuilder()
        var i = 1
        while (i < trimmed.length) {
            val segStart = trimmed.indexOf("[\"", i)
            if (segStart < 0) break
            // Stop once outer first array closes before metadata
            val outerClose = trimmed.indexOf("]]", i)
            if (outerClose in 0 until segStart) break
            var j = segStart + 2
            while (j < trimmed.length) {
                val ch = trimmed[j]
                if (ch == '\\' && j + 1 < trimmed.length) {
                    val nxt = trimmed[j + 1]
                    when (nxt) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> sb.append('\r')
                        '"', '\\', '/' -> sb.append(nxt)
                        'u' -> if (j + 5 < trimmed.length) {
                            val hex = trimmed.substring(j + 2, j + 6)
                            hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            j += 4
                        }
                        else -> sb.append(nxt)
                    }
                    j += 2
                } else if (ch == '"') {
                    break
                } else {
                    sb.append(ch)
                    j++
                }
            }
            val nextClose = trimmed.indexOf(']', j)
            if (nextClose < 0) break
            if (nextClose + 1 < trimmed.length && trimmed[nextClose + 1] == ']') break
            i = nextClose + 1
        }
        sb.toString().trim().takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** Asynchronous hybrid translation (never blocks main thread or freezes game typing!). */
    fun translateAsync(
        text: String,
        pair: TranslatePair,
        onResult: (translated: String, sourceTag: String) -> Unit
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            onResult("", "ready")
            return
        }
        offlineInstant(clean, pair)?.let {
            onResult(it, "instant")
            return
        }
        val cacheKey = "${pair.name}:${clean.lowercase()}"
        executor.execute {
            // 1) Try free HTTPS endpoint (strict 2.5s timeout) first — best accuracy on Roman Hinglish!
            val online = fetchFreeHttps(clean, pair)
            if (!online.isNullOrEmpty()) {
                memCache[cacheKey] = online
                mainHandler.post { onResult(online, "online") }
                return@execute
            }
            // 2) Seamless fallback to Google ML Kit On-Device Translation (~20ms offline once model downloaded!)
            translateWithMlKit(clean, pair) { mlOut ->
                if (!mlOut.isNullOrEmpty()) {
                    memCache[cacheKey] = mlOut
                    mainHandler.post { onResult(mlOut, "offline-ml") }
                } else {
                    val fallback = offlineWordFallback(clean, pair)
                    val tag = if (fallback != clean) "offline-dict" else "offline-need-pack"
                    mainHandler.post { onResult(fallback, tag) }
                }
            }
        }
    }

    private fun fetchFreeHttps(text: String, pair: TranslatePair): String? = runCatching {
        val q = URLEncoder.encode(text, "UTF-8")
        // sl=auto catches both proper English AND Roman Hinglish automatically!
        val sl = if (pair == TranslatePair.EN_UR) "auto" else pair.srcCode
        val url = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=${pair.dstCode}&dt=t&q=$q")
        val conn = (url.openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 2500
            readTimeout = 2500
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                parseTranslateJson(body)
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun getTranslator(pair: TranslatePair): Translator =
        translators.getOrPut(pair.name) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(pair.mlSrc)
                    .setTargetLanguage(pair.mlDst)
                    .build()
            )
        }

    private fun translateWithMlKit(text: String, pair: TranslatePair, cb: (String?) -> Unit) {
        runCatching {
            val tr = getTranslator(pair)
            tr.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener {
                    tr.translate(text)
                        .addOnSuccessListener { out -> cb(out) }
                        .addOnFailureListener { cb(null) }
                }
                .addOnFailureListener { cb(null) }
        }.onFailure { cb(null) }
    }

    /** Pre-download the offline ML Kit language pack (called from Companion App or keyboard prompt). */
    fun downloadModelPack(
        pair: TranslatePair = TranslatePair.EN_UR,
        onStatus: (String) -> Unit
    ) {
        onStatus("Downloading ${pair.label} offline pack (~30 MB)…")
        runCatching {
            val tr = getTranslator(pair)
            tr.downloadModelIfNeeded(DownloadConditions.Builder().build())
                .addOnSuccessListener { onStatus("✓ ${pair.label} offline pack ready!") }
                .addOnFailureListener { e -> onStatus("Download failed: ${e.message ?: "check internet"}") }
        }.onFailure { e ->
            onStatus("Error: ${e.message ?: "unavailable"}")
        }
    }
}
