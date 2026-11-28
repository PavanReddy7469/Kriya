package com.pavan.kriya

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pavan.kriya.actions.ActionExecutor
import com.pavan.kriya.actions.ActionResult
import com.pavan.kriya.actions.ExecutionOutcome
import com.pavan.kriya.actions.PendingConfirmation
import com.pavan.kriya.actions.SimChoice
import com.pavan.kriya.agent.LlmManager
import com.pavan.kriya.agent.ModelStatus
import com.pavan.kriya.data.PermissionHelper
import com.pavan.kriya.data.SimHelper
import com.pavan.kriya.data.SkillRepository
import com.pavan.kriya.service.BubbleService
import com.pavan.kriya.ui.theme.KriyaTheme
import kotlinx.coroutines.launch
import android.telephony.SubscriptionManager

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KriyaTheme {
                KriyaSetupScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KriyaSetupScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var status by remember { mutableStateOf(PermissionHelper.getStatus(context)) }
    var bubbleRunning by remember { mutableStateOf(BubbleService.isRunning) }

    var commandInput by remember { mutableStateOf("") }
    var commandFeedback by remember { mutableStateOf<String?>(null) }
    var pendingConfirmation by remember { mutableStateOf<PendingConfirmation?>(null) }
    var pendingSimChoice by remember { mutableStateOf<Pair<String, List<SimChoice>>?>(null) }

    var activeSims by remember { mutableStateOf(SimHelper.getActiveSims(context)) }
    var savedDefaultSimId by remember { mutableStateOf(SimHelper.getSavedDefaultSimId(context)) }

    val modelStatus by LlmManager.status.collectAsState()
    var savedModelPath by remember { mutableStateOf(LlmManager.getSavedModelPath(context)) }
    var speculativeDecoding by remember {
        mutableStateOf(LlmManager.isSpeculativeDecodingEnabled(context))
    }
    var modelTestResult by remember { mutableStateOf<String?>(null) }
    var isTestingModel by remember { mutableStateOf(false) }
    var showSkillsDialog by remember { mutableStateOf(false) }
    val skillRepo = remember { SkillRepository(context.applicationContext) }
    val savedSkills by skillRepo.observeAll().collectAsState(initial = emptyList())
    val coroutineScope = rememberCoroutineScope()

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
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = PermissionHelper.getStatus(context)
                bubbleRunning = BubbleService.isRunning
                activeSims = SimHelper.getActiveSims(context)
                savedDefaultSimId = SimHelper.getSavedDefaultSimId(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kriya — Offline Phone Agent") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Phase 1 Setup & Permissions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            PermissionRow(
                title = "Contacts",
                subtitle = "Resolve names and aliases (e.g. amma -> Mom)",
                granted = status.contactsGranted,
                onGrantClick = {
                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
                }
            )

            PermissionRow(
                title = "Phone Calls",
                subtitle = "Place calls offline",
                granted = status.phoneGranted,
                onGrantClick = {
                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
                }
            )

            PermissionRow(
                title = "SMS",
                subtitle = "Send SMS messages offline",
                granted = status.smsGranted,
                onGrantClick = {
                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.SEND_SMS))
                }
            )

            PermissionRow(
                title = "Phone State (Dual SIM)",
                subtitle = "Detect SIM 1 / SIM 2 carrier names and numbers",
                granted = status.phoneStateGranted,
                onGrantClick = {
                    runtimePermissionLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
                }
            )

            PermissionRow(
                title = "Notifications",
                subtitle = "Required for foreground bubble service on Android 13+",
                granted = status.notificationsGranted,
                onGrantClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runtimePermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    }
                }
            )

            PermissionRow(
                title = "Display Over Other Apps",
                subtitle = "Shows the draggable floating bubble",
                granted = status.overlayGranted,
                onGrantClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }
            )

            PermissionRow(
                title = "Accessibility Service",
                subtitle = "Reads UI tree & taps WhatsApp Send button",
                granted = status.accessibilityGranted,
                onGrantClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            )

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
                                Button(
                                    modifier = Modifier.weight(1f),
                                    onClick = { }
                                ) {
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
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        onClick = { }
                                    ) {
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
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showSkillsDialog = true }
                    ) {
                        Text("Saved Skills (${savedSkills.size})")
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Phase 3: On-Device AI Model (Gemma-4-E2B-it)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "On-Device AI Model (Gemma-4-E2B-it)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    val statusLabel = when (val st = modelStatus) {
                        is ModelStatus.NotLoaded -> if (savedModelPath != null) {
                            "Not loaded (file saved)"
                        } else {
                            "Not loaded"
                        }
                        is ModelStatus.Copying -> "Copying model… ${st.percent}%"
                        is ModelStatus.Loading -> "Loading model into memory…"
                        is ModelStatus.Ready -> "Ready (${st.backendName})"
                        is ModelStatus.Error -> "Error: ${st.reason}"
                    }

                    Text(
                        text = "Status: $statusLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = when (modelStatus) {
                            is ModelStatus.Ready -> Color(0xFF16A34A)
                            is ModelStatus.Error -> Color(0xFFDC2626)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    when (val st = modelStatus) {
                        is ModelStatus.Copying -> {
                            LinearProgressIndicator(
                                progress = { st.percent / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        is ModelStatus.Loading -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        else -> Unit
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = modelStatus !is ModelStatus.Copying && modelStatus !is ModelStatus.Loading,
                            onClick = { modelPickerLauncher.launch(arrayOf("*/*")) }
                        ) {
                            Text("Load model")
                        }

                        if (savedModelPath != null && modelStatus !is ModelStatus.Ready) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                enabled = modelStatus !is ModelStatus.Copying && modelStatus !is ModelStatus.Loading,
                                onClick = {
                                    coroutineScope.launch {
                                        LlmManager.loadModel(context)
                                    }
                                }
                            ) {
                                Text("Warm up")
                            }
                        } else if (modelStatus is ModelStatus.Ready) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    coroutineScope.launch {
                                        LlmManager.release()
                                    }
                                }
                            ) {
                                Text("Unload")
                            }
                        }
                    }

                    if (savedModelPath != null || modelStatus is ModelStatus.Ready) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !isTestingModel &&
                                modelStatus !is ModelStatus.Copying &&
                                modelStatus !is ModelStatus.Loading,
                            onClick = {
                                isTestingModel = true
                                modelTestResult = "Running \"Reply with OK\"..."
                                coroutineScope.launch {
                                    val res = LlmManager.testModel(context)
                                    modelTestResult = res.fold(
                                        onSuccess = { it },
                                        onFailure = { "Test failed: ${it.localizedMessage}" }
                                    )
                                    isTestingModel = false
                                }
                            }
                        ) {
                            Text(if (isTestingModel) "Testing model…" else "Test model")
                        }
                    }

                    modelTestResult?.let { resultText ->
                        Text(
                            text = resultText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Speculative decoding",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "CPU default (disabled on CPU) • temp 0.1 • topK 10 • 4000 tok • thinking OFF",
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
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showSkillsDialog = true }
                    ) {
                        Text("Saved Skills (${savedSkills.size})")
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = status.overlayGranted,
                    onClick = {
                        val intent = Intent(context, BubbleService::class.java)
                        ContextCompat.startForegroundService(context, intent)
                        bubbleRunning = true
                    }
                ) {
                    Text(if (bubbleRunning) "Bubble Active" else "Start Bubble")
                }

                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        context.stopService(Intent(context, BubbleService::class.java))
                        bubbleRunning = false
                    }
                ) {
                    Text("Stop Bubble")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Quick Command Test",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("e.g. set alarm 6am, call amma, WhatsApp Ravi hi") },
                singleLine = true
            )

            Button(
                onClick = {
                    val parsed = com.pavan.kriya.parser.CommandParser.parse(commandInput)
                    if (parsed is com.pavan.kriya.parser.ParsedCommand.Unknown) {
                        commandFeedback = if (commandInput.contains(";")) {
                            "Use the floating bubble to run multi-step agent scripts."
                        } else if (!LlmManager.isReady()) {
                            "Load the AI model first"
                        } else {
                            "Use the floating bubble to run AI screen tasks."
                        }
                        return@Button
                    }
                    if (parsed is com.pavan.kriya.parser.ParsedCommand.SendSms && !status.smsGranted) {
                        runtimePermissionLauncher.launch(arrayOf(Manifest.permission.SEND_SMS))
                    }
                    when (val outcome = actionExecutor.handleCommand(commandInput)) {
                        is ExecutionOutcome.Executed -> {
                            commandFeedback = when (val res = outcome.result) {
                                is ActionResult.Success -> res.message
                                is ActionResult.Failure -> res.reason
                            }
                        }
                        is ExecutionOutcome.NeedsConfirmation -> {
                            pendingConfirmation = outcome.pending
                        }
                        is ExecutionOutcome.NeedsSimChoice -> {
                            pendingSimChoice = outcome.summary to outcome.options
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Run Command")
            }

            commandFeedback?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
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
                contentDescription = if (granted) "Granted" else "Not granted",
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
                    Text("Grant")
                }
            } else {
                Text(
                    text = "Granted",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF16A34A),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
