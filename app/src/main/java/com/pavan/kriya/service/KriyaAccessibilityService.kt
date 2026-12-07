package com.pavan.kriya.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.pavan.kriya.R
import com.pavan.kriya.data.CrashLogger
import com.pavan.kriya.data.SettingsStore
import com.pavan.kriya.safety.SafetyGuardrails

data class UiNodeInfo(
    val className: String,
    val text: String,
    val contentDescription: String,
    val viewId: String,
    val bounds: Rect,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val children: List<UiNodeInfo>
)

/**
 * AccessibilityService enabling Kriya to inspect the active screen's UI tree,
 * perform tap/type/scroll/back actions, and auto-tap WhatsApp's Send button
 * after a prefilled chat is opened.
 */
class KriyaAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var pendingSend: Boolean = false
        private set

    @Volatile
    var isRecordingTeach: Boolean = false
        private set

    private val recordedTeachSteps = mutableListOf<String>()
    private var lastTeachAppPkg: String? = null

    @Volatile
    private var volUpDown = false

    @Volatile
    private var volDownDown = false

    @Volatile
    private var lastAutoPausePromptPkg: String? = null

    var onVolumeKillSwitch: (() -> Unit)? = null

    private val sendTimeoutRunnable = Runnable {
        if (pendingSend) {
            pendingSend = false
            Log.w(TAG, "Timed out after ${SEND_TIMEOUT_MS}ms waiting for WhatsApp Send button")
            Toast.makeText(
                applicationContext,
                "Kriya: Couldn't find WhatsApp Send button within 8s. Please tap Send manually.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "KriyaAccessibilityService connected")
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        pendingSend = false
        mainHandler.removeCallbacksAndMessages(null)
        Log.i(TAG, "KriyaAccessibilityService destroyed")
        super.onDestroy()
    }

    override fun onInterrupt() {
        pendingSend = false
        mainHandler.removeCallbacks(sendTimeoutRunnable)
        Log.w(TAG, "KriyaAccessibilityService interrupted")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        try {
            val pkg = event.packageName?.toString() ?: return

            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                com.pavan.kriya.data.AutomationRunner.onWindowPackageChanged(this, pkg)
            }

            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                SettingsStore.isAutoPauseOnBlockedApp(this) &&
                pkg != "com.pavan.kriya" &&
                pkg != "com.android.systemui"
            ) {
                if (SafetyGuardrails.isBlockedApp(this, pkg) && lastAutoPausePromptPkg != pkg) {
                    lastAutoPausePromptPkg = pkg
                    val appLabel = runCatching {
                        val ai = packageManager.getApplicationInfo(pkg, 0)
                        packageManager.getApplicationLabel(ai).toString()
                    }.getOrDefault(pkg.substringAfterLast('.'))
                    showAutoPauseNotification(appLabel)
                } else if (!SafetyGuardrails.isBlockedApp(this, pkg)) {
                    lastAutoPausePromptPkg = null
                }
            }

            // Battery optimization: no-op immediately when no task/teach/send is active
            if (!isRecordingTeach && !pendingSend) return

            if (isRecordingTeach && pkg != "com.pavan.kriya" && pkg != "com.android.systemui") {
                recordTeachEvent(event, pkg)
            }

            if (!pendingSend) return
            if (pkg != WHATSAPP_PACKAGE && pkg != WHATSAPP_BUSINESS_PACKAGE) return

            val eventType = event.eventType
            if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            ) {
                return
            }

            Log.d(TAG, "WhatsApp event received: type=$eventType pkg=$pkg")

            if (tryTapWhatsAppSendButton(event)) {
                clearPendingSend()
                Log.i(TAG, "WhatsApp Send button clicked; pendingSend cleared")
            }
        } catch (t: Throwable) {
            CrashLogger.recordCrash(applicationContext, "AccessibilityEvent", t)
        }
    }

    /**
     * Arms [pendingSend] for 8 seconds to tap WhatsApp's Send button after the chat opens.
     */
    private fun showAutoPauseNotification(appLabel: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "kriya_auto_pause"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Kriya Auto-Pause", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val pauseIntent = PendingIntent.getService(
            this,
            51,
            Intent(this, BubbleService::class.java).apply {
                action = BubbleService.ACTION_PAUSE_KRIYA
                putExtra(BubbleService.EXTRA_PAUSED_APP_NAME, appLabel)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_kriya_bubble)
            .setContentTitle("Pause Kriya for $appLabel?")
            .setContentText("Tap Pause while using this sensitive app")
            .addAction(0, "Pause", pauseIntent)
            .setAutoCancel(true)
            .build()
        nm.notify(3001, notif)
    }

    fun requestWhatsAppSend(timeoutMs: Long = SEND_TIMEOUT_MS) {
        mainHandler.removeCallbacks(sendTimeoutRunnable)
        pendingSend = true
        mainHandler.postDelayed(sendTimeoutRunnable, timeoutMs)
        Log.d(TAG, "pendingSend set to true (timeout=${timeoutMs}ms)")
    }

    fun clearPendingSend() {
        pendingSend = false
        mainHandler.removeCallbacks(sendTimeoutRunnable)
    }

    fun startTeachRecording() {
        recordedTeachSteps.clear()
        lastTeachAppPkg = null
        isRecordingTeach = true
        Log.i(TAG, "Teach Mode recording started")
    }

    fun stopTeachRecording(): String {
        isRecordingTeach = false
        val steps = recordedTeachSteps.toMutableList()
        if (steps.isNotEmpty() && steps.last() != "done") {
            steps.add("done")
        }
        val script = steps.joinToString("; ")
        Log.i(TAG, "Teach Mode recording stopped: \"$script\"")
        return script
    }

    private fun recordTeachEvent(event: AccessibilityEvent, pkg: String) {
        if (lastTeachAppPkg != pkg) {
            lastTeachAppPkg = pkg
            val label = runCatching {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(ai).toString()
            }.getOrNull()
            if (!label.isNullOrBlank()) {
                val openStep = "open $label"
                if (recordedTeachSteps.lastOrNull() != openStep) {
                    recordedTeachSteps.add(openStep)
                }
            }
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val src = event.source
                val label = (src?.text?.toString()
                    ?: src?.contentDescription?.toString()
                    ?: event.text?.firstOrNull()?.toString()).orEmpty().trim()
                if (label.isNotEmpty() && label.length <= 40) {
                    val step = "tap $label"
                    if (recordedTeachSteps.lastOrNull() != step) {
                        recordedTeachSteps.add(step)
                        Log.d(TAG, "Teach recorded: $step")
                    }
                }
            }

            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                val typed = event.text?.firstOrNull()?.toString()?.trim().orEmpty()
                if (typed.isNotEmpty()) {
                    val step = "type $typed"
                    if (recordedTeachSteps.lastOrNull()?.startsWith("type ") == true) {
                        recordedTeachSteps[recordedTeachSteps.lastIndex] = step
                    } else {
                        recordedTeachSteps.add(step)
                    }
                    Log.d(TAG, "Teach recorded: $step")
                }
            }
        }
    }

    fun dumpUiTree(): UiNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return buildNodeInfo(root)
    }

    fun tapNodeByViewId(viewId: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByViewId(viewId) ?: return false
        for (node in matches) {
            if (performClickOrParentClick(node)) return true
        }
        return false
    }

    fun tapNodeByTextOrDesc(query: String, exact: Boolean = false): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNode(root) { node ->
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (exact) {
                text.equals(query, ignoreCase = true) || desc.equals(query, ignoreCase = true)
            } else {
                text.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true)
            }
        } ?: return false
        return performClickOrParentClick(target)
    }

    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun longPressAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 650L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipeScroll(forward: Boolean): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val startY = if (forward) dm.heightPixels * 0.72f else dm.heightPixels * 0.28f
        val endY = if (forward) dm.heightPixels * 0.28f else dm.heightPixels * 0.72f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 300L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        event ?: return super.onKeyEvent(event)
        val pressed = event.action == KeyEvent.ACTION_DOWN
        val released = event.action == KeyEvent.ACTION_UP
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (pressed) volUpDown = true else if (released) volUpDown = false
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (pressed) volDownDown = true else if (released) volDownDown = false
            }
        }
        if (pressed && volUpDown && volDownDown) {
            Log.w(TAG, "Volume Up + Volume Down kill switch triggered!")
            onVolumeKillSwitch?.invoke()
            return true
        }
        return super.onKeyEvent(event)
    }

    fun typeText(node: AccessibilityNodeInfo, text: String): Boolean {
        if (node.isPassword) {
            Log.w(TAG, "Refused to type into a password field")
            return false
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findNode(root) { it.isScrollable } ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return scrollable.performAction(action)
    }

    fun pressBack(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun pressHome(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun tryTapWhatsAppSendButton(event: AccessibilityEvent?): Boolean {
        val roots = collectWhatsAppRoots(event)
        if (roots.isEmpty()) {
            Log.d(TAG, "No WhatsApp root window available yet")
            return false
        }

        val sendIds = listOf("com.whatsapp:id/send", "com.whatsapp.w4b:id/send")
        for (root in roots) {
            // 1. Search by WhatsApp Send button view ID
            for (id in sendIds) {
                val nodes = root.findAccessibilityNodeInfosByViewId(id)
                if (!nodes.isNullOrEmpty()) {
                    for (node in nodes) {
                        if (node.isVisibleToUser && node.isEnabled) {
                            Log.d(TAG, "Found WhatsApp Send button by viewId: $id")
                            if (performClickOrParentClick(node)) return true
                        }
                    }
                }
            }

            // 2. Fallback: search by contentDescription "Send"
            val sendNode = findNode(root) { node ->
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                node.isVisibleToUser && node.isEnabled && desc.equals("Send", ignoreCase = true)
            }
            if (sendNode != null) {
                Log.d(TAG, "Found WhatsApp Send button by contentDescription=\"Send\"")
                if (performClickOrParentClick(sendNode)) return true
            }
        }

        return false
    }

    private fun collectWhatsAppRoots(event: AccessibilityEvent?): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()

        rootInActiveWindow?.let { active ->
            val activePkg = active.packageName?.toString()
            if (activePkg == WHATSAPP_PACKAGE || activePkg == WHATSAPP_BUSINESS_PACKAGE) {
                roots.add(active)
            }
        }

        windows?.forEach { window ->
            if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                val winRoot = window.root ?: return@forEach
                val winPkg = winRoot.packageName?.toString()
                if ((winPkg == WHATSAPP_PACKAGE || winPkg == WHATSAPP_BUSINESS_PACKAGE) &&
                    roots.none { it == winRoot }
                ) {
                    roots.add(winRoot)
                }
            }
        }

        event?.source?.let { src ->
            var top = src
            while (top.parent != null) {
                top = top.parent
            }
            val srcPkg = top.packageName?.toString()
            if ((srcPkg == WHATSAPP_PACKAGE || srcPkg == WHATSAPP_BUSINESS_PACKAGE) &&
                roots.none { it == top }
            ) {
                roots.add(top)
            }
        }

        return roots
    }

    enum class SwitchToggleOutcome {
        TAPPED,
        ALREADY_SET,
        NOT_FOUND
    }

    /**
     * Finds a checkable toggle/switch matching any keyword (in itself or its row container)
     * and taps it if its current checked state differs from [desiredState].
     */
    fun toggleSwitchByKeywords(keywords: List<String>, desiredState: Boolean): SwitchToggleOutcome {
        val node = findSwitchNodeByKeywords(keywords) ?: return SwitchToggleOutcome.NOT_FOUND
        if (node.isCheckable && node.isChecked == desiredState) {
            return SwitchToggleOutcome.ALREADY_SET
        }
        return if (performClickOrParentClick(node)) {
            SwitchToggleOutcome.TAPPED
        } else {
            SwitchToggleOutcome.NOT_FOUND
        }
    }

    fun readSwitchStateByKeywords(keywords: List<String>): Boolean? {
        val node = findSwitchNodeByKeywords(keywords) ?: return null
        return if (node.isCheckable) node.isChecked else null
    }

    private fun findSwitchNodeByKeywords(keywords: List<String>): AccessibilityNodeInfo? {
        val lowerKeywords = keywords.map { it.lowercase() }
        val roots = mutableListOf<AccessibilityNodeInfo>()
        windows?.forEach { w -> w.root?.let { roots.add(it) } }
        rootInActiveWindow?.let { if (roots.none { r -> r == it }) roots.add(it) }

        for (root in roots) {
            // 1. Checkable node whose own text/desc matches
            val direct = findNode(root) { n ->
                n.isCheckable && nodeTextMatches(n, lowerKeywords)
            }
            if (direct != null) return direct

            // 2. Label node matching keyword, then search its parent row for a checkable child
            val labelNode = findNode(root) { n -> nodeTextMatches(n, lowerKeywords) }
            if (labelNode != null) {
                var parent = labelNode.parent
                var depth = 0
                while (parent != null && depth < 3) {
                    val switchInRow = findNode(parent) { c -> c.isCheckable }
                    if (switchInRow != null) return switchInRow
                    parent = parent.parent
                    depth++
                }
            }
        }
        return null
    }

    private fun nodeTextMatches(node: AccessibilityNodeInfo, lowerKeywords: List<String>): Boolean {
        val t = node.text?.toString()?.lowercase().orEmpty()
        val d = node.contentDescription?.toString()?.lowercase().orEmpty()
        return lowerKeywords.any { kw -> t.contains(kw) || d.contains(kw) }
    }

    private fun performClickOrParentClick(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.isEnabled) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        return false
    }

    private fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(root)) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            findNode(child, predicate)?.let { return it }
        }
        return null
    }

    private fun buildNodeInfo(node: AccessibilityNodeInfo): UiNodeInfo {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val children = mutableListOf<UiNodeInfo>()
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { children.add(buildNodeInfo(it)) }
        }
        return UiNodeInfo(
            className = node.className?.toString().orEmpty(),
            text = node.text?.toString().orEmpty(),
            contentDescription = node.contentDescription?.toString().orEmpty(),
            viewId = node.viewIdResourceName.orEmpty(),
            bounds = rect,
            isClickable = node.isClickable,
            isEditable = node.isEditable,
            children = children
        )
    }

    companion object {
        private const val TAG = "Kriya"
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
        private const val SEND_TIMEOUT_MS = 8_000L

        @Volatile
        var instance: KriyaAccessibilityService? = null
            private set
    }
}
