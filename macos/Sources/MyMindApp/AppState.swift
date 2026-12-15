import AppKit
import Combine
import Foundation
import MyMindCore
import ServiceManagement

@MainActor
public final class AppState: ObservableObject {
    private static let wakeSyncThresholdSeconds: TimeInterval = 5 * 60
    private static let debounceSyncSeconds: Double = 1.5
    private static let undoWindowSeconds: Double = 5.0
    private static let defaultLaunchSetupKey = "myMind.didAttemptDefaultLaunchAtLogin"

    @Published public private(set) var categories: [MyMindCore.Category] = []
    @Published public private(set) var entries: [Entry] = []
    @Published public var selectedCategoryId: String? = nil
    @Published public var searchQuery: String = ""
    @Published public private(set) var syncStatus: SyncStatus = .notConfigured
    @Published public private(set) var undoDeletedEntry: Entry? = nil
    @Published public private(set) var launchAtLogin: Bool = false
    @Published public private(set) var isGitHubConnected: Bool = false
    @Published public private(set) var pairingPayload: QRPairingPayload? = nil
    @Published public var lastErrorMessage: String? = nil

    public let store: LocalStore
    public let deck: DeckRotator
    public let wallpaperController: WallpaperController

    private let secretStore: any SecretStore
    private let syncCoordinator: SyncCoordinator

    private var lastSyncedAt: Date?
    private var lastWakeSyncAttemptAt: Date?
    private var connectionGeneration: UInt64 = 0
    private var debouncedSyncTask: Task<Void, Never>?
    private var undoTimerTask: Task<Void, Never>?
    private var wakeObservers: [NSObjectProtocol] = []

    public init(
        store: LocalStore? = nil,
        deck: DeckRotator? = nil,
        secretStore: any SecretStore = KeychainSecretStore(),
        gistClient: any GitHubGistClient = URLSessionGitHubGistClient(),
        wallpaperController: WallpaperController? = nil,
        startObservers: Bool = true
    ) {
        let appSupportDir = Self.applicationSupportDirectory()
        let resolvedStore = store ?? LocalStore(fileURL: appSupportDir.appendingPathComponent("mymind-data.json"))
        let resolvedDeck = deck ?? DeckRotator(stateURL: appSupportDir.appendingPathComponent("deck-state.json"))
        let resolvedWallpaperController = wallpaperController ?? WallpaperController(
            renderer: WallpaperRenderer(),
            outputDirectory: appSupportDir.appendingPathComponent("wallpapers", isDirectory: true)
        )

        self.store = resolvedStore
        self.deck = resolvedDeck
        self.secretStore = secretStore
        self.syncCoordinator = SyncCoordinator(store: resolvedStore, client: gistClient)
        self.wallpaperController = resolvedWallpaperController

        do {
            try reloadFromStore()
        } catch {
            lastErrorMessage = error.localizedDescription
        }

        if let credentials = secretStore.loadCredentials() {
            isGitHubConnected = true
            syncStatus = .idle(lastSynced: nil)
            if let gistId = credentials.gistId, !gistId.isEmpty {
                pairingPayload = QRPairingPayload(v: 1, token: credentials.token, gistId: gistId)
            }
        } else {
            isGitHubConnected = false
            syncStatus = .notConfigured
            pairingPayload = nil
        }

        configureInitialLaunchAtLoginIfNeeded(attemptRegistration: startObservers)

        if startObservers {
            startObserving()
            applyCurrentWallpaper()
            if isGitHubConnected {
                Task { @MainActor [weak self] in
                    await self?.syncNow()
                }
            }
        }
    }

    public var filteredEntries: [Entry] {
        let trimmedQuery = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        return entries.filter { entry in
            if let selectedCategoryId, entry.categoryId != selectedCategoryId {
                return false
            }
            if !trimmedQuery.isEmpty && !entry.text.localizedCaseInsensitiveContains(trimmedQuery) {
                return false
            }
            return true
        }
    }

    public func entryCount(for categoryId: String?) -> Int {
        guard let categoryId else {
            return entries.count
        }
        return entries.reduce(into: 0) { count, entry in
            if entry.categoryId == categoryId {
                count += 1
            }
        }
    }

    public func categoryName(for categoryId: String) -> String {
        categories.first(where: { $0.id == categoryId })?.name ?? DefaultCategory.sentencesName
    }

    @discardableResult
    public func addEntry(text: String, categoryId: String) -> Bool {
        let wasEmpty = entries.isEmpty
        do {
            let entry = try store.addEntry(text: text, categoryId: categoryId)
            deck.onEntryAdded(id: entry.id)
            try reloadFromStore()
            lastErrorMessage = nil
            if wasEmpty {
                applyCurrentWallpaper()
            }
            scheduleDebouncedSync()
            return true
        } catch {
            lastErrorMessage = error.localizedDescription
            return false
        }
    }

    @discardableResult
    public func bulkAdd(rawText: String, mode: BulkPasteMode, categoryId: String) -> Int {
        let items = BulkPasteParser.parse(rawText, mode: mode)
        guard !items.isEmpty else {
            return 0
        }

        let wasEmpty = entries.isEmpty
        var addedCount = 0
        let baseDate = Date()

        do {
            for (index, item) in items.enumerated() {
                let timestamp = baseDate.addingTimeInterval(Double(index) * 0.001)
                let entry = try store.addEntry(text: item, categoryId: categoryId, now: timestamp)
                deck.onEntryAdded(id: entry.id)
                addedCount += 1
            }
            try reloadFromStore()
            lastErrorMessage = nil
            if wasEmpty && addedCount > 0 {
                applyCurrentWallpaper()
            }
            if addedCount > 0 {
                scheduleDebouncedSync()
            }
            return addedCount
        } catch {
            try? reloadFromStore()
            if wasEmpty && addedCount > 0 {
                applyCurrentWallpaper()
            }
            if addedCount > 0 {
                scheduleDebouncedSync()
            }
            lastErrorMessage = error.localizedDescription
            return addedCount
        }
    }

    @discardableResult
    public func updateEntry(id: String, text: String, categoryId: String) -> Bool {
        let currentId = deck.currentEntry(from: entries)?.id
        do {
            try store.updateEntry(id: id, text: text, categoryId: categoryId)
            try reloadFromStore()
            lastErrorMessage = nil
            if currentId == id {
                applyCurrentWallpaper()
            }
            scheduleDebouncedSync()
            return true
        } catch {
            lastErrorMessage = error.localizedDescription
            return false
        }
    }

    public func deleteEntry(id: String) {
        let deletedEntry = entries.first(where: { $0.id == id })
        let currentBeforeId = deck.currentEntry(from: entries)?.id

        do {
            try store.deleteEntry(id: id)
            try reloadFromStore()
            lastErrorMessage = nil

            let nextAfterDelete = deck.onEntryDeleted(id: id, remaining: entries)
            if currentBeforeId == id || nextAfterDelete == nil {
                wallpaperController.applyCurrentEntry(nextAfterDelete)
            }

            undoTimerTask?.cancel()
            undoDeletedEntry = deletedEntry
            if deletedEntry != nil {
                undoTimerTask = Task { @MainActor [weak self] in
                    try? await Task.sleep(for: .seconds(Self.undoWindowSeconds))
                    guard !Task.isCancelled else { return }
                    self?.undoDeletedEntry = nil
                }
            }

            scheduleDebouncedSync()
        } catch {
            lastErrorMessage = error.localizedDescription
        }
    }

    public func undoDelete() {
        guard let entry = undoDeletedEntry else {
            return
        }

        undoTimerTask?.cancel()
        undoTimerTask = nil
        undoDeletedEntry = nil

        let wasEmpty = entries.isEmpty
        do {
            try store.restoreEntry(id: entry.id)
            deck.onEntryAdded(id: entry.id)
            try reloadFromStore()
            lastErrorMessage = nil
            if wasEmpty {
                applyCurrentWallpaper()
            }
            scheduleDebouncedSync()
        } catch {
            lastErrorMessage = error.localizedDescription
        }
    }

    @discardableResult
    public func addCategory(name: String) -> MyMindCore.Category? {
        do {
            let category = try store.addCategory(name: name)
            try reloadFromStore()
            lastErrorMessage = nil
            scheduleDebouncedSync()
            return category
        } catch {
            lastErrorMessage = error.localizedDescription
            return nil
        }
    }

    @discardableResult
    public func renameCategory(id: String, name: String) -> Bool {
        do {
            try store.renameCategory(id: id, name: name)
            try reloadFromStore()
            lastErrorMessage = nil
            scheduleDebouncedSync()
            return true
        } catch {
            lastErrorMessage = error.localizedDescription
            return false
        }
    }

    @discardableResult
    public func deleteCategory(id: String) -> Bool {
        do {
            try store.deleteCategory(id: id)
            if selectedCategoryId == id {
                selectedCategoryId = nil
            }
            try reloadFromStore()
            lastErrorMessage = nil
            scheduleDebouncedSync()
            return true
        } catch {
            lastErrorMessage = error.localizedDescription
            return false
        }
    }

    public func nextWallpaperNow() {
        let next = deck.advance(from: entries)
        wallpaperController.applyCurrentEntry(next)
    }

    public func applyCurrentWallpaper() {
        let current = deck.currentEntry(from: entries)
        wallpaperController.applyCurrentEntry(current)
    }

    public func connectGitHub(token: String, gistId: String? = nil) async {
        let trimmedToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedGistId = gistId?.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalizedGistId = (trimmedGistId?.isEmpty == true) ? nil : trimmedGistId

        guard !trimmedToken.isEmpty else {
            syncStatus = .error("GitHub token cannot be empty.")
            return
        }

        debouncedSyncTask?.cancel()
        debouncedSyncTask = nil
        connectionGeneration &+= 1
        let activeGeneration = connectionGeneration

        syncStatus = .syncing
        let outcome = await syncCoordinator.sync(token: trimmedToken, gistId: normalizedGistId)

        guard connectionGeneration == activeGeneration else {
            return
        }

        let resolvedGistId = outcome.gistId ?? normalizedGistId

        switch outcome.status {
        case .idle(let syncedDate):
            do {
                try secretStore.saveCredentials(token: trimmedToken, gistId: resolvedGistId)
                isGitHubConnected = true
                lastSyncedAt = syncedDate ?? Date()
                syncStatus = .idle(lastSynced: lastSyncedAt)
                if let resolvedGistId, !resolvedGistId.isEmpty {
                    pairingPayload = QRPairingPayload(v: 1, token: trimmedToken, gistId: resolvedGistId)
                } else {
                    pairingPayload = nil
                }
                try? reloadFromStore()
                if outcome.didChangeLocal {
                    applyCurrentWallpaper()
                }
            } catch {
                syncStatus = .error(error.localizedDescription)
            }

        case .offlineSavedLocally:
            do {
                try secretStore.saveCredentials(token: trimmedToken, gistId: resolvedGistId)
                isGitHubConnected = true
                syncStatus = .offlineSavedLocally
                if let resolvedGistId, !resolvedGistId.isEmpty {
                    pairingPayload = QRPairingPayload(v: 1, token: trimmedToken, gistId: resolvedGistId)
                } else {
                    pairingPayload = nil
                }
            } catch {
                syncStatus = .error(error.localizedDescription)
            }

        case .error(let message):
            let existingCredentials = secretStore.loadCredentials()
            isGitHubConnected = existingCredentials != nil
            if let existingCredentials, let existingGistId = existingCredentials.gistId, !existingGistId.isEmpty {
                pairingPayload = QRPairingPayload(v: 1, token: existingCredentials.token, gistId: existingGistId)
            } else {
                pairingPayload = nil
            }
            syncStatus = .error(message)

        case .notConfigured:
            isGitHubConnected = false
            pairingPayload = nil
            syncStatus = .notConfigured

        case .syncing:
            syncStatus = .syncing
        }
    }

    public func disconnectGitHub() {
        connectionGeneration &+= 1
        debouncedSyncTask?.cancel()
        debouncedSyncTask = nil

        do {
            try secretStore.clearCredentials()
            lastErrorMessage = nil
        } catch {
            lastErrorMessage = error.localizedDescription
        }

        isGitHubConnected = false
        pairingPayload = nil
        lastSyncedAt = nil
        syncStatus = .notConfigured
    }

    public func syncNow() async {
        guard let credentials = secretStore.loadCredentials() else {
            isGitHubConnected = false
            pairingPayload = nil
            syncStatus = .notConfigured
            return
        }

        let activeGeneration = connectionGeneration
        syncStatus = .syncing

        let outcome = await syncCoordinator.sync(token: credentials.token, gistId: credentials.gistId)

        guard connectionGeneration == activeGeneration, secretStore.loadCredentials() != nil else {
            return
        }

        let resolvedGistId = outcome.gistId ?? credentials.gistId
        if let resolvedGistId, !resolvedGistId.isEmpty {
            if resolvedGistId != credentials.gistId {
                try? secretStore.saveCredentials(token: credentials.token, gistId: resolvedGistId)
            }
            pairingPayload = QRPairingPayload(v: 1, token: credentials.token, gistId: resolvedGistId)
        }

        syncStatus = outcome.status
        if case .idle(let syncedDate) = outcome.status {
            lastSyncedAt = syncedDate ?? Date()
        }

        try? reloadFromStore()
        if outcome.didChangeLocal {
            applyCurrentWallpaper()
        }
    }

    public func onPopoverOpened() {
        guard isGitHubConnected else {
            return
        }
        if case .syncing = syncStatus {
            return
        }
        Task { @MainActor [weak self] in
            await self?.syncNow()
        }
    }

    public func setLaunchAtLogin(_ enabled: Bool) {
        guard Self.isRunningInAppBundle() else {
            launchAtLogin = false
            return
        }

        do {
            let service = SMAppService.mainApp
            if enabled {
                if service.status != .enabled {
                    try service.register()
                }
            } else {
                if service.status == .enabled || service.status == .requiresApproval {
                    try service.unregister()
                }
            }
            refreshLaunchAtLoginStatus()
            lastErrorMessage = nil
        } catch {
            refreshLaunchAtLoginStatus()
            lastErrorMessage = "Could not update Launch at Login: \(error.localizedDescription)"
        }
    }

    public func shutdown() {
        debouncedSyncTask?.cancel()
        debouncedSyncTask = nil
        undoTimerTask?.cancel()
        undoTimerTask = nil

        wallpaperController.stopObserving()

        let workspaceCenter = NSWorkspace.shared.notificationCenter
        for token in wakeObservers {
            workspaceCenter.removeObserver(token)
        }
        wakeObservers.removeAll()
    }

    private func startObserving() {
        wallpaperController.startObserving(
            onAdvanceTrigger: { [weak self] in
                self?.nextWallpaperNow()
            },
            onScreenParamsChanged: { [weak self] in
                self?.applyCurrentWallpaper()
            }
        )

        let workspaceCenter = NSWorkspace.shared.notificationCenter
        let wakeToken = workspaceCenter.addObserver(
            forName: NSWorkspace.didWakeNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Self.runOnMainActor { [weak self] in
                self?.handleWakeNotification(at: Date())
            }
        }
        wakeObservers.append(wakeToken)

        let screenWakeToken = workspaceCenter.addObserver(
            forName: NSWorkspace.screensDidWakeNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Self.runOnMainActor { [weak self] in
                self?.handleWakeNotification(at: Date())
            }
        }
        wakeObservers.append(screenWakeToken)
    }

    private func handleWakeNotification(at now: Date) {
        guard isGitHubConnected else {
            return
        }
        if case .syncing = syncStatus {
            return
        }
        if let lastSyncedAt, now.timeIntervalSince(lastSyncedAt) <= Self.wakeSyncThresholdSeconds {
            return
        }
        if let lastWakeSyncAttemptAt, now.timeIntervalSince(lastWakeSyncAttemptAt) < 10.0 {
            return
        }

        lastWakeSyncAttemptAt = now
        Task { @MainActor [weak self] in
            await self?.syncNow()
        }
    }

    private func scheduleDebouncedSync() {
        guard isGitHubConnected else {
            return
        }

        debouncedSyncTask?.cancel()
        debouncedSyncTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(Self.debounceSyncSeconds))
            guard !Task.isCancelled else {
                return
            }
            await self?.syncNow()
        }
    }

    private func reloadFromStore() throws {
        let doc = try store.load()
        categories = Self.sortCategories(doc.activeCategories)
        entries = doc.activeEntries.sorted { lhs, rhs in
            if lhs.createdAt != rhs.createdAt {
                return lhs.createdAt > rhs.createdAt
            }
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.id < rhs.id
        }

        if let selectedCategoryId, !categories.contains(where: { $0.id == selectedCategoryId }) {
            self.selectedCategoryId = nil
        }
    }

    private func configureInitialLaunchAtLoginIfNeeded(attemptRegistration: Bool) {
        guard Self.isRunningInAppBundle() else {
            launchAtLogin = false
            return
        }

        if attemptRegistration && !UserDefaults.standard.bool(forKey: Self.defaultLaunchSetupKey) {
            UserDefaults.standard.set(true, forKey: Self.defaultLaunchSetupKey)
            if SMAppService.mainApp.status == .notRegistered {
                try? SMAppService.mainApp.register()
            }
        }
        refreshLaunchAtLoginStatus()
    }

    private func refreshLaunchAtLoginStatus() {
        guard Self.isRunningInAppBundle() else {
            launchAtLogin = false
            return
        }
        let status = SMAppService.mainApp.status
        launchAtLogin = (status == .enabled || status == .requiresApproval)
    }

    private static func sortCategories(_ active: [MyMindCore.Category]) -> [MyMindCore.Category] {
        let defaultOrder: [String: Int] = [
            DefaultCategory.sentencesId: 0,
            DefaultCategory.idiomsId: 1,
            DefaultCategory.lyricsId: 2
        ]

        return active.sorted { lhs, rhs in
            let lOrder = defaultOrder[lhs.id]
            let rOrder = defaultOrder[rhs.id]
            switch (lOrder, rOrder) {
            case let (l?, r?):
                return l < r
            case (_?, nil):
                return true
            case (nil, _?):
                return false
            case (nil, nil):
                if lhs.createdAt != rhs.createdAt {
                    return lhs.createdAt < rhs.createdAt
                }
                let cmp = lhs.name.localizedCaseInsensitiveCompare(rhs.name)
                if cmp != .orderedSame {
                    return cmp == .orderedAscending
                }
                return lhs.id < rhs.id
            }
        }
    }

    private static func isRunningInAppBundle() -> Bool {
        Bundle.main.bundleURL.pathExtension == "app"
    }

    private static func applicationSupportDirectory() -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support", isDirectory: true)
        return base.appendingPathComponent("myMind", isDirectory: true)
    }

    private nonisolated static func runOnMainActor(_ work: @escaping @MainActor () -> Void) {
        if Thread.isMainThread {
            MainActor.assumeIsolated {
                work()
            }
        } else {
            Task { @MainActor in
                work()
            }
        }
    }
}
