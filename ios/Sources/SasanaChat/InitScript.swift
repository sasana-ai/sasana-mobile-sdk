import Foundation

/// What native says the page may offer for attachments (spec section 2).
struct AttachmentFlags: Codable, Equatable {
    var photos: Bool
    var camera: Bool
    var files: Bool

    /// `camera` is true only when opening the camera cannot crash the host: its Info.plist has
    /// `NSCameraUsageDescription` (proved on device by the ops#249 spike: without it, Take Photo
    /// and any `capture` input abort the app).
    static func detect(infoDictionary: [String: Any]?) -> AttachmentFlags {
        let usage = infoDictionary?["NSCameraUsageDescription"] as? String
        let camera = !(usage?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        return AttachmentFlags(photos: true, camera: camera, files: true)
    }
}

/// `window.__SASANA_SDK__`, injected at document start into the Studio main frame only.
struct SDKInit: Encodable, Equatable {
    var userId: String
    var sessionId: String
    var locale: String
    var attachments: AttachmentFlags
    var protocolVersion: Int = SasanaVersion.bridgeProtocol

    enum CodingKeys: String, CodingKey {
        case userId, sessionId, locale, attachments
        case protocolVersion = "protocol"
    }

    /// Built with `JSONEncoder`, never by string concatenation of values, so nothing stored can
    /// break out of the script. `JSONEncoder` also escapes `/`, so `</script>` cannot appear.
    /// The assignment only runs when the document's origin is the Studio origin, so the ids stay
    /// out of any other main-frame document even without the navigation lock.
    func script(studioOrigin: String) -> String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let data = (try? encoder.encode(self)) ?? Data("{}".utf8)
        let json = String(data: data, encoding: .utf8) ?? "{}"
        let origin = (try? encoder.encode([studioOrigin]))
            .flatMap { String(data: $0, encoding: .utf8) }
            .map { String($0.dropFirst().dropLast()) } ?? "\"\""
        return "if (window.location.origin === \(origin)) { window.__SASANA_SDK__ = \(json); }"
    }
}

enum LocaleResolver {
    static let supported: Set<String> = ["en", "id"]

    /// An explicit `setLocale` wins. Otherwise the first preferred language the page supports,
    /// falling back to `en`.
    static func resolve(explicit: String?, preferredLanguages: [String] = Locale.preferredLanguages) -> String {
        if let explicit = explicit?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
            return explicit.lowercased()
        }
        for tag in preferredLanguages {
            let primary = tag.split(whereSeparator: { $0 == "-" || $0 == "_" }).first.map(String.init)?.lowercased() ?? ""
            if supported.contains(primary) { return primary }
        }
        return "en"
    }
}
