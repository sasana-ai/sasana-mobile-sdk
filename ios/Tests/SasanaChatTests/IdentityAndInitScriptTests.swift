@testable import SasanaChat
import JavaScriptCore
import WebKit
import XCTest

final class IdentityAndInitScriptTests: XCTestCase {
    func testCanonicalV4() {
        XCTAssertTrue(UUIDCheck.isCanonicalV4(validUser))
        XCTAssertTrue(UUIDCheck.isCanonicalV4(UUIDCheck.newV4()))
        XCTAssertFalse(UUIDCheck.isCanonicalV4(validUser.uppercased()), "uppercase is not canonical")
        XCTAssertFalse(UUIDCheck.isCanonicalV4("3f2b8c1e-9a4d-5c7e-8b21-0d5e6f7a8b9c"), "v5 is not accepted in phase 1")
        XCTAssertFalse(UUIDCheck.isCanonicalV4("3f2b8c1e-9a4d-4c7e-7b21-0d5e6f7a8b9c"), "bad variant")
        XCTAssertFalse(UUIDCheck.isCanonicalV4("{3f2b8c1e-9a4d-4c7e-8b21-0d5e6f7a8b9c}"))
        XCTAssertFalse(UUIDCheck.isCanonicalV4("3f2b8c1e9a4d4c7e8b210d5e6f7a8b9c"))
        XCTAssertFalse(UUIDCheck.isCanonicalV4(""))
        XCTAssertFalse(UUIDCheck.isCanonicalV4("\"</script>"))
    }

    func testInvalidStoredIdsAreReplacedNotInjected() {
        let store = InMemoryStore(ids: StoredIds(userId: "\"</script><script>x()</script>", sessionId: validSession))
        let ids = store.loadOrCreateIds()
        XCTAssertTrue(ids.isValid)
        XCTAssertEqual(store.ids, ids)
    }

    /// Quotes or `</script>` in a stored id cannot break out of the injected script.
    func testInitScriptCannotBeBrokenOut() throws {
        let hostile = #"a"; window.pwned = 1; var x = "</script><script>window.pwned = 2</script> "#
        let sdkInit = SDKInit(userId: hostile, sessionId: validSession, locale: "id\"",
                              attachments: AttachmentFlags(photos: true, camera: false, files: true))
        let script = sdkInit.script()
        XCTAssertFalse(script.contains("</script>"))

        let context = try XCTUnwrap(JSContext())
        context.evaluateScript("var window = this;")
        context.evaluateScript(script)
        XCTAssertNil(context.exception)
        XCTAssertTrue(context.evaluateScript("typeof window.pwned").toString() == "undefined")
        XCTAssertEqual(context.evaluateScript("window.__SASANA_SDK__.userId").toString(), hostile)
        XCTAssertEqual(context.evaluateScript("window.__SASANA_SDK__.locale").toString(), "id\"")
        XCTAssertEqual(context.evaluateScript("window.__SASANA_SDK__.protocol").toInt32(), 1)
        XCTAssertEqual(context.evaluateScript("window.__SASANA_SDK__.attachments.camera").toBool(), false)
        XCTAssertEqual(context.evaluateScript("Object.keys(window.__SASANA_SDK__).sort().join()").toString(),
                       "attachments,locale,protocol,sessionId,userId")
    }

    func testCameraFlagFollowsInfoPlistKey() {
        XCTAssertFalse(AttachmentFlags.detect(infoDictionary: [:]).camera)
        XCTAssertFalse(AttachmentFlags.detect(infoDictionary: nil).camera)
        XCTAssertFalse(AttachmentFlags.detect(infoDictionary: ["NSCameraUsageDescription": "  "]).camera)
        let with = AttachmentFlags.detect(infoDictionary: ["NSCameraUsageDescription": "Send photos to support"])
        XCTAssertEqual(with, AttachmentFlags(photos: true, camera: true, files: true))
        XCTAssertTrue(AttachmentFlags.detect(infoDictionary: [:]).photos)
        XCTAssertTrue(AttachmentFlags.detect(infoDictionary: [:]).files)
    }

    func testLocale() {
        XCTAssertEqual(LocaleResolver.resolve(explicit: "ID", preferredLanguages: ["en-US"]), "id")
        XCTAssertEqual(LocaleResolver.resolve(explicit: nil, preferredLanguages: ["id-ID", "en"]), "id")
        XCTAssertEqual(LocaleResolver.resolve(explicit: nil, preferredLanguages: ["fr-FR", "id"]), "id")
        XCTAssertEqual(LocaleResolver.resolve(explicit: nil, preferredLanguages: ["fr-FR"]), "en")
        XCTAssertEqual(LocaleResolver.resolve(explicit: "", preferredLanguages: []), "en")
    }

    /// Ids live in the Keychain, so wiping every kind of WebView data leaves them intact.
    func testIdsSurviveWebViewDataWipe() throws {
        let agent = UUIDCheck.newV4()
        let store = DefaultChatStore(agentId: agent, environment: .dev, defaults: UserDefaults(suiteName: "test-\(agent)")!)
        defer { store.clearAll() }
        let ids = StoredIds.generate()
        store.saveIds(ids)
        guard store.loadIds() != nil else {
            throw XCTSkip("Keychain is not available to this test runner (no host app entitlement).")
        }

        let wiped = expectation(description: "website data removed")
        WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(),
                                                 modifiedSince: .distantPast) { wiped.fulfill() }
        wait(for: [wiped], timeout: 10)

        XCTAssertEqual(store.loadIds(), ids)
        XCTAssertEqual(DefaultChatStore(agentId: agent, environment: .dev).loadOrCreateIds(), ids)
        XCTAssertNotEqual(DefaultChatStore(agentId: agent, environment: .production).loadIds(), ids,
                          "dev and production ids never mix")
    }
}
