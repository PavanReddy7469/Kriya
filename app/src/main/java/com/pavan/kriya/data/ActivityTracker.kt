package com.pavan.kriya.data

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.AlarmClock
import com.pavan.kriya.parser.BrightnessAction
import com.pavan.kriya.parser.ParsedCommand
import com.pavan.kriya.parser.RingerMode
import com.pavan.kriya.parser.VolumeAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActivityStep(
    val label: String,
    val ok: Boolean
)

data class ActivityRecord(
    val id: Long = System.currentTimeMillis(),
    val taskText: String,
    val understood: String,
    val steps: List<ActivityStep>,
    val result: String,
    val succeeded: Boolean,
    val failedStepPlain: String? = null,
    val timeTakenMs: Long = 0L,
    val undoCommand: String? = null
)

/**
 * Tracks rich Activity Cards for every executed task and computes safe Undo commands
 * strictly for reversible device controls (never for sent messages, calls, or payments).
 */
object ActivityTracker {

    private val _records = MutableStateFlow<List<ActivityRecord>>(emptyList())
    val records: StateFlow<List<ActivityRecord>> = _records.asStateFlow()

    private val _latest = MutableStateFlow<ActivityRecord?>(null)
    val latest: StateFlow<ActivityRecord?> = _latest.asStateFlow()

    fun record(entry: ActivityRecord) {
        _latest.value = entry
        _records.value = (listOf(entry) + _records.value).take(50)
    }

    fun computeUndoCommand(context: Context, cmd: ParsedCommand?): String? {
        cmd ?: return null
        return when (cmd) {
            is ParsedCommand.Flashlight -> if (cmd.on) "flashlight off" else "flashlight on"
            is ParsedCommand.DoNotDisturb -> if (cmd.on) "dnd off" else "dnd on"
            is ParsedCommand.RotationLock -> if (cmd.locked) "rotation lock off" else "rotation lock on"
            is ParsedCommand.DarkMode -> if (cmd.on) "dark mode off" else "dark mode on"
            is ParsedCommand.PanelToggle -> {
                val name = cmd.target.name.lowercase().replace('_', ' ')
                "$name ${if (cmd.on) "off" else "on"}"
            }
            is ParsedCommand.Volume -> when (cmd.action) {
                VolumeAction.UP -> "volume down"
                VolumeAction.DOWN -> "volume up"
                VolumeAction.MUTE -> "unmute volume"
                VolumeAction.UNMUTE -> "mute volume"
                VolumeAction.SET_PERCENT -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    val max = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
                    val cur = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 7
                    val pct = (cur * 100 / max.coerceAtLeast(1)).coerceIn(0, 100)
                    "set volume to $pct%"
                }
            }
            is ParsedCommand.Brightness -> when (cmd.action) {
                BrightnessAction.UP -> "brightness down"
                BrightnessAction.DOWN -> "brightness up"
                BrightnessAction.SET_PERCENT -> "auto brightness"
                BrightnessAction.AUTO -> "set brightness to 50%"
            }
            is ParsedCommand.Ringer -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                when (am?.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> "silent mode"
                    AudioManager.RINGER_MODE_VIBRATE -> "vibrate mode"
                    else -> "normal mode"
                }
            }
            is ParsedCommand.SetAlarm -> "__DISMISS_ALARM__"

            // Never offer Undo for sent messages, calls, or payments
            is ParsedCommand.SendSms,
            is ParsedCommand.SendWhatsApp,
            is ParsedCommand.ReplyMessage,
            is ParsedCommand.CallContact,
            is ParsedCommand.Redial -> null

            else -> null
        }
    }

    fun executeUndo(context: Context, undoCommand: String): Boolean {
        if (undoCommand == "__DISMISS_ALARM__") {
            return runCatching {
                val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
        return false
    }
}
