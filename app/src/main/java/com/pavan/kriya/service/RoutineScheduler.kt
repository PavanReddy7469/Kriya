package com.pavan.kriya.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.pavan.kriya.data.RoutineEntity
import java.util.Calendar

/**
 * Schedules daily routine reminders via [AlarmManager]. When triggered, [RoutineAlarmReceiver]
 * shows a notification asking "Run <routine> now?" (never runs unattended).
 */
object RoutineScheduler {

    private const val TAG = "Kriya"

    fun scheduleDaily(context: Context, routine: RoutineEntity, hour: Int, minute: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        val pi = buildPendingIntent(context, routine.id, routine.name)
        alarmManager.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            cal.timeInMillis,
            AlarmManager.INTERVAL_DAY,
            pi
        )
        Log.i(TAG, "Scheduled routine \"${routine.name}\" daily at %02d:%02d".format(hour, minute))
    }

    fun cancel(context: Context, routineId: Long, routineName: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildPendingIntent(context, routineId, routineName))
    }

    private fun buildPendingIntent(
        context: Context,
        routineId: Long,
        routineName: String
    ): PendingIntent {
        val intent = Intent(context, RoutineAlarmReceiver::class.java).apply {
            action = RoutineAlarmReceiver.ACTION_ROUTINE_REMINDER
            putExtra(RoutineAlarmReceiver.EXTRA_ROUTINE_ID, routineId)
            putExtra(RoutineAlarmReceiver.EXTRA_ROUTINE_NAME, routineName)
        }
        return PendingIntent.getBroadcast(
            context,
            (20_000 + (routineId % 10_000)).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
