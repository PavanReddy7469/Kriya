package com.pavan.kriya.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persists Phase 4.1 / 4.2 user preferences and bubble state.
 */
object SettingsStore {
    private const val PREFS = "kriya_settings"
    private const val KEY_START_ON_BOOT = "start_on_boot"
    private const val KEY_BUBBLE_OPACITY = "bubble_idle_opacity"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"
    private const val KEY_BUBBLE_HIDDEN_UNTIL = "bubble_hidden_until_ms"
    private const val KEY_VOICE_LANGUAGE = "voice_language"
    private const val KEY_SPEAK_RESPONSES = "speak_responses"
    private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
    private const val KEY_WAKE_WORD_BLUETOOTH = "wake_word_bluetooth"
    private const val KEY_LISTEN_HEADSET_ONLY = "listen_headset_only"
    private const val KEY_WAKE_SENSITIVITY = "wake_sensitivity"
    private const val KEY_AUTO_STOP_SCREEN_OFF = "auto_stop_screen_off_30m"
    private const val KEY_LISTENING_DATE = "listening_date"
    private const val KEY_LISTENING_MS = "listening_ms_today"
    private const val KEY_COMMAND_LANGUAGE = "command_language"
    private const val KEY_SPOKEN_REPLY_LANGUAGE = "spoken_reply_language"
    private const val KEY_READ_MESSAGES_HEADSET_ONLY = "read_messages_headset_only"
    private const val KEY_MSG_APP_PREFIX = "msg_app_enabled_"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isStartOnBoot(context: Context): Boolean =
        prefs(context).getBoolean(KEY_START_ON_BOOT, false)

    fun setStartOnBoot(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_START_ON_BOOT, enabled).apply()
    }

    fun getBubbleIdleOpacity(context: Context): Float =
        prefs(context).getFloat(KEY_BUBBLE_OPACITY, 0.5f).coerceIn(0.2f, 1.0f)

    fun setBubbleIdleOpacity(context: Context, opacity: Float) {
        prefs(context).edit().putFloat(KEY_BUBBLE_OPACITY, opacity.coerceIn(0.2f, 1.0f)).apply()
    }

    fun getBubblePosition(context: Context, defaultX: Int, defaultY: Int): Pair<Int, Int> {
        val p = prefs(context)
        return p.getInt(KEY_BUBBLE_X, defaultX) to p.getInt(KEY_BUBBLE_Y, defaultY)
    }

    fun saveBubblePosition(context: Context, x: Int, y: Int) {
        prefs(context).edit()
            .putInt(KEY_BUBBLE_X, x)
            .putInt(KEY_BUBBLE_Y, y)
            .apply()
    }

    fun getBubbleHiddenUntilMs(context: Context): Long =
        prefs(context).getLong(KEY_BUBBLE_HIDDEN_UNTIL, 0L)

    fun setBubbleHiddenUntilMs(context: Context, untilMs: Long) {
        prefs(context).edit().putLong(KEY_BUBBLE_HIDDEN_UNTIL, untilMs).apply()
    }

    fun getVoiceLanguage(context: Context): String =
        prefs(context).getString(KEY_VOICE_LANGUAGE, "en-IN") ?: "en-IN"

    fun setVoiceLanguage(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_VOICE_LANGUAGE, lang).apply()
    }

    fun isSpeakResponses(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEAK_RESPONSES, true)

    fun setSpeakResponses(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEAK_RESPONSES, enabled).apply()
    }

    fun isWakeWordEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WAKE_WORD_ENABLED, false)

    fun setWakeWordEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WAKE_WORD_ENABLED, enabled).apply()
    }

    fun isWakeWordOverBluetooth(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WAKE_WORD_BLUETOOTH, false)

    fun setWakeWordOverBluetooth(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WAKE_WORD_BLUETOOTH, enabled).apply()
    }

    fun isListenHeadsetOnly(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LISTEN_HEADSET_ONLY, true)

    fun setListenHeadsetOnly(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LISTEN_HEADSET_ONLY, enabled).apply()
    }

    fun getWakeSensitivity(context: Context): String =
        prefs(context).getString(KEY_WAKE_SENSITIVITY, "medium") ?: "medium"

    fun setWakeSensitivity(context: Context, sensitivity: String) {
        prefs(context).edit().putString(KEY_WAKE_SENSITIVITY, sensitivity).apply()
    }

    fun isAutoStopScreenOff30Min(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_STOP_SCREEN_OFF, true)

    fun setAutoStopScreenOff30Min(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_STOP_SCREEN_OFF, enabled).apply()
    }

    fun getListeningTimeTodayMs(context: Context): Long {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val p = prefs(context)
        return if (p.getString(KEY_LISTENING_DATE, "") == today) {
            p.getLong(KEY_LISTENING_MS, 0L)
        } else {
            0L
        }
    }

    fun addListeningTimeMs(context: Context, deltaMs: Long) {
        if (deltaMs <= 0L) return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val current = getListeningTimeTodayMs(context)
        prefs(context).edit()
            .putString(KEY_LISTENING_DATE, today)
            .putLong(KEY_LISTENING_MS, current + deltaMs)
            .apply()
    }

    fun getCommandLanguage(context: Context): String =
        prefs(context).getString(KEY_COMMAND_LANGUAGE, "auto") ?: "auto"

    fun setCommandLanguage(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_COMMAND_LANGUAGE, lang).apply()
    }

    fun getSpokenReplyLanguage(context: Context): String =
        prefs(context).getString(KEY_SPOKEN_REPLY_LANGUAGE, "auto") ?: "auto"

    fun setSpokenReplyLanguage(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_SPOKEN_REPLY_LANGUAGE, lang).apply()
    }

    fun isReadMessagesHeadsetOnly(context: Context): Boolean =
        prefs(context).getBoolean(KEY_READ_MESSAGES_HEADSET_ONLY, true)

    fun setReadMessagesHeadsetOnly(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_READ_MESSAGES_HEADSET_ONLY, enabled).apply()
    }

    fun isMessageAppEnabled(context: Context, appLabel: String): Boolean =
        prefs(context).getBoolean("$KEY_MSG_APP_PREFIX${appLabel.lowercase()}", true)

    fun setMessageAppEnabled(context: Context, appLabel: String, enabled: Boolean) {
        prefs(context).edit().putBoolean("$KEY_MSG_APP_PREFIX${appLabel.lowercase()}", enabled).apply()
    }
}
