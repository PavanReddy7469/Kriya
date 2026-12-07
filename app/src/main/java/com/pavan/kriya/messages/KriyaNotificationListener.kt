package com.pavan.kriya.messages

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Listens for incoming message notifications from supported messaging apps
 * and buffers up to 20 non-OTP items in RAM only.
 */
class KriyaNotificationListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        MessageMemoryStore.clear()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        MessageMemoryStore.clear()
        Log.i(TAG, "NotificationListener connected (buffer cleared)")
    }

    override fun onDestroy() {
        MessageMemoryStore.clear()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (!MessageMemoryStore.isSupportedApp(this, pkg)) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()

        if (sender.isEmpty() || body.isEmpty()) return
        if (MessageMemoryStore.isSensitiveOrOtp(pkg, sender, body)) {
            Log.i(TAG, "Skipped sensitive/OTP notification | app=${MessageMemoryStore.SUPPORTED_PACKAGES[pkg]}")
            return
        }

        val shortText = if (body.length > 300) body.take(300) + "…" else body

        var replyIntent: PendingIntent? = null
        var remoteInput: RemoteInput? = null
        var markReadIntent: PendingIntent? = null

        notification.actions?.forEach { action ->
            val inputs = action.remoteInputs
            if (!inputs.isNullOrEmpty() && replyIntent == null) {
                replyIntent = action.actionIntent
                remoteInput = inputs.first()
            } else if (action.title?.toString()?.contains("read", ignoreCase = true) == true &&
                markReadIntent == null
            ) {
                markReadIntent = action.actionIntent
            }
        }

        val appLabel = MessageMemoryStore.SUPPORTED_PACKAGES[pkg] ?: pkg
        MessageMemoryStore.add(
            MessageNotificationItem(
                key = sbn.key ?: "${pkg}_${sbn.id}",
                packageName = pkg,
                appLabel = appLabel,
                sender = sender,
                text = shortText,
                timestampMs = sbn.postTime,
                replyIntent = replyIntent,
                remoteInput = remoteInput,
                markAsReadIntent = markReadIntent
            )
        )
        com.pavan.kriya.data.AutomationRunner.onNotificationReceived(this, appLabel, sender, shortText)
    }

    companion object {
        private const val TAG = "Kriya"
    }
}
