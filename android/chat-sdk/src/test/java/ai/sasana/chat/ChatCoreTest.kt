package ai.sasana.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCoreTest {
    private val invalidSession = SasanaEvent.Error(SasanaErrorCode.INVALID_SESSION, "Ignored a session message with invalid ids.")

    @Test
    fun sessionAcceptedOnlyAfterReadyAndOnlyCanonicalV4() {
        val r = CoreRecorder(InMemoryStore(StoredIds(VALID_USER, VALID_SESSION)))
        val newSession = UuidCheck.newV4()

        r.page("session", json("userId" to VALID_USER, "sessionId" to newSession))
        assertEquals("before ready: ignored", VALID_SESSION, r.core.ids.sessionId)
        assertEquals(invalidSession, r.events.last())

        r.page("ready", json("agentName" to "A", "color" to "#000"))
        for (bad in listOf(
            json("userId" to VALID_USER, "sessionId" to newSession.uppercase()),
            json("userId" to VALID_USER, "sessionId" to "3f2b8c1e-9a4d-5c7e-8b21-0d5e6f7a8b9c"),
            json("userId" to "\"</script>", "sessionId" to newSession),
            json("userId" to VALID_USER),
            json(),
        )) {
            r.page("session", bad)
            assertEquals(bad.toString(), StoredIds(VALID_USER, VALID_SESSION), r.core.ids)
            assertEquals(invalidSession, r.events.last())
        }
        assertTrue(r.idChanges.isEmpty())

        r.page("session", json("userId" to VALID_USER, "sessionId" to newSession))
        assertEquals(StoredIds(VALID_USER, newSession), r.core.ids)
        assertEquals(StoredIds(VALID_USER, newSession), r.store.ids)
        assertEquals(1, r.idChanges.size)
    }

    @Test
    fun aNewDocumentNeedsReadyAgain() {
        val r = CoreRecorder()
        r.page("ready")
        r.core.pageWillLoad()
        val before = r.core.ids
        r.page("session", json("userId" to UuidCheck.newV4(), "sessionId" to UuidCheck.newV4()))
        assertEquals(before, r.core.ids)
    }

    @Test
    fun unreadCountsOnlyWhileHidden() {
        val r = CoreRecorder()
        r.page("ready")
        r.core.setVisible(true)
        r.page("message", json("id" to "m1", "role" to "agent", "followup" to false))
        assertEquals(0, r.core.unreadCount)

        r.core.setVisible(false)
        r.page("message", json("id" to "m2", "role" to "agent", "followup" to false))
        r.page("message", json("id" to "m3", "role" to "handoff", "followup" to true))
        assertEquals(2, r.core.unreadCount)
        assertEquals("m3", r.store.lastMessageId)

        r.core.setVisible(true)
        assertEquals("present() resets the badge", 0, r.core.unreadCount)
        assertEquals(listOf(1, 2, 0), r.unreadChanges)
    }

    @Test
    fun lastMessageIdAlwaysStored() {
        val r = CoreRecorder()
        r.core.setVisible(true)
        r.page("message", json("id" to "m7", "role" to "agent", "followup" to false))
        assertEquals("m7", r.store.lastMessageId)
    }

    @Test
    fun resumeOnForegroundAndMissedWhileHidden() {
        val r = CoreRecorder()
        r.page("ready")
        r.page("message", json("id" to "m1", "role" to "agent", "followup" to false))
        r.sent.clear()

        r.core.appWillEnterForeground()
        assertEquals(listOf<OutboundMessage>(OutboundMessage.Resume("m1")), r.sent)

        r.page("missed", json("count" to 2, "lastMessageId" to "m3"))
        assertEquals(3, r.core.unreadCount)
        assertEquals("m3", r.store.lastMessageId)

        r.core.appWillEnterForeground()
        assertEquals("nothing counted twice", OutboundMessage.Resume("m3"), r.sent.last())
    }

    /** Chat open when the app went to the background: the reply is already on screen on return. */
    @Test
    fun openChatBackgroundCaseLeavesBadgeAtZero() {
        val r = CoreRecorder()
        r.page("ready")
        r.core.setVisible(true)
        r.core.appWillEnterForeground()
        r.page("missed", json("count" to 4, "lastMessageId" to "m9"))
        assertEquals(0, r.core.unreadCount)
        assertEquals("m9", r.store.lastMessageId)
        assertTrue(r.unreadChanges.isEmpty())
    }

    /**
     * Review round 2 (Medium): `ready` always asks what was missed, so a first reply is never
     * lost. With no last seen id the reply only seeds one, so the badge is untouched.
     */
    @Test
    fun readyAlwaysAsksWhatWasMissedAndANullSeedNeverInflatesTheBadge() {
        val r = CoreRecorder()
        r.core.setVisible(false) // dismissed before the page said ready: the risky case
        r.page("ready")
        assertEquals(OutboundMessage.Resume(null), r.sent.first())

        r.page("missed", json("count" to 42, "lastMessageId" to "m9"))
        assertEquals("the resume from ready can meet a history this install never saw", 0, r.core.unreadCount)
        assertEquals("but it does seed the newest id", "m9", r.store.lastMessageId)
        assertTrue(r.unreadChanges.isEmpty())
    }

    /**
     * Review round 3 (Medium): a foreground resume counts even with no last seen id. The session
     * had no history when it was last looked at, so everything the page counts really was missed.
     */
    @Test
    fun firstReplyArrivingWhileHiddenIsCountedEvenWithNothingSeenYet() {
        val r = CoreRecorder()
        r.page("ready") // visible, nothing in history yet
        r.page("missed", json("count" to 0, "lastMessageId" to null))
        assertNull(r.store.lastMessageId)

        r.core.setVisible(false)
        r.sent.clear()
        r.core.appWillEnterForeground()
        assertEquals(listOf<OutboundMessage>(OutboundMessage.Resume(null)), r.sent)

        r.page("missed", json("count" to 1, "lastMessageId" to "m1"))
        assertEquals("the first reply counts; only the resume from ready seeds", 1, r.core.unreadCount)
        assertEquals("m1", r.store.lastMessageId)

        r.sent.clear()
        r.core.appWillEnterForeground()
        assertEquals(listOf<OutboundMessage>(OutboundMessage.Resume("m1")), r.sent)
        r.page("missed", json("count" to 2, "lastMessageId" to "m3"))
        assertEquals(3, r.core.unreadCount)
    }

    /** Review (Medium): a new session's history has none of the old session's ids. */
    @Test
    fun sessionChangeClearsLastMessageId() {
        val r = CoreRecorder(InMemoryStore(StoredIds(VALID_USER, VALID_SESSION)))
        r.page("ready")
        r.page("message", json("id" to "old-1", "role" to "agent", "followup" to false))
        assertEquals("old-1", r.store.lastMessageId)
        r.page("session", json("userId" to VALID_USER, "sessionId" to UuidCheck.newV4()))
        assertNull(r.store.lastMessageId)
        r.sent.clear()
        r.core.appWillEnterForeground()
        assertEquals("asks again, but never with the old session's id",
            listOf<OutboundMessage>(OutboundMessage.Resume(null)), r.sent)
    }

    @Test
    fun noResumeBeforeReady() {
        val r = CoreRecorder()
        r.core.appWillEnterForeground()
        assertTrue(r.sent.isEmpty())
    }

    @Test
    fun readyAfterRelaunchChecksHistory() {
        val store = InMemoryStore().apply { lastMessageId = "m5" }
        val r = CoreRecorder(store)
        r.page("ready")
        assertEquals(listOf(OutboundMessage.Resume("m5"), OutboundMessage.Visibility(false)), r.sent)
    }

    @Test
    fun visibilityIsSentToAReadyPage() {
        val r = CoreRecorder()
        r.core.setVisible(true)
        assertTrue("not before ready", r.sent.isEmpty())
        r.page("ready")
        assertEquals(listOf(OutboundMessage.Resume(null), OutboundMessage.Visibility(true)), r.sent)
        r.core.setVisible(false)
        assertEquals(OutboundMessage.Visibility(false), r.sent.last())
    }

    @Test
    fun openUrlGoesThroughTheAllowList() {
        val r = CoreRecorder()
        r.page("openUrl", json("url" to "https://sasana.ai"))
        r.page("openUrl", json("url" to "tel:+62"))
        r.page("openUrl", json("url" to "mailto:a@b.c"))
        r.page("openUrl", json("url" to "intent://x#Intent;end"))
        r.page("openUrl", json("url" to "javascript:alert(1)"))
        assertEquals(listOf(UrlRoute.Browser("https://sasana.ai"), UrlRoute.Dial("tel:+62"), UrlRoute.Email("mailto:a@b.c")), r.opened)
        assertEquals(2, r.events.count { it is SasanaEvent.Error && it.code == SasanaErrorCode.URL_BLOCKED })
    }

    @Test
    fun eventsAndClose() {
        val r = CoreRecorder()
        r.page("ready", json("agentName" to "Ava", "color" to "#226ED8"))
        r.page("handoff", json("active" to true))
        r.page("error", json("code" to "agent_disabled", "message" to "off"))
        r.page("close")
        r.page("identify", json("token" to "x"))
        assertEquals(
            listOf(SasanaEvent.Ready("Ava", "#226ED8"), SasanaEvent.Handoff(true), SasanaEvent.Error("agent_disabled", "off"), SasanaEvent.Close),
            r.events,
        )
        assertEquals(1, r.closeRequests)
    }

    @Test
    fun resetMakesNewUserAndClearsBadge() {
        val r = CoreRecorder(InMemoryStore(StoredIds(VALID_USER, VALID_SESSION)))
        r.page("ready")
        r.page("message", json("id" to "m1", "role" to "agent", "followup" to false))
        assertEquals(1, r.core.unreadCount)

        r.core.reset()
        assertNotEquals(VALID_USER, r.core.ids.userId)
        assertNotEquals(VALID_SESSION, r.core.ids.sessionId)
        assertTrue(r.core.ids.isValid)
        assertEquals(0, r.core.unreadCount)
        assertNull(r.store.lastMessageId)
        assertEquals(OutboundMessage.ResetSession(r.core.ids.sessionId), r.sent.last())
        assertEquals(r.core.ids, r.store.ids)
    }
}
