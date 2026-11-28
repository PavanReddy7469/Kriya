package com.pavan.kriya.parser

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
        val contactQuery: String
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
