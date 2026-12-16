package com.brovsbro.app.game

/**
 * Decides where a main-frame navigation inside a game WebView should go. Pure Kotlin so it is
 * unit tested; [GameWebView] applies the decision.
 *
 * Staying in the WebView is only for the game's own site, because that is where the share hook
 * runs and where cookies/progress live. Anything else (ads, social links, Google sign-in, news
 * articles) opens in a Custom Tab, which has the user's real browser session and works with
 * logins that WebViews are blocked from.
 */
object GameNavigationPolicy {

    enum class Decision {
        /** Same site as the game: load it in the WebView. */
        STAY,

        /** Different site: open in a Custom Tab. */
        OPEN_EXTERNAL,

        /** Unsupported scheme (intent:, market:, file:, ...): do nothing. */
        BLOCK,
    }

    /**
     * Same site means the same registrable domain, so `nytimes.com` covers `www.nytimes.com`
     * and `myaccount.nytimes.com`, and `teuteuf.fr` covers `worldle.teuteuf.fr`.
     */
    fun decide(gameUrl: String, targetUrl: String): Decision {
        val target = parse(targetUrl) ?: return Decision.BLOCK
        return when (target.scheme) {
            "http", "https" -> {
                val game = parse(gameUrl)
                if (target.host.isEmpty()) Decision.BLOCK
                else if (game != null && registrableDomain(game.host) == registrableDomain(target.host)) Decision.STAY
                else Decision.OPEN_EXTERNAL
            }
            // In-page content created by the game itself.
            "about", "data", "blob" -> Decision.STAY
            else -> Decision.BLOCK
        }
    }

    /**
     * Whether a failed request to [failedUrl] is the page itself ([pageUrl]) rather than something
     * embedded in it. SSL errors carry no frame info, and ad networks on game pages fail often.
     */
    fun isPageHost(pageUrl: String, failedUrl: String): Boolean {
        val page = parse(pageUrl)?.host
        return !page.isNullOrEmpty() && page == parse(failedUrl)?.host
    }

    /**
     * Last two host labels, or three under a known multi-part public suffix. There is no full
     * Public Suffix List on device, so the list below covers common ones; an unlisted suffix
     * errs toward "same site" only for hosts that really share those labels.
     */
    internal fun registrableDomain(host: String): String {
        val h = host.lowercase().trim('.')
        if (h.isEmpty() || IPV4.matches(h) || ':' in h) return h // IP literals compare whole
        val labels = h.split('.')
        if (labels.size <= 2) return h
        val lastTwo = labels.takeLast(2).joinToString(".")
        return if (lastTwo in MULTI_PART_SUFFIXES) labels.takeLast(3).joinToString(".") else lastTwo
    }

    internal data class Parsed(val scheme: String, val host: String)

    internal fun parse(url: String): Parsed? {
        val m = URL_PARTS.find(url.trim()) ?: return null
        val scheme = m.groupValues[1].lowercase()
        val authority = m.groupValues[2]
        val hostPort = authority.substringAfterLast('@')
        val host = if (hostPort.startsWith("[")) hostPort.removePrefix("[").substringBefore(']')
        else hostPort.substringBefore(':') // drops the port
        return Parsed(scheme, host.lowercase())
    }

    private val URL_PARTS = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*):(?://([^/?#]*))?""")
    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    private val MULTI_PART_SUFFIXES = setOf(
        // Country second-level domains.
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au", "co.nz", "co.jp", "co.in",
        "co.za", "com.br", "com.mx", "com.ar", "com.tr", "com.sg", "com.hk", "com.cn", "co.kr", "co.il",
        // Shared hosting where every customer is a different site.
        "github.io", "gitlab.io", "netlify.app", "vercel.app", "pages.dev", "web.app", "firebaseapp.com",
        "herokuapp.com", "onrender.com", "fly.dev", "itch.io", "blogspot.com", "wixsite.com",
    )
}
