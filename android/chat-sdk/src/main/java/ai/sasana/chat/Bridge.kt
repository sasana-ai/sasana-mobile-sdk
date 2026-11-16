package ai.sasana.chat

import org.json.JSONObject

/** Page → native messages of bridge protocol v1 (spec section 2). */
internal sealed class InboundMessage {
    data class Ready(val agentName: String?, val color: String?) : InboundMessage()

    /** Raw values; validated by [ChatCore] before anything is stored. */
    data class Session(val userId: String?, val sessionId: String?) : InboundMessage()
    data class Message(val id: String, val role: String, val followup: Boolean) : InboundMessage()
    data class Handoff(val active: Boolean) : InboundMessage()
    data class OpenUrl(val url: String) : InboundMessage()
    object Close : InboundMessage()
    data class Error(val code: String, val message: String?) : InboundMessage()
    data class Missed(val count: Int, val lastMessageId: String?) : InboundMessage()

    companion object {
        /**
         * Parses `window.sasanaHost.postMessage(JSON.stringify(msg))` data. Returns null for anything
         * that is not a well-formed v1 message of a known type, so unknown types are ignored.
         */
        fun parse(data: String?): InboundMessage? {
            if (data == null) return null
            val obj = try { JSONObject(data) } catch (e: Exception) { return null }
            val v = obj.opt("v")
            if (!(v is Int || v is Long) || (v as Number).toLong() != SasanaVersion.BRIDGE_PROTOCOL.toLong()) return null
            val type = obj.opt("type") as? String ?: return null
            val payload = obj.optJSONObject("payload") ?: JSONObject()

            return when (type) {
                "ready" -> Ready(payload.stringOrNull("agentName"), payload.stringOrNull("color"))
                "session" -> Session(payload.stringOrNull("userId"), payload.stringOrNull("sessionId"))
                "message" -> {
                    val id = payload.idOrNull("id")?.takeIf { it.isNotEmpty() } ?: return null
                    Message(id, payload.stringOrNull("role") ?: "agent", payload.opt("followup") as? Boolean ?: false)
                }
                "handoff" -> Handoff(payload.opt("active") as? Boolean ?: return null)
                "openUrl" -> OpenUrl(payload.stringOrNull("url") ?: return null)
                "close" -> Close
                "error" -> Error(payload.stringOrNull("code") ?: "unknown", payload.stringOrNull("message"))
                "missed" -> {
                    val count = payload.opt("count")
                    if (!(count is Int || count is Long)) return null
                    Missed((count as Number).toInt().coerceAtLeast(0), payload.idOrNull("lastMessageId"))
                }
                else -> null
            }
        }

        private fun JSONObject.stringOrNull(key: String): String? = opt(key) as? String

        /** Message ids may be strings or numbers in the page's history API. */
        private fun JSONObject.idOrNull(key: String): String? = when (val value = opt(key)) {
            is String -> value
            is Int, is Long -> value.toString()
            else -> null
        }
    }
}

/** Native → page messages of bridge protocol v1. */
internal sealed class OutboundMessage {
    data class Visibility(val visible: Boolean) : OutboundMessage()
    data class Resume(val lastSeenMessageId: String?) : OutboundMessage()
    data class ResetSession(val sessionId: String) : OutboundMessage()

    val type: String
        get() = when (this) {
            is Visibility -> "visibility"
            is Resume -> "resume"
            is ResetSession -> "resetSession"
        }

    fun toJson(): String {
        val payload = JSONObject()
        when (this) {
            is Visibility -> payload.put("visible", visible)
            is Resume -> payload.put("lastSeenMessageId", lastSeenMessageId ?: JSONObject.NULL)
            is ResetSession -> payload.put("sessionId", sessionId)
        }
        return JSONObject()
            .put("v", SasanaVersion.BRIDGE_PROTOCOL)
            .put("type", type)
            .put("payload", payload)
            .toString()
    }

    /** The script that delivers this message to the page (`evaluateJavascript`, main frame only). */
    fun deliveryScript(): String =
        "window.SasanaBridge && typeof window.SasanaBridge.receive === 'function' && window.SasanaBridge.receive(${toJson()});"
}
