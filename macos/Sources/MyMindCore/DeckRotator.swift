import Foundation
import os

private struct DeckState: Codable, Equatable {
    var currentId: String?
    var remainingQueue: [String]
    var cycleSeenIds: [String]

    init(
        currentId: String? = nil,
        remainingQueue: [String] = [],
        cycleSeenIds: [String] = []
    ) {
        self.currentId = currentId
        self.remainingQueue = remainingQueue
        self.cycleSeenIds = cycleSeenIds
    }
}

public final class DeckRotator: Sendable {
    public let stateURL: URL
    private let lock = OSAllocatedUnfairLock<Void>()

    public init(stateURL: URL) {
        self.stateURL = stateURL
    }

    public func currentEntry(from entries: [Entry]) -> Entry? {
        lock.withLock {
            let active = entries.filter { $0.deletedAt == nil }
            guard !active.isEmpty else {
                saveState(DeckState())
                return nil
            }

            var state = loadState()
            let byId = Dictionary(uniqueKeysWithValues: active.map { ($0.id, $0) })
            reconcile(&state, activeIds: active.map(\.id))

            if let currentId = state.currentId, let current = byId[currentId] {
                saveState(state)
                return current
            }

            return popNextEntry(state: &state, active: active, byId: byId, avoiding: nil)
        }
    }

    public func advance(from entries: [Entry]) -> Entry? {
        lock.withLock {
            let active = entries.filter { $0.deletedAt == nil }
            guard !active.isEmpty else {
                saveState(DeckState())
                return nil
            }

            var state = loadState()
            let byId = Dictionary(uniqueKeysWithValues: active.map { ($0.id, $0) })
            let previousId = state.currentId
            reconcile(&state, activeIds: active.map(\.id))

            return popNextEntry(state: &state, active: active, byId: byId, avoiding: previousId)
        }
    }

    public func onEntryAdded(id: String) {
        lock.withLock {
            var state = loadState()
            state.cycleSeenIds.removeAll { $0 == id }
            if state.currentId != id && !state.remainingQueue.contains(id) {
                let insertionIndex = Int.random(in: 0...state.remainingQueue.count)
                state.remainingQueue.insert(id, at: insertionIndex)
            }
            saveState(state)
        }
    }

    public func onEntryDeleted(id: String, remaining entries: [Entry]) -> Entry? {
        lock.withLock {
            var state = loadState()
            let wasCurrent = (state.currentId == id)
            if wasCurrent {
                state.currentId = nil
            }
            state.remainingQueue.removeAll { $0 == id }
            state.cycleSeenIds.removeAll { $0 == id }

            let active = entries.filter { $0.deletedAt == nil && $0.id != id }
            guard !active.isEmpty else {
                saveState(DeckState())
                return nil
            }

            let byId = Dictionary(uniqueKeysWithValues: active.map { ($0.id, $0) })
            reconcile(&state, activeIds: active.map(\.id))

            if !wasCurrent, let currentId = state.currentId, let current = byId[currentId] {
                saveState(state)
                return current
            }

            return popNextEntry(state: &state, active: active, byId: byId, avoiding: id)
        }
    }

    private func popNextEntry(
        state: inout DeckState,
        active: [Entry],
        byId: [String: Entry],
        avoiding previousId: String?
    ) -> Entry? {
        if state.remainingQueue.isEmpty {
            state.remainingQueue = makeFreshDeck(activeIds: active.map(\.id), avoiding: previousId)
            state.cycleSeenIds = []
        }

        let nextId = state.remainingQueue.removeFirst()
        state.currentId = nextId
        if !state.cycleSeenIds.contains(nextId) {
            state.cycleSeenIds.append(nextId)
        }
        saveState(state)
        return byId[nextId]
    }

    private func reconcile(_ state: inout DeckState, activeIds: [String]) {
        let activeSet = Set(activeIds)

        if let currentId = state.currentId, !activeSet.contains(currentId) {
            state.currentId = nil
        }

        var seenSet = Set<String>()
        state.cycleSeenIds = state.cycleSeenIds.filter { id in
            guard activeSet.contains(id), !seenSet.contains(id) else { return false }
            seenSet.insert(id)
            return true
        }

        if let currentId = state.currentId, !seenSet.contains(currentId) {
            state.cycleSeenIds.append(currentId)
            seenSet.insert(currentId)
        }

        var queuedSet = Set<String>()
        state.remainingQueue = state.remainingQueue.filter { id in
            guard activeSet.contains(id),
                  id != state.currentId,
                  !seenSet.contains(id),
                  !queuedSet.contains(id) else {
                return false
            }
            queuedSet.insert(id)
            return true
        }

        for id in activeIds where id != state.currentId && !seenSet.contains(id) && !queuedSet.contains(id) {
            let insertionIndex = Int.random(in: 0...state.remainingQueue.count)
            state.remainingQueue.insert(id, at: insertionIndex)
            queuedSet.insert(id)
        }
    }

    private func makeFreshDeck(activeIds: [String], avoiding previousId: String?) -> [String] {
        var uniqueIds: [String] = []
        var seen = Set<String>()
        for id in activeIds where seen.insert(id).inserted {
            uniqueIds.append(id)
        }

        var shuffled = uniqueIds.shuffled()
        if shuffled.count >= 2, let previousId, shuffled.first == previousId {
            let swapIndex = Int.random(in: 1..<shuffled.count)
            shuffled.swapAt(0, swapIndex)
        }
        return shuffled
    }

    private func loadState() -> DeckState {
        guard FileManager.default.fileExists(atPath: stateURL.path),
              let data = try? Data(contentsOf: stateURL),
              let decoded = try? JSONDecoder().decode(DeckState.self, from: data) else {
            return DeckState()
        }
        return decoded
    }

    private func saveState(_ state: DeckState) {
        let directory = stateURL.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        if let data = try? JSONEncoder().encode(state) {
            try? data.write(to: stateURL, options: [.atomic])
        }
    }
}
