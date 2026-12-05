package com.pavan.kriya.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskPlannerIntentTest {

    @Test
    fun `classifies task intents accurately`() {
        assertEquals(TaskIntent.OPEN_ONLY, TaskPlanner.classifyIntent("open spotify"))
        assertEquals(TaskIntent.PLAY_GENERIC, TaskPlanner.classifyIntent("open spotify play songs"))
        assertEquals(TaskIntent.PLAY_GENERIC, TaskPlanner.classifyIntent("play music on youtube music"))
        assertEquals(TaskIntent.SEARCH_SPECIFIC, TaskPlanner.classifyIntent("play veera veera song on spotify"))
        assertEquals(TaskIntent.SEARCH_SPECIFIC, TaskPlanner.classifyIntent("search om telugu trailer on youtube"))
        assertEquals(TaskIntent.SETTINGS_TOGGLE, TaskPlanner.classifyIntent("turn on dark mode"))
        assertEquals(TaskIntent.MESSAGE_CONTACT, TaskPlanner.classifyIntent("open whatsapp chat with ravi"))
    }
}
