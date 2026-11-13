import Foundation

/// Which Sasana Studio the SDK talks to. Defaults to `.production`.
public enum SasanaEnvironment: Equatable {
    case production
    case dev
    /// Any other Studio origin, e.g. a local fixture server (`http://localhost:8787`).
    /// Only the scheme, host and port of the URL are used.
    case custom(URL)

    /// The Studio base URL. The WebView only ever loads this origin.
    public var baseURL: URL {
        switch self {
        case .production: return URL(string: "https://studio.sasana.ai")!
        case .dev: return URL(string: "https://studio-dev.sasana.ai")!
        case .custom(let url):
            var c = URLComponents()
            c.scheme = url.scheme
            c.host = url.host
            c.port = url.port
            return c.url ?? url
        }
    }

    /// nil when a custom URL has no scheme or host.
    var originOrNil: Origin? { Origin(url: baseURL) }

    /// The Studio origin. Valid once `configure` accepted this environment.
    var origin: Origin { originOrNil! }

    /// Storage key so ids from dev and production never mix.
    var storageKey: String {
        switch self {
        case .production: return "prod"
        case .dev: return "dev"
        case .custom: return "custom:" + origin.description
        }
    }
}

/// A web origin (scheme, host, port), with default ports normalised away.
struct Origin: Equatable, CustomStringConvertible {
    let scheme: String
    let host: String
    let port: Int?

    init(scheme: String, host: String, port: Int?) {
        let s = scheme.lowercased()
        self.scheme = s
        self.host = host.lowercased()
        if let port = port, port != 0, port != Origin.defaultPort(for: s) {
            self.port = port
        } else {
            self.port = nil
        }
    }

    init?(url: URL) {
        guard let scheme = url.scheme, let host = url.host, !host.isEmpty else { return nil }
        self.init(scheme: scheme, host: host, port: url.port)
    }

    static func defaultPort(for scheme: String) -> Int? {
        switch scheme {
        case "https": return 443
        case "http": return 80
        default: return nil
        }
    }

    var description: String {
        port.map { "\(scheme)://\(host):\($0)" } ?? "\(scheme)://\(host)"
    }
}
