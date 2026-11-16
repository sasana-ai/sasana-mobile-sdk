@testable import SasanaChat
import XCTest

final class BridgeMessageTests: XCTestCase {
    func testParsesObjectBodies() {
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "ready", "payload": ["agentName": "A", "color": "#fff"]]),
                       .ready(agentName: "A", color: "#fff"))
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "close", "payload": [:]]), .close)
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "handoff", "payload": ["active": true]]), .handoff(active: true))
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "message", "payload": ["id": 42, "role": "agent", "followup": false]]),
                       .message(id: "42", role: "agent", followup: false))
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "missed", "payload": ["count": 3, "lastMessageId": "m9"]]),
                       .missed(count: 3, lastMessageId: "m9"))
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "openUrl", "payload": ["url": "tel:1"]]), .openUrl("tel:1"))
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "error", "payload": ["code": "network", "message": "x"]]),
                       .error(code: "network", message: "x"))
    }

    func testParsesJSONStringBodies() {
        XCTAssertEqual(InboundMessage.parse(#"{"v":1,"type":"session","payload":{"userId":"u","sessionId":"s"}}"#),
                       .session(userId: "u", sessionId: "s"))
    }

    func testIgnoresUnknownTypesOtherVersionsAndJunk() {
        XCTAssertNil(InboundMessage.parse(["v": 1, "type": "identify", "payload": ["token": "t"]]))
        XCTAssertNil(InboundMessage.parse(["v": 1, "type": "somethingNew", "payload": [:]]))
        XCTAssertNil(InboundMessage.parse(["v": 2, "type": "close", "payload": [:]]))
        XCTAssertNil(InboundMessage.parse(["v": true, "type": "close"]))
        XCTAssertNil(InboundMessage.parse(["v": "1", "type": "close"]))
        XCTAssertNil(InboundMessage.parse(["type": "close"]))
        XCTAssertNil(InboundMessage.parse("not json"))
        XCTAssertNil(InboundMessage.parse(42))
        XCTAssertNil(InboundMessage.parse(["v": 1, "type": "handoff", "payload": ["active": 1]]))
    }

    func testSessionWithWrongTypesStillReachesValidation() {
        XCTAssertEqual(InboundMessage.parse(["v": 1, "type": "session", "payload": ["userId": 5]]),
                       .session(userId: nil, sessionId: nil))
    }

    func testOutboundJSON() throws {
        func decode(_ m: OutboundMessage) throws -> [String: Any] {
            try XCTUnwrap(JSONSerialization.jsonObject(with: Data(m.json.utf8)) as? [String: Any])
        }
        let resume = try decode(.resume(lastSeenMessageId: nil))
        XCTAssertEqual(resume["v"] as? Int, 1)
        XCTAssertEqual(resume["type"] as? String, "resume")
        XCTAssertTrue((resume["payload"] as? [String: Any])?["lastSeenMessageId"] is NSNull)
        let vis = try decode(.visibility(visible: false))
        XCTAssertEqual((vis["payload"] as? [String: Any])?["visible"] as? Bool, false)
        let reset = try decode(.resetSession(sessionId: validSession))
        XCTAssertEqual((reset["payload"] as? [String: Any])?["sessionId"] as? String, validSession)
    }
}
