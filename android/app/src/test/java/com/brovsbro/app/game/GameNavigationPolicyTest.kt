package com.brovsbro.app.game

import com.brovsbro.app.game.GameNavigationPolicy.Decision.BLOCK
import com.brovsbro.app.game.GameNavigationPolicy.Decision.OPEN_EXTERNAL
import com.brovsbro.app.game.GameNavigationPolicy.Decision.STAY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameNavigationPolicyTest {
    private val wordle = "https://www.nytimes.com/games/wordle/index.html"

    @Test
    fun `same host and other pages stay`() {
        assertEquals(STAY, GameNavigationPolicy.decide(wordle, "https://www.nytimes.com/games/connections"))
    }

    @Test
    fun `other subdomains of the same registrable domain stay`() {
        assertEquals(STAY, GameNavigationPolicy.decide(wordle, "https://myaccount.nytimes.com/auth/login"))
        assertEquals(STAY, GameNavigationPolicy.decide(wordle, "https://nytimes.com/"))
        assertEquals(STAY, GameNavigationPolicy.decide("https://worldle.teuteuf.fr", "https://teuteuf.fr/about"))
        assertEquals(STAY, GameNavigationPolicy.decide("https://krillion.io", "http://app.krillion.io:8080/x"))
    }

    @Test
    fun `different sites open externally`() {
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide(wordle, "https://accounts.google.com/o/oauth2/auth"))
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide(wordle, "https://twitter.com/intent/tweet?text=x"))
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide("https://krillion.io", "https://www.google.com"))
    }

    @Test
    fun `lookalike hosts are different sites`() {
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide(wordle, "https://nytimes.com.evil.example/"))
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide(wordle, "https://notnytimes.com/"))
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide(wordle, "https://user@evil.example/@nytimes.com"))
    }

    @Test
    fun `multi-part and shared hosting suffixes are not one site`() {
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide("https://a.github.io/game", "https://b.github.io/"))
        assertEquals(STAY, GameNavigationPolicy.decide("https://a.github.io/game", "https://a.github.io/other"))
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide("https://puzzle.co.uk", "https://other.co.uk"))
        assertEquals(STAY, GameNavigationPolicy.decide("https://puzzle.co.uk", "https://www.puzzle.co.uk/x"))
    }

    @Test
    fun `host comparison ignores case`() {
        assertEquals(STAY, GameNavigationPolicy.decide("https://Krillion.IO", "https://WWW.krillion.io/x"))
    }

    @Test
    fun `in-page schemes stay and everything else is blocked`() {
        assertEquals(STAY, GameNavigationPolicy.decide(wordle, "about:blank"))
        assertEquals(STAY, GameNavigationPolicy.decide(wordle, "blob:https://www.nytimes.com/abc"))
        assertEquals(STAY, GameNavigationPolicy.decide(wordle, "data:text/html,hi"))
        assertEquals(BLOCK, GameNavigationPolicy.decide(wordle, "intent://scan/#Intent;scheme=zxing;end"))
        assertEquals(BLOCK, GameNavigationPolicy.decide(wordle, "market://details?id=com.nytimes"))
        assertEquals(BLOCK, GameNavigationPolicy.decide(wordle, "file:///sdcard/x.html"))
        assertEquals(BLOCK, GameNavigationPolicy.decide(wordle, "mailto:a@b.c"))
        assertEquals(BLOCK, GameNavigationPolicy.decide(wordle, "not a url"))
    }

    @Test
    fun `only a failure on the page's own host counts as a page failure`() {
        assertTrue(GameNavigationPolicy.isPageHost("https://krillion.io", "https://krillion.io/"))
        assertTrue(GameNavigationPolicy.isPageHost("https://Krillion.io/daily", "https://krillion.io/app.js"))
        assertFalse(GameNavigationPolicy.isPageHost("https://krillion.io", "https://sync.ads.example/px"))
        assertFalse(GameNavigationPolicy.isPageHost("https://krillion.io", "https://shop.krillion.io/"))
        assertFalse(GameNavigationPolicy.isPageHost("about:blank", "about:blank"))
    }

    @Test
    fun `ip literals compare whole`() {
        assertEquals(STAY, GameNavigationPolicy.decide("http://192.168.1.5:3000", "http://192.168.1.5/x"))
        assertEquals(OPEN_EXTERNAL, GameNavigationPolicy.decide("http://192.168.1.5:3000", "http://10.0.1.5/x"))
    }
}
