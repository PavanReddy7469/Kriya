package com.pavan.kriya.messages

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.pavan.kriya.data.SettingsStore

data class MessageNotificationItem(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val sender: String,
    val text: String,
    val timestampMs: Long,
    val replyIntent: PendingIntent?,
    val remoteInput: RemoteInput?,
    val markAsReadIntent: PendingIntent?
)

/**
 * Ephemeral in-memory ring buffer (max 20) for recent message notifications.
 * Never writes message text to disk or logs.
 */
object MessageMemoryStore {

    private const val TAG = "Kriya"
    private const val MAX_ITEMS = 20

    private val lock = Any()
    private val items = ArrayDeque<MessageNotificationItem>()

    @Volatile
    var lastSenderForReply: String? = null
        private set

    val SUPPORTED_PACKAGES = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "org.telegram.messenger.web" to "Telegram",
        "com.google.android.apps.messaging" to "Messages",
        "com.android.mms" to "Messages",
        "com.samsung.android.messaging" to "Messages"
    )

    private val EXCLUDED_FINANCE_KEYWORDS = listOf(
        "gpay", "tez", "phonepe", "paytm", "bhim", "cred", "upi",
        "bank", "sbi", "hdfc", "icici", "axis", "kotak", "yono",
        "mobikwik", "freecharge", "amazonpay", "paypal"
    )

    private val OTP_REGEX = Regex("""\b\d{4,8}\b""")
    private val OTP_KEYWORD_REGEX = Regex(
        """\b(otp|one[\s-]?time\s+password|verification\s+code|security\s+code|cvv|mpin|upi\s+pin)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isSupportedApp(context: Context, packageName: String): Boolean {
        val lowerPkg = packageName.lowercase()
        if (EXCLUDED_FINANCE_KEYWORDS.any { lowerPkg.contains(it) }) return false
        val appLabel = SUPPORTED_PACKAGES[packageName] ?: return false
        return SettingsStore.isMessageAppEnabled(context, appLabel)
    }

    fun isSensitiveOrOtp(packageName: String, sender: String, text: String): Boolean {
        val lowerPkg = packageName.lowercase()
        if (EXCLUDED_FINANCE_KEYWORDS.any { lowerPkg.contains(it) }) return true
        val lowerSender = sender.lowercase()
        if (lowerSender.contains("bank") || lowerSender.contains("upi") || lowerSender.contains("pay")) return true
        if (OTP_REGEX.containsMatchIn(text)) return true
        if (OTP_KEYWORD_REGEX.containsMatchIn(text)) return true
        return false
    }

    fun add(item: MessageNotificationItem) {
        synchronized(lock) {
            items.removeAll { it.key == item.key && it.sender == item.sender && it.text == item.text }
            items.addFirst(item)
            while (items.size > MAX_ITEMS) {
                items.removeLast()
            }
            lastSenderForReply = item.sender
            Log.i(TAG, "Message buffered | app=${item.appLabel} | count=${items.size}")
        }
    }

    fun getAll(): List<MessageNotificationItem> = synchronized(lock) { items.toList() }

    fun findBySender(query: String): List<MessageNotificationItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return synchronized(lock) {
            items.filter { it.sender.lowercase().contains(q) }
        }
    }

    fun sendInlineReply(context: Context, item: MessageNotificationItem, replyText: String): Boolean {
        val intent = item.replyIntent ?: return false
        val remoteInput = item.remoteInput ?: return false
        return try {
            val startMs = System.currentTimeMillis()
            val fillIn = Intent()
            val bundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillIn, bundle)
            intent.send(context, 0, fillIn)
            val latency = System.currentTimeMillis() - startMs
            Log.i(TAG, "Inline reply sent | app=${item.appLabel} | latency=${latency}ms")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Inline reply failed | app=${item.appLabel}: ${e.javaClass.simpleName}")
            false
        }
    }

    fun markAllAsRead(context: Context): Int {
        val snapshot = getAll()
        var marked = 0
        for (item in snapshot) {
            val pi = item.markAsReadIntent ?: continue
            runCatching {
                pi.send(context, 0, null)
                marked++
            }
        }
        Log.i(TAG, "Marked messages as read | count=$marked")
        return marked
    }

    fun clear() {
        synchronized(lock) {
            val prevCount = items.size
            items.clear()
            lastSenderForReply = null
            Log.i(TAG, "Message memory cleared | previousCount=$prevCount")
        }
    }
}
