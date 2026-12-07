package ai.sasana.chat

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File

/** Full-screen container for the shared chat WebView. Not exported. */
internal class SasanaChatActivity : ComponentActivity() {
    private var session: ChatSession? = null
    private var pendingCallback: ValueCallback<Array<Uri>>? = null
    private var pendingCameraUri: Uri? = null

    private val pickOne = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { deliver(it?.let { u -> arrayOf(u) }) }
    private val pickMany = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { deliver(it.toTypedArray()) }
    private val openOne = registerForActivityResult(ActivityResultContracts.OpenDocument()) { deliver(it?.let { u -> arrayOf(u) }) }
    private val openMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { deliver(it.toTypedArray()) }
    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        deliver(if (saved) pendingCameraUri?.let { arrayOf(it) } else null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = Sasana.session
        val host = session?.attach(this)
        if (session == null || host == null) {
            finish() // e.g. restored after process death before configure()
            return
        }
        this.session = session

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = FrameLayout(this)
        (host.webView.parent as? ViewGroup)?.removeView(host.webView)
        root.addView(host.webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Keep the page out from under the system bars and the composer above the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        host.fileChooser = { callback, params -> showFileChooser(callback, params) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
    }

    override fun onDestroy() {
        deliver(null)
        session?.detach(this, finishing = isFinishing)
        super.onDestroy()
    }

    private fun showFileChooser(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        deliver(null) // only one chooser at a time
        val flags = session?.attachmentFlags() ?: return false
        val options = FileChooserPlan.options(
            acceptTypes = params.acceptTypes?.toList().orEmpty(),
            captureEnabled = params.isCaptureEnabled,
            flags = flags,
            extensionToMime = { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) },
        )
        if (options.isEmpty()) return false
        pendingCallback = callback
        val multiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        if (options.size == 1) {
            launch(options[0], multiple)
        } else {
            val labels = options.map {
                when (it) {
                    ChooserOption.Photos -> getString(R.string.sasana_chat_attach_photos)
                    ChooserOption.Camera -> getString(R.string.sasana_chat_attach_camera)
                    is ChooserOption.Files -> getString(R.string.sasana_chat_attach_files)
                }
            }.toTypedArray()
            AlertDialog.Builder(this)
                .setItems(labels) { _, which -> launch(options[which], multiple) }
                .setOnCancelListener { deliver(null) }
                .show()
        }
        return true
    }

    private fun launch(option: ChooserOption, multiple: Boolean) {
        try {
            when (option) {
                ChooserOption.Photos -> {
                    val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    if (multiple) pickMany.launch(request) else pickOne.launch(request)
                }
                ChooserOption.Camera -> {
                    val dir = File(cacheDir, "sasana-chat").apply { mkdirs() }
                    // The previous capture has been sent or abandoned by now; the page reads a
                    // capture when it uploads it, so it is never deleted while still pickable.
                    runCatching { dir.listFiles()?.forEach { it.delete() } }
                    val file = File.createTempFile("photo-", ".jpg", dir)
                    val uri = FileProvider.getUriForFile(this, "$packageName.sasana.chat.files", file)
                    pendingCameraUri = uri
                    takePicture.launch(uri)
                }
                is ChooserOption.Files -> {
                    val types = option.mimeTypes.toTypedArray()
                    if (multiple) openMany.launch(types) else openOne.launch(types)
                }
            }
        } catch (e: Exception) {
            // No picker app, or the camera is not usable after all: never crash the host.
            deliver(null)
        }
    }

    private fun deliver(result: Array<Uri>?) {
        pendingCallback?.onReceiveValue(result)
        pendingCallback = null
        // The capture is not deleted here: the page reads the file when the user sends the
        // message, not when it is picked. Old captures go at the next capture and on reset().
        pendingCameraUri = null
    }
}

/** The SDK's own FileProvider class, so it never clashes with a host app's provider. */
internal class SasanaFileProvider : FileProvider()
