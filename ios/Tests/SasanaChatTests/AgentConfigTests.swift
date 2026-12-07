@testable import SasanaChat
import UIKit
import XCTest

final class AgentConfigTests: XCTestCase {
    func testDecodesCoreEnvelope() throws {
        let json = ##"{"data":{"id":"00000000-0000-4000-8000-000000000001","name":"Example Agent","greetingMessage":null,"isEnabled":true,"imageUrl":null,"widgetAppearance":{"color":"#226ED8","image":"https://x/y.png"},"mobileSdkEnabled":true},"message":"Success","statusCode":200}"##
        let c = try XCTUnwrap(AgentConfig.decode(envelope: Data(json.utf8)))
        XCTAssertEqual(c.name, "Example Agent")
        XCTAssertEqual(c.color, "#226ED8")
        XCTAssertTrue(c.canShowChat)
        XCTAssertEqual(c.launcherImageURL, URL(string: "https://x/y.png"))
    }

    /// Today's dev core has no `mobileSdkEnabled` yet: fail closed.
    func testMissingMobileSdkEnabledFailsClosed() throws {
        let json = ##"{"data":{"id":"x","isEnabled":true,"widgetAppearance":{"color":"#226ED8"}},"statusCode":200}"##
        let c = try XCTUnwrap(AgentConfig.decode(envelope: Data(json.utf8)))
        XCTAssertFalse(c.mobileSdkEnabled)
        XCTAssertFalse(c.canShowChat)
    }

    func testDisabledAgentShowsNothing() throws {
        let json = ##"{"data":{"id":"x","isEnabled":false,"mobileSdkEnabled":true}}"##
        XCTAssertFalse(try XCTUnwrap(AgentConfig.decode(envelope: Data(json.utf8))).canShowChat)
    }

    func testRejectsJunk() {
        XCTAssertNil(AgentConfig.decode(envelope: Data("[]".utf8)))
        XCTAssertNil(AgentConfig.decode(envelope: Data(#"{"message":"AI Agent not found","statusCode":404}"#.utf8)))
    }

    func testHexColors() {
        XCTAssertNotNil(UIColor(sasanaHex: "#226ED8"))
        XCTAssertNotNil(UIColor(sasanaHex: "fff"))
        XCTAssertNotNil(UIColor(sasanaHex: "#226ED8CC"))
        XCTAssertNil(UIColor(sasanaHex: "blue"))
        XCTAssertNil(UIColor(sasanaHex: "#12345"))
    }
}
