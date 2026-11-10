package ai.sasana.chat

/** One way to answer `<input type=file>`. */
internal sealed class ChooserOption {
    /** Android photo picker (no permission needed). */
    object Photos : ChooserOption() {
        override fun toString(): String = "Photos"
    }

    /** `ACTION_IMAGE_CAPTURE`, only when the host can use the camera. */
    object Camera : ChooserOption() {
        override fun toString(): String = "Camera"
    }

    /** Storage Access Framework document picker. */
    data class Files(val mimeTypes: List<String>) : ChooserOption()
}

/**
 * Turns the input's `accept` and `capture` plus what native allows into picker options. With one
 * option the SDK opens it directly; with several it asks the user; with none it cancels.
 */
internal object FileChooserPlan {
    fun options(
        acceptTypes: List<String>,
        captureEnabled: Boolean,
        flags: AttachmentFlags,
        extensionToMime: (String) -> String?,
    ): List<ChooserOption> {
        val entries = acceptTypes.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val any = entries.isEmpty() || entries.contains("*/*")
        val mimes = entries.mapNotNull { entry ->
            when {
                entry.startsWith(".") -> extensionToMime(entry.removePrefix("."))
                entry.contains('/') -> entry
                else -> null
            }
        }.distinct()
        val wantsImages = any || mimes.any { it.startsWith("image/") }

        if (captureEnabled && wantsImages && flags.camera) return listOf(ChooserOption.Camera)

        val options = mutableListOf<ChooserOption>()
        if (wantsImages && flags.photos) options += ChooserOption.Photos
        if (wantsImages && flags.camera) options += ChooserOption.Camera
        if (flags.files) {
            val fileMimes = if (any) listOf("*/*") else mimes.filterNot { it.startsWith("video/") }
            if (fileMimes.isNotEmpty() && (any || fileMimes.any { !it.startsWith("image/") } || !flags.photos)) {
                options += ChooserOption.Files(fileMimes)
            }
        }
        return options
    }
}
