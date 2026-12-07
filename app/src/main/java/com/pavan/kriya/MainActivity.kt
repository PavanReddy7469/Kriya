package com.pavan.kriya

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pavan.kriya.actions.ActionExecutor
import com.pavan.kriya.actions.ActionResult
import com.pavan.kriya.actions.ChoiceOption
import com.pavan.kriya.actions.ExecutionOutcome
import com.pavan.kriya.actions.PendingConfirmation
import com.pavan.kriya.actions.PhoneControlActions
import com.pavan.kriya.actions.SimChoice
import com.pavan.kriya.agent.LlmManager
import com.pavan.kriya.agent.ModelStatus
import com.pavan.kriya.data.ActivityRecord
import com.pavan.kriya.data.ActivityStep
import com.pavan.kriya.data.ActivityTracker
import com.pavan.kriya.data.AutomationEntity
import com.pavan.kriya.data.AutomationRepository
import com.pavan.kriya.data.AutomationRunner
import com.pavan.kriya.data.BackupRestoreManager
import com.pavan.kriya.data.CheckStatus
import com.pavan.kriya.data.CrashLogger
import com.pavan.kriya.data.DryRunCaseResult
import com.pavan.kriya.data.FixAction
import com.pavan.kriya.data.MemoryRepository
import com.pavan.kriya.data.MemoryTeachResult
import com.pavan.kriya.data.PermissionHelper
import com.pavan.kriya.data.RoutineEntity
import com.pavan.kriya.data.RoutineRepository
import com.pavan.kriya.data.SafetyLogRepository
import com.pavan.kriya.data.SelfTestCheck
import com.pavan.kriya.data.SelfTestRunner
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.data.SimHelper
import com.pavan.kriya.data.SkillRepository
import com.pavan.kriya.data.StatsTracker
import com.pavan.kriya.data.SuggestionRepository
import com.pavan.kriya.data.TaskHistoryRepository
import com.pavan.kriya.data.TaskPatternEntity
import com.pavan.kriya.data.TriggerType
import com.pavan.kriya.messages.MessageMemoryStore
import com.pavan.kriya.parser.TeluguNormalizer
import com.pavan.kriya.safety.KriyaAccessibilityState
import com.pavan.kriya.safety.KriyaPauseManager
import com.pavan.kriya.safety.PauseResumeOutcome
import com.pavan.kriya.safety.SafetyGuardrails
import com.pavan.kriya.service.BubbleService
import com.pavan.kriya.service.RoutineScheduler
import com.pavan.kriya.ui.UiPrefs
import com.pavan.kriya.ui.UiStrings
import com.pavan.kriya.ui.components.OrbState
import com.pavan.kriya.ui.screens.AutomationBuilderDialog
import com.pavan.kriya.ui.screens.FriendlyEmptyState
import com.pavan.kriya.ui.screens.HomeScreen
import com.pavan.kriya.ui.screens.OnboardingScreen
import com.pavan.kriya.ui.screens.OnboardingStep
import com.pavan.kriya.ui.screens.SetupCheckItem
import com.pavan.kriya.ui.screens.SetupStatusScreen
import com.pavan.kriya.ui.screens.SwipeableListItemCard
import com.pavan.kriya.ui.theme.KriyaColors
import com.pavan.kriya.ui.theme.KriyaTheme
import com.pavan.kriya.voice.HeadsetAudioHelper
import com.pavan.kriya.voice.HeadsetSource
import com.pavan.kriya.voice.WakeWordService
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TeluguNormalizer.init(applicationContext)
        setContent {
            val ctx = LocalContext.current
            var darkTheme by remember { mutableStateOf(UiPrefs.isDarkTheme(ctx)) }
            KriyaTheme(darkTheme = darkTheme) {
                KriyaSetupScreen(
                    darkTheme = darkTheme,
                    onDarkThemeChange = {
                        darkTheme = it
                        UiPrefs.setDarkTheme(ctx, it)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KriyaSetupScreen(
    darkTheme: Boolean = true,
    onDarkThemeChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var userName by remember { mutableStateOf(UiPrefs.getUserName(context)) }
    var reduceAnimations by remember { mutableStateOf(UiPrefs.isReduceAnimations(context)) }
    var uiLanguage by remember { mutableStateOf(UiPrefs.getUiLanguage(context)) }
    var onboardingDone by remember { mutableStateOf(UiPrefs.isOnboardingDone(context)) }
    var developerMode by remember { mutableStateOf(UiPrefs.isDeveloperMode(context)) }
    var lastUsedRoutine by remember { mutableStateOf(UiPrefs.getLastUsedRoutine(context)) }
    var showConfetti by remember { mutableStateOf(false) }
    var isAppForeground by remember { mutableStateOf(true) }
    var isScreenOn by remember { mutableStateOf(true) }
    val strings = remember(uiLanguage) { UiStrings.forLang(uiLanguage) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(PermissionHelper.getStatus(context)) }
    var bubbleRunning by remember { mutableStateOf(BubbleService.isRunning) }

    var commandInput by remember { mutableStateOf("") }
    var commandFeedback by remember { mutableStateOf<String?>(null) }
    var pendingConfirmation by remember { mutableStateOf<PendingConfirmation?>(null) }
    var pendingSimChoice by remember { mutableStateOf<Pair<String, List<SimChoice>>?>(null) }
    var pendingChoice by remember { mutableStateOf<Pair<String, List<ChoiceOption>>?>(null) }

    var activeSims by remember { mutableStateOf(SimHelper.getActiveSims(context)) }
    var savedDefaultSimId by remember { mutableStateOf(SimHelper.getSavedDefaultSimId(context)) }
    var savedDefaultCallSimId by remember { mutableStateOf(SimHelper.getSavedDefaultCallSimId(context)) }

    var startOnBoot by remember { mutableStateOf(SettingsStore.isStartOnBoot(context)) }
    var bubbleOpacity by remember { mutableFloatStateOf(SettingsStore.getBubbleIdleOpacity(context)) }
    var speakResponses by remember { mutableStateOf(SettingsStore.isSpeakResponses(context)) }
    var voiceLanguage by remember { mutableStateOf(SettingsStore.getVoiceLanguage(context)) }
    var commandLanguage by remember { mutableStateOf(SettingsStore.getCommandLanguage(context)) }
    var spokenReplyLanguage by remember { mutableStateOf(SettingsStore.getSpokenReplyLanguage(context)) }
    var readMessagesHeadsetOnly by remember { mutableStateOf(SettingsStore.isReadMessagesHeadsetOnly(context)) }
    var msgWhatsApp by remember { mutableStateOf(SettingsStore.isMessageAppEnabled(context, "WhatsApp")) }
    var msgWhatsAppBiz by remember { mutableStateOf(SettingsStore.isMessageAppEnabled(context, "WhatsApp Business")) }
    var msgTelegram by remember { mutableStateOf(SettingsStore.isMessageAppEnabled(context, "Telegram")) }
    var msgSms by remember { mutableStateOf(SettingsStore.isMessageAppEnabled(context, "Messages")) }
    var privacyLockEnabled by remember { mutableStateOf(SettingsStore.isPrivacyLockEnabled(context)) }
    var privacyUnlocked by remember { mutableStateOf(!SettingsStore.isPrivacyLockEnabled(context)) }
    var maxMsgsPerHour by remember { mutableIntStateOf(SettingsStore.getMaxMessagesPerHour(context)) }
    var maxCallsPerHour by remember { mutableIntStateOf(SettingsStore.getMaxCallsPerHour(context)) }
    var autoPauseBlocked by remember { mutableStateOf(SettingsStore.isAutoPauseOnBlockedApp(context)) }
    var kriyaPauseState by remember { mutableStateOf(KriyaPauseManager.getState(context)) }
    var hasWriteSecure by remember { mutableStateOf(KriyaPauseManager.hasWriteSecureSettings(context)) }
    var wakeWordEnabled by remember { mutableStateOf(SettingsStore.isWakeWordEnabled(context)) }
    var wakeWordOverBt by remember { mutableStateOf(SettingsStore.isWakeWordOverBluetooth(context)) }
    var listenHeadsetOnly by remember { mutableStateOf(SettingsStore.isListenHeadsetOnly(context)) }
    var wakeSensitivity by remember { mutableStateOf(SettingsStore.getWakeSensitivity(context)) }
    var autoStopScreenOff30Min by remember { mutableStateOf(SettingsStore.isAutoStopScreenOff30Min(context)) }
    var listeningTimeTodayMs by remember { mutableLongStateOf(SettingsStore.getListeningTimeTodayMs(context)) }
    var activeAudioSourceLabel by remember { mutableStateOf(HeadsetAudioHelper.getActiveSourceLabel(context)) }
    var wakeWordRunning by remember { mutableStateOf(WakeWordService.isRunning) }
    var bluetoothGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        )
    }

    val modelStatus by LlmManager.status.collectAsState()
    var savedModelPath by remember { mutableStateOf(LlmManager.getSavedModelPath(context)) }
    var speculativeDecoding by remember {
        mutableStateOf(LlmManager.isSpeculativeDecodingEnabled(context))
    }
    var modelTestResult by remember { mutableStateOf<String?>(null) }
    var isTestingModel by remember { mutableStateOf(false) }

    var showSkillsDialog by remember { mutableStateOf(false) }
    var showCrashLogsDialog by remember { mutableStateOf(false) }
    var showPhoneControlsDialog by remember { mutableStateOf(false) }
    var showSafetyLogDialog by remember { mutableStateOf(false) }
    var showBlocklistDialog by remember { mutableStateOf(false) }
    var showPermissionsAuditDialog by remember { mutableStateOf(false) }
    var showWizardDialog by remember { mutableStateOf(false) }
    var showSelfTestDialog by remember { mutableStateOf(false) }
    var showDryRunDialog by remember { mutableStateOf(false) }
    var showSetupStatusDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showAdvancedDialog by remember { mutableStateOf(false) }
    var selfTestChecks by remember { mutableStateOf<List<SelfTestCheck>>(emptyList()) }
    var isRunningSelfTest by remember { mutableStateOf(false) }
    var dryRunResults by remember { mutableStateOf<List<DryRunCaseResult>>(emptyList()) }
    var backupStatusMsg by remember { mutableStateOf<String?>(null) }
    var crashLogs by remember { mutableStateOf(CrashLogger.getRecentCrashes(context)) }

    val overallStatus = SelfTestRunner.computeOverallStatus(context)
    val coroutineScope = rememberCoroutineScope()

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val res = BackupRestoreManager.exportToUri(context, uri)
                backupStatusMsg = res.getOrElse { "Export failed: ${it.localizedMessage}" }
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val res = BackupRestoreManager.importFromUri(context, uri)
                backupStatusMsg = res.getOrElse { "Import failed: ${it.localizedMessage}" }
            }
        }
    }

    val skillRepo = remember { SkillRepository(context.applicationContext) }
    val savedSkills by skillRepo.observeAll().collectAsState(initial = emptyList())
    val safetyLogRepo = remember { SafetyLogRepository(context.applicationContext) }
    val safetyLogs by safetyLogRepo.observeAll().collectAsState(initial = emptyList())
    val activityRecords by ActivityTracker.records.collectAsState()

    val hasInternetPermission = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_PERMISSIONS
            )
            info.requestedPermissions?.any { it == Manifest.permission.INTERNET } == true
        }.getOrDefault(false)
    }

    fun requirePrivacyUnlock(onUnlocked: () -> Unit) {
        if (!privacyLockEnabled || privacyUnlocked) {
            onUnlocked()
            return
        }
        val activity = context as? FragmentActivity
        if (activity == null) {
            onUnlocked()
            return
        }
        val bm = BiometricManager.from(context)
        val canAuth = bm.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            privacyUnlocked = true
            onUnlocked()
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    privacyUnlocked = true
                    onUnlocked()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    Toast.makeText(context, "Unlock cancelled: $errString", Toast.LENGTH_SHORT).show()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Kriya")
            .setSubtitle("Authenticate to view private screens")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }

    LaunchedEffect(selectedTab, showSafetyLogDialog, showSkillsDialog) {
        val act = context as? android.app.Activity ?: return@LaunchedEffect
        val sensitiveVisible = selectedTab in setOf(1, 3, 4) || showSafetyLogDialog || showSkillsDialog
        if (sensitiveVisible) {
            act.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            act.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    val historyRepo = remember { TaskHistoryRepository(context.applicationContext) }
    val historyItems by historyRepo.observeRecent().collectAsState(initial = emptyList())
    val memoryRepo = remember { MemoryRepository(context.applicationContext) }
    val favorites by memoryRepo.observeFavorites().collectAsState(initial = emptyList())
    val facts by memoryRepo.observeFacts().collectAsState(initial = emptyList())
    val aliases by memoryRepo.observeAliases().collectAsState(initial = emptyList())
    val routineRepo = remember { RoutineRepository(context.applicationContext) }
    val routines by routineRepo.observeAll().collectAsState(initial = emptyList())
    val automationRepo = remember { AutomationRepository(context.applicationContext) }
    val automations by automationRepo.observeAll().collectAsState(initial = emptyList())
    val suggestionRepo = remember { SuggestionRepository(context.applicationContext) }

    var editingRoutine by remember { mutableStateOf<RoutineEntity?>(null) }
    var editingAutomation by remember { mutableStateOf<AutomationEntity?>(null) }
    var showAutomationBuilder by remember { mutableStateOf(false) }
    var automationsGlobalPaused by remember { mutableStateOf(SettingsStore.isAutomationsGlobalPaused(context)) }
    var suggestionsEnabled by remember { mutableStateOf(SettingsStore.isSuggestionsEnabled(context)) }
    var pendingSuggestion by remember { mutableStateOf<TaskPatternEntity?>(null) }
    var showStatsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        routineRepo.ensureStarterRoutines()
        pendingSuggestion = suggestionRepo.getPendingSuggestion()
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val copied = LlmManager.copyModelFromUri(context, uri) { }
                if (copied.isSuccess) {
                    savedModelPath = LlmManager.getSavedModelPath(context)
                    LlmManager.loadModel(context)
                }
            }
        }
    }

    val actionExecutor = remember { ActionExecutor(context.applicationContext) }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        status = PermissionHelper.getStatus(context)
        activeSims = SimHelper.getActiveSims(context)
        bluetoothGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        activeAudioSourceLabel = HeadsetAudioHelper.getActiveSourceLabel(context)
    }

    fun handleFixAction(fix: FixAction) {
        when (fix) {
            FixAction.PERMISSIONS -> {
                runtimePermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_CONTACTS,
                        Manifest.permission.CALL_PHONE,
                        Manifest.permission.SEND_SMS,
                        Manifest.permission.RECORD_AUDIO
                    )
                )
            }
            FixAction.ACCESSIBILITY -> context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            FixAction.NOTIFICATION_ACCESS -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            FixAction.BATTERY -> context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            FixAction.MODEL_LOAD -> {
                showWizardDialog = false
                showSelfTestDialog = false
                selectedTab = 0
                Toast.makeText(context, "Select your .litertlm model in the AI Model section", Toast.LENGTH_SHORT).show()
            }
            FixAction.SPEECH_SETTINGS -> context.startActivity(Intent(Settings.ACTION_LOCALE_SETTINGS))
            FixAction.TTS_SETTINGS -> context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            FixAction.NONE -> Unit
        }
    }

    DisposableEffect(context) {
        val cb = HeadsetAudioHelper.registerHeadsetCallback(context) {
            activeAudioSourceLabel = HeadsetAudioHelper.getActiveSourceLabel(context)
        }
        onDispose {
            cb?.let {
                (context.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager)
                    ?.unregisterAudioDeviceCallback(it)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isAppForeground = true
                status = PermissionHelper.getStatus(context)
                bubbleRunning = BubbleService.isRunning
                wakeWordRunning = WakeWordService.isRunning
                listeningTimeTodayMs = SettingsStore.getListeningTimeTodayMs(context)
                activeAudioSourceLabel = HeadsetAudioHelper.getActiveSourceLabel(context)
                bluetoothGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                kriyaPauseState = KriyaPauseManager.getState(context)
                hasWriteSecure = KriyaPauseManager.hasWriteSecureSettings(context)
                activeSims = SimHelper.getActiveSims(context)
                savedDefaultSimId = SimHelper.getSavedDefaultSimId(context)
                savedDefaultCallSimId = SimHelper.getSavedDefaultCallSimId(context)
                crashLogs = CrashLogger.getRecentCrashes(context)
            } else if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                isAppForeground = false
            }
        }
        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: Intent?) {
                when (i?.action) {
                    Intent.ACTION_SCREEN_OFF -> isScreenOn = false
                    Intent.ACTION_SCREEN_ON -> isScreenOn = true
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(screenReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(screenReceiver, filter)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(screenReceiver) }
        }
    }

    pendingChoice?.let { (summary, options) ->
        AlertDialog(
            onDismissRequest = { pendingChoice = null },
            title = { Text("Select Option") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(summary)
                    options.forEach { option ->
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                pendingChoice = null
                                when (val next = option.nextOutcome()) {
                                    is ExecutionOutcome.Executed -> {
                                        commandFeedback = when (val res = next.result) {
                                            is ActionResult.Success -> res.message
                                            is ActionResult.Failure -> res.reason
                                        }
                                    }
                                    is ExecutionOutcome.NeedsConfirmation -> pendingConfirmation = next.pending
                                    is ExecutionOutcome.NeedsSimChoice -> pendingSimChoice = next.summary to next.options
                                    is ExecutionOutcome.NeedsChoice -> pendingChoice = next.summary to next.options
                                    is ExecutionOutcome.AsyncTask -> {
                                        commandFeedback = next.initialMessage
                                        coroutineScope.launch {
                                            commandFeedback = when (val res = next.run()) {
                                                is ActionResult.Success -> res.message
                                                is ActionResult.Failure -> res.reason
                                            }
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(option.label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    pendingChoice = null
                    commandFeedback = "Action cancelled."
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingSimChoice?.let { (summary, options) ->
        AlertDialog(
            onDismissRequest = { pendingSimChoice = null },
            title = { Text("Choose SIM") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(summary)
                    options.forEach { option ->
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val result = option.execute()
                                commandFeedback = when (result) {
                                    is ActionResult.Success -> result.message
                                    is ActionResult.Failure -> result.reason
                                }
                                pendingSimChoice = null
                            }
                        ) {
                            Text(option.label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    pendingSimChoice = null
                    commandFeedback = "Action cancelled."
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingConfirmation = null },
            title = { Text("Confirm Action") },
            text = { Text(pending.summary) },
            confirmButton = {
                Button(onClick = {
                    val result = pending.execute()
                    commandFeedback = when (result) {
                        is ActionResult.Success -> result.message
                        is ActionResult.Failure -> result.reason
                    }
                    pendingConfirmation = null
                }) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingConfirmation = null
                    commandFeedback = "Action cancelled."
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSkillsDialog) {
        AlertDialog(
            onDismissRequest = { showSkillsDialog = false },
            title = { Text("Saved Skills (${savedSkills.size})") },
            text = {
                if (savedSkills.isEmpty()) {
                    Text("No saved skills yet. Complete an AI task or use Teach Kriya in the bubble.")
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        savedSkills.forEach { skill ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${skill.appLabel}: ${skill.pattern}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = skill.stepsScript,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = {
                                        coroutineScope.launch {
                                            skillRepo.deleteSkill(skill.id)
                                        }
                                    }) {
                                        Text("Delete", color = Color(0xFFDC2626))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSkillsDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    if (showPhoneControlsDialog) {
        val controlGroups = listOf(
            "Instant Hardware & Audio" to listOf(
                "flashlight on / off",
                "volume up / down / 60% / mute / unmute",
                "ringer silent / vibrate / normal"
            ),
            "System Settings (needs Modify Settings)" to listOf(
                "brightness 70% / up / down / auto",
                "rotation lock on / off",
                "screen timeout 1 minute / 30 seconds"
            ),
            "Do Not Disturb (needs DND Access)" to listOf(
                "do not disturb on / off"
            ),
            "Panels & Verified Toggles (needs Accessibility)" to listOf(
                "wifi on / off",
                "bluetooth on / off",
                "mobile data on / off",
                "hotspot on / off",
                "location on / off",
                "dark mode on / off"
            ),
            "Status Questions (Toast & Speech)" to listOf(
                "battery level",
                "is wifi on?",
                "what time is it",
                "storage left"
            )
        )
        AlertDialog(
            onDismissRequest = { showPhoneControlsDialog = false },
            title = { Text("Phone Controls") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PermissionRow(
                        title = "Modify System Settings",
                        subtitle = "Brightness, rotation lock, screen timeout",
                        granted = status.writeSettingsGranted,
                        onGrantClick = { PhoneControlActions.openWriteSettings(context) }
                    )
                    PermissionRow(
                        title = "Do Not Disturb Access",
                        subtitle = "DND & Silent ringer mode",
                        granted = status.dndAccessGranted,
                        onGrantClick = { PhoneControlActions.openNotificationPolicySettings(context) }
                    )
                    PermissionRow(
                        title = "Accessibility Service",
                        subtitle = "Verified Wi-Fi/BT/Data/Hotspot/Location toggles",
                        granted = status.accessibilityGranted,
                        onGrantClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    )
                    controlGroups.forEach { (groupTitle, items) ->
                        Text(groupTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        items.forEach { cmd ->
                            Text("â€¢ $cmd", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPhoneControlsDialog = false }) { Text("Close") }
            }
        )
    }

    if (showWizardDialog) {
        val wizardSteps = listOf(
            Triple("1. Core Permissions", status.allCoreGranted && status.recordAudioGranted, FixAction.PERMISSIONS),
            Triple("2. Accessibility Service", status.accessibilityGranted, FixAction.ACCESSIBILITY),
            Triple("3. Notification Access", status.notificationAccessGranted, FixAction.NOTIFICATION_ACCESS),
            Triple("4. Battery Unrestricted", status.batteryUnrestricted, FixAction.BATTERY),
            Triple("5. On-Device AI Model", !savedModelPath.isNullOrBlank(), FixAction.MODEL_LOAD),
            Triple("6. Headset / BT Mic", HeadsetAudioHelper.getActiveSource(context) !is HeadsetSource.None, FixAction.NONE),
            Triple("7. Telugu Speech Pack", true, FixAction.SPEECH_SETTINGS)
        )
        val completedCount = wizardSteps.count { it.second }
        AlertDialog(
            onDismissRequest = { showWizardDialog = false },
            title = { Text("First-Run Wizard ($completedCount/${wizardSteps.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { completedCount.toFloat() / wizardSteps.size.toFloat() },
                        modifier = Modifier.fillMaxWidth()
                    )
                    wizardSteps.forEach { (title, done, fix) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (done) "Ready" else "Needs setup",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (done) Color(0xFF16A34A) else Color(0xFFD97706)
                                )
                            }
                            if (!done && fix != FixAction.NONE) {
                                OutlinedButton(onClick = { handleFixAction(fix) }) {
                                    Text("Fix")
                                }
                            } else if (fix == FixAction.SPEECH_SETTINGS) {
                                TextButton(onClick = { handleFixAction(fix) }) { Text("Packs") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWizardDialog = false }) { Text("Done") }
            }
        )
    }

    if (showSelfTestDialog) {
        AlertDialog(
            onDismissRequest = { showSelfTestDialog = false },
            title = { Text("Self-Test Diagnostics") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isRunningSelfTest,
                        onClick = {
                            isRunningSelfTest = true
                            coroutineScope.launch {
                                selfTestChecks = SelfTestRunner.runAllChecks(context)
                                isRunningSelfTest = false
                            }
                        }
                    ) {
                        Text(if (isRunningSelfTest) "Running checksâ€¦" else "Run all checks")
                    }
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        selfTestChecks.forEach { chk ->
                            val badgeColor = when (chk.status) {
                                CheckStatus.PASS -> Color(0xFF16A34A)
                                CheckStatus.WARN -> Color(0xFFD97706)
                                CheckStatus.FAIL -> Color(0xFFDC2626)
                            }
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${chk.status.name}: ${chk.title}", color = badgeColor, fontWeight = FontWeight.SemiBold)
                                        Text(chk.detail, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (chk.fixAction != FixAction.NONE && chk.status != CheckStatus.PASS) {
                                        TextButton(onClick = { handleFixAction(chk.fixAction) }) {
                                            Text("Fix")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSelfTestDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDryRunDialog) {
        val passedCount = dryRunResults.count { it.passed }
        AlertDialog(
            onDismissRequest = { showDryRunDialog = false },
            title = { Text("Dry-Run Parser Tests ($passedCount/${dryRunResults.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    dryRunResults.forEach { r ->
                        Text(
                            text = "${if (r.passed) "PASS" else "FAIL"}: \"${r.input}\" -> ${r.actualLabel}",
                            color = if (r.passed) Color(0xFF16A34A) else Color(0xFFDC2626),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDryRunDialog = false }) { Text("Close") }
            }
        )
    }

    if (showSafetyLogDialog) {
        var filterTier by remember { mutableStateOf("ALL") }
        val filtered = if (filterTier == "ALL") safetyLogs else safetyLogs.filter { it.riskTier == filterTier }
        AlertDialog(
            onDismissRequest = { showSafetyLogDialog = false },
            title = { Text("Safety Log (${filtered.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("ALL", "LOW", "MEDIUM", "HIGH", "BLOCKED").forEach { tier ->
                            if (filterTier == tier) {
                                Button(onClick = { }) { Text(tier) }
                            } else {
                                OutlinedButton(onClick = { filterTier = tier }) { Text(tier) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            coroutineScope.launch {
                                val file = safetyLogRepo.exportToTextFile()
                                Toast.makeText(context, "Exported: ${file.name}", Toast.LENGTH_LONG).show()
                            }
                        }) { Text("Export") }
                        OutlinedButton(onClick = {
                            coroutineScope.launch { safetyLogRepo.clearAll() }
                        }) { Text("Clear log") }
                    }
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (filtered.isEmpty()) {
                            Text("No safety log entries.")
                        } else {
                            filtered.take(50).forEach { entry ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text("${entry.riskTier} â€¢ ${entry.appName} (${entry.stepsCount} steps)", fontWeight = FontWeight.SemiBold)
                                        Text(entry.taskText, style = MaterialTheme.typography.bodySmall)
                                        Text(entry.outcome, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSafetyLogDialog = false }) { Text("Close") }
            }
        )
    }

    if (showBlocklistDialog) {
        var newBlockEntry by remember { mutableStateOf("") }
        var blockEntries by remember { mutableStateOf(SafetyGuardrails.getEffectiveBlockedEntries(context)) }
        AlertDialog(
            onDismissRequest = { showBlocklistDialog = false },
            title = { Text("Blocked Apps & Keywords") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = newBlockEntry,
                            onValueChange = { newBlockEntry = it },
                            label = { Text("Package or keyword") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            if (newBlockEntry.isNotBlank()) {
                                SettingsStore.addBlockedApp(context, newBlockEntry)
                                newBlockEntry = ""
                                blockEntries = SafetyGuardrails.getEffectiveBlockedEntries(context)
                            }
                        }) { Text("Add") }
                    }
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        blockEntries.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(entry, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    SettingsStore.removeBlockedApp(context, entry)
                                    blockEntries = SafetyGuardrails.getEffectiveBlockedEntries(context)
                                }) { Text("Remove", color = Color(0xFFDC2626)) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBlocklistDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPermissionsAuditDialog) {
        val appDetailsIntent = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            )
        }
        val auditItems = listOf(
            Triple("Accessibility Service", "Reads screen text & taps controls when you run a task", status.accessibilityGranted to {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }),
            Triple("Notification Access", "Reads WhatsApp/Telegram/SMS notifications by voice (RAM only)", status.notificationAccessGranted to {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }),
            Triple("Contacts", "Resolves names & aliases for calls and messages", status.contactsGranted to appDetailsIntent),
            Triple("SMS", "Sends text messages after your confirmation", status.smsGranted to appDetailsIntent),
            Triple("Phone / Call", "Places calls & controls speaker/mute after confirmation", status.phoneGranted to appDetailsIntent),
            Triple("Microphone", "Offline voice commands via headset mic", status.recordAudioGranted to appDetailsIntent),
            Triple("Display Over Other Apps", "Shows the floating Kriya bubble & plan previews", status.overlayGranted to {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            }),
            Triple("Secure Settings (Pause/Resume)", "Allows Pause Kriya & Resume Kriya to toggle Accessibility cleanly for banking/UPI apps (grant via ADB)", hasWriteSecure to {
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("ADB Command", KriyaPauseManager.ADB_GRANT_CMD))
                Toast.makeText(context, "Copied ADB command to clipboard", Toast.LENGTH_SHORT).show()
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
        )
        AlertDialog(
            onDismissRequest = { showPermissionsAuditDialog = false },
            title = { Text("Permissions Audit") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    auditItems.forEach { (name, reason, pair) ->
                        val (granted, openSettings) = pair
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (granted) "Granted" else "Off",
                                        color = if (granted) Color(0xFF16A34A) else Color(0xFFDC2626),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Text(reason, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = openSettings) {
                                    Text("Manage / Revoke in Settings")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPermissionsAuditDialog = false }) { Text("Close") }
            }
        )
    }

    if (showCrashLogsDialog) {
        AlertDialog(
            onDismissRequest = { showCrashLogsDialog = false },
            title = { Text("Crash Logs (Last 5)") },
            text = {
                if (crashLogs.isEmpty()) {
                    Text("No crashes recorded.")
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        crashLogs.forEach { logEntry ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = logEntry.trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCrashLogsDialog = false }) {
                    Text("Close")
                }
            },
            dismissButton = {
                if (crashLogs.isNotEmpty()) {
                    TextButton(onClick = {
                        CrashLogger.clearCrashes(context)
                        crashLogs = emptyList()
                    }) {
                        Text("Clear")
                    }
                }
            }
        )
    }

    editingRoutine?.let { routine ->
        var rName by remember(routine.id) { mutableStateOf(routine.name) }
        var rSteps by remember(routine.id) { mutableStateOf(routine.stepList()) }
        var newStepText by remember(routine.id) { mutableStateOf("") }
        var schedTimeText by remember(routine.id) {
            mutableStateOf(
                if (routine.scheduleHour != null && routine.scheduleMinute != null) {
                    "%02d:%02d".format(routine.scheduleHour, routine.scheduleMinute)
                } else {
                    ""
                }
            )
        }

        AlertDialog(
            onDismissRequest = { editingRoutine = null },
            title = { Text("Edit Routine") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = rName,
                        onValueChange = { rName = it },
                        label = { Text("Routine name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = schedTimeText,
                        onValueChange = { schedTimeText = it },
                        label = { Text("Daily reminder (HH:MM, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Steps (${rSteps.size}):", style = MaterialTheme.typography.labelLarge)
                    rSteps.forEachIndexed { idx, step ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}. $step",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (idx > 0) {
                                TextButton(onClick = {
                                    val mutable = rSteps.toMutableList()
                                    val tmp = mutable[idx - 1]
                                    mutable[idx - 1] = mutable[idx]
                                    mutable[idx] = tmp
                                    rSteps = mutable
                                }) { Text("â†‘") }
                            }
                            if (idx < rSteps.lastIndex) {
                                TextButton(onClick = {
                                    val mutable = rSteps.toMutableList()
                                    val tmp = mutable[idx + 1]
                                    mutable[idx + 1] = mutable[idx]
                                    mutable[idx] = tmp
                                    rSteps = mutable
                                }) { Text("â†“") }
                            }
                            TextButton(onClick = {
                                rSteps = rSteps.toMutableList().apply { removeAt(idx) }
                            }) { Text("âœ•", color = Color(0xFFDC2626)) }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = newStepText,
                            onValueChange = { newStepText = it },
                            label = { Text("Add step") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            val clean = newStepText.trim()
                            if (clean.isNotEmpty()) {
                                rSteps = rSteps + clean
                                newStepText = ""
                            }
                        }) { Text("Add") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val timeParts = schedTimeText.trim().split(":")
                    val h = timeParts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..23 }
                    val m = timeParts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..59 }
                    val updated = routine.copy(
                        name = rName.trim().ifBlank { routine.name },
                        triggers = rName.trim().lowercase().ifBlank { routine.triggers },
                        stepsSerialized = RoutineEntity.serializeSteps(rSteps),
                        scheduleHour = h,
                        scheduleMinute = m
                    )
                    coroutineScope.launch {
                        routineRepo.updateRoutine(updated)
                        if (h != null && m != null) {
                            RoutineScheduler.scheduleDaily(context, updated, h, m)
                        } else {
                            RoutineScheduler.cancel(context, updated.id, updated.name)
                        }
                    }
                    editingRoutine = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingRoutine = null }) { Text("Cancel") }
            }
        )
    }

    if (!onboardingDone) {
        val onboardingSteps = listOf(
            OnboardingStep("Welcome to Kriya", "Your 100% offline personal phone agent. No cloud, no internet permission.", true, "Continue") {},
            OnboardingStep("Accessibility Service", "Reads visible UI labels and taps buttons when you run a task.", status.accessibilityGranted, "Grant") {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            OnboardingStep("Notification Access", "Reads WhatsApp, Telegram & SMS notifications by voice (RAM only).", status.notificationAccessGranted, "Grant") {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            OnboardingStep("Display Over Other Apps", "Shows the floating Kriya bubble & live task progress.", status.overlayGranted, "Grant") {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            },
            OnboardingStep("Battery Optimization", "Keeps the floating bubble responsive in the background.", status.batteryUnrestricted, "Set Unrestricted") {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
            OnboardingStep("Microphone", "Offline voice commands via wired or Bluetooth headset.", status.recordAudioGranted, "Grant") {
                runtimePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            },
            OnboardingStep("On-Device AI Model", "Loads Gemma-4-E2B-it (.litertlm) for multi-step screen tasks.", !savedModelPath.isNullOrBlank(), "Select Model") {
                modelPickerLauncher.launch(arrayOf("*/*"))
            },
            OnboardingStep("Telugu Speech Pack", "Download te-IN in Android Speech settings for Telugu voice commands.", true, "Open Settings") {
                context.startActivity(Intent(Settings.ACTION_LOCALE_SETTINGS))
            }
        )
        OnboardingScreen(
            steps = onboardingSteps,
            reduceAnimations = reduceAnimations,
            onSkip = {
                UiPrefs.setOnboardingDone(context, true)
                onboardingDone = true
            },
            onFinish = {
                UiPrefs.setOnboardingDone(context, true)
                onboardingDone = true
            }
        )
        return
    }

    if (showSetupStatusDialog) {
        val setupChecks = listOf(
            SetupCheckItem("Contacts", "Resolve names & aliases", status.contactsGranted) {
                runtimePermissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            },
            SetupCheckItem("Phone Calls", "Place calls offline", status.phoneGranted) {
                runtimePermissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
            },
            SetupCheckItem("SMS", "Send text messages offline", status.smsGranted) {
                runtimePermissionLauncher.launch(arrayOf(Manifest.permission.SEND_SMS))
            },
            SetupCheckItem("Microphone", "Headset voice commands", status.recordAudioGranted) {
                runtimePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            },
            SetupCheckItem("Notifications", "Bubble foreground service", status.notificationsGranted) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            },
            SetupCheckItem("Overlay", "Floating bubble & preview", status.overlayGranted) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            },
            SetupCheckItem("Accessibility Service", "Screen agent & WhatsApp Send", status.accessibilityGranted) {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            SetupCheckItem("Notification Access", "Messages by voice", status.notificationAccessGranted) {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            SetupCheckItem("Battery Unrestricted", "Prevents background kill", status.batteryUnrestricted, "Settings") {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        )
        SetupStatusScreen(
            checks = setupChecks,
            modelStatus = modelStatus,
            savedModelPath = savedModelPath,
            modelTestResult = modelTestResult,
            isTestingModel = isTestingModel,
            hasInternetPermission = hasInternetPermission,
            kriyaPauseState = kriyaPauseState,
            hasWriteSecure = hasWriteSecure,
            activeAudioSourceLabel = activeAudioSourceLabel,
            bubbleRunning = bubbleRunning,
            wakeWordEnabled = wakeWordEnabled,
            wakeWordOverBt = wakeWordOverBt,
            developerMode = developerMode,
            reduceAnimations = reduceAnimations,
            onBack = { showSetupStatusDialog = false },
            onToggleBubble = { enabled ->
                val intent = Intent(context, BubbleService::class.java).apply {
                    if (!enabled) action = BubbleService.ACTION_STOP
                }
                if (!enabled) {
                    context.stopService(intent)
                    bubbleRunning = false
                } else if (Settings.canDrawOverlays(context)) {
                    ContextCompat.startForegroundService(context, intent)
                    bubbleRunning = true
                } else {
                    Toast.makeText(context, "Grant Display Over Other Apps first", Toast.LENGTH_SHORT).show()
                }
            },
            onToggleWakeWord = { enabled ->
                wakeWordEnabled = enabled
                SettingsStore.setWakeWordEnabled(context, enabled)
                if (enabled && !status.recordAudioGranted) {
                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                } else {
                    val intent = Intent(context, WakeWordService::class.java).apply {
                        action = if (enabled) WakeWordService.ACTION_START else WakeWordService.ACTION_STOP
                    }
                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                    wakeWordRunning = enabled
                }
            },
            onToggleWakeWordBt = { enabled ->
                wakeWordOverBt = enabled
                SettingsStore.setWakeWordOverBluetooth(context, enabled)
            },
            onTogglePauseKriya = { pause ->
                val res = if (pause) KriyaPauseManager.pause(context) else KriyaPauseManager.resume(context)
                val msg = when (res) {
                    is PauseResumeOutcome.Success -> res.message
                    is PauseResumeOutcome.NeedsPermission -> res.message
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                kriyaPauseState = KriyaPauseManager.getState(context)
                status = PermissionHelper.getStatus(context)
            },
            onCopyAdb = {
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("ADB Command", KriyaPauseManager.ADB_GRANT_CMD))
                Toast.makeText(context, "Copied ADB command", Toast.LENGTH_SHORT).show()
            },
            onLoadModel = { modelPickerLauncher.launch(arrayOf("*/*")) },
            onUnloadModel = { coroutineScope.launch { LlmManager.release() } },
            onTestModel = {
                isTestingModel = true
                coroutineScope.launch {
                    val res = LlmManager.testModel(context)
                    modelTestResult = res.getOrElse { it.localizedMessage ?: "Test failed" }
                    isTestingModel = false
                }
            },
            onOpenWizard = { showSetupStatusDialog = false; showWizardDialog = true },
            onOpenSelfTest = {
                showSetupStatusDialog = false
                showSelfTestDialog = true
                if (selfTestChecks.isEmpty() && !isRunningSelfTest) {
                    isRunningSelfTest = true
                    coroutineScope.launch {
                        selfTestChecks = SelfTestRunner.runAllChecks(context)
                        isRunningSelfTest = false
                    }
                }
            },
            onOpenSafetyLog = { showSetupStatusDialog = false; requirePrivacyUnlock { showSafetyLogDialog = true } },
            onOpenAudit = { showSetupStatusDialog = false; showPermissionsAuditDialog = true },
            onOpenPhoneControls = { showSetupStatusDialog = false; showPhoneControlsDialog = true },
            onOpenDryRun = {
                showSetupStatusDialog = false
                dryRunResults = SelfTestRunner.runDryRunParserSuite()
                showDryRunDialog = true
            },
            onOpenCrashLogs = { showSetupStatusDialog = false; showCrashLogsDialog = true }
        )
        return
    }

    if (showAdvancedDialog) {
        AlertDialog(
            onDismissRequest = { showAdvancedDialog = false },
            title = { Text("Advanced & Diagnostics") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { showAdvancedDialog = false; showWizardDialog = true }) { Text("First-Run Wizard") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        showAdvancedDialog = false
                        showSelfTestDialog = true
                        if (selfTestChecks.isEmpty() && !isRunningSelfTest) {
                            isRunningSelfTest = true
                            coroutineScope.launch {
                                selfTestChecks = SelfTestRunner.runAllChecks(context)
                                isRunningSelfTest = false
                            }
                        }
                    }) { Text("Self-Test") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        showAdvancedDialog = false
                        dryRunResults = SelfTestRunner.runDryRunParserSuite()
                        showDryRunDialog = true
                    }) { Text("Dry-Run Parser Tests") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { showAdvancedDialog = false; showPermissionsAuditDialog = true }) { Text("Permissions Audit") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { showAdvancedDialog = false; showPhoneControlsDialog = true }) { Text("Phone Controls List") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { showAdvancedDialog = false; showStatsDialog = true }) { Text("Stats & Success Metrics") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { showAdvancedDialog = false; showCrashLogsDialog = true }) { Text("Crash Log (${crashLogs.size})") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        val snapshot = com.pavan.kriya.agent.ScreenReader.dumpToLogcat(com.pavan.kriya.service.KriyaAccessibilityService.instance)
                        Toast.makeText(context, "Dumped ${snapshot.nodes.size} nodes to Logcat", Toast.LENGTH_SHORT).show()
                    }) { Text("Dump Screen to Logcat") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAdvancedDialog = false }) { Text("Close") }
            }
        )
    }

    if (showStatsDialog) {
        val avgTaps = StatsTracker.getAverageHomeTaps(context)
        val noAppPct = StatsTracker.getNoAppOpenPercent(context)
        val runningAutos = automations.count { it.enabled }
        val acceptedSug = StatsTracker.getSuggestionsAccepted(context)
        AlertDialog(
            onDismissRequest = { showStatsDialog = false },
            title = { Text("Kriya Stats") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("• Avg taps from Home to completed task: ${String.format("%.1f", avgTaps)}")
                    Text("• Tasks completed without opening app: $noAppPct%")
                    Text("• Automations running: $runningAutos")
                    Text("• Suggestions accepted: $acceptedSug")
                }
            },
            confirmButton = {
                TextButton(onClick = { showStatsDialog = false }) { Text("Close") }
            }
        )
    }

    if (showAutomationBuilder) {
        AutomationBuilderDialog(
            initial = editingAutomation,
            onDismiss = {
                showAutomationBuilder = false
                editingAutomation = null
            },
            onSave = { entity ->
                coroutineScope.launch {
                    automationRepo.save(entity)
                    showAutomationBuilder = false
                    editingAutomation = null
                    Toast.makeText(context, "Automation saved", Toast.LENGTH_SHORT).show()
                }
            },
            onTestNow = { entity ->
                coroutineScope.launch {
                    AutomationRunner.testNow(context, entity)
                    Toast.makeText(context, "Tested: ${entity.actionCommand}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = { Text("Activity (${activityRecords.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activityRecords.isEmpty() && historyItems.isEmpty()) {
                        Text(strings.emptyHistory)
                    } else {
                        activityRecords.forEach { rec ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "${if (rec.succeeded) "✓" else "✕"} ${rec.understood}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (rec.succeeded) KriyaColors.Green else KriyaColors.Amber
                                    )
                                    rec.steps.forEach { st ->
                                        Text(
                                            text = "  ${if (st.ok) "✓" else "✕"} ${st.label}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Text(
                                        text = "${rec.result} • ${rec.timeTakenMs}ms",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    rec.failedStepPlain?.let { failMsg ->
                                        Text("Failed at: $failMsg", style = MaterialTheme.typography.bodySmall, color = KriyaColors.Red)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                val runIntent = Intent(context, BubbleService::class.java).apply {
                                                    action = BubbleService.ACTION_RUN_TASK
                                                    putExtra(BubbleService.EXTRA_TASK_TEXT, rec.taskText)
                                                }
                                                ContextCompat.startForegroundService(context, runIntent)
                                                showHistoryDialog = false
                                            }
                                        ) { Text(if (rec.succeeded) "Run again" else "Retry") }
                                        if (!rec.succeeded) {
                                            OutlinedButton(
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    val fixIntent = Intent(context, BubbleService::class.java).apply {
                                                        action = BubbleService.ACTION_RUN_TASK
                                                        putExtra(BubbleService.EXTRA_TASK_TEXT, rec.taskText)
                                                    }
                                                    ContextCompat.startForegroundService(context, fixIntent)
                                                    showHistoryDialog = false
                                                }
                                            ) { Text("Fix") }
                                        }
                                        rec.undoCommand?.let { undo ->
                                            OutlinedButton(
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (!ActivityTracker.executeUndo(context, undo)) {
                                                        val undoIntent = Intent(context, BubbleService::class.java).apply {
                                                            action = BubbleService.ACTION_RUN_TASK
                                                            putExtra(BubbleService.EXTRA_TASK_TEXT, undo)
                                                        }
                                                        ContextCompat.startForegroundService(context, undoIntent)
                                                    }
                                                    showHistoryDialog = false
                                                }
                                            ) { Text("Undo") }
                                        }
                                    }
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            editingAutomation = AutomationEntity(
                                                name = rec.taskText.take(28),
                                                triggerType = TriggerType.BT_CONNECTED.name,
                                                actionCommand = rec.taskText
                                            )
                                            showHistoryDialog = false
                                            showAutomationBuilder = true
                                        }
                                    ) { Text("Make automation") }
                                }
                            }
                        }
                        if (activityRecords.isEmpty()) {
                            historyItems.take(20).forEach { item ->
                                SwipeableListItemCard(
                                    icon = Icons.Default.List,
                                    title = item.taskText,
                                    subtitle = "${item.outcome} • ${item.timeTakenMs}ms",
                                    reduceAnimations = reduceAnimations,
                                    onClick = {
                                        val runIntent = Intent(context, BubbleService::class.java).apply {
                                            action = BubbleService.ACTION_RUN_TASK
                                            putExtra(BubbleService.EXTRA_TASK_TEXT, item.taskText)
                                        }
                                        ContextCompat.startForegroundService(context, runIntent)
                                        showHistoryDialog = false
                                    },
                                    onDelete = {}
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) { Text("Close") }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar(
                modifier = Modifier.height(72.dp),
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                val navItems = listOf(
                    Triple(0, 0, strings.navHome),
                    Triple(1, R.drawable.ic_bolt, strings.navAutomations),
                    Triple(2, R.drawable.ic_psychology, strings.navMemory),
                    Triple(3, R.drawable.ic_tune, strings.navSettings)
                )
                navItems.forEach { (idx, iconRes, label) ->
                    val selected = selectedTab == idx
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected && !reduceAnimations) 1.1f else 1f,
                        label = "nav_scale_$idx"
                    )
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (idx in setOf(2, 3)) {
                                requirePrivacyUnlock { selectedTab = idx }
                            } else {
                                selectedTab = idx
                            }
                        },
                        icon = {
                            if (iconRes == 0) {
                                Icon(Icons.Default.Home, contentDescription = label, modifier = Modifier.scale(iconScale))
                            } else {
                                Icon(painterResource(iconRes), contentDescription = label, modifier = Modifier.scale(iconScale).size(22.dp))
                            }
                        },
                        label = {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = KriyaColors.Indigo.copy(alpha = 0.20f),
                            selectedIconColor = KriyaColors.Indigo,
                            selectedTextColor = KriyaColors.Indigo,
                            unselectedIconColor = KriyaColors.TextTertiary,
                            unselectedTextColor = KriyaColors.TextTertiary
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                if (reduceAnimations) {
                    fadeIn() togetherWith fadeOut()
                } else {
                    (fadeIn() + slideInHorizontally { it / 8 }) togetherWith (fadeOut() + slideOutHorizontally { -it / 8 })
                }
            },
            label = "main_tab_transition"
        ) { targetTab ->
        when (targetTab) {
            0 -> {
                val runHomeCommand: (String) -> Unit = { rawCmd ->
                    val cmd = rawCmd.trim()
                    if (cmd.isNotEmpty()) {
                        val parsedForUndo = com.pavan.kriya.parser.CommandParser.parse(cmd)
                        val undoCmd = ActivityTracker.computeUndoCommand(context, parsedForUndo)
                        val t0 = System.currentTimeMillis()
                        when (val outcome = actionExecutor.handleCommand(cmd)) {
                            is ExecutionOutcome.Executed -> {
                                when (val res = outcome.result) {
                                    is ActionResult.Success -> {
                                        commandFeedback = res.message
                                        commandInput = ""
                                        ActivityTracker.record(
                                            ActivityRecord(
                                                taskText = cmd,
                                                understood = cmd,
                                                steps = listOf(ActivityStep(res.message, true)),
                                                result = res.message,
                                                succeeded = true,
                                                timeTakenMs = System.currentTimeMillis() - t0,
                                                undoCommand = undoCmd
                                            )
                                        )
                                        if (!UiPrefs.isFirstSuccessDone(context)) {
                                            UiPrefs.setFirstSuccessDone(context, true)
                                            showConfetti = true
                                        }
                                    }
                                    is ActionResult.Failure -> {
                                        val runIntent = Intent(context, BubbleService::class.java).apply {
                                            action = BubbleService.ACTION_RUN_TASK
                                            putExtra(BubbleService.EXTRA_TASK_TEXT, cmd)
                                        }
                                        ContextCompat.startForegroundService(context, runIntent)
                                        commandFeedback = "Running \"$cmd\"..."
                                        commandInput = ""
                                        StatsTracker.recordHomeTask(context, 1)
                                    }
                                }
                            }
                            is ExecutionOutcome.NeedsConfirmation -> pendingConfirmation = outcome.pending
                            is ExecutionOutcome.NeedsSimChoice -> pendingSimChoice = outcome.summary to outcome.options
                            is ExecutionOutcome.NeedsChoice -> pendingChoice = outcome.summary to outcome.options
                            is ExecutionOutcome.AsyncTask -> {
                                commandFeedback = outcome.initialMessage
                                coroutineScope.launch {
                                    val res = outcome.run()
                                    commandFeedback = when (res) {
                                        is ActionResult.Success -> {
                                            StatsTracker.recordHomeTask(context, 1)
                                            suggestionRepo.recordSuccess(cmd)
                                            res.message
                                        }
                                        is ActionResult.Failure -> res.reason
                                    }
                                }
                            }
                        }
                    }
                }

                val homeOrbState = when {
                    kriyaPauseState == KriyaAccessibilityState.PAUSED -> OrbState.PAUSED
                    commandFeedback?.contains("failed", ignoreCase = true) == true -> OrbState.ERROR
                    showConfetti -> OrbState.SUCCESS
                    else -> OrbState.IDLE
                }

                HomeScreen(
                    strings = strings,
                    userName = userName,
                    uiLang = uiLanguage,
                    statusLabel = if (kriyaPauseState == KriyaAccessibilityState.PAUSED) "Paused" else overallStatus,
                    headsetLabel = activeAudioSourceLabel,
                    hasHeadsetMic = HeadsetAudioHelper.hasAnyHeadsetMic(context),
                    orbState = homeOrbState,
                    isOrbActive = isAppForeground && isScreenOn,
                    reduceAnimations = reduceAnimations,
                    commandInput = commandInput,
                    onCommandInputChange = { commandInput = it },
                    onSendCommand = { runHomeCommand(commandInput) },
                    onMicClick = {
                        if (Settings.canDrawOverlays(context)) {
                            val i = Intent(context, BubbleService::class.java).apply {
                                action = BubbleService.ACTION_OPEN_COMMAND_BOX
                            }
                            ContextCompat.startForegroundService(context, i)
                        } else {
                            showSetupStatusDialog = true
                        }
                    },
                    onQuickChipClick = { chipCmd ->
                        if (chipCmd == "__NAV_ROUTINES__") {
                            selectedTab = 1
                        } else {
                            commandInput = chipCmd
                            runHomeCommand(chipCmd)
                        }
                    },
                    onOpenSetup = { showSetupStatusDialog = true },
                    routines = routines,
                    lastUsedRoutineName = lastUsedRoutine,
                    onRunRoutine = { routine ->
                        lastUsedRoutine = routine.name
                        UiPrefs.setLastUsedRoutine(context, routine.name)
                        val runIntent = Intent(context, BubbleService::class.java).apply {
                            action = BubbleService.ACTION_RUN_ROUTINE
                            putExtra(BubbleService.EXTRA_ROUTINE_NAME, routine.name)
                        }
                        ContextCompat.startForegroundService(context, runIntent)
                        Toast.makeText(context, "Running \"${routine.name}\"", Toast.LENGTH_SHORT).show()
                    },
                    recentTasks = historyItems,
                    onRunRecent = { item -> runHomeCommand(item.taskText) },
                    onOpenActivity = { showHistoryDialog = true },
                    feedbackText = commandFeedback,
                    clarificationSummary = pendingChoice?.first ?: pendingSimChoice?.first,
                    clarificationChips = when {
                        pendingChoice != null -> pendingChoice!!.second.map { opt ->
                            opt.label to {
                                pendingChoice = null
                                when (val next = opt.nextOutcome()) {
                                    is ExecutionOutcome.Executed -> {
                                        commandFeedback = when (val res = next.result) {
                                            is ActionResult.Success -> res.message
                                            is ActionResult.Failure -> res.reason
                                        }
                                    }
                                    is ExecutionOutcome.NeedsConfirmation -> pendingConfirmation = next.pending
                                    is ExecutionOutcome.NeedsSimChoice -> pendingSimChoice = next.summary to next.options
                                    is ExecutionOutcome.NeedsChoice -> pendingChoice = next.summary to next.options
                                    is ExecutionOutcome.AsyncTask -> {
                                        commandFeedback = next.initialMessage
                                        coroutineScope.launch {
                                            commandFeedback = when (val res = next.run()) {
                                                is ActionResult.Success -> res.message
                                                is ActionResult.Failure -> res.reason
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        pendingSimChoice != null -> pendingSimChoice!!.second.map { opt ->
                            opt.label to {
                                pendingSimChoice = null
                                commandFeedback = when (val res = opt.execute()) {
                                    is ActionResult.Success -> res.message
                                    is ActionResult.Failure -> res.reason
                                }
                            }
                        }
                        else -> emptyList()
                    },
                    suggestionPrompt = pendingSuggestion?.suggestionPrompt(),
                    onAcceptSuggestion = {
                        val s = pendingSuggestion ?: return@HomeScreen
                        pendingSuggestion = null
                        coroutineScope.launch {
                            suggestionRepo.acceptSuggestion(s)
                            Toast.makeText(context, "Automation created!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDismissSuggestionNow = {
                        val s = pendingSuggestion ?: return@HomeScreen
                        pendingSuggestion = null
                        coroutineScope.launch { suggestionRepo.dismissForNow(s.id) }
                    },
                    onDismissSuggestionForever = {
                        val s = pendingSuggestion ?: return@HomeScreen
                        pendingSuggestion = null
                        coroutineScope.launch { suggestionRepo.dismissForever(s.id) }
                    },
                    showConfetti = showConfetti,
                    onConfettiFinished = { showConfetti = false },
                    modifier = Modifier.padding(innerPadding)
                )
            }
            1 -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${strings.navAutomations} (${automations.size + routines.size + savedSkills.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = {
                            editingAutomation = null
                            showAutomationBuilder = true
                        }
                    ) { Text("+ New") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Pause all automations", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = automationsGlobalPaused,
                        onCheckedChange = {
                            automationsGlobalPaused = it
                            SettingsStore.setAutomationsGlobalPaused(context, it)
                        }
                    )
                }
                if (automations.isNotEmpty()) {
                    Text("Automations (${automations.size})", style = MaterialTheme.typography.titleSmall)
                    automations.forEach { auto ->
                        SwipeableListItemCard(
                            icon = Icons.Default.PlayArrow,
                            title = "${auto.name}${if (auto.enabled) "" else " (Off)"}",
                            subtitle = "${auto.summaryLine()} • Runs: ${auto.runCount}",
                            reduceAnimations = reduceAnimations,
                            onClick = {
                                editingAutomation = auto
                                showAutomationBuilder = true
                            },
                            onLongPress = {
                                coroutineScope.launch {
                                    automationRepo.duplicate(auto)
                                    Toast.makeText(context, "Duplicated ${auto.name}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onDelete = {
                                coroutineScope.launch {
                                    automationRepo.delete(auto.id)
                                    val res = snackbarHostState.showSnackbar("Deleted ${auto.name}", actionLabel = "Undo")
                                    if (res == SnackbarResult.ActionPerformed) {
                                        automationRepo.save(auto.copy(id = 0L))
                                    }
                                }
                            }
                        )
                    }
                }
                if (automations.isEmpty() && routines.isEmpty() && savedSkills.isEmpty()) {
                    FriendlyEmptyState(
                        message = strings.emptyRoutines,
                        ctaLabel = "Go Home",
                        reduceAnimations = reduceAnimations,
                        onCtaClick = { selectedTab = 0 }
                    )
                } else {
                    if (routines.isNotEmpty()) {
                        Text("${strings.routinesTitle} (${routines.size})", style = MaterialTheme.typography.titleSmall)
                        routines.forEach { routine ->
                            val stepsList = routine.stepList()
                            val schedStr = if (routine.scheduleHour != null && routine.scheduleMinute != null) {
                                String.format(" • %02d:%02d", routine.scheduleHour, routine.scheduleMinute)
                            } else ""
                            SwipeableListItemCard(
                                icon = Icons.Default.PlayArrow,
                                title = "${routine.name}$schedStr",
                                subtitle = "${stepsList.size} steps: ${stepsList.joinToString(" → ")}",
                                reduceAnimations = reduceAnimations,
                                onClick = {
                                    lastUsedRoutine = routine.name
                                    UiPrefs.setLastUsedRoutine(context, routine.name)
                                    val runIntent = Intent(context, BubbleService::class.java).apply {
                                        action = BubbleService.ACTION_RUN_ROUTINE
                                        putExtra(BubbleService.EXTRA_ROUTINE_NAME, routine.name)
                                    }
                                    ContextCompat.startForegroundService(context, runIntent)
                                    Toast.makeText(context, "Running \"${routine.name}\"", Toast.LENGTH_SHORT).show()
                                },
                                onLongPress = { editingRoutine = routine },
                                onDelete = {
                                    coroutineScope.launch {
                                        routineRepo.deleteRoutine(routine.id)
                                        RoutineScheduler.cancel(context, routine.id, routine.name)
                                        val res = snackbarHostState.showSnackbar("Deleted ${routine.name}", actionLabel = "Undo")
                                        if (res == SnackbarResult.ActionPerformed) {
                                            routineRepo.createOrUpdateRoutine(routine.name, stepsList)
                                        }
                                    }
                                }
                            )
                        }
                    }
                    if (savedSkills.isNotEmpty()) {
                        Text("${strings.skillsTitle} (${savedSkills.size})", style = MaterialTheme.typography.titleSmall)
                        savedSkills.forEach { skill ->
                            SwipeableListItemCard(
                                icon = Icons.Default.Build,
                                title = skill.pattern,
                                subtitle = "${skill.appLabel}: ${skill.stepsScript}",
                                reduceAnimations = reduceAnimations,
                                onClick = {
                                    val runIntent = Intent(context, BubbleService::class.java).apply {
                                        action = BubbleService.ACTION_RUN_TASK
                                        putExtra(BubbleService.EXTRA_TASK_TEXT, skill.pattern)
                                    }
                                    ContextCompat.startForegroundService(context, runIntent)
                                },
                                onDelete = {
                                    coroutineScope.launch {
                                        skillRepo.deleteSkill(skill.id)
                                        snackbarHostState.showSnackbar("Deleted skill ${skill.pattern}")
                                    }
                                }
                            )
                        }
                    }
                }
            }

            2 -> {
                var newKey by remember { mutableStateOf("") }
                var newValue by remember { mutableStateOf("") }
                var newFact by remember { mutableStateOf("") }
                var memoryMsg by remember { mutableStateOf<String?>(null) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Personal Memory (Offline)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    memoryMsg?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Add Favorite (e.g. my playlist â†’ Chill Mix)", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = newKey,
                                onValueChange = { newKey = it },
                                label = { Text("Key (e.g. my music app)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newValue,
                                onValueChange = { newValue = it },
                                label = { Text("Value (e.g. Spotify)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (newKey.isNotBlank() && newValue.isNotBlank()) {
                                        coroutineScope.launch {
                                            when (val res = memoryRepo.saveFavorite(newKey, newValue)) {
                                                is MemoryTeachResult.Saved -> {
                                                    memoryMsg = res.confirmation
                                                    newKey = ""
                                                    newValue = ""
                                                }
                                                is MemoryTeachResult.Refused -> memoryMsg = res.reason
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                            ) { Text("Save Favorite") }
                        }
                    }

                    Text("Favorites (${favorites.size})", style = MaterialTheme.typography.titleSmall)
                    favorites.forEach { fav ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fav.key, fontWeight = FontWeight.SemiBold)
                                    Text(fav.value, style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = {
                                    coroutineScope.launch { memoryRepo.deleteFavorite(fav.key) }
                                }) { Text("Delete", color = Color(0xFFDC2626)) }
                            }
                        }
                    }

                    Text("Aliases (${aliases.size})", style = MaterialTheme.typography.titleSmall)
                    aliases.forEach { alias ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${alias.nickname} â†’ ${alias.contactName}", fontWeight = FontWeight.SemiBold)
                                    if (alias.phoneNumber.isNotBlank()) {
                                        Text(alias.phoneNumber, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                TextButton(onClick = {
                                    coroutineScope.launch { memoryRepo.deleteAlias(alias.nickname) }
                                }) { Text("Delete", color = Color(0xFFDC2626)) }
                            }
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Facts (${facts.size})", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = newFact,
                                onValueChange = { newFact = it },
                                label = { Text("Add fact (e.g. amma's number is for WhatsApp only)") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (newFact.isNotBlank()) {
                                        coroutineScope.launch {
                                            when (val res = memoryRepo.saveFact(newFact)) {
                                                is MemoryTeachResult.Saved -> {
                                                    memoryMsg = res.confirmation
                                                    newFact = ""
                                                }
                                                is MemoryTeachResult.Refused -> memoryMsg = res.reason
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                            ) { Text("Save Fact") }
                        }
                    }

                    facts.forEach { fact ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(fact.factText, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = {
                                    coroutineScope.launch { memoryRepo.deleteFact(fact.id) }
                                }) { Text("Delete", color = Color(0xFFDC2626)) }
                            }
                        }
                    }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            coroutineScope.launch {
                                memoryRepo.clearAllMemory()
                                memoryMsg = "Cleared all memory"
                            }
                        }
                    ) { Text("Clear all memory") }
                }
            }

            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = strings.settingsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Appearance & UI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = userName,
                            onValueChange = {
                                userName = it
                                UiPrefs.setUserName(context, it)
                            },
                            label = { Text("Your name (for greeting)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("AMOLED Dark Theme", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = darkTheme, onCheckedChange = onDarkThemeChange)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Reduce animations", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = reduceAnimations,
                                onCheckedChange = {
                                    reduceAnimations = it
                                    UiPrefs.setReduceAnimations(context, it)
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("en" to "English UI", "te" to "à°¤à±†à°²à±à°—à± UI").forEach { (code, label) ->
                                if (uiLanguage == code) {
                                    Button(modifier = Modifier.weight(1f), onClick = {}) { Text(label) }
                                } else {
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            uiLanguage = code
                                            UiPrefs.setUiLanguage(context, code)
                                        }
                                    ) { Text(label) }
                                }
                            }
                        }
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { showAdvancedDialog = true }
                        ) { Text("Advanced & Diagnostics") }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Automation suggestions", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = suggestionsEnabled,
                                onCheckedChange = {
                                    suggestionsEnabled = it
                                    SettingsStore.setSuggestionsEnabled(context, it)
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Developer mode", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = developerMode,
                                onCheckedChange = {
                                    developerMode = it
                                    UiPrefs.setDeveloperMode(context, it)
                                }
                            )
                        }
                        if (developerMode) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        dryRunResults = SelfTestRunner.runDryRunParserSuite()
                                        showDryRunDialog = true
                                    }
                                ) { Text("Dry run") }
                                OutlinedButton(
                                    modifier = Modifier.weight(1f),
                                    onClick = { showCrashLogsDialog = true }
                                ) { Text("Crash log") }
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Start on boot", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Auto-start floating bubble after device reboot or app update",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = startOnBoot,
                                onCheckedChange = { checked ->
                                    startOnBoot = checked
                                    SettingsStore.setStartOnBoot(context, checked)
                                }
                            )
                        }

                        Column {
                            Text(
                                text = "Bubble idle opacity: ${(bubbleOpacity * 100).roundToInt()}%",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Slider(
                                value = bubbleOpacity,
                                onValueChange = { value ->
                                    bubbleOpacity = value
                                    SettingsStore.setBubbleIdleOpacity(context, value)
                                },
                                valueRange = 0.2f..1.0f
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Speak responses", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Offline TTS confirmations (en-IN)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = speakResponses,
                                onCheckedChange = { checked ->
                                    speakResponses = checked
                                    SettingsStore.setSpeakResponses(context, checked)
                                }
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Command language", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("auto" to "Auto", "en" to "English", "te" to "Telugu").forEach { (code, label) ->
                                    if (commandLanguage == code) {
                                        Button(modifier = Modifier.weight(1f), onClick = { }) {
                                            Text(label)
                                        }
                                    } else {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                commandLanguage = code
                                                SettingsStore.setCommandLanguage(context, code)
                                            }
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Spoken reply language", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("auto" to "Auto", "en" to "English", "te" to "Telugu").forEach { (code, label) ->
                                    if (spokenReplyLanguage == code) {
                                        Button(modifier = Modifier.weight(1f), onClick = { }) {
                                            Text(label)
                                        }
                                    } else {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                spokenReplyLanguage = code
                                                SettingsStore.setSpokenReplyLanguage(context, code)
                                            }
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Voice recognition language", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("en-IN" to "English (IN)", "te-IN" to "Telugu (IN)").forEach { (code, label) ->
                                    if (voiceLanguage == code) {
                                        Button(modifier = Modifier.weight(1f), onClick = { }) {
                                            Text(label)
                                        }
                                    } else {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                voiceLanguage = code
                                                SettingsStore.setVoiceLanguage(context, code)
                                            }
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("\"Hey Kriya\" wake word", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Offline Vosk wake-word listener (headset mic)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = wakeWordEnabled,
                                onCheckedChange = { checked ->
                                    wakeWordEnabled = checked
                                    SettingsStore.setWakeWordEnabled(context, checked)
                                    if (checked && status.recordAudioGranted) {
                                        val i = Intent(context, WakeWordService::class.java).apply {
                                            action = WakeWordService.ACTION_START
                                        }
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            context.startForegroundService(i)
                                        } else {
                                            context.startService(i)
                                        }
                                        wakeWordRunning = true
                                    } else if (!checked && WakeWordService.isRunning) {
                                        context.startService(
                                            Intent(context, WakeWordService::class.java).apply {
                                                action = WakeWordService.ACTION_STOP
                                            }
                                        )
                                        wakeWordRunning = false
                                    }
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Wake word over Bluetooth", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Warning: lowers music quality and drains earbud battery",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD97706)
                                )
                            }
                            Switch(
                                checked = wakeWordOverBt,
                                onCheckedChange = { checked ->
                                    wakeWordOverBt = checked
                                    SettingsStore.setWakeWordOverBluetooth(context, checked)
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Listen only when a headset is connected", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Never uses the built-in phone mic",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = listenHeadsetOnly,
                                onCheckedChange = { checked ->
                                    listenHeadsetOnly = checked
                                    SettingsStore.setListenHeadsetOnly(context, checked)
                                }
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Wake word sensitivity", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("low" to "Low", "medium" to "Medium", "high" to "High").forEach { (key, label) ->
                                    if (wakeSensitivity == key) {
                                        Button(modifier = Modifier.weight(1f), onClick = { }) {
                                            Text(label)
                                        }
                                    } else {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                wakeSensitivity = key
                                                SettingsStore.setWakeSensitivity(context, key)
                                            }
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-stop after 30 min idle when screen off", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Saves battery if you forget to stop listening",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoStopScreenOff30Min,
                                onCheckedChange = { checked ->
                                    autoStopScreenOff30Min = checked
                                    SettingsStore.setAutoStopScreenOff30Min(context, checked)
                                }
                            )
                        }

                        val totalSec = listeningTimeTodayMs / 1000L
                        Text(
                            text = "Listening time today: ${totalSec / 60L}m ${totalSec % 60L}s",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text("Messages by Voice", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Read messages only when headset connected", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Protects privacy in public",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = readMessagesHeadsetOnly,
                                onCheckedChange = { checked ->
                                    readMessagesHeadsetOnly = checked
                                    SettingsStore.setReadMessagesHeadsetOnly(context, checked)
                                }
                            )
                        }

                        listOf(
                            Triple("WhatsApp", msgWhatsApp) { v: Boolean -> msgWhatsApp = v },
                            Triple("WhatsApp Business", msgWhatsAppBiz) { v: Boolean -> msgWhatsAppBiz = v },
                            Triple("Telegram", msgTelegram) { v: Boolean -> msgTelegram = v },
                            Triple("Messages", msgSms) { v: Boolean -> msgSms = v }
                        ).forEach { (appLabel, enabled, setter) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Include $appLabel", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { checked ->
                                        setter(checked)
                                        SettingsStore.setMessageAppEnabled(context, appLabel, checked)
                                    }
                                )
                            }
                        }

                        Text(
                            text = "Banking/UPI/payment apps and 4â€“8 digit OTP codes are always excluded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                MessageMemoryStore.clear()
                                Toast.makeText(context, "Message memory cleared", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Clear message memory")
                        }

                        Text("Safety & Privacy", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-pause on blocked apps", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Ask to pause Kriya when banking/UPI apps open",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoPauseBlocked,
                                onCheckedChange = { checked ->
                                    autoPauseBlocked = checked
                                    SettingsStore.setAutoPauseOnBlockedApp(context, checked)
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Privacy lock (Biometric / PIN)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Locks Memory, History, Safety Log & Settings",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = privacyLockEnabled,
                                onCheckedChange = { checked ->
                                    privacyLockEnabled = checked
                                    SettingsStore.setPrivacyLockEnabled(context, checked)
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Max messages/hour: $maxMsgsPerHour", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = {
                                    maxMsgsPerHour = (maxMsgsPerHour - 1).coerceAtLeast(1)
                                    SettingsStore.setMaxMessagesPerHour(context, maxMsgsPerHour)
                                }) { Text("-") }
                                OutlinedButton(onClick = {
                                    maxMsgsPerHour = (maxMsgsPerHour + 1).coerceAtMost(50)
                                    SettingsStore.setMaxMessagesPerHour(context, maxMsgsPerHour)
                                }) { Text("+") }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Max calls/hour: $maxCallsPerHour", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = {
                                    maxCallsPerHour = (maxCallsPerHour - 1).coerceAtLeast(1)
                                    SettingsStore.setMaxCallsPerHour(context, maxCallsPerHour)
                                }) { Text("-") }
                                OutlinedButton(onClick = {
                                    maxCallsPerHour = (maxCallsPerHour + 1).coerceAtMost(30)
                                    SettingsStore.setMaxCallsPerHour(context, maxCallsPerHour)
                                }) { Text("+") }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { showBlocklistDialog = true }
                            ) { Text("App Blocklist") }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { showSafetyLogDialog = true }
                            ) { Text("Safety Log") }
                        }

                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { showPermissionsAuditDialog = true }
                        ) { Text("Permissions Audit") }

                        Text("Backup & Restore", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Exports skills, memory, routines, aliases, settings & blocklist. Never includes messages or safety log. AI model file must be re-loaded manually.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        backupStatusMsg?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { backupExportLauncher.launch("kriya_backup.json") }
                            ) { Text("Export JSON") }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { backupImportLauncher.launch(arrayOf("application/json")) }
                            ) { Text("Import JSON") }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Speculative decoding", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "CPU default (disabled on CPU)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = speculativeDecoding && LlmManager.currentBackendName() != "CPU",
                                enabled = LlmManager.currentBackendName() != "CPU",
                                onCheckedChange = { checked ->
                                    speculativeDecoding = checked
                                    LlmManager.setSpeculativeDecodingEnabled(context, checked)
                                }
                            )
                        }
                    }
                }

                if (activeSims.isNotEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Default SMS SIM",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            val askId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isAuto = savedDefaultSimId == askId
                                if (isAuto) {
                                    Button(modifier = Modifier.weight(1f), onClick = { }) {
                                        Text("Auto / Ask")
                                    }
                                } else {
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            SimHelper.setSavedDefaultSimId(context, askId)
                                            savedDefaultSimId = askId
                                        }
                                    ) {
                                        Text("Auto / Ask")
                                    }
                                }
                                activeSims.forEach { sim ->
                                    val selected = savedDefaultSimId == sim.subscriptionId
                                    if (selected) {
                                        Button(modifier = Modifier.weight(1f), onClick = { }) {
                                            Text("SIM ${sim.slotNumber}")
                                        }
                                    } else {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                SimHelper.setSavedDefaultSimId(context, sim.subscriptionId)
                                                savedDefaultSimId = sim.subscriptionId
                                            }
                                        ) {
                                            Text("SIM ${sim.slotNumber}")
                                        }
                                    }
                                }
                            }
                            activeSims.forEach { sim ->
                                Text(
                                    text = sim.label(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Default Call SIM",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isCallAuto = savedDefaultCallSimId == askId
                                if (isCallAuto) {
                                    Button(modifier = Modifier.weight(1f), onClick = { }) {
                                        Text("Auto / Ask")
                                    }
                                } else {
                                    OutlinedButton(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            SimHelper.setSavedDefaultCallSimId(context, askId)
                                            savedDefaultCallSimId = askId
                                        }
                                    ) {
                                        Text("Auto / Ask")
                                    }
                                }
                                activeSims.forEach { sim ->
                                    val selected = savedDefaultCallSimId == sim.subscriptionId
                                    if (selected) {
                                        Button(modifier = Modifier.weight(1f), onClick = { }) {
                                            Text("SIM ${sim.slotNumber}")
                                        }
                                    } else {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                SimHelper.setSavedDefaultCallSimId(context, sim.subscriptionId)
                                                savedDefaultCallSimId = sim.subscriptionId
                                            }
                                        ) {
                                            Text("SIM ${sim.slotNumber}")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        coroutineScope.launch {
                            skillRepo.clearAll()
                            Toast.makeText(context, "Cleared saved skills", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Clear saved skills (${savedSkills.size})")
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        coroutineScope.launch {
                            historyRepo.clearAll()
                            Toast.makeText(context, "Cleared task history", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Clear task history (${historyItems.size})")
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        crashLogs = CrashLogger.getRecentCrashes(context)
                        showCrashLogsDialog = true
                    }
                ) {
                    Text("View crash logs (${crashLogs.size})")
                }
            }
        }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    grantedLabel: String = "Granted",
    actionLabel: String = "Grant",
    onGrantClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = if (granted) grantedLabel else "Not granted",
                tint = if (granted) Color(0xFF16A34A) else Color(0xFFD97706),
                modifier = Modifier.padding(end = 12.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!granted) {
                Button(onClick = onGrantClick) {
                    Text(actionLabel)
                }
            } else {
                Text(
                    text = grantedLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF16A34A),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
