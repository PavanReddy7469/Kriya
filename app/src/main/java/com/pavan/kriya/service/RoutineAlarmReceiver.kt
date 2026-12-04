package com.pavan.kriya.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.pavan.kriya.R

/**
 * Posts a confirmation notification ("Run <routine> now?") when a scheduled routine fires.
 */
class RoutineAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ROUTINE_REMINDER) return
        val routineId = intent.getLongExtra(EXTRA_ROUTINE_ID, -1L)
        val routineName = intent.getStringExtra(EXTRA_ROUTINE_NAME).orEmpty().ifBlank { "Routine" }
        Log.i(TAG, "Routine reminder fired: \"$routineName\" (id=$routineId)")

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kriya Routine Reminders",
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(channel)
        }

        val runIntent = Intent(context, BubbleService::class.java).apply {
            action = BubbleService.ACTION_RUN_ROUTINE
            putExtra(BubbleService.EXTRA_ROUTINE_NAME, routineName)
        }
        val runPi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                context,
                (30_000 + (routineId % 10_000)).toInt(),
                runIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                context,
                (30_000 + (routineId % 10_000)).toInt(),
                runIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle("Run $routineName now?")
            .setContentText("Tap Run to start your scheduled routine")
            .addAction(0, "Run", runPi)
            .setAutoCancel(true)
            .build()

        nm.notify((40_000 + (routineId % 10_000)).toInt(), notification)
    }

    companion object {
        private const val TAG = "Kriya"
        private const val CHANNEL_ID = "kriya_routine_channel"
        const val ACTION_ROUTINE_REMINDER = "com.pavan.kriya.ACTION_ROUTINE_REMINDER"
        const val EXTRA_ROUTINE_ID = "extra_routine_id"
        const val EXTRA_ROUTINE_NAME = "extra_routine_name"
    }
}
