package com.pavan.kriya.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceCallback
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.pavan.kriya.MainActivity
import com.pavan.kriya.R
import com.pavan.kriya.actions.ActionExecutor
import com.pavan.kriya.actions.ActionResult
import com.pavan.kriya.actions.ExecutionOutcome
import com.pavan.kriya.actions.PendingConfirmation
import com.pavan.kriya.agent.ActionExecutor as AgentActionExecutor
import com.pavan.kriya.agent.AgentAction
import com.pavan.kriya.agent.AgentLoop
import com.pavan.kriya.agent.AgentLoopResult
import com.pavan.kriya.agent.LlmBrain
import com.pavan.kriya.agent.LlmManager
import com.pavan.kriya.agent.ScreenReader
import com.pavan.kriya.agent.ScriptedBrain
import com.pavan.kriya.agent.TaskPlanner
import com.pavan.kriya.data.ActivityRecord
import com.pavan.kriya.data.ActivityStep
import com.pavan.kriya.data.ActivityTracker
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.data.CrashLogger
import com.pavan.kriya.data.MemoryRepository
import com.pavan.kriya.data.MemoryTeachResult
import com.pavan.kriya.data.RoutineEntity
import com.pavan.kriya.data.RoutineRepository
import com.pavan.kriya.data.SafetyLogRepository
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.data.SkillRepository
import com.pavan.kriya.data.TaskHistoryRepository
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.ConversationContext
import com.pavan.kriya.parser.ParsedCommand
import com.pavan.kriya.parser.TeluguNormalizer
import com.pavan.kriya.safety.KriyaPauseManager
import com.pavan.kriya.safety.PauseResumeOutcome
import com.pavan.kriya.safety.RiskTier
import com.pavan.kriya.safety.SafetyGuardrails
import com.pavan.kriya.voice.HeadsetAudioHelper
import com.pavan.kriya.voice.HeadsetSource
import com.pavan.kriya.voice.OfflineSpeechHelper
import com.pavan.kriya.voice.VoiceFeedback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.widget.Toast
import kotlin.math.abs

/**
 * Foreground service displaying a draggable floating bubble.
 * Tapping the bubble opens an offline text command box with confirmation prompts
 * for calls and messages.
 */
class BubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var actionExecutor: ActionExecutor
    private lateinit var appResolver: AppResolver
    private lateinit var skillRepository: SkillRepository
    private lateinit var historyRepository: TaskHistoryRepository
    private lateinit var safetyLogRepository: SafetyLogRepository
    private lateinit var memoryRepository: MemoryRepository
    private lateinit var routineRepository: RoutineRepository
    private lateinit var speechHelper: OfflineSpeechHelper
    private lateinit var voiceFeedback: VoiceFeedback

    private var headsetCallback: AudioDeviceCallback? = null
    private var mediaSession: MediaSession? = null
    private var mediaKeyDownJob: Job? = null
    private var mediaKeyLongPressed = false
    private var onHeadsetChangedUi: ((HeadsetSource) -> Unit)? = null
    private var lastCommandWasVoice = false
    private var creatingRoutineName: String? = null
    private val creatingRoutineSteps = mutableListOf<String>()
    private var missingMemoryKeyToSave: String? = null
    private var pendingTaskAfterMemory: String? = null

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var fadeBubbleJob: Job? = null
    private var longPressJob: Job? = null

    private var commandPanelView: View? = null
    private var commandPanelParams: WindowManager.LayoutParams? = null
    private var isPanelVisible = false

    private var pendingConfirmation: PendingConfirmation? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var automationReceiver: android.content.BroadcastReceiver? = null
    private var lastAudioSourceKind: String = ""
    private var agentOverlayView: View? = null
    private var activeAgentLoop: AgentLoop? = null
    private var activePlanner: TaskPlanner? = null
    private var activeAgentJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        TeluguNormalizer.init(applicationContext)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        actionExecutor = ActionExecutor(applicationContext)
        appResolver = AppResolver(applicationContext)
        skillRepository = SkillRepository(applicationContext)
        historyRepository = TaskHistoryRepository(applicationContext)
        safetyLogRepository = SafetyLogRepository(applicationContext)
        memoryRepository = MemoryRepository(applicationContext)
        routineRepository = RoutineRepository(applicationContext)
        serviceScope.launch { routineRepository.ensureStarterRoutines() }
        speechHelper = OfflineSpeechHelper(applicationContext)
        voiceFeedback = VoiceFeedback(applicationContext)
        headsetCallback = HeadsetAudioHelper.registerHeadsetCallback(applicationContext) { source ->
            onHeadsetChangedUi?.invoke(source)
            val newKind = when (source) {
                is com.pavan.kriya.voice.HeadsetSource.Wired -> "WIRED"
                is com.pavan.kriya.voice.HeadsetSource.Bluetooth -> "BT:${source.name}"
                is com.pavan.kriya.voice.HeadsetSource.None -> "NONE"
            }
            if (lastAudioSourceKind.isNotEmpty() && newKind != lastAudioSourceKind) {
                when {
                    newKind == "WIRED" -> com.pavan.kriya.data.AutomationRunner.onTrigger(
                        applicationContext,
                        com.pavan.kriya.data.TriggerType.HEADSET_PLUGGED
                    )
                    lastAudioSourceKind == "WIRED" && newKind == "NONE" -> com.pavan.kriya.data.AutomationRunner.onTrigger(
                        applicationContext,
                        com.pavan.kriya.data.TriggerType.HEADSET_UNPLUGGED
                    )
                    newKind.startsWith("BT:") -> com.pavan.kriya.data.AutomationRunner.onTrigger(
                        applicationContext,
                        com.pavan.kriya.data.TriggerType.BT_CONNECTED,
                        newKind.removePrefix("BT:")
                    )
                    lastAudioSourceKind.startsWith("BT:") && newKind == "NONE" -> com.pavan.kriya.data.AutomationRunner.onTrigger(
                        applicationContext,
                        com.pavan.kriya.data.TriggerType.BT_DISCONNECTED,
                        lastAudioSourceKind.removePrefix("BT:")
                    )
                }
            }
            lastAudioSourceKind = newKind
        }
        registerAutomationReceiver()
        setupMediaSession()
        KriyaAccessibilityService.instance?.onVolumeKillSwitch = {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                stopAgentLoop()
                Toast.makeText(applicationContext, "Kriya stopped (kill switch)", Toast.LENGTH_SHORT).show()
            }
        }
        isRunning = true

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (Settings.canDrawOverlays(this)) {
            val hiddenUntil = SettingsStore.getBubbleHiddenUntilMs(this)
            if (System.currentTimeMillis() >= hiddenUntil) {
                showBubble()
            }
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_KILL_SWITCH -> {
                stopAgentLoop()
                Toast.makeText(applicationContext, "Kriya stopped", Toast.LENGTH_SHORT).show()
            }
            ACTION_PAUSE_KRIYA -> {
                val appName = intent.getStringExtra(EXTRA_PAUSED_APP_NAME)
                val res = KriyaPauseManager.pause(this)
                val msg = (res as? PauseResumeOutcome.Success)?.message ?: "Kriya paused"
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
                if (!appName.isNullOrBlank()) {
                    showResumeReminderNotification(appName)
                }
            }
            ACTION_RESUME_KRIYA -> {
                val res = KriyaPauseManager.resume(this)
                val msg = when (res) {
                    is PauseResumeOutcome.Success -> res.message
                    is PauseResumeOutcome.NeedsPermission -> res.message
                }
                Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
                getSystemService(NotificationManager::class.java)?.apply {
                    cancel(3002)
                    notify(NOTIFICATION_ID, buildNotification())
                }
            }
            ACTION_OPEN_COMMAND_BOX -> {
                SettingsStore.setBubbleHiddenUntilMs(this, 0L)
                if (bubbleView == null && Settings.canDrawOverlays(this)) {
                    showBubble()
                }
                showCommandPanel()
            }
            ACTION_ASK_KRIYA -> {
                val reply = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_TEXT_REPLY)
                    ?.toString()
                    ?.trim()
                // Refresh notification to clear inline-reply spinner
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, buildNotification())
                if (!reply.isNullOrEmpty()) {
                    handleExternalCommand(reply)
                }
            }
            ACTION_RUN_TASK -> {
                val task = intent.getStringExtra(EXTRA_TASK_TEXT)?.trim()
                if (!task.isNullOrEmpty()) {
                    handleExternalCommand(task)
                }
            }
            ACTION_RUN_ROUTINE -> {
                val routineName = intent.getStringExtra(EXTRA_ROUTINE_NAME)?.trim()
                if (!routineName.isNullOrEmpty()) {
                    serviceScope.launch {
                        val routine = routineRepository.findByTrigger(routineName)
                        if (routine != null) {
                            runRoutine(routine, usedVoice = false)
                        } else {
                            Toast.makeText(applicationContext, "Routine \"$routineName\" not found", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            ACTION_WAKE_WORD_TRIGGER -> {
                triggerWakeWordListening()
            }
        }
        return START_STICKY
    }

    private fun handleExternalCommand(rawCmdText: String) {
        try {
            val cmdText = ConversationContext.resolveFollowUp(rawCmdText)
            val phase1 = CommandParser.parse(cmdText) { appName ->
                appResolver.resolve(appName) != null
            }
            ConversationContext.update(cmdText, phase1)
            val undoCmd = ActivityTracker.computeUndoCommand(this, phase1)
            if (phase1 is ParsedCommand.DarkMode) {
                serviceScope.launch {
                    val existingSkill = skillRepository.findMatchingSkill(cmdText)
                    if (existingSkill != null) {
                        startAgentTask(cmdText, useLlm = true)
                    } else {
                        when (val outcome = actionExecutor.handleCommand(cmdText)) {
                            is ExecutionOutcome.AsyncTask -> {
                                Toast.makeText(applicationContext, outcome.initialMessage, Toast.LENGTH_SHORT).show()
                                val res = outcome.run()
                                val msg = when (res) {
                                    is ActionResult.Success -> res.message
                                    is ActionResult.Failure -> res.reason
                                }
                                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                                if (lastCommandWasVoice) voiceFeedback.speak(msg)
                                historyRepository.record(cmdText, "PhoneControl", msg, 0L)
                            }
                            else -> Unit
                        }
                    }
                }
                return
            }

            if (phase1 !is ParsedCommand.Unknown) {
                when (val outcome = actionExecutor.handleCommand(cmdText)) {
                    is ExecutionOutcome.Executed -> {
                        when (val res = outcome.result) {
                            is ActionResult.Success -> {
                                Toast.makeText(applicationContext, res.message, Toast.LENGTH_SHORT).show()
                                val shouldSpeak = lastCommandWasVoice ||
                                    phase1 is ParsedCommand.StatusQuery ||
                                    phase1 is ParsedCommand.ReadMessages ||
                                    phase1 is ParsedCommand.WhoMessaged
                                if (phase1 is ParsedCommand.PauseKriya || phase1 is ParsedCommand.ResumeKriya) {
                                    getSystemService(NotificationManager::class.java)
                                        ?.notify(NOTIFICATION_ID, buildNotification())
                                }
                                if (shouldSpeak) {
                                    val cmdLang = TeluguNormalizer.detectCommandLanguage(
                                        cmdText,
                                        SettingsStore.getCommandLanguage(this)
                                    )
                                    voiceFeedback.speak(res.message, cmdLang)
                                }
                                if (phase1 is ParsedCommand.ReadMessages &&
                                    res.message.endsWith("Read more?") &&
                                    lastCommandWasVoice
                                ) {
                                    listenForReadMore(phase1.senderQuery, offset = 3)
                                }
                                serviceScope.launch {
                                    historyRepository.record(cmdText, "Phase 1", res.message, 0L)
                                    com.pavan.kriya.data.StatsTracker.recordBackgroundTask(applicationContext)
                                    com.pavan.kriya.data.SuggestionRepository(applicationContext).recordSuccess(cmdText)
                                }
                                val actRec = ActivityRecord(
                                    taskText = cmdText,
                                    understood = cmdText,
                                    steps = listOf(ActivityStep(res.message, true)),
                                    result = res.message,
                                    succeeded = true,
                                    timeTakenMs = 0L,
                                    undoCommand = undoCmd
                                )
                                ActivityTracker.record(actRec)
                                showActivityNotification(actRec)
                                return
                            }
                            is ActionResult.Failure -> {
                                if (phase1 is ParsedCommand.Flashlight ||
                                    phase1 is ParsedCommand.Volume ||
                                    phase1 is ParsedCommand.Ringer ||
                                    phase1 is ParsedCommand.Brightness ||
                                    phase1 is ParsedCommand.DoNotDisturb ||
                                    phase1 is ParsedCommand.RotationLock ||
                                    phase1 is ParsedCommand.ScreenTimeout ||
                                    phase1 is ParsedCommand.StatusQuery ||
                                    phase1 is ParsedCommand.ReadMessages ||
                                    phase1 is ParsedCommand.WhoMessaged ||
                                    phase1 is ParsedCommand.SummarizeMessages ||
                                    phase1 is ParsedCommand.ReplyMessage ||
                                    phase1 is ParsedCommand.PanelToggle ||
                                    phase1 is ParsedCommand.DarkMode ||
                                    phase1 is ParsedCommand.ResumeKriya
                                ) {
                                    Toast.makeText(applicationContext, res.reason, Toast.LENGTH_LONG).show()
                                    if (lastCommandWasVoice) voiceFeedback.speak(res.reason)
                                    return
                                }
                            }
                        }
                    }
                    is ExecutionOutcome.AsyncTask -> {
                        Toast.makeText(applicationContext, outcome.initialMessage, Toast.LENGTH_SHORT).show()
                        if (phase1 is ParsedCommand.SummarizeMessages || lastCommandWasVoice) {
                            voiceFeedback.speak(outcome.initialMessage)
                        }
                        serviceScope.launch {
                            val res = outcome.run()
                            val msg = when (res) {
                                is ActionResult.Success -> res.message
                                is ActionResult.Failure -> res.reason
                            }
                            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
                            if (lastCommandWasVoice || phase1 is ParsedCommand.SummarizeMessages) {
                                voiceFeedback.speak(msg)
                            }
                            historyRepository.record(cmdText, "PhoneControl", msg, 0L)
                        }
                        return
                    }
                    is ExecutionOutcome.NeedsConfirmation -> {
                        if (lastCommandWasVoice) {
                            voiceFeedback.speak("${outcome.pending.summary} Say yes or no.")
                        }
                        if (Settings.canDrawOverlays(this)) {
                            showCommandPanel()
                        }
                        Toast.makeText(
                            applicationContext,
                            outcome.pending.summary,
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                    is ExecutionOutcome.NeedsSimChoice,
                    is ExecutionOutcome.NeedsChoice -> {
                        if (Settings.canDrawOverlays(this)) {
                            showCommandPanel()
                        }
                        Toast.makeText(
                            applicationContext,
                            "Open Kriya bubble to confirm: $cmdText",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                }
            }

            val isScript = cmdText.contains(";")
            if (!isScript && !LlmManager.isReady()) {
                serviceScope.launch {
                    val matched = skillRepository.findMatchingSkill(cmdText)
                    if (matched != null) {
                        startAgentTask(cmdText, useLlm = true)
                    } else {
                        Toast.makeText(applicationContext, "Load the AI model first", Toast.LENGTH_SHORT).show()
                    }
                }
            } else {
                startAgentTask(cmdText, useLlm = !isScript)
            }
        } catch (t: Throwable) {
            CrashLogger.recordCrash(applicationContext, "ExternalCommand", t)
            Toast.makeText(applicationContext, "Command error: ${t.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        isRunning = false
        KriyaAccessibilityService.instance?.onVolumeKillSwitch = null
        stopAgentLoop()
        speechHelper.stop()
        voiceFeedback.shutdown()
        headsetCallback?.let { cb ->
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.unregisterAudioDeviceCallback(cb)
        }
        headsetCallback = null
        automationReceiver?.let { runCatching { unregisterReceiver(it) } }
        automationReceiver = null
        mediaKeyDownJob?.cancel()
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        serviceScope.cancel()
        removePanel()
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        super.onDestroy()
    }

    private fun setupMediaSession() {
        val session = MediaSession(this, "KriyaVoiceSession")
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                .setState(PlaybackState.STATE_PAUSED, 0L, 1f)
                .build()
        )
        session.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                @Suppress("DEPRECATION")
                val keyEvent = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                    ?: return super.onMediaButtonEvent(mediaButtonIntent)
                val code = keyEvent.keyCode
                if (code != KeyEvent.KEYCODE_HEADSETHOOK && code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }

                when (keyEvent.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (keyEvent.repeatCount == 0) {
                            mediaKeyLongPressed = false
                            mediaKeyDownJob?.cancel()
                            mediaKeyDownJob = serviceScope.launch {
                                delay(600L)
                                mediaKeyLongPressed = true
                                triggerVoiceFromMediaButton()
                            }
                        } else if (!mediaKeyLongPressed) {
                            mediaKeyLongPressed = true
                            mediaKeyDownJob?.cancel()
                            triggerVoiceFromMediaButton()
                        }
                        return false
                    }

                    KeyEvent.ACTION_UP -> {
                        mediaKeyDownJob?.cancel()
                        if (mediaKeyLongPressed) {
                            mediaKeyLongPressed = false
                            return true // Consume long-press release; short press falls through normally
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }
                }
                return super.onMediaButtonEvent(mediaButtonIntent)
            }
        })
        session.isActive = true
        mediaSession = session
    }

    private fun triggerVoiceFromMediaButton() {
        if (!HeadsetAudioHelper.hasAnyHeadsetMic(this)) {
            Toast.makeText(applicationContext, "Plug in earphones for voice", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isPanelVisible && Settings.canDrawOverlays(this)) {
            showCommandPanel()
        }
        HeadsetAudioHelper.preferHeadsetMic(this)
        voiceFeedback.playStartChime()
        speechHelper.startListening(
            onPartial = { },
            onFinal = { finalText ->
                voiceFeedback.playEndChime()
                HeadsetAudioHelper.clearPreferredMic(this)
                lastCommandWasVoice = true
                handleExternalCommand(finalText)
            },
            onError = { err ->
                voiceFeedback.playEndChime()
                HeadsetAudioHelper.clearPreferredMic(this)
                voiceFeedback.speak(err)
                Toast.makeText(applicationContext, err, Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun triggerWakeWordListening() {
        if (!HeadsetAudioHelper.hasAnyHeadsetMic(this)) {
            return
        }
        if (!isPanelVisible && Settings.canDrawOverlays(this)) {
            showCommandPanel()
        }
        HeadsetAudioHelper.preferHeadsetMic(this)
        voiceFeedback.playStartChime()
        val timeoutJob = serviceScope.launch {
            delay(6_000L)
            if (speechHelper.isListening()) {
                speechHelper.stop()
                voiceFeedback.playEndChime()
                HeadsetAudioHelper.clearPreferredMic(this@BubbleService)
                Toast.makeText(applicationContext, "Listening timed out", Toast.LENGTH_SHORT).show()
            }
        }
        speechHelper.startListening(
            onPartial = { },
            onFinal = { finalText ->
                timeoutJob.cancel()
                voiceFeedback.playEndChime()
                HeadsetAudioHelper.clearPreferredMic(this)
                lastCommandWasVoice = true
                handleExternalCommand(finalText)
            },
            onError = { err ->
                timeoutJob.cancel()
                voiceFeedback.playEndChime()
                HeadsetAudioHelper.clearPreferredMic(this)
                voiceFeedback.speak(err)
                Toast.makeText(applicationContext, err, Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun listenForReadMore(senderQuery: String?, offset: Int) {
        serviceScope.launch {
            delay(2500L)
            if (!HeadsetAudioHelper.hasAnyHeadsetMic(this@BubbleService)) return@launch
            speechHelper.startListening(
                onPartial = { },
                onFinal = { reply ->
                    val lower = reply.lowercase()
                    if (lower.contains("yes") || lower.contains("more") || lower.contains("read")) {
                        when (val res = actionExecutor.handleReadMessages(senderQuery, offset)) {
                            is ActionResult.Success -> {
                                voiceFeedback.speak(res.message)
                                Toast.makeText(applicationContext, res.message, Toast.LENGTH_LONG).show()
                                if (res.message.endsWith("Read more?")) {
                                    listenForReadMore(senderQuery, offset + 3)
                                }
                            }
                            is ActionResult.Failure -> voiceFeedback.speak(res.reason)
                        }
                    }
                },
                onError = { }
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun showBubble() {
        val sizePx = dp(56)
        val container = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#4F46E5"),
                    Color.parseColor("#8B5CF6"),
                    Color.parseColor("#22D3EE")
                )
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#CCFFFFFF"))
            }
            elevation = dp(8).toFloat()
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_kriya_bubble)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        container.addView(icon, FrameLayout.LayoutParams(sizePx, sizePx))

        val (savedX, savedY) = SettingsStore.getBubblePosition(this, dp(16), dp(160))
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        fun scheduleIdleFade() {
            fadeBubbleJob?.cancel()
            fadeBubbleJob = serviceScope.launch {
                delay(3_000L)
                val targetAlpha = SettingsStore.getBubbleIdleOpacity(this@BubbleService)
                container.animate().alpha(targetAlpha).setDuration(250L).start()
            }
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false
        var longPressed = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    fadeBubbleJob?.cancel()
                    container.animate().cancel()
                    container.alpha = 1f
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    longPressed = false

                    longPressJob?.cancel()
                    longPressJob = serviceScope.launch {
                        delay(600L)
                        if (!moved) {
                            longPressed = true
                            showBubbleQuickMenu(params.x, params.y)
                        }
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                        longPressJob?.cancel()
                    }
                    if (!longPressed) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressJob?.cancel()
                    if (!longPressed) {
                        if (moved) {
                            // Snap to nearest horizontal screen edge and remember position
                            val screenWidth = resources.displayMetrics.widthPixels
                            val margin = dp(8)
                            params.x = if (params.x + sizePx / 2 < screenWidth / 2) {
                                margin
                            } else {
                                (screenWidth - sizePx - margin).coerceAtLeast(margin)
                            }
                            runCatching { windowManager.updateViewLayout(container, params) }
                            SettingsStore.saveBubblePosition(this, params.x, params.y)
                        } else if (event.action == MotionEvent.ACTION_UP) {
                            toggleCommandPanel()
                        }
                        scheduleIdleFade()
                    }
                    true
                }

                else -> false
            }
        }

        bubbleView = container
        bubbleParams = params
        windowManager.addView(container, params)
        scheduleIdleFade()
    }

    private fun showBubbleQuickMenu(anchorX: Int, anchorY: Int) {
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#EE0B0E17"))
                setStroke(dp(1), Color.parseColor("#884F46E5"))
            }
            elevation = dp(8).toFloat()
        }

        fun dismissMenu() {
            runCatching { windowManager.removeView(menu) }
        }

        fun addAction(label: String, colorHex: String, onClick: () -> Unit) {
            val btn = Button(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setBackgroundColor(Color.parseColor(colorHex))
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    dismissMenu()
                    onClick()
                }
            }
            menu.addView(btn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(4)
            })
        }

        addAction("Mic", "#4F46E5") { triggerVoiceFromMediaButton() }
        addAction("Type", "#8B5CF6") { showCommandPanel() }
        addAction("Teach", "#7C3AED") {
            val acc = KriyaAccessibilityService.instance
            if (acc != null) startTeachModeOverlay(acc)
            else Toast.makeText(applicationContext, "Enable Accessibility Service first", Toast.LENGTH_SHORT).show()
        }
        val isPaused = SettingsStore.isKriyaPaused(this)
        addAction(if (isPaused) "Resume" else "Pause", "#0891B2") {
            if (isPaused) KriyaPauseManager.resume(this) else KriyaPauseManager.pause(this)
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
        }
        addAction("Hide", "#475569") {
            SettingsStore.setBubbleHiddenUntilMs(this, System.currentTimeMillis() + 3_600_000L)
            removePanel()
            bubbleView?.let { runCatching { windowManager.removeView(it) } }
            bubbleView = null
            Toast.makeText(applicationContext, "Kriya bubble hidden for 1 hour", Toast.LENGTH_LONG).show()
        }

        val menuParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = (anchorY + dp(62)).coerceAtLeast(dp(48))
        }
        windowManager.addView(menu, menuParams)
        serviceScope.launch {
            delay(5_000L)
            dismissMenu()
        }
    }

    private fun toggleCommandPanel() {
        if (isPanelVisible) {
            removePanel()
        } else {
            showCommandPanel()
        }
    }

    private fun showCommandPanel() {
        if (isPanelVisible) return
        LlmManager.prewarmAsync(applicationContext)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#F20E1020"))
                setStroke(dp(1), Color.parseColor("#1AFFFFFF"))
            }
            elevation = dp(12).toFloat()
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val miniOrb = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#6366F1"),
                    Color.parseColor("#8B5CF6"),
                    Color.parseColor("#22D3EE")
                )
            ).apply {
                shape = GradientDrawable.OVAL
            }
        }
        headerRow.addView(miniOrb, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })

        val titleText = TextView(this).apply {
            text = "Kriya"
            setTextColor(Color.parseColor("#F5F6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val isPausedNow = SettingsStore.isKriyaPaused(this)
        val statusChip = TextView(this).apply {
            text = if (isPausedNow) "Paused" else "Ready"
            setTextColor(Color.parseColor(if (isPausedNow) "#8A8FB5" else "#22C55E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor(if (isPausedNow) "#268A8FB5" else "#2622C55E"))
            }
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#B4B8D6"))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { removePanel() }
        }
        headerRow.addView(titleText)
        headerRow.addView(statusChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        panel.addView(headerRow)

        val statusText = TextView(this).apply {
            text = ""
            visibility = View.GONE
            setTextColor(Color.parseColor("#B4B8D6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(6), 0, dp(4))
        }
        panel.addView(statusText)

        val pillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(4), dp(6), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#161A33"))
                setStroke(dp(1), Color.parseColor("#1AFFFFFF"))
            }
        }

        val inputBox = EditText(this).apply {
            hint = "call amma"
            setHintTextColor(Color.parseColor("#8A8FB5"))
            setTextColor(Color.parseColor("#F5F6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            imeOptions = EditorInfo.IME_ACTION_SEND
            isSingleLine = true
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(4), dp(8), dp(8), dp(8))
        }
        serviceScope.launch {
            val hints = listOf("call amma", "flashlight on", "6 గంటలకు అలారం పెట్టు", "read my new messages")
            var idx = 0
            while (isPanelVisible) {
                if (inputBox.text.isNullOrEmpty()) {
                    inputBox.hint = hints[idx % hints.size]
                    idx++
                }
                delay(2500L)
            }
        }
        pillRow.addView(inputBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val morphBtn = Button(this).apply {
            text = "🎤"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#6366F1"))
            }
        }
        pillRow.addView(morphBtn, LinearLayout.LayoutParams(dp(44), dp(44)))

        panel.addView(
            pillRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply { topMargin = dp(12) }
        )

        val headsetChip = TextView(this).apply {
            setTextColor(Color.parseColor("#B4B8D6"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#161A33"))
            }
        }
        fun refreshHeadsetChip(source: HeadsetSource) {
            headsetChip.text = when (source) {
                is HeadsetSource.Wired -> "🎧 Wired"
                is HeadsetSource.Bluetooth -> "🎧 Bluetooth"
                is HeadsetSource.None -> "🎧 None"
            }
        }
        refreshHeadsetChip(HeadsetAudioHelper.getActiveSource(this))
        onHeadsetChangedUi = { source -> refreshHeadsetChip(source) }
        panel.addView(
            headsetChip,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        )

        val confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }

        val confirmBtn = Button(this).apply {
            text = "Confirm"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#16A34A"))
        }

        val cancelBtn = Button(this).apply {
            text = "Cancel"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC2626"))
        }

        confirmRow.addView(
            confirmBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        )
        confirmRow.addView(
            cancelBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
        )

        val simRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }

        fun launchAgentOrWarn(taskText: String) {
            if (activeAgentJob?.isActive == true) {
                statusText.text = "Kriya is busy"
                Toast.makeText(applicationContext, "Kriya is busy", Toast.LENGTH_SHORT).show()
                return
            }
            val isScript = taskText.contains(";")
            if (!isScript && !LlmManager.isReady()) {
                // Still allow saved skills to run even if model isn't loaded!
                serviceScope.launch {
                    val matchedSkill = skillRepository.findMatchingSkill(taskText)
                    if (matchedSkill != null) {
                        inputBox.setText("")
                        removePanel()
                        startAgentTask(taskText, useLlm = true, usedVoice = lastCommandWasVoice)
                    } else {
                        statusText.text = "Load the AI model first"
                        if (lastCommandWasVoice) voiceFeedback.speak("Load the AI model first")
                        Toast.makeText(applicationContext, "Load the AI model first", Toast.LENGTH_SHORT).show()
                    }
                }
                return
            }
            inputBox.setText("")
            removePanel()
            startAgentTask(taskText, useLlm = !isScript, usedVoice = lastCommandWasVoice)
        }

        fun handleOutcome(outcome: ExecutionOutcome, cmdText: String, fromVoice: Boolean) {
            when (outcome) {
                is ExecutionOutcome.Executed -> {
                    pendingConfirmation = null
                    confirmRow.visibility = View.GONE
                    simRow.visibility = View.GONE
                    simRow.removeAllViews()
                    when (val res = outcome.result) {
                        is ActionResult.Success -> {
                            statusText.text = res.message
                            if (fromVoice) voiceFeedback.speak("Done")
                            inputBox.setText("")
                            removePanel()
                        }
                        is ActionResult.Failure -> {
                            // Phase 1 failed (e.g. app/contact not found) -> fall back to AI planner
                            launchAgentOrWarn(cmdText)
                        }
                    }
                }

                is ExecutionOutcome.NeedsConfirmation -> {
                    pendingConfirmation = outcome.pending
                    simRow.visibility = View.GONE
                    simRow.removeAllViews()
                    statusText.text = outcome.pending.summary
                    confirmRow.visibility = View.VISIBLE
                    if (fromVoice) {
                        voiceFeedback.speak("${outcome.pending.summary} Say yes or no.")
                        speechHelper.startListening(
                            onPartial = { },
                            onFinal = { reply ->
                                val lower = reply.lowercase()
                                if (lower.contains("yes") || lower.contains("okay") || lower.contains("confirm")) {
                                    confirmBtn.performClick()
                                } else if (lower.contains("no") || lower.contains("cancel") || lower.contains("stop")) {
                                    cancelBtn.performClick()
                                }
                            },
                            onError = { }
                        )
                    }
                }

                is ExecutionOutcome.NeedsSimChoice -> {
                    pendingConfirmation = null
                    confirmRow.visibility = View.GONE
                    simRow.removeAllViews()
                    statusText.text = outcome.summary
                    outcome.options.forEach { option ->
                        val simBtn = Button(this).apply {
                            text = option.label
                            setTextColor(Color.WHITE)
                            setBackgroundColor(Color.parseColor("#0284C7"))
                            setOnClickListener {
                                simRow.visibility = View.GONE
                                simRow.removeAllViews()
                                when (val res = option.execute()) {
                                    is ActionResult.Success -> {
                                        statusText.text = res.message
                                        inputBox.setText("")
                                        removePanel()
                                    }
                                    is ActionResult.Failure -> {
                                        statusText.text = res.reason
                                    }
                                }
                            }
                        }
                        simRow.addView(
                            simBtn,
                            LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(4) }
                        )
                    }
                    simRow.visibility = View.VISIBLE
                }

                is ExecutionOutcome.NeedsChoice -> {
                    pendingConfirmation = null
                    confirmRow.visibility = View.GONE
                    simRow.removeAllViews()
                    statusText.text = outcome.summary
                    if (fromVoice) {
                        val names = outcome.options.take(3).joinToString(", ") { it.label.substringBefore(" (") }
                        voiceFeedback.speak("${outcome.summary} $names")
                    }
                    outcome.options.forEach { option ->
                        val choiceBtn = Button(this).apply {
                            text = option.label
                            setTextColor(Color.WHITE)
                            setBackgroundColor(Color.parseColor("#0284C7"))
                            setOnClickListener {
                                simRow.visibility = View.GONE
                                simRow.removeAllViews()
                                handleOutcome(option.nextOutcome(), cmdText, fromVoice)
                            }
                        }
                        simRow.addView(
                            choiceBtn,
                            LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(4) }
                        )
                    }
                    simRow.visibility = View.VISIBLE
                }

                is ExecutionOutcome.AsyncTask -> {
                    statusText.text = outcome.initialMessage
                    if (fromVoice || outcome.initialMessage == "This may take a few seconds") {
                        voiceFeedback.speak(outcome.initialMessage)
                    }
                    serviceScope.launch {
                        val res = outcome.run()
                        val msg = when (res) {
                            is ActionResult.Success -> {
                                inputBox.setText("")
                                res.message
                            }
                            is ActionResult.Failure -> res.reason
                        }
                        statusText.text = msg
                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                        if (fromVoice) {
                            val cmdLang = TeluguNormalizer.detectCommandLanguage(
                                cmdText,
                                SettingsStore.getCommandLanguage(this@BubbleService)
                            )
                            voiceFeedback.speak(msg, cmdLang)
                        }
                        historyRepository.record(cmdText, "PhoneControl", msg, 0L)
                    }
                }
            }
        }

        fun submitCommand(fromVoice: Boolean = false) {
            lastCommandWasVoice = fromVoice
            val rawText = inputBox.text?.toString().orEmpty().trim()
            if (rawText.isEmpty()) return
            val cmdText = ConversationContext.resolveFollowUp(rawText)

            // A. If waiting for a missing memory value (e.g. "What is your playlist?")
            missingMemoryKeyToSave?.let { key ->
                val answer = cmdText
                val originalTask = pendingTaskAfterMemory
                missingMemoryKeyToSave = null
                pendingTaskAfterMemory = null
                serviceScope.launch {
                    when (val memRes = memoryRepository.saveFavorite(key, answer)) {
                        is MemoryTeachResult.Saved -> {
                            statusText.text = memRes.confirmation
                            if (fromVoice) voiceFeedback.speak(memRes.confirmation)
                            inputBox.setText("")
                            if (!originalTask.isNullOrBlank()) {
                                val resolved = memoryRepository.resolvePlaceholders(originalTask)
                                removePanel()
                                launchAgentOrWarn(resolved)
                            }
                        }
                        is MemoryTeachResult.Refused -> {
                            statusText.text = memRes.reason
                            if (fromVoice) voiceFeedback.speak(memRes.reason)
                        }
                        else -> Unit
                    }
                }
                return
            }

            // B. If currently creating a routine step-by-step
            creatingRoutineName?.let { rName ->
                if (cmdText.equals("done", ignoreCase = true) || cmdText.equals("save", ignoreCase = true)) {
                    val steps = creatingRoutineSteps.toList()
                    creatingRoutineName = null
                    creatingRoutineSteps.clear()
                    if (steps.isEmpty()) {
                        statusText.text = "Routine cancelled (no steps added)."
                        inputBox.setText("")
                        return
                    }
                    serviceScope.launch {
                        routineRepository.createOrUpdateRoutine(rName, steps)
                        val msg = "Saved routine \"$rName\" (${steps.size} steps)"
                        statusText.text = msg
                        if (fromVoice) {
                            val cmdLang = TeluguNormalizer.detectCommandLanguage(
                                cmdText,
                                SettingsStore.getCommandLanguage(this@BubbleService)
                            )
                            voiceFeedback.speak(msg, cmdLang)
                        }
                        inputBox.setText("")
                    }
                } else {
                    creatingRoutineSteps.add(cmdText)
                    val msg = "Routine \"$rName\" step ${creatingRoutineSteps.size}: $cmdText (add next or say 'done')"
                    statusText.text = msg
                    if (fromVoice) voiceFeedback.speak("Added step ${creatingRoutineSteps.size}")
                    inputBox.setText("")
                }
                return
            }

            // C. Start creating a new routine ("create routine good morning")
            val createRoutineMatch = Regex("""^create\s+routine\s+(.+)$""", RegexOption.IGNORE_CASE)
                .matchEntire(cmdText)
            if (createRoutineMatch != null) {
                val rName = createRoutineMatch.groupValues[1].trim()
                if (rName.isNotEmpty()) {
                    creatingRoutineName = rName
                    creatingRoutineSteps.clear()
                    val msg = "Creating routine \"$rName\". Add steps one by one, then say 'done'."
                    statusText.text = msg
                    if (fromVoice) voiceFeedback.speak(msg)
                    inputBox.setText("")
                    return
                }
            }

            // D. Schedule routine ("run good morning every day at 7:00")
            val scheduleMatch = Regex(
                """^(?:run\s+)?(.+?)\s+every\s+day\s+at\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?$""",
                RegexOption.IGNORE_CASE
            ).matchEntire(cmdText)
            if (scheduleMatch != null) {
                val rName = scheduleMatch.groupValues[1].trim()
                var hour = scheduleMatch.groupValues[2].toIntOrNull() ?: 7
                val min = scheduleMatch.groupValues[3].toIntOrNull() ?: 0
                val mer = scheduleMatch.groupValues[4].lowercase()
                if (mer == "pm" && hour in 1..11) hour += 12
                if (mer == "am" && hour == 12) hour = 0

                serviceScope.launch {
                    val routine = routineRepository.findByTrigger(rName)
                    if (routine == null) {
                        statusText.text = "Routine \"$rName\" not found"
                    } else {
                        val updated = routine.copy(scheduleHour = hour, scheduleMinute = min)
                        routineRepository.updateRoutine(updated)
                        RoutineScheduler.scheduleDaily(applicationContext, updated, hour, min)
                        val msg = "Scheduled \"${routine.name}\" daily at %02d:%02d".format(hour, min)
                        statusText.text = msg
                        if (fromVoice) {
                            val cmdLang = TeluguNormalizer.detectCommandLanguage(
                                cmdText,
                                SettingsStore.getCommandLanguage(this@BubbleService)
                            )
                            voiceFeedback.speak(msg, cmdLang)
                        }
                        inputBox.setText("")
                    }
                }
                return
            }

            // E. Memory teach command ("remember that...", "my playlist is...", "amma means Mom")
            serviceScope.launch {
                when (val memRes = memoryRepository.tryTeachFromCommand(cmdText)) {
                    is MemoryTeachResult.Saved -> {
                        statusText.text = memRes.confirmation
                        if (fromVoice) voiceFeedback.speak(memRes.confirmation)
                        inputBox.setText("")
                        return@launch
                    }
                    is MemoryTeachResult.Refused -> {
                        statusText.text = memRes.reason
                        if (fromVoice) voiceFeedback.speak(memRes.reason)
                        inputBox.setText("")
                        return@launch
                    }
                    MemoryTeachResult.NotMemoryCommand -> Unit
                }

                // F. Routine trigger ("good morning", "run good morning")
                val matchedRoutine = routineRepository.findByTrigger(cmdText)
                if (matchedRoutine != null) {
                    inputBox.setText("")
                    removePanel()
                    runRoutine(matchedRoutine, usedVoice = fromVoice)
                    return@launch
                }

                // G. Check for missing favorite ("play my playlist" with none saved)
                val missingKey = memoryRepository.findMissingFavoriteKey(cmdText)
                if (missingKey != null) {
                    missingMemoryKeyToSave = missingKey
                    pendingTaskAfterMemory = cmdText
                    val askMsg = "What is your ${missingKey.removePrefix("my ").trim()}?"
                    statusText.text = askMsg
                    if (fromVoice) voiceFeedback.speak(askMsg)
                    inputBox.setText("")
                    return@launch
                }

                // H. Apply personal memory placeholders before Phase 1 / Skills / Planner
                val resolvedCmd = memoryRepository.resolvePlaceholders(cmdText)
                val phase1 = CommandParser.parse(resolvedCmd) { appName ->
                    appResolver.resolve(appName) != null
                }
                if (phase1 is ParsedCommand.Unknown) {
                    launchAgentOrWarn(resolvedCmd)
                    return@launch
                }

                handleOutcome(actionExecutor.handleCommand(resolvedCmd), resolvedCmd, fromVoice)
            }
        }

        confirmBtn.setOnClickListener {
            val pending = pendingConfirmation ?: return@setOnClickListener
            pendingConfirmation = null
            confirmRow.visibility = View.GONE
            when (val res = pending.execute()) {
                is ActionResult.Success -> {
                    statusText.text = res.message
                    inputBox.setText("")
                    removePanel()
                }
                is ActionResult.Failure -> {
                    statusText.text = res.reason
                }
            }
        }

        cancelBtn.setOnClickListener {
            pendingConfirmation = null
            confirmRow.visibility = View.GONE
            statusText.text = "Cancelled."
        }

        inputBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                morphBtn.text = if (s.isNullOrBlank()) "🎤" else "➤"
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        inputBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCommand()
                true
            } else {
                false
            }
        }

        morphBtn.setOnClickListener {
            val hasText = !inputBox.text.isNullOrBlank()
            if (hasText) {
                submitCommand()
            } else {
                if (!HeadsetAudioHelper.hasAnyHeadsetMic(this@BubbleService)) {
                    statusText.visibility = View.VISIBLE
                    statusText.text = "No headset – type instead"
                    return@setOnClickListener
                }
                if (speechHelper.isListening()) {
                    speechHelper.stop()
                    voiceFeedback.playEndChime()
                    HeadsetAudioHelper.clearPreferredMic(this@BubbleService)
                    morphBtn.text = "🎤"
                    return@setOnClickListener
                }
                HeadsetAudioHelper.preferHeadsetMic(this@BubbleService)
                voiceFeedback.playStartChime()
                statusText.visibility = View.VISIBLE
                statusText.text = "Listening…"
                speechHelper.startListening(
                    onPartial = { partial ->
                        inputBox.setText(partial)
                        inputBox.setSelection(partial.length)
                    },
                    onFinal = { finalText ->
                        voiceFeedback.playEndChime()
                        HeadsetAudioHelper.clearPreferredMic(this@BubbleService)
                        inputBox.setText(finalText)
                        inputBox.setSelection(finalText.length)
                        voiceFeedback.speak("Okay")
                        submitCommand(fromVoice = true)
                    },
                    onError = { err ->
                        voiceFeedback.playEndChime()
                        HeadsetAudioHelper.clearPreferredMic(this@BubbleService)
                        statusText.visibility = View.VISIBLE
                        statusText.text = err
                        voiceFeedback.speak(err)
                    }
                )
            }
        }

        panel.addView(confirmRow)
        panel.addView(simRow)

        ActivityTracker.latest.value?.let { latest ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#161A33"))
                    setStroke(dp(1), Color.parseColor("#1AFFFFFF"))
                }
            }
            val titleTv = TextView(this).apply {
                text = "${if (latest.succeeded) "✓" else "✕"} ${latest.understood} (${latest.timeTakenMs}ms)"
                setTextColor(Color.parseColor(if (latest.succeeded) "#22C55E" else "#F59E0B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            val resTv = TextView(this).apply {
                text = latest.failedStepPlain?.let { "Failed: $it" } ?: latest.result
                setTextColor(Color.parseColor("#B4B8D6"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            card.addView(titleTv)
            card.addView(resTv)
            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            val runAgainBtn = Button(this).apply {
                text = if (latest.succeeded) "Run again" else "Retry"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setBackgroundColor(Color.parseColor("#6366F1"))
                setOnClickListener {
                    inputBox.setText(latest.taskText)
                    submitCommand()
                }
            }
            btnRow.addView(runAgainBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            latest.undoCommand?.let { undo ->
                val undoBtn = Button(this).apply {
                    text = "Undo"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setBackgroundColor(Color.parseColor("#475569"))
                    setOnClickListener {
                        if (!ActivityTracker.executeUndo(this@BubbleService, undo)) {
                            inputBox.setText(undo)
                            submitCommand()
                        }
                    }
                }
                btnRow.addView(undoBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
            }
            card.addView(btnRow)
            panel.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            })
        }

        val panelWidthPx = minOf(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            dp(360)
        )
        val params = WindowManager.LayoutParams(
            panelWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            y = dp(48)
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        fun setPanelFocusable(focusable: Boolean) {
            val view = commandPanelView ?: return
            params.flags = if (focusable) {
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            }
            runCatching { windowManager.updateViewLayout(view, params) }
        }

        inputBox.setOnClickListener {
            setPanelFocusable(true)
            inputBox.requestFocus()
            inputBox.post {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(inputBox, InputMethodManager.SHOW_IMPLICIT)
            }
        }

        inputBox.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                setPanelFocusable(false)
            }
        }

        commandPanelView = panel
        commandPanelParams = params
        isPanelVisible = true
        windowManager.addView(panel, params)
    }

    private fun removePanel() {
        onHeadsetChangedUi = null
        pendingConfirmation = null
        commandPanelView?.let { runCatching { windowManager.removeView(it) } }
        commandPanelView = null
        commandPanelParams = null
        isPanelVisible = false
    }

    private fun startAgentTask(
        task: String,
        useLlm: Boolean = task.contains(";").not(),
        usedVoice: Boolean = false
    ) {
        if (SettingsStore.isKriyaPaused(this)) {
            val pausedMsg = "Kriya is paused. Say resume Kriya"
            Toast.makeText(applicationContext, pausedMsg, Toast.LENGTH_LONG).show()
            if (usedVoice) voiceFeedback.speak(pausedMsg)
            return
        }
        if (activeAgentJob?.isActive == true) {
            Toast.makeText(applicationContext, "Kriya is busy", Toast.LENGTH_SHORT).show()
            return
        }

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#E60B0E17"))
                setStroke(dp(1), Color.parseColor("#884F46E5"))
            }
            elevation = dp(10).toFloat()
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val stepText = TextView(this).apply {
            text = "Starting \"$task\"…"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val collapseBtn = Button(this).apply {
            text = "▾"
            setTextColor(Color.parseColor("#22D3EE"))
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }

        val stopBtn = Button(this).apply {
            text = "Stop"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#EF4444"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { stopAgentLoop() }
        }

        topRow.addView(stepText)
        topRow.addView(collapseBtn)
        topRow.addView(stopBtn)
        overlay.addView(topRow)

        val confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        val confirmBtn = Button(this).apply {
            text = "Confirm"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#16A34A"))
        }
        val cancelBtn = Button(this).apply {
            text = "Cancel"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#64748B"))
        }
        confirmRow.addView(
            confirmBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
        )
        confirmRow.addView(
            cancelBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            }
        )
        overlay.addView(confirmRow)

        val overlayParams = WindowManager.LayoutParams(
            dp(300),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        agentOverlayView = overlay
        windowManager.addView(overlay, overlayParams)

        val agentExecutor = AgentActionExecutor(applicationContext)
        val planner = if (useLlm) TaskPlanner(applicationContext) else null
        activePlanner = planner

        activeAgentJob = serviceScope.launch {
            val taskStartMs = System.currentTimeMillis()
            var scriptToRun = task
            var riskTier = SafetyGuardrails.classifyPlan(task, task)
            try {
                val cooldownSec = SafetyGuardrails.cooldownRemainingSeconds()
                if (cooldownSec > 0) {
                    val msg = "Cooldown active (${cooldownSec}s left after 2 failed tasks)"
                    Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
                    safetyLogRepository.record(task, "-", 0, riskTier.name, "Cooldown")
                    removeAgentOverlay()
                    return@launch
                }

                var usedSavedSkill = false

                if (planner != null) {
                    val matchedSkill = skillRepository.findMatchingSkill(task)
                    if (matchedSkill != null) {
                        usedSavedSkill = true
                        scriptToRun = matchedSkill.resolvedScript
                        stepText.text = "⚡ Used saved skill: $scriptToRun"
                        if (usedVoice) voiceFeedback.speak("Okay, $scriptToRun")
                        delay(900L)
                    } else {
                        val timerJob = launch {
                            var sec = 0
                            while (true) {
                                stepText.text = "Planning… (${sec}s)"
                                delay(1000L)
                                sec++
                            }
                        }
                        val planResult = try {
                            planner.plan(task)
                        } finally {
                            timerJob.cancel()
                        }

                        if (planResult.isFailure) {
                            val errMsg = planResult.exceptionOrNull()?.localizedMessage ?: "Planning failed"
                            historyRepository.record(
                                taskText = task,
                                planScript = "",
                                outcome = "Failed: $errMsg",
                                timeTakenMs = System.currentTimeMillis() - taskStartMs
                            )
                            Toast.makeText(applicationContext, errMsg, Toast.LENGTH_LONG).show()
                            removeAgentOverlay()
                            return@launch
                        }

                        scriptToRun = planResult.getOrThrow()
                        stepText.text = "Plan: $scriptToRun"
                        if (usedVoice) voiceFeedback.speak("Okay, $scriptToRun")
                        delay(900L)
                    }
                }

                val blockedMsg = SafetyGuardrails.planTouchesBlockedApp(applicationContext, scriptToRun, appResolver)
                if (blockedMsg != null) {
                    Toast.makeText(applicationContext, blockedMsg, Toast.LENGTH_LONG).show()
                    if (usedVoice) voiceFeedback.speak(blockedMsg)
                    safetyLogRepository.record(task, "-", 0, "BLOCKED", blockedMsg)
                    removeAgentOverlay()
                    return@launch
                }

                riskTier = SafetyGuardrails.classifyPlan(scriptToRun, task)
                if (riskTier == RiskTier.MEDIUM || riskTier == RiskTier.HIGH) {
                    val plainPreview = SafetyGuardrails.describePlanInPlainWords(scriptToRun)
                    val previewDecision = CompletableDeferred<Boolean>()
                    stepText.text = if (riskTier == RiskTier.HIGH) {
                        "HIGH RISK — Tap Confirm after 5s:\n$plainPreview"
                    } else {
                        "Plan preview:\n$plainPreview"
                    }
                    confirmBtn.text = if (riskTier == RiskTier.HIGH) "Confirm (5s)" else "Run"
                    cancelBtn.text = "Cancel"
                    confirmRow.visibility = View.VISIBLE
                    confirmBtn.isEnabled = riskTier != RiskTier.HIGH

                    val countdownJob = if (riskTier == RiskTier.HIGH) {
                        launch {
                            for (sec in 5 downTo 1) {
                                confirmBtn.text = "Confirm (${sec}s)"
                                delay(1000L)
                            }
                            confirmBtn.text = "Confirm"
                            confirmBtn.isEnabled = true
                        }
                    } else null

                    confirmBtn.setOnClickListener {
                        countdownJob?.cancel()
                        confirmRow.visibility = View.GONE
                        if (!previewDecision.isCompleted) previewDecision.complete(true)
                    }
                    cancelBtn.setOnClickListener {
                        countdownJob?.cancel()
                        confirmRow.visibility = View.GONE
                        if (!previewDecision.isCompleted) previewDecision.complete(false)
                    }
                    if (usedVoice && riskTier == RiskTier.MEDIUM) {
                        voiceFeedback.speak("Plan: $plainPreview. Say yes or no.")
                        speechHelper.startListening(
                            onPartial = { },
                            onFinal = { reply ->
                                val lower = reply.lowercase()
                                if (lower.contains("yes") || lower.contains("okay") || lower.contains("run")) {
                                    confirmBtn.performClick()
                                } else if (lower.contains("no") || lower.contains("cancel") || lower.contains("stop")) {
                                    cancelBtn.performClick()
                                }
                            },
                            onError = { }
                        )
                    } else if (usedVoice && riskTier == RiskTier.HIGH) {
                        voiceFeedback.speak("High risk action. Please tap Confirm on screen.")
                    }

                    val approved = previewDecision.await()
                    confirmBtn.isEnabled = true
                    confirmBtn.text = "Confirm"
                    if (!approved) {
                        safetyLogRepository.record(task, "-", 0, riskTier.name, "Cancelled")
                        removeAgentOverlay()
                        return@launch
                    }
                }

                val preferredPkg = agentExecutor.findMentionedApp(scriptToRun)?.packageName
                    ?: agentExecutor.findMentionedApp(task)?.packageName

                val brain = ScriptedBrain.fromScript(scriptToRun)
                val loop = AgentLoop(brain = brain, executor = agentExecutor)
                activeAgentLoop = loop

                val result = loop.run(
                    task = task,
                    onStatusUpdate = { status -> stepText.text = status },
                    onConfirmSensitiveTap = { label ->
                        val decision = CompletableDeferred<Boolean>()
                        stepText.text = "Confirm sensitive tap on \"$label\"?"
                        confirmRow.visibility = View.VISIBLE
                        confirmBtn.setOnClickListener {
                            confirmRow.visibility = View.GONE
                            if (!decision.isCompleted) decision.complete(true)
                        }
                        cancelBtn.setOnClickListener {
                            confirmRow.visibility = View.GONE
                            if (!decision.isCompleted) decision.complete(false)
                        }
                        if (usedVoice) {
                            voiceFeedback.speak("Confirm tapping $label? Say yes or no.")
                            speechHelper.startListening(
                                onPartial = { },
                                onFinal = { reply ->
                                    val lower = reply.lowercase()
                                    if (lower.contains("yes") || lower.contains("okay") || lower.contains("confirm")) {
                                        confirmRow.visibility = View.GONE
                                        if (!decision.isCompleted) decision.complete(true)
                                    } else if (lower.contains("no") || lower.contains("cancel") || lower.contains("stop")) {
                                        confirmRow.visibility = View.GONE
                                        if (!decision.isCompleted) decision.complete(false)
                                    }
                                },
                                onError = { }
                            )
                        }
                        decision.await()
                    },
                    onBeforeScreenRead = {
                        if (isPanelVisible) {
                            removePanel()
                        }
                        agentOverlayView?.visibility = View.GONE
                        delay(600L)
                    },
                    onAfterScreenRead = {
                        agentOverlayView?.visibility = View.VISIBLE
                    },
                    initialPreferredPackage = preferredPkg,
                    onRecoveryAction = if (planner != null) {
                        { failedStep, screen, history ->
                            planner.recoverStep(task, failedStep, screen, history)
                        }
                    } else {
                        null
                    }
                )

                val elapsedMs = System.currentTimeMillis() - taskStartMs
                val stepsCount = when (result) {
                    is AgentLoopResult.Completed -> result.steps
                    is AgentLoopResult.Failed -> result.steps
                    is AgentLoopResult.Stopped -> result.steps
                }
                SafetyGuardrails.recordTaskOutcome(result is AgentLoopResult.Completed)
                val finalMsg = when (result) {
                    is AgentLoopResult.Completed -> {
                        if (useLlm && !usedSavedSkill) {
                            skillRepository.saveFromSuccessfulTask(task, scriptToRun)
                        }
                        if (usedVoice) voiceFeedback.speak("Done")
                        "Agent done (${result.steps} steps): ${result.message}"
                    }
                    is AgentLoopResult.Failed -> {
                        if (usedVoice) voiceFeedback.speak(result.reason)
                        "Agent failed: ${result.reason}"
                    }
                    is AgentLoopResult.Stopped -> "Agent stopped (${result.steps} steps)"
                }
                historyRepository.record(
                    taskText = task,
                    planScript = scriptToRun,
                    outcome = finalMsg,
                    timeTakenMs = elapsedMs
                )
                val stepLabels = scriptToRun.split(";").map { it.trim() }.filter { it.isNotEmpty() && !it.equals("done", true) }
                val stepResults = stepLabels.mapIndexed { idx, lbl ->
                    ActivityStep(lbl, result is AgentLoopResult.Completed || idx < stepsCount - 1)
                }
                val actRec = ActivityRecord(
                    taskText = task,
                    understood = SafetyGuardrails.describePlanInPlainWords(scriptToRun).ifBlank { task },
                    steps = stepResults,
                    result = finalMsg,
                    succeeded = result is AgentLoopResult.Completed,
                    failedStepPlain = (result as? AgentLoopResult.Failed)?.reason,
                    timeTakenMs = elapsedMs,
                    undoCommand = null
                )
                ActivityTracker.record(actRec)
                showActivityNotification(actRec)
                com.pavan.kriya.data.StatsTracker.recordBackgroundTask(applicationContext)
                if (result is AgentLoopResult.Completed) {
                    serviceScope.launch {
                        com.pavan.kriya.data.SuggestionRepository(applicationContext).recordSuccess(task)
                    }
                }
                safetyLogRepository.record(
                    taskText = task,
                    appName = preferredPkg ?: "-",
                    stepsCount = stepsCount,
                    riskTier = riskTier.name,
                    outcome = finalMsg
                )
                val toastLength = if (result is AgentLoopResult.Failed) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                Toast.makeText(applicationContext, finalMsg, toastLength).show()
                stepText.text = finalMsg
                delay(1500L)
                overlay.animate().alpha(0f).setDuration(300L).start()
                delay(300L)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                CrashLogger.recordCrash(applicationContext, "AgentTask", t)
                historyRepository.record(
                    taskText = task,
                    planScript = scriptToRun,
                    outcome = "Crashed: ${t.localizedMessage}",
                    timeTakenMs = System.currentTimeMillis() - taskStartMs
                )
                Toast.makeText(
                    applicationContext,
                    "Kriya stopped task due to error: ${t.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                activePlanner = null
                activeAgentLoop = null
                removeAgentOverlay()
            }
        }
    }

    private fun startTeachModeOverlay(accessibility: KriyaAccessibilityService) {
        stopAgentLoop()
        accessibility.startTeachRecording()

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#E61E1B4B"))
                setStroke(dp(1), Color.parseColor("#A855F7"))
            }
            elevation = dp(8).toFloat()
        }

        val infoText = TextView(this).apply {
            text = "Recording Teach Mode… Tap & type in your app, then tap Save."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        overlay.addView(infoText)

        val nameInput = EditText(this).apply {
            hint = "Skill name (e.g. search {query} on YouTube)"
            setHintTextColor(Color.parseColor("#CBD5E1"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            visibility = View.GONE
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        overlay.addView(nameInput)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }

        val saveBtn = Button(this).apply {
            text = "Stop & Save"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#16A34A"))
        }

        val cancelBtn = Button(this).apply {
            text = "Cancel"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC2626"))
        }

        btnRow.addView(
            saveBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
        )
        btnRow.addView(
            cancelBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
        )
        overlay.addView(btnRow)

        val overlayParams = WindowManager.LayoutParams(
            dp(300),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        agentOverlayView = overlay
        windowManager.addView(overlay, overlayParams)

        var recordedScript: String? = null
        saveBtn.setOnClickListener {
            if (recordedScript == null) {
                recordedScript = accessibility.stopTeachRecording()
                if (recordedScript.isNullOrBlank()) {
                    Toast.makeText(applicationContext, "No steps recorded", Toast.LENGTH_SHORT).show()
                    removeAgentOverlay()
                    return@setOnClickListener
                }
                infoText.text = "Recorded: $recordedScript\nEnter skill name:"
                nameInput.visibility = View.VISIBLE
                saveBtn.text = "Save Skill"
                overlayParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                runCatching { windowManager.updateViewLayout(overlay, overlayParams) }
                nameInput.requestFocus()
            } else {
                val skillName = nameInput.text?.toString().orEmpty().trim()
                val script = recordedScript.orEmpty()
                if (skillName.isEmpty()) {
                    Toast.makeText(applicationContext, "Enter a skill name", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                serviceScope.launch {
                    skillRepository.saveCustomSkill(skillName, script)
                    Toast.makeText(applicationContext, "Saved skill \"$skillName\"", Toast.LENGTH_SHORT).show()
                    removeAgentOverlay()
                }
            }
        }

        cancelBtn.setOnClickListener {
            accessibility.stopTeachRecording()
            removeAgentOverlay()
        }
    }

    private fun stopAgentLoop() {
        activePlanner?.cancelActiveCall()
        activePlanner = null
        activeAgentLoop?.requestStop()
        activeAgentLoop = null
        activeAgentJob?.cancel()
        activeAgentJob = null
        voiceFeedback.stop()
        speechHelper.stop()
        removeAgentOverlay()
    }

    private enum class RoutineFailureChoice { RETRY, SKIP, STOP }

    private fun runRoutine(routine: RoutineEntity, usedVoice: Boolean) {
        if (activeAgentJob?.isActive == true) {
            Toast.makeText(applicationContext, "Kriya is busy", Toast.LENGTH_SHORT).show()
            return
        }

        val steps = routine.stepList()
        if (steps.isEmpty()) {
            Toast.makeText(applicationContext, "Routine \"${routine.name}\" has no steps", Toast.LENGTH_SHORT).show()
            return
        }

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#E60F172A"))
                setStroke(dp(1), Color.parseColor("#F59E0B"))
            }
            elevation = dp(8).toFloat()
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stepText = TextView(this).apply {
            text = "Routine: ${routine.name} (0/${steps.size})"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val stopBtn = Button(this).apply {
            text = "Stop"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC2626"))
            setOnClickListener { stopAgentLoop() }
        }
        topRow.addView(stepText)
        topRow.addView(stopBtn)
        overlay.addView(topRow)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        overlay.addView(actionRow)

        val overlayParams = WindowManager.LayoutParams(
            dp(310),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        agentOverlayView = overlay
        windowManager.addView(overlay, overlayParams)

        val agentExecutor = AgentActionExecutor(applicationContext)
        val planner = TaskPlanner(applicationContext)
        activePlanner = planner

        activeAgentJob = serviceScope.launch {
            val startMs = System.currentTimeMillis()
            if (usedVoice) voiceFeedback.speak("Running ${routine.name}")
            try {
                for (i in steps.indices) {
                    val rawStep = steps[i]
                    val resolvedStep = memoryRepository.resolvePlaceholders(rawStep)
                    var doneWithStep = false

                    while (!doneWithStep) {
                        stepText.text = "Routine: ${routine.name} (${i + 1}/${steps.size})\n$resolvedStep"
                        val lower = resolvedStep.lowercase()

                        // Pause / wait step
                        if (lower.startsWith("wait ") || lower.startsWith("pause ")) {
                            val ms = resolvedStep.substringAfter(" ").trim().toLongOrNull() ?: 1000L
                            delay(ms.coerceIn(100L, 10_000L))
                            doneWithStep = true
                            continue
                        }

                        // Phase 1 command check
                        val phase1 = CommandParser.parse(resolvedStep) { appName ->
                            appResolver.resolve(appName) != null
                        }
                        var stepError: String? = null

                        if (phase1 !is ParsedCommand.Unknown) {
                            when (val outcome = actionExecutor.handleCommand(resolvedStep)) {
                                is ExecutionOutcome.Executed -> {
                                    when (val res = outcome.result) {
                                        is ActionResult.Success -> doneWithStep = true
                                        is ActionResult.Failure -> stepError = res.reason
                                    }
                                }
                                is ExecutionOutcome.NeedsConfirmation -> {
                                    val decision = CompletableDeferred<Boolean>()
                                    stepText.text = outcome.pending.summary
                                    actionRow.removeAllViews()
                                    val okBtn = Button(this@BubbleService).apply {
                                        text = "Confirm"
                                        setTextColor(Color.WHITE)
                                        setBackgroundColor(Color.parseColor("#16A34A"))
                                        setOnClickListener {
                                            actionRow.visibility = View.GONE
                                            if (!decision.isCompleted) decision.complete(true)
                                        }
                                    }
                                    val noBtn = Button(this@BubbleService).apply {
                                        text = "Skip"
                                        setTextColor(Color.WHITE)
                                        setBackgroundColor(Color.parseColor("#64748B"))
                                        setOnClickListener {
                                            actionRow.visibility = View.GONE
                                            if (!decision.isCompleted) decision.complete(false)
                                        }
                                    }
                                    actionRow.addView(okBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                                    actionRow.addView(noBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                                    actionRow.visibility = View.VISIBLE
                                    if (decision.await()) {
                                        val res = outcome.pending.execute()
                                        if (res is ActionResult.Success) doneWithStep = true
                                        else if (res is ActionResult.Failure) stepError = res.reason
                                    } else {
                                        doneWithStep = true
                                    }
                                }
                                is ExecutionOutcome.AsyncTask -> {
                                    when (val res = outcome.run()) {
                                        is ActionResult.Success -> doneWithStep = true
                                        is ActionResult.Failure -> stepError = res.reason
                                    }
                                }
                                else -> stepError = "Needs manual selection"
                            }
                        } else {
                            // Skill -> ScriptedBrain -> Planner
                            val script = if (resolvedStep.contains(";")) {
                                resolvedStep
                            } else {
                                val skill = skillRepository.findMatchingSkill(resolvedStep)
                                if (skill != null) {
                                    skill.resolvedScript
                                } else if (LlmManager.isReady()) {
                                    val planned = planner.plan(resolvedStep)
                                    if (planned.isSuccess) planned.getOrThrow()
                                    else {
                                        stepError = planned.exceptionOrNull()?.localizedMessage ?: "Planning failed"
                                        ""
                                    }
                                } else {
                                    stepError = "Load the AI model first"
                                    ""
                                }
                            }

                            if (stepError == null && script.isNotEmpty()) {
                                val preferredPkg = agentExecutor.findMentionedApp(script)?.packageName
                                    ?: agentExecutor.findMentionedApp(resolvedStep)?.packageName
                                val loop = AgentLoop(
                                    brain = ScriptedBrain.fromScript(script),
                                    executor = agentExecutor
                                )
                                activeAgentLoop = loop
                                val res = loop.run(
                                    task = resolvedStep,
                                    onStatusUpdate = { st ->
                                        stepText.text = "Routine: ${routine.name} (${i + 1}/${steps.size})\n$st"
                                    },
                                    onConfirmSensitiveTap = { label ->
                                        val decision = CompletableDeferred<Boolean>()
                                        stepText.text = "Confirm tapping \"$label\"?"
                                        actionRow.removeAllViews()
                                        val okBtn = Button(this@BubbleService).apply {
                                            text = "Confirm"
                                            setTextColor(Color.WHITE)
                                            setBackgroundColor(Color.parseColor("#16A34A"))
                                            setOnClickListener {
                                                actionRow.visibility = View.GONE
                                                if (!decision.isCompleted) decision.complete(true)
                                            }
                                        }
                                        val noBtn = Button(this@BubbleService).apply {
                                            text = "Cancel"
                                            setTextColor(Color.WHITE)
                                            setBackgroundColor(Color.parseColor("#DC2626"))
                                            setOnClickListener {
                                                actionRow.visibility = View.GONE
                                                if (!decision.isCompleted) decision.complete(false)
                                            }
                                        }
                                        actionRow.addView(okBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                                        actionRow.addView(noBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                                        actionRow.visibility = View.VISIBLE
                                        decision.await()
                                    },
                                    onBeforeScreenRead = {
                                        agentOverlayView?.visibility = View.GONE
                                        delay(600L)
                                    },
                                    onAfterScreenRead = {
                                        agentOverlayView?.visibility = View.VISIBLE
                                    },
                                    initialPreferredPackage = preferredPkg
                                )
                                when (res) {
                                    is AgentLoopResult.Completed -> doneWithStep = true
                                    is AgentLoopResult.Failed -> stepError = res.reason
                                    is AgentLoopResult.Stopped -> return@launch
                                }
                            }
                        }

                        if (!doneWithStep && stepError != null) {
                            val choice = CompletableDeferred<RoutineFailureChoice>()
                            stepText.text = "Step failed: $stepError"
                            actionRow.removeAllViews()
                            listOf(
                                "Retry" to RoutineFailureChoice.RETRY,
                                "Skip" to RoutineFailureChoice.SKIP,
                                "Stop" to RoutineFailureChoice.STOP
                            ).forEach { (btnLabel, valChoice) ->
                                val btn = Button(this@BubbleService).apply {
                                    text = btnLabel
                                    setTextColor(Color.WHITE)
                                    setBackgroundColor(Color.parseColor("#334155"))
                                    setOnClickListener {
                                        actionRow.visibility = View.GONE
                                        if (!choice.isCompleted) choice.complete(valChoice)
                                    }
                                }
                                actionRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                            }
                            actionRow.visibility = View.VISIBLE
                            when (choice.await()) {
                                RoutineFailureChoice.RETRY -> Unit
                                RoutineFailureChoice.SKIP -> doneWithStep = true
                                RoutineFailureChoice.STOP -> return@launch
                            }
                        }
                    }
                    delay(500L)
                }

                val elapsed = System.currentTimeMillis() - startMs
                historyRepository.record(routine.name, steps.joinToString("; "), "Routine completed", elapsed)
                if (usedVoice) voiceFeedback.speak("Done")
                Toast.makeText(applicationContext, "Routine \"${routine.name}\" complete", Toast.LENGTH_SHORT).show()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                CrashLogger.recordCrash(applicationContext, "Routine:${routine.name}", t)
                Toast.makeText(applicationContext, "Routine error: ${t.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                activePlanner = null
                activeAgentLoop = null
                removeAgentOverlay()
            }
        }
    }

    private fun removeAgentOverlay() {
        agentOverlayView?.let { runCatching { windowManager.removeView(it) } }
        agentOverlayView = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bubble_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BubbleService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        val openBoxIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BubbleService::class.java).apply { action = ACTION_OPEN_COMMAND_BOX },
            PendingIntent.FLAG_IMMUTABLE
        )

        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel("Ask Kriya...")
            .build()

        val askIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, BubbleService::class.java).apply { action = ACTION_ASK_KRIYA },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val askAction = NotificationCompat.Action.Builder(
            0,
            "Ask Kriya",
            askIntent
        ).addRemoteInput(remoteInput).build()

        val killIntent = PendingIntent.getService(
            this,
            4,
            Intent(this, BubbleService::class.java).apply { action = ACTION_KILL_SWITCH },
            PendingIntent.FLAG_IMMUTABLE
        )

        val isPaused = SettingsStore.isKriyaPaused(this)
        val pauseResumeIntent = PendingIntent.getService(
            this,
            5,
            Intent(this, BubbleService::class.java).apply {
                action = if (isPaused) ACTION_RESUME_KRIYA else ACTION_PAUSE_KRIYA
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle(if (isPaused) "Kriya is paused" else getString(R.string.bubble_notification_title))
            .setContentText(getString(R.string.bubble_notification_text))
            .setContentIntent(openBoxIntent)
            .addAction(askAction)
            .addAction(0, if (isPaused) "Resume Kriya" else "Pause Kriya", pauseResumeIntent)
            .addAction(0, "Stop Kriya", killIntent)
            .addAction(0, "Stop Bubble", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun showActivityNotification(record: ActivityRecord) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val runAgainIntent = PendingIntent.getService(
            this,
            61,
            Intent(this, BubbleService::class.java).apply {
                action = ACTION_RUN_TASK
                putExtra(EXTRA_TASK_TEXT, record.taskText)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle(if (record.succeeded) "Done: ${record.understood}" else "Failed: ${record.understood}")
            .setContentText("${record.result} (${record.timeTakenMs}ms)")
            .addAction(0, "Run again", runAgainIntent)
            .setAutoCancel(true)
        record.undoCommand?.let { undo ->
            val undoIntent = PendingIntent.getService(
                this,
                62,
                Intent(this, BubbleService::class.java).apply {
                    action = ACTION_RUN_TASK
                    putExtra(EXTRA_TASK_TEXT, undo)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Undo", undoIntent)
        }
        nm.notify(3003, builder.build())
    }

    private fun showResumeReminderNotification(appLabel: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val resumeIntent = PendingIntent.getService(
            this,
            6,
            Intent(this, BubbleService::class.java).apply { action = ACTION_RESUME_KRIYA },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle("Resume Kriya?")
            .setContentText("Paused for $appLabel. Tap Resume when done.")
            .addAction(0, "Resume Kriya", resumeIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(3002, notif)
    }

    private fun registerAutomationReceiver() {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED ->
                        com.pavan.kriya.data.AutomationRunner.onTrigger(
                            applicationContext,
                            com.pavan.kriya.data.TriggerType.CHARGER_CONNECTED
                        )
                    Intent.ACTION_POWER_DISCONNECTED ->
                        com.pavan.kriya.data.AutomationRunner.onTrigger(
                            applicationContext,
                            com.pavan.kriya.data.TriggerType.CHARGER_DISCONNECTED
                        )
                    Intent.ACTION_SCREEN_ON ->
                        com.pavan.kriya.data.AutomationRunner.onTrigger(
                            applicationContext,
                            com.pavan.kriya.data.TriggerType.SCREEN_ON
                        )
                    android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED ->
                        com.pavan.kriya.data.AutomationRunner.onTrigger(
                            applicationContext,
                            com.pavan.kriya.data.TriggerType.BT_CONNECTED
                        )
                    android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                        com.pavan.kriya.data.AutomationRunner.onTrigger(
                            applicationContext,
                            com.pavan.kriya.data.TriggerType.BT_DISCONNECTED
                        )
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            automationReceiver = receiver
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val CHANNEL_ID = "kriya_bubble_channel"
        private const val NOTIFICATION_ID = 1001
        private const val KEY_TEXT_REPLY = "key_kriya_text_reply"
        const val ACTION_STOP = "com.pavan.kriya.ACTION_STOP_BUBBLE"
        const val ACTION_KILL_SWITCH = "com.pavan.kriya.ACTION_KILL_SWITCH"
        const val ACTION_PAUSE_KRIYA = "com.pavan.kriya.ACTION_PAUSE_KRIYA"
        const val ACTION_RESUME_KRIYA = "com.pavan.kriya.ACTION_RESUME_KRIYA"
        const val EXTRA_PAUSED_APP_NAME = "extra_paused_app_name"
        const val ACTION_OPEN_COMMAND_BOX = "com.pavan.kriya.ACTION_OPEN_COMMAND_BOX"
        const val ACTION_ASK_KRIYA = "com.pavan.kriya.ACTION_ASK_KRIYA"
        const val ACTION_RUN_TASK = "com.pavan.kriya.ACTION_RUN_TASK"
        const val ACTION_RUN_ROUTINE = "com.pavan.kriya.ACTION_RUN_ROUTINE"
        const val ACTION_WAKE_WORD_TRIGGER = "com.pavan.kriya.ACTION_WAKE_WORD_TRIGGER"
        const val EXTRA_TASK_TEXT = "extra_task_text"
        const val EXTRA_ROUTINE_NAME = "extra_routine_name"

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
