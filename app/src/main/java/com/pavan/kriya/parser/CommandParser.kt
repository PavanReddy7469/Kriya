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

        val effectiveText = TeluguNormalizer.translateToEnglishCommand(trimmed) ?: trimmed

        val parsed = parseAlarm(effectiveText)
            ?: parseMessageCommands(effectiveText)
            ?: parseStatusQuery(effectiveText)
            ?: parseFlashlight(effectiveText)
            ?: parseVolume(effectiveText)
            ?: parseRinger(effectiveText)
            ?: parseBrightness(effectiveText)
            ?: parseDoNotDisturb(effectiveText)
            ?: parsePanelToggle(effectiveText)
            ?: parseRotationLock(effectiveText)
            ?: parseScreenTimeout(effectiveText)
            ?: parseDarkMode(effectiveText)
            ?: parseCallControl(effectiveText)
            ?: parseRedial(effectiveText)
            ?: parseWhatsApp(effectiveText)
            ?: parseSms(effectiveText)
            ?: parseCall(effectiveText)
            ?: parseOpenApp(effectiveText, isKnownApp)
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

    private fun parseStatusQuery(text: String): ParsedCommand.StatusQuery? {
        val rawLower = text.lowercase().trim()
        val hasQuestion = rawLower.endsWith("?")
        val lower = rawLower.trimEnd('?', '.', '!')
        return when {
            lower == "battery" || lower == "battery level" || lower == "battery percentage" ||
                lower == "battery status" || lower.contains("how much battery") ->
                ParsedCommand.StatusQuery(StatusQueryType.BATTERY)

            (hasQuestion && (lower == "wifi on" || lower == "wi-fi on")) ||
                lower == "is wifi on" || lower == "is wi-fi on" || lower == "wifi status" ||
                lower == "is wifi connected" ->
                ParsedCommand.StatusQuery(StatusQueryType.WIFI)

            lower == "time" || lower == "what time is it" || lower == "what's the time" ||
                lower == "whats the time" || lower == "current time" || lower == "tell me the time" ->
                ParsedCommand.StatusQuery(StatusQueryType.TIME)

            lower == "storage" || lower == "storage left" || lower == "free storage" ||
                lower == "how much storage" || lower == "space left" || lower == "storage status" ->
                ParsedCommand.StatusQuery(StatusQueryType.STORAGE)

            else -> null
        }
    }

    private fun parseFlashlight(text: String): ParsedCommand.Flashlight? {
        val lower = text.lowercase().removePrefix("please ").trim()
        return when {
            lower in setOf("flashlight on", "torch on", "turn on flashlight", "turn on the flashlight", "turn flashlight on", "turn on torch", "turn torch on", "enable flashlight") ->
                ParsedCommand.Flashlight(true)
            lower in setOf("flashlight off", "torch off", "turn off flashlight", "turn off the flashlight", "turn flashlight off", "turn off torch", "turn torch off", "disable flashlight") ->
                ParsedCommand.Flashlight(false)
            else -> null
        }
    }

    private fun parseVolume(text: String): ParsedCommand.Volume? {
        val lower = text.lowercase().removePrefix("please ").trim()
        when (lower) {
            "volume up", "increase volume", "turn up volume", "turn volume up", "louder", "raise volume" ->
                return ParsedCommand.Volume(VolumeAction.UP)
            "volume down", "decrease volume", "turn down volume", "turn volume down", "quieter", "lower volume" ->
                return ParsedCommand.Volume(VolumeAction.DOWN)
            "mute volume", "mute media", "mute audio", "mute sound" ->
                return ParsedCommand.Volume(VolumeAction.MUTE)
            "unmute volume", "unmute media", "unmute audio", "unmute sound" ->
                return ParsedCommand.Volume(VolumeAction.UNMUTE)
        }
        val pctMatch = Regex("""^(?:set\s+)?volume(?:\s+to)?\s+(\d{1,3})\s*%?$""").matchEntire(lower)
        if (pctMatch != null) {
            val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: return null
            return ParsedCommand.Volume(VolumeAction.SET_PERCENT, pct)
        }
        return null
    }

    private fun parseRinger(text: String): ParsedCommand.Ringer? {
        val lower = text.lowercase().removePrefix("please ").trim()
        return when (lower) {
            "silent", "silent mode", "ringer silent", "put phone on silent", "set ringer to silent" ->
                ParsedCommand.Ringer(RingerMode.SILENT)
            "vibrate", "vibrate mode", "ringer vibrate", "put phone on vibrate", "set ringer to vibrate" ->
                ParsedCommand.Ringer(RingerMode.VIBRATE)
            "normal mode", "ringer normal", "ring mode", "sound mode", "set ringer to normal" ->
                ParsedCommand.Ringer(RingerMode.NORMAL)
            else -> null
        }
    }

    private fun parseBrightness(text: String): ParsedCommand.Brightness? {
        val lower = text.lowercase().removePrefix("please ").trim()
        when (lower) {
            "brightness up", "increase brightness", "turn up brightness", "brighter" ->
                return ParsedCommand.Brightness(BrightnessAction.UP)
            "brightness down", "decrease brightness", "turn down brightness", "dimmer" ->
                return ParsedCommand.Brightness(BrightnessAction.DOWN)
            "auto brightness", "brightness auto", "adaptive brightness", "turn on auto brightness" ->
                return ParsedCommand.Brightness(BrightnessAction.AUTO)
        }
        val pctMatch = Regex("""^(?:set\s+)?brightness(?:\s+to)?\s+(\d{1,3})\s*%?$""").matchEntire(lower)
        if (pctMatch != null) {
            val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 100) ?: return null
            return ParsedCommand.Brightness(BrightnessAction.SET_PERCENT, pct)
        }
        return null
    }

    private fun parseDoNotDisturb(text: String): ParsedCommand.DoNotDisturb? {
        val lower = text.lowercase().removePrefix("please ").trim()
        return when (lower) {
            "do not disturb on", "dnd on", "turn on do not disturb", "enable do not disturb", "turn on dnd", "enable dnd" ->
                ParsedCommand.DoNotDisturb(true)
            "do not disturb off", "dnd off", "turn off do not disturb", "disable do not disturb", "turn off dnd", "disable dnd" ->
                ParsedCommand.DoNotDisturb(false)
            else -> null
        }
    }

    private fun parsePanelToggle(text: String): ParsedCommand.PanelToggle? {
        val lower = text.lowercase().removePrefix("please ").trim()
        val match = Regex("""^(?:(turn\s+on|enable|switch\s+on)\s+(.+)|(turn\s+off|disable|switch\s+off)\s+(.+)|(.+?)\s+(on|off))$""")
            .matchEntire(lower) ?: return null

        val (rawTarget, on) = when {
            match.groupValues[1].isNotEmpty() -> match.groupValues[2].trim() to true
            match.groupValues[3].isNotEmpty() -> match.groupValues[4].trim() to false
            else -> match.groupValues[5].trim() to (match.groupValues[6] == "on")
        }

        val target = when (rawTarget.removePrefix("the ").trim()) {
            "wifi", "wi-fi" -> PanelToggleTarget.WIFI
            "bluetooth", "bt" -> PanelToggleTarget.BLUETOOTH
            "mobile data", "cellular data", "data" -> PanelToggleTarget.MOBILE_DATA
            "hotspot", "wi-fi hotspot", "wifi hotspot", "tethering" -> PanelToggleTarget.HOTSPOT
            "location", "gps" -> PanelToggleTarget.LOCATION
            else -> null
        } ?: return null

        return ParsedCommand.PanelToggle(target, on)
    }

    private fun parseRotationLock(text: String): ParsedCommand.RotationLock? {
        val lower = text.lowercase().removePrefix("please ").trim()
        return when (lower) {
            "rotation lock on", "lock rotation", "auto rotate off", "auto-rotate off", "turn off auto rotate", "turn off auto-rotate" ->
                ParsedCommand.RotationLock(true)
            "rotation lock off", "unlock rotation", "auto rotate on", "auto-rotate on", "turn on auto rotate", "turn on auto-rotate" ->
                ParsedCommand.RotationLock(false)
            else -> null
        }
    }

    private fun parseScreenTimeout(text: String): ParsedCommand.ScreenTimeout? {
        val lower = text.lowercase().removePrefix("please ").trim()
        val match = Regex("""^(?:set\s+)?screen\s+timeout(?:\s+to)?\s+(\d+)\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes)?$""")
            .matchEntire(lower) ?: return null
        val num = match.groupValues[1].toIntOrNull() ?: return null
        val unit = match.groupValues[2]
        val seconds = if (unit.startsWith("m")) num * 60 else num
        if (seconds !in 5..1800) return null
        return ParsedCommand.ScreenTimeout(seconds)
    }

    private fun parseDarkMode(text: String): ParsedCommand.DarkMode? {
        val lower = text.lowercase().removePrefix("please ").trim()
        return when (lower) {
            "dark mode on", "turn on dark mode", "enable dark mode", "dark theme on", "turn on dark theme" ->
                ParsedCommand.DarkMode(true)
            "dark mode off", "turn off dark mode", "disable dark mode", "dark theme off", "turn off dark theme", "light mode" ->
                ParsedCommand.DarkMode(false)
            else -> null
        }
    }

    private fun parseMessageCommands(text: String): ParsedCommand? {
        val clean = text.trim()
        val lower = clean.lowercase().trimEnd('?', '.', '!')

        if (lower == "who messaged me" || lower == "who sent me messages" || lower == "who sent messages") {
            return ParsedCommand.WhoMessaged
        }
        if (lower == "summarize my messages" || lower == "summarize messages" || lower == "summarise my messages") {
            return ParsedCommand.SummarizeMessages
        }
        if (lower == "clear message memory" || lower == "clear messages memory" || lower == "clear my messages") {
            return ParsedCommand.ClearMessageMemory
        }
        if (lower == "mark as read" || lower == "mark messages as read" || lower == "mark all as read") {
            return ParsedCommand.MarkMessagesRead
        }
        if (lower == "pause kriya" || lower == "pause accessibility") {
            return ParsedCommand.PauseKriya
        }
        if (lower == "resume kriya" || lower == "resume accessibility" || lower == "unpause kriya") {
            return ParsedCommand.ResumeKriya
        }
        if (lower == "read my new messages" || lower == "read new messages" || lower == "read my messages" || lower == "read messages") {
            return ParsedCommand.ReadMessages(senderQuery = null)
        }

        // "read Ravi's message" / "read messages from Ravi"
        Regex("""^read\s+(.+?)'s\s+messages?$""", RegexOption.IGNORE_CASE).matchEntire(clean.trimEnd('?', '.', '!'))?.let { m ->
            val sender = m.groupValues[1].trim()
            if (sender.isNotEmpty() && !sender.equals("my", ignoreCase = true)) {
                return ParsedCommand.ReadMessages(senderQuery = sender)
            }
        }
        Regex("""^(?:read\s+)?(?:any\s+)?messages?\s+from\s+(.+)$""", RegexOption.IGNORE_CASE)
            .matchEntire(clean.trimEnd('?', '.', '!'))?.let { m ->
                val sender = m.groupValues[1].trim()
                if (sender.isNotEmpty()) return ParsedCommand.ReadMessages(senderQuery = sender)
            }

        // "reply <msg> to <sender>"
        Regex("""^reply\s+(.+?)\s+to\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(clean)?.let { m ->
            val msg = m.groupValues[1].trim()
            val sender = m.groupValues[2].trim()
            if (msg.isNotEmpty() && sender.isNotEmpty()) {
                return ParsedCommand.ReplyMessage(senderQuery = sender, replyText = msg)
            }
        }

        // "reply <msg>"
        Regex("""^reply\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(clean)?.let { m ->
            val msg = m.groupValues[1].trim()
            if (msg.isNotEmpty()) {
                return ParsedCommand.ReplyMessage(senderQuery = null, replyText = msg)
            }
        }

        // "tell <sender> <msg>"
        Regex("""^tell\s+(\S+)\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(clean)?.let { m ->
            val sender = m.groupValues[1].trim()
            val msg = m.groupValues[2].trim()
            if (sender.isNotEmpty() && msg.isNotEmpty() &&
                !sender.equals("me", ignoreCase = true)
            ) {
                return ParsedCommand.ReplyMessage(senderQuery = sender, replyText = msg)
            }
        }

        return null
    }
}
