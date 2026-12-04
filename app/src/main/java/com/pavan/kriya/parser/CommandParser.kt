package com.pavan.kriya.parser

import android.util.Log

/**
 * Rule-based, zero-dependency, offline natural command parser for Phase 1.
 *
 * Supported examples:
 * - "set alarm 6am", "set an alarm for 6:30 am", "wake me at 6:30 pm", "alarm 07:15"
 * - "call amma", "dial Ravi", "phone Mom"
 * - "sms Ravi on my way", "text amma reached safely", "send sms to Ravi hello"
 * - "WhatsApp Ravi hi", "wp amma good morning", "send whatsapp to Ravi I'll be late"
 * - "open YouTube", "launch Spotify", "start Camera"
 */
object CommandParser {

    private val ALARM_PREFIX_REGEX = Regex(
        """^(?:please\s+)?(?:set\s+(?:an?\s+)?alarm(?:\s+(?:for|at))?|wake\s+me(?:\s+up)?\s+(?:at|for)|alarm(?:\s+(?:for|at))?)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val TIME_REGEX = Regex(
        """^(\d{1,2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?(?:\s+(?:for|labeled|label|called)?\s*(.+))?$""",
        RegexOption.IGNORE_CASE
    )

    private val WHATSAPP_BUSINESS_PREFIX_REGEX = Regex(
        """^(?:please\s+)?(?:send\s+)?(?:a\s+)?(?:whatsapp2|wp2|wa2|(?:whatsapp|wp|wa)\s+business)\s+(?:message\s+)?(?:to\s+)?(\S+)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val WHATSAPP_TO_REGEX = Regex(
        """^(?:please\s+)?(?:send\s+)?(?:a\s+)?(?:whatsapp|wp|wa)\s+(?:message\s+)?(?:to\s+)?(\S+)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val WHATSAPP_MESSAGE_ON_REGEX = Regex(
        """^(?:please\s+)?message\s+(\S+)\s+on\s+(whatsapp2|wp2|wa2|(?:whatsapp|wp|wa)\s+business|whatsapp|wp|wa)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val WHATSAPP_FROM_BUSINESS_SUFFIX_REGEX = Regex(
        """^(.+?)\s+from\s+(?:whatsapp\s+)?business$""",
        RegexOption.IGNORE_CASE
    )

    private val SMS_FROM_SIM_SUFFIX_REGEX = Regex(
        """^(.+?)\s+from\s+(sim\s*\d+|[a-zA-Z0-9_-]+)$""",
        RegexOption.IGNORE_CASE
    )

    private val SMS_SAYING_REGEX = Regex(
        """^(?:please\s+)?(?:send\s+)?(?:an?\s+)?(?:sms|text|message)(?:\s+message)?(?:\s+to)?\s+(.+?)\s+saying\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val SMS_REGEX = Regex(
        """^(?:please\s+)?(?:send\s+)?(?:an?\s+)?(?:sms|text|message)(?:\s+message)?(?:\s+to)?\s+(\S+)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val CALL_FROM_SIM_SUFFIX_REGEX = Regex(
        """^(.+?)\s+from\s+(sim\s*\d+|[a-zA-Z0-9_-]+)$""",
        RegexOption.IGNORE_CASE
    )

    private val CALL_REGEX = Regex(
        """^(?:please\s+)?(?:call|phone|dial|ring)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val OPEN_APP_REGEX = Regex(
        """^(?:please\s+)?(?:open|launch|start)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        input: String,
        isKnownApp: ((String) -> Boolean)? = null
    ): ParsedCommand {
        val trimmed = input.trim().replace(Regex("""\s+"""), " ")
        if (trimmed.isEmpty()) return ParsedCommand.Unknown(input)

        val parsed = parseAlarm(trimmed)
            ?: parseCallControl(trimmed)
            ?: parseRedial(trimmed)
            ?: parseWhatsApp(trimmed)
            ?: parseSms(trimmed)
            ?: parseCall(trimmed)
            ?: parseOpenApp(trimmed, isKnownApp)
            ?: ParsedCommand.Unknown(trimmed)

        Log.d("Kriya", "CommandParser.parse(\"$trimmed\") -> $parsed")
        return parsed
    }

    private fun parseAlarm(text: String): ParsedCommand.SetAlarm? {
        val alarmMatch = ALARM_PREFIX_REGEX.matchEntire(text) ?: return null
        val remainder = alarmMatch.groupValues[1].trim()
        val timeMatch = TIME_REGEX.matchEntire(remainder) ?: return null

        val rawHour = timeMatch.groupValues[1].toIntOrNull() ?: return null
        val rawMinute = timeMatch.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        val meridiem = timeMatch.groupValues[3].lowercase().replace(".", "")
        val label = timeMatch.groupValues[4].trim().takeIf { it.isNotEmpty() }

        if (rawMinute !in 0..59) return null

        val hour24 = when (meridiem) {
            "am" -> {
                if (rawHour !in 1..12) return null
                if (rawHour == 12) 0 else rawHour
            }
            "pm" -> {
                if (rawHour !in 1..12) return null
                if (rawHour == 12) 12 else rawHour + 12
            }
            "" -> {
                if (rawHour !in 0..23) return null
                rawHour
            }
            else -> return null
        }

        return ParsedCommand.SetAlarm(hour = hour24, minute = rawMinute, label = label)
    }

    private fun parseWhatsApp(text: String): ParsedCommand.SendWhatsApp? {
        WHATSAPP_MESSAGE_ON_REGEX.matchEntire(text)?.let { match ->
            val contact = match.groupValues[1].trim()
            val channel = match.groupValues[2].trim().lowercase()
            val rawMessage = match.groupValues[3].trim()
            if (contact.isNotEmpty() && rawMessage.isNotEmpty()) {
                val (message, fromBusinessSuffix) = extractBusinessSuffix(rawMessage)
                val useBusiness = fromBusinessSuffix ||
                    channel.endsWith("2") ||
                    channel.contains("business")
                return ParsedCommand.SendWhatsApp(
                    contactQuery = contact,
                    message = message,
                    useBusiness = useBusiness
                )
            }
        }

        WHATSAPP_BUSINESS_PREFIX_REGEX.matchEntire(text)?.let { match ->
            val contact = match.groupValues[1].trim()
            val rawMessage = match.groupValues[2].trim()
            if (contact.isNotEmpty() && rawMessage.isNotEmpty()) {
                val (message, _) = extractBusinessSuffix(rawMessage)
                return ParsedCommand.SendWhatsApp(
                    contactQuery = contact,
                    message = message,
                    useBusiness = true
                )
            }
        }

        WHATSAPP_TO_REGEX.matchEntire(text)?.let { match ->
            val contact = match.groupValues[1].trim()
            val rawMessage = match.groupValues[2].trim()
            if (contact.isNotEmpty() && rawMessage.isNotEmpty()) {
                val (message, fromBusinessSuffix) = extractBusinessSuffix(rawMessage)
                return ParsedCommand.SendWhatsApp(
                    contactQuery = contact,
                    message = message,
                    useBusiness = fromBusinessSuffix
                )
            }
        }

        return null
    }

    private fun extractBusinessSuffix(rawMessage: String): Pair<String, Boolean> {
        val match = WHATSAPP_FROM_BUSINESS_SUFFIX_REGEX.matchEntire(rawMessage)
        return if (match != null) {
            val cleanMsg = match.groupValues[1].trim()
            if (cleanMsg.isNotEmpty()) cleanMsg to true else rawMessage to false
        } else {
            rawMessage to false
        }
    }

    private fun parseSms(text: String): ParsedCommand.SendSms? {
        SMS_SAYING_REGEX.matchEntire(text)?.let { match ->
            val contact = match.groupValues[1].trim()
            val rawMessage = match.groupValues[2].trim()
            if (contact.isNotEmpty() && rawMessage.isNotEmpty()) {
                val (message, simQuery) = extractSimSuffix(rawMessage)
                return ParsedCommand.SendSms(
                    contactQuery = contact,
                    message = message,
                    simQuery = simQuery
                )
            }
        }

        val match = SMS_REGEX.matchEntire(text) ?: return null
        val contact = match.groupValues[1].trim()
        val rawMessage = match.groupValues[2].trim()
        if (contact.isEmpty() || rawMessage.isEmpty()) return null
        val (message, simQuery) = extractSimSuffix(rawMessage)
        return ParsedCommand.SendSms(
            contactQuery = contact,
            message = message,
            simQuery = simQuery
        )
    }

    private fun extractSimSuffix(rawMessage: String): Pair<String, String?> {
        val match = SMS_FROM_SIM_SUFFIX_REGEX.matchEntire(rawMessage)
        return if (match != null) {
            val cleanMsg = match.groupValues[1].trim()
            val simQuery = match.groupValues[2].trim()
            if (cleanMsg.isNotEmpty() && simQuery.isNotEmpty()) {
                cleanMsg to simQuery
            } else {
                rawMessage to null
            }
        } else {
            rawMessage to null
        }
    }

    private fun parseCallControl(text: String): ParsedCommand.CallControl? {
        val lower = text.lowercase()
        val action = when (lower) {
            "speaker on", "turn on speaker", "turn speaker on" -> CallControlAction.SPEAKER_ON
            "speaker off", "turn off speaker", "turn speaker off" -> CallControlAction.SPEAKER_OFF
            "mute", "mute call", "mute mic" -> CallControlAction.MUTE
            "unmute", "unmute call", "unmute mic" -> CallControlAction.UNMUTE
            "end call", "hang up", "disconnect call", "cut the call" -> CallControlAction.END_CALL
            "answer", "answer call", "pick up", "pick up call" -> CallControlAction.ANSWER
            "reject", "reject call", "decline", "decline call" -> CallControlAction.REJECT
            else -> null
        } ?: return null
        return ParsedCommand.CallControl(action)
    }

    private fun parseRedial(text: String): ParsedCommand.Redial? {
        val lower = text.lowercase()
        return when {
            lower == "call back" || lower == "redial" || lower == "call last number" ->
                ParsedCommand.Redial(RedialType.LAST_CALL)
            lower.contains("last missed call") || lower.contains("missed call") && lower.startsWith("call") ->
                ParsedCommand.Redial(RedialType.LAST_MISSED)
            lower.contains("last caller") || lower.contains("who called") ->
                ParsedCommand.Redial(RedialType.LAST_INCOMING)
            else -> null
        }
    }

    private fun parseCall(text: String): ParsedCommand.CallContact? {
        val match = CALL_REGEX.matchEntire(text) ?: return null
        val raw = match.groupValues[1].trim()
        if (raw.isEmpty()) return null
        val simMatch = CALL_FROM_SIM_SUFFIX_REGEX.matchEntire(raw)
        return if (simMatch != null) {
            val contact = simMatch.groupValues[1].trim()
            val sim = simMatch.groupValues[2].trim()
            if (contact.isNotEmpty()) ParsedCommand.CallContact(contact, sim) else null
        } else {
            ParsedCommand.CallContact(contactQuery = raw)
        }
    }

    private fun parseOpenApp(
        text: String,
        isKnownApp: ((String) -> Boolean)? = null
    ): ParsedCommand.OpenApp? {
        val match = OPEN_APP_REGEX.matchEntire(text) ?: return null
        val appName = match.groupValues[1].trim()
        if (appName.isEmpty()) return null

        val lower = appName.lowercase()
        // Reject multi-step / natural-language phrases like "open youtube and search for..." or "open Spotify play songs"
        if (lower.contains(" and ") ||
            lower.contains(" then ") ||
            Regex("""\b(play|search|type|tap|turn|find|send|scroll|message|call)\b""").containsMatchIn(lower)
        ) {
            return null
        }

        if (isKnownApp != null && !isKnownApp(appName)) {
            return null
        }
        return ParsedCommand.OpenApp(appQuery = appName)
    }
}
