package com.pavan.kriya.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenReaderTest {

    @Test
    fun `truncates labels to 40 characters`() {
        val longText = "This is a very long notification message from a chat app"
        val truncated = ScreenReader.truncateLabel(longText)
        assertTrue(truncated.length <= 40)
        assertEquals("This is a very long notification mess...", truncated)
        assertEquals("Short text", ScreenReader.truncateLabel("Short text"))
    }
}
