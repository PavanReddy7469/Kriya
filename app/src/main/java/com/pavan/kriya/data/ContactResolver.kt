package com.pavan.kriya.data

import android.content.Context
import android.provider.ContactsContract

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

    fun getAllAliases(): Map<String, String> {
        val merged = DEFAULT_ALIASES.toMutableMap()
        prefs.all.forEach { (k, v) ->
            if (v is String && k.isNotBlank() && v.isNotBlank()) {
                merged[k.lowercase()] = v
            }
        }
        return merged
    }

    fun setAlias(nickname: String, targetContactName: String) {
        val key = nickname.trim().lowercase()
        val value = targetContactName.trim()
        if (key.isNotEmpty() && value.isNotEmpty()) {
            prefs.edit().putString(key, value).apply()
        }
    }

    fun resolveAlias(query: String): String {
        val normalized = query.trim().lowercase()
        return getAllAliases()[normalized] ?: query.trim()
    }

    /**
     * Resolves a contact query (or its alias) to the best matching ContactMatch.
     */
    fun resolve(query: String): ContactMatch? {
        val raw = query.trim()
        if (raw.isEmpty()) return null

        val aliased = resolveAlias(raw)
        val candidates = listOf(aliased, raw).distinctBy { it.lowercase() }

        val contacts = queryAllPhoneContacts()
        if (contacts.isEmpty()) return null

        for (candidate in candidates) {
            val lower = candidate.lowercase()
            // 1. Exact match (case-insensitive)
            contacts.firstOrNull { it.displayName.equals(candidate, ignoreCase = true) }
                ?.let { return it }

            // 2. Starts-with match
            contacts.firstOrNull { it.displayName.lowercase().startsWith(lower) }
                ?.let { return it }

            // 3. Word-boundary or substring match
            contacts.firstOrNull { it.displayName.lowercase().contains(lower) }
                ?.let { return it }
        }

        // 4. If query itself looks like a phone number, return directly
        val digitsOnly = raw.filter { it.isDigit() || it == '+' }
        if (digitsOnly.count { it.isDigit() } >= 7) {
            return ContactMatch(displayName = raw, phoneNumber = digitsOnly)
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
