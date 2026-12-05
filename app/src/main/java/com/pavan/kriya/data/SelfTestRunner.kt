package com.pavan.kriya.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.pavan.kriya.agent.LlmManager
import com.pavan.kriya.agent.ModelStatus
import com.pavan.kriya.parser.BrightnessAction
import com.pavan.kriya.parser.CallControlAction
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.PanelToggleTarget
import com.pavan.kriya.parser.ParsedCommand
import com.pavan.kriya.parser.RedialType
import com.pavan.kriya.parser.RingerMode
import com.pavan.kriya.parser.StatusQueryType
import com.pavan.kriya.parser.VolumeAction
import com.pavan.kriya.voice.HeadsetAudioHelper
import com.pavan.kriya.voice.HeadsetSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

enum class CheckStatus {
    PASS,
    WARN,
    FAIL
}

enum class FixAction {
    PERMISSIONS,
    ACCESSIBILITY,
    NOTIFICATION_ACCESS,
    BATTERY,
    MODEL_LOAD,
    SPEECH_SETTINGS,
    TTS_SETTINGS,
    NONE
}

data class SelfTestCheck(
    val id: String,
    val title: String,
    val status: CheckStatus,
    val detail: String,
    val fixAction: FixAction = FixAction.NONE
)

data class DryRunCaseResult(
    val input: String,
    val expectedLabel: String,
    val actualLabel: String,
    val passed: Boolean
)

/**
 * Runs Phase 5.5 self-test diagnostics and 40-command in-app dry-run parser tests.
 */
object SelfTestRunner {

    fun computeOverallStatus(context: Context): String {
        val status = PermissionHelper.getStatus(context)
        if (!status.allCoreGranted || !status.accessibilityGranted) {
            return "Not ready"
        }
        var attentionCount = 0
        if (!status.notificationAccessGranted) attentionCount++
        if (!status.batteryUnrestricted) attentionCount++
        if (!status.recordAudioGranted) attentionCount++
        if (!status.writeSettingsGranted) attentionCount++
        if (!status.dndAccessGranted) attentionCount++
        if (LlmManager.getSavedModelPath(context).isNullOrBlank()) attentionCount++

        return if (attentionCount == 0) "Ready" else "Needs attention ($attentionCount)"
    }

    suspend fun runAllChecks(context: Context): List<SelfTestCheck> = withContext(Dispatchers.IO) {
        val checks = mutableListOf<SelfTestCheck>()
        val perm = PermissionHelper.getStatus(context)

        // 1. Core permissions
        val missingCore = buildList {
            if (!perm.contactsGranted) add("Contacts")
            if (!perm.phoneGranted) add("Phone")
            if (!perm.smsGranted) add("SMS")
            if (!perm.recordAudioGranted) add("Mic")
            if (!perm.overlayGranted) add("Overlay")
            if (!perm.notificationsGranted) add("Notifications")
        }
        checks += SelfTestCheck(
            id = "permissions",
            title = "Core Permissions",
            status = if (missingCore.isEmpty()) CheckStatus.PASS else CheckStatus.FAIL,
            detail = if (missingCore.isEmpty()) "All core permissions granted" else "Missing: ${missingCore.joinToString(", ")}",
            fixAction = if (missingCore.isEmpty()) FixAction.NONE else FixAction.PERMISSIONS
        )

        // 2. Accessibility Service connected
        checks += SelfTestCheck(
            id = "accessibility",
            title = "Accessibility Service",
            status = if (perm.accessibilityGranted) CheckStatus.PASS else CheckStatus.FAIL,
            detail = if (perm.accessibilityGranted) "Connected" else "Not connected",
            fixAction = if (perm.accessibilityGranted) FixAction.NONE else FixAction.ACCESSIBILITY
        )

        // 3. Notification Listener connected
        checks += SelfTestCheck(
            id = "notification_listener",
            title = "Notification Listener",
            status = if (perm.notificationAccessGranted) CheckStatus.PASS else CheckStatus.WARN,
            detail = if (perm.notificationAccessGranted) "Connected" else "Not granted (required for Phase 5.3 messages)",
            fixAction = if (perm.notificationAccessGranted) FixAction.NONE else FixAction.NOTIFICATION_ACCESS
        )

        // 4. Model file present & loads
        val savedPath = LlmManager.getSavedModelPath(context)
        val modelExists = !savedPath.isNullOrBlank() && File(savedPath).exists()
        val modelReady = LlmManager.isReady()
        checks += SelfTestCheck(
            id = "model_file",
            title = "AI Model File & Engine",
            status = when {
                modelReady -> CheckStatus.PASS
                modelExists -> CheckStatus.WARN
                else -> CheckStatus.WARN
            },
            detail = when {
                modelReady -> "Loaded (${LlmManager.currentBackendName()})"
                modelExists -> "Model file present; tap Load model on Setup"
                else -> "No .litertlm model loaded (Phase 1/5.1 still work)"
            },
            fixAction = if (modelReady) FixAction.NONE else FixAction.MODEL_LOAD
        )

        // 5. Test model reply & latency
        if (modelReady) {
            val replyRes = LlmManager.testModel(context)
            checks += SelfTestCheck(
                id = "model_reply",
                title = "AI Model Reply & Latency",
                status = if (replyRes.isSuccess) CheckStatus.PASS else CheckStatus.FAIL,
                detail = replyRes.getOrElse { it.localizedMessage ?: "Model test failed" },
                fixAction = if (replyRes.isSuccess) FixAction.NONE else FixAction.MODEL_LOAD
            )
        } else {
            checks += SelfTestCheck(
                id = "model_reply",
                title = "AI Model Reply & Latency",
                status = CheckStatus.WARN,
                detail = "Skipped (model not loaded)",
                fixAction = FixAction.MODEL_LOAD
            )
        }

        // 6. Headset / Bluetooth mic
        val audioSource = HeadsetAudioHelper.getActiveSource(context)
        checks += SelfTestCheck(
            id = "headset",
            title = "Headset / Bluetooth Mic",
            status = if (audioSource !is HeadsetSource.None) CheckStatus.PASS else CheckStatus.WARN,
            detail = audioSource.displayLabel(),
            fixAction = FixAction.NONE
        )

        // 7. TTS voices en-IN & te-IN
        val (enTts, teTts) = checkTtsLanguages(context)
        checks += SelfTestCheck(
            id = "tts_voices",
            title = "TTS Voices (en-IN & te-IN)",
            status = when {
                enTts && teTts -> CheckStatus.PASS
                enTts -> CheckStatus.WARN
                else -> CheckStatus.FAIL
            },
            detail = "en-IN=${if (enTts) "OK" else "Missing"}, te-IN=${if (teTts) "OK" else "Missing"}",
            fixAction = if (enTts && teTts) FixAction.NONE else FixAction.TTS_SETTINGS
        )

        // 8. Speech language packs
        val onDeviceSpeech = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        } else {
            SpeechRecognizer.isRecognitionAvailable(context)
        }
        checks += SelfTestCheck(
            id = "speech_pack",
            title = "On-Device Speech Recognition",
            status = if (onDeviceSpeech) CheckStatus.PASS else CheckStatus.WARN,
            detail = if (onDeviceSpeech) "Available (download te-IN / en-IN packs in Speech settings)" else "Unavailable",
            fixAction = if (onDeviceSpeech) FixAction.NONE else FixAction.SPEECH_SETTINGS
        )

        // 9. Battery optimization
        checks += SelfTestCheck(
            id = "battery",
            title = "Battery Optimization",
            status = if (perm.batteryUnrestricted) CheckStatus.PASS else CheckStatus.WARN,
            detail = if (perm.batteryUnrestricted) "Unrestricted" else "Optimized (bubble may be killed)",
            fixAction = if (perm.batteryUnrestricted) FixAction.NONE else FixAction.BATTERY
        )

        // 10. Free storage
        val stat = StatFs(Environment.getDataDirectory().path)
        val availGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        checks += SelfTestCheck(
            id = "storage",
            title = "Free Storage",
            status = when {
                availGb >= 3.0 -> CheckStatus.PASS
                availGb >= 1.0 -> CheckStatus.WARN
                else -> CheckStatus.FAIL
            },
            detail = String.format(Locale.getDefault(), "%.1f GB free", availGb)
        )

        // 11. SIM info
        val sims = SimHelper.getActiveSims(context)
        checks += SelfTestCheck(
            id = "sim_info",
            title = "SIM Info",
            status = if (sims.isNotEmpty()) CheckStatus.PASS else CheckStatus.WARN,
            detail = if (sims.isNotEmpty()) sims.joinToString(", ") { it.label() } else "No active SIMs or READ_PHONE_STATE missing"
        )

        // 12. Database health
        val dbOk = runCatching {
            val db = KriyaDatabase.getInstance(context)
            db.openHelper.readableDatabase.isOpen
        }.getOrDefault(false)
        checks += SelfTestCheck(
            id = "db_health",
            title = "Room Database Health",
            status = if (dbOk) CheckStatus.PASS else CheckStatus.FAIL,
            detail = if (dbOk) "kriya.db open & healthy (v6)" else "Database error"
        )

        // 13. Installed app count
        val appCount = AppResolver(context).getInstalledAppNames(300).size
        checks += SelfTestCheck(
            id = "app_count",
            title = "Installed Apps Visible",
            status = if (appCount > 0) CheckStatus.PASS else CheckStatus.WARN,
            detail = "$appCount launcher apps indexed"
        )

        // 14. No INTERNET permission
        val hasInternet = runCatching {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_PERMISSIONS
            )
            info.requestedPermissions?.any { it == Manifest.permission.INTERNET } == true
        }.getOrDefault(true)
        checks += SelfTestCheck(
            id = "no_internet",
            title = "Offline Privacy (No INTERNET)",
            status = if (!hasInternet) CheckStatus.PASS else CheckStatus.FAIL,
            detail = if (!hasInternet) "Verified: no INTERNET permission in manifest" else "INTERNET permission present!"
        )

        checks
    }

    private suspend fun checkTtsLanguages(context: Context): Pair<Boolean, Boolean> {
        val deferred = CompletableDeferred<Pair<Boolean, Boolean>>()
        var ttsRef: TextToSpeech? = null
        ttsRef = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val enOk = (ttsRef?.isLanguageAvailable(Locale("en", "IN")) ?: -1) >= TextToSpeech.LANG_AVAILABLE
                val teOk = (ttsRef?.isLanguageAvailable(Locale("te", "IN")) ?: -1) >= TextToSpeech.LANG_AVAILABLE
                deferred.complete(enOk to teOk)
            } else {
                deferred.complete(false to false)
            }
            runCatching { ttsRef?.shutdown() }
        }
        return withTimeoutOrNull(3_000L) { deferred.await() } ?: (false to false)
    }

    fun runDryRunParserSuite(): List<DryRunCaseResult> {
        val knownApps = setOf("youtube", "spotify", "whatsapp", "settings", "camera", "youtube music")
        val cases = listOf(
            "set alarm 6am" to ParsedCommand.SetAlarm(6, 0),
            "wake me at 6:30 pm" to ParsedCommand.SetAlarm(18, 30),
            "call amma" to ParsedCommand.CallContact("amma"),
            "call amma from sim 2" to ParsedCommand.CallContact("amma", "sim 2"),
            "redial" to ParsedCommand.Redial(RedialType.LAST_CALL),
            "call back" to ParsedCommand.Redial(RedialType.LAST_CALL),
            "speaker on" to ParsedCommand.CallControl(CallControlAction.SPEAKER_ON),
            "end call" to ParsedCommand.CallControl(CallControlAction.END_CALL),
            "sms Ravi on my way" to ParsedCommand.SendSms("Ravi", "on my way"),
            "WhatsApp Ravi hi" to ParsedCommand.SendWhatsApp("Ravi", "hi"),
            "open youtube" to ParsedCommand.OpenApp("youtube"),
            "open spotify" to ParsedCommand.OpenApp("spotify"),
            "flashlight on" to ParsedCommand.Flashlight(true),
            "torch off" to ParsedCommand.Flashlight(false),
            "volume up" to ParsedCommand.Volume(VolumeAction.UP),
            "set volume to 60%" to ParsedCommand.Volume(VolumeAction.SET_PERCENT, 60),
            "mute volume" to ParsedCommand.Volume(VolumeAction.MUTE),
            "silent mode" to ParsedCommand.Ringer(RingerMode.SILENT),
            "vibrate mode" to ParsedCommand.Ringer(RingerMode.VIBRATE),
            "brightness 75%" to ParsedCommand.Brightness(BrightnessAction.SET_PERCENT, 75),
            "auto brightness" to ParsedCommand.Brightness(BrightnessAction.AUTO),
            "do not disturb on" to ParsedCommand.DoNotDisturb(true),
            "wifi on" to ParsedCommand.PanelToggle(PanelToggleTarget.WIFI, true),
            "bluetooth off" to ParsedCommand.PanelToggle(PanelToggleTarget.BLUETOOTH, false),
            "mobile data on" to ParsedCommand.PanelToggle(PanelToggleTarget.MOBILE_DATA, true),
            "hotspot off" to ParsedCommand.PanelToggle(PanelToggleTarget.HOTSPOT, false),
            "location on" to ParsedCommand.PanelToggle(PanelToggleTarget.LOCATION, true),
            "lock rotation" to ParsedCommand.RotationLock(true),
            "screen timeout 1 minute" to ParsedCommand.ScreenTimeout(60),
            "dark mode on" to ParsedCommand.DarkMode(true),
            "battery level" to ParsedCommand.StatusQuery(StatusQueryType.BATTERY),
            "is wifi on?" to ParsedCommand.StatusQuery(StatusQueryType.WIFI),
            "what time is it" to ParsedCommand.StatusQuery(StatusQueryType.TIME),
            "storage left" to ParsedCommand.StatusQuery(StatusQueryType.STORAGE),
            "అమ్మకు కాల్ చేయి" to ParsedCommand.CallContact("amma"),
            "amma ki call cheyyi" to ParsedCommand.CallContact("amma"),
            "టార్చ్ ఆన్ చెయ్యి" to ParsedCommand.Flashlight(true),
            "వాల్యూమ్ పెంచు" to ParsedCommand.Volume(VolumeAction.UP),
            "6 గంటలకు అలారం పెట్టు" to ParsedCommand.SetAlarm(6, 0),
            "read my new messages" to ParsedCommand.ReadMessages(null)
        )

        return cases.map { (input, expected) ->
            val actual = CommandParser.parse(input) { it.lowercase() in knownApps }
            DryRunCaseResult(
                input = input,
                expectedLabel = expected::class.simpleName ?: expected.toString(),
                actualLabel = actual::class.simpleName ?: actual.toString(),
                passed = actual == expected
            )
        }
    }
}
