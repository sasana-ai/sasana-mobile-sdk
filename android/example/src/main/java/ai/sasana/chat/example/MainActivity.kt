package ai.sasana.chat.example

import ai.sasana.chat.Sasana
import ai.sasana.chat.SasanaLauncherButton
import ai.sasana.chat.SasanaSubscription
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Plain views, no Compose, to show the SDK needs nothing else. */
class MainActivity : Activity() {
    private val subscriptions = mutableListOf<SasanaSubscription>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val unread = TextView(this)
        val log = TextView(this).apply { textSize = 12f }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(button("Open chat") { Sasana.present(this@MainActivity) })
            addView(unread)
            addView(button("English") { Sasana.setLocale("en") })
            addView(button("Bahasa Indonesia") { Sasana.setLocale("id") })
            addView(button("Device language") { Sasana.setLocale(null) })
            addView(button("Log out (reset)") { Sasana.reset() })
            addView(TextView(context).apply { text = "Events"; setPadding(0, pad, 0, 0) })
            addView(log)
        }
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(ScrollView(context).apply { addView(column) }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(
                SasanaLauncherButton(context),
                FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply { setMargins(pad, pad, pad, pad) },
            )
        }
        setContentView(root)

        subscriptions += Sasana.onUnreadCountChange { unread.text = "Unread: $it" }
        subscriptions += Sasana.onEvent { log.text = "$it\n${log.text}" }
    }

    override fun onDestroy() {
        subscriptions.forEach { it.cancel() }
        super.onDestroy()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }
}
