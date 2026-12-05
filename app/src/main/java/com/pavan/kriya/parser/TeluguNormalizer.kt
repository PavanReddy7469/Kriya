package com.pavan.kriya.parser

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Rule-based Telugu & Tenglish normalizer backed by `assets/telugu_dictionary.json`.
 * Converts Telugu digits, number words, time/day words, and structured Telugu/Tenglish
 * commands into Phase 1 / Phase 5.1 English commands without needing an LLM.
 */
object TeluguNormalizer {

    data class Dictionary(
        val digits: Map<String, String> = DEFAULT_DIGITS,
        val numberWords: Map<String, String> = DEFAULT_NUMBER_WORDS,
        val timePeriods: Map<String, String> = DEFAULT_TIME_PERIODS,
        val dayAndMonthWords: Map<String, String> = emptyMap(),
        val appNames: Map<String, String> = DEFAULT_APP_NAMES,
        val exactPhrases: Map<String, String> = DEFAULT_EXACT_PHRASES,
        val contactAliases: Map<String, String> = DEFAULT_CONTACT_ALIASES
    )

    private val TENGLISH_HINT_REGEX = Regex(
        """\b(cheyyi|cheyi|pettu|penchu|tagginchu|pampu|veyyi|aapu|gantalaku|gantalaki|entha|ayindi|unda|nundi)\b""",
        RegexOption.IGNORE_CASE
    )

    private val DEFAULT_DIGITS = mapOf(
        "౦" to "0", "౧" to "1", "౨" to "2", "౩" to "3", "౪" to "4",
        "౫" to "5", "౬" to "6", "౭" to "7", "౮" to "8", "౯" to "9"
    )

    private val DEFAULT_NUMBER_WORDS = mapOf(
        "ఒకటి" to "1", "okati" to "1",
        "రెండు" to "2", "rendu" to "2",
        "మూడు" to "3", "moodu" to "3",
        "నాలుగు" to "4", "naalugu" to "4",
        "ఐదు" to "5", "aidu" to "5",
        "ఆరు" to "6", "aaru" to "6",
        "ఏడు" to "7", "edu" to "7",
        "ఎనిమిది" to "8", "enimidi" to "8",
        "తొమ్మిది" to "9", "tommidi" to "9",
        "పది" to "10", "padi" to "10",
        "పదిహేను" to "15", "padihenu" to "15",
        "ఇరవై" to "20", "iravai" to "20",
        "ముప్పై" to "30", "muppai" to "30",
        "యాభై" to "50", "yabhai" to "50"
    )

    private val DEFAULT_TIME_PERIODS = mapOf(
        "ఉదయం" to "am", "పొద్దున" to "am", "udayam" to "am", "podunna" to "am",
        "మధ్యాహ్నం" to "pm", "madhyahnam" to "pm",
        "సాయంత్రం" to "pm", "sayantram" to "pm",
        "రాత్రి" to "pm", "ratri" to "pm"
    )

    private val DEFAULT_APP_NAMES = mapOf(
        "యూట్యూబ్" to "youtube",
        "స్పాటిఫై" to "spotify",
        "వాట్సాప్" to "whatsapp",
        "సెట్టింగ్స్" to "settings",
        "కెమెరా" to "camera"
    )

    private val DEFAULT_EXACT_PHRASES = mapOf(
        "టార్చ్ ఆన్ చెయ్యి" to "flashlight on",
        "టార్చ్ ఆన్ చేయి" to "flashlight on",
        "torch veyyi" to "flashlight on",
        "టార్చ్ ఆఫ్ చెయ్యి" to "flashlight off",
        "వాల్యూమ్ పెంచు" to "volume up",
        "volume penchu" to "volume up",
        "వాల్యూమ్ తగ్గించు" to "volume down",
        "volume tagginchu" to "volume down"
    )

    private val DEFAULT_CONTACT_ALIASES = mapOf(
        "అమ్మ" to "amma",
        "నాన్న" to "nanna",
        "రవి" to "ravi"
    )

    @Volatile
    private var dictionary: Dictionary = Dictionary()

    fun init(context: Context) {
        try {
            val jsonText = context.assets.open("telugu_dictionary.json").bufferedReader().use { it.readText() }
            dictionary = parseJson(jsonText)
        } catch (_: Exception) {
            // Keep default/fallback dictionary
        }
    }

    private fun loadJvmFallbackOrDefault(): Dictionary {
        val candidates = listOf(
            File("app/src/main/assets/telugu_dictionary.json"),
            File("src/main/assets/telugu_dictionary.json")
        )
        for (f in candidates) {
            if (f.exists()) {
                runCatching {
                    return parseJson(f.readText())
                }
            }
        }
        return Dictionary()
    }

    private fun parseJson(jsonText: String): Dictionary {
        val obj = JSONObject(jsonText)
        fun readMap(key: String): Map<String, String> {
            val child = obj.optJSONObject(key) ?: return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = child.keys() ?: return emptyMap()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k.lowercase()] = child.optString(k, "")
            }
            return out
        }
        return Dictionary(
            digits = readMap("digits").ifEmpty { DEFAULT_DIGITS },
            numberWords = readMap("numberWords").ifEmpty { DEFAULT_NUMBER_WORDS },
            timePeriods = readMap("timePeriods").ifEmpty { DEFAULT_TIME_PERIODS },
            dayAndMonthWords = readMap("dayAndMonthWords"),
            appNames = readMap("appNames").ifEmpty { DEFAULT_APP_NAMES },
            exactPhrases = readMap("exactPhrases").ifEmpty { DEFAULT_EXACT_PHRASES },
            contactAliases = readMap("contactAliases").ifEmpty { DEFAULT_CONTACT_ALIASES }
        )
    }

    fun containsTeluguScript(text: String): Boolean {
        return text.any { it in '\u0C00'..'\u0C7F' }
    }

    fun isLikelyTeluguOrTenglish(text: String): Boolean {
        if (containsTeluguScript(text)) return true
        val lower = text.lowercase()
        return TENGLISH_HINT_REGEX.containsMatchIn(lower)
    }

    fun detectCommandLanguage(text: String, setting: String): String {
        return when (setting.lowercase()) {
            "te" -> "te"
            "en" -> "en"
            else -> if (isLikelyTeluguOrTenglish(text)) "te" else "en"
        }
    }

    fun normalizeDigitsAndNumbers(text: String): String {
        var out = text
        for ((telDigit, asciiDigit) in dictionary.digits) {
            out = out.replace(telDigit, asciiDigit)
        }
        // Replace longest number words first so multi-char words match cleanly
        val sortedWords = dictionary.numberWords.entries.sortedByDescending { it.key.length }
        for ((word, digit) in sortedWords) {
            out = out.replace(
                Regex("""(?<!\p{L})${Regex.escape(word)}(?!\p{L})""", RegexOption.IGNORE_CASE),
                digit
            )
        }
        return out.replace(Regex("""\s+"""), " ").trim()
    }

    fun mapContactAliasToEnglish(query: String): String? {
        val key = query.trim().lowercase()
        return dictionary.contactAliases[key]
    }

    fun mapEnglishAliasToTelugu(query: String): String? {
        val target = query.trim().lowercase()
        return dictionary.contactAliases.entries.firstOrNull { it.value.equals(target, ignoreCase = true) }?.key
    }

    /**
     * Translates a Telugu or Tenglish command into its Phase 1 / Phase 5.1 English form,
     * or returns null if the input is not a rule-matched Telugu/Tenglish command.
     */
    fun translateToEnglishCommand(rawText: String): String? {
        val cleaned = rawText.trim().replace(Regex("""\s+"""), " ")
        if (cleaned.isEmpty()) return null

        val lower = cleaned.lowercase()
        dictionary.exactPhrases[lower]?.let { return it }

        val numNormalized = normalizeDigitsAndNumbers(cleaned)
        val numLower = numNormalized.lowercase()
        dictionary.exactPhrases[numLower]?.let { return it }

        // 0. Message commands in Telugu/Tenglish
        when (numLower.trimEnd('?', '.', '!')) {
            "కొత్త మెసేజ్లు చదువు", "కొత్త మెసేజ్ చదువు", "మెసేజ్లు చదువు", "kotha messages chaduvu", "messages chaduvu" ->
                return "read my new messages"
            "ఎవరు మెసేజ్ చేశారు", "evaru message chesaru" ->
                return "who messaged me"
            "మెసేజ్లు సమ్మరైజ్ చెయ్యి", "messages summarize cheyyi" ->
                return "summarize my messages"
            "మెసేజ్ మెమరీ క్లియర్ చెయ్యి", "message memory clear cheyyi" ->
                return "clear message memory"
            "రీడ్ గా మార్క్ చెయ్యి", "mark as read cheyyi" ->
                return "mark as read"
        }

        // "<name>కి <msg> అని రిప్లై చెయ్యి" / "<name> ki <msg> ani reply cheyyi"
        val teReplyPatterns = listOf(
            Regex("""^(.+?)(?:కి|కు)\s+(.+?)\s+అని\s+రిప్లై\s+(?:చెయ్యి|చేయి)$"""),
            Regex("""^(.+?)\s+(?:ki|ku)\s+(.+?)\s+ani\s+reply\s+(?:cheyyi|cheyi)$""", RegexOption.IGNORE_CASE)
        )
        for (p in teReplyPatterns) {
            p.matchEntire(numNormalized)?.let { m ->
                val rawSender = m.groupValues[1].trim()
                val replyMsg = m.groupValues[2].trim()
                val sender = dictionary.contactAliases[rawSender.lowercase()] ?: rawSender
                if (sender.isNotEmpty() && replyMsg.isNotEmpty()) {
                    return "reply $replyMsg to $sender"
                }
            }
        }

        // 1. Alarm: "6 గంటలకు అలారం పెట్టు" / "ఉదయం 6 గంటలకు అలారం పెట్టు" / "6 gantalaku alarm pettu"
        parseTeluguAlarm(numNormalized)?.let { return it }

        // 2. Volume / Brightness / Screen timeout with numbers
        Regex("""^(?:వాల్యూమ్|volume)\s+(\d{1,3})\s*%?\s*(?:పెట్టు|pettu|set)?$""", RegexOption.IGNORE_CASE)
            .matchEntire(numNormalized)?.let { m ->
                return "set volume to ${m.groupValues[1]}%"
            }
        Regex("""^(?:బ్రైట్‌నెస్|బ్రైట్నెస్|brightness)\s+(\d{1,3})\s*%?\s*(?:పెట్టు|pettu|set)?$""", RegexOption.IGNORE_CASE)
            .matchEntire(numNormalized)?.let { m ->
                return "set brightness to ${m.groupValues[1]}%"
            }
        Regex("""^(?:స్క్రీన్ టైంఅవుట్|screen timeout)\s+(\d+)\s*(?:సెకన్లు|seconds|sec|s)?$""", RegexOption.IGNORE_CASE)
            .matchEntire(numNormalized)?.let { m ->
                return "screen timeout ${m.groupValues[1]} seconds"
            }
        Regex("""^(?:స్క్రీన్ టైంఅవుట్|screen timeout)\s+(\d+)\s*(?:నిమిషాలు|minutes|min|m)$""", RegexOption.IGNORE_CASE)
            .matchEntire(numNormalized)?.let { m ->
                return "screen timeout ${m.groupValues[1]} minutes"
            }

        // 3. WhatsApp: "రవికి వాట్సాప్ లో హాయ్ పంపు" / "ravi ki whatsapp lo hi pampu"
        val waPatterns = listOf(
            Regex("""^(.+?)(?:కి|కు)\s+వాట్సాప్(?:\s+లో)?\s+(.+?)\s+(?:పంపు|పంపించు|మెసేజ్ చెయ్యి|మెసేజ్ చేయి)$"""),
            Regex("""^(.+?)\s+(?:ki|ku)\s+whatsapp(?:\s+lo)?\s+(.+?)\s+(?:pampu|pamppu|send cheyyi|pettu)$""", RegexOption.IGNORE_CASE)
        )
        for (p in waPatterns) {
            p.matchEntire(numNormalized)?.let { m ->
                val rawContact = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                val contact = dictionary.contactAliases[rawContact.lowercase()] ?: rawContact
                if (contact.isNotEmpty() && msg.isNotEmpty()) {
                    return "whatsapp $contact $msg"
                }
            }
        }

        // 4. SMS: "రవికి మెసేజ్ హాయ్ పంపు" / "ravi ki sms hi pampu"
        val smsPatterns = listOf(
            Regex("""^(.+?)(?:కి|కు)\s+(?:మెసేజ్|ఎస్ఎంఎస్)\s+(.+?)\s+(?:పంపు|పంపించు)$"""),
            Regex("""^(.+?)\s+(?:ki|ku)\s+(?:sms|message)\s+(.+?)\s+(?:pampu|send cheyyi)$""", RegexOption.IGNORE_CASE)
        )
        for (p in smsPatterns) {
            p.matchEntire(numNormalized)?.let { m ->
                val rawContact = m.groupValues[1].trim()
                val msg = m.groupValues[2].trim()
                val contact = dictionary.contactAliases[rawContact.lowercase()] ?: rawContact
                if (contact.isNotEmpty() && msg.isNotEmpty()) {
                    return "sms $contact $msg"
                }
            }
        }

        // 5. Call: "అమ్మకు కాల్ చేయి" / "amma ki call cheyyi" (+ optional SIM prefix)
        val callPatterns = listOf(
            Regex("""^(?:(sim\s*\d+)\s+(?:నుండి|nundi)\s+)?(.+?)(?:కి|కు)\s+(?:కాల్|ఫోన్)\s+(?:చేయి|చెయ్యి|కొట్టు)$""", RegexOption.IGNORE_CASE),
            Regex("""^(?:(sim\s*\d+)\s+nundi\s+)?(.+?)\s+(?:ki|ku)\s+(?:call|phone)\s+(?:cheyyi|cheyi|kottu)$""", RegexOption.IGNORE_CASE)
        )
        for (p in callPatterns) {
            p.matchEntire(numNormalized)?.let { m ->
                val sim = m.groupValues[1].trim()
                val rawContact = m.groupValues[2].trim()
                val contact = dictionary.contactAliases[rawContact.lowercase()] ?: rawContact
                if (contact.isNotEmpty()) {
                    return if (sim.isNotEmpty()) "call $contact from $sim" else "call $contact"
                }
            }
        }

        // 6. Open app: "యూట్యూబ్ ఓపెన్ చెయ్యి" / "youtube open cheyyi"
        val openPatterns = listOf(
            Regex("""^(.+?)\s+(?:ఓపెన్|తెరువు|లాంచ్)\s*(?:చెయ్యి|చేయి)?$"""),
            Regex("""^(.+?)\s+(?:open|launch|start)\s+(?:cheyyi|cheyi)$""", RegexOption.IGNORE_CASE)
        )
        for (p in openPatterns) {
            p.matchEntire(numNormalized)?.let { m ->
                val rawApp = m.groupValues[1].trim()
                val app = dictionary.appNames[rawApp.lowercase()] ?: rawApp
                if (app.isNotEmpty()) {
                    return "open $app"
                }
            }
        }

        return null
    }

    private fun parseTeluguAlarm(text: String): String? {
        val pattern = Regex(
            """^(?:(ఉదయం|పొద్దున|మధ్యాహ్నం|సాయంత్రం|రాత్రి|udayam|podunna|madhyahnam|sayantram|ratri)\s+)?(\d{1,2})(?::(\d{2}))?\s*(?:గంటలకు|గంటలకి|gantalaku|gantalaki|ki|ku)?\s*(?:అలారం|alarm)\s*(?:పెట్టు|pettu|set cheyyi)?$""",
            RegexOption.IGNORE_CASE
        )
        val m = pattern.matchEntire(text.trim()) ?: return null
        val periodWord = m.groupValues[1].lowercase()
        val hour = m.groupValues[2].toIntOrNull() ?: return null
        val minPart = m.groupValues[3].takeIf { it.isNotEmpty() }?.let { ":$it" } ?: ""
        val amPm = dictionary.timePeriods[periodWord] ?: if (hour in 1..11) "am" else ""
        return "set alarm $hour$minPart$amPm"
    }
}
