package com.pavan.kriya.agent

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking

/**
 * On-device AI [Brain] powered by LiteRT-LM (Gemma-4-E2B-it).
 * Uses LiteRT-LM tool calling with constrained decoding and falls back to strict JSON parsing.
 */
class LlmBrain(
    private val context: Context
) : Brain {

    private var activeConversation: Conversation? = null
    private var jsonConversation: Conversation? = null
    private var pendingToolAction: AgentAction? = null

    fun resetConversation() {
        runCatching { activeConversation?.close() }
        runCatching { jsonConversation?.close() }
        activeConversation = null
        jsonConversation = null
        pendingToolAction = null
    }

    override fun nextAction(task: String, screen: String, history: List<String>): AgentAction {
        val engine = LlmManager.getEngine()
            ?: return AgentAction.Error("Load the AI model first")

        LlmManager.touchIdleTimer()
        val userPrompt = buildUserPrompt(task, screen, history)
        val estPromptTokens = estimateTokenCount(
            (if (activeConversation == null) SYSTEM_PROMPT + "\n" else "") + userPrompt
        )

        val firstAttempt = runInferenceOnce(engine, task, userPrompt, estPromptTokens)
        if (firstAttempt != null) {
            return firstAttempt
        }

        // If GPU inference threw, fall back to CPU automatically and retry the same step once
        if (LlmManager.currentBackendName() == "GPU") {
            Log.w(TAG, "GPU inference threw; falling back to CPU and retrying step")
            resetConversation()
            val switched = runBlocking { LlmManager.fallbackToCpu(context) }
            if (switched) {
                val cpuEngine = LlmManager.getEngine()
                if (cpuEngine != null) {
                    runInferenceOnce(cpuEngine, task, userPrompt, estPromptTokens)?.let { return it }
                }
            }
        }

        return AgentAction.Error("AI inference failed on ${LlmManager.currentBackendName()}")
    }

    private fun runInferenceOnce(
        engine: com.google.ai.edge.litertlm.Engine,
        task: String,
        userPrompt: String,
        estPromptTokens: Int
    ): AgentAction? {
        val backend = LlmManager.currentBackendName()
        val startMs = System.currentTimeMillis()
        pendingToolAction = null

        // 1. Primary path: LiteRT-LM tool calling with constrained decoding (reusing one Conversation per task)
        val toolAttempt = runCatching {
            val conv = activeConversation ?: engine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(SYSTEM_PROMPT),
                    samplerConfig = SamplerConfig(
                        temperature = TEMPERATURE,
                        topK = TOP_K,
                        topP = TOP_P
                    ),
                    tools = listOf(tool(KriyaToolBox { action -> pendingToolAction = action })),
                    automaticToolCalling = true
                )
            ).also { activeConversation = it }

            runBlocking {
                conv.sendMessageAsync(userPrompt).toList().joinToString("")
            }
        }

        val rawToolReply = toolAttempt.getOrNull().orEmpty()
        if (rawToolReply.isNotBlank()) {
            Log.d(TAG, "RAW: $rawToolReply")
        }

        pendingToolAction?.let { action ->
            val latencyMs = System.currentTimeMillis() - startMs
            Log.i(
                TAG,
                "LlmBrain [tool] | tokens≈$estPromptTokens | latency=${latencyMs}ms | backend=$backend | action=$action"
            )
            return action
        }

        if (toolAttempt.isFailure) {
            val err = toolAttempt.exceptionOrNull()
            Log.e(TAG, "LlmBrain tool inference failed on backend=$backend: ${err?.message}", err)
            runCatching { activeConversation?.close() }
            activeConversation = null
            if (backend == "GPU") {
                return null // Signal caller to trigger GPU -> CPU fallback
            }
        }

        if (rawToolReply.isNotBlank()) {
            parseJsonAction(rawToolReply, task)?.let { parsed ->
                val latencyMs = System.currentTimeMillis() - startMs
                Log.i(
                    TAG,
                    "LlmBrain [json-from-tool] | tokens≈$estPromptTokens | latency=${latencyMs}ms | backend=$backend | action=$parsed"
                )
                return parsed
            }
        }

        // 2. Fallback path: strict JSON action prompt + 1 retry on invalid output
        return runJsonFallback(engine, task, userPrompt, backend, estPromptTokens, startMs)
    }

    private fun runJsonFallback(
        engine: com.google.ai.edge.litertlm.Engine,
        task: String,
        userPrompt: String,
        backend: String,
        estPromptTokens: Int,
        startMs: Long
    ): AgentAction? {
        return try {
            val jsonSystem = "$SYSTEM_PROMPT\nReply with ONE valid JSON object only."
            val conversation = jsonConversation ?: engine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(jsonSystem),
                    samplerConfig = SamplerConfig(
                        temperature = TEMPERATURE,
                        topK = TOP_K,
                        topP = TOP_P
                    )
                )
            ).also { jsonConversation = it }

            val firstReply = runBlocking {
                conversation.sendMessageAsync(userPrompt).toList().joinToString("")
            }
            Log.d(TAG, "RAW: $firstReply")

            parseJsonAction(firstReply, task)?.let { parsed ->
                val latencyMs = System.currentTimeMillis() - startMs
                Log.i(
                    TAG,
                    "LlmBrain [json] | tokens≈$estPromptTokens | latency=${latencyMs}ms | backend=$backend | action=$parsed"
                )
                return parsed
            }

            // Retry once on invalid output
            Log.w(TAG, "LlmBrain invalid JSON output; retrying once")
            val retryReply = runBlocking {
                conversation.sendMessageAsync("Invalid. Reply with exactly one JSON object and nothing else.")
                    .toList()
                    .joinToString("")
            }
            Log.d(TAG, "RAW: $retryReply")

            val retryParsed = parseJsonAction(retryReply, task)
            val latencyMs = System.currentTimeMillis() - startMs
            if (retryParsed != null) {
                Log.i(
                    TAG,
                    "LlmBrain [json-retry] | tokens≈$estPromptTokens | latency=${latencyMs}ms | backend=$backend | action=$retryParsed"
                )
                retryParsed
            } else {
                Log.e(TAG, "LlmBrain failed to produce valid JSON after retry (tokens≈$estPromptTokens, latency=${latencyMs}ms, backend=$backend)")
                AgentAction.Error("AI returned invalid action format")
            }
        } catch (e: Exception) {
            Log.e(TAG, "LlmBrain JSON fallback error on backend=$backend: ${e.message}", e)
            runCatching { jsonConversation?.close() }
            jsonConversation = null
            if (backend == "GPU") null else AgentAction.Error("AI inference error ($backend): ${e.localizedMessage}")
        }
    }

    internal class KriyaToolBox(
        private val onAction: (AgentAction) -> Unit
    ) : ToolSet {

        @Tool(description = "Open an installed app by its name.")
        fun open_app(
            @ToolParam(description = "App name, e.g. YouTube, Settings, WhatsApp")
            name: String
        ): String {
            onAction(AgentAction.OpenApp(name.trim()))
            return "ok"
        }

        @Tool(description = "Tap a Button, Video, list item, or icon by node index or visible label.")
        fun tap(
            @ToolParam(description = "Node index (e.g. '3') or visible label/text (e.g. 'Search')")
            target: String
        ): String {
            val idx = target.trim().toIntOrNull()
            onAction(if (idx != null) AgentAction.Tap(idx) else AgentAction.TapTarget(target.trim()))
            return "ok"
        }

        @Tool(description = "Type text into an EditText field.")
        fun type(
            @ToolParam(description = "Node index or label of the EditText field")
            target: String,
            @ToolParam(description = "Text to type into the field")
            text: String
        ): String {
            val idx = target.trim().toIntOrNull()
            onAction(
                if (idx != null) AgentAction.Type(idx, text)
                else AgentAction.TypeTarget(target.trim(), text)
            )
            return "ok"
        }

        @Tool(description = "Submit typed text using Enter / Search key.")
        fun enter(): String {
            onAction(AgentAction.Enter)
            return "ok"
        }

        @Tool(description = "Scroll the screen up or down.")
        fun scroll(
            @ToolParam(description = "Scroll direction: 'up' or 'down'")
            direction: String
        ): String {
            val dir = if (direction.trim().equals("up", ignoreCase = true)) {
                ScrollDirection.UP
            } else {
                ScrollDirection.DOWN
            }
            onAction(AgentAction.Scroll(null, dir))
            return "ok"
        }

        @Tool(description = "Press the Android Back button.")
        fun back(): String {
            onAction(AgentAction.Back)
            return "ok"
        }

        @Tool(description = "Press the Android Home button.")
        fun home(): String {
            onAction(AgentAction.Home)
            return "ok"
        }

        @Tool(description = "Wait for the screen to load or settle.")
        fun wait(
            @ToolParam(description = "Duration in milliseconds")
            ms: Int
        ): String {
            onAction(AgentAction.Wait(ms.toLong().coerceIn(100L, 5000L)))
            return "ok"
        }

        @Tool(description = "Finish the task when complete.")
        fun done(
            @ToolParam(description = "Brief summary of what was accomplished")
            summary: String
        ): String {
            onAction(AgentAction.Done(summary.trim()))
            return "ok"
        }

        @Tool(description = "Ask the user a question when required information is missing.")
        fun ask_user(
            @ToolParam(description = "Short question for the user")
            question: String
        ): String {
            onAction(AgentAction.AskUser(question.trim()))
            return "ok"
        }
    }

    companion object {
        private const val TAG = "Kriya"
        private const val TEMPERATURE = 0.1
        private const val TOP_K = 10
        private const val TOP_P = 0.95
        private const val MAX_PROMPT_CHARS = 2200 // Target < 600-800 tokens for fast CPU inference
        private const val MAX_SCREEN_NODES = 20
        private const val MAX_LABEL_CHARS = 25

        const val SYSTEM_PROMPT = """Control Android one step at a time.
tap: press button/item/icon
type: fill EditText (with text)
enter: submit search
scroll: up/down if not visible
back: wrong screen
done: task finished
ask_user: missing info
Never tap ads. Never pay/delete/send without confirmation."""

        internal fun buildUserPrompt(
            task: String,
            screen: String,
            history: List<String>
        ): String {
            val recentHistory = history.takeLast(3).joinToString("\n").ifBlank { "(none)" }
            val compactScreen = compactScreenForCpu(screen)
            val header = "Task: $task\n\nRecent (last 3):\n$recentHistory\n\nScreen:\n"
            val remainingChars = (MAX_PROMPT_CHARS - header.length).coerceAtLeast(300)
            val boundedScreen = if (compactScreen.length > remainingChars) {
                compactScreen.take(remainingChars) + "\n... (truncated)"
            } else {
                compactScreen
            }
            return header + boundedScreen
        }

        internal fun compactScreenForCpu(screen: String): String {
            val lines = screen.lines()
            val out = mutableListOf<String>()
            var nodeCount = 0
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.startsWith("[")) {
                    if (nodeCount >= MAX_SCREEN_NODES) break
                    nodeCount++
                    // Shorten quoted labels inside the line to MAX_LABEL_CHARS
                    val shortened = Regex(""""([^"]*)"""").replace(trimmed) { m ->
                        val v = m.groupValues[1]
                        val trunc = if (v.length > MAX_LABEL_CHARS) {
                            v.take(MAX_LABEL_CHARS - 3) + "..."
                        } else {
                            v
                        }
                        "\"$trunc\""
                    }
                    out.add(shortened)
                } else if (trimmed.isNotEmpty() && !trimmed.startsWith("...")) {
                    out.add(trimmed)
                }
            }
            return out.joinToString("\n")
        }

        internal fun estimateTokenCount(text: String): Int {
            return (text.length + 3) / 4
        }

        internal fun parseJsonAction(raw: String, task: String = ""): AgentAction? {
            // Strip ```json ... ``` fences and surrounding prose
            val stripped = raw
                .replace(Regex("""```(?:json)?""", RegexOption.IGNORE_CASE), "")
                .replace("```", "")
                .trim()

            val jsonBlock = Regex("""\{[\s\S]*?\}""").find(stripped)?.value ?: run {
                val start = stripped.indexOf('{')
                val end = stripped.lastIndexOf('}')
                if (start >= 0 && end > start) stripped.substring(start, end + 1) else null
            } ?: return null

            val body = jsonBlock.substring(1, jsonBlock.length - 1)
            val fields = extractJsonFields(body)
            val rawAction = (fields["action"] ?: fields["tool"] ?: fields["name"])
                ?.trim()
                ?.lowercase()
                ?: return null

            val normalizedAction = when (rawAction) {
                "click", "press", "tap" -> "tap"
                "input", "write", "type" -> "type"
                "submit", "search_enter", "enter" -> "enter"
                "finish", "complete", "done" -> "done"
                "open_app", "open", "launch" -> "open_app"
                else -> rawAction
            }

            return when (normalizedAction) {
                "open_app" -> {
                    val name = (fields["name"] ?: fields["app"] ?: fields["target"]).orEmpty().trim()
                    if (name.isEmpty()) null else AgentAction.OpenApp(name)
                }
                "tap" -> {
                    val target = (fields["target"] ?: fields["index"] ?: fields["node"] ?: fields["label"])
                        .orEmpty()
                        .trim()
                    if (target.isEmpty()) null
                    else target.toIntOrNull()?.let { AgentAction.Tap(it) }
                        ?: AgentAction.TapTarget(target)
                }
                "type" -> {
                    val target = (fields["target"] ?: fields["index"] ?: fields["node"] ?: "1")
                        .trim()
                    val text = (fields["text"] ?: fields["value"] ?: fields["query"])
                        .orEmpty()
                        .ifBlank { inferTextFromTask(task) }
                    if (text.isEmpty()) null
                    else target.toIntOrNull()?.let { AgentAction.Type(it, text) }
                        ?: AgentAction.TypeTarget(target, text)
                }
                "enter" -> AgentAction.Enter
                "scroll" -> {
                    val dir = if (fields["direction"].equals("up", true)) {
                        ScrollDirection.UP
                    } else {
                        ScrollDirection.DOWN
                    }
                    AgentAction.Scroll(null, dir)
                }
                "back" -> AgentAction.Back
                "home" -> AgentAction.Home
                "wait" -> {
                    val ms = fields["ms"]?.toLongOrNull() ?: 700L
                    AgentAction.Wait(ms.coerceIn(100L, 5000L))
                }
                "done" -> {
                    val summary = (fields["summary"] ?: fields["message"] ?: fields["result"])
                        .orEmpty()
                        .ifBlank { "Task completed" }
                    AgentAction.Done(summary)
                }
                "ask_user" -> {
                    val q = (fields["question"] ?: fields["message"]).orEmpty().trim()
                    if (q.isEmpty()) null else AgentAction.AskUser(q)
                }
                else -> null
            }
        }

        internal fun inferTextFromTask(task: String): String {
            val t = task.trim()
            if (t.isEmpty()) return ""
            // Quoted text first
            Regex(""""([^"]+)"""").find(t)?.let { return it.groupValues[1].trim() }
            // "search <X> on <App>"
            Regex("""^(?:please\s+)?search\s+(?:for\s+)?(.+?)(?:\s+on\s+\S+.*)?$""", RegexOption.IGNORE_CASE)
                .matchEntire(t)?.let { return it.groupValues[1].trim() }
            return t
        }

        private fun extractJsonFields(body: String): Map<String, String> {
            val map = mutableMapOf<String, String>()
            val pairRegex = Regex(
                """"([^"]+)"\s*:\s*(?:"((?:\\.|[^"\\])*)"|(-?\d+))"""
            )
            for (match in pairRegex.findAll(body)) {
                val key = match.groupValues[1]
                val strVal = match.groupValues[2]
                val numVal = match.groupValues[3]
                val value = if (numVal.isNotEmpty()) {
                    numVal
                } else {
                    strVal.replace("\\\"", "\"").replace("\\n", "\n")
                }
                map[key] = value
            }
            return map
        }
    }
}
