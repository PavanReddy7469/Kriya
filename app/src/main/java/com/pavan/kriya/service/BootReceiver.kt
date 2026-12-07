package com.pavan.kriya.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pavan.kriya.R
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.voice.WakeWordService

/**
 * Auto-starts [BubbleService] on device boot and after app updates when enabled in settings.
 * Never auto-starts [WakeWordService] (Android 14+ microphone FGS rule); instead posts a
 * "Tap to start listening" notification when wake word is enabled.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        if (SettingsStore.isStartOnBoot(context) && Settings.canDrawOverlays(context)) {
            Log.i(TAG, "BootReceiver ($action): starting BubbleService")
            val serviceIntent = Intent(context, BubbleService::class.java)
            ContextCompat.startForegroundService(context, serviceIntent)
        }

        if (SettingsStore.isWakeWordEnabled(context)) {
            postStartListeningNotification(context)
        }

        com.pavan.kriya.data.AutomationRunner.onTrigger(
            context,
            com.pavan.kriya.data.TriggerType.SCREEN_ON,
            "boot"
        )
    }

    private fun postStartListeningNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                WAKE_CHANNEL_ID,
                "Kriya Wake Word",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)
        }

        val startIntent = Intent(context, WakeWordService::class.java)
        val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context,
                5001,
                startIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                context,
                5001,
                startIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notification = NotificationCompat.Builder(context, WAKE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle("Kriya Wake Word")
            .setContentText("Tap to start listening")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        nm.notify(5001, notification)
    }

    companion object {
        private const val TAG = "Kriya"
        private const val WAKE_CHANNEL_ID = "kriya_wake_channel"
    }
}
