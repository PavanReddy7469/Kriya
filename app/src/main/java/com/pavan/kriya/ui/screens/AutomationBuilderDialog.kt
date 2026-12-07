package com.pavan.kriya.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pavan.kriya.data.AutomationEntity
import com.pavan.kriya.data.AutomationRepository
import com.pavan.kriya.data.TriggerType
import com.pavan.kriya.ui.theme.KriyaColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationBuilderDialog(
    initial: AutomationEntity? = null,
    onDismiss: () -> Unit,
    onSave: (AutomationEntity) -> Unit,
    onTestNow: (AutomationEntity) -> Unit
) {
    var sentenceInput by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var triggerType by remember {
        mutableStateOf(
            runCatching { TriggerType.valueOf(initial?.triggerType ?: TriggerType.BT_CONNECTED.name) }
                .getOrDefault(TriggerType.BT_CONNECTED)
        )
    }
    var triggerFilter by remember { mutableStateOf(initial?.triggerFilter ?: "") }
    var condTimeWindow by remember { mutableStateOf((initial?.condStartHour ?: -1) >= 0) }
    var condStartHour by remember { mutableStateOf((initial?.condStartHour ?: -1).let { if (it >= 0) it.toString() else "7" }) }
    var condEndHour by remember { mutableStateOf((initial?.condEndHour ?: -1).let { if (it >= 0) it.toString() else "22" }) }
    var condRequireHeadset by remember { mutableStateOf(initial?.condRequireHeadset ?: false) }
    var condMinBattery by remember { mutableStateOf(if ((initial?.condMinBattery ?: 0) > 0) initial!!.condMinBattery.toString() else "") }
    var actionCommand by remember { mutableStateOf(initial?.actionCommand ?: "") }

    val draft = AutomationEntity(
        id = initial?.id ?: 0L,
        name = name.ifBlank { actionCommand.take(28).ifBlank { "New automation" } },
        triggerType = triggerType.name,
        triggerFilter = triggerFilter.trim(),
        condStartHour = if (condTimeWindow) condStartHour.toIntOrNull()?.coerceIn(0, 23) ?: -1 else -1,
        condEndHour = if (condTimeWindow) condEndHour.toIntOrNull()?.coerceIn(0, 23) ?: -1 else -1,
        condRequireHeadset = condRequireHeadset,
        condMinBattery = condMinBattery.toIntOrNull()?.coerceIn(0, 100) ?: 0,
        actionCommand = actionCommand.trim(),
        enabled = initial?.enabled ?: true
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "New Automation" else "Edit Automation",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = sentenceInput,
                    onValueChange = { sentenceInput = it },
                    label = { Text("Quick sentence (optional)") },
                    placeholder = { Text("when I connect my earbuds, play my playlist") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (sentenceInput.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            AutomationRepository.parseSentence(sentenceInput)?.let { parsed ->
                                name = parsed.name
                                triggerType = runCatching { TriggerType.valueOf(parsed.triggerType) }
                                    .getOrDefault(TriggerType.BT_CONNECTED)
                                triggerFilter = parsed.triggerFilter
                                actionCommand = parsed.actionCommand
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Fill from sentence")
                    }
                }

                Text("1. Trigger", style = MaterialTheme.typography.labelLarge, color = KriyaColors.Cyan)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TriggerType.entries.forEach { t ->
                        FilterChip(
                            selected = triggerType == t,
                            onClick = { triggerType = t },
                            label = { Text(t.label, maxLines = 1) }
                        )
                    }
                }

                if (triggerType == TriggerType.TIME ||
                    triggerType == TriggerType.APP_OPENED ||
                    triggerType == TriggerType.APP_CLOSED ||
                    triggerType == TriggerType.NOTIFICATION_MATCH ||
                    triggerType == TriggerType.BT_CONNECTED
                ) {
                    val hint = when (triggerType) {
                        TriggerType.TIME -> "Time e.g. 08:00"
                        TriggerType.APP_OPENED, TriggerType.APP_CLOSED -> "App name or package (e.g. youtube)"
                        TriggerType.NOTIFICATION_MATCH -> "Keyword or sender (e.g. Amma)"
                        else -> "Device name (optional)"
                    }
                    OutlinedTextField(
                        value = triggerFilter,
                        onValueChange = { triggerFilter = it },
                        label = { Text(hint) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }

                Text("2. Conditions (optional)", style = MaterialTheme.typography.labelLarge, color = KriyaColors.Cyan)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = condTimeWindow,
                        onClick = { condTimeWindow = !condTimeWindow },
                        label = { Text("Time window") }
                    )
                    FilterChip(
                        selected = condRequireHeadset,
                        onClick = { condRequireHeadset = !condRequireHeadset },
                        label = { Text("Headset connected") }
                    )
                }
                if (condTimeWindow) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = condStartHour,
                            onValueChange = { condStartHour = it },
                            label = { Text("Start hr (0-23)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = condEndHour,
                            onValueChange = { condEndHour = it },
                            label = { Text("End hr (0-23)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                }
                OutlinedTextField(
                    value = condMinBattery,
                    onValueChange = { condMinBattery = it },
                    label = { Text("Min battery % (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Text("3. Action", style = MaterialTheme.typography.labelLarge, color = KriyaColors.Cyan)
                OutlinedTextField(
                    value = actionCommand,
                    onValueChange = { actionCommand = it },
                    label = { Text("Kriya command to run") },
                    placeholder = { Text("e.g. play Telugu songs on YouTube") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Surface(
                    color = KriyaColors.SurfaceHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "Summary",
                            style = MaterialTheme.typography.labelSmall,
                            color = KriyaColors.Cyan
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            draft.summaryLine(),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (actionCommand.isNotBlank()) {
                    OutlinedButton(
                        onClick = { onTestNow(draft) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Test now")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (actionCommand.isNotBlank()) onSave(draft) },
                enabled = actionCommand.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
