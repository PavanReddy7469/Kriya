package com.pavan.kriya.agent

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Detects ad/sponsored items in lists by inspecting a node and all of its descendants.
 */
object AdFilter {

    val AD_MARKERS: List<String> = listOf(
        "Sponsored",
        "Ad",
        "Ad ·",
        "Ads",
        "Promoted",
        "Learn more",
        "Install",
        "Shop now",
        "Visit site",
        "Visit advertiser",
        "Download",
        "Sign up",
        "Get offer"
    )

    data class AdMatch(val matchedKeyword: String)

    fun findAdMarker(node: AccessibilityNodeInfo): AdMatch? {
        val texts = mutableListOf<String>()
        collectAllTexts(node, texts)
        for (text in texts) {
            matchText(text)?.let { return it }
        }
        return null
    }

    internal fun matchText(rawText: String): AdMatch? {
        val text = rawText.trim()
        if (text.isEmpty()) return null

        for (marker in AD_MARKERS) {
            if (matchesMarker(text, marker)) {
                return AdMatch(marker)
            }
        }
        return null
    }

    private fun matchesMarker(text: String, marker: String): Boolean {
        if (text.equals(marker, ignoreCase = true)) return true

        // "Ad" / "Ads" must only match as a standalone word (never inside "Adele" or "Advanced")
        if (marker.equals("Ad", ignoreCase = true) || marker.equals("Ads", ignoreCase = true)) {
            return Regex("""\bads?\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        }

        if (marker.equals("Ad ·", ignoreCase = true)) {
            return text.contains("Ad ·", ignoreCase = true) ||
                Regex("""\bad\s*·""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        }

        val escaped = Regex.escape(marker)
        return Regex("""\b$escaped\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    private fun collectAllTexts(node: AccessibilityNodeInfo, out: MutableList<String>) {
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectAllTexts(child, out)
        }
    }
}
