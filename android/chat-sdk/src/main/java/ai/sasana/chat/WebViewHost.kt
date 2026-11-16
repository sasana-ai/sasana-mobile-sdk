package ai.sasana.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Color
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.URLEncoder

/** The two WebView features the bridge needs; there is no fallback to `addJavascriptInterface`. */
internal object WebViewSupport {
    val required: List<String> = listOf(WebViewFeature.WEB_MESSAGE_LISTENER, WebViewFeature.DOCUMENT_START_SCRIPT)

    fun missing(isSupported: (String) -> Boolean): List<String> = required.filterNot(isSupported)

    /** False also when the device has no usable System WebView at all. */
    fun isSupported(): Boolean = try {
        missing { WebViewFeature.isFeatureSupported(it) }.isEmpty()
    } catch (e: Throwable) {
        false
    }
}

/**
 * Owns the chat `WebView`: the document-start script, the `sasanaHost` listener and the navigation
 * lock. It outlives the activity (the context wrapper is re-pointed on attach), so a dismissed chat
 * keeps its connection while the app is in the foreground (spec section 3).
 */
// RequiresFeature: the only constructor path is create(), which checks both features first.
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
internal class WebViewHost private constructor(
    val webView: WebView,
    val contextWrapper: MutableContextWrapper,
    private val studio: Origin,
    private val embedUrl: String,
    private val core: ChatCore,
    private var sdkInit: SdkInit,
) {
    var fileChooser: ((ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean)? = null
    var renderProcessGone: () -> Unit = {}
    private var scriptHandler: ScriptHandler? = null

    init {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()

        WebViewCompat.addWebMessageListener(webView, BRIDGE_OBJECT, setOf(studio.toString())) { _, message, sourceOrigin, isMainFrame, _ ->
            if (accepts(isMainFrame, Origin.parse(sourceOrigin.toString()), studio)) core.receive(message.data)
        }
        installInitScript()
        core.send = { deliver(it) }
    }

    fun load() {
        webView.loadUrl(embedUrl)
    }

    /** New ids or locale: the next document start sees them. Ids from `session` are already in the page; a locale change reloads. */
    fun update(newInit: SdkInit, reload: Boolean) {
        if (newInit == sdkInit) return
        sdkInit = newInit
        installInitScript()
        if (reload) webView.reload()
    }

    fun deliver(message: OutboundMessage) {
        webView.evaluateJavascript(message.deliveryScript(), null)
    }

    fun destroy() {
        scriptHandler?.remove()
        WebViewCompat.removeWebMessageListener(webView, BRIDGE_OBJECT)
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    private fun installInitScript() {
        scriptHandler?.remove()
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, sdkInit.script(), setOf(studio.toString()))
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            when (val d = UrlPolicy.decideNavigation(request.url?.toString(), request.isForMainFrame, studio)) {
                NavigationDecision.Allow -> false
                NavigationDecision.Cancel -> true
                is NavigationDecision.CancelAndRoute -> {
                    core.openThroughAllowList(d.route)
                    true
                }
            }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            // Belt and braces for main-frame loads that skip shouldOverrideUrlLoading (e.g. a form POST).
            val origin = Origin.parse(url)
            if (origin != null && origin.scheme in setOf("http", "https") && origin != studio) {
                view.stopLoading()
                core.openThroughAllowList(UrlPolicy.route(url))
                return
            }
            core.pageWillLoad()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            core.webViewDiscarded()
            renderProcessGone()
            return true // the host app survives; the SDK rebuilds the WebView
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            val handler = fileChooser
            if (handler == null || !handler(filePathCallback, fileChooserParams)) {
                filePathCallback.onReceiveValue(null)
            }
            return true
        }
    }

    companion object {
        const val BRIDGE_OBJECT: String = "sasanaHost"

        /** The bridge only accepts the Studio origin's main frame. */
        fun accepts(isMainFrame: Boolean, origin: Origin?, studio: Origin): Boolean = isMainFrame && origin == studio

        fun embedUrl(environment: SasanaEnvironment, agentId: String): String =
            "${environment.origin}/chat/$agentId/embed?sdk=android&sdkVersion=${URLEncoder.encode(SasanaVersion.SDK_VERSION, "UTF-8")}"

        /** Null when the WebView cannot run the bridge (`webview_unsupported`). */
        fun create(appContext: Context, agentId: String, environment: SasanaEnvironment, core: ChatCore, sdkInit: SdkInit): WebViewHost? {
            if (!WebViewSupport.isSupported()) return null
            val wrapper = MutableContextWrapper(appContext)
            val webView = try { WebView(wrapper) } catch (e: Throwable) { return null }
            return try {
                WebViewHost(webView, wrapper, environment.origin, embedUrl(environment, agentId), core, sdkInit)
            } catch (e: Throwable) {
                webView.destroy()
                null
            }
        }
    }
}
