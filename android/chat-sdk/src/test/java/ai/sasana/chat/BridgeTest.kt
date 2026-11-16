package ai.sasana.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeTest {
    @Test
    fun parsesKnownTypes() {
        assertEquals(InboundMessage.Ready("A", "#fff"), InboundMessage.parse("""{"v":1,"type":"ready","payload":{"agentName":"A","color":"#fff"}}"""))
        assertEquals(InboundMessage.Close, InboundMessage.parse("""{"v":1,"type":"close","payload":{}}"""))
        assertEquals(InboundMessage.Close, InboundMessage.parse("""{"v":1,"type":"close"}"""))
        assertEquals(InboundMessage.Handoff(true), InboundMessage.parse("""{"v":1,"type":"handoff","payload":{"active":true}}"""))
        assertEquals(InboundMessage.Message("42", "agent", false), InboundMessage.parse("""{"v":1,"type":"message","payload":{"id":42,"role":"agent","followup":false}}"""))
        assertEquals(InboundMessage.Missed(3, "m9"), InboundMessage.parse("""{"v":1,"type":"missed","payload":{"count":3,"lastMessageId":"m9"}}"""))
        assertEquals(InboundMessage.OpenUrl("tel:1"), InboundMessage.parse("""{"v":1,"type":"openUrl","payload":{"url":"tel:1"}}"""))
        assertEquals(InboundMessage.Error("network", "x"), InboundMessage.parse("""{"v":1,"type":"error","payload":{"code":"network","message":"x"}}"""))
        assertEquals(InboundMessage.Session("u", "s"), InboundMessage.parse("""{"v":1,"type":"session","payload":{"userId":"u","sessionId":"s"}}"""))
    }

    @Test
    fun ignoresUnknownTypesOtherVersionsAndJunk() {
        for (raw in listOf(
            """{"v":1,"type":"identify","payload":{"token":"t"}}""",
            """{"v":1,"type":"somethingNew"}""",
            """{"v":2,"type":"close"}""",
            """{"v":1.5,"type":"close"}""",
            """{"v":true,"type":"close"}""",
            """{"v":"1","type":"close"}""",
            """{"type":"close"}""",
            """{"v":1,"type":"handoff","payload":{"active":1}}""",
            """{"v":1,"type":"missed","payload":{"count":"3"}}""",
            "not json", "[]", "", null,
        )) {
            assertNull(raw, InboundMessage.parse(raw))
        }
    }

    @Test
    fun sessionWithWrongTypesStillReachesValidation() {
        assertEquals(InboundMessage.Session(null, null), InboundMessage.parse("""{"v":1,"type":"session","payload":{"userId":5}}"""))
    }

    @Test
    fun outboundJson() {
        val resume = JSONObject(OutboundMessage.Resume(null).toJson())
        assertEquals(1, resume.getInt("v"))
        assertEquals("resume", resume.getString("type"))
        assertTrue(resume.getJSONObject("payload").isNull("lastSeenMessageId"))
        assertEquals(false, JSONObject(OutboundMessage.Visibility(false).toJson()).getJSONObject("payload").getBoolean("visible"))
        assertEquals(VALID_SESSION, JSONObject(OutboundMessage.ResetSession(VALID_SESSION).toJson()).getJSONObject("payload").getString("sessionId"))
        assertTrue(OutboundMessage.Visibility(true).deliveryScript().startsWith("window.SasanaBridge && "))
    }
}
