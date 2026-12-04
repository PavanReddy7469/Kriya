package com.pavan.kriya.data

import android.content.Context

/**
 * Persists Phase 4.1 user preferences and bubble state.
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
}
