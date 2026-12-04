package com.pavan.kriya.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.Flow

sealed class MemoryTeachResult {
    data class Saved(val confirmation: String) : MemoryTeachResult()
    data class Refused(val reason: String) : MemoryTeachResult()
    data object NotMemoryCommand : MemoryTeachResult()
}

/**
 * Offline Room-backed personal memory (aliases, favorites, facts) with sensitive-data guard.
 */
class MemoryRepository(private val context: Context) {

    private val db = KriyaDatabase.getInstance(context)
    private val dao = db.memoryDao()
    private val aliasDao = db.contactAliasDao()

    fun observeFavorites(): Flow<List<FavoriteEntity>> = dao.observeFavorites()
    fun observeFacts(): Flow<List<FactEntity>> = dao.observeFacts()
    fun observeAliases(): Flow<List<ContactAliasEntity>> = dao.observeAliases()

    suspend fun getTopFavorites(limit: Int = 5): List<FavoriteEntity> {
        return dao.getAllFavorites().take(limit)
    }

    suspend fun getAllFavorites(): List<FavoriteEntity> = dao.getAllFavorites()

    suspend fun saveFavorite(key: String, value: String): MemoryTeachResult {
        val cleanKey = key.trim().lowercase()
        val cleanVal = value.trim()
        if (isSensitiveSecret("$cleanKey $cleanVal")) {
            Log.w(TAG, "Refused saving sensitive favorite: $cleanKey")
            return MemoryTeachResult.Refused(REFUSAL_MSG)
        }
        dao.upsertFavorite(FavoriteEntity(key = cleanKey, value = cleanVal))
        Log.i(TAG, "Memory saved favorite: $cleanKey = $cleanVal")
        return MemoryTeachResult.Saved("Saved: $cleanKey = $cleanVal")
    }

    suspend fun deleteFavorite(key: String) = dao.deleteFavorite(key)

    suspend fun saveFact(factText: String): MemoryTeachResult {
        val clean = factText.trim()
        if (isSensitiveSecret(clean)) {
            Log.w(TAG, "Refused saving sensitive fact")
            return MemoryTeachResult.Refused(REFUSAL_MSG)
        }
        dao.insertFact(FactEntity(factText = clean))
        Log.i(TAG, "Memory saved fact: \"$clean\"")
        return MemoryTeachResult.Saved("Saved fact: $clean")
    }

    suspend fun updateFact(id: Long, newText: String): MemoryTeachResult {
        if (isSensitiveSecret(newText)) return MemoryTeachResult.Refused(REFUSAL_MSG)
        dao.updateFact(id, newText.trim())
        return MemoryTeachResult.Saved("Updated fact")
    }

    suspend fun deleteFact(id: Long) = dao.deleteFact(id)

    suspend fun saveAlias(nickname: String, contactName: String, phoneNumber: String = ""): MemoryTeachResult {
        val cleanNick = nickname.trim().lowercase()
        val cleanContact = contactName.trim()
        if (isSensitiveSecret("$cleanNick $cleanContact")) {
            return MemoryTeachResult.Refused(REFUSAL_MSG)
        }
        aliasDao.insert(
            ContactAliasEntity(
                nickname = cleanNick,
                contactName = cleanContact,
                phoneNumber = phoneNumber
            )
        )
        Log.i(TAG, "Memory saved alias: $cleanNick = $cleanContact")
        return MemoryTeachResult.Saved("Saved: $cleanNick = $cleanContact")
    }

    suspend fun deleteAlias(nickname: String) = aliasDao.deleteByNickname(nickname)

    suspend fun clearAllMemory() {
        dao.clearFavorites()
        dao.clearFacts()
        dao.clearAliases()
        Log.i(TAG, "Cleared all personal memory")
    }

    /**
     * Parses commands like:
     * - "remember that my music app is Spotify"
     * - "my playlist is Chill Mix"
     * - "amma means Mom"
     * - "remember that amma's number is for WhatsApp only"
     */
    suspend fun tryTeachFromCommand(rawInput: String): MemoryTeachResult {
        val trimmed = rawInput.trim().replace(Regex("""\s+"""), " ")
        if (trimmed.isEmpty()) return MemoryTeachResult.NotMemoryCommand

        if (isSensitiveSecret(trimmed) &&
            (trimmed.contains("remember", true) || trimmed.contains(" is ", true) || trimmed.contains(" means ", true))
        ) {
            return MemoryTeachResult.Refused(REFUSAL_MSG)
        }

        // 1. "<nickname> means <contact>"
        val meansMatch = Regex(
            """^(?:remember\s+(?:that\s+)?)?([a-zA-Z0-9_ ]{1,25})\s+means\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).matchEntire(trimmed)
        if (meansMatch != null) {
            val nick = meansMatch.groupValues[1].trim()
            val target = meansMatch.groupValues[2].trim()
            if (nick.isNotEmpty() && target.isNotEmpty()) {
                return saveAlias(nick, target)
            }
        }

        // 2. "remember [that] <key> is <value>" or "my <key> is <value>"
        val kvMatch = Regex(
            """^(?:remember\s+(?:that\s+)?(my\s+.+?)|^(my\s+.+?))\s+is\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).matchEntire(trimmed)
        if (kvMatch != null) {
            val key = (kvMatch.groupValues[1].ifBlank { kvMatch.groupValues[2] }).trim()
            val value = kvMatch.groupValues[3].trim()
            // If it's a long sentence like "my mom's number is for WhatsApp only", treat "is for ..." as fact
            if (!value.lowercase().startsWith("for ") && key.split(" ").size <= 4) {
                return saveFavorite(key, value)
            }
        }

        // 3. "remember [that] <free-text fact>"
        val factMatch = Regex("""^remember\s+(?:that\s+)?(.+)$""", RegexOption.IGNORE_CASE)
            .matchEntire(trimmed)
        if (factMatch != null) {
            val body = factMatch.groupValues[1].trim()
            // Check simple "X is Y" inside "remember that X is Y"
            val innerKv = Regex("""^([a-zA-Z0-9_ ]{2,30})\s+is\s+([^.]+)$""", RegexOption.IGNORE_CASE)
                .matchEntire(body)
            if (innerKv != null && !innerKv.groupValues[2].lowercase().startsWith("for ")) {
                return saveFavorite(innerKv.groupValues[1], innerKv.groupValues[2])
            }
            return saveFact(body)
        }

        return MemoryTeachResult.NotMemoryCommand
    }

    /**
     * Substitutes saved favorites and `{key}` placeholders in a task or routine step.
     */
    suspend fun resolvePlaceholders(input: String): String {
        var result = input
        val favorites = dao.getAllFavorites()
        for (fav in favorites) {
            result = result.replace("{${fav.key}}", fav.value, ignoreCase = true)
            val escaped = Regex.escape(fav.key)
            val regex = Regex("""\b$escaped\b""", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(result)) {
                Log.d(TAG, "Memory substituted \"${fav.key}\" -> \"${fav.value}\"")
                result = regex.replace(result, fav.value)
            }
        }
        return result
    }

    /**
     * Detects unresolved "my <something>" reference (e.g. "my playlist") when not saved in favorites.
     */
    suspend fun findMissingFavoriteKey(task: String): String? {
        val favorites = dao.getAllFavorites().map { it.key.lowercase() }.toSet()
        val match = Regex("""\b(my\s+(?:music\s+app|video\s+app|playlist|news\s+app|browser|maps\s+app))\b""", RegexOption.IGNORE_CASE)
            .find(task) ?: return null
        val key = match.groupValues[1].trim().lowercase().replace(Regex("""\s+"""), " ")
        return if (key !in favorites) key else null
    }

    companion object {
        private const val TAG = "Kriya"
        private const val REFUSAL_MSG =
            "Cannot save passwords, OTPs, card, or bank details to memory."

        private val SECRET_KEYWORDS_REGEX = Regex(
            """\b(password|passcode|pin|otp|cvv|cvc|credit\s*card|debit\s*card|card\s*number|bank\s*account|ifsc|upi\s*pin|secret\s*key|atm\s*pin)\b""",
            RegexOption.IGNORE_CASE
        )
        private val CARD_DIGITS_REGEX = Regex("""\b(?:\d[ -]?){13,19}\b""")

        fun isSensitiveSecret(text: String): Boolean {
            return SECRET_KEYWORDS_REGEX.containsMatchIn(text) ||
                CARD_DIGITS_REGEX.containsMatchIn(text)
        }
    }
}
