package com.pavan.kriya.agent

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.pavan.kriya.actions.ActionResult
import com.pavan.kriya.actions.IntentActions
import com.pavan.kriya.data.AppResolver
import com.pavan.kriya.service.KriyaAccessibilityService

sealed class AgentExecResult {
    data class Ok(val description: String) : AgentExecResult()
    data class Failed(val reason: String) : AgentExecResult()
    data object OnlyAdsFound : AgentExecResult()
}

/**
 * Executes general UI automation actions on behalf of [AgentLoop] using [KriyaAccessibilityService].
 */
class ActionExecutor(
    private val context: Context,
    private val serviceProvider: () -> KriyaAccessibilityService? = { KriyaAccessibilityService.instance }
) {

    private val appResolver = AppResolver(context)

    fun findMentionedApp(task: String): com.pavan.kriya.data.AppMatch? {
        return appResolver.findMentionedAppInTask(task)
    }

    fun tap(index: Int, snapshot: ScreenSnapshot): AgentExecResult {
        val target = snapshot.nodes.firstOrNull { it.index == index }
            ?: return AgentExecResult.Failed("Node index $index not found")

        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")

        // Smart tap: if target is an EditText, just focus it
        if (target.editable || target.classShortName.equals("EditText", ignoreCase = true)) {
            target.nodeInfo.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (target.clickable) {
                target.nodeInfo.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            Log.d(TAG, "Agent smart-tap focused EditText [$index] ${target.primaryLabel()}")
            return AgentExecResult.Ok("Focused [${target.index}] ${target.primaryLabel()}")
        }

        // 1. Click node or nearest clickable parent
        if (clickNearestClickableParent(target.nodeInfo)) {
            Log.d(TAG, "Agent tap([$index]) via ACTION_CLICK")
            return AgentExecResult.Ok("Tapped [$index] ${target.primaryLabel()}")
        }

        // 2. Fallback: gesture tap at bounds center
        val cx = target.bounds.centerX().toFloat()
        val cy = target.bounds.centerY().toFloat()
        val dispatched = service.tapAt(cx, cy)
        Log.d(TAG, "Agent tap([$index]) fallback gesture at ($cx, $cy) -> $dispatched")
        return if (dispatched) {
            AgentExecResult.Ok("Gesture-tapped [$index] at ($cx, $cy)")
        } else {
            AgentExecResult.Failed("Failed to tap [$index]")
        }
    }

    fun tapTarget(targetLabel: String, snapshot: ScreenSnapshot): AgentExecResult {
        val parsedNodes = ScriptedBrain.parseScreenNodes(snapshot.summary)
        val match = ScriptedBrain.findBestTapMatch(parsedNodes, targetLabel)
            ?: return AgentExecResult.Failed("Target \"$targetLabel\" not found on screen")
        return tap(match.index, snapshot)
    }

    fun typeTarget(targetLabel: String, text: String, snapshot: ScreenSnapshot): AgentExecResult {
        val parsedNodes = ScriptedBrain.parseScreenNodes(snapshot.summary)
        val match = ScriptedBrain.findBestTapMatch(parsedNodes, targetLabel)
            ?: parsedNodes.firstOrNull { it.editable }
            ?: return AgentExecResult.Failed("Editable target \"$targetLabel\" not found")
        return type(match.index, text, snapshot)
    }

    fun tapFirstResult(snapshot: ScreenSnapshot): AgentExecResult {
        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")

        val scrollableNode = snapshot.nodes
            .filter { it.scrollable }
            .maxByOrNull { it.bounds.width().toLong() * it.bounds.height().toLong() }

        val containerBounds = scrollableNode?.bounds ?: run {
            val dm = service.resources.displayMetrics
            Rect(0, 180, dm.widthPixels, dm.heightPixels)
        }

        val candidates = collectListItemCandidates(
            root = scrollableNode?.nodeInfo ?: ScreenReader.findTargetAppRoot(service),
            containerBounds = containerBounds,
            snapshot = snapshot
        )

        if (candidates.isEmpty()) {
            return AgentExecResult.Failed("No visible clickable results found in list")
        }

        var skippedAds = 0
        for (item in candidates) {
            val label = item.label.ifBlank { item.classShort }
            val adMatch = AdFilter.findAdMarker(item.nodeInfo)
            if (adMatch != null) {
                skippedAds++
                Log.d(TAG, "Skipped ad: $label (matched: ${adMatch.matchedKeyword})")
                continue
            }

            Log.i(TAG, "Chosen result: $label")
            if (clickNearestClickableParent(item.nodeInfo)) {
                return AgentExecResult.Ok("Chosen result: $label")
            }
            val cx = item.bounds.centerX().toFloat()
            val cy = item.bounds.centerY().toFloat()
            if (service.tapAt(cx, cy)) {
                return AgentExecResult.Ok("Chosen result: $label")
            }
            return AgentExecResult.Failed("Could not tap result: $label")
        }

        return if (skippedAds > 0) {
            AgentExecResult.OnlyAdsFound
        } else {
            AgentExecResult.Failed("No clickable results found in list")
        }
    }

    private data class ResultCandidate(
        val nodeInfo: AccessibilityNodeInfo,
        val label: String,
        val classShort: String,
        val bounds: Rect
    )

    private fun collectListItemCandidates(
        root: AccessibilityNodeInfo?,
        containerBounds: Rect,
        snapshot: ScreenSnapshot
    ): List<ResultCandidate> {
        val rawNodes = mutableListOf<ResultCandidate>()
        if (root != null) {
            gatherClickableItems(root, containerBounds, rawNodes)
        }
        if (rawNodes.isEmpty()) {
            snapshot.nodes
                .filter {
                    it.clickable &&
                        !it.editable &&
                        !it.scrollable &&
                        isAtLeastHalfVisible(it.bounds, containerBounds) &&
                        !isMoreActionsButton(it.primaryLabel())
                }
                .forEach {
                    rawNodes.add(
                        ResultCandidate(
                            nodeInfo = it.nodeInfo,
                            label = it.primaryLabel(),
                            classShort = it.classShortName,
                            bounds = it.bounds
                        )
                    )
                }
        }

        return rawNodes
            .filter { !isMoreActionsButton(it.label) }
            .sortedBy { it.bounds.top }
    }

    private fun gatherClickableItems(
        node: AccessibilityNodeInfo,
        containerBounds: Rect,
        out: MutableList<ResultCandidate>
    ) {
        if (!node.isVisibleToUser) return

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (!child.isVisibleToUser) continue

            val bounds = Rect()
            child.getBoundsInScreen(bounds)
            val label = extractNodeSummaryLabel(child)
            val classShort = child.className?.toString()?.substringAfterLast('.').orEmpty().ifEmpty { "View" }

            if (child.isClickable && !child.isEditable && !child.isScrollable) {
                if (isAtLeastHalfVisible(bounds, containerBounds) && !isMoreActionsButton(label)) {
                    out.add(ResultCandidate(child, label, classShort, bounds))
                    continue
                }
            }
            gatherClickableItems(child, containerBounds, out)
        }
    }

    private fun extractNodeSummaryLabel(node: AccessibilityNodeInfo): String {
        val parts = mutableListOf<String>()
        fun walk(n: AccessibilityNodeInfo) {
            if (!n.isVisibleToUser) return
            n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
            n.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }
            if (parts.size >= 4) return
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { walk(it) }
            }
        }
        walk(node)
        return parts.distinct().joinToString(" ").take(60)
    }

    private fun isAtLeastHalfVisible(bounds: Rect, container: Rect): Boolean {
        if (bounds.width() <= 0 || bounds.height() <= 0) return false
        val visibleTop = maxOf(bounds.top, container.top)
        val visibleBottom = minOf(bounds.bottom, container.bottom)
        val visibleHeight = (visibleBottom - visibleTop).coerceAtLeast(0)
        return visibleHeight * 2 >= bounds.height()
    }

    private fun isMoreActionsButton(label: String): Boolean {
        val l = label.trim().lowercase()
        return l == "more actions" ||
            l == "more options" ||
            l == "action menu" ||
            l == "more"
    }

    fun longPress(index: Int, snapshot: ScreenSnapshot): AgentExecResult {
        val target = snapshot.nodes.firstOrNull { it.index == index }
            ?: return AgentExecResult.Failed("Node index $index not found")

        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")

        var current: AccessibilityNodeInfo? = target.nodeInfo
        while (current != null) {
            if (current.isLongClickable && current.isEnabled) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                    Log.d(TAG, "Agent longPress([$index]) via ACTION_LONG_CLICK")
                    return AgentExecResult.Ok("Long-pressed [$index]")
                }
                break
            }
            current = current.parent
        }

        val cx = target.bounds.centerX().toFloat()
        val cy = target.bounds.centerY().toFloat()
        val dispatched = service.longPressAt(cx, cy)
        Log.d(TAG, "Agent longPress([$index]) fallback gesture at ($cx, $cy) -> $dispatched")
        return if (dispatched) {
            AgentExecResult.Ok("Gesture long-pressed [$index]")
        } else {
            AgentExecResult.Failed("Failed to long-press [$index]")
        }
    }

    fun hasFocusedEditableInput(preferredPackage: String? = null): Boolean {
        val service = serviceProvider() ?: return false
        val root = ScreenReader.findTargetAppRoot(service, preferredPackage)
        val focused = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        return focused != null && focused.isEditable
    }

    fun type(index: Int, text: String, snapshot: ScreenSnapshot): AgentExecResult {
        val service = serviceProvider()
        val targetRoot = ScreenReader.findTargetAppRoot(service, snapshot.packageName.ifEmpty { null })
        val focusedInput = targetRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: service?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = snapshot.nodes.firstOrNull { it.index == index }

        val editable = when {
            focusedInput != null && focusedInput.isEditable -> focusedInput
            target != null -> findNearestEditable(target.nodeInfo)
                ?: snapshot.nodes.firstOrNull { it.editable }?.nodeInfo
            else -> snapshot.nodes.firstOrNull { it.editable }?.nodeInfo
        } ?: return AgentExecResult.Failed("No editable field found for [$index]")

        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        Log.d(TAG, "Agent type([$index], \"$text\") -> $ok")
        return if (ok) {
            AgentExecResult.Ok("Typed \"$text\" into [$index]")
        } else {
            AgentExecResult.Failed("Failed to type into [$index]")
        }
    }

    fun typeIntoFirstEditable(text: String, snapshot: ScreenSnapshot): AgentExecResult {
        val service = serviceProvider()
        val targetRoot = ScreenReader.findTargetAppRoot(service, snapshot.packageName.ifEmpty { null })
        val focusedInput = targetRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: service?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val editable = when {
            focusedInput != null && focusedInput.isEditable -> focusedInput
            else -> snapshot.nodes.firstOrNull { it.editable }?.nodeInfo
        } ?: return AgentExecResult.Failed("No EditText appeared on screen")

        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        Log.d(TAG, "Agent smart-type into EditText \"$text\" -> $ok")
        return if (ok) {
            AgentExecResult.Ok("Typed \"$text\"")
        } else {
            AgentExecResult.Failed("Failed to type \"$text\" into EditText")
        }
    }

    fun enter(snapshot: ScreenSnapshot): AgentExecResult {
        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")

        val targetRoot = ScreenReader.findTargetAppRoot(service)
        val focusedInput = targetRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: snapshot.nodes.firstOrNull { it.editable }?.nodeInfo

        if (focusedInput != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeOk = focusedInput.performAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            )
            Log.d(TAG, "Agent enter() via ACTION_IME_ENTER -> $imeOk")
            if (imeOk) {
                return AgentExecResult.Ok("Submitted via IME Enter")
            }
        }

        // Fallback: tap a "Search", "Go", or "Enter" key on screen
        val searchKey = snapshot.nodes.firstOrNull { node ->
            val lbl = node.primaryLabel().trim()
            node.clickable && (
                lbl.equals("Search", ignoreCase = true) ||
                    lbl.equals("Go", ignoreCase = true) ||
                    lbl.equals("Enter", ignoreCase = true)
                )
        }
        if (searchKey != null) {
            Log.d(TAG, "Agent enter() fallback tapping [${searchKey.index}] ${searchKey.primaryLabel()}")
            return tap(searchKey.index, snapshot)
        }

        return AgentExecResult.Failed("Could not trigger IME Enter or find a Search key")
    }

    fun scroll(
        index: Int?,
        direction: ScrollDirection,
        snapshot: ScreenSnapshot
    ): AgentExecResult {
        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")

        val forward = direction == ScrollDirection.DOWN
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }

        if (index != null) {
            val target = snapshot.nodes.firstOrNull { it.index == index }
            var current: AccessibilityNodeInfo? = target?.nodeInfo
            while (current != null) {
                if (current.isScrollable && current.performAction(action)) {
                    Log.d(TAG, "Agent scroll([$index], $direction) via node action")
                    return AgentExecResult.Ok("Scrolled $direction on [$index]")
                }
                current = current.parent
            }
        } else if (service.scroll(forward)) {
            Log.d(TAG, "Agent scroll(screen, $direction) via scrollable node")
            return AgentExecResult.Ok("Scrolled $direction")
        }

        val swiped = service.swipeScroll(forward)
        Log.d(TAG, "Agent scroll($direction) fallback swipe -> $swiped")
        return if (swiped) {
            AgentExecResult.Ok("Swiped $direction")
        } else {
            AgentExecResult.Failed("Could not scroll $direction")
        }
    }

    fun back(): AgentExecResult {
        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")
        return if (service.pressBack()) {
            AgentExecResult.Ok("Pressed Back")
        } else {
            AgentExecResult.Failed("Back action failed")
        }
    }

    fun home(): AgentExecResult {
        val service = serviceProvider()
            ?: return AgentExecResult.Failed("Accessibility service not connected")
        return if (service.pressHome()) {
            AgentExecResult.Ok("Pressed Home")
        } else {
            AgentExecResult.Failed("Home action failed")
        }
    }

    fun openApp(name: String): AgentExecResult {
        val app = appResolver.resolve(name)
            ?: return AgentExecResult.Failed("App not found: \"$name\"")
        return when (val res = IntentActions.openApp(context, app.label, app.packageName)) {
            is ActionResult.Success -> AgentExecResult.Ok(res.message)
            is ActionResult.Failure -> AgentExecResult.Failed(res.reason)
        }
    }

    fun wait(ms: Long): AgentExecResult {
        return AgentExecResult.Ok("Waited ${ms}ms")
    }

    private fun clickNearestClickableParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.isEnabled) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            current = current.parent
        }
        return false
    }

    private fun findNearestEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (child.isEditable) return child
        }
        var parent = node.parent
        while (parent != null) {
            if (parent.isEditable) return parent
            parent = parent.parent
        }
        return null
    }

    companion object {
        private const val TAG = "Kriya"
    }
}
