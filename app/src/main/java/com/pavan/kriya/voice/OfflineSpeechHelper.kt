package com.pavan.kriya.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.pavan.kriya.data.SettingsStore

/**
 * Offline on-device speech recognizer (Android 13+ createOnDeviceSpeechRecognizer with EXTRA_PREFER_OFFLINE).
 */
class OfflineSpeechHelper(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null
    private var startMs: Long = 0L

    fun isListening(): Boolean = recognizer != null

    fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            onError("Microphone permission not granted")
            return
        }

        if (!HeadsetAudioHelper.hasAnyHeadsetMic(context)) {
            onError("Plug in earphones for voice")
            return
        }

        stop()

        val cmdLang = SettingsStore.getCommandLanguage(context)
        val initialLang = when {
            cmdLang == "te" || cmdLang == "auto" -> "te-IN"
            else -> SettingsStore.getVoiceLanguage(context)
        }
        startWithLanguage(initialLang, allowFallbackToEn = initialLang == "te-IN", onPartial, onFinal, onError)
    }

    private fun startWithLanguage(
        language: String,
        allowFallbackToEn: Boolean,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val sr = createRecognizer()
        if (sr == null) {
            onError(
                "On-device speech unavailable. Download offline language pack in Settings → System → Languages → On-device speech recognition."
            )
            return
        }

        HeadsetAudioHelper.preferHeadsetMic(context)
        recognizer = sr
        startMs = System.currentTimeMillis()

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "SpeechRecognizer ready (lang=$language)")
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                val latency = System.currentTimeMillis() - startMs
                if (allowFallbackToEn &&
                    (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
                ) {
                    Log.w(TAG, "Offline $language pack missing; falling back to en-IN. Download te-IN in Settings → On-device speech recognition.")
                    cleanup()
                    onPartial("Offline Telugu pack missing (download te-IN in Speech settings); using en-IN…")
                    startWithLanguage("en-IN", allowFallbackToEn = false, onPartial, onFinal, onError)
                    return
                }
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard"
                    SpeechRecognizer.ERROR_AUDIO -> "Audio error (check earphones)"
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        "Offline language pack ($language) not downloaded. Download it in Settings → On-device speech recognition."
                    else -> "Speech error ($error)"
                }
                Log.w(TAG, "Speech error code=$error latency=${latency}ms: $msg")
                cleanup()
                onError(msg)
            }

            override fun onResults(results: Bundle?) {
                val latency = System.currentTimeMillis() - startMs
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                val text = matches.firstOrNull().orEmpty().trim()
                val conf = scores?.firstOrNull() ?: -1f
                Log.i(TAG, "Speech final: text=\"$text\" | confidence=$conf | latency=${latency}ms")
                cleanup()
                if (text.isNotEmpty()) {
                    onFinal(text)
                } else {
                    onError("No speech recognized")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    onPartial(partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        sr.startListening(intent)
    }

    fun stop() {
        cleanup()
    }

    private fun cleanup() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.destroy()
        }
        recognizer = null
        HeadsetAudioHelper.clearPreferredMic(context)
    }

    private fun createRecognizer(): SpeechRecognizer? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                Log.w(TAG, "isOnDeviceRecognitionAvailable=false")
                return null
            }
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) null
            else SpeechRecognizer.createSpeechRecognizer(context)
        }
    }

    companion object {
        private const val TAG = "Kriya"
    }
}
