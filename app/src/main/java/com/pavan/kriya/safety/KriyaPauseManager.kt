package com.pavan.kriya.safety

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.pavan.kriya.data.PermissionHelper
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.service.KriyaAccessibilityService

enum class KriyaAccessibilityState {
    ACTIVE,
    PAUSED,
    NEEDS_PERMISSION
}

sealed class PauseResumeOutcome {
    data class Success(val message: String) : PauseResumeOutcome()
    data class NeedsPermission(val message: String) : PauseResumeOutcome()
}

/**
 * Manages "Pause Kriya" mode by cleanly toggling Kriya's AccessibilityService
 * without hiding or disguising the service.
 */
object KriyaPauseManager {

    private const val TAG = "Kriya"
    const val ADB_GRANT_CMD = "adb shell pm grant com.pavan.kriya android.permission.WRITE_SECURE_SETTINGS"

    fun hasWriteSecureSettings(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun getState(context: Context): KriyaAccessibilityState {
        return when {
            PermissionHelper.isAccessibilityServiceEnabled(context) -> KriyaAccessibilityState.ACTIVE
            SettingsStore.isKriyaPaused(context) -> KriyaAccessibilityState.PAUSED
            !hasWriteSecureSettings(context) -> KriyaAccessibilityState.NEEDS_PERMISSION
            else -> KriyaAccessibilityState.PAUSED
        }
    }

    fun isPaused(context: Context): Boolean {
        return SettingsStore.isKriyaPaused(context) ||
            !PermissionHelper.isAccessibilityServiceEnabled(context)
    }

    fun pause(context: Context): PauseResumeOutcome {
        SettingsStore.setKriyaPaused(context, true)
        val expected = ComponentName(context, KriyaAccessibilityService::class.java)
        val flatFull = expected.flattenToString()
        val flatShort = expected.flattenToShortString()

        if (hasWriteSecureSettings(context)) {
            val cr = context.contentResolver
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val remaining = current.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != flatFull && it != flatShort }
            Settings.Secure.putString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                remaining.joinToString(":")
            )
            KriyaAccessibilityService.instance?.disableSelf()
            Log.i(TAG, "Kriya paused via WRITE_SECURE_SETTINGS")
            return PauseResumeOutcome.Success("Kriya paused")
        }

        val svc = KriyaAccessibilityService.instance
        if (svc != null) {
            svc.disableSelf()
            Log.i(TAG, "Kriya paused via disableSelf() fallback")
            return PauseResumeOutcome.Success("Kriya paused")
        }

        Log.i(TAG, "Kriya marked paused (service already off)")
        return PauseResumeOutcome.Success("Kriya paused")
    }

    fun resume(context: Context): PauseResumeOutcome {
        val expected = ComponentName(context, KriyaAccessibilityService::class.java)
        val flatFull = expected.flattenToString()
        val flatShort = expected.flattenToShortString()

        if (hasWriteSecureSettings(context)) {
            val cr = context.contentResolver
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val entries = current.split(':')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()
            if (entries.none { it == flatFull || it == flatShort }) {
                entries.add(flatFull)
            }
            Settings.Secure.putString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                entries.joinToString(":")
            )
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            SettingsStore.setKriyaPaused(context, false)
            Log.i(TAG, "Kriya resumed via WRITE_SECURE_SETTINGS")
            return PauseResumeOutcome.Success("Kriya resumed")
        }

        SettingsStore.setKriyaPaused(context, false)
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        Log.w(TAG, "WRITE_SECURE_SETTINGS missing; opened Accessibility Settings for manual resume")
        return PauseResumeOutcome.NeedsPermission(
            "Enable Kriya in Accessibility settings or grant WRITE_SECURE_SETTINGS via ADB"
        )
    }
}
