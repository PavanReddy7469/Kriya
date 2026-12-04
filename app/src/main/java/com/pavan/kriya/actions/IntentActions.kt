package com.pavan.kriya.actions

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.pavan.kriya.data.SimHelper
import com.pavan.kriya.parser.CallControlAction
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

    @SuppressLint("MissingPermission")
    fun callContact(
        context: Context,
        displayName: String,
        phoneNumber: String,
        subscriptionId: Int? = null
    ): ActionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return ActionResult.Failure("Phone call permission not granted")
        }

        val telUri = Uri.parse("tel:${Uri.encode(phoneNumber)}")
        Log.i(TAG, "Placing call to $displayName ($phoneNumber) subId=$subscriptionId")

        // Try TelecomManager.placeCall with specific SIM PhoneAccountHandle when subscriptionId is set
        if (subscriptionId != null && subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            val handle = findPhoneAccountHandleForSubId(context, telecom, subscriptionId)
            if (telecom != null && handle != null) {
                return try {
                    val extras = Bundle().apply {
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    }
                    telecom.placeCall(telUri, extras)
                    ActionResult.Success("Calling $displayName ($phoneNumber)")
                } catch (e: Exception) {
                    Log.w(TAG, "TelecomManager.placeCall failed (${e.message}); falling back to ACTION_CALL")
                    launchActionCallIntent(context, displayName, phoneNumber, telUri)
                }
            }
        }

        return launchActionCallIntent(context, displayName, phoneNumber, telUri)
    }

    private fun launchActionCallIntent(
        context: Context,
        displayName: String,
        phoneNumber: String,
        telUri: Uri
    ): ActionResult {
        val intent = Intent(Intent.ACTION_CALL, telUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ActionResult.Success("Calling $displayName ($phoneNumber)")
        } catch (e: Exception) {
            ActionResult.Failure("Could not place call: ${e.localizedMessage}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun findPhoneAccountHandleForSubId(
        context: Context,
        telecom: TelecomManager?,
        subscriptionId: Int
    ): android.telecom.PhoneAccountHandle? {
        if (telecom == null) return null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val accounts = runCatching { telecom.callCapablePhoneAccounts }.getOrNull().orEmpty()
        val sims = SimHelper.getActiveSims(context)
        val slotIndex = sims.firstOrNull { it.subscriptionId == subscriptionId }?.slotIndex
        return accounts.firstOrNull { handle ->
            handle.id.contains(subscriptionId.toString())
        } ?: if (slotIndex != null && slotIndex in accounts.indices) {
            accounts[slotIndex]
        } else {
            null
        }
    }

    @SuppressLint("MissingPermission")
    fun performCallControl(context: Context, action: CallControlAction): ActionResult {
        Log.i(TAG, "performCallControl: $action")
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val acc = KriyaAccessibilityService.instance

        return when (action) {
            CallControlAction.ANSWER -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS)
                    == PackageManager.PERMISSION_GRANTED && telecom != null
                ) {
                    runCatching {
                        @Suppress("DEPRECATION")
                        telecom.acceptRingingCall()
                        return ActionResult.Success("Answered call")
                    }
                }
                if (acc?.tapNodeByTextOrDesc("Answer") == true || acc?.tapNodeByTextOrDesc("Accept") == true) {
                    ActionResult.Success("Answered call")
                } else {
                    ActionResult.Failure("Could not answer call")
                }
            }

            CallControlAction.END_CALL, CallControlAction.REJECT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS)
                    == PackageManager.PERMISSION_GRANTED && telecom != null
                ) {
                    val ended = runCatching {
                        @Suppress("DEPRECATION")
                        telecom.endCall()
                    }.getOrDefault(false)
                    if (ended) {
                        val label = if (action == CallControlAction.REJECT) "Rejected call" else "Ended call"
                        return ActionResult.Success(label)
                    }
                }
                val tapped = acc?.tapNodeByTextOrDesc("End") == true ||
                    acc?.tapNodeByTextOrDesc("Decline") == true ||
                    acc?.tapNodeByTextOrDesc("Reject") == true
                if (tapped) {
                    ActionResult.Success(if (action == CallControlAction.REJECT) "Rejected call" else "Ended call")
                } else {
                    ActionResult.Failure("Could not ${action.name.lowercase()} call")
                }
            }

            CallControlAction.SPEAKER_ON -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audio != null) {
                    val speaker = audio.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null && audio.setCommunicationDevice(speaker)) {
                        return ActionResult.Success("Speaker on")
                    }
                }
                @Suppress("DEPRECATION")
                audio?.let { it.isSpeakerphoneOn = true }
                acc?.tapNodeByTextOrDesc("Speaker")
                ActionResult.Success("Speaker on")
            }

            CallControlAction.SPEAKER_OFF -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audio != null) {
                    runCatching { audio.clearCommunicationDevice() }
                }
                @Suppress("DEPRECATION")
                audio?.let { it.isSpeakerphoneOn = false }
                ActionResult.Success("Speaker off")
            }

            CallControlAction.MUTE -> {
                audio?.isMicrophoneMute = true
                acc?.tapNodeByTextOrDesc("Mute")
                ActionResult.Success("Muted")
            }

            CallControlAction.UNMUTE -> {
                audio?.isMicrophoneMute = false
                acc?.tapNodeByTextOrDesc("Mute")
                ActionResult.Success("Unmuted")
            }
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
