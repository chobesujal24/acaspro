package com.acaspro.pure.injection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteScopeTest {

    @Test
    fun `injection is allowed only on Chess com and Lichess play origins`() {
        listOf(
            "https://www.chess.com/play",
            "https://chess.com/",
            "https://lichess.org/",
            "https://www.lichess.org/analysis/standard"
        ).forEach { url -> assertTrue(url, SiteScope.isInjectionAllowed(url)) }
    }

    @Test
    fun `lookalike domains and other chess sites never receive the userscript`() {
        listOf(
            "http://www.chess.com/play",
            "https://www.chess.com.evil.com/play",
            "https://chess.com.evil.org/",
            "https://evilchess.com/",
            "https://lichess.org.attacker.net/",
            "https://chess.com@evil.example/",
            "https://www.chess.com:8443/play",
            "https://playstrategy.org/",
            "https://www.pychess.org/",
            "https://acaschess.com/app/",
            "https://oauth.lichess.org/oauth/authorize",
            "about:blank",
            "not-a-url"
        ).forEach { url -> assertFalse(url, SiteScope.isInjectionAllowed(url)) }
    }

    @Test
    fun `OAuth navigation is allowed without enabling injection`() {
        assertTrue(SiteScope.isAllowedNavigation("https://accounts.google.com/o/oauth2/auth"))
        assertTrue(SiteScope.isAllowedNavigation("https://oauth.lichess.org/oauth/authorize"))
        assertTrue(SiteScope.isAllowedNavigation("about:blank"))
        assertFalse(SiteScope.isInjectionAllowed("https://accounts.google.com/o/oauth2/auth"))
        assertFalse(SiteScope.isInjectionAllowed("https://oauth.lichess.org/oauth/authorize"))
        assertFalse(SiteScope.isAllowedNavigation("https://evil.example/"))
    }

    @Test
    fun `document start origin rules cover exactly the four play origins`() {
        assertEquals(
            setOf(
                "https://chess.com", "https://www.chess.com",
                "https://lichess.org", "https://www.lichess.org"
            ),
            SiteScope.ALLOWED_ORIGIN_RULES
        )
    }

    @Test
    fun `document start guard rejects non https and non play hosts`() {
        val guard = SiteScope.documentStartGuardJs()
        assertTrue(guard.contains("location.protocol !== 'https:'"))
        assertTrue(guard.contains("window.top !== window"))
        SiteScope.INJECTION_HOSTS.forEach { host -> assertTrue(guard.contains("\"$host\"")) }
        assertFalse(guard.contains("acaschess.com"))
        assertFalse(guard.contains("playstrategy.org"))
    }
}
