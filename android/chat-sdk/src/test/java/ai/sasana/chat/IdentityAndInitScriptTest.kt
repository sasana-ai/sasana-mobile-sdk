package ai.sasana.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class IdentityAndInitScriptTest {
    @Test
    fun canonicalV4() {
        assertTrue(UuidCheck.isCanonicalV4(VALID_USER))
        assertTrue(UuidCheck.isCanonicalV4(UuidCheck.newV4()))
        assertFalse("uppercase", UuidCheck.isCanonicalV4(VALID_USER.uppercase()))
        assertFalse("v5", UuidCheck.isCanonicalV4("3f2b8c1e-9a4d-5c7e-8b21-0d5e6f7a8b9c"))
        assertFalse("variant", UuidCheck.isCanonicalV4("3f2b8c1e-9a4d-4c7e-7b21-0d5e6f7a8b9c"))
        assertFalse(UuidCheck.isCanonicalV4("{3f2b8c1e-9a4d-4c7e-8b21-0d5e6f7a8b9c}"))
        assertFalse(UuidCheck.isCanonicalV4(""))
        assertFalse(UuidCheck.isCanonicalV4(null))
        assertFalse(UuidCheck.isCanonicalV4("\"</script>"))
        assertTrue(UuidCheck.isUuid("ABCDEF01-2345-4678-89AB-CDEF01234567".lowercase()))
        assertFalse(UuidCheck.isUuid("not-a-uuid"))
    }

    @Test
    fun invalidStoredIdsAreReplacedNotInjected() {
        val store = InMemoryStore(StoredIds("\"</script><script>x()</script>", VALID_SESSION))
        val ids = store.loadOrCreateIds()
        assertTrue(ids.isValid)
        assertEquals(ids, store.ids)
    }

    /** Quotes or `</script>` in a stored id cannot break out of the injected script. */
    @Test
    fun initScriptCannotBeBrokenOut() {
        val hostile = "a\"; window.pwned = 1; var x = \"</script><script>window.pwned = 2</script>  "
        val script = SdkInit(hostile, VALID_SESSION, "id\"", AttachmentFlags(photos = true, camera = false, files = true)).script()

        assertFalse(script.contains("</script>"))
        assertFalse(script.contains(" "))
        assertFalse(script.contains(" "))
        val prefix = "window.__SASANA_SDK__ = "
        assertTrue(script.startsWith(prefix) && script.endsWith(";"))
        // The whole right-hand side is one JSON object literal, so it is a single JS expression.
        val obj = JSONObject(script.removePrefix(prefix).removeSuffix(";"))
        assertEquals(hostile, obj.getString("userId"))
        assertEquals("id\"", obj.getString("locale"))
        assertEquals(1, obj.getInt("protocol"))
        assertEquals(false, obj.getJSONObject("attachments").getBoolean("camera"))
        assertEquals(setOf("userId", "sessionId", "locale", "attachments", "protocol"), obj.keys().asSequence().toSet())
    }

    @Test
    fun cameraFlag() {
        assertTrue("CAMERA not declared", AttachmentFlags.cameraAllowed(cameraDeclared = false, cameraGranted = false))
        assertFalse("declared, not granted", AttachmentFlags.cameraAllowed(cameraDeclared = true, cameraGranted = false))
        assertTrue("declared and granted", AttachmentFlags.cameraAllowed(cameraDeclared = true, cameraGranted = true))
    }

    @Test
    fun locale() {
        assertEquals("id", LocaleResolver.resolve("ID", listOf(Locale.US)))
        assertEquals("id", LocaleResolver.resolve(null, listOf(Locale("in", "ID"), Locale.US)))
        assertEquals("id", LocaleResolver.resolve(null, listOf(Locale("id"))))
        assertEquals("id", LocaleResolver.resolve(null, listOf(Locale.FRANCE, Locale("id"))))
        assertEquals("en", LocaleResolver.resolve(null, listOf(Locale.FRANCE)))
        assertEquals("en", LocaleResolver.resolve("  ", emptyList()))
    }

    @Test
    fun webViewFeatureCheck() {
        assertEquals(emptyList<String>(), WebViewSupport.missing { true })
        assertEquals(WebViewSupport.required, WebViewSupport.missing { false })
        assertEquals(1, WebViewSupport.missing { it == WebViewSupport.required[0] }.size)
    }
}
