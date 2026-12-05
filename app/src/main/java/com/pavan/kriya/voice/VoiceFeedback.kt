package com.pavan.kriya.voice

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.pavan.kriya.data.SettingsStore
import java.util.Locale

/**
 * Offline TextToSpeech helper using an en-IN voice plus short listening chimes.
 */
class VoiceFeedback(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var isReady = false
    private var isTeluguAvailable = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val enIn = Locale("en", "IN")
                val teIn = Locale("te", "IN")
                val teStatus = tts?.isLanguageAvailable(teIn) ?: TextToSpeech.LANG_NOT_SUPPORTED
                isTeluguAvailable = teStatus >= TextToSpeech.LANG_AVAILABLE

                val res = tts?.setLanguage(enIn)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.ENGLISH)
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isCurrentlySpeaking = true
                    }

                    override fun onDone(utteranceId: String?) {
                        isCurrentlySpeaking = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isCurrentlySpeaking = false
                    }
                })
                isReady = true
                Log.d(TAG, "VoiceFeedback TTS ready (en-IN, teAvailable=$isTeluguAvailable)")
            } else {
                Log.w(TAG, "VoiceFeedback TTS init failed: status=$status")
            }
        }
    }

    fun speak(text: String, commandLanguage: String = "en") {
        if (!SettingsStore.isSpeakResponses(context)) return
        if (!isReady || text.isBlank()) return

        val replySetting = SettingsStore.getSpokenReplyLanguage(context)
        val useTelugu = when (replySetting) {
            "te" -> isTeluguAvailable
            "en" -> false
            else -> commandLanguage == "te" && isTeluguAvailable
        }
        val targetLocale = if (useTelugu) Locale("te", "IN") else Locale("en", "IN")
        val langRes = tts?.setLanguage(targetLocale)
        if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.ENGLISH)
        }

        Log.d(TAG, "TTS speak ($targetLocale): \"$text\"")
        isCurrentlySpeaking = true
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kriya_${System.currentTimeMillis()}")
    }

    fun playStartChime() {
        playTone(ToneGenerator.TONE_PROP_BEEP, 120)
    }

    fun playEndChime() {
        playTone(ToneGenerator.TONE_PROP_ACK, 120)
    }

    private fun playTone(tone: Int, durationMs: Int) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
            tg.startTone(tone, durationMs)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { tg.release() }
            }, (durationMs + 80).toLong())
        }
    }

    fun stop() {
        isCurrentlySpeaking = false
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        isCurrentlySpeaking = false
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        isReady = false
    }

    companion object {
        private const val TAG = "Kriya"

        @Volatile
        var isCurrentlySpeaking: Boolean = false
            private set
    }
}
