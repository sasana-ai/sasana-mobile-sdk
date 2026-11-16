import Foundation

/// Events the host app can listen to with `Sasana.onEvent`.
public enum SasanaEvent: Equatable {
    /// The chat page has loaded and is connected.
    case ready(agentName: String?, color: String?)
    /// A human agent took over (`true`) or handed back (`false`).
    case handoff(active: Bool)
    /// The user closed the chat with the page's close button.
    case close
    /// Something went wrong. `code` is one of `SasanaErrorCode` or a code from the page.
    case error(code: String, message: String?)
}

/// Error codes the SDK itself reports through `SasanaEvent.error`.
public enum SasanaErrorCode {
    /// The agent's plan does not include the mobile SDK. The launcher is hidden and `present()` does nothing.
    public static let planNotAllowed = "plan_not_allowed"
    /// A link or navigation used a scheme other than http, https, tel or mailto, and was dropped.
    public static let urlBlocked = "url_blocked"
    /// The page sent ids that are not canonical v4 uuids, or sent them before `ready`. They were ignored.
    public static let invalidSession = "invalid_session"
    /// The agent configuration could not be loaded and nothing is cached.
    public static let configUnavailable = "config_unavailable"
    /// `present()` was called before a successful `configure()`. Nothing is shown.
    public static let notConfigured = "not_configured"
    /// `configure` got a custom environment whose URL has no scheme or host.
    public static let invalidEnvironment = "invalid_environment"
    /// `configure` got an agent id that is not a uuid.
    public static let invalidAgentId = "invalid_agent_id"
}
