package ai.sasana.chat

import org.json.JSONObject
import java.util.Locale

/** What native says the page may offer for attachments (spec section 2). */
internal data class AttachmentFlags(val photos: Boolean, val camera: Boolean, val files: Boolean) {
    companion object {
        /**
         * `camera` is true only when opening the camera cannot crash the host: `CAMERA` is either
         * not declared in its manifest, or declared and granted. (Declared but not granted makes
         * `ACTION_IMAGE_CAPTURE` throw a SecurityException.)
         */
        fun cameraAllowed(cameraDeclared: Boolean, cameraGranted: Boolean): Boolean = !cameraDeclared || cameraGranted
    }
}

/** `window.__SASANA_SDK__`, injected at document start into the Studio origin only. */
internal data class SdkInit(
    val userId: String,
    val sessionId: String,
    val locale: String,
    val attachments: AttachmentFlags,
    val protocolVersion: Int = SasanaVersion.BRIDGE_PROTOCOL,
) {
    /**
     * Built with `JSONObject`, never by string concatenation of values, so nothing stored can break
     * out of the script. `JSONObject` escapes `"` and `/` (so `</script>` cannot appear), and the
     * line separators U+2028/U+2029 are escaped here too.
     */
    fun script(): String {
        val json = JSONObject()
            .put("userId", userId)
            .put("sessionId", sessionId)
            .put("locale", locale)
            .put(
                "attachments",
                JSONObject().put("photos", attachments.photos).put("camera", attachments.camera).put("files", attachments.files),
            )
            .put("protocol", protocolVersion)
            .toString()
            .replace(" ", "\\u2028")
            .replace(" ", "\\u2029")
        return "window.__SASANA_SDK__ = $json;"
    }
}

internal object LocaleResolver {
    private val supported = setOf("en", "id")

    /** An explicit `setLocale` wins. Otherwise the device language if the page supports it, else `en`. */
    fun resolve(explicit: String?, deviceLocales: List<Locale>): String {
        explicit?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.lowercase(Locale.ROOT) }
        for (locale in deviceLocales) {
            // Java still maps Indonesian to the legacy "in" code on older runtimes.
            val lang = when (val l = locale.language.lowercase(Locale.ROOT)) { "in" -> "id"; else -> l }
            if (lang in supported) return lang
        }
        return "en"
    }
}
