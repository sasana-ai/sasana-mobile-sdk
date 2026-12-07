package ai.sasana.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * A round chat button with the unread badge, in the agent's colour. It shows only for an enabled
 * agent whose plan includes the mobile SDK, and opens the chat on tap. Add it to your layout
 * (XML or code) where you want it; it is 56dp by default.
 */
public class SasanaLauncherButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {
    private val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(DEFAULT_COLOR) }
    private val icon = ImageView(context)
    private val badge = TextView(context)
    private val main = Handler(Looper.getMainLooper())
    private var loadedImageUrl: String? = null
    private val listenerKey = Any()

    init {
        val size = dp(56)
        val button = FrameLayout(context).apply {
            background = circle
            elevation = dp(6).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
            clipToOutline = true
        }
        icon.setImageResource(R.drawable.sasana_chat_ic_launcher)
        icon.scaleType = ImageView.ScaleType.CENTER
        button.addView(icon, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(button, LayoutParams(size, size, Gravity.CENTER))

        badge.setTextColor(Color.WHITE)
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        badge.gravity = Gravity.CENTER
        badge.minWidth = dp(20)
        badge.minHeight = dp(20)
        badge.setPadding(dp(5), 0, dp(5), 0)
        badge.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(Color.RED) }
        badge.elevation = dp(7).toFloat()
        addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { setMargins(0, -dp(4), -dp(4), 0) })

        // Room for the shadow and the badge; never clip them to a square.
        setPadding(dp(8), dp(8), dp(8), dp(8))
        clipChildren = false
        clipToPadding = false
        setOnClickListener { Sasana.present() }
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Sasana.launcherListeners[listenerKey] = { render() }
        render()
    }

    override fun onDetachedFromWindow() {
        Sasana.launcherListeners.remove(listenerKey)
        super.onDetachedFromWindow()
    }

    private fun render() {
        val config = Sasana.session?.config
        visibility = if (config?.canShowChat == true) View.VISIBLE else View.GONE
        circle.setColor(config?.color?.let(::parseColor) ?: DEFAULT_COLOR)
        val unread = Sasana.unreadCount
        badge.visibility = if (unread > 0) View.VISIBLE else View.GONE
        badge.text = if (unread > 99) "99+" else unread.toString()
        contentDescription = if (unread > 0) "Chat, $unread unread" else "Chat"
        // Clear the old picture when the agent drops its image, or configure() switches agents.
        val imageUrl = config?.launcherImageUrl?.takeIf { it.startsWith("https://") }
        if (imageUrl == null) {
            if (loadedImageUrl != null) {
                loadedImageUrl = null
                icon.scaleType = ImageView.ScaleType.CENTER
                icon.setImageResource(R.drawable.sasana_chat_ic_launcher)
            }
        } else {
            loadImage(imageUrl)
        }
    }

    private fun loadImage(url: String) {
        if (url == loadedImageUrl) return
        loadedImageUrl = url
        val target = dp(56)
        IMAGES.execute {
            val bitmap = try {
                val bytes = (URL(url).openConnection() as HttpURLConnection).run {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    try { inputStream.use { readCapped(it) } } finally { disconnect() }
                }
                bytes?.let { decodeSampled(it, target) }
            } catch (e: Throwable) {
                null // never let a bad or huge image (OutOfMemoryError included) reach the host app
            }
            if (bitmap != null) main.post {
                if (loadedImageUrl != url) return@post // the agent changed while this was loading
                icon.scaleType = ImageView.ScaleType.CENTER_CROP
                icon.setImageBitmap(bitmap)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    internal companion object {
        const val DEFAULT_COLOR: Int = 0xFF226ED8.toInt()
        val IMAGES = Executors.newSingleThreadExecutor { r -> Thread(r, "sasana-chat-launcher").apply { isDaemon = true } }

        const val MAX_IMAGE_BYTES: Int = 5 * 1024 * 1024

        /** Reads at most [MAX_IMAGE_BYTES]; null if the image is larger. */
        fun readCapped(input: java.io.InputStream): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                if (out.size() + n > MAX_IMAGE_BYTES) return null
                out.write(buf, 0, n)
            }
        }

        /** Largest power-of-two sample size that keeps both sides at least [target] pixels. */
        fun sampleSize(width: Int, height: Int, target: Int): Int {
            var sample = 1
            while (width / (sample * 2) >= target && height / (sample * 2) >= target) sample *= 2
            return sample
        }

        fun decodeSampled(bytes: ByteArray, target: Int): android.graphics.Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, target) }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }

        /**
         * CSS hex, as the web widget and iOS read it: `#RGB`, `#RRGGBB` or `#RRGGBBAA`.
         * `Color.parseColor` would read 8 digits as `#AARRGGBB` and reject `#RGB`.
         */
        fun parseColor(hex: String): Int? {
            var s = hex.trim().removePrefix("#")
            if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
            if (s.length != 6 && s.length != 8) return null
            val value = s.toLongOrNull(16) ?: return null
            return if (s.length == 8) {
                // RRGGBBAA to Android's AARRGGBB
                val alpha = (value and 0xFF).toInt()
                (alpha shl 24) or (value ushr 8).toInt()
            } else {
                (0xFF shl 24) or value.toInt()
            }
        }
    }
}
