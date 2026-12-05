package com.pavan.kriya.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pavan.kriya.data.TaskHistoryEntity
import com.pavan.kriya.ui.UiStrings
import com.pavan.kriya.ui.components.ConfettiBurst
import com.pavan.kriya.ui.components.GlassCard
import com.pavan.kriya.ui.components.KriyaOrb
import com.pavan.kriya.ui.components.OrbState
import com.pavan.kriya.ui.theme.KriyaColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    strings: UiStrings,
    userName: String,
    uiLang: String,
    statusLabel: String,
    orbState: OrbState,
    isOrbActive: Boolean,
    reduceAnimations: Boolean,
    commandInput: String,
    onCommandInputChange: (String) -> Unit,
    onSendCommand: () -> Unit,
    onMicClick: () -> Unit,
    onQuickChipClick: (String) -> Unit,
    onOpenSetup: () -> Unit,
    recentTasks: List<TaskHistoryEntity>,
    onRunRecent: (TaskHistoryEntity) -> Unit,
    feedbackText: String?,
    showConfetti: Boolean,
    onConfettiFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val examples = remember {
        listOf("call amma", "play Telugu songs", "flashlight on", "read my new messages", "6 గంటలకు అలారం పెట్టు")
    }
    var exampleIdx by remember { mutableIntStateOf(0) }
    var typedCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(commandInput, reduceAnimations, isOrbActive) {
        if (commandInput.isNotEmpty() || reduceAnimations || !isOrbActive) {
            typedCount = examples[exampleIdx].length
            return@LaunchedEffect
        }
        while (true) {
            val word = examples[exampleIdx]
            for (i in 1..word.length) {
                typedCount = i
                delay(55L)
            }
            delay(1300L)
            exampleIdx = (exampleIdx + 1) % examples.size
        }
    }

    val animatedPlaceholder = if (reduceAnimations) {
        strings.typeCommandHint
    } else {
        examples[exampleIdx].take(typedCount).ifEmpty { strings.typeCommandHint }
    }

    val statusColor = when {
        statusLabel == "Ready" -> KriyaColors.Green
        statusLabel == "Paused" -> Color(0xFF94A3B8)
        statusLabel.startsWith("Needs") -> KriyaColors.Amber
        else -> KriyaColors.Red
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar: Greeting + Status Chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = UiStrings.greeting(uiLang, userName),
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Kriya • Offline Agent",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onOpenSetup() }
                        .semantics { contentDescription = "Setup status: $statusLabel" }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (statusLabel == "Ready") Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                    }
                }
            }

            // Centerpiece KriyaOrb
            Box(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .sizeIn(minWidth = 148.dp, minHeight = 148.dp),
                contentAlignment = Alignment.Center
            ) {
                KriyaOrb(
                    state = orbState,
                    size = 144.dp,
                    isActive = isOrbActive,
                    reduceAnimations = reduceAnimations
                )
            }

            // Glass Command Bar (28dp rounded)
            GlassCard(
                cornerRadius = 28.dp,
                reduceAnimations = reduceAnimations,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onMicClick()
                        },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Voice command",
                            tint = KriyaColors.Cyan
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (commandInput.isEmpty()) {
                            Text(
                                text = animatedPlaceholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = commandInput,
                            onValueChange = onCommandInputChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(KriyaColors.Cyan),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSendCommand()
                        },
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .background(KriyaColors.Indigo, RoundedCornerShape(24.dp))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = strings.send,
                            tint = Color.White
                        )
                    }
                }
            }

            feedbackText?.let { msg ->
                GlassCard(cornerRadius = 16.dp, reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = KriyaColors.Cyan)
                }
            }

            // Quick Action Chips
            val quickChips = remember {
                listOf(
                    "Flashlight" to ("flashlight on" to Icons.Default.Star),
                    "Alarm" to ("set alarm 6am" to Icons.Default.Notifications),
                    "Call" to ("call amma" to Icons.Default.Call),
                    "YouTube" to ("open youtube" to Icons.Default.PlayArrow),
                    "Messages" to ("read my new messages" to Icons.Default.Notifications),
                    "Routines" to ("__NAV_ROUTINES__" to Icons.Default.Build)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickChips.forEach { (label, pair) ->
                    val (cmd, icon) = pair
                    AssistChip(
                        onClick = { onQuickChipClick(cmd) },
                        label = { Text(label) },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                    )
                }
            }

            // Recent 5 tasks
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = strings.recentTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (recentTasks.isEmpty()) {
                    GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = strings.emptyHistory,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        recentTasks.take(5).forEach { item ->
                            GlassCard(
                                reduceAnimations = reduceAnimations,
                                onClick = { onRunRecent(item) },
                                modifier = Modifier.width(210.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = item.taskText,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.outcome,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(onClick = { onRunRecent(item) }) {
                                        Text(strings.runAgain)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        ConfettiBurst(
            visible = showConfetti,
            reduceAnimations = reduceAnimations,
            onFinished = onConfettiFinished
        )
    }
}
