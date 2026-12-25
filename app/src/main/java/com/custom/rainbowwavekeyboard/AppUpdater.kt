package com.custom.rainbowwavekeyboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String = "",
    val notes: String = ""
)

/**
 * Sideload-friendly HTTPS in-app updater using FileProvider + Android Package Installer.
 * Android prohibits silent self-install without user confirmation for sideloaded APKs,
 * so this downloads with live progress, verifies optional SHA-256, and opens the 1-tap Update prompt.
 */
object AppUpdater {

    private const val PREFS = "jawahar_updater_prefs"
    private const val K_URL = "update_json_url"
    // Replace with your live GitHub Raw / HTTPS update.json URL (also editable inside Setup & Test tab!).
    const val DEFAULT_UPDATE_URL = "https://raw.githubusercontent.com/learnwithjawahar/JawaharKeyboard/main/update.json"

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun getUpdateUrl(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(K_URL, DEFAULT_UPDATE_URL)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_UPDATE_URL

    fun saveUpdateUrl(ctx: Context, url: String) {
        val cleaned = url.trim().ifEmpty { DEFAULT_UPDATE_URL }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_URL, cleaned).apply()
    }

    /** Pure Kotlin validation rule so JVM unit tests run without Android stubs. */
    fun validateUpdateInfo(
        versionCode: Int,
        versionName: String,
        apkUrl: String,
        sha256: String,
        notes: String,
        currentVersionCode: Int
    ): UpdateInfo? {
        val name = versionName.trim()
        val url = apkUrl.trim()
        val sha = sha256.trim().lowercase()
        if (versionCode <= currentVersionCode) return null
        if (!url.startsWith("https://")) return null
        if (name.isEmpty()) return null
        return UpdateInfo(versionCode, name, url, sha, notes.trim())
    }

    fun parseUpdateJson(rawJson: String, currentVersionCode: Int): UpdateInfo? {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        return validateUpdateInfo(
            versionCode = obj.optInt("versionCode", -1),
            versionName = obj.optString("versionName", ""),
            apkUrl = obj.optString("apkUrl", ""),
            sha256 = obj.optString("sha256", ""),
            notes = obj.optString("notes", ""),
            currentVersionCode = currentVersionCode
        )
    }

    fun checkForUpdate(
        ctx: Context,
        onResult: (update: UpdateInfo?, error: String?) -> Unit
    ) {
        val urlStr = getUpdateUrl(ctx)
        if (!urlStr.startsWith("https://")) {
            onResult(null, "Update URL must start with https://")
            return
        }
        val currentCode = BuildConfig.VERSION_CODE
        Thread {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 7000
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val status = conn.responseCode
                if (status !in 200..299) {
                    conn.disconnect()
                    mainHandler.post { onResult(null, "Server returned HTTP $status") }
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val info = parseUpdateJson(body, currentCode)
                mainHandler.post { onResult(info, null) }
            } catch (e: Exception) {
                mainHandler.post { onResult(null, e.localizedMessage ?: "Network unavailable") }
            }
        }.start()
    }

    fun downloadAndInstall(
        ctx: Context,
        info: UpdateInfo,
        onProgress: (percent: Int) -> Unit,
        onNeedsPermission: () -> Unit,
        onReadyToInstall: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            onNeedsPermission()
            runCatching {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${ctx.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
            }
            return
        }
        if (!info.apkUrl.startsWith("https://")) {
            onError("Refusing non-HTTPS APK URL")
            return
        }

        val appCtx = ctx.applicationContext
        Thread {
            try {
                val dir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
                // Clean old cached APKs so cache stays tiny.
                dir.listFiles()?.forEach { it.delete() }
                val safeVer = info.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(dir, "JawaharKeyboard-v$safeVer.apk")

                val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                }
                val status = conn.responseCode
                if (status !in 200..299) {
                    conn.disconnect()
                    mainHandler.post { onError("Download failed (HTTP $status)") }
                    return@Thread
                }
                val total = conn.contentLengthLong.coerceAtLeast(0L)
                val digest = if (info.sha256.isNotEmpty()) MessageDigest.getInstance("SHA-256") else null
                var readSum = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            digest?.update(buf, 0, n)
                            readSum += n
                            if (total > 0L) {
                                val pct = ((readSum * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    mainHandler.post { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                if (digest != null) {
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actual.equals(info.sha256, ignoreCase = true)) {
                        outFile.delete()
                        mainHandler.post { onError("Security check failed: APK checksum mismatch") }
                        return@Thread
                    }
                }

                val uri = FileProvider.getUriForFile(appCtx, "${appCtx.packageName}.fileprovider", outFile)
                mainHandler.post {
                    onProgress(100)
                    onReadyToInstall()
                    runCatching {
                        val installIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        appCtx.startActivity(installIntent)
                    }.onFailure {
                        onError("Could not launch installer: ${it.localizedMessage ?: "Error"}")
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { onError("Update download failed: ${e.localizedMessage ?: "Error"}") }
            }
        }.start()
    }
}
