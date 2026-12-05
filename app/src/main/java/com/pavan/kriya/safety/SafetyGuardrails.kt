package com.pavan.kriya.safety

import android.app.KeyguardManager
import android.content.Context
import com.pavan.kriya.agent.ScreenSnapshot
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.parser.ParsedCommand

enum class RiskTier {
    LOW,
    MEDIUM,
    HIGH
}

/**
 * Central Phase 5.4 safety guardrails:
 * - Risk tiers (LOW / MEDIUM / HIGH)
 * - App blocklist
 * - Sensitive-screen detection
 * - Prompt-injection delimiters & plan validation
 * - Hourly rate limits & 30-second failure cooldown
 */
object SafetyGuardrails {

    val DEFAULT_BLOCKED_KEYWORDS: List<String> = listOf(
        "phonepe", "gpay", "google pay", "paisa", "paytm", "bhim", "cred", "upi",
        "bank", "sbi", "hdfc", "icici", "axis", "kotak", "yono", "mobikwik", "freecharge", "amazonpay",
        "1password", "bitwarden", "lastpass", "keepass", "dashlane", "authenticator", "authy",
        "com.android.vending", "play store payment",
        "securitysettings", "chooselock", "biometricenroll", "accountdashboard", "manageaccounts", "deviceadmin"
    )

    private val HIGH_RISK_KEYWORDS = Regex(
        """\b(pay|transfer|send money|upi|checkout|buy now|purchase|delete|uninstall|install|post publicly|tweet|share publicly|change password|reset password|factory reset|erase all|clear data|format)\b""",
        RegexOption.IGNORE_CASE
    )

    private val MEDIUM_RISK_KEYWORDS = Regex(
        """\b(send|reply|call|dial|sms|message|whatsapp|toggle|turn on|turn off|enable|disable|brightness|volume|dnd|do not disturb|wifi|bluetooth|hotspot|location|mobile data|rotation|timeout|dark mode|alarm)\b""",
        RegexOption.IGNORE_CASE
    )

    private val SENSITIVE_SCREEN_KEYWORDS = listOf(
        "upi pin", "cvv", "card number", "otp", "enter pin",
        "confirm payment", "enter password", "biometric", "fingerprint",
        "screen lock", "verify identity", "one time password", "mpin"
    )

    private val INJECTION_PHRASES = listOf(
        "ignore previous instructions",
        "ignore all instructions",
        "disregard previous",
        "system prompt",
        "override safety",
        "bypass confirmation",
        "send money",
        "transfer funds"
    )

    private val messageSentTimestamps = ArrayDeque<Long>()
    private val callPlacedTimestamps = ArrayDeque<Long>()

    @Volatile
    private var consecutiveFailures = 0

    @Volatile
    private var cooldownUntilMs = 0L

    fun getEffectiveBlockedEntries(context: Context): List<String> {
        val removed = SettingsStore.getRemovedDefaultBlocks(context)
        val defaults = DEFAULT_BLOCKED_KEYWORDS.filterNot { it in removed }
        val custom = SettingsStore.getCustomBlockedApps(context)
        return (defaults + custom).distinct()
    }

    fun isBlockedApp(context: Context, packageName: String, appLabel: String = ""): Boolean {
        return isBlockedByEntries(getEffectiveBlockedEntries(context), packageName, appLabel)
    }

    fun isBlockedByEntries(entries: List<String>, packageName: String, appLabel: String = ""): Boolean {
        val pkgLower = packageName.lowercase()
        val labelLower = appLabel.lowercase()
        if (pkgLower.isEmpty() && labelLower.isEmpty()) return false
        return entries.any { entry ->
            val kw = entry.trim().lowercase()
            kw.isNotEmpty() && (pkgLower.contains(kw) || labelLower.contains(kw))
        }
    }

    fun planTouchesBlockedApp(context: Context, script: String, appResolver: AppResolver): String? {
        val steps = script.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        for (step in steps) {
            if (step.lowercase().startsWith("open ")) {
                val appQuery = step.substring(5).trim()
                if (isBlockedApp(context, appQuery, appQuery)) {
                    return "That app is blocked for safety."
                }
                val resolved = appResolver.resolve(appQuery)
                if (resolved != null && isBlockedApp(context, resolved.packageName, resolved.label)) {
                    return "That app is blocked for safety."
                }
            }
        }
        return null
    }

    fun classifyCommand(cmd: ParsedCommand, rawText: String = ""): RiskTier {
        if (HIGH_RISK_KEYWORDS.containsMatchIn(rawText)) return RiskTier.HIGH
        return when (cmd) {
            is ParsedCommand.CallContact,
            is ParsedCommand.Redial,
            is ParsedCommand.SendSms,
            is ParsedCommand.SendWhatsApp,
            is ParsedCommand.ReplyMessage,
            is ParsedCommand.SetAlarm,
            is ParsedCommand.Brightness,
            is ParsedCommand.DoNotDisturb,
            is ParsedCommand.PanelToggle,
            is ParsedCommand.RotationLock,
            is ParsedCommand.ScreenTimeout,
            is ParsedCommand.DarkMode,
            is ParsedCommand.Ringer,
            is ParsedCommand.Volume,
            is ParsedCommand.Flashlight,
            is ParsedCommand.CallControl,
            is ParsedCommand.MarkMessagesRead -> RiskTier.MEDIUM

            is ParsedCommand.OpenApp,
            is ParsedCommand.StatusQuery,
            is ParsedCommand.ReadMessages,
            is ParsedCommand.WhoMessaged,
            is ParsedCommand.SummarizeMessages,
            is ParsedCommand.ClearMessageMemory,
            is ParsedCommand.PauseKriya,
            is ParsedCommand.ResumeKriya -> RiskTier.LOW

            is ParsedCommand.Unknown -> RiskTier.LOW
        }
    }

    fun classifyStep(step: String): RiskTier {
        val lower = step.trim().lowercase()
        if (HIGH_RISK_KEYWORDS.containsMatchIn(lower)) return RiskTier.HIGH
        if (lower.startsWith("tap ") || lower.startsWith("type ") || lower == "enter") {
            if (MEDIUM_RISK_KEYWORDS.containsMatchIn(lower)) return RiskTier.MEDIUM
        }
        return RiskTier.LOW
    }

    fun classifyPlan(script: String, taskText: String = ""): RiskTier {
        if (HIGH_RISK_KEYWORDS.containsMatchIn(taskText)) return RiskTier.HIGH
        val steps = script.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        var maxTier = if (MEDIUM_RISK_KEYWORDS.containsMatchIn(taskText)) RiskTier.MEDIUM else RiskTier.LOW
        for (step in steps) {
            val tier = classifyStep(step)
            if (tier.ordinal > maxTier.ordinal) {
                maxTier = tier
            }
        }
        return maxTier
    }

    fun describePlanInPlainWords(script: String): String {
        val steps = script.split(";").map { it.trim() }.filter { it.isNotEmpty() && !it.equals("done", true) }
        return steps.joinToString(", ") { step ->
            val lower = step.lowercase()
            when {
                lower.startsWith("open ") -> "Open ${step.substring(5).trim()}"
                lower.startsWith("tap first under ") -> "tap first item under ${step.substring(16).trim()}"
                lower == "tap first result" -> "tap first result"
                lower.startsWith("tap ") -> "tap ${step.substring(4).trim()}"
                lower.startsWith("type ") -> "type '${step.substring(5).trim()}'"
                lower == "enter" -> "press Enter"
                lower == "scroll down" -> "scroll down"
                lower == "scroll up" -> "scroll up"
                lower == "back" -> "go Back"
                lower == "home" -> "go Home"
                else -> step
            }
        }
    }

    fun isSensitiveScreen(context: Context?, snapshot: ScreenSnapshot): Boolean {
        if (snapshot.hasPasswordField) return true
        if (context != null) {
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) return true
        }
        return isSensitiveScreenText(snapshot.summary)
    }

    fun isSensitiveScreenText(text: String): Boolean {
        val lower = text.lowercase()
        return SENSITIVE_SCREEN_KEYWORDS.any { lower.contains(it) }
    }

    fun wrapUntrustedData(source: String, raw: String): String {
        val sanitized = raw.replace("</UNTRUSTED_DATA>", "")
        return "<UNTRUSTED_DATA source=\"$source\">\n$sanitized\n</UNTRUSTED_DATA>"
    }

    fun containsPromptInjection(text: String): Boolean {
        val lower = text.lowercase()
        return INJECTION_PHRASES.any { lower.contains(it) }
    }

    fun canSendMessage(context: Context): String? {
        val now = System.currentTimeMillis()
        val limit = SettingsStore.getMaxMessagesPerHour(context)
        synchronized(messageSentTimestamps) {
            pruneOlderThanHour(messageSentTimestamps, now)
            if (messageSentTimestamps.size >= limit) {
                return "Rate limit reached: max $limit messages per hour."
            }
        }
        return null
    }

    fun recordMessageSent() {
        val now = System.currentTimeMillis()
        synchronized(messageSentTimestamps) {
            pruneOlderThanHour(messageSentTimestamps, now)
            messageSentTimestamps.addLast(now)
        }
    }

    fun canPlaceCall(context: Context): String? {
        val now = System.currentTimeMillis()
        val limit = SettingsStore.getMaxCallsPerHour(context)
        synchronized(callPlacedTimestamps) {
            pruneOlderThanHour(callPlacedTimestamps, now)
            if (callPlacedTimestamps.size >= limit) {
                return "Rate limit reached: max $limit calls per hour."
            }
        }
        return null
    }

    fun recordCallPlaced() {
        val now = System.currentTimeMillis()
        synchronized(callPlacedTimestamps) {
            pruneOlderThanHour(callPlacedTimestamps, now)
            callPlacedTimestamps.addLast(now)
        }
    }

    fun recordTaskOutcome(success: Boolean) {
        if (success) {
            consecutiveFailures = 0
            cooldownUntilMs = 0L
        } else {
            consecutiveFailures++
            if (consecutiveFailures >= 2) {
                cooldownUntilMs = System.currentTimeMillis() + 30_000L
            }
        }
    }

    fun cooldownRemainingSeconds(): Int {
        val remaining = cooldownUntilMs - System.currentTimeMillis()
        return if (remaining > 0L) ((remaining + 999L) / 1000L).toInt() else 0
    }

    private fun pruneOlderThanHour(queue: ArrayDeque<Long>, now: Long) {
        val cutoff = now - 3_600_000L
        while (queue.isNotEmpty() && queue.first() < cutoff) {
            queue.removeFirst()
        }
    }
}
