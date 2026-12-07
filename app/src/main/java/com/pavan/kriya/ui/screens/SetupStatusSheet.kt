package com.pavan.kriya.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pavan.kriya.agent.ModelStatus
import com.pavan.kriya.safety.KriyaAccessibilityState
import com.pavan.kriya.safety.KriyaPauseManager
import com.pavan.kriya.ui.components.GlassCard
import com.pavan.kriya.ui.components.SingleLineLabel
import com.pavan.kriya.ui.theme.KriyaColors
import com.pavan.kriya.ui.theme.KriyaDimens
import java.io.File
import java.util.Locale

data class SetupCheckItem(
    val title: String,
    val detail: String,
    val ready: Boolean,
    val fixLabel: String = "Fix",
    val onFix: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SetupStatusScreen(
    checks: List<SetupCheckItem>,
    modelStatus: ModelStatus,
    savedModelPath: String?,
    modelTestResult: String?,
    isTestingModel: Boolean,
    hasInternetPermission: Boolean,
    kriyaPauseState: KriyaAccessibilityState,
    hasWriteSecure: Boolean,
    activeAudioSourceLabel: String,
    bubbleRunning: Boolean,
    wakeWordEnabled: Boolean,
    wakeWordOverBt: Boolean,
    developerMode: Boolean,
    reduceAnimations: Boolean,
    onBack: () -> Unit,
    onToggleBubble: (Boolean) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleWakeWordBt: (Boolean) -> Unit,
    onTogglePauseKriya: (Boolean) -> Unit,
    onCopyAdb: () -> Unit,
    onLoadModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onTestModel: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenSelfTest: () -> Unit,
    onOpenSafetyLog: () -> Unit,
    onOpenAudit: () -> Unit,
    onOpenPhoneControls: () -> Unit,
    onOpenDryRun: () -> Unit,
    onOpenCrashLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val readyCount = checks.count { it.ready }
    val totalCount = checks.size.coerceAtLeast(1)
    val missingCount = totalCount - readyCount
    val sortedChecks = remember(checks) { checks.sortedBy { it.ready } }
    var permissionsExpanded by remember { mutableStateOf(missingCount > 0) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Setup & Status", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = KriyaDimens.ScreenMargin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(KriyaDimens.SectionGap)
        ) {
            // 1. Hero card: 96dp progress ring + title + FlowRow chips
            GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.size(96.dp)) {
                            val stroke = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
                            drawArc(
                                color = Color.Gray.copy(alpha = 0.25f),
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke
                            )
                            drawArc(
                                color = if (missingCount == 0) KriyaColors.Green else KriyaColors.Cyan,
                                startAngle = -90f,
                                sweepAngle = 360f * (readyCount.toFloat() / totalCount.toFloat()),
                                useCenter = false,
                                style = stroke
                            )
                        }
                        Text("$readyCount/$totalCount", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (missingCount == 0) "All set" else "$missingCount need attention",
                            style = MaterialTheme.typography.titleLarge
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusPillChip(
                                text = if (!hasInternetPermission) "Fully offline" else "INTERNET present",
                                color = if (!hasInternetPermission) KriyaColors.Green else KriyaColors.Red
                            )
                            StatusPillChip(
                                text = "Headset: $activeAudioSourceLabel",
                                color = KriyaColors.Cyan
                            )
                        }
                    }
                }
            }

            // 2. Permissions section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Permissions", style = MaterialTheme.typography.titleMedium)
                GlassCard(
                    reduceAnimations = reduceAnimations,
                    onClick = { permissionsExpanded = !permissionsExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                    imageVector = if (missingCount == 0) Icons.Default.Check else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (missingCount == 0) KriyaColors.Green else KriyaColors.Amber
                                )
                                Text("$readyCount of $totalCount granted", style = MaterialTheme.typography.titleSmall)
                            }
                            Icon(
                                imageVector = if (permissionsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = "Expand permissions"
                            )
                        }

                        AnimatedVisibility(visible = permissionsExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                sortedChecks.forEach { item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.labelLarge)
                                            Text(
                                                text = item.detail,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (item.ready) {
                                            Icon(Icons.Default.Check, contentDescription = "Granted", tint = KriyaColors.Green)
                                        } else {
                                            OutlinedButton(
                                                onClick = item.onFix,
                                                modifier = Modifier.sizeIn(minHeight = 48.dp)
                                            ) {
                                                SingleLineLabel(item.fixLabel)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Voice section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Voice", style = MaterialTheme.typography.titleMedium)
                GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SetupSwitchRow(
                            title = "Floating bubble",
                            subtitle = "Always-accessible mini orb overlay",
                            checked = bubbleRunning,
                            onCheckedChange = onToggleBubble
                        )
                        SetupSwitchRow(
                            title = "\"Hey Kriya\" wake word",
                            subtitle = "Offline Vosk wake-word listener",
                            checked = wakeWordEnabled,
                            onCheckedChange = onToggleWakeWord
                        )
                        SetupSwitchRow(
                            title = "Wake word over Bluetooth",
                            subtitle = "Uses earbud mic (higher battery use)",
                            checked = wakeWordOverBt,
                            onCheckedChange = onToggleWakeWordBt
                        )
                    }
                }
            }

            // 4. Safety section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Safety", style = MaterialTheme.typography.titleMedium)
                GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val pauseSubtitle = when (kriyaPauseState) {
                            KriyaAccessibilityState.ACTIVE -> "Status: Active (accessibility on)"
                            KriyaAccessibilityState.PAUSED -> "Status: Paused (banking/UPI safe)"
                            KriyaAccessibilityState.NEEDS_PERMISSION -> "Status: Needs permission for instant resume"
                        }
                        SetupSwitchRow(
                            title = "Pause Kriya",
                            subtitle = pauseSubtitle,
                            checked = kriyaPauseState == KriyaAccessibilityState.PAUSED,
                            onCheckedChange = onTogglePauseKriya
                        )

                        if (!hasWriteSecure) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("One-time ADB permission (for instant Resume):", style = MaterialTheme.typography.labelLarge)
                                Text("1. Connect phone via USB with ADB enabled.", style = MaterialTheme.typography.bodySmall)
                                Text("2. Run this command on your PC:", style = MaterialTheme.typography.bodySmall)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(KriyaColors.Background, RoundedCornerShape(10.dp))
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = KriyaPauseManager.ADB_GRANT_CMD,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = KriyaColors.Cyan,
                                        softWrap = false
                                    )
                                }
                                OutlinedButton(
                                    onClick = onCopyAdb,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .sizeIn(minHeight = 48.dp)
                                ) {
                                    SingleLineLabel("Copy ADB command")
                                }
                            }
                        }
                    }
                }
            }

            // 5. AI model section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AI model", style = MaterialTheme.typography.titleMedium)
                GlassCard(reduceAnimations = reduceAnimations, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val modelFile = savedModelPath?.let { File(it) }
                        val fileName = modelFile?.name ?: "No .litertlm file selected"
                        val fileSizeStr = if (modelFile != null && modelFile.exists()) {
                            String.format(Locale.getDefault(), "%.2f GB", modelFile.length() / (1024.0 * 1024.0 * 1024.0))
                        } else "—"
                        val (chipLabel, chipColor) = when (modelStatus) {
                            is ModelStatus.Ready -> "Ready ${modelStatus.backendName}" to KriyaColors.Green
                            ModelStatus.Loading -> "Loading" to KriyaColors.Cyan
                            is ModelStatus.Copying -> "Copying ${modelStatus.percent}%" to KriyaColors.Cyan
                            is ModelStatus.Error -> "Error" to KriyaColors.Red
                            ModelStatus.NotLoaded -> "Not loaded" to KriyaColors.TextTertiary
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Size: $fileSizeStr", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusPillChip(text = chipLabel, color = chipColor)
                        }

                        if (modelStatus is ModelStatus.Loading || modelStatus is ModelStatus.Copying) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onLoadModel,
                                modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            ) { SingleLineLabel("Load") }
                            OutlinedButton(
                                onClick = onUnloadModel,
                                enabled = modelStatus is ModelStatus.Ready,
                                modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            ) { SingleLineLabel("Unload") }
                            OutlinedButton(
                                onClick = onTestModel,
                                enabled = modelStatus is ModelStatus.Ready && !isTestingModel,
                                modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            ) { SingleLineLabel(if (isTestingModel) "…" else "Test") }
                        }

                        modelTestResult?.let { res ->
                            Text(res, style = MaterialTheme.typography.bodySmall, color = KriyaColors.Cyan)
                        }
                    }
                }
            }

            // 6. Tools section (2-column grid, min height 88dp)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tools", style = MaterialTheme.typography.titleMedium)
                val toolTiles = buildList {
                    add(Triple("Wizard", Icons.Default.PlayArrow, onOpenWizard))
                    add(Triple("Self-test", Icons.Default.Check, onOpenSelfTest))
                    add(Triple("Safety log", Icons.Default.List, onOpenSafetyLog))
                    add(Triple("Permissions audit", Icons.Default.Settings, onOpenAudit))
                    add(Triple("Phone controls", Icons.Default.Build, onOpenPhoneControls))
                    if (developerMode) {
                        add(Triple("Dry run", Icons.Default.PlayArrow, onOpenDryRun))
                        add(Triple("Crash log", Icons.Default.Warning, onOpenCrashLogs))
                    }
                }
                toolTiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { (label, icon, onClick) ->
                            ToolTileCard(
                                label = label,
                                icon = icon,
                                reduceAnimations = reduceAnimations,
                                onClick = onClick,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatusPillChip(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(KriyaDimens.ChipRadius),
        color = color.copy(alpha = 0.16f)
    ) {
        SingleLineLabel(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun SetupSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ToolTileCard(
    label: String,
    icon: ImageVector,
    reduceAnimations: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        reduceAnimations = reduceAnimations,
        onClick = onClick,
        modifier = modifier.sizeIn(minHeight = 88.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = KriyaColors.Cyan, modifier = Modifier.size(24.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
