package com.brovsbro.app.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultDeduperTest {

    private val share = "Wordle 1,234 3/6\n\n🟨⬜⬜⬜⬜\n🟩🟩⬜🟩⬜\n🟩🟩🟩🟩🟩"

    @Test
    fun `first result is accepted and trimmed`() {
        val deduper = ResultDeduper()
        assertEquals(share, deduper.accept("  $share \n", nowMillis = 0))
    }

    @Test
    fun `same text within window is dropped`() {
        val deduper = ResultDeduper(windowMillis = 3_000)
        deduper.accept(share, nowMillis = 0)
        assertNull(deduper.accept(share, nowMillis = 2_999))
    }

    @Test
    fun `same text after window is accepted again`() {
        val deduper = ResultDeduper(windowMillis = 3_000)
        deduper.accept(share, nowMillis = 0)
        assertEquals(share, deduper.accept(share, nowMillis = 3_000))
    }

    @Test
    fun `blank text is dropped`() {
        assertNull(ResultDeduper().accept("   ", nowMillis = 0))
    }

    @Test
    fun `oversized text is truncated`() {
        val deduper = ResultDeduper(maxLength = 5)
        assertEquals("abcde", deduper.accept("abcdefgh", nowMillis = 0))
    }
}
