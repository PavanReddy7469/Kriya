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

    data class Unknown(
        val rawText: String
    ) : ParsedCommand()
}
