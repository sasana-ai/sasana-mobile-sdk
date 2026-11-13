package ai.sasana.chat

/**
 * The bridge state machine, free of Android views so it can be unit-tested on the JVM. The WebView
 * host feeds it page messages and lifecycle changes; it answers through the callbacks.
 * Main thread only.
 */
internal class ChatCore(val store: ChatStore) {
    var send: (OutboundMessage) -> Unit = {}
    var emit: (SasanaEvent) -> Unit = {}
    var open: (UrlRoute) -> Unit = {}
    var idsChanged: (StoredIds) -> Unit = {}
    var unreadChanged: (Int) -> Unit = {}
    var closeRequested: () -> Unit = {}

    var ids: StoredIds = store.loadOrCreateIds()
        private set
    var isReady: Boolean = false
        private set
    var isVisible: Boolean = false
        private set

    val unreadCount: Int get() = store.unreadCount

    // Page lifecycle

    /** A new document started loading in the main frame: `session` is refused until it says `ready`. */
    fun pageWillLoad() {
        isReady = false
    }

    /** The WebView is gone (memory pressure, reset, renderer crash). */
    fun webViewDiscarded() {
        isReady = false
    }

    fun receive(data: String?) {
        val message = InboundMessage.parse(data) ?: return // unknown types are ignored
        handle(message)
    }

    fun handle(message: InboundMessage) {
        when (message) {
            is InboundMessage.Ready -> {
                isReady = true
                emit(SasanaEvent.Ready(message.agentName, message.color))
                // Relaunch or rebuilt WebView: same history check as a return to the foreground.
                store.lastMessageId?.let { send(OutboundMessage.Resume(it)) }
                send(OutboundMessage.Visibility(isVisible))
            }
            is InboundMessage.Session -> {
                val userId = message.userId
                val sessionId = message.sessionId
                if (!isReady || !UuidCheck.isCanonicalV4(userId) || !UuidCheck.isCanonicalV4(sessionId)) {
                    emit(SasanaEvent.Error(SasanaErrorCode.INVALID_SESSION, "Ignored a session message with invalid ids."))
                    return
                }
                val new = StoredIds(userId!!, sessionId!!)
                if (new == ids) return
                ids = new
                // The old session's message ids are not in the new session's history.
                store.lastMessageId = null
                store.saveIds(new)
                idsChanged(new)
            }
            is InboundMessage.Message -> {
                store.lastMessageId = message.id
                if (!isVisible) setUnread(store.unreadCount + 1)
            }
            is InboundMessage.Missed -> {
                message.lastMessageId?.let { store.lastMessageId = it }
                if (!isVisible && message.count > 0) setUnread(store.unreadCount + message.count)
            }
            is InboundMessage.Handoff -> emit(SasanaEvent.Handoff(message.active))
            is InboundMessage.OpenUrl -> openThroughAllowList(UrlPolicy.route(message.url))
            InboundMessage.Close -> {
                emit(SasanaEvent.Close)
                closeRequested()
            }
            is InboundMessage.Error -> emit(SasanaEvent.Error(message.code, message.message))
        }
    }

    fun openThroughAllowList(route: UrlRoute) {
        if (route == UrlRoute.Blocked) {
            emit(SasanaEvent.Error(SasanaErrorCode.URL_BLOCKED, "Blocked a link with a scheme that is not http, https, tel or mailto."))
            return
        }
        open(route)
    }

    // Host lifecycle

    /** The chat was shown or hidden. Showing it clears the badge. */
    fun setVisible(visible: Boolean) {
        isVisible = visible
        if (visible) setUnread(0)
        if (isReady) send(OutboundMessage.Visibility(visible))
    }

    /** The app came back to the foreground. Realtime dropped while it was away; ask the page what it missed. */
    fun appWillEnterForeground() {
        // Without a last seen id the page would count the whole history as missed (as on ready).
        val lastSeen = store.lastMessageId
        if (!isReady || lastSeen == null) return
        send(OutboundMessage.Resume(lastSeen))
    }

    /** `Sasana.reset()`: a new user and session, a clear badge. */
    fun reset() {
        val new = StoredIds.generate()
        if (isReady) send(OutboundMessage.ResetSession(new.sessionId))
        store.clearAll()
        store.saveIds(new)
        ids = new
        idsChanged(new)
        setUnread(0)
    }

    private fun setUnread(n: Int) {
        val value = n.coerceAtLeast(0)
        if (value == store.unreadCount) return
        store.unreadCount = value
        unreadChanged(value)
    }
}
