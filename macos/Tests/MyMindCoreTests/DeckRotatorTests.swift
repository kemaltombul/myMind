import XCTest
@testable import MyMindCore

final class DeckRotatorTests: XCTestCase {
    private func makeTempStateURL() -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("mymind-deck-\(UUID().uuidString)", isDirectory: true)
        return dir.appendingPathComponent("deck-state.json")
    }

    private func makeEntry(id: String, text: String) -> Entry {
        let now = Date(timeIntervalSince1970: 1_765_800_000)
        return Entry(
            id: id,
            text: text,
            categoryId: DefaultCategory.sentencesId,
            createdAt: now,
            updatedAt: now,
            deletedAt: nil
        )
    }

    func testVisitsAllEntriesBeforeRepeatingAndNeverRepeatsBackToBackAcrossReshuffles() throws {
        let url = makeTempStateURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let rotator = DeckRotator(stateURL: url)
        let entries = [
            makeEntry(id: "e1", text: "One"),
            makeEntry(id: "e2", text: "Two"),
            makeEntry(id: "e3", text: "Three"),
            makeEntry(id: "e4", text: "Four")
        ]
        let expectedIds = Set(entries.map(\.id))

        var shownIds: [String] = []
        shownIds.reserveCapacity(500)

        for _ in 0..<500 {
            let next = try XCTUnwrap(rotator.advance(from: entries))
            shownIds.append(next.id)
        }

        XCTAssertEqual(shownIds.count, 500)

        for index in 1..<shownIds.count {
            XCTAssertNotEqual(
                shownIds[index],
                shownIds[index - 1],
                "Repeated back-to-back entry at step \(index)"
            )
        }

        for cycleStart in stride(from: 0, to: 500, by: 4) {
            let cycle = Array(shownIds[cycleStart..<(cycleStart + 4)])
            XCTAssertEqual(Set(cycle), expectedIds, "Cycle starting at \(cycleStart) missed entries")
        }

        // Persisted state reload keeps the current entry without advancing.
        let reloaded = DeckRotator(stateURL: url)
        XCTAssertEqual(reloaded.currentEntry(from: entries)?.id, shownIds.last)
    }

    func testDeletingCurrentEntryImmediatelyAdvancesOrReturnsNilWhenEmpty() throws {
        let url = makeTempStateURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let rotator = DeckRotator(stateURL: url)
        let e1 = makeEntry(id: "e1", text: "One")
        let e2 = makeEntry(id: "e2", text: "Two")
        let e3 = makeEntry(id: "e3", text: "Three")

        let first = try XCTUnwrap(rotator.currentEntry(from: [e1, e2, e3]))
        let remainingAfterFirst = [e1, e2, e3].filter { $0.id != first.id }

        let second = try XCTUnwrap(rotator.onEntryDeleted(id: first.id, remaining: remainingAfterFirst))
        XCTAssertNotEqual(second.id, first.id)
        XCTAssertTrue(remainingAfterFirst.contains(where: { $0.id == second.id }))
        XCTAssertEqual(rotator.currentEntry(from: remainingAfterFirst)?.id, second.id)

        let remainingAfterSecond = remainingAfterFirst.filter { $0.id != second.id }
        let third = try XCTUnwrap(rotator.onEntryDeleted(id: second.id, remaining: remainingAfterSecond))
        XCTAssertEqual(third.id, remainingAfterSecond[0].id)

        let afterLast = rotator.onEntryDeleted(id: third.id, remaining: [])
        XCTAssertNil(afterLast)
        XCTAssertNil(rotator.currentEntry(from: []))
    }

    func testSingleEntryAlwaysReturnsThatEntryAndEmptyReturnsNil() throws {
        let url = makeTempStateURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let rotator = DeckRotator(stateURL: url)
        XCTAssertNil(rotator.currentEntry(from: []))
        XCTAssertNil(rotator.advance(from: []))

        let solo = makeEntry(id: "solo", text: "Only line")
        XCTAssertEqual(rotator.currentEntry(from: [solo])?.id, "solo")

        for _ in 0..<10 {
            XCTAssertEqual(rotator.advance(from: [solo])?.id, "solo")
        }
    }

    func testOnEntryAddedIncludesNewEntryInCurrentCycleWithoutRepeatingShown() throws {
        let url = makeTempStateURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let rotator = DeckRotator(stateURL: url)
        let e1 = makeEntry(id: "e1", text: "One")
        let e2 = makeEntry(id: "e2", text: "Two")
        let e3 = makeEntry(id: "e3", text: "Three")
        let e4 = makeEntry(id: "e4", text: "Four")

        let first = try XCTUnwrap(rotator.advance(from: [e1, e2, e3]))
        rotator.onEntryAdded(id: e4.id)

        var cycleIds = [first.id]
        for _ in 0..<3 {
            let next = try XCTUnwrap(rotator.advance(from: [e1, e2, e3, e4]))
            cycleIds.append(next.id)
        }

        XCTAssertEqual(Set(cycleIds), Set(["e1", "e2", "e3", "e4"]))
    }

    func testIgnoresSoftDeletedEntriesDuringRotation() throws {
        let url = makeTempStateURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let rotator = DeckRotator(stateURL: url)
        let now = Date(timeIntervalSince1970: 1_765_800_000)
        let active1 = makeEntry(id: "a1", text: "Active 1")
        let deleted = Entry(
            id: "del-1",
            text: "Deleted",
            categoryId: DefaultCategory.sentencesId,
            createdAt: now,
            updatedAt: now,
            deletedAt: now
        )

        XCTAssertEqual(rotator.currentEntry(from: [active1, deleted])?.id, "a1")
        for _ in 0..<5 {
            XCTAssertEqual(rotator.advance(from: [active1, deleted])?.id, "a1")
        }
    }
}
