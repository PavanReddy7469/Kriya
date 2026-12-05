package com.pavan.kriya.parser

enum class RedialType {
    LAST_CALL,
    LAST_MISSED,
    LAST_INCOMING
}

enum class CallControlAction {
    SPEAKER_ON,
    SPEAKER_OFF,
    MUTE,
    UNMUTE,
    END_CALL,
    ANSWER,
    REJECT
}

enum class VolumeAction {
    UP,
    DOWN,
    SET_PERCENT,
    MUTE,
    UNMUTE
}

enum class RingerMode {
    SILENT,
    VIBRATE,
    NORMAL
}

enum class BrightnessAction {
    UP,
    DOWN,
    SET_PERCENT,
    AUTO
}

enum class PanelToggleTarget {
    WIFI,
    BLUETOOTH,
    MOBILE_DATA,
    HOTSPOT,
    LOCATION
}

enum class StatusQueryType {
    BATTERY,
    WIFI,
    TIME,
    STORAGE
}

/**
 * Structured representation of an offline user command parsed by [CommandParser].
 */
sealed class ParsedCommand {
    data class SetAlarm(
        val hour: Int,
        val minute: Int,
        val label: String? = null
    ) : ParsedCommand()

    data class CallContact(
        val contactQuery: String,
        val simQuery: String? = null
    ) : ParsedCommand()

    data class Redial(
        val type: RedialType
    ) : ParsedCommand()

    data class CallControl(
        val action: CallControlAction
    ) : ParsedCommand()

    data class SendSms(
        val contactQuery: String,
        val message: String,
        val simQuery: String? = null
    ) : ParsedCommand()

    data class SendWhatsApp(
        val contactQuery: String,
        val message: String,
        val useBusiness: Boolean = false
    ) : ParsedCommand()

    data class OpenApp(
        val appQuery: String
    ) : ParsedCommand()

    data class Flashlight(
        val on: Boolean
    ) : ParsedCommand()

    data class Volume(
        val action: VolumeAction,
        val percent: Int? = null
    ) : ParsedCommand()

    data class Ringer(
        val mode: RingerMode
    ) : ParsedCommand()

    data class Brightness(
        val action: BrightnessAction,
        val percent: Int? = null
    ) : ParsedCommand()

    data class DoNotDisturb(
        val on: Boolean
    ) : ParsedCommand()

    data class PanelToggle(
        val target: PanelToggleTarget,
        val on: Boolean
    ) : ParsedCommand()

    data class RotationLock(
        val locked: Boolean
    ) : ParsedCommand()

    data class ScreenTimeout(
        val seconds: Int
    ) : ParsedCommand()

    data class DarkMode(
        val on: Boolean
    ) : ParsedCommand()

    data class StatusQuery(
        val type: StatusQueryType
    ) : ParsedCommand()

    data class ReadMessages(
        val senderQuery: String? = null
    ) : ParsedCommand()

    data object WhoMessaged : ParsedCommand()

    data class ReplyMessage(
        val senderQuery: String? = null,
        val replyText: String
    ) : ParsedCommand()

    data object SummarizeMessages : ParsedCommand()

    data object ClearMessageMemory : ParsedCommand()

    data object MarkMessagesRead : ParsedCommand()

    data object PauseKriya : ParsedCommand()

    data object ResumeKriya : ParsedCommand()

    data class Unknown(
        val rawText: String
    ) : ParsedCommand()
}
