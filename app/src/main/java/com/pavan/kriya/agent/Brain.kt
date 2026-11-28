package com.pavan.kriya.agent

import android.graphics.Rect

enum class ScrollDirection {
    UP,
    DOWN
}

sealed class AgentAction {
    data class Tap(val index: Int) : AgentAction()
    data class TapTarget(val target: String) : AgentAction()
    data object TapFirstResult : AgentAction()
    data class LongPress(val index: Int) : AgentAction()
    data class Type(val index: Int, val text: String) : AgentAction()
    data class TypeTarget(val target: String, val text: String) : AgentAction()
    data class Scroll(val index: Int? = null, val direction: ScrollDirection) : AgentAction()
    data object Enter : AgentAction()
    data object Back : AgentAction()
    data object Home : AgentAction()
    data class OpenApp(val name: String) : AgentAction()
    data class Wait(val ms: Long) : AgentAction()
    data class Done(val message: String) : AgentAction()
    data class AskUser(val question: String) : AgentAction()
    data class Error(val reason: String) : AgentAction()
}

/**
 * Decision-making interface for the Phase 2 screen-control agent.
 */
interface Brain {
    fun nextAction(task: String, screen: String, history: List<String>): AgentAction
}

internal data class ParsedScreenNode(
    val index: Int,
    val classShort: String,
    val text: String,
    val desc: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val bounds: Rect
) {
    fun primaryLabel(): String = text.ifBlank { desc }
}

/**
 * Deterministic brain that either replays a fixed list of [AgentAction]s
 * or parses a `;`-separated step script against the live [ScreenReader] output.
 *
 * Supported script steps:
 * - `open <app>`
 * - `tap <label>`
 * - `tap first result`
 * - `type <text>`
 * - `enter`
 * - `scroll up` / `scroll down`
 * - `back`, `home`, `wait <ms>`, `done`
 */
class ScriptedBrain private constructor(
    private val fixedActions: List<AgentAction>?,
    private val scriptSteps: List<String>?
) : Brain {

    constructor(actions: List<AgentAction>) : this(fixedActions = actions, scriptSteps = null)

    private var cursor = 0

    fun advancePastFailedStep() {
        val steps = scriptSteps ?: return
        if (cursor < steps.size) {
            cursor++
        }
    }

    override fun nextAction(task: String, screen: String, history: List<String>): AgentAction {
        if (fixedActions != null) {
            if (cursor >= fixedActions.size) {
                return AgentAction.Done("Scripted actions completed")
            }
            return fixedActions[cursor++]
        }

        val steps = scriptSteps ?: return AgentAction.Done("No steps")
        if (cursor >= steps.size) {
            return AgentAction.Done("Completed ${steps.size} step(s)")
        }

        val stepIndex = cursor + 1
        val rawStep = steps[cursor].trim()
        val action = resolveScriptStep(stepIndex, rawStep, screen)

        // Do not advance cursor on Error so AgentLoop can retry the same step after settling
        if (action !is AgentAction.Error) {
            cursor++
        }
        return action
    }

    private fun resolveScriptStep(
        stepNum: Int,
        rawStep: String,
        screen: String
    ): AgentAction {
        val lower = rawStep.lowercase()

        if (lower == "done") {
            return AgentAction.Done("Script completed at step $stepNum")
        }
        if (lower == "back") {
            return AgentAction.Back
        }
        if (lower == "home") {
            return AgentAction.Home
        }
        if (lower == "enter") {
            return AgentAction.Enter
        }
        if (lower == "scroll up") {
            return AgentAction.Scroll(index = null, direction = ScrollDirection.UP)
        }
        if (lower == "scroll down") {
            return AgentAction.Scroll(index = null, direction = ScrollDirection.DOWN)
        }
        if (lower.startsWith("wait ")) {
            val ms = rawStep.substring(5).trim().toLongOrNull()
                ?: return AgentAction.Error("Step $stepNum ($rawStep): invalid wait duration")
            return AgentAction.Wait(ms)
        }
        if (lower.startsWith("open ")) {
            val appName = rawStep.substring(5).trim()
            if (appName.isEmpty()) {
                return AgentAction.Error("Step $stepNum ($rawStep): missing app name")
            }
            return AgentAction.OpenApp(appName)
        }
        if (lower == "tap first result") {
            return AgentAction.TapFirstResult
        }
        if (lower.startsWith("tap first under ")) {
            val section = rawStep.substring(16).trim()
            val nodes = parseScreenNodes(screen)
            val target = findFirstUnderSection(nodes, section)
                ?: return AgentAction.TapFirstResult
            return AgentAction.Tap(target.index)
        }
        if (lower.startsWith("tap ")) {
            val labelQuery = rawStep.substring(4).trim()
            if (labelQuery.isEmpty()) {
                return AgentAction.Error("Step $stepNum ($rawStep): missing tap label")
            }
            val nodes = parseScreenNodes(screen)
            val target = findBestTapMatch(nodes, labelQuery)
                ?: return AgentAction.Error("Step $stepNum ($rawStep): \"$labelQuery\" not found on screen")
            return AgentAction.Tap(target.index)
        }
        if (lower.startsWith("type ")) {
            val textToType = rawStep.substring(5).trim()
            val nodes = parseScreenNodes(screen)
            val editableNode = nodes.firstOrNull { it.editable }
                ?: return AgentAction.Error("Step $stepNum ($rawStep): no editable field found on screen")
            return AgentAction.Type(editableNode.index, textToType)
        }

        return AgentAction.Error("Step $stepNum ($rawStep): unrecognized script command")
    }

    companion object {
        private val NODE_LINE_REGEX = Regex(
            """^\[(\d+)]\s+(\S+)(.*?)\s+\((-?\d+),(-?\d+),(-?\d+),(-?\d+)\)$"""
        )
        private val TEXT_REGEX = Regex(""""([^"]*)"""")
        private val DESC_REGEX = Regex("""desc="([^"]*)"""")
        private val FLAGS_REGEX = Regex("""\[([a-z,]+)]""")

        fun fromScript(script: String): ScriptedBrain {
            val steps = script.split(";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            return ScriptedBrain(fixedActions = null, scriptSteps = steps)
        }

        internal fun parseScreenNodes(screen: String): List<ParsedScreenNode> {
            val nodes = mutableListOf<ParsedScreenNode>()
            for (line in screen.lines()) {
                val match = NODE_LINE_REGEX.matchEntire(line.trim()) ?: continue
                val index = match.groupValues[1].toIntOrNull() ?: continue
                val classShort = match.groupValues[2]
                val middle = match.groupValues[3]
                val left = match.groupValues[4].toIntOrNull() ?: 0
                val top = match.groupValues[5].toIntOrNull() ?: 0
                val right = match.groupValues[6].toIntOrNull() ?: 0
                val bottom = match.groupValues[7].toIntOrNull() ?: 0

                val desc = DESC_REGEX.find(middle)?.groupValues?.get(1).orEmpty()
                val middleWithoutDesc = DESC_REGEX.replace(middle, "")
                val text = TEXT_REGEX.find(middleWithoutDesc)?.groupValues?.get(1).orEmpty()
                val flags = FLAGS_REGEX.find(middle)?.groupValues?.get(1)?.split(",").orEmpty()

                nodes.add(
                    ParsedScreenNode(
                        index = index,
                        classShort = classShort,
                        text = text,
                        desc = desc,
                        clickable = "click" in flags,
                        editable = "edit" in flags,
                        scrollable = "scroll" in flags,
                        bounds = Rect(left, top, right, bottom)
                    )
                )
            }
            return nodes
        }

        internal fun findBestTapMatch(
            nodes: List<ParsedScreenNode>,
            query: String
        ): ParsedScreenNode? {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return null

            val queryTokens = q.split(Regex("""\s+""")).filter { it.isNotEmpty() }

            fun scoreNode(node: ParsedScreenNode): Int {
                val candidates = listOf(node.text, node.desc)
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                if (candidates.isEmpty()) return 0

                var best = 0
                for (c in candidates) {
                    val s = when {
                        c == q -> 100
                        c.startsWith(q) -> 80
                        c.contains(q) -> 60
                        queryTokens.isNotEmpty() && queryTokens.all { c.contains(it) } -> 45
                        else -> {
                            val overlap = queryTokens.count { c.contains(it) }
                            if (overlap > 0 && overlap * 2 >= queryTokens.size) 20 + overlap else 0
                        }
                    }
                    if (s > best) best = s
                }
                if (best == 0) return 0
                return best + if (node.clickable) 15 else 0
            }

            val bestMatch = nodes
                .map { it to scoreNode(it) }
                .filter { it.second > 0 }
                .maxByOrNull { it.second }
                ?.first

            if (bestMatch != null) return bestMatch

            // Generic search fallback: toolbar icons with "search"/"find", or top-right clickable icon
            if (q == "search") {
                val searchEdit = nodes.firstOrNull {
                    it.editable && (it.text.contains("search", true) || it.desc.contains("search", true))
                }
                if (searchEdit != null) return searchEdit

                val toolbarSearchIcon = nodes.firstOrNull {
                    it.clickable &&
                        it.bounds.top < 350 &&
                        (it.desc.contains("search", true) || it.desc.contains("find", true))
                }
                if (toolbarSearchIcon != null) return toolbarSearchIcon

                val topRightIcon = nodes
                    .filter { it.clickable && !it.editable && it.bounds.top < 350 }
                    .maxByOrNull { it.bounds.right }
                if (topRightIcon != null) return topRightIcon
            }

            return null
        }

        internal fun findFirstScrollableResult(nodes: List<ParsedScreenNode>): ParsedScreenNode? {
            val scrollable = nodes
                .filter { it.scrollable }
                .maxByOrNull { it.bounds.width().toLong() * it.bounds.height().toLong() }

            if (scrollable != null) {
                val insideScrollable = nodes.firstOrNull { candidate ->
                    candidate.clickable &&
                        candidate.index > scrollable.index &&
                        candidate.bounds.top >= scrollable.bounds.top &&
                        candidate.bounds.bottom <= scrollable.bounds.bottom
                }
                if (insideScrollable != null) return insideScrollable
            }

            // Fallback: first clickable item below the top bar that isn't an EditText
            return nodes.firstOrNull { it.clickable && !it.editable && it.bounds.top > 180 }
                ?: nodes.firstOrNull { it.clickable && !it.editable }
        }

        internal fun findFirstUnderSection(
            nodes: List<ParsedScreenNode>,
            sectionQuery: String
        ): ParsedScreenNode? {
            val sectionNode = findBestTapMatch(nodes, sectionQuery) ?: return null
            return nodes.firstOrNull { candidate ->
                candidate.clickable &&
                    !candidate.editable &&
                    candidate.index > sectionNode.index &&
                    candidate.bounds.top >= sectionNode.bounds.top - 10 &&
                    !candidate.primaryLabel().equals("See all", ignoreCase = true)
            }
        }
    }
}
