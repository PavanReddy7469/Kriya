package com.pavan.kriya.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.pavan.kriya.agent.ModelStatus
import com.pavan.kriya.data.RoutineEntity
import com.pavan.kriya.data.TaskHistoryEntity
import com.pavan.kriya.safety.KriyaAccessibilityState
import com.pavan.kriya.ui.components.GlassCard
import com.pavan.kriya.ui.components.KriyaOrb
import com.pavan.kriya.ui.components.OrbState
import com.pavan.kriya.ui.components.SingleLineLabel
import com.pavan.kriya.ui.screens.HomeScreen
import com.pavan.kriya.ui.screens.OnboardingScreen
import com.pavan.kriya.ui.screens.OnboardingStep
import com.pavan.kriya.ui.screens.SetupCheckItem
import com.pavan.kriya.ui.screens.SetupStatusScreen
import com.pavan.kriya.ui.theme.KriyaDimens
import com.pavan.kriya.ui.theme.KriyaTheme

private val sampleHistory = listOf(
    TaskHistoryEntity(taskText = "call amma", planScript = "Phase 1", outcome = "Called Mom", timeTakenMs = 120),
    TaskHistoryEntity(taskText = "flashlight on", planScript = "PhoneControl", outcome = "Flashlight on", timeTakenMs = 40)
)

private val sampleRoutines = listOf(
    RoutineEntity(name = "Good morning", triggers = "good morning", stepsSerialized = "what time is it\nbattery level"),
    RoutineEntity(name = "Bedtime", triggers = "bedtime", stepsSerialized = "do not disturb on")
)

@Preview(name = "Home Dark 360dp f1.0", showBackground = true, widthDp = 360, fontScale = 1.0f)
@Preview(name = "Home Dark 360dp f1.3", showBackground = true, widthDp = 360, fontScale = 1.3f)
@Preview(name = "Home Dark 411dp f1.0", showBackground = true, widthDp = 411, fontScale = 1.0f)
@Composable
fun PreviewHomeDark() {
    KriyaTheme(darkTheme = true) {
        HomeScreen(
            strings = UiStrings.ENGLISH,
            userName = "Pavan Reddy",
            uiLang = "en",
            statusLabel = "Ready",
            headsetLabel = "Wired",
            hasHeadsetMic = true,
            orbState = OrbState.IDLE,
            isOrbActive = false,
            reduceAnimations = false,
            commandInput = "",
            onCommandInputChange = {},
            onSendCommand = {},
            onMicClick = {},
            onQuickChipClick = {},
            onOpenSetup = {},
            routines = sampleRoutines,
            lastUsedRoutineName = "Good morning",
            onRunRoutine = {},
            recentTasks = sampleHistory,
            onRunRecent = {},
            feedbackText = null,
            showConfetti = false,
            onConfettiFinished = {}
        )
    }
}

@Preview(name = "Home Light 411dp f1.3", showBackground = true, widthDp = 411, fontScale = 1.3f)
@Composable
fun PreviewHomeLight() {
    KriyaTheme(darkTheme = false) {
        HomeScreen(
            strings = UiStrings.ENGLISH,
            userName = "Pavan",
            uiLang = "en",
            statusLabel = "Needs attention (2)",
            headsetLabel = "No headset",
            hasHeadsetMic = false,
            orbState = OrbState.THINKING,
            isOrbActive = false,
            reduceAnimations = false,
            commandInput = "open youtube",
            onCommandInputChange = {},
            onSendCommand = {},
            onMicClick = {},
            onQuickChipClick = {},
            onOpenSetup = {},
            routines = sampleRoutines,
            lastUsedRoutineName = "",
            onRunRoutine = {},
            recentTasks = sampleHistory,
            onRunRecent = {},
            feedbackText = null,
            showConfetti = false,
            onConfettiFinished = {}
        )
    }
}

@Preview(name = "Home Telugu Dark 360dp f1.3", showBackground = true, widthDp = 360, fontScale = 1.3f)
@Composable
fun PreviewHomeTelugu() {
    KriyaTheme(darkTheme = true) {
        HomeScreen(
            strings = UiStrings.TELUGU,
            userName = "పవన్",
            uiLang = "te",
            statusLabel = "Ready",
            headsetLabel = "Bluetooth",
            hasHeadsetMic = true,
            orbState = OrbState.LISTENING,
            isOrbActive = false,
            reduceAnimations = false,
            commandInput = "అమ్మకు కాల్ చేయి",
            onCommandInputChange = {},
            onSendCommand = {},
            onMicClick = {},
            onQuickChipClick = {},
            onOpenSetup = {},
            routines = sampleRoutines,
            lastUsedRoutineName = "",
            onRunRoutine = {},
            recentTasks = sampleHistory,
            onRunRecent = {},
            feedbackText = null,
            showConfetti = false,
            onConfettiFinished = {}
        )
    }
}

@Preview(name = "Setup Dark 360dp f1.0", showBackground = true, widthDp = 360, fontScale = 1.0f)
@Preview(name = "Setup Light 411dp f1.3", showBackground = true, widthDp = 411, fontScale = 1.3f)
@Composable
fun PreviewSetup() {
    KriyaTheme(darkTheme = true) {
        SetupStatusScreen(
            checks = listOf(
                SetupCheckItem("Contacts", "Resolve names", true) {},
                SetupCheckItem("Accessibility Service", "Screen agent", false) {}
            ),
            modelStatus = ModelStatus.Ready("CPU"),
            savedModelPath = "/models/gemma-4-e2b-it.litertlm",
            modelTestResult = "OK (180ms)",
            isTestingModel = false,
            hasInternetPermission = false,
            kriyaPauseState = KriyaAccessibilityState.ACTIVE,
            hasWriteSecure = false,
            activeAudioSourceLabel = "No headset",
            bubbleRunning = true,
            wakeWordEnabled = false,
            wakeWordOverBt = false,
            developerMode = false,
            reduceAnimations = false,
            onBack = {},
            onToggleBubble = {},
            onToggleWakeWord = {},
            onToggleWakeWordBt = {},
            onTogglePauseKriya = {},
            onCopyAdb = {},
            onLoadModel = {},
            onUnloadModel = {},
            onTestModel = {},
            onOpenWizard = {},
            onOpenSelfTest = {},
            onOpenSafetyLog = {},
            onOpenAudit = {},
            onOpenPhoneControls = {},
            onOpenDryRun = {},
            onOpenCrashLogs = {}
        )
    }
}

@Preview(name = "Overlay Panel Dark 360dp", showBackground = true, widthDp = 360, fontScale = 1.0f)
@Composable
fun PreviewOverlayPanel() {
    KriyaTheme(darkTheme = true) {
        GlassCard(cornerRadius = KriyaDimens.PanelRadius, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KriyaOrb(state = OrbState.IDLE, size = 28.dp, isActive = false)
                    SingleLineLabel("Kriya")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SingleLineLabel("Teach")
                    SingleLineLabel("Routines")
                    SingleLineLabel("Pause")
                }
            }
        }
    }
}

@Preview(name = "Onboarding Dark 360dp f1.3", showBackground = true, widthDp = 360, fontScale = 1.3f)
@Composable
fun PreviewOnboardingDark() {
    KriyaTheme(darkTheme = true) {
        OnboardingScreen(
            steps = listOf(
                OnboardingStep("Welcome to Kriya", "100% offline assistant", true, "Continue") {},
                OnboardingStep("Accessibility", "Reads UI tree offline", false, "Grant") {}
            ),
            reduceAnimations = false,
            onSkip = {},
            onFinish = {}
        )
    }
}
