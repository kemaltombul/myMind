import Foundation
import os

public enum LocalStoreError: Error, Equatable, LocalizedError, Sendable {
    case emptyEntryText
    case emptyCategoryName
    case categoryNotFound(String)
    case entryNotFound(String)
    case cannotDeleteDefaultCategory(String)
    case cannotModifyDefaultCategory(String)

    public var errorDescription: String? {
        switch self {
        case .emptyEntryText:
            return "Entry text cannot be empty."
        case .emptyCategoryName:
            return "Category name cannot be empty."
        case .categoryNotFound(let id):
            return "Category not found: \(id)"
        case .entryNotFound(let id):
            return "Entry not found: \(id)"
        case .cannotDeleteDefaultCategory(let id):
            return "Built-in category cannot be deleted: \(id)"
        case .cannotModifyDefaultCategory(let id):
            return "Built-in category cannot be renamed: \(id)"
        }
    }
}

public final class LocalStore: Sendable {
    public let fileURL: URL
    private let lock = OSAllocatedUnfairLock<Void>()

    public init(fileURL: URL) {
        self.fileURL = fileURL
    }

    public func load() throws -> SyncDocument {
        try lock.withLock {
            try unlockedLoad()
        }
    }

    public func save(_ doc: SyncDocument) throws {
        try lock.withLock {
            try unlockedSave(doc)
        }
    }

    public func mergeRemote(_ remote: SyncDocument) throws -> (previous: SyncDocument, merged: SyncDocument) {
        try lock.withLock {
            let previous = try unlockedLoad()
            let merged = SyncEngine.merge(local: previous, remote: remote)
            if merged != previous {
                try unlockedSave(merged)
            }
            return (previous: previous, merged: merged)
        }
    }

    public func addEntry(text: String, categoryId: String, now: Date = Date()) throws -> Entry {
        let trimmed = try validatedText(text, emptyError: .emptyEntryText)
        let timestamp = MyMindJSON.normalizeDate(now)

        return try lock.withLock {
            var doc = try unlockedLoad()
            try requireActiveCategory(categoryId, in: doc)

            let entry = Entry(
                id: UUID().uuidString.lowercased(),
                text: trimmed,
                categoryId: categoryId,
                createdAt: timestamp,
                updatedAt: timestamp,
                deletedAt: nil
            )
            doc.entries.append(entry)
            try unlockedSave(doc)
            return entry
        }
    }

    public func updateEntry(id: String, text: String, categoryId: String, now: Date = Date()) throws {
        let trimmed = try validatedText(text, emptyError: .emptyEntryText)
        let timestamp = MyMindJSON.normalizeDate(now)

        try lock.withLock {
            var doc = try unlockedLoad()
            try requireActiveCategory(categoryId, in: doc)
            guard let index = doc.entries.firstIndex(where: { $0.id == id && $0.deletedAt == nil }) else {
                throw LocalStoreError.entryNotFound(id)
            }

            doc.entries[index].text = trimmed
            doc.entries[index].categoryId = categoryId
            doc.entries[index].updatedAt = timestamp
            try unlockedSave(doc)
        }
    }

    public func deleteEntry(id: String, now: Date = Date()) throws {
        let timestamp = MyMindJSON.normalizeDate(now)
        try lock.withLock {
            var doc = try unlockedLoad()
            guard let index = doc.entries.firstIndex(where: { $0.id == id }) else {
                throw LocalStoreError.entryNotFound(id)
            }

            doc.entries[index].deletedAt = timestamp
            doc.entries[index].updatedAt = timestamp
            try unlockedSave(doc)
        }
    }

    public func restoreEntry(id: String, now: Date = Date()) throws {
        let timestamp = MyMindJSON.normalizeDate(now)
        try lock.withLock {
            var doc = try unlockedLoad()
            guard let index = doc.entries.firstIndex(where: { $0.id == id }) else {
                throw LocalStoreError.entryNotFound(id)
            }

            let targetCategoryId = doc.entries[index].categoryId
            let categoryStillActive = doc.categories.contains {
                $0.id == targetCategoryId && $0.deletedAt == nil
            }
            if !categoryStillActive {
                doc.entries[index].categoryId = DefaultCategory.sentencesId
            }

            doc.entries[index].deletedAt = nil
            doc.entries[index].updatedAt = timestamp
            try unlockedSave(doc)
        }
    }

    public func addCategory(name: String, now: Date = Date()) throws -> Category {
        let trimmed = try validatedText(name, emptyError: .emptyCategoryName)
        let timestamp = MyMindJSON.normalizeDate(now)

        return try lock.withLock {
            var doc = try unlockedLoad()
            let category = Category(
                id: "cat-\(UUID().uuidString.lowercased())",
                name: trimmed,
                isDefault: false,
                createdAt: timestamp,
                updatedAt: timestamp,
                deletedAt: nil
            )
            doc.categories.append(category)
            try unlockedSave(doc)
            return category
        }
    }

    public func renameCategory(id: String, name: String, now: Date = Date()) throws {
        let trimmed = try validatedText(name, emptyError: .emptyCategoryName)
        if DefaultCategory.allIds.contains(id) {
            throw LocalStoreError.cannotModifyDefaultCategory(id)
        }
        let timestamp = MyMindJSON.normalizeDate(now)

        try lock.withLock {
            var doc = try unlockedLoad()
            guard let index = doc.categories.firstIndex(where: { $0.id == id && $0.deletedAt == nil }) else {
                throw LocalStoreError.categoryNotFound(id)
            }
            if doc.categories[index].isDefault {
                throw LocalStoreError.cannotModifyDefaultCategory(id)
            }

            doc.categories[index].name = trimmed
            doc.categories[index].updatedAt = timestamp
            try unlockedSave(doc)
        }
    }

    public func deleteCategory(id: String, now: Date = Date()) throws {
        if DefaultCategory.allIds.contains(id) {
            throw LocalStoreError.cannotDeleteDefaultCategory(id)
        }
        let timestamp = MyMindJSON.normalizeDate(now)

        try lock.withLock {
            var doc = try unlockedLoad()
            guard let index = doc.categories.firstIndex(where: { $0.id == id && $0.deletedAt == nil }) else {
                throw LocalStoreError.categoryNotFound(id)
            }
            if doc.categories[index].isDefault {
                throw LocalStoreError.cannotDeleteDefaultCategory(id)
            }

            doc.categories[index].deletedAt = timestamp
            doc.categories[index].updatedAt = timestamp

            for entryIndex in doc.entries.indices {
                if doc.entries[entryIndex].categoryId == id && doc.entries[entryIndex].deletedAt == nil {
                    doc.entries[entryIndex].categoryId = DefaultCategory.sentencesId
                    doc.entries[entryIndex].updatedAt = timestamp
                }
            }

            try unlockedSave(doc)
        }
    }

    private func validatedText(_ raw: String, emptyError: LocalStoreError) throws -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw emptyError
        }
        return trimmed
    }

    private func requireActiveCategory(_ categoryId: String, in doc: SyncDocument) throws {
        guard doc.categories.contains(where: { $0.id == categoryId && $0.deletedAt == nil }) else {
            throw LocalStoreError.categoryNotFound(categoryId)
        }
    }

    private func unlockedLoad() throws -> SyncDocument {
        if FileManager.default.fileExists(atPath: fileURL.path) {
            let data = try Data(contentsOf: fileURL)
            return try MyMindJSON.makeDecoder().decode(SyncDocument.self, from: data)
        }

        let initial = SyncDocument(
            schemaVersion: 1,
            categories: DefaultCategory.makeDefaults(now: MyMindJSON.normalizeDate(Date())),
            entries: []
        )
        try unlockedSave(initial)
        return initial
    }

    private func unlockedSave(_ doc: SyncDocument) throws {
        let directory = fileURL.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let data = try MyMindJSON.makeEncoder().encode(doc)
        try data.write(to: fileURL, options: [.atomic])
    }
}
