package ai.sasana.chat.example

import ai.sasana.chat.Sasana
import ai.sasana.chat.SasanaEnvironment
import android.app.Application

class ExampleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val environment = BuildConfig.STUDIO_URL.takeIf { it.isNotEmpty() }
            ?.let { SasanaEnvironment.Custom(it) }
            ?: SasanaEnvironment.Production
        Sasana.configure(this, agentId = BuildConfig.AGENT_ID, environment = environment)
    }
}
