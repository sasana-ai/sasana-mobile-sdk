package ai.sasana.chat

/** Events the host app can listen to with [Sasana.onEvent]. */
public sealed class SasanaEvent {
    /** The chat page has loaded and is connected. */
    public data class Ready(val agentName: String?, val color: String?) : SasanaEvent()

    /** A human agent took over (`true`) or handed back (`false`). */
    public data class Handoff(val active: Boolean) : SasanaEvent()

    /** The user closed the chat with the page's close button. */
    public object Close : SasanaEvent() {
        override fun toString(): String = "Close"
    }

    /** Something went wrong. [code] is one of [SasanaErrorCode] or a code from the page. */
    public data class Error(val code: String, val message: String?) : SasanaEvent()
}

/** Error codes the SDK itself reports through [SasanaEvent.Error]. */
public object SasanaErrorCode {
    /** The agent's plan does not include the mobile SDK. The launcher is hidden and `present()` does nothing. */
    public const val PLAN_NOT_ALLOWED: String = "plan_not_allowed"

    /** A link or navigation used a scheme other than http, https, tel or mailto, and was dropped. */
    public const val URL_BLOCKED: String = "url_blocked"

    /** The page sent ids that are not canonical v4 uuids, or sent them before `ready`. They were ignored. */
    public const val INVALID_SESSION: String = "invalid_session"

    /** The device's System WebView lacks WEB_MESSAGE_LISTENER or DOCUMENT_START_SCRIPT (update it), or there is none. */
    public const val WEBVIEW_UNSUPPORTED: String = "webview_unsupported"

    /** The agent configuration could not be loaded and nothing is cached. */
    public const val CONFIG_UNAVAILABLE: String = "config_unavailable"

    /** `present()` was called before a successful `configure()`. Nothing is shown. */
    public const val NOT_CONFIGURED: String = "not_configured"

    /** `configure` got a custom environment whose URL has no scheme or host. */
    public const val INVALID_ENVIRONMENT: String = "invalid_environment"

    /** `configure` got an agent id that is not a uuid. */
    public const val INVALID_AGENT_ID: String = "invalid_agent_id"
}
