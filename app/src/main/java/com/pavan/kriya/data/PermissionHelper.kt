package com.pavan.kriya.data

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat
import com.pavan.kriya.messages.KriyaNotificationListener
import com.pavan.kriya.service.KriyaAccessibilityService

data class PermissionStatus(
    val contactsGranted: Boolean,
    val phoneGranted: Boolean,
    val smsGranted: Boolean,
    val phoneStateGranted: Boolean,
    val notificationsGranted: Boolean,
    val overlayGranted: Boolean,
    val accessibilityGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val recordAudioGranted: Boolean,
    val callLogGranted: Boolean,
    val answerCallsGranted: Boolean,
    val writeSettingsGranted: Boolean,
    val dndAccessGranted: Boolean,
    val notificationAccessGranted: Boolean
) {
    val allCoreGranted: Boolean
        get() = contactsGranted && phoneGranted && smsGranted && overlayGranted && notificationsGranted
}

/**
 * Checks runtime, overlay, notification, and accessibility service permissions.
 */
object PermissionHelper {

    fun getStatus(context: Context): PermissionStatus {
        return PermissionStatus(
            contactsGranted = hasPermission(context, Manifest.permission.READ_CONTACTS),
            phoneGranted = hasPermission(context, Manifest.permission.CALL_PHONE),
            smsGranted = hasPermission(context, Manifest.permission.SEND_SMS),
            phoneStateGranted = hasPermission(context, Manifest.permission.READ_PHONE_STATE),
            notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                true
            },
            overlayGranted = Settings.canDrawOverlays(context),
            accessibilityGranted = isAccessibilityServiceEnabled(context),
            batteryUnrestricted = isBatteryOptimizationIgnored(context),
            recordAudioGranted = hasPermission(context, Manifest.permission.RECORD_AUDIO),
            callLogGranted = hasPermission(context, Manifest.permission.READ_CALL_LOG),
            answerCallsGranted = hasPermission(context, Manifest.permission.ANSWER_PHONE_CALLS),
            writeSettingsGranted = Settings.System.canWrite(context),
            dndAccessGranted = isDndPolicyAccessGranted(context),
            notificationAccessGranted = isNotificationListenerEnabled(context)
        )
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val expected = ComponentName(context, KriyaNotificationListener::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            val comp = ComponentName.unflattenFromString(splitter.next())
            if (comp != null && comp == expected) return true
        }
        return false
    }

    fun isDndPolicyAccessGranted(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasPermission(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (KriyaAccessibilityService.instance != null) return true

        val expectedComponent = ComponentName(context, KriyaAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentNameString = splitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentNameString)
            if (enabledComponent != null && enabledComponent == expectedComponent) {
                return true
            }
        }
        return false
    }
}
