package com.brovsbro.app.feature.groups

import com.brovsbro.app.data.model.inviteShareText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkTest {
    @Test
    fun `the custom scheme link yields a normalized code`() {
        assertEquals("K7M2QX9A", inviteCodeFromLink("brovsbro", "join", listOf("K7M2QX9A")))
        assertEquals("K7M2QX9A", inviteCodeFromLink("BroVsBro", "JOIN", listOf("k7m-2qx9a")))
    }

    @Test
    fun `other links and empty codes are ignored`() {
        assertNull(inviteCodeFromLink("https", "join", listOf("K7M2QX9A")))
        assertNull(inviteCodeFromLink("brovsbro", "game", listOf("K7M2QX9A")))
        assertNull(inviteCodeFromLink("brovsbro", "join", emptyList()))
        assertNull(inviteCodeFromLink("brovsbro", "join", listOf("--")))
        assertNull(inviteCodeFromLink(null, null, emptyList()))
    }

    @Test
    fun `the inbox buffers a link posted before anyone collects`() = runBlocking {
        val inbox = IncomingInviteInbox()
        inbox.post("OWL9PN")
        assertEquals("OWL9PN", inbox.events.first())
    }

    @Test
    fun `share text carries the join page only when a backend is configured`() {
        assertEquals("Join my Bro vs Bro group: ABC123", inviteShareText("ABC123"))
        assertEquals(
            "Join my Bro vs Bro group: ABC123\nhttps://api.example.com/join/ABC123",
            inviteShareText("ABC123", "https://api.example.com/"),
        )
        assertEquals("Join my Bro vs Bro group: ABC123", inviteShareText("ABC123", "  "))
    }
}
