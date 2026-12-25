package com.custom.rainbowwavekeyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

enum class ClipKind { TEXT, IMAGE }

data class ClipEntry(
    val id: String,
    val text: String,
    val kind: ClipKind = ClipKind.TEXT,
    val imagePath: String? = null,
    val pinned: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Persistent 48-hour (2-day) clipboard history supporting BOTH copied text AND copied images.
 * Pinned clips stay until manually unpinned/deleted; unpinned clips stay cleanly for 48 hours
 * even when the keyboard is closed or the phone restarts.
 */
class ClipboardStore(private val ctx: Context) {

    companion object {
        private const val PREFS = "rainbow_kb_clip_v2"
        private const val KEY_ITEMS = "items"
        private const val KEY_EMAILS = "saved_emails"
        private const val MAX_ITEMS = 35
        const val RETENTION_MS = 48L * 60L * 60L * 1000L // 2 full days!
        private val emailRegex = Regex("""[a-zA-Z0-9._%+\-]{2,}@[a-zA-Z0-9.\-]+\.[a-zA-Z]{2,}""")
    }

    private val manager = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val items = mutableListOf<ClipEntry>()
    private val savedEmails = LinkedHashSet<String>()
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var lastSeenClipStamp = ""
    // Small in-memory LRU cache avoids re-decoding clip thumbnails on every panel open.
    private val thumbCache = LruCache<String, Bitmap>(8)

    init {
        load()
        pruneExpired()
    }

    fun startListening(onChanged: (() -> Unit)? = null) {
        if (listener != null) return
        val l = ClipboardManager.OnPrimaryClipChangedListener {
            capturePrimaryClip()
            onChanged?.invoke()
        }
        listener = l
        runCatching { manager?.addPrimaryClipChangedListener(l) }
        capturePrimaryClip()
    }

    fun stopListening() {
        val l = listener ?: return
        runCatching { manager?.removePrimaryClipChangedListener(l) }
        listener = null
    }

    fun capturePrimaryClip(): Boolean {
        var added = false
        runCatching {
            val clip = manager?.primaryClip ?: return false
            if (clip.itemCount <= 0) return false
            val desc = clip.description
            // Never capture password-manager or sensitive clips (Android 13+ EXTRA_IS_SENSITIVE).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                desc?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true) {
                return false
            }
            val item = clip.getItemAt(0)
            val stamp = "${desc?.timestamp ?: 0L}_${item.uri}_${item.text?.take(40)}"
            if (stamp == lastSeenClipStamp && items.isNotEmpty()) return false
            lastSeenClipStamp = stamp

            // 1) Check copied image URI first
            val uri = item.uri
            val isImageMime = desc != null && (0 until desc.mimeTypeCount).any {
                ClipDescription.compareMimeTypes(desc.getMimeType(it), "image/*")
            }
            if (uri != null && isImageMime) {
                val savedPath = cacheImageFromUri(uri)
                if (savedPath != null) {
                    val label = "Copied Image"
                    val id = "img_${stamp.hashCode()}"
                    items.removeAll { it.id == id || it.imagePath == savedPath }
                    items.add(0, ClipEntry(id = id, text = label, kind = ClipKind.IMAGE, imagePath = savedPath))
                    sortTrimAndSave()
                    added = true
                }
            }

            // 2) Text clip (also auto-extracts any email address for smart email suggestions!)
            val txt = item.coerceToText(ctx)?.toString()?.trim()
            if (!txt.isNullOrEmpty() && txt.length <= 4000 && !(isImageMime && txt.startsWith("content://"))) {
                emailRegex.findAll(txt).forEach { m -> recordEmail(m.value) }
                addOrBump(txt)
                added = true
            }
        }
        return added
    }

    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }

    private fun cacheImageFromUri(uri: Uri): String? = runCatching {
        val dir = File(ctx.filesDir, "clips").apply { mkdirs() }
        val file = File(dir, "clip_${System.currentTimeMillis()}.webp")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val bmp = BitmapFactory.decodeStream(input) ?: return null
            // Keep cached clip lightweight (max 1080px wide, WebP lossy q82).
            val maxW = 1080
            val outBmp = if (bmp.width > maxW) {
                val h = (bmp.height * (maxW.toFloat() / bmp.width)).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, maxW, h, true).also { if (it != bmp) bmp.recycle() }
            } else bmp
            FileOutputStream(file).use { outBmp.compress(webpFormat(), 82, it) }
            outBmp.recycle()
        } ?: return null
        if (file.exists() && file.length() > 100L) file.absolutePath else null
    }.getOrNull()

    fun loadThumbnail(entry: ClipEntry, reqPx: Int): Bitmap? {
        val path = entry.imagePath ?: return null
        thumbCache.get(path)?.let { if (!it.isRecycled) return it }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= reqPx && bounds.outHeight / (sample * 2) >= reqPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)?.also { thumbCache.put(path, it) }
        }.getOrNull()
    }

    fun getShareUri(entry: ClipEntry): Uri? {
        val path = entry.imagePath ?: return null
        val src = File(path)
        if (!src.exists()) return null
        return runCatching {
            val cacheDir = File(ctx.cacheDir, "memes").apply { mkdirs() }
            val shareCopy = File(cacheDir, src.name)
            if (!shareCopy.exists() || shareCopy.length() != src.length()) {
                src.copyTo(shareCopy, overwrite = true)
            }
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", shareCopy)
        }.getOrNull()
    }

    fun recordEmail(raw: String) {
        val em = raw.trim().lowercase()
        if (!emailRegex.matches(em)) return
        savedEmails.remove(em)
        val newList = mutableListOf(em)
        newList.addAll(savedEmails.take(7))
        savedEmails.clear()
        savedEmails.addAll(newList)
        save()
    }

    fun getSavedEmails(): List<String> = savedEmails.toList()

    fun addOrBump(text: String) {
        val id = "txt_${text.hashCode()}"
        val existing = items.firstOrNull { it.kind == ClipKind.TEXT && it.text == text }
        val pinned = existing?.pinned ?: false
        items.removeAll { it.kind == ClipKind.TEXT && it.text == text }
        items.add(0, ClipEntry(id = id, text = text, kind = ClipKind.TEXT, pinned = pinned))
        sortTrimAndSave()
    }

    fun copyToSystem(text: String) {
        runCatching {
            manager?.setPrimaryClip(ClipData.newPlainText("Jawahar Keyboard", text))
        }
    }

    fun latest(): ClipEntry? {
        pruneExpired()
        return items.firstOrNull()
    }

    fun getAll(): List<ClipEntry> {
        pruneExpired()
        return items.toList()
    }

    fun togglePin(id: String) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val old = items[idx]
            items[idx] = old.copy(pinned = !old.pinned)
            sortTrimAndSave()
        }
    }

    fun delete(id: String) {
        val removed = items.filter { it.id == id }
        removed.forEach { e -> e.imagePath?.let { thumbCache.remove(it); runCatching { File(it).delete() } } }
        items.removeAll { it.id == id }
        save()
    }

    fun clearUnpinned() {
        val removed = items.filter { !it.pinned }
        removed.forEach { e -> e.imagePath?.let { thumbCache.remove(it); runCatching { File(it).delete() } } }
        items.removeAll { !it.pinned }
        save()
    }

    private fun pruneExpired() {
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        val expired = items.filter { !it.pinned && it.timestampMs in 1 until cutoff }
        if (expired.isNotEmpty()) {
            expired.forEach { e -> e.imagePath?.let { thumbCache.remove(it); runCatching { File(it).delete() } } }
            items.removeAll(expired.toSet())
            save()
        }
    }

    private fun sortTrimAndSave() {
        val pinned = items.filter { it.pinned }.sortedByDescending { it.timestampMs }
        val normal = items.filter { !it.pinned }.sortedByDescending { it.timestampMs }
        val keepNormal = normal.take((MAX_ITEMS - pinned.size).coerceAtLeast(8))
        val dropped = normal.drop(keepNormal.size)
        dropped.forEach { e -> e.imagePath?.let { runCatching { File(it).delete() } } }
        items.clear()
        items.addAll(pinned)
        items.addAll(keepNormal)
        save()
    }

    private fun load() {
        items.clear()
        savedEmails.clear()
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString(KEY_EMAILS, null)?.let { raw ->
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val em = arr.optString(i)
                    if (em.isNotEmpty()) savedEmails.add(em)
                }
            }
        }
        val raw = p.getString(KEY_ITEMS, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id", "txt_${i}")
                val text = obj.optString("text")
                val kind = runCatching { ClipKind.valueOf(obj.optString("kind", "TEXT")) }.getOrDefault(ClipKind.TEXT)
                val imgPath = obj.optString("img", "").takeIf { it.isNotEmpty() }
                if (kind == ClipKind.IMAGE && (imgPath == null || !File(imgPath).exists())) continue
                if (text.isNotEmpty()) {
                    items.add(ClipEntry(id, text, kind, imgPath, obj.optBoolean("pinned", false), obj.optLong("ts", System.currentTimeMillis())))
                }
            }
        }
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("text", e.text)
                put("kind", e.kind.name)
                if (e.imagePath != null) put("img", e.imagePath)
                put("pinned", e.pinned)
                put("ts", e.timestampMs)
            })
        }
        val emArr = JSONArray().apply { savedEmails.forEach { put(it) } }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ITEMS, arr.toString())
            .putString(KEY_EMAILS, emArr.toString())
            .apply()
    }
}
