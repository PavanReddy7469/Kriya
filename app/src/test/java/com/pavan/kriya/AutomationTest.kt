package com.pavan.kriya

import com.pavan.kriya.data.AutomationEntity
import com.pavan.kriya.data.AutomationRepository
import com.pavan.kriya.data.SuggestionRepository
import com.pavan.kriya.data.TaskPatternEntity
import com.pavan.kriya.data.TriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationTest {

    @Test
    fun parseSentence_earbudsTrigger() {
        val parsed = AutomationRepository.parseSentence("when I connect my earbuds, play my playlist")
        assertNotNull(parsed)
        assertEquals(TriggerType.BT_CONNECTED.name, parsed!!.triggerType)
        assertEquals("play my playlist", parsed.actionCommand)
    }

    @Test
    fun parseSentence_chargerTrigger() {
        val parsed = AutomationRepository.parseSentence("when charger connected, turn on DND")
        assertNotNull(parsed)
        assertEquals(TriggerType.CHARGER_CONNECTED.name, parsed!!.triggerType)
        assertEquals("turn on DND", parsed.actionCommand)
    }

    @Test
    fun parseSentence_appOpenedTrigger() {
        val parsed = AutomationRepository.parseSentence("when I open youtube, volume 50%")
        assertNotNull(parsed)
        assertEquals(TriggerType.APP_OPENED.name, parsed!!.triggerType)
        assertEquals("youtube", parsed.triggerFilter)
        assertEquals("volume 50%", parsed.actionCommand)
    }

    @Test
    fun parseSentence_invalidReturnsNull() {
        assertNull(AutomationRepository.parseSentence("turn on flashlight"))
    }

    @Test
    fun automationSummaryLine_includesTriggerAndAction() {
        val auto = AutomationEntity(
            name = "Evening music",
            triggerType = TriggerType.BT_CONNECTED.name,
            condStartHour = 18,
            condEndHour = 22,
            condRequireHeadset = true,
            actionCommand = "play Telugu songs"
        )
        val summary = auto.summaryLine()
        assertTrue(summary.contains("Bluetooth connected"))
        assertTrue(summary.contains("18h–22h"))
        assertTrue(summary.contains("headset"))
        assertTrue(summary.contains("play Telugu songs"))
    }

    @Test
    fun taskPattern_suggestionPromptAndNormalize() {
        assertEquals("play telugu songs", SuggestionRepository.normalize("  Play   Telugu Songs "))
        val pattern = TaskPatternEntity(
            normalizedTask = "play telugu songs",
            displayCommand = "play Telugu songs",
            hourOfDay = 19,
            dayOfWeek = 1,
            successCount = 3
        )
        val prompt = pattern.suggestionPrompt()
        assertTrue(prompt.contains("play Telugu songs"))
        assertTrue(prompt.contains("most evenings"))
    }
}
