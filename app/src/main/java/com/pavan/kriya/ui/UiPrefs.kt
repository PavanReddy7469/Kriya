package com.pavan.kriya.ui

import android.content.Context

/**
 * UI-only preferences (theme, user display name, reduce animations, UI language, onboarding).
 * Kept in the UI layer so agent/service/database logic remains untouched.
 */
object UiPrefs {
    private const val PREFS = "kriya_ui_prefs"
    private const val KEY_USER_NAME = "ui_user_name"
    private const val KEY_DARK_THEME = "ui_dark_theme"
    private const val KEY_REDUCE_ANIMATIONS = "ui_reduce_animations"
    private const val KEY_UI_LANGUAGE = "ui_language"
    private const val KEY_ONBOARDING_DONE = "ui_onboarding_done"
    private const val KEY_FIRST_SUCCESS = "ui_first_success_done"
    private const val KEY_DEVELOPER_MODE = "ui_developer_mode"
    private const val KEY_LAST_USED_ROUTINE = "ui_last_used_routine"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getUserName(context: Context): String =
        prefs(context).getString(KEY_USER_NAME, "") ?: ""

    fun setUserName(context: Context, name: String) {
        prefs(context).edit().putString(KEY_USER_NAME, name.trim()).apply()
    }

    fun isDarkTheme(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(context: Context, dark: Boolean) {
        prefs(context).edit().putBoolean(KEY_DARK_THEME, dark).apply()
    }

    fun isReduceAnimations(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REDUCE_ANIMATIONS, false)

    fun setReduceAnimations(context: Context, reduce: Boolean) {
        prefs(context).edit().putBoolean(KEY_REDUCE_ANIMATIONS, reduce).apply()
    }

    fun getUiLanguage(context: Context): String =
        prefs(context).getString(KEY_UI_LANGUAGE, "en") ?: "en"

    fun setUiLanguage(context: Context, lang: String) {
        prefs(context).edit().putString(KEY_UI_LANGUAGE, lang).apply()
    }

    fun isOnboardingDone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingDone(context: Context, done: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    fun isFirstSuccessDone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FIRST_SUCCESS, false)

    fun setFirstSuccessDone(context: Context, done: Boolean) {
        prefs(context).edit().putBoolean(KEY_FIRST_SUCCESS, done).apply()
    }

    fun isDeveloperMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DEVELOPER_MODE, false)

    fun setDeveloperMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DEVELOPER_MODE, enabled).apply()
    }

    fun getLastUsedRoutine(context: Context): String =
        prefs(context).getString(KEY_LAST_USED_ROUTINE, "") ?: ""

    fun setLastUsedRoutine(context: Context, name: String) {
        prefs(context).edit().putString(KEY_LAST_USED_ROUTINE, name).apply()
    }
}
