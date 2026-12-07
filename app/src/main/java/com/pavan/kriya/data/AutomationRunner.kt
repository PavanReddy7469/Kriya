package com.pavan.kriya.data

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.pavan.kriya.R
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.ParsedCommand
import com.pavan.kriya.service.BubbleService
import com.pavan.kriya.voice.HeadsetAudioHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Evaluates triggers, conditions, hourly rate limits (max 3/hr), and safety rules
 * for unified Automations.
 */
object AutomationRunner {

    private const val TAG = "Kriya"
    private const val MAX_RUNS_PER_HOUR = 3
    private val hourlyRuns = mutableMapOf<Long, ArrayDeque<Long>>()

    @Volatile
    private var lastForegroundPkg: String? = null

    fun onTrigger(context: Context, type: TriggerType, detail: String = "") {
        if (SettingsStore.isAutomationsGlobalPaused(context)) return

        CoroutineScope(Dispatchers.IO).launch {
            val repo = AutomationRepository(context)
            val enabled = repo.getEnabled().filter { it.triggerType == type.name }
            for (auto in enabled) {
                if (!matchesTriggerFilter(auto, type, detail)) continue
                if (!checkConditions(context, auto)) continue
                if (!allowHourlyRun(auto.id)) {
                    Log.w(TAG, "Automation '${auto.name}' skipped: max $MAX_RUNS_PER_HOUR runs/hr")
                    continue
                }
                executeAutomationSafely(context, auto, repo)
            }
        }
    }

    fun onWindowPackageChanged(context: Context, pkg: String) {
        if (pkg == "com.pavan.kriya" || pkg == "com.android.systemui") return
        val prev = lastForegroundPkg
        if (prev != null && prev != pkg) {
            onTrigger(context, TriggerType.APP_CLOSED, prev)
        }
        if (prev != pkg) {
            lastForegroundPkg = pkg
            onTrigger(context, TriggerType.APP_OPENED, pkg)
        }
    }

    fun onNotificationReceived(context: Context, appLabel: String, sender: String, text: String) {
        val combined = "$appLabel|$sender|$text"
        onTrigger(context, TriggerType.NOTIFICATION_MATCH, combined)
    }

    suspend fun testNow(context: Context, auto: AutomationEntity) {
        val repo = AutomationRepository(context)
        executeAutomationSafely(context, auto, repo)
    }

    private fun matchesTriggerFilter(auto: AutomationEntity, type: TriggerType, detail: String): Boolean {
        val filter = auto.triggerFilter.trim().lowercase()
        if (filter.isEmpty()) return true
        val d = detail.lowercase()
        return when (type) {
            TriggerType.NOTIFICATION_MATCH -> {
                filter.split("|").map { it.trim() }.filter { it.isNotEmpty() }.all { d.contains(it) }
            }
            else -> d.contains(filter)
        }
    }

    private fun checkConditions(context: Context, auto: AutomationEntity): Boolean {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (auto.condStartHour != null && auto.condEndHour != null) {
            val start = auto.condStartHour
            val end = auto.condEndHour
            val inWindow = if (start <= end) hour in start..end else (hour >= start || hour <= end)
            if (!inWindow) return false
        }
        if (auto.condDaysCsv.isNotBlank()) {
            val allowedDays = auto.condDaysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
            if (allowedDays.isNotEmpty() && cal.get(Calendar.DAY_OF_WEEK) !in allowedDays) {
                return false
            }
        }
        if (auto.condMinBattery != null) {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100
            if (pct < auto.condMinBattery) return false
        }
        if (auto.condRequireHeadset && !HeadsetAudioHelper.hasAnyHeadsetMic(context)) {
            return false
        }
        return true
    }

    private fun allowHourlyRun(automationId: Long): Boolean {
        val now = System.currentTimeMillis()
        synchronized(hourlyRuns) {
            val q = hourlyRuns.getOrPut(automationId) { ArrayDeque() }
            while (q.isNotEmpty() && now - q.first() > 3_600_000L) {
                q.removeFirst()
            }
            if (q.size >= MAX_RUNS_PER_HOUR) return false
            q.addLast(now)
            return true
        }
    }

    private suspend fun executeAutomationSafely(
        context: Context,
        auto: AutomationEntity,
        repo: AutomationRepository
    ) {
        val parsed = CommandParser.parse(auto.actionCommand)
        val isSensitive = parsed is ParsedCommand.SendSms ||
            parsed is ParsedCommand.SendWhatsApp ||
            parsed is ParsedCommand.ReplyMessage ||
            parsed is ParsedCommand.CallContact ||
            parsed is ParsedCommand.Redial ||
            auto.actionCommand.contains("pay", ignoreCase = true)

        val safetyLog = SafetyLogRepository(context)
        if (isSensitive) {
            notifyTapToRun(context, "Confirm automation: ${auto.name}", auto.actionCommand, auto.id.toInt())
            safetyLog.record(auto.actionCommand, "Automation", 0, "CONFIRM_REQUIRED", "Prompted user")
            return
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenReady = (pm?.isInteractive == true) && (km?.isKeyguardLocked == false)
        val needsScreen = parsed is ParsedCommand.Unknown || parsed is ParsedCommand.PanelToggle || parsed is ParsedCommand.DarkMode

        if (needsScreen && !screenReady) {
            notifyTapToRun(context, "Tap to run: ${auto.name}", auto.actionCommand, auto.id.toInt())
            safetyLog.record(auto.actionCommand, "Automation", 0, "QUEUED_LOCKED", "Screen locked/off")
            return
        }

        val runIntent = Intent(context, BubbleService::class.java).apply {
            action = BubbleService.ACTION_RUN_TASK
            putExtra(BubbleService.EXTRA_TASK_TEXT, auto.actionCommand)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(runIntent)
        } else {
            context.startService(runIntent)
        }

        repo.save(auto.copy(runCount = auto.runCount + 1, lastRunAtMs = System.currentTimeMillis()))
        safetyLog.record(auto.actionCommand, "Automation", 1, "LOW", "Triggered: ${auto.name}")
        Log.i(TAG, "Automation ran: ${auto.name} (${auto.triggerType})")
    }

    private fun notifyTapToRun(context: Context, title: String, command: String, reqId: Int) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "kriya_automations"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Kriya Automations", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val intent = Intent(context, BubbleService::class.java).apply {
            action = BubbleService.ACTION_RUN_TASK
            putExtra(BubbleService.EXTRA_TASK_TEXT, command)
        }
        val pi = PendingIntent.getService(
            context,
            4000 + reqId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle(title)
            .setContentText(command)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(4000 + reqId, notif)
    }
}
