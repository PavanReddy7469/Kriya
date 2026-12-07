package com.pavan.kriya.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pavan.kriya.R
import com.pavan.kriya.data.RoutineEntity
import com.pavan.kriya.data.TaskHistoryEntity
import com.pavan.kriya.parser.CommandParser
import com.pavan.kriya.parser.ParsedCommand
import com.pavan.kriya.ui.UiStrings
import com.pavan.kriya.ui.components.ConfettiBurst
import com.pavan.kriya.ui.components.GlassCard
import com.pavan.kriya.ui.components.KriyaOrb
import com.pavan.kriya.ui.components.OrbState
import com.pavan.kriya.ui.components.SingleLineLabel
import com.pavan.kriya.ui.theme.KriyaColors
import com.pavan.kriya.ui.theme.KriyaDimens
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    strings: UiStrings,
    userName: String,
    uiLang: String,
    statusLabel: String,
    headsetLabel: String,
    hasHeadsetMic: Boolean,
    orbState: OrbState,
    isOrbActive: Boolean,
    reduceAnimations: Boolean,
    commandInput: String,
    onCommandInputChange: (String) -> Unit,
    onSendCommand: () -> Unit,
    onMicClick: () -> Unit,
    onQuickChipClick: (String) -> Unit,
    onOpenSetup: () -> Unit,
    routines: List<RoutineEntity>,
    lastUsedRoutineName: String,
    onRunRoutine: (RoutineEntity) -> Unit,
    recentTasks: List<TaskHistoryEntity>,
    onRunRecent: (TaskHistoryEntity) -> Unit,
    onOpenActivity: () -> Unit = {},
    feedbackText: String?,
    clarificationSummary: String? = null,
    clarificationChips: List<Pair<String, () -> Unit>> = emptyList(),
    suggestionPrompt: String? = null,
    onAcceptSuggestion: () -> Unit = {},
    onDismissSuggestionNow: () -> Unit = {},
    onDismissSuggestionForever: () -> Unit = {},
    showConfetti: Boolean,
    onConfettiFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    var noHeadsetHint by remember { mutableStateOf(false) }
    var trySayingTelugu by remember { mutableStateOf(uiLang == "te") }

    val examples = remember {
        listOf("call amma", "flashlight on", "6 గంటలకు అలారం పెట్టు", "play Telugu songs", "volume penchu")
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

    val animatedPlaceholder = when {
        noHeadsetHint && commandInput.isEmpty() -> "No headset – type instead"
        reduceAnimations -> strings.typeCommandHint
        else -> examples[exampleIdx].take(typedCount).ifEmpty { strings.typeCommandHint }
    }

    val confidentParsed by remember(commandInput) {
        derivedStateOf {
            if (commandInput.isBlank()) null else CommandParser.parse(commandInput)
        }
    }

    val leadingIconRes = when (confidentParsed) {
        is ParsedCommand.Flashlight -> R.drawable.ic_flashlight_on
        is ParsedCommand.SetAlarm -> R.drawable.ic_alarm
        is ParsedCommand.SendSms, is ParsedCommand.SendWhatsApp, is ParsedCommand.ReplyMessage, is ParsedCommand.ReadMessages -> R.drawable.ic_chat
        is ParsedCommand.Volume -> R.drawable.ic_volume_up
        else -> R.drawable.ic_sparkle
    }

    val orbStateLabel = when (orbState) {
        OrbState.IDLE -> "Tap to speak"
        OrbState.LISTENING -> "Listening…"
        OrbState.THINKING -> "Thinking…"
        OrbState.SUCCESS -> "Done"
        OrbState.ERROR -> "Try again"
        OrbState.PAUSED -> "Paused"
    }

    val statusColor = when {
        statusLabel == "Ready" -> KriyaColors.Green
        statusLabel == "Paused" -> KriyaColors.TextTertiary
        statusLabel.startsWith("Needs") -> KriyaColors.Amber
        else -> KriyaColors.Red
    }

    val orderedRoutines = remember(routines, lastUsedRoutineName) {
        if (lastUsedRoutineName.isBlank()) routines
        else routines.sortedByDescending { it.name.equals(lastUsedRoutineName, ignoreCase = true) }
    }

    val todayCount = remember(recentTasks) {
        val startOfDay = System.currentTimeMillis() - 86_400_000L
        recentTasks.count { it.createdAt >= startOfDay }
    }
    val estMinutesSaved = (todayCount * 0.5f)

    Box(modifier = modifier.fillMaxSize()) {
        // Faint radial indigo glow behind top of home screen
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
        ) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(KriyaColors.Indigo.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width / 2f, 0f),
                    radius = size.width * 0.85f
                ),
                center = Offset(size.width / 2f, 0f),
                radius = size.width * 0.85f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(KriyaDimens.SectionGap),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Header: First name + subtitle + right-aligned status chip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KriyaDimens.ScreenMargin),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = UiStrings.greeting(uiLang, userName),
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Kriya • Offline agent",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(KriyaDimens.ChipRadius),
                    color = statusColor.copy(alpha = 0.16f),
                    modifier = Modifier
                        .widthIn(min = 104.dp)
                        .sizeIn(minHeight = KriyaDimens.MinTouchTarget)
                        .clip(RoundedCornerShape(KriyaDimens.ChipRadius))
                        .clickable { onOpenSetup() }
                        .semantics { contentDescription = "Setup status: $statusLabel" }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (statusLabel == "Ready") Icons.Default.Check else Icons.Default.Warning,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(16.dp)
                        )
                        SingleLineLabel(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                    }
                }
            }

            // Attention banner when setup needs attention
            if (statusLabel != "Ready" && statusLabel != "Paused") {
                GlassCard(
                    cornerRadius = KriyaDimens.ChipRadius,
                    reduceAnimations = reduceAnimations,
                    onClick = onOpenSetup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KriyaDimens.ScreenMargin)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = KriyaColors.Amber)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Setup needs attention", style = MaterialTheme.typography.titleSmall, color = KriyaColors.Amber)
                            Text("Tap to review permissions & AI model status", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // 2. Orb (168dp) + state label + headset chip
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (hasHeadsetMic) {
                                onMicClick()
                            } else {
                                noHeadsetHint = true
                                runCatching { focusRequester.requestFocus() }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    KriyaOrb(
                        state = orbState,
                        size = 168.dp,
                        isActive = isOrbActive,
                        reduceAnimations = reduceAnimations
                    )
                }
                Text(
                    text = orbStateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(KriyaDimens.ChipRadius),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_headset),
                            contentDescription = null,
                            tint = if (hasHeadsetMic) KriyaColors.Cyan else KriyaColors.TextTertiary,
                            modifier = Modifier.size(14.dp)
                        )
                        SingleLineLabel(
                            text = "Headset: $headsetLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 3. 56dp Pill Command Bar
            GlassCard(
                cornerRadius = KriyaDimens.PillRadius,
                padding = 4.dp,
                reduceAnimations = reduceAnimations,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KriyaDimens.ScreenMargin)
                    .height(56.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (confidentParsed is ParsedCommand.CallContact || confidentParsed is ParsedCommand.Redial) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = KriyaColors.Cyan, modifier = Modifier.size(20.dp))
                        } else {
                            Icon(painterResource(leadingIconRes), contentDescription = null, tint = KriyaColors.Cyan, modifier = Modifier.size(20.dp))
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp),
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
                            onValueChange = {
                                if (it.isNotEmpty()) noHeadsetHint = false
                                onCommandInputChange(it)
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(KriyaColors.Cyan),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }

                    val hasText = commandInput.isNotBlank()
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (hasText) onSendCommand() else onMicClick()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                if (hasText) KriyaColors.Indigo else MaterialTheme.colorScheme.surfaceVariant,
                                CircleShape
                            )
                    ) {
                        if (hasText) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.send, tint = Color.White)
                        } else {
                            Icon(painterResource(R.drawable.ic_mic), contentDescription = "Voice command", tint = KriyaColors.Cyan, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            feedbackText?.let { msg ->
                GlassCard(
                    cornerRadius = KriyaDimens.ChipRadius,
                    reduceAnimations = reduceAnimations,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KriyaDimens.ScreenMargin)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Kriya says", style = MaterialTheme.typography.labelMedium, color = KriyaColors.Cyan)
                        Text(msg, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (!clarificationSummary.isNullOrBlank() && clarificationChips.isNotEmpty()) {
                GlassCard(
                    cornerRadius = KriyaDimens.ChipRadius,
                    reduceAnimations = reduceAnimations,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KriyaDimens.ScreenMargin)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Kriya asks", style = MaterialTheme.typography.labelMedium, color = KriyaColors.Amber)
                        Text(clarificationSummary, style = MaterialTheme.typography.bodyMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(clarificationChips, key = { it.first }) { (label, onPick) ->
                                Surface(
                                    shape = RoundedCornerShape(KriyaDimens.ChipRadius),
                                    color = KriyaColors.Indigo.copy(alpha = 0.22f),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(KriyaDimens.ChipRadius))
                                        .clickable { onPick() }
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                        SingleLineLabel(label, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!suggestionPrompt.isNullOrBlank() && clarificationSummary.isNullOrBlank()) {
                GlassCard(
                    cornerRadius = KriyaDimens.ChipRadius,
                    reduceAnimations = reduceAnimations,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KriyaDimens.ScreenMargin)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Suggestion", style = MaterialTheme.typography.labelMedium, color = KriyaColors.Cyan)
                        Text(suggestionPrompt, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onAcceptSuggestion) { Text("Accept") }
                            TextButton(onClick = onDismissSuggestionNow) { Text("Not now") }
                            TextButton(onClick = onDismissSuggestionForever) { Text("Never") }
                        }
                    }
                }
            }

            // 4. Quick chips LazyRow with 20dp start padding, 8dp gaps, 40dp height, right-edge fade
            val quickChips = remember {
                listOf(
                    Triple("Flashlight", "flashlight on", R.drawable.ic_flashlight_on),
                    Triple("Alarm", "set alarm 6am", R.drawable.ic_alarm),
                    Triple("Call", "call amma", 0),
                    Triple("YouTube", "open youtube", R.drawable.ic_play_circle),
                    Triple("Messages", "read my new messages", R.drawable.ic_chat),
                    Triple("Routines", "__NAV_ROUTINES__", R.drawable.ic_playlist_play),
                    Triple("Volume", "volume up", R.drawable.ic_volume_up)
                )
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                LazyRow(
                    contentPadding = PaddingValues(start = KriyaDimens.ScreenMargin, end = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(quickChips, key = { it.first }) { (label, cmd, iconRes) ->
                        Surface(
                            shape = RoundedCornerShape(KriyaDimens.ChipRadius),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(KriyaDimens.ChipRadius))
                                .clickable { onQuickChipClick(cmd) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (iconRes == 0) {
                                    Icon(Icons.Default.Call, contentDescription = null, tint = KriyaColors.Cyan, modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(painterResource(iconRes), contentDescription = null, tint = KriyaColors.Cyan, modifier = Modifier.size(16.dp))
                                }
                                SingleLineLabel(text = label, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(28.dp)
                        .height(40.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.background)
                            )
                        )
                )
            }

            // 5a. Quick routines (2-column tiles, last-used first)
            if (orderedRoutines.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KriyaDimens.ScreenMargin),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Quick routines", style = MaterialTheme.typography.titleMedium)
                    orderedRoutines.take(4).chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { r ->
                                GlassCard(
                                    reduceAnimations = reduceAnimations,
                                    onClick = { onRunRoutine(r) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .sizeIn(minHeight = 64.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_playlist_play),
                                            contentDescription = null,
                                            tint = KriyaColors.Violet,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        SingleLineLabel(text = r.name, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 5b. Try saying (4 tappable examples + English/Telugu toggle)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KriyaDimens.ScreenMargin),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Try saying", style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = { trySayingTelugu = !trySayingTelugu },
                        modifier = Modifier.sizeIn(minHeight = KriyaDimens.MinTouchTarget)
                    ) {
                        SingleLineLabel(
                            text = if (trySayingTelugu) "తెలుగు" else "English",
                            style = MaterialTheme.typography.labelLarge,
                            color = KriyaColors.Cyan
                        )
                    }
                }
                val tryExamples = if (trySayingTelugu) {
                    listOf(
                        "అమ్మకు కాల్ చేయి",
                        "టార్చ్ ఆన్ చెయ్యి",
                        "6 గంటలకు అలారం పెట్టు",
                        "రవికి వాట్సాప్ లో హాయ్ పంపు"
                    )
                } else {
                    listOf(
                        "call amma",
                        "flashlight on",
                        "search Telugu songs on YouTube",
                        "read my new messages"
                    )
                }
                tryExamples.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { sample ->
                            GlassCard(
                                cornerRadius = KriyaDimens.ChipRadius,
                                padding = 12.dp,
                                reduceAnimations = reduceAnimations,
                                onClick = {
                                    onCommandInputChange(sample)
                                    onSendCommand()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "\"$sample\"",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 5c. Recent (full-width list items, max 5)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KriyaDimens.ScreenMargin),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.recentTitle, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onOpenActivity, modifier = Modifier.sizeIn(minHeight = KriyaDimens.MinTouchTarget)) {
                        SingleLineLabel("Activity", color = KriyaColors.Cyan)
                    }
                }
                if (recentTasks.isEmpty()) {
                    GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = strings.emptyHistory,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    recentTasks.take(5).forEach { item ->
                        val failed = item.outcome.contains("fail", ignoreCase = true) ||
                            item.outcome.contains("error", ignoreCase = true)
                        val relTime = DateUtils.getRelativeTimeSpanString(
                            item.createdAt,
                            System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS
                        ).toString()
                        GlassCard(
                            reduceAnimations = reduceAnimations,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = if (failed) Icons.Default.Close else Icons.Default.Check,
                                    contentDescription = if (failed) "Failed" else "Succeeded",
                                    tint = if (failed) KriyaColors.Red else KriyaColors.Green,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.taskText,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$relTime • ${item.outcome}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onRunRecent(item) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = strings.runAgain,
                                        tint = KriyaColors.Cyan
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5d. Today summary card (local only)
            GlassCard(
                reduceAnimations = reduceAnimations,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KriyaDimens.ScreenMargin)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Today", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Local only • ${todayCount} tasks done • ~${estMinutesSaved}m saved",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = KriyaColors.Indigo)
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
