import UIKit
import WebKit

/// Owns the chat `WKWebView`: the init script, the `sasana` message handler and the navigation lock.
/// It outlives the view controller, so a dismissed chat keeps its connection (spec section 3).
final class WebViewHost: NSObject {
    static let handlerName = "sasana"

    let webView: WKWebView
    let studio: Origin
    let embedURL: URL
    let core: ChatCore
    private(set) var sdkInit: SDKInit

    /// Opens an http(s) URL in-app. Set by `Sasana`; tests replace it.
    var openInApp: (URL) -> Void = { _ in }
    /// The web content process died.
    var processTerminated: () -> Void = {}

    init(agentId: String, environment: SasanaEnvironment, core: ChatCore, sdkInit: SDKInit,
         configure: ((WKWebViewConfiguration) -> Void)? = nil) {
        self.studio = environment.origin
        self.core = core
        self.sdkInit = sdkInit
        var components = URLComponents(url: environment.baseURL.appendingPathComponent("chat/\(agentId)/embed"),
                                       resolvingAgainstBaseURL: false)!
        components.queryItems = [
            URLQueryItem(name: "sdk", value: "ios"),
            URLQueryItem(name: "sdkVersion", value: SasanaVersion.sdkVersion),
        ]
        self.embedURL = components.url!

        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        config.allowsInlineMediaPlayback = true
        config.preferences.javaScriptCanOpenWindowsAutomatically = false
        configure?(config)
        webView = WKWebView(frame: .zero, configuration: config)
        super.init()

        config.userContentController.add(WeakScriptHandler(self), name: Self.handlerName)
        installInitScript()
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsLinkPreview = false
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.isOpaque = false
        webView.backgroundColor = .systemBackground

        core.send = { [weak self] message in self?.deliver(message) }
    }

    deinit {
        webView.configuration.userContentController.removeScriptMessageHandler(forName: Self.handlerName)
    }

    func load() {
        webView.load(URLRequest(url: embedURL))
    }

    /// New ids or locale: the next document start sees them. Ids from a `session` message are
    /// already in the page, so no reload; a locale change reloads.
    func update(_ newInit: SDKInit, reload: Bool) {
        guard newInit != sdkInit else { return }
        sdkInit = newInit
        installInitScript()
        if reload { webView.reload() }
    }

    func deliver(_ message: OutboundMessage) {
        webView.evaluateJavaScript(message.deliveryScript, completionHandler: nil)
    }

    private func installInitScript() {
        let ucc = webView.configuration.userContentController
        ucc.removeAllUserScripts()
        ucc.addUserScript(WKUserScript(source: sdkInit.script(studioOrigin: studio.description), injectionTime: .atDocumentStart, forMainFrameOnly: true))
    }

    /// The bridge only accepts the Studio origin's main frame.
    static func accepts(isMainFrame: Bool, origin: Origin?, studio: Origin) -> Bool {
        isMainFrame && origin == studio
    }

    fileprivate func didReceive(_ message: WKScriptMessage) {
        let o = message.frameInfo.securityOrigin
        let origin = o.host.isEmpty ? nil : Origin(scheme: o.protocol, host: o.host, port: o.port)
        guard Self.accepts(isMainFrame: message.frameInfo.isMainFrame, origin: origin, studio: studio) else { return }
        core.receive(message.body)
    }
}

extension WebViewHost: WKNavigationDelegate {
    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        // targetFrame nil = a new window; there are none, so it goes through the allow-list.
        let isMainFrame = navigationAction.targetFrame?.isMainFrame ?? true
        switch URLPolicy.decideNavigation(url: navigationAction.request.url, isMainFrame: isMainFrame, studio: studio) {
        case .allow:
            decisionHandler(.allow)
        case .cancel:
            decisionHandler(.cancel)
        case .cancelAndRoute(let route):
            decisionHandler(.cancel)
            core.openThroughAllowList(route)
        }
    }

    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        core.pageWillLoad()
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        core.webViewDiscarded()
        processTerminated()
    }
}

extension WebViewHost: WKUIDelegate {
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        if let url = navigationAction.request.url {
            core.openThroughAllowList(URLPolicy.route(url))
        }
        return nil
    }
}

/// `WKUserContentController` retains its handlers; this breaks the cycle.
private final class WeakScriptHandler: NSObject, WKScriptMessageHandler {
    weak var host: WebViewHost?
    init(_ host: WebViewHost) { self.host = host }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        host?.didReceive(message)
    }
}

/// Full-screen container for the shared WebView.
final class ChatViewController: UIViewController {
    let host: WebViewHost
    var didDismiss: () -> Void = {}

    init(host: WebViewHost) {
        self.host = host
        super.init(nibName: nil, bundle: nil)
        modalPresentationStyle = .fullScreen
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not supported") }

    override func loadView() {
        let container = UIView()
        container.backgroundColor = .systemBackground
        view = container
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        attachWebView()
    }

    func attachWebView() {
        let web = host.webView
        web.removeFromSuperview()
        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        NSLayoutConstraint.activate([
            web.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            web.topAnchor.constraint(equalTo: view.topAnchor),
            web.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if isBeingDismissed || presentingViewController == nil {
            didDismiss()
        }
    }
}
