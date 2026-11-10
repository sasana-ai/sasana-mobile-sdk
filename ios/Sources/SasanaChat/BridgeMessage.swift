import Foundation

/// Page → native messages of bridge protocol v1 (spec section 2).
enum InboundMessage: Equatable {
    case ready(agentName: String?, color: String?)
    /// Raw values; validated by `ChatCore` before anything is stored.
    case session(userId: String?, sessionId: String?)
    case message(id: String, role: String, followup: Bool)
    case handoff(active: Bool)
    case openUrl(String)
    case close
    case error(code: String, message: String?)
    case missed(count: Int, lastMessageId: String?)

    /// Parses a message body: a JSON string (Android style) or an already-decoded object
    /// (what `WKScriptMessage.body` gives for a JS object). Returns nil for anything that is not a
    /// well-formed v1 message of a known type, so unknown types are ignored.
    static func parse(_ body: Any) -> InboundMessage? {
        let object: Any
        if let string = body as? String {
            guard let data = string.data(using: .utf8),
                  let decoded = try? JSONSerialization.jsonObject(with: data) else { return nil }
            object = decoded
        } else {
            object = body
        }
        guard let dict = object as? [String: Any],
              let v = dict["v"] as? NSNumber, !isBool(v), v.intValue == SasanaVersion.bridgeProtocol,
              v.doubleValue == Double(SasanaVersion.bridgeProtocol),
              let type = dict["type"] as? String else { return nil }
        let payload = dict["payload"] as? [String: Any] ?? [:]

        switch type {
        case "ready":
            return .ready(agentName: payload["agentName"] as? String, color: payload["color"] as? String)
        case "session":
            return .session(userId: payload["userId"] as? String, sessionId: payload["sessionId"] as? String)
        case "message":
            guard let id = string(payload["id"]), !id.isEmpty else { return nil }
            let role = payload["role"] as? String ?? "agent"
            return .message(id: id, role: role, followup: bool(payload["followup"]) ?? false)
        case "handoff":
            guard let active = bool(payload["active"]) else { return nil }
            return .handoff(active: active)
        case "openUrl":
            guard let url = payload["url"] as? String else { return nil }
            return .openUrl(url)
        case "close":
            return .close
        case "error":
            return .error(code: payload["code"] as? String ?? "unknown", message: payload["message"] as? String)
        case "missed":
            guard let n = payload["count"] as? NSNumber, !isBool(n) else { return nil }
            return .missed(count: max(0, n.intValue), lastMessageId: string(payload["lastMessageId"]))
        default:
            return nil
        }
    }

    /// Message ids may be strings or numbers in the page's history API.
    private static func string(_ value: Any?) -> String? {
        if let s = value as? String { return s }
        if let n = value as? NSNumber, !isBool(n) { return n.stringValue }
        return nil
    }

    private static func bool(_ value: Any?) -> Bool? {
        guard let n = value as? NSNumber, isBool(n) else { return nil }
        return n.boolValue
    }

    private static func isBool(_ n: NSNumber) -> Bool {
        CFGetTypeID(n) == CFBooleanGetTypeID()
    }
}

/// Native → page messages of bridge protocol v1.
enum OutboundMessage: Equatable {
    case visibility(visible: Bool)
    case resume(lastSeenMessageId: String?)
    case resetSession(sessionId: String)

    var type: String {
        switch self {
        case .visibility: return "visibility"
        case .resume: return "resume"
        case .resetSession: return "resetSession"
        }
    }

    var payload: [String: Any] {
        switch self {
        case .visibility(let visible): return ["visible": visible]
        case .resume(let id): return ["lastSeenMessageId": id ?? NSNull()]
        case .resetSession(let id): return ["sessionId": id]
        }
    }

    /// `{"v":1,"type":…,"payload":…}` as JSON.
    var json: String {
        let object: [String: Any] = ["v": SasanaVersion.bridgeProtocol, "type": type, "payload": payload]
        let data = try! JSONSerialization.data(withJSONObject: object, options: [.sortedKeys])
        return String(data: data, encoding: .utf8)!
    }

    /// The script that delivers this message to the page (main frame only, via `evaluateJavaScript`).
    var deliveryScript: String {
        "window.SasanaBridge && typeof window.SasanaBridge.receive === 'function' && window.SasanaBridge.receive(\(json));"
    }
}
