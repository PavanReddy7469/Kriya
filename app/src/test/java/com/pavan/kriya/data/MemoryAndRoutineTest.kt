package com.pavan.kriya.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryAndRoutineTest {

    @Test
    fun `sensitive secret guard blocks passwords, OTPs, and card numbers`() {
        assertTrue(MemoryRepository.isSensitiveSecret("remember my bank password is 1234"))
        assertTrue(MemoryRepository.isSensitiveSecret("my OTP is 458912"))
        assertTrue(MemoryRepository.isSensitiveSecret("card number 4111 2222 3333 4444"))
        assertTrue(MemoryRepository.isSensitiveSecret("my upi pin is 9988"))

        assertFalse(MemoryRepository.isSensitiveSecret("my music app is Spotify"))
        assertFalse(MemoryRepository.isSensitiveSecret("my playlist is Chill Mix"))
        assertFalse(MemoryRepository.isSensitiveSecret("amma's number is for WhatsApp only"))
    }

    @Test
    fun `routine entity serializes and parses steps cleanly`() {
        val steps = listOf("open YouTube", "wait 1000", "tap Home")
        val serialized = RoutineEntity.serializeSteps(steps)
        val entity = RoutineEntity(
            name = "Good Morning",
            triggers = "good morning, run good morning",
            stepsSerialized = serialized
        )
        assertEquals(steps, entity.stepList())
        assertEquals(listOf("good morning", "run good morning"), entity.triggerList())
    }
}
