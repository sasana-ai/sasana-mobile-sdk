package ai.sasana.chat

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.SharedPreferences
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Sasana chat. Minimum integration:
 *
 * ```
 * Sasana.configure(context, agentId = "…")
 * Sasana.present(activity)
 * ```
 *
 * Call everything from the main thread.
 */
public object Sasana {
    internal var session: ChatSession? = null
        private set
    private val eventListeners = LinkedHashMap<Any, (SasanaEvent) -> Unit>()
    private val unreadListeners = LinkedHashMap<Any, (Int) -> Unit>()
    internal val launcherListeners = LinkedHashMap<Any, () -> Unit>()
    private var explicitLocale: String? = null

    /** Set by [SasanaInitProvider] at app start and by [configure], so [reset] works before configure. */
    internal var appContext: Context? = null

    /** The SDK's preferences, if any context is known. Replaced in tests. */
    internal var prefsProvider: () -> SharedPreferences? = {
        appContext?.getSharedPreferences(PrefsChatStore.PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Sets the agent and environment. Fetches the agent's config (cached), so a launcher can draw
     * before the chat is opened. Nothing else happens until [present].
     */
    @JvmStatic
    @JvmOverloads
    public fun configure(context: Context, agentId: String, environment: SasanaEnvironment = SasanaEnvironment.Production) {
        val id = agentId.trim().lowercase(Locale.ROOT)
        if (!UuidCheck.isUuid(id)) {
            emit(SasanaEvent.Error(SasanaErrorCode.INVALID_AGENT_ID, "configure() needs the agent's uuid."))
            return
        }
        if (environment.originOrNull == null) {
            emit(SasanaEvent.Error(SasanaErrorCode.INVALID_ENVIRONMENT, "The custom Studio URL needs a scheme and a host, e.g. http://10.0.2.2:8787."))
            return
        }
        val current = session
        if (current != null && current.agentId == id && current.environment == environment) {
            current.refreshConfig()
            return
        }
        current?.tearDown()
        val app = context.applicationContext as Application
        appContext = app
        session = ChatSession(app, id, environment, explicitLocale).also { it.refreshConfig() }
    }

    /** Opens the chat full screen. Uses the current foreground activity unless one is passed. */
    @JvmStatic
    @JvmOverloads
    public fun present(activity: Activity? = null) {
        val s = session
        if (s == null) {
            // Never crash the host: a bad agent id in configure() leaves no session.
            emit(SasanaEvent.Error(SasanaErrorCode.NOT_CONFIGURED, "Call Sasana.configure() with a valid agent id before Sasana.present()."))
            return
        }
        s.present(activity)
    }

    /** Closes the chat. The conversation stays connected while the app is in the foreground. */
    @JvmStatic
    public fun dismiss() {
        session?.dismiss()
    }

    /** Overrides the device language (`"en"`, `"id"`). `null` goes back to the device language. */
    @JvmStatic
    public fun setLocale(locale: String?) {
        explicitLocale = locale
        session?.setLocale(locale)
    }

    /** On logout: a new anonymous user and conversation, and the badge back to 0. */
    @JvmStatic
    public fun reset() {
        // Works before configure() too, so the next user never sees the previous user's conversation.
        prefsProvider()?.let { PrefsChatStore.wipeAll(it) }
        session?.reset()
    }

    /** Unread agent replies received while the chat was closed. */
    @JvmStatic
    public val unreadCount: Int get() = session?.core?.unreadCount ?: 0

    @JvmStatic
    public fun onUnreadCountChange(listener: (Int) -> Unit): SasanaSubscription {
        val key = Any()
        unreadListeners[key] = listener
        listener(unreadCount)
        return SasanaSubscription { unreadListeners.remove(key) }
    }

    @JvmStatic
    public fun onEvent(listener: (SasanaEvent) -> Unit): SasanaSubscription {
        val key = Any()
        eventListeners[key] = listener
        return SasanaSubscription { eventListeners.remove(key) }
    }

    internal fun emit(event: SasanaEvent) {
        eventListeners.values.toList().forEach { it(event) }
    }

    internal fun notifyUnread(count: Int) {
        unreadListeners.values.toList().forEach { it(count) }
        notifyLauncher()
    }

    internal fun notifyLauncher() {
        launcherListeners.values.toList().forEach { it() }
    }
}

/** Returned by the listener registrations. Call [cancel] to stop listening. */
public class SasanaSubscription internal constructor(private var onCancel: (() -> Unit)?) {
    public fun cancel() {
        onCancel?.invoke()
        onCancel = null
    }
}

/** How long a requested chat activity blocks another present() before it is assumed lost. */
private const val LAUNCH_GUARD_MS = 2_000L

/** A `present()` that is waiting for the first agent config. */
private class PendingPresent(val activity: WeakReference<Activity>?)

/** One configured agent: config, native state, and the lazily created WebView. */
internal class ChatSession(
    private val app: Application,
    val agentId: String,
    val environment: SasanaEnvironment,
    private var locale: String?,
) {
    private val prefs = app.getSharedPreferences(PrefsChatStore.PREFS_NAME, Context.MODE_PRIVATE)
    val core = ChatCore(PrefsChatStore(prefs, agentId, environment))
    private val configLoader = AgentConfigLoader(agentId, environment, prefs)
    private val main = Handler(Looper.getMainLooper())
    var config: AgentConfig? = configLoader.cached
        private set
    private var host: WebViewHost? = null
    private var chatActivity: WeakReference<SasanaChatActivity>? = null
    private var topActivity: WeakReference<Activity>? = null

    /**
     * The real process foreground signal. Counting started activities would call this when the
     * chat activity itself opens, which is not a return from the background. Adding the observer
     * while the process is already started calls `onStart` once, which is a no-op before `ready`.
     */
    private val processObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            core.appWillEnterForeground()
        }
    }
    /** A `present()` waiting for the first config. Holds the activity it was called with, if any. */
    private var pendingPresent: PendingPresent? = null
    /** Set when the chat activity was requested and not yet created: a double tap must not start two. */
    private var launchRequestedAt = 0L
    /** True while a config fetch is in flight, so a `present()` never starts a second one. */
    private var configRequestInFlight = false

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) { topActivity = WeakReference(activity) }
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private val memory = object : ComponentCallbacks2 {
        @Suppress("DEPRECATION")
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && chatActivity?.get() == null) discardWebView()
        }
        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
            if (chatActivity?.get() == null) discardWebView()
        }
    }

    init {
        app.registerActivityLifecycleCallbacks(lifecycle)
        app.registerComponentCallbacks(memory)
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        wireCore()
        Sasana.notifyUnread(core.unreadCount)
    }

    fun tearDown() {
        app.unregisterActivityLifecycleCallbacks(lifecycle)
        app.unregisterComponentCallbacks(memory)
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
        chatActivity?.get()?.finish()
        discardWebView()
    }

    // Config

    fun refreshConfig() {
        if (configRequestInFlight) return // a pending present is served by the request already running
        configRequestInFlight = true
        configLoader.refresh { fresh ->
            configRequestInFlight = false
            if (Sasana.session !== this) return@refresh
            if (fresh != null) {
                val wasAllowed = config?.mobileSdkEnabled
                config = fresh
                Sasana.notifyLauncher()
                if (fresh.isEnabled && !fresh.mobileSdkEnabled && wasAllowed != false) {
                    Sasana.emit(SasanaEvent.Error(SasanaErrorCode.PLAN_NOT_ALLOWED, "This agent's plan does not include the mobile SDK."))
                }
            }
            pendingPresent?.let { waiting ->
                val activity = waiting.activity?.get()
                pendingPresent = null
                if (config == null) {
                    Sasana.emit(SasanaEvent.Error(SasanaErrorCode.CONFIG_UNAVAILABLE, "Could not load the agent configuration."))
                } else {
                    present(activity)
                }
            }
        }
    }

    // Present / dismiss

    fun present(activity: Activity?) {
        val config = config
        if (config == null) {
            // First launch, nothing cached yet. refreshConfig() reuses the request configure() started.
            pendingPresent = PendingPresent(activity?.let { WeakReference(it) })
            refreshConfig()
            return
        }
        if (!config.isEnabled) return
        if (!config.mobileSdkEnabled) {
            Sasana.emit(SasanaEvent.Error(SasanaErrorCode.PLAN_NOT_ALLOWED, "This agent's plan does not include the mobile SDK."))
            return
        }
        if (chatActivity?.get() != null) return
        if (SystemClock.uptimeMillis() - launchRequestedAt < LAUNCH_GUARD_MS) return
        if (ensureWebView() == null) {
            Sasana.emit(SasanaEvent.Error(SasanaErrorCode.WEBVIEW_UNSUPPORTED, "Update Android System WebView to use the chat."))
            return
        }
        val from = activity ?: topActivity?.get()
        val intent = Intent(app, SasanaChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        launchRequestedAt = SystemClock.uptimeMillis()
        if (from != null) from.startActivity(intent) else app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun dismiss() {
        chatActivity?.get()?.finish()
    }

    /** Called by the activity in onCreate. */
    fun attach(activity: SasanaChatActivity): WebViewHost? {
        launchRequestedAt = 0L
        // Another chat activity already holds the WebView: this one is a duplicate and finishes.
        chatActivity?.get()?.let { if (it !== activity && !it.isFinishing) return null }
        val host = ensureWebView() ?: return null
        chatActivity = WeakReference(activity)
        host.contextWrapper.baseContext = activity
        core.setVisible(true)
        return host
    }

    /** Called by the activity in onDestroy. */
    fun detach(activity: SasanaChatActivity, finishing: Boolean) {
        if (chatActivity?.get() !== activity) return
        chatActivity = null
        host?.let { h ->
            (h.webView.parent as? android.view.ViewGroup)?.removeView(h.webView)
            h.contextWrapper.baseContext = app
            h.fileChooser = null
        }
        if (finishing) core.setVisible(false)
    }

    // Locale / reset

    fun setLocale(locale: String?) {
        this.locale = locale
        host?.update(makeInit(), reload = true)
    }

    fun reset() {
        core.reset() // tells a live page, then makes new ids
        chatActivity?.get()?.finish()
        discardWebView() // rebuilt with the new user on the next present()
        clearCameraCaptures()
    }

    /** Camera captures the SDK wrote, including any left by a killed process. */
    private fun clearCameraCaptures() {
        runCatching { java.io.File(app.cacheDir, "sasana-chat").listFiles()?.forEach { it.delete() } }
    }

    // WebView

    private fun ensureWebView(): WebViewHost? {
        host?.let { return it }
        val created = WebViewHost.create(app, agentId, environment, core, makeInit()) ?: return null
        created.renderProcessGone = {
            main.post {
                val visible = chatActivity?.get()
                discardWebView()
                visible?.finish() // the next present() rebuilds it
            }
        }
        host = created
        created.load()
        return created
    }

    private fun discardWebView() {
        host?.destroy()
        host = null
        core.webViewDiscarded()
    }

    fun attachmentFlags(): AttachmentFlags {
        val declared = try {
            val info = if (Build.VERSION.SDK_INT >= 33) {
                app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            } else {
                @Suppress("DEPRECATION")
                app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            }
            info.requestedPermissions?.contains(Manifest.permission.CAMERA) == true
        } catch (e: Exception) {
            true // unknown: assume declared, so only a grant enables the camera
        }
        val granted = ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        return AttachmentFlags(photos = true, camera = AttachmentFlags.cameraAllowed(declared, granted), files = true)
    }

    fun makeInit(): SdkInit {
        val locales = ConfigurationCompat.getLocales(app.resources.configuration)
        val list = (0 until locales.size()).mapNotNull { locales[it] }
        return SdkInit(
            userId = core.ids.userId,
            sessionId = core.ids.sessionId,
            locale = LocaleResolver.resolve(locale, list),
            attachments = attachmentFlags(),
        )
    }

    private fun wireCore() {
        core.emit = { Sasana.emit(it) }
        core.unreadChanged = { Sasana.notifyUnread(it) }
        core.idsChanged = { host?.update(makeInit(), reload = false) }
        core.closeRequested = { dismiss() }
        core.open = { route -> open(route) }
    }

    private fun open(route: UrlRoute) {
        val context: Context = chatActivity?.get() ?: topActivity?.get() ?: app
        val newTask = context !is Activity
        try {
            when (route) {
                is UrlRoute.Browser -> {
                    val intent = CustomTabsIntent.Builder().setShowTitle(true).build()
                    if (newTask) intent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        intent.launchUrl(context, Uri.parse(route.url))
                    } catch (e: ActivityNotFoundException) {
                        start(context, Intent(Intent.ACTION_VIEW, Uri.parse(route.url)).addCategory(Intent.CATEGORY_BROWSABLE), newTask)
                    }
                }
                is UrlRoute.Dial -> start(context, Intent(Intent.ACTION_DIAL, Uri.parse(route.url)), newTask)
                is UrlRoute.Email -> start(context, Intent(Intent.ACTION_SENDTO, Uri.parse(route.url)), newTask)
                UrlRoute.Blocked -> Unit
            }
        } catch (e: ActivityNotFoundException) {
            // Nothing on the device handles it; never crash the host.
        } catch (e: SecurityException) {
        }
    }

    /** Implicit intents only: they resolve to exported activities, never the host's private ones. */
    private fun start(context: Context, intent: Intent, newTask: Boolean) {
        if (newTask) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
