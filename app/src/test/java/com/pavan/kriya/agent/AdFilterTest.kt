package com.pavan.kriya.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AdFilterTest {

    @Test
    fun `detects sponsored and ad markers`() {
        assertEquals("Sponsored", AdFilter.matchText("Sponsored")?.matchedKeyword)
        assertEquals("Ad", AdFilter.matchText("Ad · Best Deals")?.matchedKeyword)
        assertEquals("Promoted", AdFilter.matchText("Promoted by Store")?.matchedKeyword)
        assertNotNull(AdFilter.matchText("Install"))
    }

    @Test
    fun `does not flag normal content titles`() {
        assertNull(AdFilter.matchText("Bahubali Official Trailer"))
        assertNull(AdFilter.matchText("Recently played"))
        assertNull(AdFilter.matchText("Adventure Time"))
    }
}
