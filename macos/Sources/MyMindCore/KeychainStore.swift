import Foundation
import Security
import os

public struct GitHubCredentials: Codable, Equatable, Sendable {
    public var token: String
    public var gistId: String?

    public init(token: String, gistId: String? = nil) {
        self.token = token
        self.gistId = gistId
    }
}

public protocol SecretStore: Sendable {
    func saveCredentials(token: String, gistId: String?) throws
    func loadCredentials() -> GitHubCredentials?
    func clearCredentials() throws
}

public enum KeychainStoreError: Error, Equatable, LocalizedError, Sendable {
    case emptyToken
    case encodingFailed
    case unhandledStatus(OSStatus)

    public var errorDescription: String? {
        switch self {
        case .emptyToken:
            return "GitHub token cannot be empty."
        case .encodingFailed:
            return "Failed to encode credentials for Keychain storage."
        case .unhandledStatus(let status):
            if let message = SecCopyErrorMessageString(status, nil) as String? {
                return "Keychain error (\(status)): \(message)"
            }
            return "Keychain error (\(status))."
        }
    }
}

public final class KeychainSecretStore: SecretStore, Sendable {
    public static let defaultService = "com.mymind.app"
    public static let defaultAccount = "github-sync"

    private let service: String
    private let account: String
    private let lock = OSAllocatedUnfairLock<Void>()

    public init(
        service: String = KeychainSecretStore.defaultService,
        account: String = KeychainSecretStore.defaultAccount
    ) {
        self.service = service
        self.account = account
    }

    public func saveCredentials(token: String, gistId: String?) throws {
        let trimmedToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedToken.isEmpty else {
            throw KeychainStoreError.emptyToken
        }

        let trimmedGistId = gistId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalizedGistId = (trimmedGistId?.isEmpty == true) ? nil : trimmedGistId
        let credentials = GitHubCredentials(token: trimmedToken, gistId: normalizedGistId)

        let data: Data
        do {
            data = try JSONEncoder().encode(credentials)
        } catch {
            throw KeychainStoreError.encodingFailed
        }

        try lock.withLock {
            let query = baseQuery()
            let attributes: [String: Any] = [
                kSecValueData as String: data,
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock
            ]

            let updateStatus = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
            if updateStatus == errSecSuccess {
                return
            }

            if updateStatus == errSecItemNotFound {
                var addQuery = query
                addQuery[kSecValueData as String] = data
                addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
                addQuery[kSecAttrLabel as String] = "myMind GitHub Sync"

                let addStatus = SecItemAdd(addQuery as CFDictionary, nil)
                guard addStatus == errSecSuccess else {
                    throw KeychainStoreError.unhandledStatus(addStatus)
                }
                return
            }

            throw KeychainStoreError.unhandledStatus(updateStatus)
        }
    }

    public func loadCredentials() -> GitHubCredentials? {
        lock.withLock {
            var query = baseQuery()
            query[kSecReturnData as String] = true
            query[kSecMatchLimit as String] = kSecMatchLimitOne

            var item: AnyObject?
            let status = SecItemCopyMatching(query as CFDictionary, &item)
            guard status == errSecSuccess,
                  let data = item as? Data,
                  let decoded = try? JSONDecoder().decode(GitHubCredentials.self, from: data) else {
                return nil
            }

            let trimmedToken = decoded.token.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmedToken.isEmpty else {
                return nil
            }

            let trimmedGistId = decoded.gistId?.trimmingCharacters(in: .whitespacesAndNewlines)
            let normalizedGistId = (trimmedGistId?.isEmpty == true) ? nil : trimmedGistId
            return GitHubCredentials(token: trimmedToken, gistId: normalizedGistId)
        }
    }

    public func clearCredentials() throws {
        try lock.withLock {
            let status = SecItemDelete(baseQuery() as CFDictionary)
            guard status == errSecSuccess || status == errSecItemNotFound else {
                throw KeychainStoreError.unhandledStatus(status)
            }
        }
    }

    private func baseQuery() -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
    }
}
