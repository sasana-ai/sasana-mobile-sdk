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
        let ids = store.loadOrCreateIds()
        XCTAssertEqual(store.loadIds(), ids, "Keychain must work in the host app")

        let wiped = expectation(description: "website data removed")
        WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(),
                                                 modifiedSince: .distantPast) { wiped.fulfill() }
        wait(for: [wiped], timeout: 10)

        XCTAssertEqual(store.loadIds(), ids)
        XCTAssertEqual(DefaultChatStore(agentId: agent, environment: .dev).loadOrCreateIds(), ids,
                       "a new launch injects the same ids")
        XCTAssertNil(DefaultChatStore(agentId: agent, environment: .production).loadIds(),
                     "dev and production ids never mix")
    }

    /// Acceptance: attachments.camera is false without the iOS key (this app has none).
    func testExampleAppHasNoCameraKey() {
        XCTAssertNil(Bundle.main.object(forInfoDictionaryKey: "NSCameraUsageDescription"))
        XCTAssertFalse(AttachmentFlags.detect(infoDictionary: Bundle.main.infoDictionary).camera)
    }
}
