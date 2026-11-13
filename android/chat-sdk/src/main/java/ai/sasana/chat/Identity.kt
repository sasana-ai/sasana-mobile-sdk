package ai.sasana.chat

import android.content.SharedPreferences
import java.util.UUID

/**
 * The ids that guard a conversation. They live natively (SharedPreferences), never in the WebView's
 * storage and never in a URL (spec section 2).
 */
internal data class StoredIds(val userId: String, val sessionId: String) {
    val isValid: Boolean get() = UuidCheck.isCanonicalV4(userId) && UuidCheck.isCanonicalV4(sessionId)

    companion object {
        fun generate(): StoredIds = StoredIds(UuidCheck.newV4(), UuidCheck.newV4())
    }
}

internal object UuidCheck {
    /** Canonical lowercase version-4 uuid (phases 1 and 2 accept only v4). */
    fun isCanonicalV4(s: String?): Boolean {
        if (s == null || s.length != 36) return false
        for (i in s.indices) {
            val c = s[i]
            val ok = when (i) {
                8, 13, 18, 23 -> c == '-'
                14 -> c == '4'
                19 -> c in "89ab"
                else -> c in '0'..'9' || c in 'a'..'f'
            }
            if (!ok) return false
        }
        return true
    }

    /** Any canonical uuid, either case (used for agent ids). */
    fun isUuid(s: String): Boolean =
        s.length == 36 && try { UUID.fromString(s).toString() == s.lowercase() } catch (e: IllegalArgumentException) { false }

    fun newV4(): String = UUID.randomUUID().toString()
}

/** Persistent native state for one agent in one environment. */
internal interface ChatStore {
    fun loadIds(): StoredIds?
    fun saveIds(ids: StoredIds)
    var unreadCount: Int
    var lastMessageId: String?
    fun clearAll()
}

/** The stored ids if they are valid, otherwise fresh ones (saved). A tampered entry is replaced, not injected. */
internal fun ChatStore.loadOrCreateIds(): StoredIds {
    loadIds()?.takeIf { it.isValid }?.let { return it }
    return StoredIds.generate().also { saveIds(it) }
}

/** Everything in one private SharedPreferences file, keyed by environment and agent. */
internal class PrefsChatStore(private val prefs: SharedPreferences, agentId: String, environment: SasanaEnvironment) : ChatStore {
    private val prefix = "${environment.storageKey}|${agentId.lowercase()}|"

    override fun loadIds(): StoredIds? {
        val user = prefs.getString(prefix + "userId", null) ?: return null
        val session = prefs.getString(prefix + "sessionId", null) ?: return null
        return StoredIds(user, session)
    }

    override fun saveIds(ids: StoredIds) {
        prefs.edit().putString(prefix + "userId", ids.userId).putString(prefix + "sessionId", ids.sessionId).apply()
    }

    override var unreadCount: Int
        get() = prefs.getInt(prefix + "unread", 0).coerceAtLeast(0)
        set(value) { prefs.edit().putInt(prefix + "unread", value.coerceAtLeast(0)).apply() }

    override var lastMessageId: String?
        get() = prefs.getString(prefix + "lastMessageId", null)
        set(value) { prefs.edit().putString(prefix + "lastMessageId", value).apply() }

    override fun clearAll() {
        prefs.edit()
            .remove(prefix + "userId").remove(prefix + "sessionId")
            .remove(prefix + "unread").remove(prefix + "lastMessageId")
            .apply()
    }

    companion object {
        const val PREFS_NAME: String = "ai.sasana.chat"
        private val PER_AGENT_SUFFIXES = listOf("|userId", "|sessionId", "|unread", "|lastMessageId")

        /** Logout without a configured session: forget the ids, badge and last message of every agent and environment. */
        fun wipeAll(prefs: SharedPreferences) {
            val editor = prefs.edit()
            prefs.all.keys.filter { key -> PER_AGENT_SUFFIXES.any { key.endsWith(it) } }.forEach { editor.remove(it) }
            editor.apply()
        }
    }
}
