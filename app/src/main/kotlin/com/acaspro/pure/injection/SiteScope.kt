package com.acaspro.pure.injection

import java.net.URI

/**
 * Single source of truth for the two supported chess sites.
 *
 * Injection (GM_* polyfill + upstream userscript) is strictly limited to the
 * four play origins below. Navigation is slightly wider so that the sites'
 * OAuth / SSO popups can complete, but those origins never receive the
 * userscript or the native bridge.
 */
object SiteScope {
    enum class PlaySite(val label: String, val homeUrl: String) {
        CHESS_COM("Chess.com", "https://www.chess.com/play"),
        LICHESS("Lichess", "https://lichess.org/")
    }

    val INJECTION_HOSTS: Set<String> = setOf(
        "chess.com", "www.chess.com", "lichess.org", "www.lichess.org"
    )

    /** Passed to WebViewCompat.addDocumentStartJavaScript. */
    val ALLOWED_ORIGIN_RULES: Set<String> = INJECTION_HOSTS.map { "https://$it" }.toSet()

    private val AUTH_NAVIGATION_HOSTS: Set<String> = setOf(
        "accounts.google.com", "www.google.com", "google.com",
        "gstatic.com", "www.gstatic.com", "ssl.gstatic.com",
        "googleusercontent.com", "lh3.googleusercontent.com",
        "oauth.lichess.org", "secure.chess.com", "api.chess.com",
        "appleid.apple.com", "www.facebook.com", "graph.facebook.com"
    )

    private data class ParsedUrl(val scheme: String, val host: String, val port: Int)

    private fun parse(url: String): ParsedUrl? {
        val uri = try {
            URI(url)
        } catch(error: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if(uri.userInfo != null) return null
        return ParsedUrl(scheme, host, uri.port)
    }

    /** True only for https://(www.)chess.com and https://(www.)lichess.org. */
    fun isInjectionAllowed(url: String): Boolean {
        val parsed = parse(url) ?: return false
        return parsed.scheme == "https" &&
            (parsed.port == -1 || parsed.port == 443) &&
            parsed.host in INJECTION_HOSTS
    }

    /** Navigation scope for WebView B, including login/OAuth redirects. */
    fun isAllowedNavigation(url: String): Boolean {
        if(url == "about:blank") return true
        val parsed = parse(url) ?: return false
        if(parsed.scheme != "https") return false
        return parsed.host in INJECTION_HOSTS ||
            parsed.host.endsWith(".chess.com") ||
            parsed.host.endsWith(".lichess.org") ||
            parsed.host in AUTH_NAVIGATION_HOSTS ||
            parsed.host.endsWith(".googleusercontent.com") ||
            parsed.host.endsWith(".gstatic.com")
    }

    /** JS guard inserted at the top of the document-start site script. */
    fun documentStartGuardJs(): String {
        val hosts = INJECTION_HOSTS.sorted().joinToString(",") { "\"$it\"" }
        return """
            if(typeof window === 'undefined' || window.top !== window) return;
            if(location.protocol !== 'https:' || ![$hosts].includes(location.hostname.toLowerCase())) return;
        """.trimIndent()
    }
}
