@testable import SasanaChat
import Foundation

final class InMemoryStore: ChatStore {
    var ids: StoredIds?
    var unreadCount = 0
    var lastMessageId: String?
    /// Simulates a Keychain that cannot be read yet (before first unlock).
    var locked = false
    var saves = 0

    init(ids: StoredIds? = nil) { self.ids = ids }

    func loadIds() throws -> StoredIds? {
        if locked { throw KeychainReadError(status: errSecInteractionNotAllowed) }
        return ids
    }
    func saveIds(_ ids: StoredIds) {
        saves += 1
        if !locked { self.ids = ids }
    }
    func clearAll() { ids = nil; unreadCount = 0; lastMessageId = nil }
}

/// Collects everything a `ChatCore` says.
final class CoreRecorder {
    let core: ChatCore
    var sent: [OutboundMessage] = []
    var events: [SasanaEvent] = []
    var opened: [URLRoute] = []
    var idChanges: [StoredIds] = []
    var unreadChanges: [Int] = []
    var closeRequests = 0

    init(store: ChatStore = InMemoryStore()) {
        core = ChatCore(store: store)
        core.send = { [unowned self] in sent.append($0) }
        core.emit = { [unowned self] in events.append($0) }
        core.open = { [unowned self] in opened.append($0) }
        core.idsChanged = { [unowned self] in idChanges.append($0) }
        core.unreadChanged = { [unowned self] in unreadChanges.append($0) }
        core.closeRequested = { [unowned self] in closeRequests += 1 }
    }

    func page(_ type: String, _ payload: [String: Any] = [:]) {
        core.receive(["v": 1, "type": type, "payload": payload] as [String: Any])
    }
}

let validUser = "3f2b8c1e-9a4d-4c7e-8b21-0d5e6f7a8b9c"
let validSession = "a1b2c3d4-e5f6-4a7b-9c8d-0e1f2a3b4c5d"
