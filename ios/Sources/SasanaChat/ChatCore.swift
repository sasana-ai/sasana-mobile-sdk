import Foundation

/// The bridge state machine, free of UIKit and WebKit so it can be unit-tested. The WebView host
/// feeds it page messages and lifecycle changes; it answers through the closures.
final class ChatCore {
    // Outputs.
    var send: (OutboundMessage) -> Void = { _ in }
    var emit: (SasanaEvent) -> Void = { _ in }
    var open: (URLRoute) -> Void = { _ in }
    var idsChanged: (StoredIds) -> Void = { _ in }
    var unreadChanged: (Int) -> Void = { _ in }
    var closeRequested: () -> Void = {}

    let store: ChatStore
    private(set) var ids: StoredIds
    /// False when the ids are in-memory only because the store could not be read (Keychain
    /// locked). Nothing is saved then, so the real stored ids are never overwritten.
    private(set) var idsPersisted: Bool
    private(set) var isReady = false
    private(set) var isVisible = false
    /// True while the outstanding `resume` is the one sent from `ready` without a
    /// `lastSeenMessageId`. Only that one can meet a history this install has never seen (a
    /// reinstall keeps the Keychain ids but loses the counters), so the page's count is not
    /// "missed since last seen" and its `missed` only seeds `lastMessageId`.
    /// A foreground `resume` without an id means the session had no history when it was last
    /// looked at, so everything the page counts really was missed and the badge takes it.
    private var resumeSeedsOnly = false

    init(store: ChatStore) {
        self.store = store
        (self.ids, self.idsPersisted) = store.loadOrCreateIds()
    }

    /// Retry reading the stored ids if the first read failed. True when the ids changed.
    @discardableResult
    func reloadStoredIdsIfNeeded() -> Bool {
        guard !idsPersisted else { return false }
        let (loaded, persisted) = store.loadOrCreateIds()
        guard persisted else { return false }
        idsPersisted = true
        guard loaded != ids else { return false }
        ids = loaded
        return true
    }

    var unreadCount: Int { store.unreadCount }

    // MARK: Page lifecycle

    /// A new document started loading in the main frame: `session` is refused until it says `ready`.
    func pageWillLoad() {
        isReady = false
        resumeSeedsOnly = false
    }

    /// The WebView is gone (memory pressure, reset).
    func webViewDiscarded() {
        isReady = false
        resumeSeedsOnly = false
    }

    func receive(_ body: Any) {
        guard let message = InboundMessage.parse(body) else { return } // unknown types are ignored
        handle(message)
    }

    func handle(_ message: InboundMessage) {
        switch message {
        case .ready(let name, let color):
            isReady = true
            emit(.ready(agentName: name, color: color))
            // Relaunch or rebuilt WebView: same history check as a return to the foreground. This
            // also seeds `lastMessageId` on a fresh install or after "New chat", so a reply that
            // arrives while the app is in the background is still counted on the next resume.
            sendResume(seedsOnly: store.lastMessageId == nil)
            send(.visibility(visible: isVisible))

        case .session(let userId, let sessionId):
            guard isReady,
                  let userId = userId, let sessionId = sessionId,
                  UUIDCheck.isCanonicalV4(userId), UUIDCheck.isCanonicalV4(sessionId) else {
                emit(.error(code: SasanaErrorCode.invalidSession, message: "Ignored a session message with invalid ids."))
                return
            }
            let new = StoredIds(userId: userId, sessionId: sessionId)
            guard new != ids else { return }
            ids = new
            // The old session's message ids are not in the new session's history.
            store.lastMessageId = nil
            if idsPersisted { store.saveIds(new) }
            idsChanged(new)

        case .message(let id, _, _):
            store.lastMessageId = id
            if !isVisible { setUnread(store.unreadCount + 1) }

        case .missed(let count, let lastMessageId):
            if let id = lastMessageId { store.lastMessageId = id }
            let seedsOnly = resumeSeedsOnly
            resumeSeedsOnly = false
            if !seedsOnly && !isVisible && count > 0 { setUnread(store.unreadCount + count) }

        case .handoff(let active):
            emit(.handoff(active: active))

        case .openUrl(let raw):
            openThroughAllowList(URLPolicy.route(raw))

        case .close:
            emit(.close)
            closeRequested()

        case .error(let code, let message):
            emit(.error(code: code, message: message))
        }
    }

    func openThroughAllowList(_ route: URLRoute) {
        if case .blocked = route {
            emit(.error(code: SasanaErrorCode.urlBlocked, message: "Blocked a link with a scheme that is not http, https, tel or mailto."))
            return
        }
        open(route)
    }

    // MARK: Host lifecycle

    /// The chat was shown or hidden. Showing it clears the badge.
    func setVisible(_ visible: Bool) {
        isVisible = visible
        if visible { setUnread(0) }
        if isReady { send(.visibility(visible: visible)) }
    }

    /// The app came back to the foreground. Realtime dropped while it was away, so ask the page to
    /// count what it missed.
    func appWillEnterForeground() {
        guard isReady else { return }
        sendResume(seedsOnly: false)
    }

    /// Asks the page what the app missed.
    private func sendResume(seedsOnly: Bool) {
        resumeSeedsOnly = seedsOnly
        send(.resume(lastSeenMessageId: store.lastMessageId))
    }

    /// `Sasana.reset()`: a new user and session, a clear badge.
    func reset() {
        let new = StoredIds.generate()
        if isReady { send(.resetSession(sessionId: new.sessionId)) }
        store.clearAll()
        store.saveIds(new)
        idsPersisted = true
        ids = new
        idsChanged(new)
        setUnread(0)
    }

    private func setUnread(_ n: Int) {
        let value = max(0, n)
        guard value != store.unreadCount else { return }
        store.unreadCount = value
        unreadChanged(value)
    }
}
