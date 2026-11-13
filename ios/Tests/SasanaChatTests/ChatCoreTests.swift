@testable import SasanaChat
import XCTest

final class ChatCoreTests: XCTestCase {
    // MARK: session

    func testSessionAcceptedOnlyAfterReadyAndOnlyCanonicalV4() {
        let r = CoreRecorder(store: InMemoryStore(ids: StoredIds(userId: validUser, sessionId: validSession)))
        let newSession = UUIDCheck.newV4()

        r.page("session", ["userId": validUser, "sessionId": newSession])
        XCTAssertEqual(r.core.ids.sessionId, validSession, "before ready: ignored")
        XCTAssertEqual(r.events.last, .error(code: SasanaErrorCode.invalidSession, message: r.lastErrorMessage))

        r.page("ready", ["agentName": "A", "color": "#000"])
        for bad in [
            ["userId": validUser, "sessionId": newSession.uppercased()],
            ["userId": validUser, "sessionId": "3f2b8c1e-9a4d-5c7e-8b21-0d5e6f7a8b9c"],
            ["userId": "\"</script>", "sessionId": newSession],
            ["userId": validUser],
            [:],
        ] {
            r.page("session", bad)
            XCTAssertEqual(r.core.ids, StoredIds(userId: validUser, sessionId: validSession), "\(bad)")
            XCTAssertEqual(r.events.last, .error(code: SasanaErrorCode.invalidSession, message: r.lastErrorMessage))
        }
        XCTAssertTrue(r.idChanges.isEmpty)

        r.page("session", ["userId": validUser, "sessionId": newSession])
        XCTAssertEqual(r.core.ids, StoredIds(userId: validUser, sessionId: newSession))
        XCTAssertEqual((r.core.store as? InMemoryStore)?.ids, StoredIds(userId: validUser, sessionId: newSession))
        XCTAssertEqual(r.idChanges.count, 1)
    }

    func testANewDocumentNeedsReadyAgain() {
        let r = CoreRecorder()
        r.page("ready")
        r.core.pageWillLoad()
        let before = r.core.ids
        r.page("session", ["userId": UUIDCheck.newV4(), "sessionId": UUIDCheck.newV4()])
        XCTAssertEqual(r.core.ids, before)
    }

    // MARK: unread

    func testUnreadCountsOnlyWhileHidden() {
        let r = CoreRecorder()
        r.page("ready")
        r.core.setVisible(true)
        r.page("message", ["id": "m1", "role": "agent", "followup": false])
        XCTAssertEqual(r.core.unreadCount, 0)

        r.core.setVisible(false)
        r.page("message", ["id": "m2", "role": "agent", "followup": false])
        r.page("message", ["id": "m3", "role": "handoff", "followup": true])
        XCTAssertEqual(r.core.unreadCount, 2)
        XCTAssertEqual(r.core.store.lastMessageId, "m3")

        r.core.setVisible(true)
        XCTAssertEqual(r.core.unreadCount, 0, "present() resets the badge")
        XCTAssertEqual(r.unreadChanges, [1, 2, 0])
    }

    func testLastMessageIdAlwaysStored() {
        let r = CoreRecorder()
        r.core.setVisible(true)
        r.page("message", ["id": "m7", "role": "agent", "followup": false])
        XCTAssertEqual(r.core.store.lastMessageId, "m7")
    }

    func testResumeOnForegroundAndMissedWhileHidden() {
        let r = CoreRecorder()
        r.page("ready")
        r.page("message", ["id": "m1", "role": "agent", "followup": false]) // hidden → 1
        r.sent.removeAll()

        r.core.appWillEnterForeground()
        XCTAssertEqual(r.sent, [.resume(lastSeenMessageId: "m1")])

        r.page("missed", ["count": 2, "lastMessageId": "m3"])
        XCTAssertEqual(r.core.unreadCount, 3)
        XCTAssertEqual(r.core.store.lastMessageId, "m3")

        // The next resume starts after m3, so nothing is counted twice.
        r.core.appWillEnterForeground()
        XCTAssertEqual(r.sent.last, .resume(lastSeenMessageId: "m3"))
    }

    /// Chat open when the app went to the background: on return the reply is already on screen,
    /// so the badge stays 0 and only lastMessageId moves.
    func testOpenChatBackgroundCaseLeavesBadgeAtZero() {
        let r = CoreRecorder()
        r.page("ready")
        r.core.setVisible(true)
        r.core.appWillEnterForeground()
        r.page("missed", ["count": 4, "lastMessageId": "m9"])
        XCTAssertEqual(r.core.unreadCount, 0)
        XCTAssertEqual(r.core.store.lastMessageId, "m9")
        XCTAssertTrue(r.unreadChanges.isEmpty)
    }

    /// Review (Medium): with no last seen id the page would count the whole history as missed.
    func testNoResumeWithoutALastSeenId() {
        let r = CoreRecorder()
        r.page("ready")
        r.sent.removeAll()
        r.core.appWillEnterForeground()
        XCTAssertTrue(r.sent.isEmpty, "no resume with a nil lastSeenMessageId")
    }

    /// Review (Medium): a new session's history has none of the old session's ids.
    func testSessionChangeClearsLastMessageId() {
        let r = CoreRecorder(store: InMemoryStore(ids: StoredIds(userId: validUser, sessionId: validSession)))
        r.page("ready")
        r.page("message", ["id": "old-1", "role": "agent", "followup": false])
        XCTAssertEqual(r.core.store.lastMessageId, "old-1")
        r.page("session", ["userId": validUser, "sessionId": UUIDCheck.newV4()])
        XCTAssertNil(r.core.store.lastMessageId)
        r.sent.removeAll()
        r.core.appWillEnterForeground()
        XCTAssertTrue(r.sent.isEmpty, "no stale resume for the new session")
    }

    func testNoResumeBeforeReady() {
        let r = CoreRecorder()
        r.core.appWillEnterForeground()
        XCTAssertTrue(r.sent.isEmpty)
    }

    func testReadyAfterRelaunchChecksHistory() {
        let store = InMemoryStore()
        store.lastMessageId = "m5"
        let r = CoreRecorder(store: store)
        r.page("ready")
        XCTAssertEqual(r.sent, [.resume(lastSeenMessageId: "m5"), .visibility(visible: false)])
    }

    func testVisibilityIsSentToAReadyPage() {
        let r = CoreRecorder()
        r.core.setVisible(true)
        XCTAssertTrue(r.sent.isEmpty, "not before ready")
        r.page("ready")
        XCTAssertEqual(r.sent, [.visibility(visible: true)])
        r.core.setVisible(false)
        XCTAssertEqual(r.sent.last, .visibility(visible: false))
    }

    // MARK: urls, events

    func testOpenUrlGoesThroughTheAllowList() {
        let r = CoreRecorder()
        r.page("openUrl", ["url": "https://sasana.ai"])
        r.page("openUrl", ["url": "tel:+62"])
        r.page("openUrl", ["url": "intent://x#Intent;end"])
        r.page("openUrl", ["url": "javascript:alert(1)"])
        XCTAssertEqual(r.opened, [.inAppBrowser(URL(string: "https://sasana.ai")!), .system(URL(string: "tel:+62")!)])
        XCTAssertEqual(r.events.filter { if case .error(SasanaErrorCode.urlBlocked, _) = $0 { return true }; return false }.count, 2)
    }

    func testEventsAndClose() {
        let r = CoreRecorder()
        r.page("ready", ["agentName": "Ava", "color": "#226ED8"])
        r.page("handoff", ["active": true])
        r.page("error", ["code": "agent_disabled", "message": "off"])
        r.page("close")
        r.page("identify", ["token": "x"])
        XCTAssertEqual(r.events, [.ready(agentName: "Ava", color: "#226ED8"), .handoff(active: true),
                                  .error(code: "agent_disabled", message: "off"), .close])
        XCTAssertEqual(r.closeRequests, 1)
    }

    // MARK: reset

    func testResetMakesNewUserAndClearsBadge() {
        let r = CoreRecorder(store: InMemoryStore(ids: StoredIds(userId: validUser, sessionId: validSession)))
        r.page("ready")
        r.page("message", ["id": "m1", "role": "agent", "followup": false])
        XCTAssertEqual(r.core.unreadCount, 1)

        r.core.reset()
        XCTAssertNotEqual(r.core.ids.userId, validUser)
        XCTAssertNotEqual(r.core.ids.sessionId, validSession)
        XCTAssertTrue(r.core.ids.isValid)
        XCTAssertEqual(r.core.unreadCount, 0)
        XCTAssertNil(r.core.store.lastMessageId)
        XCTAssertEqual(r.sent.last, .resetSession(sessionId: r.core.ids.sessionId))
        XCTAssertEqual((r.core.store as? InMemoryStore)?.ids, r.core.ids)
    }
}

extension CoreRecorder {
    var lastErrorMessage: String? {
        if case .error(_, let m)? = events.last { return m }
        return nil
    }
}
