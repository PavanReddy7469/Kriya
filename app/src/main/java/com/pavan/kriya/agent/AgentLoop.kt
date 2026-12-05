package com.pavan.kriya.agent

import android.util.Log
import com.pavan.kriya.safety.SafetyGuardrails
import com.pavan.kriya.service.KriyaAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed class AgentLoopResult {
    data class Completed(val message: String, val steps: Int) : AgentLoopResult()
    data class Failed(val reason: String, val steps: Int) : AgentLoopResult()
    data class Stopped(val steps: Int) : AgentLoopResult()
}

/**
 * Runs the Phase 2 screen-control loop:
 * read screen -> ask [Brain] -> confirm sensitive taps -> execute -> settle -> repeat.
 * Stops on Done, Error, user Stop, or 15 steps.
 */
class AgentLoop(
    private val brain: Brain,
    private val executor: ActionExecutor,
    private val serviceProvider: () -> KriyaAccessibilityService? = { KriyaAccessibilityService.instance },
    private val screenProvider: () -> ScreenSnapshot = { ScreenReader.capture(serviceProvider()) },
    private val settleDelayMs: Long = 700L
) {

    @Volatile
    private var stopRequested = false

    private var targetPackageName: String? = null

    fun requestStop() {
        stopRequested = true
    }

    suspend fun run(
        task: String,
        onStatusUpdate: (String) -> Unit,
        onConfirmSensitiveTap: suspend (actionLabel: String) -> Boolean,
        onBeforeScreenRead: (suspend () -> Unit)? = null,
        onAfterScreenRead: (() -> Unit)? = null,
        initialPreferredPackage: String? = null,
        onRecoveryAction: (suspend (failedStep: String, screen: String, history: List<String>) -> AgentAction?)? = null
    ): AgentLoopResult {
        stopRequested = false
        targetPackageName = initialPreferredPackage
        val history = mutableListOf<String>()
        val taskStartMs = System.currentTimeMillis()
        var lastAction: AgentAction? = null
        var lastScreenSummary: String? = null
        var repeatNoChangeCount = 0
        var sameScreenCount = 0
        var pendingAutoEnterAfterSearchType = false
        var recoveryCount = 0

        try {
            if (brain is LlmBrain) {
                brain.resetConversation()
                val mentionedApp = executor.findMentionedApp(task)
                if (mentionedApp != null) {
                    targetPackageName = mentionedApp.packageName
                    onStatusUpdate("Opening ${mentionedApp.label}...")
                    Log.i(TAG, "Auto-opening app mentioned in task: ${mentionedApp.label} (${mentionedApp.packageName})")
                    val openRes = executor.openApp(mentionedApp.label)
                    if (openRes is AgentExecResult.Ok) {
                        history.add("Opening ${mentionedApp.label} -> ${openRes.description}")
                        delay(AUTO_OPEN_APP_WAIT_MS)
                    }
                }
            }

            for (step in 1..MAX_STEPS) {
                if (stopRequested) {
                    logTaskSummary(step - 1, taskStartMs, "stopped")
                    return AgentLoopResult.Stopped(step - 1)
                }

                onStatusUpdate("Thinking… step $step/$MAX_STEPS (0s)")

                var snapshot: ScreenSnapshot
                var action: AgentAction?
                var attempt = 0
                while (true) {
                    onBeforeScreenRead?.invoke()
                    snapshot = try {
                        captureTargetScreen()
                    } finally {
                        onAfterScreenRead?.invoke()
                    }
                    val svcCtx = serviceProvider()
                    val isBlocked = if (svcCtx != null) {
                        SafetyGuardrails.isBlockedApp(svcCtx, snapshot.packageName)
                    } else {
                        SafetyGuardrails.isBlockedByEntries(SafetyGuardrails.DEFAULT_BLOCKED_KEYWORDS, snapshot.packageName)
                    }
                    if (isBlocked) {
                        val msg = "That app is blocked for safety."
                        onStatusUpdate(msg)
                        logTaskSummary(step - 1, taskStartMs, "blocked_app")
                        return AgentLoopResult.Failed(msg, step - 1)
                    }
                    if (SafetyGuardrails.isSensitiveScreen(svcCtx, snapshot)) {
                        val msg = "I stopped because this screen looks sensitive"
                        onStatusUpdate(msg)
                        logTaskSummary(step - 1, taskStartMs, "sensitive_screen")
                        return AgentLoopResult.Failed(msg, step - 1)
                    }
                    if (snapshot.summary.isNotEmpty() && snapshot.summary == lastScreenSummary) {
                        sameScreenCount++
                        if (sameScreenCount >= 3) {
                            val msg = "Stopped: same screen repeated 3 times"
                            onStatusUpdate(msg)
                            logTaskSummary(step - 1, taskStartMs, "same_screen_3x")
                            return AgentLoopResult.Failed(msg, step - 1)
                        }
                    } else {
                        sameScreenCount = 1
                    }
                    action = coroutineScope {
                        val timerJob = launch {
                            var elapsedSec = 0
                            while (true) {
                                onStatusUpdate("Thinking… step $step/$MAX_STEPS (${elapsedSec}s)")
                                delay(1000L)
                                elapsedSec++
                            }
                        }
                        try {
                            withTimeoutOrNull(STEP_TIMEOUT_MS) {
                                withContext(Dispatchers.IO) {
                                    brain.nextAction(task, snapshot.summary, history)
                                }
                            }
                        } finally {
                            timerJob.cancel()
                        }
                    }

                    if (action == null) {
                        val msg = "Step $step timed out after 45s"
                        Log.e(TAG, msg)
                        onStatusUpdate(msg)
                        logTaskSummary(step, taskStartMs, "timeout")
                        return AgentLoopResult.Failed(msg, step)
                    }

                    Log.d(TAG, "AgentLoop step $step (attempt ${attempt + 1}) action=$action")

                    if (action is AgentAction.Error && attempt < MAX_RETRIES && brain is ScriptedBrain) {
                        attempt++
                        onStatusUpdate("Step $step/$MAX_STEPS: Retrying ($attempt/$MAX_RETRIES)...")
                        Log.w(TAG, "Step $step target not found, retrying in ${RETRY_DELAY_MS}ms: ${action.reason}")
                        delay(RETRY_DELAY_MS)
                        continue
                    }
                    break
                }
                val resolvedAction = action!!

                if (resolvedAction == lastAction && snapshot.summary == lastScreenSummary) {
                    repeatNoChangeCount++
                    if (repeatNoChangeCount >= 2) { // 3rd identical action with no screen change
                        Log.w(TAG, "AgentLoop stuck at step $step: $resolvedAction repeated 3 times with no screen change")
                        onStatusUpdate("Stopped: stuck")
                        logTaskSummary(step, taskStartMs, "stuck")
                        return AgentLoopResult.Failed("stuck", step)
                    }
                } else {
                    lastAction = resolvedAction
                    lastScreenSummary = snapshot.summary
                    repeatNoChangeCount = 0
                }

                // If Brain returned an Error (e.g. ScriptedBrain step target missing), attempt LLM recovery (max 3)
                var activeAction = resolvedAction
                if (activeAction is AgentAction.Error && onRecoveryAction != null && recoveryCount < MAX_RECOVERIES) {
                    recoveryCount++
                    Log.i(TAG, "Attempting recovery $recoveryCount/$MAX_RECOVERIES for: ${activeAction.reason}")
                    onStatusUpdate("Recovering ($recoveryCount/$MAX_RECOVERIES)…")
                    val recovered = onRecoveryAction(activeAction.reason, snapshot.summary, history)
                    if (recovered != null && recovered !is AgentAction.Error) {
                        activeAction = recovered
                        if (brain is ScriptedBrain) {
                            brain.advancePastFailedStep()
                        }
                    }
                }

                when (activeAction) {
                    is AgentAction.Done -> {
                        onStatusUpdate("Done: ${activeAction.message}")
                        logTaskSummary(step, taskStartMs, "done")
                        return AgentLoopResult.Completed(activeAction.message, step)
                    }

                    is AgentAction.AskUser -> {
                        onStatusUpdate("Question: ${activeAction.question}")
                        logTaskSummary(step, taskStartMs, "ask_user")
                        return AgentLoopResult.Failed("Needs info: ${activeAction.question}", step)
                    }

                    is AgentAction.Error -> {
                        onStatusUpdate("Error: ${activeAction.reason}")
                        logTaskSummary(step, taskStartMs, "error")
                        return AgentLoopResult.Failed(activeAction.reason, step)
                    }

                    is AgentAction.Tap, is AgentAction.LongPress -> {
                        val idx = if (activeAction is AgentAction.Tap) activeAction.index else (activeAction as AgentAction.LongPress).index
                        val targetNode = snapshot.nodes.firstOrNull { it.index == idx }
                        val label = targetNode?.primaryLabel().orEmpty()
                        if (isSensitiveLabel(label)) {
                            onStatusUpdate("Step $step/$MAX_STEPS: Confirm \"$label\"?")
                            val confirmed = onConfirmSensitiveTap(label)
                            if (!confirmed || stopRequested) {
                                Log.i(TAG, "User declined sensitive tap on \"$label\"")
                                logTaskSummary(step - 1, taskStartMs, "declined")
                                return AgentLoopResult.Stopped(step - 1)
                            }
                        }
                    }

                    is AgentAction.TapTarget -> {
                        if (isSensitiveLabel(activeAction.target)) {
                            onStatusUpdate("Step $step/$MAX_STEPS: Confirm \"${activeAction.target}\"?")
                            val confirmed = onConfirmSensitiveTap(activeAction.target)
                            if (!confirmed || stopRequested) {
                                Log.i(TAG, "User declined sensitive tap on \"${activeAction.target}\"")
                                logTaskSummary(step - 1, taskStartMs, "declined")
                                return AgentLoopResult.Stopped(step - 1)
                            }
                        }
                    }

                    else -> Unit
                }

                if (stopRequested) {
                    logTaskSummary(step - 1, taskStartMs, "stopped")
                    return AgentLoopResult.Stopped(step - 1)
                }

                // Auto-enter: after typing into a search field, if the model's next action isn't Enter, press Enter first
                if (pendingAutoEnterAfterSearchType &&
                    activeAction !is AgentAction.Enter &&
                    activeAction !is AgentAction.Done &&
                    activeAction !is AgentAction.AskUser &&
                    activeAction !is AgentAction.Error
                ) {
                    pendingAutoEnterAfterSearchType = false
                    Log.i(TAG, "Auto-enter triggered after typing into search field (next was $activeAction)")
                    onStatusUpdate("Step $step/$MAX_STEPS: Submitting search...")
                    val enterRes = executor.enter(snapshot)
                    if (enterRes is AgentExecResult.Ok) {
                        history.add("Auto-enter -> ${enterRes.description}")
                        delay(settleDelayMs)
                        continue
                    }
                } else if (activeAction is AgentAction.Enter) {
                    pendingAutoEnterAfterSearchType = false
                }

                val plainDesc = describeAction(activeAction, snapshot)
                onStatusUpdate("Step $step/$MAX_STEPS: $plainDesc")
                var execResult = executeSingleAction(
                    step = step,
                    action = activeAction,
                    snapshot = snapshot,
                    onStatusUpdate = onStatusUpdate,
                    onBeforeScreenRead = onBeforeScreenRead,
                    onAfterScreenRead = onAfterScreenRead
                )

                if (execResult is AgentExecResult.Failed && onRecoveryAction != null && recoveryCount < MAX_RECOVERIES) {
                    recoveryCount++
                    Log.i(TAG, "Execution failed (${execResult.reason}); attempting recovery $recoveryCount/$MAX_RECOVERIES")
                    onStatusUpdate("Recovering ($recoveryCount/$MAX_RECOVERIES)…")
                    val recovered = onRecoveryAction(execResult.reason, snapshot.summary, history)
                    if (recovered != null && recovered !is AgentAction.Error && recovered !is AgentAction.Done) {
                        execResult = executeSingleAction(
                            step = step,
                            action = recovered,
                            snapshot = snapshot,
                            onStatusUpdate = onStatusUpdate,
                            onBeforeScreenRead = onBeforeScreenRead,
                            onAfterScreenRead = onAfterScreenRead
                        )
                    }
                }

                if (execResult is AgentExecResult.Ok &&
                    (activeAction is AgentAction.Type || activeAction is AgentAction.TypeTarget) &&
                    isSearchContext(task, activeAction, snapshot)
                ) {
                    pendingAutoEnterAfterSearchType = true
                }

                when (execResult) {
                    is AgentExecResult.Ok -> {
                        Log.i(TAG, "Step $step OK: ${execResult.description}")
                        history.add("$plainDesc -> ${execResult.description}")
                    }
                    is AgentExecResult.OnlyAdsFound -> {
                        Log.w(TAG, "AgentLoop step $step: Only ads found")
                        onStatusUpdate("Only ads found")
                        logTaskSummary(step, taskStartMs, "only_ads")
                        return AgentLoopResult.Failed("Only ads found", step)
                    }
                    is AgentExecResult.Failed -> {
                        Log.w(TAG, "AgentLoop step $step failed: ${execResult.reason}")
                        onStatusUpdate("Stopped: ${execResult.reason}")
                        history.add("$plainDesc -> FAILED: ${execResult.reason}")
                        logTaskSummary(step, taskStartMs, "failed")
                        return AgentLoopResult.Failed(execResult.reason, step)
                    }
                }

                val waitMs = if (activeAction is AgentAction.Wait) activeAction.ms else settleDelayMs
                delay(waitMs.coerceIn(100L, 5_000L))
            }

            Log.w(TAG, "AgentLoop reached max steps ($MAX_STEPS)")
            onStatusUpdate("Stopped: Reached $MAX_STEPS step limit")
            logTaskSummary(MAX_STEPS, taskStartMs, "max_steps")
            return AgentLoopResult.Failed("Reached maximum $MAX_STEPS steps", MAX_STEPS)
        } catch (ce: CancellationException) {
            Log.i(TAG, "AgentLoop cancelled")
            throw ce
        } finally {
            if (brain is LlmBrain) {
                brain.resetConversation()
            }
        }
    }

    private fun captureTargetScreen(): ScreenSnapshot {
        val service = serviceProvider()
        return if (service != null) {
            ScreenReader.capture(service, preferredPackage = targetPackageName)
        } else {
            screenProvider()
        }
    }

    private fun logTaskSummary(steps: Int, startMs: Long, outcome: String) {
        val elapsed = System.currentTimeMillis() - startMs
        Log.i(TAG, "AgentTask finished | outcome=$outcome | totalSteps=$steps | totalTime=${elapsed}ms")
    }

    private fun describeAction(action: AgentAction, snapshot: ScreenSnapshot): String {
        return when (action) {
            is AgentAction.OpenApp -> "Opening ${action.name}"
            is AgentAction.Tap -> {
                val lbl = snapshot.nodes.firstOrNull { it.index == action.index }?.primaryLabel().orEmpty()
                if (lbl.isNotEmpty()) "Tapping $lbl" else "Tapping [${action.index}]"
            }
            is AgentAction.TapTarget -> "Tapping ${action.target}"
            is AgentAction.TapFirstResult -> "Tapping first result"
            is AgentAction.LongPress -> "Long-pressing [${action.index}]"
            is AgentAction.Type -> "Typing \"${action.text}\""
            is AgentAction.TypeTarget -> "Typing \"${action.text}\""
            is AgentAction.Scroll -> "Scrolling ${action.direction.name.lowercase()}"
            is AgentAction.Enter -> "Submitting"
            is AgentAction.Back -> "Going back"
            is AgentAction.Home -> "Going home"
            is AgentAction.Wait -> "Waiting ${action.ms}ms"
            is AgentAction.Done -> "Done: ${action.message}"
            is AgentAction.AskUser -> "Asking: ${action.question}"
            is AgentAction.Error -> "Error: ${action.reason}"
        }
    }

    private suspend fun executeSingleAction(
        step: Int,
        action: AgentAction,
        snapshot: ScreenSnapshot,
        onStatusUpdate: (String) -> Unit,
        onBeforeScreenRead: (suspend () -> Unit)?,
        onAfterScreenRead: (() -> Unit)?
    ): AgentExecResult {
        return when (action) {
            is AgentAction.Tap -> executor.tap(action.index, snapshot)
            is AgentAction.TapTarget -> executor.tapTarget(action.target, snapshot)
            is AgentAction.TapFirstResult -> executeTapFirstResultWithAdScroll(
                step = step,
                initialSnapshot = snapshot,
                onStatusUpdate = onStatusUpdate,
                onBeforeScreenRead = onBeforeScreenRead,
                onAfterScreenRead = onAfterScreenRead
            )
            is AgentAction.LongPress -> executor.longPress(action.index, snapshot)
            is AgentAction.Type -> executeSmartType(
                step = step,
                targetIndex = action.index,
                targetLabel = null,
                text = action.text,
                snapshot = snapshot,
                onStatusUpdate = onStatusUpdate,
                onBeforeScreenRead = onBeforeScreenRead,
                onAfterScreenRead = onAfterScreenRead
            )
            is AgentAction.TypeTarget -> executeSmartType(
                step = step,
                targetIndex = null,
                targetLabel = action.target,
                text = action.text,
                snapshot = snapshot,
                onStatusUpdate = onStatusUpdate,
                onBeforeScreenRead = onBeforeScreenRead,
                onAfterScreenRead = onAfterScreenRead
            )
            is AgentAction.Scroll -> executor.scroll(action.index, action.direction, snapshot)
            is AgentAction.Enter -> executor.enter(snapshot)
            is AgentAction.Back -> executor.back()
            is AgentAction.Home -> executor.home()
            is AgentAction.OpenApp -> executor.openApp(action.name)
            is AgentAction.Wait -> executor.wait(action.ms)
            is AgentAction.Done, is AgentAction.AskUser, is AgentAction.Error -> AgentExecResult.Ok("")
        }
    }

    private suspend fun executeSmartType(
        step: Int,
        targetIndex: Int?,
        targetLabel: String?,
        text: String,
        snapshot: ScreenSnapshot,
        onStatusUpdate: (String) -> Unit,
        onBeforeScreenRead: (suspend () -> Unit)?,
        onAfterScreenRead: (() -> Unit)?
    ): AgentExecResult {
        // 1. If a focused editable input already exists, type directly into it
        if (executor.hasFocusedEditableInput(targetPackageName)) {
            return executor.typeIntoFirstEditable(text, snapshot)
        }

        // 2. Check target node (or first visible EditText)
        val targetNode = when {
            targetIndex != null -> snapshot.nodes.firstOrNull { it.index == targetIndex }
            targetLabel != null -> {
                val parsed = ScriptedBrain.parseScreenNodes(snapshot.summary)
                val match = ScriptedBrain.findBestTapMatch(parsed, targetLabel)
                match?.let { m -> snapshot.nodes.firstOrNull { it.index == m.index } }
            }
            else -> null
        }

        if (targetNode != null && targetNode.editable) {
            return executor.type(targetNode.index, text, snapshot)
        }

        val firstEditable = snapshot.nodes.firstOrNull { it.editable }
        if (firstEditable != null) {
            return executor.type(firstEditable.index, text, snapshot)
        }

        // 3. Otherwise tap the clickable target (e.g. Search icon/button), wait 800ms, re-read screen, and type
        if (targetNode != null && targetNode.clickable) {
            Log.i(TAG, "Smart type: [${targetNode.index}] ${targetNode.primaryLabel()} is not editable; tapping first")
            onStatusUpdate("Step $step/$MAX_STEPS: Opening input field...")
            val tapRes = executor.tap(targetNode.index, snapshot)
            if (tapRes is AgentExecResult.Failed) {
                return tapRes
            }
            delay(SMART_TYPE_WAIT_MS)

            onBeforeScreenRead?.invoke()
            val refreshed = try {
                captureTargetScreen()
            } finally {
                onAfterScreenRead?.invoke()
            }
            return executor.typeIntoFirstEditable(text, refreshed)
        }

        return AgentExecResult.Failed("No editable field found on screen")
    }

    private fun isSearchContext(
        task: String,
        action: AgentAction,
        snapshot: ScreenSnapshot
    ): Boolean {
        if (task.contains("search", ignoreCase = true)) return true
        val targetDesc = when (action) {
            is AgentAction.Type -> snapshot.nodes.firstOrNull { it.index == action.index }?.primaryLabel().orEmpty()
            is AgentAction.TypeTarget -> action.target
            else -> ""
        }
        return targetDesc.contains("search", ignoreCase = true)
    }

    private suspend fun executeTapFirstResultWithAdScroll(
        step: Int,
        initialSnapshot: ScreenSnapshot,
        onStatusUpdate: (String) -> Unit,
        onBeforeScreenRead: (suspend () -> Unit)?,
        onAfterScreenRead: (() -> Unit)?
    ): AgentExecResult {
        var currentSnapshot = initialSnapshot
        for (scrollAttempt in 0..MAX_AD_SCROLL_ATTEMPTS) {
            val result = executor.tapFirstResult(currentSnapshot)
            if (result !is AgentExecResult.OnlyAdsFound) {
                return result
            }
            if (scrollAttempt >= MAX_AD_SCROLL_ATTEMPTS || stopRequested) {
                break
            }

            Log.i(TAG, "All visible items were ads; scrolling down (attempt ${scrollAttempt + 1}/$MAX_AD_SCROLL_ATTEMPTS)")
            onStatusUpdate("Step $step/$MAX_STEPS: Skipping ads, scrolling...")
            executor.scroll(null, ScrollDirection.DOWN, currentSnapshot)
            delay(AD_SCROLL_WAIT_MS)

            onBeforeScreenRead?.invoke()
            currentSnapshot = try {
                screenProvider()
            } finally {
                onAfterScreenRead?.invoke()
            }
        }
        return AgentExecResult.OnlyAdsFound
    }

    companion object {
        private const val TAG = "Kriya"
        const val MAX_STEPS = 15
        private const val STEP_TIMEOUT_MS = 45_000L
        private const val AUTO_OPEN_APP_WAIT_MS = 1_500L
        private const val SMART_TYPE_WAIT_MS = 800L
        private const val MAX_RETRIES = 2
        private const val MAX_RECOVERIES = 3
        private const val RETRY_DELAY_MS = 700L
        private const val MAX_AD_SCROLL_ATTEMPTS = 3
        private const val AD_SCROLL_WAIT_MS = 800L

        private val SENSITIVE_KEYWORDS = listOf(
            "send", "pay", "delete", "buy", "post", "confirm"
        )

        fun isSensitiveLabel(label: String): Boolean {
            if (label.isBlank()) return false
            val words = label.lowercase().split(Regex("""\W+""")).filter { it.isNotEmpty() }
            return words.any { it in SENSITIVE_KEYWORDS }
        }
    }
}
