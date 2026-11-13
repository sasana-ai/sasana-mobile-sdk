@testable import SasanaChat
import WebKit
import XCTest

/// Runs inside the example app, which has a Keychain (the package's own test runner does not).
final class HostedKeychainTests: XCTestCase {
    /// Acceptance: ids survive a WebView data wipe.
    func testIdsSurviveWebViewDataWipe() throws {
        let agent = UUID().uuidString.lowercased()
        let store = DefaultChatStore(agentId: agent, environment: .dev)
        defer { store.clearAll() }
        let ids = store.loadOrCreateIds().ids
        XCTAssertEqual(try store.loadIds(), ids, "Keychain must work in the host app")

        let wiped = expectation(description: "website data removed")
        WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(),
                                                 modifiedSince: .distantPast) { wiped.fulfill() }
        wait(for: [wiped], timeout: 10)

        XCTAssertEqual(try store.loadIds(), ids)
        XCTAssertEqual(DefaultChatStore(agentId: agent, environment: .dev).loadOrCreateIds().ids, ids,
                       "a new launch injects the same ids")
        XCTAssertNil(try DefaultChatStore(agentId: agent, environment: .production).loadIds(),
                     "dev and production ids never mix")
    }

    /// Review (Medium): logout before configure() for that agent still forgets its ids, so the
    /// next user cannot see the previous user's conversation.
    @MainActor
    func testResetWithoutASessionForTheAgentForgetsItsIds() throws {
        let other = UUID().uuidString.lowercased() // never configured in this process
        let store = DefaultChatStore(agentId: other, environment: .production)
        let ids = store.loadOrCreateIds().ids
        store.unreadCount = 4
        store.lastMessageId = "m1"
        XCTAssertEqual(try store.loadIds(), ids)

        Sasana.reset()

        XCTAssertNil(try store.loadIds())
        XCTAssertEqual(store.unreadCount, 0)
        XCTAssertNil(store.lastMessageId)
        XCTAssertNotEqual(DefaultChatStore(agentId: other, environment: .production).loadOrCreateIds().ids, ids)
    }

    /// Acceptance: attachments.camera is false without the iOS key (this app has none).
    func testExampleAppHasNoCameraKey() {
        XCTAssertNil(Bundle.main.object(forInfoDictionaryKey: "NSCameraUsageDescription"))
        XCTAssertFalse(AttachmentFlags.detect(infoDictionary: Bundle.main.infoDictionary).camera)
    }
}
