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
