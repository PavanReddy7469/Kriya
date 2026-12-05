package com.pavan.kriya.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.pavan.kriya.data.TaskHistoryEntity
import com.pavan.kriya.ui.components.KriyaOrb
import com.pavan.kriya.ui.components.OrbState
import com.pavan.kriya.ui.screens.HomeScreen
import com.pavan.kriya.ui.screens.OnboardingScreen
import com.pavan.kriya.ui.screens.OnboardingStep
import com.pavan.kriya.ui.theme.KriyaTheme

private val sampleHistory = listOf(
    TaskHistoryEntity(taskText = "call amma", planScript = "Phase 1", outcome = "Called Mom", timeTakenMs = 120),
    TaskHistoryEntity(taskText = "flashlight on", planScript = "PhoneControl", outcome = "Flashlight on", timeTakenMs = 40)
)

@Preview(name = "Home - AMOLED Dark", showBackground = true)
@Composable
fun PreviewHomeDark() {
    KriyaTheme(darkTheme = true) {
        HomeScreen(
            strings = UiStrings.ENGLISH,
            userName = "Pavan",
            uiLang = "en",
            statusLabel = "Ready",
            orbState = OrbState.IDLE,
            isOrbActive = false,
            reduceAnimations = false,
            commandInput = "",
            onCommandInputChange = {},
            onSendCommand = {},
            onMicClick = {},
            onQuickChipClick = {},
            onOpenSetup = {},
            recentTasks = sampleHistory,
            onRunRecent = {},
            feedbackText = null,
            showConfetti = false,
            onConfettiFinished = {}
        )
    }
}

@Preview(name = "Home - Light", showBackground = true)
@Composable
fun PreviewHomeLight() {
    KriyaTheme(darkTheme = false) {
        HomeScreen(
            strings = UiStrings.ENGLISH,
            userName = "Pavan",
            uiLang = "en",
            statusLabel = "Needs attention (2)",
            orbState = OrbState.THINKING,
            isOrbActive = false,
            reduceAnimations = false,
            commandInput = "open youtube",
            onCommandInputChange = {},
            onSendCommand = {},
            onMicClick = {},
            onQuickChipClick = {},
            onOpenSetup = {},
            recentTasks = sampleHistory,
            onRunRecent = {},
            feedbackText = null,
            showConfetti = false,
            onConfettiFinished = {}
        )
    }
}

@Preview(name = "Home - Telugu Dark", showBackground = true)
@Composable
fun PreviewHomeTelugu() {
    KriyaTheme(darkTheme = true) {
        HomeScreen(
            strings = UiStrings.TELUGU,
            userName = "పవన్",
            uiLang = "te",
            statusLabel = "Ready",
            orbState = OrbState.LISTENING,
            isOrbActive = false,
            reduceAnimations = false,
            commandInput = "అమ్మకు కాల్ చేయి",
            onCommandInputChange = {},
            onSendCommand = {},
            onMicClick = {},
            onQuickChipClick = {},
            onOpenSetup = {},
            recentTasks = sampleHistory,
            onRunRecent = {},
            feedbackText = null,
            showConfetti = false,
            onConfettiFinished = {}
        )
    }
}

@Preview(name = "Onboarding - Dark", showBackground = true)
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

@Preview(name = "KriyaOrb States - Dark", showBackground = true)
@Composable
fun PreviewOrbStates() {
    KriyaTheme(darkTheme = true) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KriyaOrb(state = OrbState.IDLE, size = 48.dp, isActive = false)
            KriyaOrb(state = OrbState.LISTENING, size = 48.dp, isActive = false)
            KriyaOrb(state = OrbState.THINKING, size = 48.dp, isActive = false)
            KriyaOrb(state = OrbState.SUCCESS, size = 48.dp, isActive = false)
            KriyaOrb(state = OrbState.ERROR, size = 48.dp, isActive = false)
            KriyaOrb(state = OrbState.PAUSED, size = 48.dp, isActive = false)
        }
    }
}
