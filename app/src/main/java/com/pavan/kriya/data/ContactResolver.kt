package com.pavan.kriya.data

import android.content.Context
import android.provider.ContactsContract
import android.util.Log
import com.pavan.kriya.parser.TeluguNormalizer
import kotlinx.coroutines.runBlocking

data class ContactMatch(
    val displayName: String,
    val phoneNumber: String
)

/**
 * Resolves spoken or typed contact names (including nickname aliases like "amma" -> "Mom")
 * against the device's local Contacts provider. Completely offline.
 */
class ContactResolver(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val aliasDao by lazy {
        KriyaDatabase.getInstance(context).contactAliasDao()
    }

    fun getAllAliases(): Map<String, String> {
        val merged = DEFAULT_ALIASES.toMutableMap()
        prefs.all.forEach { (k, v) ->
            if (v is String && k.isNotBlank() && v.isNotBlank()) {
                merged[k.lowercase()] = v
            }
        }
        runCatching {
            runBlocking { aliasDao.getAll() }.forEach { entity ->
                merged[entity.nickname.lowercase()] = entity.contactName
            }
        }
        return merged
    }

    fun setAlias(nickname: String, targetContactName: String, phoneNumber: String = "") {
        val key = nickname.trim().lowercase()
        val value = targetContactName.trim()
        if (key.isNotEmpty() && value.isNotEmpty()) {
            prefs.edit().putString(key, value).apply()
            runCatching {
                runBlocking {
                    aliasDao.insert(
                        ContactAliasEntity(
                            nickname = key,
                            contactName = value,
                            phoneNumber = phoneNumber
                        )
                    )
                }
            }
            Log.i("Kriya", "Saved contact alias: \"$key\" -> \"$value\"")
            val paired = TeluguNormalizer.mapContactAliasToEnglish(key)
                ?: TeluguNormalizer.mapEnglishAliasToTelugu(key)
            if (paired != null && !paired.equals(key, ignoreCase = true)) {
                prefs.edit().putString(paired.lowercase(), value).apply()
                runCatching {
                    runBlocking {
                        aliasDao.insert(
                            ContactAliasEntity(
                                nickname = paired.lowercase(),
                                contactName = value,
                                phoneNumber = phoneNumber
                            )
                        )
                    }
                }
            }
        }
    }

    fun resolveAlias(query: String): String {
        val normalized = query.trim().lowercase()
        return getAllAliases()[normalized] ?: query.trim()
    }

    fun resolve(query: String): ContactMatch? {
        return resolveAll(query).firstOrNull()
    }

    /**
     * Resolves a contact query (or its alias, or spoken/raw digits) to all matching contacts
     * deduplicated by normalized phone number.
     */
    fun resolveAll(query: String): List<ContactMatch> {
        val raw = query.trim()
        if (raw.isEmpty()) return emptyList()

        // 1. Check direct phone number or spoken digits ("call 98xxxxxxxx" / "call nine eight...")
        parsePhoneNumberOrSpokenDigits(raw)?.let { digits ->
            return listOf(ContactMatch(displayName = digits, phoneNumber = digits))
        }

        // 2. Check Room alias with exact saved phone number
        val normalizedKey = raw.lowercase()
        val roomAlias = runCatching { runBlocking { aliasDao.findByNickname(normalizedKey) } }.getOrNull()
        if (roomAlias != null && roomAlias.phoneNumber.isNotBlank()) {
            return listOf(ContactMatch(roomAlias.contactName, roomAlias.phoneNumber))
        }

        val mappedEn = TeluguNormalizer.mapContactAliasToEnglish(raw)
        val mappedTe = TeluguNormalizer.mapEnglishAliasToTelugu(raw)
        val aliased = resolveAlias(mappedEn ?: raw)
        val candidates = listOfNotNull(aliased, mappedEn?.let { resolveAlias(it) }, mappedEn, mappedTe, raw)
            .distinctBy { it.lowercase() }

        val contacts = queryAllPhoneContacts()
        if (contacts.isEmpty()) return emptyList()

        val matched = mutableListOf<ContactMatch>()
        for (candidate in candidates) {
            val lower = candidate.lowercase()
            val exact = contacts.filter { it.displayName.equals(candidate, ignoreCase = true) }
            val starts = contacts.filter { it.displayName.lowercase().startsWith(lower) }
            val contains = contacts.filter { it.displayName.lowercase().contains(lower) }
            matched.addAll(exact)
            matched.addAll(starts)
            matched.addAll(contains)
            if (matched.isNotEmpty()) break
        }

        val deduped = matched.distinctBy { it.phoneNumber.filter { ch -> ch.isDigit() }.takeLast(10) }
        if (deduped.size == 1 && TeluguNormalizer.containsTeluguScript(raw)) {
            setAlias(raw, deduped.first().displayName, deduped.first().phoneNumber)
        }
        return deduped
    }

    fun getTopContacts(limit: Int = 6): List<ContactMatch> {
        return queryAllPhoneContacts()
            .distinctBy { it.phoneNumber.filter { ch -> ch.isDigit() }.takeLast(10) }
            .take(limit)
    }

    private fun parsePhoneNumberOrSpokenDigits(raw: String): String? {
        val wordToDigit = mapOf(
            "zero" to '0', "oh" to '0', "one" to '1', "two" to '2',
            "three" to '3', "four" to '4', "five" to '5', "six" to '6',
            "seven" to '7', "eight" to '8', "nine" to '9'
        )
        val tokens = raw.lowercase().split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (tokens.size >= 7 && tokens.all { it in wordToDigit || it.all { ch -> ch.isDigit() } }) {
            val spokenDigits = tokens.joinToString("") { tok ->
                wordToDigit[tok]?.toString() ?: tok
            }
            if (spokenDigits.length >= 7) return spokenDigits
        }

        val digitsOnly = raw.filter { it.isDigit() || it == '+' }
        if (digitsOnly.count { it.isDigit() } >= 7 && raw.none { it.isLetter() }) {
            return digitsOnly
        }
        return null
    }

    private fun queryAllPhoneContacts(): List<ContactMatch> {
        val results = mutableListOf<ContactMatch>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val sortOrder = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return emptyList()

                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isNotEmpty() && number.isNotEmpty()) {
                        results.add(ContactMatch(displayName = name, phoneNumber = number))
                    }
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }

        return results
    }

    companion object {
        private const val PREFS_NAME = "kriya_contact_aliases"

        val DEFAULT_ALIASES: Map<String, String> = mapOf(
            "amma" to "Mom",
            "mom" to "Mom",
            "ma" to "Mom",
            "nanna" to "Dad",
            "appa" to "Dad",
            "papa" to "Dad",
            "dad" to "Dad",
            "bro" to "Brother",
            "sis" to "Sister"
        )
    }
}
