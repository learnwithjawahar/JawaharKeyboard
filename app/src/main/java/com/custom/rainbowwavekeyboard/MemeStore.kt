package com.custom.rainbowwavekeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class MemeCard(
    val id: String,
    val title: String,
    val emoji: String = "😂",
    val colorA: Int = 0xFFFF1E78.toInt(),
    val colorB: Int = 0xFF7C4DFF.toInt(),
    val imageUrl: String? = null,
    val isCustom: Boolean = false
)

data class MemePage(val items: List<MemeCard>, val hasMore: Boolean)

/**
 * Built-in Indian/Hinglish/English reaction Meme & GIF-card library + live Imgflip public meme search
 * (zero API key required!). Caches downloaded templates as WebP & serves FileProvider URIs for commitContent.
 */
object MemeStore {

    private const val MAX_IMAGE_BYTES = 8L * 1024L * 1024L

    private val localCards: List<MemeCard> = listOf(
        MemeCard("m1", "Arey kehna kya chahte ho!", "😂", 0xFFFF5E00.toInt(), 0xFFFF1E78.toInt()),
        MemeCard("m2", "System hang ho gaya!", "🔥", 0xFFFF1700.toInt(), 0xFFFF9100.toInt()),
        MemeCard("m3", "Paise hi paise honge!", "💰", 0xFFFFD600.toInt(), 0xFFFF6D00.toInt()),
        MemeCard("m4", "Khatam! Tata! Bye bye!", "👋", 0xFF7C4DFF.toInt(), 0xFFFF4081.toInt()),
        MemeCard("m5", "Abhi maza aayega na bhidu!", "🤩", 0xFF00E5FF.toInt(), 0xFF2979FF.toInt()),
        MemeCard("m6", "Jalwa hai hamara!", "😎", 0xFF00E676.toInt(), 0xFF00B8D4.toInt()),
        MemeCard("m7", "Control Uday, control!", "😅", 0xFFFF9100.toInt(), 0xFFD500F9.toInt()),
        MemeCard("m8", "Moye Moye ho gaya!", "😭", 0xFF3949AB.toInt(), 0xFFE040FB.toInt()),
        MemeCard("m9", "Mast plan hai bhai!", "👌", 0xFF00E676.toInt(), 0xFF00E5FF.toInt()),
        MemeCard("m10", "Yeh kya ho gaya!", "😱", 0xFFFF006E.toInt(), 0xFF7C4DFF.toInt()),
        MemeCard("m11", "Thik hai bhai, samajh gaya!", "👍", 0xFF2979FF.toInt(), 0xFF00E676.toInt()),
        MemeCard("m12", "Good Morning ji!", "🌅", 0xFFFFAB00.toInt(), 0xFFFF4081.toInt()),
        MemeCard("m13", "Good Night sweet dreams!", "🌙", 0xFF3949AB.toInt(), 0xFF00E5FF.toInt()),
        MemeCard("m14", "Happy Birthday yaar!", "🎂", 0xFFFF1E78.toInt(), 0xFFFFD600.toInt()),
        MemeCard("m15", "Party kab de raha hai?", "🎉", 0xFFAA00FF.toInt(), 0xFFFF6D00.toInt()),
        MemeCard("m16", "Sorry bhai maaf kar de!", "🙏", 0xFF00B8D4.toInt(), 0xFF7C4DFF.toInt()),
        MemeCard("m17", "Miss you yaar!", "🥺", 0xFFFF4081.toInt(), 0xFF8E24AA.toInt()),
        MemeCard("m18", "No tension, sab mast!", "💯", 0xFF00C853.toInt(), 0xFF00E5FF.toInt()),
        MemeCard("m19", "Chai pee lo friends!", "☕", 0xFFFF6D00.toInt(), 0xFF8D6E63.toInt()),
        MemeCard("m20", "Ek number kaam!", "🏆", 0xFFFFD700.toInt(), 0xFFFF3D00.toInt()),
        MemeCard("m21", "Wait a minute!", "🤔", 0xFF5E35B1.toInt(), 0xFF00E5FF.toInt()),
        MemeCard("m22", "Love you bro!", "❤️", 0xFFFF1744.toInt(), 0xFFFF80AB.toInt()),
        MemeCard("m23", "Haha OP level!", "🤣", 0xFFFFEA00.toInt(), 0xFFFF1744.toInt()),
        MemeCard("m24", "Send location fast!", "📍", 0xFF00E5FF.toInt(), 0xFF00E676.toInt())
    )

    @Volatile private var remoteTemplates: List<MemeCard> = emptyList()
    @Volatile private var remoteFetching = false
    val isLoadingRemote: Boolean get() = remoteFetching

    fun mimeTypeFor(card: MemeCard): String = if (card.imageUrl != null) "image/webp" else "image/png"

    fun getLocalCards(query: String): List<MemeCard> = getCardsPaged(query, 48).items

    fun getCardsPaged(query: String, limit: Int): MemePage {
        val q = query.trim().lowercase()
        val list = mutableListOf<MemeCard>()
        if (q.isNotEmpty()) {
            list.add(MemeCard("custom_${q.hashCode()}", query.trim(), "🔥", 0xFFFF1E78.toInt(), 0xFF00E5FF.toInt(), isCustom = true))
        }
        val filteredLocal = if (q.isEmpty()) localCards else localCards.filter { it.title.lowercase().contains(q) }
        val filteredRemote = if (q.isEmpty()) remoteTemplates else remoteTemplates.filter { it.title.lowercase().contains(q) }
        list.addAll(filteredLocal)
        list.addAll(filteredRemote)
        val cap = limit.coerceAtLeast(1)
        return MemePage(list.take(cap), list.size > cap)
    }

    /** Fetches top 100 real iconic meme templates from Imgflip (free, zero API key). */
    fun ensureRemoteLoaded(onLoaded: () -> Unit) {
        if (remoteTemplates.isNotEmpty() || remoteFetching) return
        remoteFetching = true
        Thread {
            try {
                val conn = (URL("https://api.imgflip.com/get_memes").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val arr = JSONObject(body).getJSONObject("data").getJSONArray("memes")
                val parsed = mutableListOf<MemeCard>()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    val id = m.optString("id")
                    val name = m.optString("name")
                    val url = m.optString("url")
                    if (id.isNotEmpty() && name.isNotEmpty() && url.startsWith("https://")) {
                        parsed.add(MemeCard("img_$id", name, "🖼️", 0xFF2979FF.toInt(), 0xFFAA00FF.toInt(), imageUrl = url))
                    }
                }
                remoteTemplates = parsed
                if (parsed.isNotEmpty()) onLoaded()
            } catch (_: Exception) {
                // Offline or blocked — built-in reaction meme cards remain available seamlessly.
            } finally {
                remoteFetching = false
            }
        }.start()
    }

    /** Renders a meme card or downloads a remote Imgflip meme as WebP to cache & returns a FileProvider Uri. */
    fun prepareShareUri(ctx: Context, card: MemeCard): Uri? {
        val dir = File(ctx.cacheDir, "memes").apply { mkdirs() }
        val ext = if (card.imageUrl != null) "webp" else "png"
        val safeName = card.id.replace(Regex("[^a-zA-Z0-9_]"), "_") + ".$ext"
        val outFile = File(dir, safeName)

        if (card.imageUrl != null) {
            if (!card.imageUrl.startsWith("https://")) return null
            return runCatching {
                if (!outFile.exists() || outFile.length() < 100L) {
                    val conn = (URL(card.imageUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                        instanceFollowRedirects = false
                    }
                    if (conn.responseCode !in 200..299 || conn.contentLengthLong > MAX_IMAGE_BYTES) {
                        conn.disconnect()
                        return null
                    }
                    val bmp = BitmapFactory.decodeStream(conn.inputStream)
                    conn.disconnect()
                    if (bmp != null) {
                        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                        }
                        FileOutputStream(outFile).use { bmp.compress(fmt, 82, it) }
                        bmp.recycle()
                    }
                }
                if (outFile.exists()) {
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                } else null
            }.getOrNull()
        }

        // Render high-res glossy reaction meme card PNG offline!
        return runCatching {
            val bmp = renderMemeCardBitmap(card)
            FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            bmp.recycle()
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
        }.getOrNull()
    }

    fun renderMemeCardBitmap(card: MemeCard): Bitmap {
        val w = 720
        val h = 420
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), card.colorA, card.colorB, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 42f, 42f, bgPaint)

        // Inner glass overlay
        val glass = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55060814 }
        c.drawRoundRect(RectF(20f, 20f, w - 20f, h - 20f), 32f, 32f, glass)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            color = 0xAAFFFFFF.toInt()
        }
        c.drawRoundRect(RectF(20f, 20f, w - 20f, h - 20f), 32f, 32f, border)

        // Big emoji sticker
        val emPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 96f
            textAlign = Paint.Align.CENTER
        }
        c.drawText(card.emoji, w / 2f, 134f, emPaint)

        // Bold wrapped meme caption
        val txtPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (card.title.length > 26) 44f else 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(8f, 0f, 3f, 0xCC000000.toInt())
        }
        val layout = StaticLayout.Builder.obtain(card.title, 0, card.title.length, txtPaint, w - 100)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3)
            .build()
        c.save()
        c.translate(50f, (h - 90 - layout.height).coerceAtLeast(156).toFloat())
        layout.draw(c)
        c.restore()

        // Subtle watermark footer
        val wm = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 22f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        c.drawText("Jawahar Keyboard • Richa Infotech", w / 2f, h - 38f, wm)
        return bmp
    }
}
