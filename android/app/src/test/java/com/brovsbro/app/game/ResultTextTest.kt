package com.brovsbro.app.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultTextTest {
    private val send = "android.intent.action.SEND"

    @Test
    fun `send intent with plain text is accepted and trimmed`() {
        assertEquals("Wordle 1,234 3/6", ResultText.fromSendIntent(send, "text/plain", "  Wordle 1,234 3/6\n"))
    }

    @Test
    fun `other actions mime types and empty text are ignored`() {
        assertNull(ResultText.fromSendIntent("android.intent.action.VIEW", "text/plain", "x"))
        assertNull(ResultText.fromSendIntent(send, "image/png", "x"))
        assertNull(ResultText.fromSendIntent(send, null, "x"))
        assertNull(ResultText.fromSendIntent(send, "text/plain", null))
        assertNull(ResultText.fromSendIntent(send, "text/plain", "  \n "))
        assertNull(ResultText.fromSendIntent(null, null, null))
    }

    @Test
    fun `oversized text is capped`() {
        val cleaned = ResultText.clean("a".repeat(ResultText.MAX_LENGTH + 500))
        assertEquals(ResultText.MAX_LENGTH, cleaned?.length)
    }
}
