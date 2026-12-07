package com.pavan.kriya.parser

/**
 * Keeps the last task as conversational context for 2 minutes (120,000 ms)
 * and resolves pronouns/follow-ups ("it", "him", "her", "that app", "again", "louder", "the same")
 * using deterministic rules first.
 */
object ConversationContext {

    private const val CONTEXT_TTL_MS = 120_000L

    @Volatile
    var lastCommandText: String? = null
        private set

    @Volatile
    var lastContact: String? = null
        private set

    @Volatile
    var lastApp: String? = null
        private set

    @Volatile
    private var lastUpdatedAtMs: Long = 0L

    fun update(rawInput: String, parsed: ParsedCommand? = null) {
        val clean = rawInput.trim()
        if (clean.isEmpty()) return
        lastCommandText = clean
        lastUpdatedAtMs = System.currentTimeMillis()

        when (parsed) {
            is ParsedCommand.CallContact -> lastContact = parsed.contactQuery
            is ParsedCommand.SendSms -> lastContact = parsed.contactQuery
            is ParsedCommand.SendWhatsApp -> lastContact = parsed.contactQuery
            is ParsedCommand.ReplyMessage -> parsed.senderQuery?.let { lastContact = it }
            is ParsedCommand.OpenApp -> lastApp = parsed.appQuery
            else -> {
                Regex("""\bon\s+([a-zA-Z0-9\s]+)$""", RegexOption.IGNORE_CASE).find(clean)?.let {
                    lastApp = it.groupValues[1].trim()
                }
            }
        }
    }

    fun isFresh(): Boolean {
        return lastUpdatedAtMs > 0L && (System.currentTimeMillis() - lastUpdatedAtMs) <= CONTEXT_TTL_MS
    }

    fun resolveFollowUp(rawInput: String): String {
        val text = rawInput.trim()
        if (text.isEmpty() || !isFresh()) return text
        val lower = text.lowercase()

        if (lower == "again" || lower == "do it again" || lower == "repeat" || lower == "one more time") {
            return lastCommandText ?: text
        }

        if (lower == "louder" || lower == "a bit louder" || lower == "little louder") {
            return "volume up"
        }
        if (lower == "quieter" || lower == "a bit quieter" || lower == "softer") {
            return "volume down"
        }

        // "message him I'm late" / "call her" / "whatsapp him ok"
        lastContact?.let { contact ->
            Regex("""^(?:message|whatsapp|text|sms)\s+(?:him|her)\s+(.+)$""", RegexOption.IGNORE_CASE)
                .matchEntire(text)?.let { m ->
                    return "whatsapp $contact ${m.groupValues[1].trim()}"
                }
            if (lower == "call him" || lower == "call her" || lower == "call him back" || lower == "call her back") {
                return "call $contact"
            }
        }

        // "open that app" / "open it"
        lastApp?.let { app ->
            if (lower == "open that app" || lower == "open it" || lower == "launch that app") {
                return "open $app"
            }
        }

        // "do the same on Spotify" / "the same on YouTube"
        Regex("""^(?:do\s+)?the\s+same\s+on\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(text)?.let { m ->
            val newApp = m.groupValues[1].trim()
            val prev = lastCommandText
            if (!prev.isNullOrBlank() && newApp.isNotEmpty()) {
                val replaced = prev.replace(Regex("""\bon\s+\S+(?:\s+\S+)?$""", RegexOption.IGNORE_CASE), "on $newApp")
                return if (replaced != prev) replaced else "$prev on $newApp"
            }
        }

        return text
    }

    fun clear() {
        lastCommandText = null
        lastContact = null
        lastApp = null
        lastUpdatedAtMs = 0L
    }
}
