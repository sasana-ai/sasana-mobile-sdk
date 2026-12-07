import Foundation

/// The parts of `GET /api/public/v2/ai-agents/:id` the SDK uses.
struct AgentConfig: Codable, Equatable {
    var id: String
    var name: String?
    var isEnabled: Bool
    var imageUrl: String?
    var color: String?
    var image: String?
    /// Fails closed: an older core without the field means not allowed.
    var mobileSdkEnabled: Bool

    /// The launcher draws, and `present()` works, only for an enabled agent on a plan with the SDK.
    var canShowChat: Bool { isEnabled && mobileSdkEnabled }

    var launcherImageURL: URL? {
        [image, imageUrl].compactMap { $0 }.first(where: { !$0.isEmpty }).flatMap(URL.init(string:))
    }

    /// Decodes core's envelope `{ data: {...}, message, statusCode }`.
    static func decode(envelope data: Data) -> AgentConfig? {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let d = root["data"] as? [String: Any],
              let id = d["id"] as? String else { return nil }
        let appearance = d["widgetAppearance"] as? [String: Any]
        return AgentConfig(
            id: id,
            name: d["name"] as? String,
            isEnabled: (d["isEnabled"] as? Bool) ?? false,
            imageUrl: d["imageUrl"] as? String,
            color: appearance?["color"] as? String,
            image: appearance?["image"] as? String,
            mobileSdkEnabled: (d["mobileSdkEnabled"] as? Bool) ?? false
        )
    }
}

/// Fetches the agent config and caches it, so the launcher draws before the WebView loads.
final class AgentConfigLoader {
    private let url: URL
    private let cacheKey: String
    private let defaults: UserDefaults
    private let session: URLSession

    init(agentId: String, environment: SasanaEnvironment, defaults: UserDefaults = .standard, session: URLSession = .shared) {
        self.url = environment.baseURL.appendingPathComponent("api/public/v2/ai-agents/\(agentId)")
        self.cacheKey = "ai.sasana.chat|\(environment.storageKey)|\(agentId)|config"
        self.defaults = defaults
        self.session = session
    }

    var cached: AgentConfig? {
        guard let data = defaults.data(forKey: cacheKey) else { return nil }
        return try? JSONDecoder().decode(AgentConfig.self, from: data)
    }

    /// Calls back on the main queue with the fresh config, or nil if the request failed (the
    /// cache is then left as it was).
    func refresh(completion: @escaping (AgentConfig?) -> Void) {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        session.dataTask(with: request) { [cacheKey, defaults] data, response, _ in
            var config: AgentConfig?
            if let data = data, let http = response as? HTTPURLResponse {
                if http.statusCode == 200 {
                    config = AgentConfig.decode(envelope: data)
                } else if http.statusCode == 404 {
                    // Deleted agent: cache it as disabled so nothing is shown.
                    config = AgentConfig(id: "", name: nil, isEnabled: false, imageUrl: nil, color: nil, image: nil, mobileSdkEnabled: false)
                }
            }
            if let config = config, let encoded = try? JSONEncoder().encode(config) {
                defaults.set(encoded, forKey: cacheKey)
            }
            DispatchQueue.main.async { completion(config) }
        }.resume()
    }
}
