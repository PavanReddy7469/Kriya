package com.pavan.kriya.agent

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.pavan.kriya.service.KriyaAccessibilityService

data class ScreenNode(
    val index: Int,
    val classShortName: String,
    val text: String,
    val contentDescription: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val bounds: Rect,
    val nodeInfo: AccessibilityNodeInfo,
    val isPassword: Boolean = false
) {
    fun primaryLabel(): String = text.ifBlank { contentDescription }
}

data class ScreenSnapshot(
    val packageName: String,
    val summary: String,
    val nodes: List<ScreenNode>,
    val hasPasswordField: Boolean = false
)

/**
 * Reads `rootInActiveWindow` and builds a compact numbered list of visible, meaningful nodes
 * (under ~3000 characters), skipping empty layout containers.
 */
object ScreenReader {

    private const val TAG = "Kriya"
    private const val MAX_CHARS = 3000
    private const val MAX_LABEL_CHARS = 40
    private const val MIN_CLICKABLE_SIZE_PX = 24
    private const val KRIYA_PACKAGE = "com.pavan.kriya"
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    fun capture(
        service: KriyaAccessibilityService?,
        maxChars: Int = MAX_CHARS,
        preferredPackage: String? = null
    ): ScreenSnapshot {
        val root = findTargetAppRoot(service, preferredPackage)
        if (root == null) {
            return ScreenSnapshot(
                packageName = "",
                summary = "(no active application window)",
                nodes = emptyList()
            )
        }

        val dm = service?.resources?.displayMetrics
        val screenWidth = dm?.widthPixels ?: Int.MAX_VALUE
        val screenHeight = dm?.heightPixels ?: Int.MAX_VALUE

        val pkg = root.packageName?.toString().orEmpty()
        if (service != null && com.pavan.kriya.safety.SafetyGuardrails.isBlockedApp(service, pkg)) {
            return ScreenSnapshot(
                packageName = pkg,
                summary = "(blocked app)",
                nodes = emptyList()
            )
        }
        Log.d(TAG, "ScreenReader chosen package: $pkg (preferred=$preferredPackage)")
        val rawCounter = intArrayOf(0)
        val collected = mutableListOf<ScreenNode>()
        collectOptimizedNodes(
            node = root,
            clickableAncestorLabels = emptySet(),
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            rawCounter = rawCounter,
            out = collected
        )

        val optimized = deduplicateNodes(collected).mapIndexed { idx, node ->
            node.copy(index = idx + 1)
        }

        Log.d(
            TAG,
            "ScreenReader optimized nodes: before=${rawCounter[0]}, after=${optimized.size} (pkg=$pkg)"
        )

        val sb = StringBuilder()
        sb.appendLine("Package: $pkg")
        val includedNodes = mutableListOf<ScreenNode>()

        for (node in optimized) {
            val line = formatNodeLine(node)
            if (sb.length + line.length + 24 > maxChars) {
                sb.append("... (truncated)")
                break
            }
            sb.appendLine(line)
            includedNodes.add(node)
        }

        return ScreenSnapshot(
            packageName = pkg,
            summary = sb.toString().trimEnd(),
            nodes = includedNodes,
            hasPasswordField = includedNodes.any { it.isPassword }
        )
    }

    fun dumpToLogcat(service: KriyaAccessibilityService?): ScreenSnapshot {
        val snapshot = capture(service)
        val pkgName = snapshot.packageName.ifEmpty { "unknown" }
        Log.d(TAG, "=== ScreenReader Dump | package=$pkgName | nodes=${snapshot.nodes.size} ===")
        snapshot.summary.lines().forEach { line ->
            Log.d(TAG, line)
        }
        Log.d(TAG, "=== End ScreenReader Dump ===")
        return snapshot
    }

    internal fun findTargetAppRoot(
        service: KriyaAccessibilityService?,
        preferredPackage: String? = null
    ): AccessibilityNodeInfo? {
        if (service == null) return null

        val appRoots = service.windows
            ?.asSequence()
            ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.sortedByDescending { it.layer }
            ?.mapNotNull { window ->
                val winRoot = window.root ?: return@mapNotNull null
                val pkg = winRoot.packageName?.toString().orEmpty()
                if (isIgnoredPackage(pkg)) null else winRoot
            }
            ?.toList()
            .orEmpty()

        // 1. Prefer the task's target app package if present
        if (!preferredPackage.isNullOrBlank()) {
            appRoots.firstOrNull {
                it.packageName?.toString().equals(preferredPackage, ignoreCase = true)
            }?.let { return it }
        }

        // 2. Fallback: window containing the currently focused input node
        service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            var top = focused
            while (top.parent != null) {
                top = top.parent
            }
            val pkg = top.packageName?.toString().orEmpty()
            if (!isIgnoredPackage(pkg)) {
                return top
            }
        }

        // 3. Topmost non-ignored TYPE_APPLICATION window
        if (appRoots.isNotEmpty()) {
            return appRoots.first()
        }

        // 4. Last resort: rootInActiveWindow if not ignored
        val activeRoot = service.rootInActiveWindow ?: return null
        val activePkg = activeRoot.packageName?.toString().orEmpty()
        return if (isIgnoredPackage(activePkg)) null else activeRoot
    }

    private fun isIgnoredPackage(pkg: String): Boolean {
        return pkg.isEmpty() || pkg == KRIYA_PACKAGE || pkg == SYSTEM_UI_PACKAGE
    }

    private fun collectOptimizedNodes(
        node: AccessibilityNodeInfo,
        clickableAncestorLabels: Set<String>,
        screenWidth: Int,
        screenHeight: Int,
        rawCounter: IntArray,
        out: MutableList<ScreenNode>
    ) {
        if (!node.isVisibleToUser) return
        rawCounter[0]++

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val offScreenOrZero = isOffScreenOrZeroSize(bounds, screenWidth, screenHeight)

        val ownText = node.text?.toString()?.trim().orEmpty()
        val ownDesc = node.contentDescription?.toString()?.trim().orEmpty()
        val clickable = node.isClickable
        val editable = node.isEditable
        val scrollable = node.isScrollable

        val classShort = node.className?.toString()
            ?.substringAfterLast('.')
            .orEmpty()
            .ifEmpty { "View" }

        var effectiveText = ownText
        var effectiveDesc = ownDesc
        var nextAncestorLabels = clickableAncestorLabels

        if (clickable) {
            val childLabels = mutableListOf<String>()
            collectDescendantLabels(node, childLabels)
            val mergedParts = (listOfNotNull(
                ownText.takeIf { it.isNotEmpty() },
                ownDesc.takeIf { it.isNotEmpty() && it != ownText }
            ) + childLabels).distinct()

            if (effectiveText.isEmpty() && childLabels.isNotEmpty()) {
                effectiveText = childLabels.joinToString(" ")
            }
            nextAncestorLabels = clickableAncestorLabels + mergedParts.map { it.lowercase() }
        }

        val isMeaningful = effectiveText.isNotEmpty() ||
            effectiveDesc.isNotEmpty() ||
            clickable ||
            editable ||
            scrollable

        if (isMeaningful && !offScreenOrZero) {
            val alreadyInClickableAncestor = !clickable && !editable && !scrollable && (
                (effectiveText.isNotEmpty() && effectiveText.lowercase() in clickableAncestorLabels) ||
                    (effectiveDesc.isNotEmpty() && effectiveDesc.lowercase() in clickableAncestorLabels)
                )

            if (!alreadyInClickableAncestor) {
                val hasNoLabel = effectiveText.isEmpty() && effectiveDesc.isEmpty()
                val isTinyUnlabeled = clickable && !editable && !scrollable && hasNoLabel &&
                    (bounds.width() < MIN_CLICKABLE_SIZE_PX || bounds.height() < MIN_CLICKABLE_SIZE_PX)

                if (!isTinyUnlabeled) {
                    if (clickable && hasNoLabel) {
                        effectiveText = "unlabeled $classShort"
                    }
                    out.add(
                        ScreenNode(
                            index = out.size + 1,
                            classShortName = classShort,
                            text = effectiveText,
                            contentDescription = effectiveDesc,
                            clickable = clickable,
                            editable = editable,
                            scrollable = scrollable,
                            bounds = bounds,
                            nodeInfo = node,
                            isPassword = node.isPassword
                        )
                    )
                }
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectOptimizedNodes(
                node = child,
                clickableAncestorLabels = nextAncestorLabels,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                rawCounter = rawCounter,
                out = out
            )
        }
    }

    private fun collectDescendantLabels(
        parent: AccessibilityNodeInfo,
        out: MutableList<String>
    ) {
        for (i in 0 until parent.childCount) {
            val child = parent.getChild(i) ?: continue
            if (!child.isVisibleToUser || child.isClickable) continue
            val t = child.text?.toString()?.trim().orEmpty()
            val d = child.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) out.add(t)
            if (d.isNotEmpty() && d != t) out.add(d)
            collectDescendantLabels(child, out)
        }
    }

    internal fun isOffScreenOrZeroSize(
        bounds: Rect,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (bounds.width() <= 0 || bounds.height() <= 0) return true
        return bounds.right <= 0 ||
            bounds.bottom <= 0 ||
            bounds.left >= screenWidth ||
            bounds.top >= screenHeight
    }

    internal fun deduplicateNodes(nodes: List<ScreenNode>): List<ScreenNode> {
        val kept = mutableListOf<ScreenNode>()
        for (candidate in nodes) {
            val label = candidate.primaryLabel()
            if (label.isEmpty()) {
                kept.add(candidate)
                continue
            }
            val duplicateIdx = kept.indexOfFirst { existing ->
                existing.primaryLabel().equals(label, ignoreCase = true) &&
                    Rect.intersects(existing.bounds, candidate.bounds)
            }
            if (duplicateIdx < 0) {
                kept.add(candidate)
            } else if (candidate.clickable && !kept[duplicateIdx].clickable) {
                kept[duplicateIdx] = candidate
            }
        }
        return kept
    }

    internal fun truncateLabel(value: String, maxChars: Int = MAX_LABEL_CHARS): String {
        if (value.length <= maxChars) return value
        return value.take((maxChars - 3).coerceAtLeast(1)) + "..."
    }

    internal fun formatNodeLine(node: ScreenNode): String {
        val flags = buildList {
            if (node.clickable) add("click")
            if (node.editable) add("edit")
            if (node.scrollable) add("scroll")
        }.joinToString(",")

        val label = buildString {
            if (node.text.isNotEmpty()) {
                append("\"${truncateLabel(node.text)}\"")
            }
            if (node.contentDescription.isNotEmpty() && node.contentDescription != node.text) {
                if (isNotEmpty()) append(" ")
                append("desc=\"${truncateLabel(node.contentDescription)}\"")
            }
        }

        val flagPart = if (flags.isNotEmpty()) " [$flags]" else ""
        val labelPart = if (label.isNotEmpty()) " $label" else ""
        val b = node.bounds
        return "[${node.index}] ${node.classShortName}$labelPart$flagPart (${b.left},${b.top},${b.right},${b.bottom})"
    }
}
