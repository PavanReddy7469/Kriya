package com.pavan.kriya.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import com.pavan.kriya.data.SettingsStore
import java.util.Locale

/**
 * Offline TextToSpeech helper using an en-IN voice for short spoken confirmations.
 */
class VoiceFeedback(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var isReady = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val enIn = Locale("en", "IN")
                val res = tts?.setLanguage(enIn)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.ENGLISH)
                }
                isReady = true
                Log.d(TAG, "VoiceFeedback TTS ready (en-IN)")
            } else {
                Log.w(TAG, "VoiceFeedback TTS init failed: status=$status")
            }
        }
    }

    fun speak(text: String) {
        if (!SettingsStore.isSpeakResponses(context)) return
        if (!isReady || text.isBlank()) return
        Log.d(TAG, "TTS speak: \"$text\"")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kriya_${System.currentTimeMillis()}")
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
    }

    companion object {
        private const val TAG = "Kriya"
    }
}
