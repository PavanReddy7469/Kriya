package com.pavan.kriya.actions

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.util.Log
import com.pavan.kriya.parser.BrightnessAction
import com.pavan.kriya.parser.PanelToggleTarget
import com.pavan.kriya.parser.RingerMode
import com.pavan.kriya.parser.StatusQueryType
import com.pavan.kriya.parser.VolumeAction
import com.pavan.kriya.service.KriyaAccessibilityService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Instant rule-based phone controls and status queries (Phase 5.1, no LLM).
 */
object PhoneControlActions {

    private const val TAG = "Kriya"

    fun setFlashlight(context: Context, on: Boolean): ActionResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return ActionResult.Failure("Camera service unavailable")
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ActionResult.Failure("No flashlight found on this device")

            cm.setTorchMode(cameraId, on)
            Log.i(TAG, "Flashlight set to ${if (on) "ON" else "OFF"}")
            ActionResult.Success("Flashlight ${if (on) "on" else "off"}")
        } catch (e: Exception) {
            Log.e(TAG, "Flashlight error: ${e.message}", e)
            ActionResult.Failure("Could not toggle flashlight: ${e.localizedMessage}")
        }
    }

    fun controlVolume(context: Context, action: VolumeAction, percent: Int?): ActionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionResult.Failure("Audio service unavailable")
        val stream = AudioManager.STREAM_MUSIC
        return try {
            when (action) {
                VolumeAction.UP -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Success("Volume increased")
                }
                VolumeAction.DOWN -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Success("Volume decreased")
                }
                VolumeAction.MUTE -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Success("Volume muted")
                }
                VolumeAction.UNMUTE -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Success("Volume unmuted")
                }
                VolumeAction.SET_PERCENT -> {
                    val pct = (percent ?: 50).coerceIn(0, 100)
                    val max = am.getStreamMaxVolume(stream)
                    val target = (pct * max / 100.0).toInt().coerceIn(0, max)
                    am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Success("Volume set to $pct%")
                }
            }
        } catch (e: Exception) {
            ActionResult.Failure("Volume change failed: ${e.localizedMessage}")
        }
    }

    fun setRingerMode(context: Context, mode: RingerMode): ActionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ActionResult.Failure("Audio service unavailable")
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (mode == RingerMode.SILENT && nm != null && !nm.isNotificationPolicyAccessGranted) {
            openNotificationPolicySettings(context)
            return ActionResult.Failure("Grant Do Not Disturb access to set Silent mode")
        }
        return try {
            am.ringerMode = when (mode) {
                RingerMode.SILENT -> AudioManager.RINGER_MODE_SILENT
                RingerMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                RingerMode.NORMAL -> AudioManager.RINGER_MODE_NORMAL
            }
            val label = when (mode) {
                RingerMode.SILENT -> "Silent"
                RingerMode.VIBRATE -> "Vibrate"
                RingerMode.NORMAL -> "Normal"
            }
            ActionResult.Success("Ringer set to $label")
        } catch (e: SecurityException) {
            openNotificationPolicySettings(context)
            ActionResult.Failure("Grant Do Not Disturb access to change ringer mode")
        } catch (e: Exception) {
            ActionResult.Failure("Could not change ringer mode: ${e.localizedMessage}")
        }
    }

    fun controlBrightness(context: Context, action: BrightnessAction, percent: Int?): ActionResult {
        if (!Settings.System.canWrite(context)) {
            openWriteSettings(context)
            return ActionResult.Failure("Grant 'Modify system settings' for Kriya, then try again")
        }
        val resolver = context.contentResolver
        return try {
            when (action) {
                BrightnessAction.AUTO -> {
                    Settings.System.putInt(
                        resolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                    )
                    ActionResult.Success("Auto-brightness enabled")
                }
                BrightnessAction.SET_PERCENT -> {
                    val pct = (percent ?: 50).coerceIn(1, 100)
                    val value = (pct * 255 / 100).coerceIn(1, 255)
                    Settings.System.putInt(
                        resolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
                    ActionResult.Success("Brightness set to $pct%")
                }
                BrightnessAction.UP, BrightnessAction.DOWN -> {
                    val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                    val delta = if (action == BrightnessAction.UP) 38 else -38
                    val next = (current + delta).coerceIn(1, 255)
                    Settings.System.putInt(
                        resolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)
                    val pct = (next * 100 / 255).coerceIn(1, 100)
                    ActionResult.Success("Brightness set to $pct%")
                }
            }
        } catch (e: Exception) {
            ActionResult.Failure("Could not change brightness: ${e.localizedMessage}")
        }
    }

    fun setDoNotDisturb(context: Context, on: Boolean): ActionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            ?: return ActionResult.Failure("Notification service unavailable")
        if (!nm.isNotificationPolicyAccessGranted) {
            openNotificationPolicySettings(context)
            return ActionResult.Failure("Grant Do Not Disturb access for Kriya, then try again")
        }
        return try {
            nm.setInterruptionFilter(
                if (on) android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else android.app.NotificationManager.INTERRUPTION_FILTER_ALL
            )
            ActionResult.Success("Do Not Disturb ${if (on) "on" else "off"}")
        } catch (e: Exception) {
            ActionResult.Failure("Could not change Do Not Disturb: ${e.localizedMessage}")
        }
    }

    fun setRotationLock(context: Context, locked: Boolean): ActionResult {
        if (!Settings.System.canWrite(context)) {
            openWriteSettings(context)
            return ActionResult.Failure("Grant 'Modify system settings' for Kriya, then try again")
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (locked) 0 else 1
            )
            ActionResult.Success(if (locked) "Rotation locked" else "Auto-rotate enabled")
        } catch (e: Exception) {
            ActionResult.Failure("Could not change rotation lock: ${e.localizedMessage}")
        }
    }

    fun setScreenTimeout(context: Context, seconds: Int): ActionResult {
        if (!Settings.System.canWrite(context)) {
            openWriteSettings(context)
            return ActionResult.Failure("Grant 'Modify system settings' for Kriya, then try again")
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                seconds * 1000
            )
            val label = if (seconds >= 60 && seconds % 60 == 0) {
                "${seconds / 60} min"
            } else {
                "${seconds}s"
            }
            ActionResult.Success("Screen timeout set to $label")
        } catch (e: Exception) {
            ActionResult.Failure("Could not set screen timeout: ${e.localizedMessage}")
        }
    }

    fun answerStatusQuery(context: Context, type: StatusQueryType): ActionResult {
        return when (type) {
            StatusQueryType.BATTERY -> {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val chargeSuffix = if (charging) " (charging)" else ""
                if (level in 0..100) {
                    ActionResult.Success("Battery is $level%$chargeSuffix")
                } else {
                    ActionResult.Failure("Could not read battery level")
                }
            }

            StatusQueryType.WIFI -> {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
                val connected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                val enabled = wm?.isWifiEnabled == true
                val msg = when {
                    connected -> "Wi-Fi is on and connected"
                    enabled -> "Wi-Fi is on (not connected)"
                    else -> "Wi-Fi is off"
                }
                ActionResult.Success(msg)
            }

            StatusQueryType.TIME -> {
                val formatted = SimpleDateFormat("h:mm a, EEEE, MMM d", Locale.getDefault()).format(Date())
                ActionResult.Success("It is $formatted")
            }

            StatusQueryType.STORAGE -> {
                val stat = StatFs(Environment.getDataDirectory().path)
                val availGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
                val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)
                ActionResult.Success(
                    String.format(Locale.getDefault(), "%.1f GB free of %.1f GB", availGb, totalGb)
                )
            }
        }
    }

    suspend fun togglePanelAndVerify(
        context: Context,
        target: PanelToggleTarget,
        on: Boolean
    ): ActionResult {
        val label = when (target) {
            PanelToggleTarget.WIFI -> "Wi-Fi"
            PanelToggleTarget.BLUETOOTH -> "Bluetooth"
            PanelToggleTarget.MOBILE_DATA -> "Mobile data"
            PanelToggleTarget.HOTSPOT -> "Hotspot"
            PanelToggleTarget.LOCATION -> "Location"
        }

        // Check if already in desired state for verifiable targets
        val preState = readVerifiableState(context, target)
        if (preState != null && preState == on) {
            return ActionResult.Success("$label is already ${if (on) "on" else "off"}")
        }

        val a11y = KriyaAccessibilityService.instance
        if (a11y == null) {
            openAccessibilitySettings(context)
            return ActionResult.Failure("Enable Kriya Accessibility Service to toggle $label")
        }

        val panelIntent = buildPanelIntent(target)
        panelIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(panelIntent)
        } catch (_: Exception) {
            val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(fallback)
        }

        delay(800L)

        val keywords = when (target) {
            PanelToggleTarget.WIFI -> listOf("wi-fi", "wifi", "use wi-fi")
            PanelToggleTarget.BLUETOOTH -> listOf("bluetooth", "use bluetooth")
            PanelToggleTarget.MOBILE_DATA -> listOf("mobile data", "sim", "use sim", "cellular")
            PanelToggleTarget.HOTSPOT -> listOf("wi-fi hotspot", "hotspot", "tethering", "use wi-fi hotspot")
            PanelToggleTarget.LOCATION -> listOf("use location", "location")
        }

        val outcome = a11y.toggleSwitchByKeywords(keywords, on)
        if (outcome == KriyaAccessibilityService.SwitchToggleOutcome.ALREADY_SET) {
            return ActionResult.Success("$label is already ${if (on) "on" else "off"}")
        }
        if (outcome == KriyaAccessibilityService.SwitchToggleOutcome.NOT_FOUND) {
            Log.w(TAG, "Panel toggle not found on screen for $label")
            return ActionResult.Failure("Opened $label settings, but could not find the toggle")
        }

        delay(750L)

        val postSystemState = readVerifiableState(context, target)
        val postUiState = a11y.readSwitchStateByKeywords(keywords)
        val verified = when {
            postSystemState != null -> postSystemState == on
            postUiState != null -> postUiState == on
            else -> false
        }

        Log.i(TAG, "Panel toggle $label -> desired=$on, sys=$postSystemState, ui=$postUiState, verified=$verified")
        return if (verified) {
            ActionResult.Success("$label turned ${if (on) "on" else "off"}")
        } else {
            ActionResult.Failure("Tapped $label toggle, but could not verify it turned ${if (on) "on" else "off"}")
        }
    }

    suspend fun toggleDarkModeFallback(context: Context, on: Boolean): ActionResult {
        val isCurrentlyNight = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (isCurrentlyNight == on) {
            return ActionResult.Success("Dark mode is already ${if (on) "on" else "off"}")
        }

        val a11y = KriyaAccessibilityService.instance
        if (a11y == null) {
            openAccessibilitySettings(context)
            return ActionResult.Failure("Enable Kriya Accessibility Service to toggle Dark mode")
        }

        val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        delay(800L)

        val outcome = a11y.toggleSwitchByKeywords(listOf("dark theme", "dark mode"), on)
        if (outcome == KriyaAccessibilityService.SwitchToggleOutcome.NOT_FOUND) {
            return ActionResult.Failure("Opened Display settings, but could not find Dark theme toggle")
        }
        delay(700L)

        val nowNight = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return if (nowNight == on) {
            ActionResult.Success("Dark mode turned ${if (on) "on" else "off"}")
        } else {
            ActionResult.Failure("Could not verify Dark mode turned ${if (on) "on" else "off"}")
        }
    }

    private fun readVerifiableState(context: Context, target: PanelToggleTarget): Boolean? {
        return when (target) {
            PanelToggleTarget.WIFI -> {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wm?.isWifiEnabled
            }
            PanelToggleTarget.BLUETOOTH -> {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                @Suppress("DEPRECATION")
                val adapter = bm?.adapter ?: BluetoothAdapter.getDefaultAdapter()
                try {
                    adapter?.isEnabled
                } catch (_: SecurityException) {
                    null
                }
            }
            PanelToggleTarget.LOCATION -> {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    lm?.isLocationEnabled
                } else {
                    null
                }
            }
            PanelToggleTarget.MOBILE_DATA -> {
                try {
                    Settings.Global.getInt(context.contentResolver, "mobile_data", -1)
                        .takeIf { it == 0 || it == 1 }?.let { it == 1 }
                } catch (_: Exception) {
                    null
                }
            }
            PanelToggleTarget.HOTSPOT -> null
        }
    }

    private fun buildPanelIntent(target: PanelToggleTarget): Intent {
        return when (target) {
            PanelToggleTarget.WIFI -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_WIFI)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            PanelToggleTarget.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            PanelToggleTarget.MOBILE_DATA -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
                Intent(Settings.ACTION_DATA_USAGE_SETTINGS)
            }
            PanelToggleTarget.HOTSPOT -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            PanelToggleTarget.LOCATION -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        }
    }

    fun openWriteSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openNotificationPolicySettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
