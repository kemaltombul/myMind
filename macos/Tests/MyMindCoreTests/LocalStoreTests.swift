import XCTest
@testable import MyMindCore

final class LocalStoreTests: XCTestCase {
    private func makeTempStoreURL() -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("mymind-localstore-\(UUID().uuidString)", isDirectory: true)
        return dir.appendingPathComponent("mymind-data.json")
    }

    func testFreshStoreBootstrapsThreeDefaultCategoriesAndZeroEntries() throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let doc = try store.load()

        XCTAssertEqual(doc.schemaVersion, 1)
        XCTAssertEqual(doc.entries, [])
        XCTAssertEqual(doc.categories.count, 3)

        let byId = Dictionary(uniqueKeysWithValues: doc.categories.map { ($0.id, $0) })
        XCTAssertEqual(byId[DefaultCategory.sentencesId]?.name, "Sentences")
        XCTAssertEqual(byId[DefaultCategory.sentencesId]?.isDefault, true)
        XCTAssertNil(byId[DefaultCategory.sentencesId]?.deletedAt)

        XCTAssertEqual(byId[DefaultCategory.idiomsId]?.name, "Idioms")
        XCTAssertEqual(byId[DefaultCategory.idiomsId]?.isDefault, true)
        XCTAssertNil(byId[DefaultCategory.idiomsId]?.deletedAt)

        XCTAssertEqual(byId[DefaultCategory.lyricsId]?.name, "Lyrics")
        XCTAssertEqual(byId[DefaultCategory.lyricsId]?.isDefault, true)
        XCTAssertNil(byId[DefaultCategory.lyricsId]?.deletedAt)

        XCTAssertTrue(FileManager.default.fileExists(atPath: url.path))
        let reloaded = try store.load()
        XCTAssertEqual(reloaded, doc)
    }

    func testDeletingCustomCategoryReassignsEntriesToSentencesAndUpdatesTimestamps() throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        let t1 = Date(timeIntervalSince1970: 1_765_800_600)

        let poetry = try store.addCategory(name: "Poetry", now: t0)
        let e1 = try store.addEntry(text: "Stillness is where clarity begins.", categoryId: poetry.id, now: t0)
        let e2 = try store.addEntry(text: "Quiet minds notice subtle things.", categoryId: poetry.id, now: t0)
        let idiomEntry = try store.addEntry(text: "Yoluna baş koy", categoryId: DefaultCategory.idiomsId, now: t0)

        try store.deleteCategory(id: poetry.id, now: t1)

        let doc = try store.load()
        let deletedCategory = try XCTUnwrap(doc.categories.first { $0.id == poetry.id })
        XCTAssertEqual(deletedCategory.deletedAt, t1)
        XCTAssertEqual(deletedCategory.updatedAt, t1)
        XCTAssertFalse(doc.activeCategories.contains { $0.id == poetry.id })

        let loadedE1 = try XCTUnwrap(doc.entries.first { $0.id == e1.id })
        XCTAssertEqual(loadedE1.categoryId, DefaultCategory.sentencesId)
        XCTAssertEqual(loadedE1.createdAt, t0)
        XCTAssertEqual(loadedE1.updatedAt, t1)
        XCTAssertNil(loadedE1.deletedAt)

        let loadedE2 = try XCTUnwrap(doc.entries.first { $0.id == e2.id })
        XCTAssertEqual(loadedE2.categoryId, DefaultCategory.sentencesId)
        XCTAssertEqual(loadedE2.createdAt, t0)
        XCTAssertEqual(loadedE2.updatedAt, t1)

        let loadedIdiom = try XCTUnwrap(doc.entries.first { $0.id == idiomEntry.id })
        XCTAssertEqual(loadedIdiom.categoryId, DefaultCategory.idiomsId)
        XCTAssertEqual(loadedIdiom.updatedAt, t0)
    }

    func testRefusesDeletingDefaultCategory() throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        _ = try store.load()

        for defaultId in [DefaultCategory.sentencesId, DefaultCategory.idiomsId, DefaultCategory.lyricsId] {
            XCTAssertThrowsError(try store.deleteCategory(id: defaultId, now: t0)) { error in
                XCTAssertEqual(error as? LocalStoreError, .cannotDeleteDefaultCategory(defaultId))
            }
        }

        let doc = try store.load()
        XCTAssertEqual(doc.activeCategories.count, 3)
    }

    func testSoftDeleteAndRestoreEntryPreservesUnicode() throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        let t1 = Date(timeIntervalSince1970: 1_765_800_120)
        let t2 = Date(timeIntervalSince1970: 1_765_800_240)
        let turkishText = "Küçük yolların kahramanı büyük yolların şaklabanı — İğne Şelale Önü Ünlü Ğ"

        let created = try store.addEntry(text: turkishText, categoryId: DefaultCategory.sentencesId, now: t0)
        XCTAssertEqual(created.text, turkishText)

        try store.deleteEntry(id: created.id, now: t1)
        let afterDelete = try store.load()
        let deletedEntry = try XCTUnwrap(afterDelete.entries.first { $0.id == created.id })
        XCTAssertEqual(deletedEntry.deletedAt, t1)
        XCTAssertEqual(deletedEntry.updatedAt, t1)
        XCTAssertEqual(deletedEntry.text, turkishText)
        XCTAssertTrue(afterDelete.activeEntries.isEmpty)

        try store.restoreEntry(id: created.id, now: t2)
        let afterRestore = try store.load()
        let restoredEntry = try XCTUnwrap(afterRestore.entries.first { $0.id == created.id })
        XCTAssertNil(restoredEntry.deletedAt)
        XCTAssertEqual(restoredEntry.updatedAt, t2)
        XCTAssertEqual(restoredEntry.text, turkishText)
        XCTAssertEqual(afterRestore.activeEntries.count, 1)
    }

    func testUpdateRenameAndJsonSerializationPreservesNullDeletedAt() throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        let t1 = Date(timeIntervalSince1970: 1_765_800_300)

        let custom = try store.addCategory(name: "Quotes", now: t0)
        try store.renameCategory(id: custom.id, name: "Şiirler", now: t1)
        let entry = try store.addEntry(text: "First", categoryId: custom.id, now: t0)
        try store.updateEntry(id: entry.id, text: "Updated\nSecond line", categoryId: DefaultCategory.lyricsId, now: t1)

        let doc = try store.load()
        XCTAssertEqual(doc.categories.first { $0.id == custom.id }?.name, "Şiirler")
        XCTAssertEqual(doc.categories.first { $0.id == custom.id }?.updatedAt, t1)
        XCTAssertEqual(doc.entries.first { $0.id == entry.id }?.text, "Updated\nSecond line")
        XCTAssertEqual(doc.entries.first { $0.id == entry.id }?.categoryId, DefaultCategory.lyricsId)

        let raw = try String(contentsOf: url, encoding: .utf8)
        XCTAssertTrue(raw.contains("\"deletedAt\" : null") || raw.contains("\"deletedAt\":null"))
        XCTAssertTrue(raw.contains("\"schemaVersion\""))
        XCTAssertTrue(raw.contains("Z\""))

        // Sub-second Date() round-trips identically after JSON persistence.
        let fractionalEntry = try store.addEntry(
            text: "Fractional second round-trip",
            categoryId: DefaultCategory.sentencesId,
            now: Date()
        )
        let reloadedAfterFractional = try store.load()
        XCTAssertEqual(reloadedAfterFractional.entries.first { $0.id == fractionalEntry.id }, fractionalEntry)
    }

    func testMergeRemoteAtomicallyPreservesConcurrentMutations() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        _ = try store.load()

        let baseTime = Date(timeIntervalSince1970: 1_765_800_000)
        let remoteEntries = (0..<25).map { idx in
            Entry(
                id: String(format: "remote-%02d", idx),
                text: "Remote entry \(idx)",
                categoryId: DefaultCategory.sentencesId,
                createdAt: baseTime,
                updatedAt: baseTime,
                deletedAt: nil
            )
        }
        let remoteDoc = SyncDocument(
            schemaVersion: 1,
            categories: DefaultCategory.makeDefaults(now: baseTime),
            entries: remoteEntries
        )

        let localCount = 40
        let createdLocalIds = try await withThrowingTaskGroup(of: String?.self) { group in
            for i in 0..<localCount {
                group.addTask {
                    let entry = try store.addEntry(
                        text: "Local concurrent \(i)",
                        categoryId: DefaultCategory.sentencesId,
                        now: baseTime.addingTimeInterval(Double(i + 1))
                    )
                    return entry.id
                }
            }
            for batch in 0..<10 {
                group.addTask {
                    let slice = SyncDocument(
                        schemaVersion: 1,
                        categories: remoteDoc.categories,
                        entries: Array(remoteEntries.prefix(batch * 2 + 5))
                    )
                    _ = try store.mergeRemote(slice)
                    return nil
                }
            }

            var ids: Set<String> = []
            for try await maybeId in group {
                if let id = maybeId {
                    ids.insert(id)
                }
            }
            return ids
        }

        let (_, finalMerged) = try store.mergeRemote(remoteDoc)
        let persisted = try store.load()
        XCTAssertEqual(persisted, finalMerged)

        let persistedIds = Set(persisted.entries.map(\.id))
        XCTAssertEqual(createdLocalIds.count, localCount)
        XCTAssertTrue(createdLocalIds.isSubset(of: persistedIds), "Concurrent local entries were overwritten")
        XCTAssertTrue(Set(remoteEntries.map(\.id)).isSubset(of: persistedIds), "Remote entries missing after merge")
    }
}
