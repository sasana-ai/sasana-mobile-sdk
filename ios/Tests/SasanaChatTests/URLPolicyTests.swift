@testable import SasanaChat
import XCTest

final class URLPolicyTests: XCTestCase {
    let studio = SasanaEnvironment.production.origin

    func testAllowList() {
        XCTAssertEqual(URLPolicy.route("https://sasana.ai/x"), .inAppBrowser(URL(string: "https://sasana.ai/x")!))
        XCTAssertEqual(URLPolicy.route("HTTP://Example.com"), .inAppBrowser(URL(string: "HTTP://Example.com")!))
        XCTAssertEqual(URLPolicy.route("tel:+6281234"), .system(URL(string: "tel:+6281234")!))
        XCTAssertEqual(URLPolicy.route("TeL:+62"), .system(URL(string: "TeL:+62")!))
        XCTAssertEqual(URLPolicy.route("mailto:a@b.c"), .system(URL(string: "mailto:a@b.c")!))
        XCTAssertEqual(URLPolicy.route("  https://sasana.ai  "), .inAppBrowser(URL(string: "https://sasana.ai")!))
    }

    func testEverythingElseIsBlocked() {
        for raw in [
            "intent://scan/#Intent;scheme=zxing;package=com.x;end",
            "javascript:alert(1)", "JavaScript:alert(1)",
            "file:///etc/hosts", "data:text/html,<b>x</b>", "content://x/y",
            "myapp://deep", "sms:123", "facetime:x", "itms-apps://x",
            "https:///nohost", "", "not a url", "//sasana.ai/relative",
        ] {
            XCTAssertEqual(URLPolicy.route(raw), .blocked, raw)
        }
    }

    func testNavigationLockMainFrame() {
        let ok = URL(string: "https://studio.sasana.ai/chat/x/embed?sdk=ios")!
        XCTAssertEqual(URLPolicy.decideNavigation(url: ok, isMainFrame: true, studio: studio), .allow)
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "https://STUDIO.sasana.ai:443/a")!, isMainFrame: true, studio: studio), .allow)

        let off = URL(string: "https://evil.example/x")!
        XCTAssertEqual(URLPolicy.decideNavigation(url: off, isMainFrame: true, studio: studio), .cancelAndRoute(.inAppBrowser(off)))
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "http://studio.sasana.ai/x")!, isMainFrame: true, studio: studio),
                       .cancelAndRoute(.inAppBrowser(URL(string: "http://studio.sasana.ai/x")!)), "other scheme = other origin")
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "https://studio.sasana.ai:8443/x")!, isMainFrame: true, studio: studio),
                       .cancelAndRoute(.inAppBrowser(URL(string: "https://studio.sasana.ai:8443/x")!)), "other port = other origin")
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "https://studio.sasana.ai.evil.example/")!, isMainFrame: true, studio: studio),
                       .cancelAndRoute(.inAppBrowser(URL(string: "https://studio.sasana.ai.evil.example/")!)))
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "tel:1")!, isMainFrame: true, studio: studio),
                       .cancelAndRoute(.system(URL(string: "tel:1")!)))
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "intent://x")!, isMainFrame: true, studio: studio),
                       .cancelAndRoute(.blocked))
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "about:blank")!, isMainFrame: true, studio: studio),
                       .cancelAndRoute(.blocked))
        XCTAssertEqual(URLPolicy.decideNavigation(url: nil, isMainFrame: true, studio: studio), .cancel)
    }

    func testNavigationLockSubframes() {
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "https://www.youtube.com/embed/x")!, isMainFrame: false, studio: studio), .allow)
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "about:srcdoc")!, isMainFrame: false, studio: studio), .allow)
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "intent://x")!, isMainFrame: false, studio: studio), .cancel)
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "tel:1")!, isMainFrame: false, studio: studio), .cancel)
        XCTAssertEqual(URLPolicy.decideNavigation(url: URL(string: "javascript:x")!, isMainFrame: false, studio: studio), .cancel)
    }

    func testMessageGate() {
        XCTAssertTrue(WebViewHost.accepts(isMainFrame: true, origin: Origin(scheme: "https", host: "studio.sasana.ai", port: 0), studio: studio))
        XCTAssertTrue(WebViewHost.accepts(isMainFrame: true, origin: Origin(scheme: "https", host: "studio.sasana.ai", port: 443), studio: studio))
        XCTAssertFalse(WebViewHost.accepts(isMainFrame: false, origin: Origin(scheme: "https", host: "studio.sasana.ai", port: 0), studio: studio),
                       "subframe of our origin")
        XCTAssertFalse(WebViewHost.accepts(isMainFrame: true, origin: Origin(scheme: "https", host: "evil.example", port: 0), studio: studio))
        XCTAssertFalse(WebViewHost.accepts(isMainFrame: true, origin: Origin(scheme: "http", host: "studio.sasana.ai", port: 0), studio: studio))
        XCTAssertFalse(WebViewHost.accepts(isMainFrame: true, origin: nil, studio: studio), "opaque origin")
    }

    func testEnvironments() {
        XCTAssertEqual(SasanaEnvironment.production.baseURL.absoluteString, "https://studio.sasana.ai")
        XCTAssertEqual(SasanaEnvironment.dev.baseURL.absoluteString, "https://studio-dev.sasana.ai")
        XCTAssertEqual(SasanaEnvironment.custom(URL(string: "http://localhost:8787/some/path?q=1")!).baseURL.absoluteString,
                       "http://localhost:8787")
    }
}
