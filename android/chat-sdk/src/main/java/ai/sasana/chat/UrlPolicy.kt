package ai.sasana.chat

import java.net.URI

/** Where a URL the page wants to open goes (spec section 3, URL allow-list). */
internal sealed class UrlRoute {
    /** `http` / `https`: Chrome Custom Tabs. */
    data class Browser(val url: String) : UrlRoute()

    /** `tel:`: `ACTION_DIAL`. */
    data class Dial(val url: String) : UrlRoute()

    /** `mailto:`: `ACTION_SENDTO`. */
    data class Email(val url: String) : UrlRoute()

    /** Everything else: dropped, `error url_blocked`. */
    object Blocked : UrlRoute() {
        override fun toString(): String = "Blocked"
    }
}

internal sealed class NavigationDecision {
    /** Let the WebView load it. */
    object Allow : NavigationDecision()

    /** Do not load, say nothing (a subframe trying a non-web scheme). */
    object Cancel : NavigationDecision()

    /** Do not load; hand the URL to the allow-list. */
    data class CancelAndRoute(val route: UrlRoute) : NavigationDecision()
}

internal object UrlPolicy {
    /**
     * One allow-list for `openUrl` messages and off-origin navigation. The scheme is compared
     * case-insensitively after parsing. Nothing here ever builds an Intent from the URL itself:
     * `intent:` and every other scheme is dropped, and `Intent.parseUri` is never called.
     */
    fun route(raw: String?): UrlRoute {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return UrlRoute.Blocked
        val uri = try { URI(trimmed) } catch (e: Exception) { return UrlRoute.Blocked }
        val scheme = uri.scheme?.lowercase()
        return when (scheme) {
            // Scheme lowercased so every browser treats it as a web URL.
            "http", "https" -> if (uri.host.isNullOrEmpty()) UrlRoute.Blocked else UrlRoute.Browser(scheme + trimmed.substring(scheme.length))
            "tel" -> UrlRoute.Dial(trimmed)
            "mailto" -> UrlRoute.Email(trimmed)
            else -> UrlRoute.Blocked
        }
    }

    /**
     * Navigation lock. The main frame only ever loads the Studio origin; anything else leaves the
     * WebView through the allow-list. Subframes may load web content (a cross-origin iframe cannot
     * see the ids or `sasanaHost`: both are limited to the Studio origin), but no other scheme.
     */
    fun decideNavigation(url: String?, isMainFrame: Boolean, studio: Origin): NavigationDecision {
        if (url == null) return NavigationDecision.Cancel
        if (isMainFrame) {
            return if (Origin.parse(url) == studio) NavigationDecision.Allow
            else NavigationDecision.CancelAndRoute(route(url))
        }
        val scheme = try { URI(url.trim()).scheme?.lowercase() } catch (e: Exception) { null }
        return when (scheme) {
            "about", "http", "https" -> NavigationDecision.Allow
            studio.scheme -> NavigationDecision.Allow
            else -> NavigationDecision.Cancel
        }
    }
}
