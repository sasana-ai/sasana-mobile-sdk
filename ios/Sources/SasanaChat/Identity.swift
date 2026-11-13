import Foundation
import Security

/// The ids that guard a conversation. They live natively (Keychain), never in the WebView's
/// storage and never in a URL (spec section 2).
struct StoredIds: Codable, Equatable {
    var userId: String
    var sessionId: String

    static func generate() -> StoredIds {
        StoredIds(userId: UUIDCheck.newV4(), sessionId: UUIDCheck.newV4())
    }

    var isValid: Bool { UUIDCheck.isCanonicalV4(userId) && UUIDCheck.isCanonicalV4(sessionId) }
}

enum UUIDCheck {
    /// Canonical lowercase version-4 uuid (phases 1 and 2 accept only v4).
    static func isCanonicalV4(_ s: String) -> Bool {
        let bytes = Array(s.utf8)
        guard bytes.count == 36 else { return false }
        for (i, c) in bytes.enumerated() {
            switch i {
            case 8, 13, 18, 23:
                if c != UInt8(ascii: "-") { return false }
            case 14:
                if c != UInt8(ascii: "4") { return false }
            case 19:
                if !"89ab".utf8.contains(c) { return false }
            default:
                if !isLowerHex(c) { return false }
            }
        }
        return true
    }

    /// Any canonical uuid, either case (used for agent ids).
    static func isUUID(_ s: String) -> Bool {
        UUID(uuidString: s) != nil && s.count == 36
    }

    static func newV4() -> String { UUID().uuidString.lowercased() }

    private static func isLowerHex(_ c: UInt8) -> Bool {
        (c >= UInt8(ascii: "0") && c <= UInt8(ascii: "9")) || (c >= UInt8(ascii: "a") && c <= UInt8(ascii: "f"))
    }
}

/// Persistent native state for one agent in one environment.
protocol ChatStore: AnyObject {
    /// nil when nothing is stored. Throws when the store cannot be read right now (e.g. the
    /// Keychain before first unlock): the caller must not treat that as "no ids".
    func loadIds() throws -> StoredIds?
    func saveIds(_ ids: StoredIds)
    var unreadCount: Int { get set }
    var lastMessageId: String? { get set }
    func clearAll()
}

/// Ids in the Keychain, counters in UserDefaults.
final class DefaultChatStore: ChatStore {
    private let account: String
    private let defaults: UserDefaults
    private let keyPrefix: String
    static let keychainService = "ai.sasana.chat"

    init(agentId: String, environment: SasanaEnvironment, defaults: UserDefaults = .standard) {
        let scope = "\(environment.storageKey)|\(agentId.lowercased())"
        self.account = "ids|" + scope
        self.keyPrefix = "ai.sasana.chat|" + scope + "|"
        self.defaults = defaults
    }

    func loadIds() throws -> StoredIds? {
        var query = baseQuery
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        switch status {
        case errSecSuccess:
            guard let data = result as? Data else { return nil }
            return try? JSONDecoder().decode(StoredIds.self, from: data) // corrupt = replaced
        case errSecItemNotFound:
            return nil
        default:
            throw KeychainReadError(status: status) // e.g. errSecInteractionNotAllowed before first unlock
        }
    }

    func saveIds(_ ids: StoredIds) {
        guard let data = try? JSONEncoder().encode(ids) else { return }
        let update: [String: Any] = [kSecValueData as String: data]
        let status = SecItemUpdate(baseQuery as CFDictionary, update as CFDictionary)
        if status == errSecItemNotFound {
            var add = baseQuery
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            SecItemAdd(add as CFDictionary, nil)
        }
    }

    var unreadCount: Int {
        get { max(0, defaults.integer(forKey: keyPrefix + "unread")) }
        set { defaults.set(max(0, newValue), forKey: keyPrefix + "unread") }
    }

    var lastMessageId: String? {
        get { defaults.string(forKey: keyPrefix + "lastMessageId") }
        set { defaults.set(newValue, forKey: keyPrefix + "lastMessageId") }
    }

    func clearAll() {
        SecItemDelete(baseQuery as CFDictionary)
        defaults.removeObject(forKey: keyPrefix + "unread")
        defaults.removeObject(forKey: keyPrefix + "lastMessageId")
    }

    private var baseQuery: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.keychainService,
            kSecAttrAccount as String: account,
        ]
    }

    /// Logout without a configured session: forget the ids, badge and last message of every agent
    /// and environment this app ever used.
    static func wipeAll(defaults: UserDefaults = .standard) {
        SecItemDelete([
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
        ] as CFDictionary)
        for key in defaults.dictionaryRepresentation().keys
        where key.hasPrefix("ai.sasana.chat|") && (key.hasSuffix("|unread") || key.hasSuffix("|lastMessageId")) {
            defaults.removeObject(forKey: key)
        }
    }
}

struct KeychainReadError: Error, Equatable {
    let status: OSStatus
}

extension ChatStore {
    /// The stored ids if they are valid, otherwise fresh ones (saved). A tampered or corrupt entry
    /// is replaced rather than injected. If the store cannot be read right now, the fresh ids are
    /// in-memory only (`persisted` false) and nothing stored is overwritten.
    func loadOrCreateIds() -> (ids: StoredIds, persisted: Bool) {
        do {
            if let ids = try loadIds(), ids.isValid { return (ids, true) }
        } catch {
            return (StoredIds.generate(), false)
        }
        let ids = StoredIds.generate()
        saveIds(ids)
        return (ids, true)
    }
}
