package com.brovsbro.app.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTimeTest {
    private val now = 1_000_000_000_000L
    private fun ago(seconds: Long) = relativeTime(now - seconds * 1000, now)

    @Test
    fun `buckets read naturally`() {
        assertEquals("just now", ago(0))
        assertEquals("just now", ago(44))
        assertEquals("1m ago", ago(50))
        assertEquals("1m ago", ago(60))
        assertEquals("5m ago", ago(5 * 60 + 10))
        assertEquals("59m ago", ago(59 * 60 + 59))
        assertEquals("1h ago", ago(3600))
        assertEquals("23h ago", ago(23 * 3600 + 100))
        assertEquals("yesterday", ago(24 * 3600))
        assertEquals("yesterday", ago(47 * 3600))
        assertEquals("2d ago", ago(48 * 3600))
        assertEquals("10d ago", ago(10 * 86_400))
    }

    @Test
    fun `future timestamps (clock skew) read as just now`() {
        assertEquals("just now", relativeTime(now + 60_000, now))
    }
}
