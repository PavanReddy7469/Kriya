package com.pavan.kriya.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pavan.kriya.agent.ModelStatus
import com.pavan.kriya.safety.KriyaAccessibilityState
import com.pavan.kriya.safety.KriyaPauseManager
import com.pavan.kriya.ui.components.GlassCard
import com.pavan.kriya.ui.theme.KriyaColors

data class SetupCheckItem(
    val title: String,
    val detail: String,
    val ready: Boolean,
    val fixLabel: String = "Fix",
    val onFix: () -> Unit
)

@Composable
fun SetupStatusContent(
    checks: List<SetupCheckItem>,
    modelStatus: ModelStatus,
    savedModelPath: String?,
    hasInternetPermission: Boolean,
    kriyaPauseState: KriyaAccessibilityState,
    hasWriteSecure: Boolean,
    activeAudioSourceLabel: String,
    bubbleRunning: Boolean,
    wakeWordRunning: Boolean,
    reduceAnimations: Boolean,
    onLoadModel: () -> Unit,
    onReleaseModel: () -> Unit,
    onTogglePauseKriya: () -> Unit,
    onCopyAdb: () -> Unit,
    onToggleBubble: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenSelfTest: () -> Unit,
    onOpenDryRun: () -> Unit,
    onOpenAudit: () -> Unit,
    onOpenSafetyLog: () -> Unit,
    onOpenCrashLogs: () -> Unit,
    onOpenPhoneControls: () -> Unit,
    modifier: Modifier = Modifier
) {
    val readyCount = checks.count { it.ready }
    val totalCount = checks.size.coerceAtLeast(1)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Progress ring header
        GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(modifier = Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.size(76.dp)) {
                        val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(
                            color = Color.Gray.copy(alpha = 0.25f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = stroke
                        )
                        drawArc(
                            color = if (readyCount == totalCount) KriyaColors.Green else KriyaColors.Cyan,
                            startAngle = -90f,
                            sweepAngle = 360f * (readyCount.toFloat() / totalCount.toFloat()),
                            useCenter = false,
                            style = stroke
                        )
                    }
                    Text("$readyCount/$totalCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$readyCount/$totalCount ready", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (!hasInternetPermission) "Fully offline (No INTERNET permission)" else "Warning: INTERNET permission present",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!hasInternetPermission) KriyaColors.Green else KriyaColors.Red
                    )
                    Text(
                        text = "Audio: $activeAudioSourceLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Bubble, Wake word, Pause Kriya quick controls
        GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onToggleBubble,
                        modifier = Modifier
                            .weight(1f)
                            .sizeIn(minHeight = 48.dp)
                    ) {
                        Text(if (bubbleRunning) "Stop Bubble" else "Start Bubble")
                    }
                    OutlinedButton(
                        onClick = onToggleWakeWord,
                        modifier = Modifier
                            .weight(1f)
                            .sizeIn(minHeight = 48.dp)
                    ) {
                        Text(if (wakeWordRunning) "Stop Hey Kriya" else "Start Hey Kriya")
                    }
                }
                val pauseLabel = when (kriyaPauseState) {
                    KriyaAccessibilityState.ACTIVE -> "Pause Kriya (Active)"
                    KriyaAccessibilityState.PAUSED -> "Resume Kriya (Paused)"
                    KriyaAccessibilityState.NEEDS_PERMISSION -> "Resume Kriya (Needs ADB)"
                }
                OutlinedButton(
                    onClick = onTogglePauseKriya,
                    modifier = Modifier
                        .fillMaxWidth()
                        .sizeIn(minHeight = 48.dp)
                ) {
                    Text(pauseLabel)
                }
                if (!hasWriteSecure) {
                    Text(
                        text = KriyaPauseManager.ADB_GRANT_CMD,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onCopyAdb,
                        modifier = Modifier
                            .fillMaxWidth()
                            .sizeIn(minHeight = 48.dp)
                    ) {
                        Text("Copy ADB Command")
                    }
                }
            }
        }

        // AI Model card with skeleton loading & progress ring
        GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On-Device AI Model (LiteRT-LM)", style = MaterialTheme.typography.titleMedium)
                when (modelStatus) {
                    is ModelStatus.Copying -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(progress = { modelStatus.percent / 100f }, modifier = Modifier.size(32.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Copying model… ${modelStatus.percent}%", style = MaterialTheme.typography.bodyMedium)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(6.dp))
                                )
                            }
                        }
                    }
                    ModelStatus.Loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Initializing engine…", style = MaterialTheme.typography.bodyMedium)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(6.dp))
                                )
                            }
                        }
                    }
                    is ModelStatus.Ready -> {
                        Text("Ready (${modelStatus.backendName})", color = KriyaColors.Green, style = MaterialTheme.typography.bodyMedium)
                    }
                    is ModelStatus.Error -> {
                        Text(modelStatus.reason, color = KriyaColors.Amber, style = MaterialTheme.typography.bodySmall)
                    }
                    ModelStatus.NotLoaded -> {
                        Text(
                            text = if (savedModelPath.isNullOrBlank()) "No model selected" else "Saved: ${savedModelPath.substringAfterLast('/')}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onLoadModel,
                        modifier = Modifier
                            .weight(1f)
                            .sizeIn(minHeight = 48.dp)
                    ) { Text("Load model") }
                    if (modelStatus is ModelStatus.Ready) {
                        OutlinedButton(
                            onClick = onReleaseModel,
                            modifier = Modifier
                                .weight(1f)
                                .sizeIn(minHeight = 48.dp)
                        ) { Text("Unload") }
                    }
                }
            }
        }

        // Expandable Setup / Permission rows
        checks.forEach { item ->
            var expanded by remember(item.title) { mutableStateOf(!item.ready) }
            GlassCard(
                reduceAnimations = reduceAnimations,
                onClick = { expanded = !expanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (item.ready) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (item.ready) KriyaColors.Green else KriyaColors.Amber
                            )
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                        }
                        Icon(
                            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Expand"
                        )
                    }
                    AnimatedVisibility(visible = expanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (!item.ready) {
                                OutlinedButton(
                                    onClick = item.onFix,
                                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                                ) { Text(item.fixLabel) }
                            }
                        }
                    }
                }
            }
        }

        // Diagnostics & Tools row
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenWizard, modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)) { Text("Wizard") }
            OutlinedButton(onClick = onOpenSelfTest, modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)) { Text("Self-Test") }
            OutlinedButton(onClick = onOpenDryRun, modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)) { Text("Dry-Run") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenAudit, modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)) { Text("Audit") }
            OutlinedButton(onClick = onOpenSafetyLog, modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)) { Text("Safety Log") }
            OutlinedButton(onClick = onOpenCrashLogs, modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)) { Text("Crashes") }
        }
        OutlinedButton(onClick = onOpenPhoneControls, modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) {
            Text("Phone Controls (Phase 5.1)")
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
