package com.pavan.kriya.data

import android.content.Context
import android.net.Uri
import com.pavan.kriya.safety.SafetyGuardrails
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exports and imports skills, memory (favorites & facts), routines, contact aliases,
 * settings, and the app blocklist to/from a single JSON file.
 * Never includes messages or the safety log. AI model files must be re-loaded separately.
 */
object BackupRestoreManager {

    suspend fun exportToUri(context: Context, uri: Uri): Result<String> = runCatching {
        val db = KriyaDatabase.getInstance(context)
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAtMs", System.currentTimeMillis())

        // Skills
        val skillsArr = JSONArray()
        db.skillDao().getAll().forEach { s ->
            skillsArr.put(JSONObject().apply {
                put("appLabel", s.appLabel)
                put("appPackage", s.appPackage)
                put("intent", s.intent)
                put("pattern", s.pattern)
                put("stepsScript", s.stepsScript)
            })
        }
        root.put("skills", skillsArr)

        // Favorites & Facts
        val favArr = JSONArray()
        db.memoryDao().getAllFavorites().forEach { f ->
            favArr.put(JSONObject().apply {
                put("key", f.key)
                put("value", f.value)
            })
        }
        root.put("favorites", favArr)

        val factsArr = JSONArray()
        db.memoryDao().getAllFacts().forEach { f ->
            factsArr.put(f.factText)
        }
        root.put("facts", factsArr)

        // Routines
        val routinesArr = JSONArray()
        db.routineDao().getAll().forEach { r ->
            routinesArr.put(JSONObject().apply {
                put("name", r.name)
                put("triggers", r.triggers)
                put("stepsSerialized", r.stepsSerialized)
                if (r.scheduleHour != null) put("scheduleHour", r.scheduleHour)
                if (r.scheduleMinute != null) put("scheduleMinute", r.scheduleMinute)
            })
        }
        root.put("routines", routinesArr)

        // Contact Aliases
        val aliasArr = JSONArray()
        db.contactAliasDao().getAll().forEach { a ->
            aliasArr.put(JSONObject().apply {
                put("nickname", a.nickname)
                put("contactName", a.contactName)
                put("phoneNumber", a.phoneNumber)
            })
        }
        root.put("aliases", aliasArr)

        // Settings
        val settingsObj = JSONObject().apply {
            put("startOnBoot", SettingsStore.isStartOnBoot(context))
            put("bubbleIdleOpacity", SettingsStore.getBubbleIdleOpacity(context).toDouble())
            put("speakResponses", SettingsStore.isSpeakResponses(context))
            put("voiceLanguage", SettingsStore.getVoiceLanguage(context))
            put("commandLanguage", SettingsStore.getCommandLanguage(context))
            put("spokenReplyLanguage", SettingsStore.getSpokenReplyLanguage(context))
            put("wakeWordEnabled", SettingsStore.isWakeWordEnabled(context))
            put("wakeWordOverBluetooth", SettingsStore.isWakeWordOverBluetooth(context))
            put("listenHeadsetOnly", SettingsStore.isListenHeadsetOnly(context))
            put("wakeSensitivity", SettingsStore.getWakeSensitivity(context))
            put("autoStopScreenOff30Min", SettingsStore.isAutoStopScreenOff30Min(context))
            put("readMessagesHeadsetOnly", SettingsStore.isReadMessagesHeadsetOnly(context))
            put("maxMessagesPerHour", SettingsStore.getMaxMessagesPerHour(context))
            put("maxCallsPerHour", SettingsStore.getMaxCallsPerHour(context))
            put("privacyLockEnabled", SettingsStore.isPrivacyLockEnabled(context))
        }
        root.put("settings", settingsObj)

        // Blocklist
        val blockArr = JSONArray()
        SettingsStore.getCustomBlockedApps(context).forEach { blockArr.put(it) }
        root.put("customBlockedApps", blockArr)

        val removedBlockArr = JSONArray()
        SettingsStore.getRemovedDefaultBlocks(context).forEach { removedBlockArr.put(it) }
        root.put("removedDefaultBlocks", removedBlockArr)

        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(root.toString(2).toByteArray(Charsets.UTF_8))
        } ?: error("Could not open destination file")

        "Exported ${skillsArr.length()} skills, ${favArr.length()} favorites, ${routinesArr.length()} routines, ${aliasArr.length()} aliases (AI model not included)"
    }

    suspend fun importFromUri(context: Context, uri: Uri): Result<String> = runCatching {
        val jsonText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Could not open backup file")
        val root = JSONObject(jsonText)
        val db = KriyaDatabase.getInstance(context)

        var skillsCount = 0
        root.optJSONArray("skills")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                db.skillDao().insert(
                    SkillEntity(
                        appLabel = o.optString("appLabel", ""),
                        appPackage = o.optString("appPackage", ""),
                        intent = o.optString("intent", ""),
                        pattern = o.optString("pattern", o.optString("phrase", "")),
                        stepsScript = o.optString("stepsScript", o.optString("resolvedScript", ""))
                    )
                )
                skillsCount++
            }
        }

        root.optJSONArray("favorites")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                db.memoryDao().upsertFavorite(FavoriteEntity(o.getString("key"), o.getString("value")))
            }
        }

        root.optJSONArray("facts")?.let { arr ->
            for (i in 0 until arr.length()) {
                val text = arr.optString(i).trim()
                if (text.isNotEmpty()) db.memoryDao().insertFact(FactEntity(factText = text))
            }
        }

        var routinesCount = 0
        root.optJSONArray("routines")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                db.routineDao().insert(
                    RoutineEntity(
                        name = o.getString("name"),
                        triggers = o.getString("triggers"),
                        stepsSerialized = o.getString("stepsSerialized"),
                        scheduleHour = if (o.has("scheduleHour")) o.getInt("scheduleHour") else null,
                        scheduleMinute = if (o.has("scheduleMinute")) o.getInt("scheduleMinute") else null
                    )
                )
                routinesCount++
            }
        }

        root.optJSONArray("aliases")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                db.contactAliasDao().insert(
                    ContactAliasEntity(
                        nickname = o.getString("nickname"),
                        contactName = o.getString("contactName"),
                        phoneNumber = o.optString("phoneNumber", "")
                    )
                )
            }
        }

        root.optJSONObject("settings")?.let { s ->
            if (s.has("startOnBoot")) SettingsStore.setStartOnBoot(context, s.getBoolean("startOnBoot"))
            if (s.has("bubbleIdleOpacity")) SettingsStore.setBubbleIdleOpacity(context, s.getDouble("bubbleIdleOpacity").toFloat())
            if (s.has("speakResponses")) SettingsStore.setSpeakResponses(context, s.getBoolean("speakResponses"))
            if (s.has("voiceLanguage")) SettingsStore.setVoiceLanguage(context, s.getString("voiceLanguage"))
            if (s.has("commandLanguage")) SettingsStore.setCommandLanguage(context, s.getString("commandLanguage"))
            if (s.has("spokenReplyLanguage")) SettingsStore.setSpokenReplyLanguage(context, s.getString("spokenReplyLanguage"))
            if (s.has("wakeWordEnabled")) SettingsStore.setWakeWordEnabled(context, s.getBoolean("wakeWordEnabled"))
            if (s.has("wakeWordOverBluetooth")) SettingsStore.setWakeWordOverBluetooth(context, s.getBoolean("wakeWordOverBluetooth"))
            if (s.has("listenHeadsetOnly")) SettingsStore.setListenHeadsetOnly(context, s.getBoolean("listenHeadsetOnly"))
            if (s.has("wakeSensitivity")) SettingsStore.setWakeSensitivity(context, s.getString("wakeSensitivity"))
            if (s.has("autoStopScreenOff30Min")) SettingsStore.setAutoStopScreenOff30Min(context, s.getBoolean("autoStopScreenOff30Min"))
            if (s.has("readMessagesHeadsetOnly")) SettingsStore.setReadMessagesHeadsetOnly(context, s.getBoolean("readMessagesHeadsetOnly"))
            if (s.has("maxMessagesPerHour")) SettingsStore.setMaxMessagesPerHour(context, s.getInt("maxMessagesPerHour"))
            if (s.has("maxCallsPerHour")) SettingsStore.setMaxCallsPerHour(context, s.getInt("maxCallsPerHour"))
            if (s.has("privacyLockEnabled")) SettingsStore.setPrivacyLockEnabled(context, s.getBoolean("privacyLockEnabled"))
        }

        root.optJSONArray("customBlockedApps")?.let { arr ->
            for (i in 0 until arr.length()) {
                SettingsStore.addBlockedApp(context, arr.optString(i))
            }
        }
        root.optJSONArray("removedDefaultBlocks")?.let { arr ->
            for (i in 0 until arr.length()) {
                SettingsStore.removeBlockedApp(context, arr.optString(i))
            }
        }

        "Restored $skillsCount skills, $routinesCount routines, memory & settings. Note: reload the AI model file manually."
    }
}
