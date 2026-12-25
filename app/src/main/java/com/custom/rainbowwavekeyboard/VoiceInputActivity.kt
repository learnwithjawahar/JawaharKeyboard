package com.custom.rainbowwavekeyboard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import java.util.Locale

/** Launches system speech recognition without requiring RECORD_AUDIO permission in the keyboard app. */
class VoiceInputActivity : Activity() {

    companion object {
        private const val REQ_SPEECH = 4091
        @Volatile
        var pendingVoiceText: String? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val localeTag = intent.getStringExtra("locale") ?: "en-US"
        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag.ifBlank { Locale.getDefault().toLanguageTag() })
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now…")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(speechIntent, REQ_SPEECH)
        } catch (_: Exception) {
            Toast.makeText(this, "Voice typing service not available", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SPEECH && resultCode == RESULT_OK) {
            val best = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!best.isNullOrBlank()) {
                pendingVoiceText = best.trim() + " "
            }
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
