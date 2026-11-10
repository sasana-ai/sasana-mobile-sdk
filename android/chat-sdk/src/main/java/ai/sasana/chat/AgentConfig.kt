package ai.sasana.chat

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** The parts of `GET /api/public/v2/ai-agents/:id` the SDK uses. */
internal data class AgentConfig(
    val id: String,
    val name: String?,
    val isEnabled: Boolean,
    val imageUrl: String?,
    val color: String?,
    val image: String?,
    /** Fails closed: an older core without the field means not allowed. */
    val mobileSdkEnabled: Boolean,
) {
    /** The launcher draws, and `present()` works, only for an enabled agent on a plan with the SDK. */
    val canShowChat: Boolean get() = isEnabled && mobileSdkEnabled

    val launcherImageUrl: String? get() = listOf(image, imageUrl).firstOrNull { !it.isNullOrEmpty() }

    fun toJson(): String = JSONObject()
        .put("id", id).put("name", name ?: JSONObject.NULL).put("isEnabled", isEnabled)
        .put("imageUrl", imageUrl ?: JSONObject.NULL).put("color", color ?: JSONObject.NULL)
        .put("image", image ?: JSONObject.NULL).put("mobileSdkEnabled", mobileSdkEnabled)
        .toString()

    companion object {
        val DISABLED: AgentConfig = AgentConfig("", null, false, null, null, null, false)

        /** Decodes core's envelope `{ data: {...}, message, statusCode }`. */
        fun decodeEnvelope(body: String): AgentConfig? {
            val root = try { JSONObject(body) } catch (e: Exception) { return null }
            val d = root.optJSONObject("data") ?: return null
            val id = d.opt("id") as? String ?: return null
            val appearance = d.optJSONObject("widgetAppearance")
            return AgentConfig(
                id = id,
                name = d.opt("name") as? String,
                isEnabled = d.opt("isEnabled") as? Boolean ?: false,
                imageUrl = d.opt("imageUrl") as? String,
                color = appearance?.opt("color") as? String,
                image = appearance?.opt("image") as? String,
                mobileSdkEnabled = d.opt("mobileSdkEnabled") as? Boolean ?: false,
            )
        }

        fun fromCache(json: String?): AgentConfig? {
            if (json == null) return null
            val o = try { JSONObject(json) } catch (e: Exception) { return null }
            return AgentConfig(
                id = o.optString("id"),
                name = o.opt("name") as? String,
                isEnabled = o.optBoolean("isEnabled"),
                imageUrl = o.opt("imageUrl") as? String,
                color = o.opt("color") as? String,
                image = o.opt("image") as? String,
                mobileSdkEnabled = o.optBoolean("mobileSdkEnabled"),
            )
        }
    }
}

/** Fetches the agent config and caches it, so the launcher draws before the WebView loads. */
internal class AgentConfigLoader(
    private val agentId: String,
    environment: SasanaEnvironment,
    private val prefs: SharedPreferences,
    private val executor: Executor = IO,
) {
    private val url = "${environment.origin}/api/public/v2/ai-agents/$agentId"
    private val cacheKey = "${environment.storageKey}|$agentId|config"
    private val main = Handler(Looper.getMainLooper())

    val cached: AgentConfig? get() = AgentConfig.fromCache(prefs.getString(cacheKey, null))

    /** Calls back on the main thread with the fresh config, or null if the request failed (cache untouched). */
    fun refresh(callback: (AgentConfig?) -> Unit) {
        executor.execute {
            val config = try { fetch() } catch (e: Exception) { null }
            if (config != null) prefs.edit().putString(cacheKey, config.toJson()).apply()
            main.post { callback(config) }
        }
    }

    private fun fetch(): AgentConfig? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/json")
            connection.instanceFollowRedirects = false
            return when (connection.responseCode) {
                200 -> AgentConfig.decodeEnvelope(connection.inputStream.bufferedReader().use { it.readText() })
                404 -> AgentConfig.DISABLED // deleted agent: show nothing
                else -> null
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        val IO: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "sasana-chat-config").apply { isDaemon = true } }
    }
}
