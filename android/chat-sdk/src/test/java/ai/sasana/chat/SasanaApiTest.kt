package ai.sasana.chat

import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SasanaApiTest {
    private val originalPrefs = Sasana.prefsProvider

    @After
    fun restore() {
        Sasana.prefsProvider = originalPrefs
    }

    /** Review (Medium): present() before a successful configure() must not throw; it reports an error. */
    @Test
    fun presentWithoutConfigureEmitsErrorInsteadOfThrowing() {
        assertNull("these tests never configure the SDK", Sasana.session)
        val events = mutableListOf<SasanaEvent>()
        val sub = Sasana.onEvent { events += it }
        try {
            Sasana.present()
            Sasana.present(null)
        } finally {
            sub.cancel()
        }
        assertEquals(2, events.size)
        events.forEach { assertEquals(SasanaErrorCode.NOT_CONFIGURED, (it as SasanaEvent.Error).code) }
    }

    /** Review (Medium): logout before configure() must still forget every agent's ids. */
    @Test
    fun resetWithoutASessionForgetsStoredIds() {
        val prefs = FakePrefs()
        val a = PrefsChatStore(prefs, UuidCheck.newV4(), SasanaEnvironment.Production)
        val b = PrefsChatStore(prefs, UuidCheck.newV4(), SasanaEnvironment.Dev)
        a.saveIds(StoredIds.generate()); a.unreadCount = 3; a.lastMessageId = "m1"
        b.saveIds(StoredIds.generate())
        prefs.edit().putString("prod|x|config", "{}").apply()
        Sasana.prefsProvider = { prefs }

        assertNull(Sasana.session)
        Sasana.reset()

        assertNull(a.loadIds()); assertNull(b.loadIds())
        assertEquals(0, a.unreadCount); assertNull(a.lastMessageId)
        assertEquals("cached agent config is kept", "{}", prefs.getString("prod|x|config", null))
    }

    /** Review round 2 (Low): the agent colour is CSS hex, as on iOS and the web widget. */
    @Test
    fun launcherParsesCssHexColours() {
        assertEquals(0xFF226ED8.toInt(), SasanaLauncherButton.parseColor("#226ED8"))
        assertEquals(0xFF226ED8.toInt(), SasanaLauncherButton.parseColor("226ED8"))
        assertEquals(0xFFFF0000.toInt(), SasanaLauncherButton.parseColor("#f00"), )
        assertEquals("RRGGBBAA, not AARRGGBB", 0xCC226ED8.toInt(), SasanaLauncherButton.parseColor("#226ED8CC"))
        assertNull(SasanaLauncherButton.parseColor("blue"))
        assertNull(SasanaLauncherButton.parseColor("#12345"))
        assertNull(SasanaLauncherButton.parseColor("#zzzzzz"))
    }

    /** Review round 2 (Low): a custom environment without a scheme or host must not crash configure(). */
    @Test
    fun invalidCustomEnvironmentIsRejectedNotThrown() {
        assertNull(SasanaEnvironment.Custom("10.0.2.2:8787").originOrNull)
        assertNull(SasanaEnvironment.Custom("not a url").originOrNull)
        assertNull(SasanaEnvironment.Custom("").originOrNull)
        assertEquals("http://10.0.2.2:8787", SasanaEnvironment.Custom("http://10.0.2.2:8787").originOrNull.toString())
        assertNotNull(SasanaEnvironment.Production.originOrNull)

        val events = mutableListOf<SasanaEvent>()
        val sub = Sasana.onEvent { events += it }
        try {
            // No context is touched: configure() rejects the environment before it builds any store.
            Sasana.configure(FakeContext(), UuidCheck.newV4(), SasanaEnvironment.Custom("10.0.2.2:8787"))
        } finally {
            sub.cancel()
        }
        assertEquals(1, events.size)
        assertEquals(SasanaErrorCode.INVALID_ENVIRONMENT, (events[0] as SasanaEvent.Error).code)
        assertNull("no session is created", Sasana.session)
    }

    /** Review (Low): the launcher decodes its image down to about 56dp. */
    @Test
    fun launcherImageSampleSize() {
        assertEquals(1, SasanaLauncherButton.sampleSize(147, 147, 147))
        assertEquals(16, SasanaLauncherButton.sampleSize(4000, 3000, 147))
        assertEquals(2, SasanaLauncherButton.sampleSize(300, 600, 147))
        assertEquals(1, SasanaLauncherButton.sampleSize(10, 10, 147))
    }

    @Test
    fun imageDownloadIsCapped() {
        val small = ByteArray(1024) { 1 }
        assertEquals(1024, SasanaLauncherButton.readCapped(small.inputStream())!!.size)
        assertNull(SasanaLauncherButton.readCapped(ByteArray(SasanaLauncherButton.MAX_IMAGE_BYTES + 1).inputStream()))
    }
}

/** Fails the test if `configure()` touches a context after rejecting its input. */
internal class FakeContext : android.content.ContextWrapper(null) {
    override fun getApplicationContext(): android.content.Context = throw AssertionError("configure() must reject before using the context")
}

/** Minimal in-memory SharedPreferences for JVM tests. */
internal class FakePrefs : SharedPreferences {
    private val map = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
    override fun getString(key: String, defValue: String?): String? = map[key] as String? ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String, defValue: Int): Int = map[key] as Int? ?: defValue
    override fun getLong(key: String, defValue: Long): Long = map[key] as Long? ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = map[key] as Float? ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as Boolean? ?: defValue
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val puts = LinkedHashMap<String, Any?>()
        private val removes = mutableSetOf<String>()
        private var clear = false
        override fun putString(key: String, value: String?) = apply { puts[key] = value }
        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { puts[key] = values }
        override fun putInt(key: String, value: Int) = apply { puts[key] = value }
        override fun putLong(key: String, value: Long) = apply { puts[key] = value }
        override fun putFloat(key: String, value: Float) = apply { puts[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value }
        override fun remove(key: String) = apply { removes += key }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clear) map.clear()
            removes.forEach { map.remove(it) }
            puts.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
        }
    }
}
