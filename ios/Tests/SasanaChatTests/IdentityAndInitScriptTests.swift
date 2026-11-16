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
        let (ids, persisted) = store.loadOrCreateIds()
        XCTAssertTrue(ids.isValid)
        XCTAssertTrue(persisted)
        XCTAssertEqual(store.ids, ids)
    }

    /// Review (Low): a locked Keychain is not "no ids". Fresh ids stay in memory, nothing stored is overwritten.
    func testLockedKeychainDoesNotReplaceStoredIds() {
        let stored = StoredIds(userId: validUser, sessionId: validSession)
        let store = InMemoryStore(ids: stored)
        store.locked = true
        let (ids, persisted) = store.loadOrCreateIds()
        XCTAssertFalse(persisted)
        XCTAssertNotEqual(ids, stored)
        XCTAssertEqual(store.saves, 0)

        let core = ChatCore(store: store)
        XCTAssertFalse(core.idsPersisted)
        core.handle(.ready(agentName: nil, color: nil))
        core.handle(.session(userId: UUIDCheck.newV4(), sessionId: UUIDCheck.newV4()))
        XCTAssertEqual(store.saves, 0, "a session change must not overwrite the real ids while locked")

        store.locked = false
        XCTAssertTrue(core.reloadStoredIdsIfNeeded())
        XCTAssertEqual(core.ids, stored)
        XCTAssertTrue(core.idsPersisted)
        XCTAssertFalse(core.reloadStoredIdsIfNeeded())
    }

    /// Quotes or `</script>` in a stored id cannot break out of the injected script.
    func testInitScriptCannotBeBrokenOut() throws {
        let hostile = #"a"; window.pwned = 1; var x = "</script><script>window.pwned = 2</script> "#
        let sdkInit = SDKInit(userId: hostile, sessionId: validSession, locale: "id\"",
                              attachments: AttachmentFlags(photos: true, camera: false, files: true))
        let script = sdkInit.script(studioOrigin: "https://studio.sasana.ai")
        XCTAssertFalse(script.contains("</script>"))

        let context = try XCTUnwrap(JSContext())
        context.evaluateScript("var window = this; window.location = { origin: 'https://studio.sasana.ai' };")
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

    /// Review (Low): the script itself only sets the ids on the Studio origin.
    func testInitScriptChecksTheOrigin() throws {
        let sdkInit = SDKInit(userId: validUser, sessionId: validSession, locale: "en",
                              attachments: AttachmentFlags(photos: true, camera: false, files: true))
        for other in ["https://evil.example", "http://studio.sasana.ai", "null", "https://studio.sasana.ai.evil.example"] {
            let context = try XCTUnwrap(JSContext())
            context.evaluateScript("var window = this; window.location = { origin: '\(other)' };")
            context.evaluateScript(sdkInit.script(studioOrigin: "https://studio.sasana.ai"))
            XCTAssertNil(context.exception)
            XCTAssertEqual(context.evaluateScript("typeof window.__SASANA_SDK__").toString(), "undefined", other)
        }
        // A quote in the origin cannot break out either.
        let script = sdkInit.script(studioOrigin: "https://x'\"); alert(1); (\"")
        let context = try XCTUnwrap(JSContext())
        context.evaluateScript("var window = this; window.location = { origin: 'https://studio.sasana.ai' };")
        context.evaluateScript(script)
        XCTAssertNil(context.exception)
        XCTAssertEqual(context.evaluateScript("typeof window.__SASANA_SDK__").toString(), "undefined")
    }

    /// Review (Medium): logout before configure() must still forget the counters of every agent.
    func testWipeAllClearsCountersOfEveryAgent() throws {
        let suite = "test-wipe-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let a = DefaultChatStore(agentId: UUIDCheck.newV4(), environment: .dev, defaults: defaults)
        let b = DefaultChatStore(agentId: UUIDCheck.newV4(), environment: .production, defaults: defaults)
        a.unreadCount = 3; a.lastMessageId = "m1"; b.unreadCount = 1; b.lastMessageId = "m2"
        defaults.set("keep", forKey: "host.app.key")
        DefaultChatStore.wipeAll(defaults: defaults)
        XCTAssertEqual(a.unreadCount, 0); XCTAssertNil(a.lastMessageId)
        XCTAssertEqual(b.unreadCount, 0); XCTAssertNil(b.lastMessageId)
        XCTAssertEqual(defaults.string(forKey: "host.app.key"), "keep", "host app keys untouched")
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
        guard (try? store.loadIds()) != nil else {
            throw XCTSkip("Keychain is not available to this test runner (no host app entitlement).")
        }

        let wiped = expectation(description: "website data removed")
        WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(),
                                                 modifiedSince: .distantPast) { wiped.fulfill() }
        wait(for: [wiped], timeout: 10)

        XCTAssertEqual(try store.loadIds(), ids)
        XCTAssertEqual(DefaultChatStore(agentId: agent, environment: .dev).loadOrCreateIds().ids, ids)
        XCTAssertNotEqual(try DefaultChatStore(agentId: agent, environment: .production).loadIds(), ids,
                          "dev and production ids never mix")
    }
}
