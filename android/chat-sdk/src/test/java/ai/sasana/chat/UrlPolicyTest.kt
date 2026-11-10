package ai.sasana.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {
    private val studio = SasanaEnvironment.Production.origin

    @Test
    fun allowList() {
        assertEquals(UrlRoute.Browser("https://sasana.ai/x"), UrlPolicy.route("https://sasana.ai/x"))
        assertEquals(UrlRoute.Browser("http://Example.com"), UrlPolicy.route("HTTP://Example.com"))
        assertEquals(UrlRoute.Dial("tel:+6281234"), UrlPolicy.route("tel:+6281234"))
        assertEquals(UrlRoute.Dial("TeL:+62"), UrlPolicy.route("TeL:+62"))
        assertEquals(UrlRoute.Email("mailto:a@b.c"), UrlPolicy.route("mailto:a@b.c"))
        assertEquals(UrlRoute.Browser("https://sasana.ai"), UrlPolicy.route("  https://sasana.ai  "))
    }

    @Test
    fun everythingElseIsBlocked() {
        for (raw in listOf(
            "intent://scan/#Intent;scheme=zxing;package=com.x;end",
            "intent:#Intent;component=com.host/.PrivateActivity;end",
            "INTENT://x#Intent;end",
            "javascript:alert(1)", "JavaScript:alert(1)",
            "file:///data/data/com.host/shared_prefs/x.xml", "data:text/html,<b>x</b>",
            "content://com.host.provider/x", "android-app://com.host/https/x",
            "myapp://deep", "sms:123", "market://details?id=x",
            "https:///nohost", "", "not a url", "//sasana.ai/relative", null,
        )) {
            assertEquals(raw.toString(), UrlRoute.Blocked, UrlPolicy.route(raw))
        }
    }

    @Test
    fun navigationLockMainFrame() {
        assertEquals(NavigationDecision.Allow, UrlPolicy.decideNavigation("https://studio.sasana.ai/chat/x/embed?sdk=android", true, studio))
        assertEquals(NavigationDecision.Allow, UrlPolicy.decideNavigation("https://STUDIO.sasana.ai:443/a", true, studio))
        assertEquals(
            NavigationDecision.CancelAndRoute(UrlRoute.Browser("https://evil.example/x")),
            UrlPolicy.decideNavigation("https://evil.example/x", true, studio),
        )
        assertEquals("other scheme", NavigationDecision.CancelAndRoute(UrlRoute.Browser("http://studio.sasana.ai/x")),
            UrlPolicy.decideNavigation("http://studio.sasana.ai/x", true, studio))
        assertEquals("other port", NavigationDecision.CancelAndRoute(UrlRoute.Browser("https://studio.sasana.ai:8443/x")),
            UrlPolicy.decideNavigation("https://studio.sasana.ai:8443/x", true, studio))
        assertEquals("userinfo trick", NavigationDecision.CancelAndRoute(UrlRoute.Browser("https://studio.sasana.ai@evil.example/")),
            UrlPolicy.decideNavigation("https://studio.sasana.ai@evil.example/", true, studio))
        assertEquals(NavigationDecision.CancelAndRoute(UrlRoute.Dial("tel:1")), UrlPolicy.decideNavigation("tel:1", true, studio))
        assertEquals(NavigationDecision.CancelAndRoute(UrlRoute.Blocked), UrlPolicy.decideNavigation("intent://x#Intent;end", true, studio))
        assertEquals(NavigationDecision.Cancel, UrlPolicy.decideNavigation(null, true, studio))
    }

    @Test
    fun navigationLockSubframes() {
        assertEquals(NavigationDecision.Allow, UrlPolicy.decideNavigation("https://www.youtube.com/embed/x", false, studio))
        assertEquals(NavigationDecision.Allow, UrlPolicy.decideNavigation("about:blank", false, studio))
        assertEquals(NavigationDecision.Cancel, UrlPolicy.decideNavigation("intent://x#Intent;end", false, studio))
        assertEquals(NavigationDecision.Cancel, UrlPolicy.decideNavigation("tel:1", false, studio))
        assertEquals(NavigationDecision.Cancel, UrlPolicy.decideNavigation("javascript:x", false, studio))
    }

    @Test
    fun messageGate() {
        assertTrue(WebViewHost.accepts(true, Origin.parse("https://studio.sasana.ai"), studio))
        assertTrue(WebViewHost.accepts(true, Origin.parse("https://studio.sasana.ai:443"), studio))
        assertFalse("subframe of our origin", WebViewHost.accepts(false, Origin.parse("https://studio.sasana.ai"), studio))
        assertFalse(WebViewHost.accepts(true, Origin.parse("https://evil.example"), studio))
        assertFalse(WebViewHost.accepts(true, Origin.parse("http://studio.sasana.ai"), studio))
        assertFalse("opaque origin", WebViewHost.accepts(true, Origin.parse("null"), studio))
    }

    @Test
    fun environmentsAndEmbedUrl() {
        assertEquals("https://studio.sasana.ai", SasanaEnvironment.Production.origin.toString())
        assertEquals("https://studio-dev.sasana.ai", SasanaEnvironment.Dev.origin.toString())
        assertEquals("http://10.0.2.2:8787", SasanaEnvironment.Custom("http://10.0.2.2:8787/x?y=1").origin.toString())
        assertEquals(
            "https://studio-dev.sasana.ai/chat/abc/embed?sdk=android&sdkVersion=${SasanaVersion.SDK_VERSION}",
            WebViewHost.embedUrl(SasanaEnvironment.Dev, "abc"),
        )
    }
}
