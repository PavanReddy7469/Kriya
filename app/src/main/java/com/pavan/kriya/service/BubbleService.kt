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
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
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
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.data.SkillRepository
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.ParsedCommand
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

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var commandPanelView: View? = null
    private var commandPanelParams: WindowManager.LayoutParams? = null
    private var isPanelVisible = false

    private var pendingConfirmation: PendingConfirmation? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var agentOverlayView: View? = null
    private var activeAgentLoop: AgentLoop? = null
    private var activePlanner: TaskPlanner? = null
    private var activeAgentJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        actionExecutor = ActionExecutor(applicationContext)
        appResolver = AppResolver(applicationContext)
        skillRepository = SkillRepository(applicationContext)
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
            showBubble()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopAgentLoop()
        serviceScope.cancel()
        removePanel()
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun showBubble() {
        val sizePx = dp(56)
        val container = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#4F46E5"))
                setStroke(dp(2), Color.WHITE)
            }
            elevation = dp(6).toFloat()
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_kriya_bubble)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        container.addView(icon, FrameLayout.LayoutParams(sizePx, sizePx))

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(160)
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager.updateViewLayout(container, params)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleCommandPanel()
                    }
                    true
                }

                else -> false
            }
        }

        bubbleView = container
        bubbleParams = params
        windowManager.addView(container, params)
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
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#1E1B4B"))
                setStroke(dp(1), Color.parseColor("#6366F1"))
            }
            elevation = dp(10).toFloat()
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleText = TextView(this).apply {
            text = "Kriya Offline Agent"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { removePanel() }
        }
        headerRow.addView(titleText)
        headerRow.addView(closeBtn)
        panel.addView(headerRow)

        val statusText = TextView(this).apply {
            text = "Try: \"set alarm 6am\", \"call amma\", \"open YouTube\", \"WhatsApp Ravi hi\""
            setTextColor(Color.parseColor("#C7D2FE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(8))
        }
        panel.addView(statusText)

        val inputBox = EditText(this).apply {
            hint = "Type a command..."
            setHintTextColor(Color.parseColor("#94A3B8"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            imeOptions = EditorInfo.IME_ACTION_SEND
            isSingleLine = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#312E81"))
            }
        }
        panel.addView(
            inputBox,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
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

        val runBtn = Button(this).apply {
            text = "Run Command"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#4F46E5"))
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
                        startAgentTask(taskText, useLlm = true)
                    } else {
                        statusText.text = "Load the AI model first"
                        Toast.makeText(applicationContext, "Load the AI model first", Toast.LENGTH_SHORT).show()
                    }
                }
                return
            }
            inputBox.setText("")
            removePanel()
            startAgentTask(taskText, useLlm = !isScript)
        }

        fun submitCommand() {
            val cmdText = inputBox.text?.toString().orEmpty().trim()
            if (cmdText.isEmpty()) return

            val phase1 = CommandParser.parse(cmdText) { appName ->
                appResolver.resolve(appName) != null
            }
            if (phase1 is ParsedCommand.Unknown) {
                launchAgentOrWarn(cmdText)
                return
            }

            when (val outcome = actionExecutor.handleCommand(cmdText)) {
                is ExecutionOutcome.Executed -> {
                    pendingConfirmation = null
                    confirmRow.visibility = View.GONE
                    simRow.visibility = View.GONE
                    simRow.removeAllViews()
                    when (val res = outcome.result) {
                        is ActionResult.Success -> {
                            statusText.text = res.message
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

        runBtn.setOnClickListener { submitCommand() }
        inputBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCommand()
                true
            } else {
                false
            }
        }

        panel.addView(
            runBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        )

        val agentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }

        val runAgentBtn = Button(this).apply {
            text = "Run Agent Task"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#0D9488"))
            setOnClickListener { submitCommand() }
        }

        val teachBtn = Button(this).apply {
            text = "Teach Kriya"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#7C3AED"))
            setOnClickListener {
                val acc = KriyaAccessibilityService.instance
                if (acc == null) {
                    statusText.text = "Enable Accessibility Service first"
                    return@setOnClickListener
                }
                removePanel()
                startTeachModeOverlay(acc)
            }
        }

        val dumpScreenBtn = Button(this).apply {
            text = "Dump Screen"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#475569"))
            setOnClickListener {
                removePanel()
                serviceScope.launch {
                    delay(600L)
                    val snapshot = ScreenReader.dumpToLogcat(KriyaAccessibilityService.instance)
                    val pkg = snapshot.packageName.ifEmpty { "none" }
                    val msg = "Dumped $pkg (${snapshot.nodes.size} nodes) to Logcat"
                    showCommandPanel()
                    Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        agentRow.addView(
            runAgentBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                marginEnd = dp(4)
            }
        )
        agentRow.addView(
            dumpScreenBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            }
        )

        panel.addView(agentRow)
        panel.addView(
            teachBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )
        panel.addView(confirmRow)
        panel.addView(simRow)

        val params = WindowManager.LayoutParams(
            dp(320),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            y = dp(100)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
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
        pendingConfirmation = null
        commandPanelView?.let { runCatching { windowManager.removeView(it) } }
        commandPanelView = null
        commandPanelParams = null
        isPanelVisible = false
    }

    private fun startAgentTask(task: String, useLlm: Boolean = task.contains(";").not()) {
        if (activeAgentJob?.isActive == true) {
            Toast.makeText(applicationContext, "Kriya is busy", Toast.LENGTH_SHORT).show()
            return
        }

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#E60F172A"))
                setStroke(dp(1), Color.parseColor("#14B8A6"))
            }
            elevation = dp(8).toFloat()
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val stepText = TextView(this).apply {
            text = "Agent: Starting \"$task\"..."
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val stopBtn = Button(this).apply {
            text = "Stop"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC2626"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { stopAgentLoop() }
        }

        topRow.addView(stepText)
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
            var scriptToRun: String
            var usedSavedSkill = false

            if (planner != null) {
                val matchedSkill = skillRepository.findMatchingSkill(task)
                if (matchedSkill != null) {
                    usedSavedSkill = true
                    scriptToRun = matchedSkill.resolvedScript
                    stepText.text = "⚡ Used saved skill: $scriptToRun"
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
                        Toast.makeText(applicationContext, errMsg, Toast.LENGTH_LONG).show()
                        removeAgentOverlay()
                        return@launch
                    }

                    scriptToRun = planResult.getOrThrow()
                    stepText.text = "Plan: $scriptToRun"
                    delay(900L)
                }
            } else {
                scriptToRun = task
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
                        decision.complete(true)
                    }
                    cancelBtn.setOnClickListener {
                        confirmRow.visibility = View.GONE
                        decision.complete(false)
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

            val finalMsg = when (result) {
                is AgentLoopResult.Completed -> {
                    if (useLlm && !usedSavedSkill) {
                        skillRepository.saveFromSuccessfulTask(task, scriptToRun)
                    }
                    "Agent done (${result.steps} steps): ${result.message}"
                }
                is AgentLoopResult.Failed -> "Agent failed: ${result.reason}"
                is AgentLoopResult.Stopped -> "Agent stopped (${result.steps} steps)"
            }
            val toastLength = if (result is AgentLoopResult.Failed) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
            Toast.makeText(applicationContext, finalMsg, toastLength).show()
            activePlanner = null
            activeAgentLoop = null
            removeAgentOverlay()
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
        removeAgentOverlay()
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle(getString(R.string.bubble_notification_title))
            .setContentText(getString(R.string.bubble_notification_text))
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop Bubble", stopIntent)
            .setOngoing(true)
            .build()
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
        const val ACTION_STOP = "com.pavan.kriya.ACTION_STOP_BUBBLE"

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
