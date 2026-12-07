package ai.sasana.chat

import java.net.URI

/** Which Sasana Studio the SDK talks to. Defaults to [Production]. */
public sealed class SasanaEnvironment {
    public object Production : SasanaEnvironment()
    public object Dev : SasanaEnvironment()

    /**
     * Any other Studio origin, e.g. a local fixture server (`http://10.0.2.2:8787` from the emulator).
     * Only the scheme, host and port are used.
     */
    public data class Custom(val baseUrl: String) : SasanaEnvironment()

    /** The Studio origin, or null when a custom URL has no scheme or host. */
    internal val originOrNull: Origin?
        get() = when (this) {
            Production -> Origin("https", "studio.sasana.ai", null)
            Dev -> Origin("https", "studio-dev.sasana.ai", null)
            is Custom -> Origin.parse(baseUrl)
        }

    /** The Studio origin. The WebView only ever loads this origin. Valid once [configure] accepted it. */
    internal val origin: Origin
        get() = requireNotNull(originOrNull) { "Invalid custom Studio URL" }

    /** Storage key so ids from dev and production never mix. */
    internal val storageKey: String
        get() = when (this) {
            Production -> "prod"
            Dev -> "dev"
            is Custom -> "custom:$origin"
        }
}

/** A web origin (scheme, host, port), with default ports normalised away. */
internal class Origin(scheme: String, host: String, port: Int?) {
    val scheme: String = scheme.lowercase()
    val host: String = host.lowercase()
    val port: Int? = port?.takeIf { it > 0 && it != defaultPort(this.scheme) }

    override fun equals(other: Any?): Boolean =
        other is Origin && other.scheme == scheme && other.host == host && other.port == port

    override fun hashCode(): Int = (scheme.hashCode() * 31 + host.hashCode()) * 31 + (port ?: 0)

    /** `scheme://host[:port]`, also the origin rule format androidx.webkit expects. */
    override fun toString(): String = if (port != null) "$scheme://$host:$port" else "$scheme://$host"

    companion object {
        fun defaultPort(scheme: String): Int? = when (scheme) {
            "https" -> 443
            "http" -> 80
            else -> null
        }

        fun parse(url: String?): Origin? {
            if (url == null) return null
            val uri = try { URI(url.trim()) } catch (e: Exception) { return null }
            val scheme = uri.scheme ?: return null
            val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
            return Origin(scheme, host, uri.port.takeIf { it >= 0 })
        }
    }
}
