@testable import SasanaChat
import UIKit
import XCTest

@MainActor
final class SasanaAPITests: XCTestCase {
    /// Review (Medium): present() before a successful configure() must not crash; it reports an error.
    func testPresentWithoutConfigureEmitsErrorInsteadOfCrashing() {
        XCTAssertNil(Sasana.currentSession, "these tests never configure the SDK")
        var events: [SasanaEvent] = []
        let sub = Sasana.onEvent { events.append($0) }
        defer { sub.cancel() }

        Sasana.configure(agentId: "not-a-uuid")
        Sasana.present()

        XCTAssertEqual(events.map(\.code), [SasanaErrorCode.invalidAgentId, SasanaErrorCode.notConfigured])
        XCTAssertNil(Sasana.currentSession)
    }

    /// Review round 2 (Low): a custom environment without a scheme or host must not trap in configure().
    func testInvalidCustomEnvironmentIsRejectedInsteadOfTrapping() {
        XCTAssertNil(SasanaEnvironment.custom(URL(string: "localhost:8787")!).originOrNil)
        XCTAssertNil(SasanaEnvironment.custom(URL(string: "/just/a/path")!).originOrNil)
        XCTAssertNotNil(SasanaEnvironment.custom(URL(string: "http://localhost:8787")!).originOrNil)
        XCTAssertNotNil(SasanaEnvironment.production.originOrNil)

        var events: [SasanaEvent] = []
        let sub = Sasana.onEvent { events.append($0) }
        defer { sub.cancel() }
        Sasana.configure(agentId: UUIDCheck.newV4(), environment: .custom(URL(string: "localhost:8787")!))
        XCTAssertEqual(events.map(\.code), [SasanaErrorCode.invalidEnvironment])
        XCTAssertNil(Sasana.currentSession, "no session is created")
    }

    /// Review (Low): makeLauncherView() must not leak its hosting controller.
    func testLauncherViewIsFreed() {
        weak var weakView: UIView?
        weak var weakHosting: UIViewController?
        autoreleasepool {
            let view = Sasana.makeLauncherView()
            weakView = view
            weakHosting = (view as? LauncherContainerView)?.hosting
            XCTAssertNotNil(weakHosting)
        }
        XCTAssertNil(weakView)
        XCTAssertNil(weakHosting)
    }
}

private extension SasanaEvent {
    var code: String? {
        if case .error(let code, _) = self { return code }
        return nil
    }
}
