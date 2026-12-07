package ai.sasana.chat

import org.json.JSONObject

internal class InMemoryStore(var ids: StoredIds? = null) : ChatStore {
    override var unreadCount: Int = 0
    override var lastMessageId: String? = null
    override fun loadIds(): StoredIds? = ids
    override fun saveIds(ids: StoredIds) { this.ids = ids }
    override fun clearAll() { ids = null; unreadCount = 0; lastMessageId = null }
}

/** Collects everything a [ChatCore] says. */
internal class CoreRecorder(val store: InMemoryStore = InMemoryStore()) {
    val core = ChatCore(store)
    val sent = mutableListOf<OutboundMessage>()
    val events = mutableListOf<SasanaEvent>()
    val opened = mutableListOf<UrlRoute>()
    val idChanges = mutableListOf<StoredIds>()
    val unreadChanges = mutableListOf<Int>()
    var closeRequests = 0

    init {
        core.send = { sent += it }
        core.emit = { events += it }
        core.open = { opened += it }
        core.idsChanged = { idChanges += it }
        core.unreadChanged = { unreadChanges += it }
        core.closeRequested = { closeRequests++ }
    }

    fun page(type: String, payload: JSONObject = JSONObject()) {
        core.receive(JSONObject().put("v", 1).put("type", type).put("payload", payload).toString())
    }
}

internal fun json(vararg pairs: Pair<String, Any?>): JSONObject =
    JSONObject().apply { pairs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }

internal const val VALID_USER = "3f2b8c1e-9a4d-4c7e-8b21-0d5e6f7a8b9c"
internal const val VALID_SESSION = "a1b2c3d4-e5f6-4a7b-9c8d-0e1f2a3b4c5d"
