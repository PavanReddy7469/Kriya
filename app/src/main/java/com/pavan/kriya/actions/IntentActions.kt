package com.pavan.kriya.actions

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.pavan.kriya.data.SimHelper
import com.pavan.kriya.service.KriyaAccessibilityService

sealed class ActionResult {
    data class Success(val message: String) : ActionResult()
    data class Failure(val reason: String) : ActionResult()
}

/**
 * Executes concrete offline Android intents and system actions for Phase 1.
 */
object IntentActions {

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String? = null): ActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!label.isNullOrBlank()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            val formatted = String.format("%02d:%02d", hour, minute)
            ActionResult.Success("Alarm set for $formatted")
        } catch (e: Exception) {
            ActionResult.Failure("No clock app could handle alarm: ${e.localizedMessage}")
        }
    }

    fun callContact(context: Context, displayName: String, phoneNumber: String): ActionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return ActionResult.Failure("Phone call permission not granted")
        }

        val intent = Intent(Intent.ACTION_CALL).apply {
            data = Uri.parse("tel:${Uri.encode(phoneNumber)}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ActionResult.Success("Calling $displayName ($phoneNumber)")
        } catch (e: Exception) {
            ActionResult.Failure("Could not place call: ${e.localizedMessage}")
        }
    }

    fun sendSms(
        context: Context,
        displayName: String,
        phoneNumber: String,
        message: String,
        subscriptionId: Int? = null
    ): ActionResult {
        Log.d(TAG, "sendSms requested: to=$displayName ($phoneNumber), length=${message.length}")

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "SEND_SMS permission denied; falling back to ACTION_SENDTO")
            openSmsComposerFallback(context, phoneNumber, message)
            return ActionResult.Failure("SEND_SMS not granted — opened SMS app with text prefilled")
        }

        val resolvedSubId = subscriptionId ?: SimHelper.getEffectiveDefaultSmsSubId(context)
        Log.d(TAG, "Using SMS subscriptionId=$resolvedSubId")

        if (resolvedSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            Log.w(TAG, "No default SMS subscription ID found; asking user to pick a SIM via SMS app")
            Toast.makeText(
                context,
                "No default SMS SIM set — please pick a SIM",
                Toast.LENGTH_LONG
            ).show()
            openSmsComposerFallback(context, phoneNumber, message)
            return ActionResult.Failure("No default SMS SIM set — opened SMS app to pick a SIM")
        }

        return try {
            val baseSmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
                    ?.createForSubscriptionId(resolvedSubId)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getSmsManagerForSubscriptionId(resolvedSubId)
            }

            if (baseSmsManager == null) {
                Log.e(TAG, "SmsManager unavailable; falling back to ACTION_SENDTO")
                openSmsComposerFallback(context, phoneNumber, message)
                return ActionResult.Failure("SmsManager unavailable — opened SMS app")
            }

            val parts = baseSmsManager.divideMessage(message)
            Log.d(TAG, "divideMessage produced ${parts.size} part(s)")

            val sentIntent = Intent(context, SmsSentReceiver::class.java).apply {
                action = SmsSentReceiver.ACTION_SMS_SENT
                putExtra(SmsSentReceiver.EXTRA_PHONE_NUMBER, phoneNumber)
                putExtra(SmsSentReceiver.EXTRA_MESSAGE, message)
            }
            val sentPendingIntent = PendingIntent.getBroadcast(
                context,
                (System.currentTimeMillis() and 0xFFFFFF).toInt(),
                sentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val sentIntents = ArrayList<PendingIntent?>(parts.size).apply {
                for (i in parts.indices) {
                    add(if (i == parts.lastIndex) sentPendingIntent else null)
                }
            }

            baseSmsManager.sendMultipartTextMessage(phoneNumber, null, parts, sentIntents, null)
            Log.i(TAG, "sendMultipartTextMessage dispatched to $phoneNumber (${parts.size} part(s))")
            ActionResult.Success("Sending SMS to $displayName...")
        } catch (e: Exception) {
            Log.e(TAG, "sendMultipartTextMessage failed: ${e.localizedMessage}", e)
            openSmsComposerFallback(context, phoneNumber, message)
            ActionResult.Failure("Failed to send SMS (${e.localizedMessage}) — opened SMS app")
        }
    }

    fun getActiveSimOptions(context: Context): List<SubscriptionInfo> {
        return try {
            val subManager = context.getSystemService(SubscriptionManager::class.java)
            subManager?.activeSubscriptionInfoList.orEmpty()
        } catch (e: SecurityException) {
            Log.d(TAG, "Cannot read activeSubscriptionInfoList without READ_PHONE_STATE: ${e.message}")
            emptyList()
        }
    }

    fun openSmsComposerFallback(context: Context, phoneNumber: String, message: String) {
        Log.i(TAG, "Opening ACTION_SENDTO smsto:$phoneNumber with prefilled text")
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:${Uri.encode(phoneNumber)}")
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "No SMS app found for ACTION_SENDTO fallback: ${e.localizedMessage}", e)
            Toast.makeText(context, "No SMS app available on device", Toast.LENGTH_SHORT).show()
        }
    }

    fun openApp(context: Context, appLabel: String, packageName: String): ActionResult {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return ActionResult.Failure("Cannot launch $appLabel")

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            ActionResult.Success("Opened $appLabel")
        } catch (e: Exception) {
            ActionResult.Failure("Failed to open $appLabel: ${e.localizedMessage}")
        }
    }

    fun openWhatsAppChat(
        context: Context,
        displayName: String,
        phoneNumber: String,
        message: String,
        autoTapSend: Boolean = true,
        useBusiness: Boolean = false
    ): ActionResult {
        val normalizedPhone = normalizeWhatsAppNumber(phoneNumber)
        if (normalizedPhone.isEmpty()) {
            return ActionResult.Failure("Invalid phone number for $displayName")
        }

        val whatsappPackage = if (useBusiness) {
            if (isPackageInstalled(context, WHATSAPP_BUSINESS_PACKAGE)) {
                WHATSAPP_BUSINESS_PACKAGE
            } else {
                Log.w(TAG, "WhatsApp Business ($WHATSAPP_BUSINESS_PACKAGE) is not installed")
                return ActionResult.Failure("WhatsApp Business is not installed on this device.")
            }
        } else {
            findInstalledWhatsAppPackage(context)
                ?: run {
                    Log.w(TAG, "Neither WhatsApp nor WhatsApp Business is installed")
                    return ActionResult.Failure("WhatsApp is not installed on this device.")
                }
        }

        val appLabel = if (whatsappPackage == WHATSAPP_BUSINESS_PACKAGE) {
            "WhatsApp Business"
        } else {
            "WhatsApp"
        }
        Log.i(TAG, "Opening $appLabel ($whatsappPackage) chat for $displayName ($normalizedPhone)")

        val uri = Uri.parse(
            "https://api.whatsapp.com/send?phone=$normalizedPhone&text=${Uri.encode(message)}"
        )

        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(whatsappPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val accessibility = KriyaAccessibilityService.instance

        return try {
            context.startActivity(intent)
            if (autoTapSend && accessibility != null) {
                accessibility.requestWhatsAppSend()
                ActionResult.Success("Opening $appLabel to $displayName & tapping Send")
            } else {
                ActionResult.Success(
                    "Opened $appLabel chat with $displayName (enable Accessibility to auto-tap Send)"
                )
            }
        } catch (e: Exception) {
            accessibility?.clearPendingSend()
            Log.e(TAG, "Failed to open $appLabel: ${e.localizedMessage}", e)
            ActionResult.Failure("$appLabel could not open: ${e.localizedMessage}")
        }
    }

    private const val TAG = "Kriya"
    private const val WHATSAPP_PACKAGE = "com.whatsapp"
    private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"

    private fun isPackageInstalled(context: Context, pkg: String): Boolean {
        return context.packageManager.getLaunchIntentForPackage(pkg) != null
    }

    private fun findInstalledWhatsAppPackage(context: Context): String? {
        val candidates = listOf(WHATSAPP_PACKAGE, WHATSAPP_BUSINESS_PACKAGE)
        for (pkg in candidates) {
            if (isPackageInstalled(context, pkg)) {
                return pkg
            }
        }
        return null
    }

    private fun normalizeWhatsAppNumber(raw: String): String {
        var digits = raw.filter { it.isDigit() }
        if (digits.startsWith("00")) {
            digits = digits.drop(2)
        }
        if (digits.length == 11 && digits.startsWith("0")) {
            digits = "91" + digits.drop(1)
        } else if (digits.length == 10) {
            digits = "91$digits"
        }
        return digits
    }
}
