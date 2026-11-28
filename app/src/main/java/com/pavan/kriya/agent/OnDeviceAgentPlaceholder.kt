package com.pavan.kriya.agent

import com.pavan.kriya.parser.ParsedCommand

/**
 * Phase 2 Placeholder interface for future on-device LLM integration (e.g., MediaPipe / LiteRT).
 * See [Brain] and [AgentLoop] for the active Phase 2 screen-control interface.
 */
interface AgentBrain {
    suspend fun planCommand(userQuery: String, screenContextSummary: String?): ParsedCommand
}
