package com.pavan.kriya.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.pavan.kriya.data.SettingsStore

/**
 * Auto-starts [BubbleService] on device boot and after app updates when enabled in settings.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        if (!SettingsStore.isStartOnBoot(context)) {
            Log.d(TAG, "BootReceiver ($action): startOnBoot is disabled")
            return
        }

        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "BootReceiver ($action): overlay permission not granted")
            return
        }

        Log.i(TAG, "BootReceiver ($action): starting BubbleService")
        val serviceIntent = Intent(context, BubbleService::class.java)
        ContextCompat.startForegroundService(context, serviceIntent)
    }

    companion object {
        private const val TAG = "Kriya"
    }
}
