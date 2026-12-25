package com.custom.rainbowwavekeyboard

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * On-device persistent personal typing cache (word frequencies + bigrams + trigrams).
 * Learns automatically from every word typed and can also sync/import old chat history (.txt or pasted text).
 * 100% private & local on the user's device.
 */
object PersonalCacheStore {

    private const val FILE_NAME = "personal_chat_cache_v1.json"
    private const val MAX_WORDS = 2500
    private const val MAX_BIGRAMS = 1800
    private const val MAX_TRIGRAMS = 1400

    private val wordFreq = HashMap<String, Int>()
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    private val trigrams = HashMap<String, HashMap<String, Int>>()
    @Volatile private var loaded = false
    @Volatile private var dirty = false
    @Volatile private var lastSaveMs = 0L

    fun init(ctx: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val f = File(ctx.filesDir, FILE_NAME)
            if (f.exists()) {
                runCatching {
                    val root = JSONObject(f.readText(Charsets.UTF_8))
                    root.optJSONObject("w")?.let { obj ->
                        obj.keys().forEach { k -> wordFreq[k] = obj.optInt(k, 1) }
                    }
                    root.optJSONObject("b")?.let { obj ->
                        obj.keys().forEach { k ->
                            val inner = obj.optJSONObject(k) ?: return@forEach
                            val map = HashMap<String, Int>()
                            inner.keys().forEach { nk -> map[nk] = inner.optInt(nk, 1) }
                            bigrams[k] = map
                        }
                    }
                    root.optJSONObject("t")?.let { obj ->
                        obj.keys().forEach { k ->
                            val inner = obj.optJSONObject(k) ?: return@forEach
                            val map = HashMap<String, Int>()
                            inner.keys().forEach { nk -> map[nk] = inner.optInt(nk, 1) }
                            trigrams[k] = map
                        }
                    }
                }
            }
            loaded = true
        }
    }

    private fun normalize(raw: String): String {
        val w = raw.trim().trim { it == '.' || it == ',' || it == '!' || it == '?' || it == '"' || it == ':' || it == ';' }
        if (w.length < 1 || w.length > 26) return ""
        return if (w.any { it in '\u0900'..'\u097F' }) w else w.lowercase()
    }

    /** Records one word plus its preceding 1–2 words to build continuous personal sentence predictions. */
    fun record(ctx: Context, wordRaw: String, prev1Raw: String? = null, prev2Raw: String? = null, autoSave: Boolean = true) {
        init(ctx)
        val w = normalize(wordRaw)
        if (w.isEmpty() || w.all { it.isDigit() }) return
        synchronized(this) {
            wordFreq[w] = (wordFreq[w] ?: 0) + 1
            val p1 = prev1Raw?.let { normalize(it) }?.takeIf { it.isNotEmpty() }
            val p2 = prev2Raw?.let { normalize(it) }?.takeIf { it.isNotEmpty() }
            if (p1 != null && p1 != w) {
                val map = bigrams.getOrPut(p1) { HashMap() }
                map[w] = (map[w] ?: 0) + 1
                if (p2 != null) {
                    val tk = "$p2 $p1"
                    val tmap = trigrams.getOrPut(tk) { HashMap() }
                    tmap[w] = (tmap[w] ?: 0) + 1
                }
            }
            dirty = true
        }
        val now = System.currentTimeMillis()
        if (autoSave && now - lastSaveMs > 4000L) saveAsync(ctx)
    }

    /**
     * Synchronizes a block of old chats (plain text or exported WhatsApp .txt format) into the cache.
     * Strips timestamps / sender prefixes cleanly so only real spoken sentences are learned!
     */
    fun syncChatText(ctx: Context, rawText: String): Pair<Int, Int> {
        init(ctx)
        var wordsAdded = 0
        var linksAdded = 0
        val linePrefixRegex = Regex("""^\[?\d{1,2}[/\-.]\d{1,2}[/\-.]\d{2,4},?\s+\d{1,2}:\d{2}(?::\d{2})?\s*(?:am|pm|AM|PM)?\]?\s*-?\s*[^:]{1,40}:\s*""")
        val lines = rawText.lineSequence()
        synchronized(this) {
            for (lineRaw in lines) {
                val line = lineRaw.replace(linePrefixRegex, "").trim()
                if (line.isEmpty() || line.startsWith("<Media omitted>", true) || line.contains("http://") || line.contains("https://")) continue
                val tokens = line.split(Regex("""[\s,।!?;:"()]+"""))
                    .map { normalize(it) }
                    .filter { it.isNotEmpty() && !it.all { c -> c.isDigit() } && it.any { c -> c.isLetter() || c in '\u0900'..'\u097F' } }
                for (i in tokens.indices) {
                    val w = tokens[i]
                    wordFreq[w] = (wordFreq[w] ?: 0) + 1
                    wordsAdded++
                    if (i >= 1) {
                        val p1 = tokens[i - 1]
                        if (p1 != w) {
                            val bmap = bigrams.getOrPut(p1) { HashMap() }
                            bmap[w] = (bmap[w] ?: 0) + 1
                            linksAdded++
                        }
                        if (i >= 2) {
                            val tk = "${tokens[i - 2]} $p1"
                            val tmap = trigrams.getOrPut(tk) { HashMap() }
                            tmap[w] = (tmap[w] ?: 0) + 1
                            linksAdded++
                        }
                    }
                }
            }
            pruneLocked()
            dirty = true
        }
        saveNow(ctx)
        return wordsAdded to linksAdded
    }

    /** Prefix matches ranked by the user's real personal usage frequency! */
    fun suggestPrefix(prefixRaw: String, maxResults: Int = 3): List<String> {
        val p = prefixRaw.trim()
        if (p.isEmpty()) return emptyList()
        val isDeva = p.any { it in '\u0900'..'\u097F' }
        val key = if (isDeva) p else p.lowercase()
        return synchronized(this) {
            wordFreq.entries
                .asSequence()
                .filter { (w, _) -> w.startsWith(key) }
                .sortedByDescending { it.value }
                .take(maxResults)
                .map { it.key }
                .toList()
        }
    }

    /** Continuous next-word sentence builder ranked by trigram > bigram > top personal words! */
    fun predictNext(prev1Raw: String?, prev2Raw: String? = null, maxResults: Int = 3): List<String> {
        val p1 = prev1Raw?.let { normalize(it) }?.takeIf { it.isNotEmpty() }
        val p2 = prev2Raw?.let { normalize(it) }?.takeIf { it.isNotEmpty() }
        val out = LinkedHashSet<String>()
        synchronized(this) {
            if (p2 != null && p1 != null) {
                trigrams["$p2 $p1"]?.entries?.sortedByDescending { it.value }?.forEach {
                    if (out.size < maxResults) out.add(it.key)
                }
            }
            if (p1 != null && out.size < maxResults) {
                bigrams[p1]?.entries?.sortedByDescending { it.value }?.forEach {
                    if (out.size < maxResults && it.key != p1) out.add(it.key)
                }
            }
        }
        return out.toList()
    }

    fun topWords(isHindi: Boolean, maxResults: Int = 3): List<String> = synchronized(this) {
        wordFreq.entries
            .asSequence()
            .filter { (w, _) ->
                val deva = w.any { it in '\u0900'..'\u097F' }
                deva == isHindi && w.length >= 2
            }
            .sortedByDescending { it.value }
            .take(maxResults)
            .map { it.key }
            .toList()
    }

    fun stats(): Pair<Int, Int> = synchronized(this) {
        val links = bigrams.values.sumOf { it.size } + trigrams.values.sumOf { it.size }
        wordFreq.size to links
    }

    fun allWords(): Set<String> = synchronized(this) { HashSet(wordFreq.keys) }

    fun saveAsync(ctx: Context) {
        val app = ctx.applicationContext
        lastSaveMs = System.currentTimeMillis()
        Thread { saveNow(app) }.start()
    }

    fun saveNow(ctx: Context) {
        val jsonText = synchronized(this) {
            if (!dirty) return
            pruneLocked()
            val root = JSONObject()
            val wObj = JSONObject()
            wordFreq.forEach { (k, v) -> wObj.put(k, v) }
            val bObj = JSONObject()
            bigrams.forEach { (k, map) ->
                val inner = JSONObject()
                map.entries.sortedByDescending { it.value }.take(8).forEach { inner.put(it.key, it.value) }
                bObj.put(k, inner)
            }
            val tObj = JSONObject()
            trigrams.forEach { (k, map) ->
                val inner = JSONObject()
                map.entries.sortedByDescending { it.value }.take(5).forEach { inner.put(it.key, it.value) }
                tObj.put(k, inner)
            }
            root.put("w", wObj)
            root.put("b", bObj)
            root.put("t", tObj)
            dirty = false
            root.toString()
        }
        runCatching { File(ctx.filesDir, FILE_NAME).writeText(jsonText, Charsets.UTF_8) }
    }

    private fun pruneLocked() {
        if (wordFreq.size > MAX_WORDS) {
            val keep = wordFreq.entries.sortedByDescending { it.value }.take(MAX_WORDS).associate { it.key to it.value }
            wordFreq.clear(); wordFreq.putAll(keep)
        }
        if (bigrams.size > MAX_BIGRAMS) {
            val keep = bigrams.entries.sortedByDescending { it.value.values.sum() }.take(MAX_BIGRAMS).associate { it.key to it.value }
            bigrams.clear(); bigrams.putAll(keep)
        }
        if (trigrams.size > MAX_TRIGRAMS) {
            val keep = trigrams.entries.sortedByDescending { it.value.values.sum() }.take(MAX_TRIGRAMS).associate { it.key to it.value }
            trigrams.clear(); trigrams.putAll(keep)
        }
    }

    fun clear(ctx: Context) {
        synchronized(this) {
            wordFreq.clear()
            bigrams.clear()
            trigrams.clear()
            dirty = false
        }
        runCatching { File(ctx.filesDir, FILE_NAME).delete() }
    }
}
