package ai.sasana.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigAndChooserTest {
    @Test
    fun decodesCoreEnvelope() {
        val c = AgentConfig.decodeEnvelope(
            """{"data":{"id":"00000000-0000-4000-8000-000000000001","name":"Example Agent","greetingMessage":null,"isEnabled":true,"imageUrl":null,"widgetAppearance":{"color":"#226ED8","image":"https://x/y.png"},"mobileSdkEnabled":true},"message":"Success","statusCode":200}""",
        )!!
        assertEquals("Example Agent", c.name)
        assertEquals("#226ED8", c.color)
        assertTrue(c.canShowChat)
        assertEquals("https://x/y.png", c.launcherImageUrl)
        assertEquals(c, AgentConfig.fromCache(c.toJson()))
    }

    /** Today's dev core has no `mobileSdkEnabled` yet: fail closed. */
    @Test
    fun missingMobileSdkEnabledFailsClosed() {
        val c = AgentConfig.decodeEnvelope("""{"data":{"id":"x","isEnabled":true,"widgetAppearance":{"color":"#226ED8"}},"statusCode":200}""")!!
        assertFalse(c.mobileSdkEnabled)
        assertFalse(c.canShowChat)
    }

    @Test
    fun disabledAgentShowsNothing() {
        assertFalse(AgentConfig.decodeEnvelope("""{"data":{"id":"x","isEnabled":false,"mobileSdkEnabled":true}}""")!!.canShowChat)
        assertFalse(AgentConfig.DISABLED.canShowChat)
    }

    @Test
    fun rejectsJunk() {
        assertNull(AgentConfig.decodeEnvelope("[]"))
        assertNull(AgentConfig.decodeEnvelope("""{"message":"AI Agent not found","statusCode":404}"""))
    }

    private val ext: (String) -> String? = {
        mapOf("pdf" to "application/pdf", "doc" to "application/msword", "txt" to "text/plain")[it]
    }
    private val all = AttachmentFlags(photos = true, camera = true, files = true)
    private val noCamera = AttachmentFlags(photos = true, camera = false, files = true)

    @Test
    fun documentsOnlyGoesStraightToTheDocumentPicker() {
        assertEquals(
            listOf(ChooserOption.Files(listOf("application/pdf", "application/msword", "text/plain"))),
            FileChooserPlan.options(listOf("application/pdf,.doc,.txt"), captureEnabled = false, flags = noCamera, extensionToMime = ext),
        )
    }

    @Test
    fun cameraNeverOfferedWhenNotAllowed() {
        val opts = FileChooserPlan.options(listOf("image/*"), captureEnabled = true, flags = noCamera, extensionToMime = ext)
        assertFalse(opts.contains(ChooserOption.Camera))
        assertEquals(listOf(ChooserOption.Photos), opts)
    }

    @Test
    fun captureWithCameraGoesStraightToCamera() {
        assertEquals(listOf(ChooserOption.Camera), FileChooserPlan.options(listOf("image/*"), true, all, ext))
    }

    @Test
    fun mixedAcceptOffersEverythingAllowed() {
        assertEquals(
            listOf(ChooserOption.Photos, ChooserOption.Camera, ChooserOption.Files(listOf("image/*", "application/pdf"))),
            FileChooserPlan.options(listOf("image/*", ".pdf"), false, all, ext),
        )
        assertEquals(
            listOf(ChooserOption.Photos, ChooserOption.Camera, ChooserOption.Files(listOf("*/*"))),
            FileChooserPlan.options(emptyList(), false, all, ext),
        )
    }

    @Test
    fun nothingAllowedCancels() {
        assertEquals(
            emptyList<ChooserOption>(),
            FileChooserPlan.options(listOf("image/*"), false, AttachmentFlags(photos = false, camera = false, files = false), ext),
        )
    }
}
