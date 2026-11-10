@testable import SasanaChat
import WebKit
import XCTest

/// Drives a real `WKWebView` against two fake origins served by a scheme handler:
/// `sasanatest://studio` (the Studio origin) and `sasanatest://other` (a cross-origin iframe).
@MainActor
final class WebViewIsolationTests: XCTestCase {
    private let studioURL = URL(string: "sasanatest://studio")!
    private var host: WebViewHost!
    private var recorder: CoreRecorder!
    private var probes: ProbeCollector!
    private var server: FakeOrigins!

    override func setUp() async throws {
        recorder = CoreRecorder(store: InMemoryStore(ids: StoredIds(userId: validUser, sessionId: validSession)))
        probes = ProbeCollector()
        server = FakeOrigins()
        let sdkInit = SDKInit(userId: validUser, sessionId: validSession, locale: "id",
                              attachments: AttachmentFlags(photos: true, camera: false, files: true))
        host = WebViewHost(agentId: "agent", environment: .custom(studioURL), core: recorder.core, sdkInit: sdkInit) { [server, probes] config in
            config.setURLSchemeHandler(server, forURLScheme: "sasanatest")
            // Test-only channel visible to every frame, used to report what each frame can see.
            config.userContentController.add(probes!, name: "probe")
        }
        // The production delivery path is replaced so the test can count what reaches native.
        recorder.core.send = { [unowned self] in recorder.sent.append($0) }
    }

    override func tearDown() async throws {
        host.webView.configuration.userContentController.removeScriptMessageHandler(forName: "probe")
        host = nil
    }

    func testMainFrameGetsIdsAndBridgeButCrossOriginIframeDoesNot() async throws {
        host.load()
        let main = try await probes.next(from: "main")
        XCTAssertEqual(main["sdkUserId"] as? String, validUser)
        XCTAssertEqual(main["sdkLocale"] as? String, "id")
        XCTAssertEqual(main["camera"] as? Bool, false)
        XCTAssertEqual(main["query"] as? String, "?sdk=ios&sdkVersion=\(SasanaVersion.sdkVersion)")

        let frame = try await probes.next(from: "iframe")
        XCTAssertEqual(frame["sdkVisible"] as? Bool, false, "cross-origin iframe must not see __SASANA_SDK__")
        XCTAssertEqual(frame["parentSdkReadable"] as? Bool, false)

        // The iframe also tried to post `close` through the sasana handler. Only the main frame's
        // `ready` may have arrived.
        try await Task.sleep(nanoseconds: 500_000_000)
        XCTAssertEqual(recorder.events, [.ready(agentName: "Main", color: "#000000")])
        XCTAssertEqual(recorder.closeRequests, 0)
    }

    func testSameOriginSubframeMessagesAreDropped() async throws {
        server.iframeOrigin = "studio"
        host.load()
        _ = try await probes.next(from: "main")
        _ = try await probes.next(from: "iframe")
        try await Task.sleep(nanoseconds: 500_000_000)
        XCTAssertEqual(recorder.closeRequests, 0, "a subframe of our own origin is not trusted either")
    }

    func testOffOriginMainFrameNavigationNeverLoads() async throws {
        host.load()
        _ = try await probes.next(from: "main")
        _ = try await probes.next(from: "iframe")
        let requestsBefore = server.requestedHosts
        _ = try await host.webView.evaluateJavaScript("location.href = 'sasanatest://other/landing'; 1")
        try await Task.sleep(nanoseconds: 700_000_000)
        XCTAssertEqual(server.requestedHosts.filter { $0 == "other-landing" }.count, 0)
        XCTAssertEqual(server.requestedHosts.count, requestsBefore.count)
        XCTAssertEqual(recorder.events.last, .error(code: SasanaErrorCode.urlBlocked, message: lastMessage()),
                       "a non-web off-origin URL is dropped by the allow-list")

        _ = try await host.webView.evaluateJavaScript("location.href = 'https://example.com/'; 1")
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(recorder.opened.last, .inAppBrowser(URL(string: "https://example.com/")!))
        XCTAssertEqual(host.webView.url?.host, "studio")
    }

    func testNativeToPageDelivery() async throws {
        host.load()
        _ = try await probes.next(from: "main")
        host.deliver(.resume(lastSeenMessageId: "m1"))
        let echo = try await probes.next(from: "received")
        XCTAssertEqual(echo["type"] as? String, "resume")
        XCTAssertEqual((echo["payload"] as? [String: Any])?["lastSeenMessageId"] as? String, "m1")
    }

    private func lastMessage() -> String? {
        if case .error(_, let m)? = recorder.events.last { return m }
        return nil
    }
}

private final class ProbeCollector: NSObject, WKScriptMessageHandler {
    private var buffer: [[String: Any]] = []
    private var waiters: [(String, CheckedContinuation<[String: Any], Error>)] = []

    func userContentController(_ ucc: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let dict = message.body as? [String: Any] else { return }
        if let i = waiters.firstIndex(where: { $0.0 == dict["from"] as? String }) {
            waiters.remove(at: i).1.resume(returning: dict)
        } else {
            buffer.append(dict)
        }
    }

    @MainActor
    func next(from: String, timeout: TimeInterval = 10) async throws -> [String: Any] {
        if let i = buffer.firstIndex(where: { $0["from"] as? String == from }) { return buffer.remove(at: i) }
        return try await withCheckedThrowingContinuation { cont in
            waiters.append((from, cont))
            DispatchQueue.main.asyncAfter(deadline: .now() + timeout) { [weak self] in
                guard let self = self, let i = self.waiters.firstIndex(where: { $0.0 == from }) else { return }
                self.waiters.remove(at: i).1.resume(throwing: XCTSkipFailure("timed out waiting for probe '\(from)'"))
            }
        }
    }
}

private struct XCTSkipFailure: Error, CustomStringConvertible {
    let description: String
    init(_ d: String) { description = d }
}

/// Serves `sasanatest://studio/...` and `sasanatest://other/...`.
private final class FakeOrigins: NSObject, WKURLSchemeHandler {
    var iframeOrigin = "other"
    private(set) var requestedHosts: [String] = []

    func webView(_ webView: WKWebView, start task: WKURLSchemeTask) {
        let url = task.request.url!
        let host = url.host ?? ""
        requestedHosts.append(url.path == "/landing" ? "\(host)-landing" : host)
        let html: String
        if host == "studio" && url.path.hasSuffix("/embed") {
            html = """
            <!doctype html><meta charset=utf-8><body>
            <script>
              window.SasanaBridge = { receive: function (m) {
                webkit.messageHandlers.probe.postMessage({ from: "received", type: m.type, payload: m.payload });
              } };
              var s = window.__SASANA_SDK__ || {};
              webkit.messageHandlers.probe.postMessage({ from: "main", sdkUserId: s.userId, sdkLocale: s.locale,
                camera: s.attachments && s.attachments.camera, query: location.search });
              webkit.messageHandlers.sasana.postMessage({ v: 1, type: "ready", payload: { agentName: "Main", color: "#000000" } });
            </script>
            <iframe src="sasanatest://\(iframeOrigin)/frame"></iframe>
            """
        } else if url.path == "/frame" {
            html = """
            <!doctype html><meta charset=utf-8><script>
              var parentReadable = false;
              try { parentReadable = !!parent.__SASANA_SDK__; } catch (e) {}
              webkit.messageHandlers.probe.postMessage({ from: "iframe", sdkVisible: typeof window.__SASANA_SDK__ !== "undefined",
                parentSdkReadable: parentReadable });
              webkit.messageHandlers.sasana.postMessage({ v: 1, type: "close", payload: {} });
              webkit.messageHandlers.sasana.postMessage(JSON.stringify({ v: 1, type: "close", payload: {} }));
            </script>
            """
        } else {
            html = "<!doctype html><p>landing</p>"
        }
        let data = Data(html.utf8)
        task.didReceive(URLResponse(url: url, mimeType: "text/html", expectedContentLength: data.count, textEncodingName: "utf-8"))
        task.didReceive(data)
        task.didFinish()
    }

    func webView(_ webView: WKWebView, stop task: WKURLSchemeTask) {}
}
