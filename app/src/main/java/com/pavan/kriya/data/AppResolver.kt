package com.pavan.kriya.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class AppMatch(
    val label: String,
    val packageName: String
)

/**
 * Resolves user-friendly app names (e.g. "YouTube", "yt", "WhatsApp") to installed package names
 * using PackageManager launcher queries (<queries> in AndroidManifest.xml).
 */
class AppResolver(private val context: Context) {

    fun resolve(query: String): AppMatch? {
        val raw = query.trim()
        if (raw.isEmpty()) return null

        val expanded = APP_ALIASES[raw.lowercase()] ?: raw
        val installedApps = getInstalledLaunchableApps()
        if (installedApps.isEmpty()) return null

        val candidates = listOf(expanded, raw).distinctBy { it.lowercase() }

        for (candidate in candidates) {
            val lower = candidate.lowercase()
            // 1. Exact label match
            installedApps.firstOrNull { it.label.equals(candidate, ignoreCase = true) }
                ?.let { return it }

            // 2. Starts-with label match
            installedApps.firstOrNull { it.label.lowercase().startsWith(lower) }
                ?.let { return it }

            // 3. Contains label match
            installedApps.firstOrNull { it.label.lowercase().contains(lower) }
                ?.let { return it }

            // 4. Package name match (e.g. "whatsapp")
            installedApps.firstOrNull { it.packageName.lowercase().contains(lower) }
                ?.let { return it }
        }

        return null
    }

    /**
     * Returns up to [maxCount] launchable app labels, prioritizing commonly used apps first.
     */
    fun getInstalledAppNames(maxCount: Int = 80): List<String> {
        val allLabels = getInstalledLaunchableApps().map { it.label }.distinct()
        val prioritySet = PRIORITY_APP_NAMES.map { it.lowercase() }
        val prioritized = allLabels.filter { lbl ->
            prioritySet.any { p -> lbl.equals(p, ignoreCase = true) }
        }.sorted()
        val others = allLabels.filterNot { it in prioritized }.sorted()
        return (prioritized + others).take(maxCount)
    }

    /**
     * Scans a natural-language task (e.g. "search Telugu songs on YouTube") for any installed app name.
     */
    fun findMentionedAppInTask(task: String): AppMatch? {
        val lowerTask = task.trim().lowercase()
        if (lowerTask.isEmpty()) return null

        val installed = getInstalledLaunchableApps()
        if (installed.isEmpty()) return null

        // Check longer app labels first to avoid partial collisions
        val sortedByLength = installed.sortedByDescending { it.label.length }
        for (app in sortedByLength) {
            val escaped = Regex.escape(app.label.lowercase())
            if (Regex("""\b$escaped\b""").containsMatchIn(lowerTask)) {
                return app
            }
        }

        // Check known short aliases (e.g. "yt", "wa")
        for ((alias, targetName) in APP_ALIASES) {
            val escaped = Regex.escape(alias)
            if (Regex("""\b$escaped\b""").containsMatchIn(lowerTask)) {
                resolve(targetName)?.let { return it }
            }
        }

        return null
    }

    fun getInstalledLaunchableApps(): List<AppMatch> {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                launchIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launchIntent, 0)
        }

        return resolveInfos.mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm).toString().trim()
            if (label.isEmpty()) return@mapNotNull null
            AppMatch(label = label, packageName = packageName)
        }.distinctBy { it.packageName }
    }

    companion object {
        private val PRIORITY_APP_NAMES = listOf(
            "YouTube", "WhatsApp", "WhatsApp Business", "Spotify", "Chrome",
            "Settings", "Messages", "Phone", "Camera", "Gmail", "Maps",
            "Instagram", "Clock", "Calculator", "Calendar", "Files", "Gallery", "Photos"
        )

        private val APP_ALIASES: Map<String, String> = mapOf(
            "yt" to "YouTube",
            "youtube" to "YouTube",
            "wa" to "WhatsApp",
            "wp" to "WhatsApp",
            "whatsapp" to "WhatsApp",
            "ig" to "Instagram",
            "insta" to "Instagram",
            "gmaps" to "Maps",
            "maps" to "Maps",
            "calc" to "Calculator",
            "cam" to "Camera",
            "settings" to "Settings",
            "clock" to "Clock",
            "chrome" to "Chrome",
            "gmail" to "Gmail",
            "spotify" to "Spotify",
            "phone" to "Phone",
            "dialer" to "Phone",
            "messages" to "Messages"
        )
    }
}
