import Foundation

/// Where a URL the page wants to open goes (spec section 3, URL allow-list).
enum URLRoute: Equatable {
    /// `http` / `https`: `SFSafariViewController`.
    case inAppBrowser(URL)
    /// `tel:` / `mailto:`: `UIApplication.open`.
    case system(URL)
    /// Everything else: dropped, `error url_blocked`.
    case blocked
}

enum NavigationDecision: Equatable {
    case allow
    /// Cancel and say nothing (a subframe trying a non-web scheme).
    case cancel
    /// Cancel and hand the URL to the allow-list.
    case cancelAndRoute(URLRoute)
}

enum URLPolicy {
    /// One allow-list for `openUrl` messages and off-origin navigation. The scheme is compared
    /// case-insensitively after parsing. `SFSafariViewController` throws on anything but http(s),
    /// so only those may reach it.
    static func route(_ raw: String) -> URLRoute {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let url = URL(string: trimmed) else { return .blocked }
        return route(url)
    }

    static func route(_ url: URL) -> URLRoute {
        guard let scheme = url.scheme?.lowercased() else { return .blocked }
        switch scheme {
        case "http", "https":
            guard let host = url.host, !host.isEmpty else { return .blocked }
            return .inAppBrowser(url)
        case "tel", "mailto":
            return .system(url)
        default:
            return .blocked
        }
    }

    /// Navigation lock. The main frame only ever loads the Studio origin; anything else leaves the
    /// WebView through the allow-list. Subframes may load web content (a cross-origin iframe cannot
    /// see the ids or the bridge: the init script is main-frame only and the message handler drops
    /// subframes), but no other scheme.
    static func decideNavigation(url: URL?, isMainFrame: Bool, studio: Origin) -> NavigationDecision {
        guard let url = url else { return .cancel }
        let scheme = url.scheme?.lowercased() ?? ""
        if isMainFrame {
            if let origin = Origin(url: url), origin == studio { return .allow }
            return .cancelAndRoute(route(url))
        }
        if scheme == "about" { return .allow } // about:blank, about:srcdoc
        if scheme == "http" || scheme == "https" || scheme == studio.scheme { return .allow }
        return .cancel
    }
}
