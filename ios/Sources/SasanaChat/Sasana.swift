import SafariServices
import UIKit

/// Sasana chat. Minimum integration:
///
///     Sasana.configure(agentId: "…")
///     Sasana.present()
@MainActor
public enum Sasana {
    private static var session: ChatSession?
    private static var eventListeners: [UUID: (SasanaEvent) -> Void] = [:]
    private static var unreadListeners: [UUID: (Int) -> Void] = [:]
    private static var explicitLocale: String?

    /// Sets the agent and environment. Fetches the agent's config (cached), so a launcher can draw
    /// before the chat is opened. Nothing else happens until `present()`.
    public static func configure(agentId: String, environment: SasanaEnvironment = .production) {
        let id = agentId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard UUIDCheck.isUUID(id) else {
            emit(.error(code: SasanaErrorCode.invalidAgentId, message: "configure(agentId:) needs the agent's uuid."))
            return
        }
        guard environment.originOrNil != nil else {
            emit(.error(code: SasanaErrorCode.invalidEnvironment, message: "The custom Studio URL needs a scheme and a host, e.g. http://localhost:8787."))
            return
        }
        if let current = session, current.agentId == id, current.environment == environment {
            current.refreshConfig()
            return
        }
        session?.tearDown()
        session = ChatSession(agentId: id, environment: environment, locale: explicitLocale)
        session?.refreshConfig()
    }

    /// Opens the chat full screen. Finds the top view controller unless one is passed.
    public static func present(from viewController: UIViewController? = nil) {
        guard let session = session else {
            // Never crash the host: a bad agent id in configure() leaves no session.
            emit(.error(code: SasanaErrorCode.notConfigured, message: "Call Sasana.configure(agentId:) with a valid agent id before Sasana.present()."))
            return
        }
        session.present(from: viewController)
    }

    /// Closes the chat. The conversation stays connected in the background of the app.
    public static func dismiss() {
        session?.dismiss()
    }

    /// Overrides the device language (`"en"`, `"id"`). `nil` goes back to the device language.
    public static func setLocale(_ locale: String?) {
        explicitLocale = locale
        session?.setLocale(locale)
    }

    /// On logout: a new anonymous user and conversation, and the badge back to 0.
    /// Works before `configure()` too: the ids stored for every agent are forgotten, so the next
    /// user never sees the previous user's conversation.
    public static func reset() {
        DefaultChatStore.wipeAll()
        session?.reset()
    }

    /// Unread agent replies received while the chat was closed.
    public static var unreadCount: Int { session?.core.unreadCount ?? 0 }

    @discardableResult
    public static func onUnreadCountChange(_ handler: @escaping (Int) -> Void) -> SasanaSubscription {
        let id = UUID()
        unreadListeners[id] = handler
        handler(unreadCount)
        return SasanaSubscription { unreadListeners[id] = nil }
    }

    @discardableResult
    public static func onEvent(_ handler: @escaping (SasanaEvent) -> Void) -> SasanaSubscription {
        let id = UUID()
        eventListeners[id] = handler
        return SasanaSubscription { eventListeners[id] = nil }
    }

    static func emit(_ event: SasanaEvent) {
        eventListeners.values.forEach { $0(event) }
    }

    static func notifyUnread(_ count: Int) {
        SasanaLauncherModel.shared.unread = count
        unreadListeners.values.forEach { $0(count) }
    }

    /// For tests.
    static var currentSession: ChatSession? { session }
}

/// Returned by the listener registrations. Call `cancel()` to stop listening.
public final class SasanaSubscription {
    private var onCancel: (() -> Void)?
    init(_ onCancel: @escaping () -> Void) { self.onCancel = onCancel }
    public func cancel() { onCancel?(); onCancel = nil }
}

/// One configured agent: config, native state, and the lazily created WebView.
@MainActor
final class ChatSession {
    let agentId: String
    let environment: SasanaEnvironment
    let core: ChatCore
    private let configLoader: AgentConfigLoader
    private var host: WebViewHost?
    private weak var chatController: ChatViewController?
    private var locale: String?
    private var observers: [NSObjectProtocol] = []
    private var pendingPresent: UIViewController??
    /// True while a config fetch is in flight, so a `present()` never starts a second one.
    private var configRequestInFlight = false
    private(set) var config: AgentConfig?

    init(agentId: String, environment: SasanaEnvironment, locale: String?,
         store: ChatStore? = nil, defaults: UserDefaults = .standard) {
        self.agentId = agentId
        self.environment = environment
        self.locale = locale
        self.core = ChatCore(store: store ?? DefaultChatStore(agentId: agentId, environment: environment, defaults: defaults))
        self.configLoader = AgentConfigLoader(agentId: agentId, environment: environment, defaults: defaults)
        self.config = configLoader.cached
        wireCore()
        observeApp()
        publishLauncher()
        Sasana.notifyUnread(core.unreadCount)
    }

    func tearDown() {
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
        chatController?.dismiss(animated: false)
        discardWebView()
    }

    // MARK: Config

    func refreshConfig() {
        guard !configRequestInFlight else { return } // a pending present is served by the request already running
        configRequestInFlight = true
        configLoader.refresh { [weak self] fresh in
            guard let self = self else { return }
            self.configRequestInFlight = false
            if let fresh = fresh {
                let wasAllowed = self.config?.mobileSdkEnabled
                self.config = fresh
                self.publishLauncher()
                if fresh.isEnabled && !fresh.mobileSdkEnabled && wasAllowed != false {
                    Sasana.emit(.error(code: SasanaErrorCode.planNotAllowed, message: "This agent's plan does not include the mobile SDK."))
                }
            }
            if let pending = self.pendingPresent {
                self.pendingPresent = nil
                if self.config == nil {
                    Sasana.emit(.error(code: SasanaErrorCode.configUnavailable, message: "Could not load the agent configuration."))
                } else {
                    self.present(from: pending)
                }
            }
        }
    }

    private func publishLauncher() {
        let model = SasanaLauncherModel.shared
        model.isVisible = config?.canShowChat ?? false
        model.color = config?.color.flatMap(UIColor.init(sasanaHex:))
        model.imageURL = config?.launcherImageURL
    }

    // MARK: Present / dismiss

    func present(from viewController: UIViewController?) {
        guard let config = config else {
            pendingPresent = .some(viewController) // first launch, nothing cached yet
            refreshConfig()
            return
        }
        guard config.isEnabled else { return }
        guard config.mobileSdkEnabled else {
            Sasana.emit(.error(code: SasanaErrorCode.planNotAllowed, message: "This agent's plan does not include the mobile SDK."))
            return
        }
        guard chatController == nil else { return }
        guard let presenter = viewController ?? TopViewController.find() else { return }

        // Ids read while the Keychain was locked are in-memory only; read them again now.
        if core.reloadStoredIdsIfNeeded() { discardWebView() }

        let host = ensureWebView()
        let controller = ChatViewController(host: host)
        controller.didDismiss = { [weak self] in self?.core.setVisible(false) }
        chatController = controller
        presenter.present(controller, animated: true) { [weak self, weak controller] in
            guard let self = self, let controller = controller, controller.presentingViewController != nil else { return }
            self.core.setVisible(true)
        }
        // UIKit may refuse the presentation (presenter mid-dismissal or off-window). Then nothing
        // is shown: forget the controller so the next present() can try again.
        DispatchQueue.main.async { [weak self, weak controller] in
            guard let self = self, let controller = controller else { return }
            if controller.presentingViewController == nil && !controller.isBeingPresented {
                if self.chatController === controller { self.chatController = nil }
            }
        }
    }

    func dismiss() {
        guard let controller = chatController else { return }
        controller.dismiss(animated: true)
    }

    // MARK: Locale / reset

    func setLocale(_ locale: String?) {
        self.locale = locale
        host?.update(makeInit(), reload: true)
    }

    func reset() {
        core.reset() // tells a live page, then makes new ids
        chatController?.dismiss(animated: true)
        discardWebView() // rebuilt with the new user on the next present()
    }

    // MARK: WebView

    private func ensureWebView() -> WebViewHost {
        if let host = host { return host }
        let host = WebViewHost(agentId: agentId, environment: environment, core: core, sdkInit: makeInit())
        host.openInApp = { [weak self] url in self?.openInApp(url) }
        host.processTerminated = { [weak self] in
            guard let self = self else { return }
            if self.chatController != nil { self.host?.load() } else { self.discardWebView() }
        }
        self.host = host
        host.load()
        return host
    }

    private func discardWebView() {
        host?.webView.removeFromSuperview()
        host = nil
        core.webViewDiscarded()
    }

    func makeInit() -> SDKInit {
        SDKInit(userId: core.ids.userId,
                sessionId: core.ids.sessionId,
                locale: LocaleResolver.resolve(explicit: locale),
                attachments: AttachmentFlags.detect(infoDictionary: Bundle.main.infoDictionary))
    }

    private func wireCore() {
        core.emit = { Sasana.emit($0) }
        core.unreadChanged = { Sasana.notifyUnread($0) }
        core.idsChanged = { [weak self] _ in
            guard let self = self else { return }
            self.host?.update(self.makeInit(), reload: false)
        }
        core.closeRequested = { [weak self] in self?.dismiss() }
        core.open = { [weak self] route in
            switch route {
            case .inAppBrowser(let url): self?.openInApp(url)
            case .system(let url): UIApplication.shared.open(url, options: [:], completionHandler: nil)
            case .blocked: break
            }
        }
    }

    private func openInApp(_ url: URL) {
        guard let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" else { return }
        let safari = SFSafariViewController(url: url)
        safari.modalPresentationStyle = .pageSheet
        (chatController ?? TopViewController.find())?.present(safari, animated: true)
    }

    private func observeApp() {
        let nc = NotificationCenter.default
        observers.append(nc.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.core.appWillEnterForeground() }
        })
        observers.append(nc.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in
                guard let self = self, self.chatController == nil else { return }
                self.discardWebView()
            }
        })
    }
}

enum TopViewController {
    @MainActor
    static func find() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first
        let window = scene?.windows.first(where: { $0.isKeyWindow }) ?? scene?.windows.first
        return top(from: window?.rootViewController)
    }

    @MainActor
    static func top(from vc: UIViewController?) -> UIViewController? {
        if let presented = vc?.presentedViewController, !presented.isBeingDismissed { return top(from: presented) }
        if let nav = vc as? UINavigationController { return top(from: nav.visibleViewController) ?? nav }
        if let tab = vc as? UITabBarController { return top(from: tab.selectedViewController) ?? tab }
        return vc
    }
}
