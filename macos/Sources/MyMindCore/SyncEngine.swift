import Foundation

public struct RemoteGist: Equatable, Sendable {
    public var id: String
    public var content: String
    public var etag: String?

    public init(id: String, content: String, etag: String? = nil) {
        self.id = id
        self.content = content
        self.etag = etag
    }
}

public enum GistFetchResult: Equatable, Sendable {
    case fetched(RemoteGist)
    case notModified
}

public enum GitHubGistError: Error, Equatable, LocalizedError, Sendable {
    case unauthorized
    case notFound
    case httpError(statusCode: Int, message: String?)
    case invalidResponse
    case missingDataFile
    case emptyResponseContent

    public var errorDescription: String? {
        switch self {
        case .unauthorized:
            return "GitHub token expired — reconnect in Settings"
        case .notFound:
            return "GitHub sync Gist not found — reconnect in Settings"
        case .httpError(let statusCode, let message):
            if let message, !message.isEmpty {
                return "GitHub sync failed (HTTP \(statusCode)): \(message)"
            }
            return "GitHub sync failed (HTTP \(statusCode))"
        case .invalidResponse:
            return "Unexpected response from GitHub"
        case .missingDataFile:
            return "Remote sync Gist is missing \(URLSessionGitHubGistClient.dataFileName)"
        case .emptyResponseContent:
            return "Remote sync file is empty"
        }
    }
}

public protocol GitHubGistClient: Sendable {
    func findMyMindGist(token: String) async throws -> String?
    func createGist(token: String, content: String) async throws -> RemoteGist
    func fetchGist(token: String, gistId: String, ifNoneMatch: String?) async throws -> GistFetchResult
    func updateGist(token: String, gistId: String, content: String) async throws -> RemoteGist
}

public struct SyncOutcome: Equatable, Sendable {
    public var status: SyncStatus
    public var gistId: String?
    public var document: SyncDocument?
    public var didChangeLocal: Bool

    public init(
        status: SyncStatus,
        gistId: String?,
        document: SyncDocument?,
        didChangeLocal: Bool
    ) {
        self.status = status
        self.gistId = gistId
        self.document = document
        self.didChangeLocal = didChangeLocal
    }
}

public enum SyncEngine: Sendable {
    public static func merge(local: SyncDocument, remote: SyncDocument) -> SyncDocument {
        SyncDocument(
            schemaVersion: max(local.schemaVersion, remote.schemaVersion),
            categories: mergeRecords(local.categories, remote.categories, pickWinner: pickWinner),
            entries: mergeRecords(local.entries, remote.entries, pickWinner: pickWinner)
        )
    }

    private static func mergeRecords<T: Identifiable>(
        _ local: [T],
        _ remote: [T],
        pickWinner: (T, T) -> T
    ) -> [T] where T.ID == String {
        var merged: [String: T] = [:]
        for record in local + remote {
            merged[record.id] = merged[record.id].map { pickWinner($0, record) } ?? record
        }
        return merged.values.sorted { $0.id < $1.id }
    }

    private static func pickWinner(_ lhs: Category, _ rhs: Category) -> Category {
        if lhs.updatedAt != rhs.updatedAt {
            return lhs.updatedAt > rhs.updatedAt ? lhs : rhs
        }

        let lhsDeleted = lhs.deletedAt != nil
        let rhsDeleted = rhs.deletedAt != nil
        if lhsDeleted != rhsDeleted {
            return lhsDeleted ? lhs : rhs
        }

        if lhs.name != rhs.name {
            return lhs.name > rhs.name ? lhs : rhs
        }
        if lhs.isDefault != rhs.isDefault {
            return lhs.isDefault ? lhs : rhs
        }
        if let lDel = lhs.deletedAt, let rDel = rhs.deletedAt, lDel != rDel {
            return lDel > rDel ? lhs : rhs
        }
        if lhs.createdAt != rhs.createdAt {
            return lhs.createdAt > rhs.createdAt ? lhs : rhs
        }
        return lhs
    }

    private static func pickWinner(_ lhs: Entry, _ rhs: Entry) -> Entry {
        if lhs.updatedAt != rhs.updatedAt {
            return lhs.updatedAt > rhs.updatedAt ? lhs : rhs
        }

        let lhsDeleted = lhs.deletedAt != nil
        let rhsDeleted = rhs.deletedAt != nil
        if lhsDeleted != rhsDeleted {
            return lhsDeleted ? lhs : rhs
        }

        if lhs.text != rhs.text {
            return lhs.text > rhs.text ? lhs : rhs
        }
        if lhs.categoryId != rhs.categoryId {
            return lhs.categoryId > rhs.categoryId ? lhs : rhs
        }
        if let lDel = lhs.deletedAt, let rDel = rhs.deletedAt, lDel != rDel {
            return lDel > rDel ? lhs : rhs
        }
        if lhs.createdAt != rhs.createdAt {
            return lhs.createdAt > rhs.createdAt ? lhs : rhs
        }
        return lhs
    }
}

public final class URLSessionGitHubGistClient: GitHubGistClient, Sendable {
    public static let gistDescription = "myMind Sync Data"
    public static let dataFileName = "mymind-data.json"

    private let session: URLSession
    private let baseURL: URL

    public init(
        session: URLSession = .shared,
        baseURL: URL = URL(string: "https://api.github.com")!
    ) {
        self.session = session
        self.baseURL = baseURL
    }

    public func findMyMindGist(token: String) async throws -> String? {
        for page in 1...10 {
            var components = URLComponents(
                url: baseURL.appendingPathComponent("gists"),
                resolvingAgainstBaseURL: false
            )!
            components.queryItems = [
                URLQueryItem(name: "per_page", value: "100"),
                URLQueryItem(name: "page", value: String(page))
            ]

            guard let url = components.url else {
                throw GitHubGistError.invalidResponse
            }

            let request = makeRequest(url: url, method: "GET", token: token)
            let (data, http) = try await perform(request)
            try validateStatus(http: http, data: data, allowNotModified: false)

            let list = try JSONDecoder().decode([GistSummaryPayload].self, from: data)
            if let match = list.first(where: {
                $0.description == Self.gistDescription && $0.files[Self.dataFileName] != nil
            }) {
                return match.id
            }

            if list.count < 100 {
                break
            }
        }
        return nil
    }

    public func createGist(token: String, content: String) async throws -> RemoteGist {
        let url = baseURL.appendingPathComponent("gists")
        let payload = CreateGistRequest(
            description: Self.gistDescription,
            isPublic: false,
            files: [Self.dataFileName: GistFileContentPayload(content: content)]
        )
        var request = makeRequest(url: url, method: "POST", token: token)
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(payload)

        let (data, http) = try await perform(request)
        try validateStatus(http: http, data: data, allowNotModified: false)

        let decoded = try JSONDecoder().decode(GistDetailPayload.self, from: data)
        let returnedContent = decoded.files[Self.dataFileName]?.content ?? content
        let etag = http.value(forHTTPHeaderField: "ETag")
        return RemoteGist(id: decoded.id, content: returnedContent, etag: etag)
    }

    public func fetchGist(
        token: String,
        gistId: String,
        ifNoneMatch: String?
    ) async throws -> GistFetchResult {
        let url = baseURL.appendingPathComponent("gists").appendingPathComponent(gistId)
        var request = makeRequest(url: url, method: "GET", token: token)
        if let ifNoneMatch, !ifNoneMatch.isEmpty {
            request.setValue(ifNoneMatch, forHTTPHeaderField: "If-None-Match")
        }

        let (data, http) = try await perform(request)
        if http.statusCode == 304 {
            return .notModified
        }
        try validateStatus(http: http, data: data, allowNotModified: true)

        let decoded = try JSONDecoder().decode(GistDetailPayload.self, from: data)
        guard let file = decoded.files[Self.dataFileName] else {
            throw GitHubGistError.missingDataFile
        }

        let content: String
        if file.truncated == true, let rawURLString = file.rawURL, let rawURL = URL(string: rawURLString) {
            var rawRequest = makeRequest(url: rawURL, method: "GET", token: token)
            rawRequest.setValue("text/plain; charset=utf-8", forHTTPHeaderField: "Accept")
            let (rawData, rawHTTP) = try await perform(rawRequest)
            try validateStatus(http: rawHTTP, data: rawData, allowNotModified: false)
            guard let rawText = String(data: rawData, encoding: .utf8) else {
                throw GitHubGistError.invalidResponse
            }
            content = rawText
        } else if let directContent = file.content {
            content = directContent
        } else {
            throw GitHubGistError.emptyResponseContent
        }

        let etag = http.value(forHTTPHeaderField: "ETag")
        return .fetched(RemoteGist(id: decoded.id, content: content, etag: etag))
    }

    public func updateGist(token: String, gistId: String, content: String) async throws -> RemoteGist {
        let url = baseURL.appendingPathComponent("gists").appendingPathComponent(gistId)
        let payload = UpdateGistRequest(
            description: Self.gistDescription,
            files: [Self.dataFileName: GistFileContentPayload(content: content)]
        )
        var request = makeRequest(url: url, method: "PATCH", token: token)
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(payload)

        let (data, http) = try await perform(request)
        try validateStatus(http: http, data: data, allowNotModified: false)

        let decoded = try JSONDecoder().decode(GistDetailPayload.self, from: data)
        let returnedContent = decoded.files[Self.dataFileName]?.content ?? content
        let etag = http.value(forHTTPHeaderField: "ETag")
        return RemoteGist(id: decoded.id, content: returnedContent, etag: etag)
    }

    private func makeRequest(url: URL, method: String, token: String) -> URLRequest {
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")
        request.setValue("myMind-macOS", forHTTPHeaderField: "User-Agent")
        return request
    }

    private func perform(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw GitHubGistError.invalidResponse
        }
        return (data, http)
    }

    private func validateStatus(http: HTTPURLResponse, data: Data, allowNotModified: Bool) throws {
        if allowNotModified && http.statusCode == 304 {
            return
        }
        if (200...299).contains(http.statusCode) {
            return
        }
        if http.statusCode == 401 || http.statusCode == 403 {
            throw GitHubGistError.unauthorized
        }
        if http.statusCode == 404 {
            throw GitHubGistError.notFound
        }

        let apiError = try? JSONDecoder().decode(GitHubErrorPayload.self, from: data)
        throw GitHubGistError.httpError(statusCode: http.statusCode, message: apiError?.message)
    }
}

public actor SyncCoordinator {
    private let store: LocalStore
    private let client: GitHubGistClient
    private var etagByGistId: [String: String] = [:]
    private var cachedRemoteDocByGistId: [String: SyncDocument] = [:]
    private var activeSyncTask: Task<SyncOutcome, Never>?

    public init(store: LocalStore, client: GitHubGistClient) {
        self.store = store
        self.client = client
    }

    public func sync(token: String, gistId: String?) async -> SyncOutcome {
        let previousTask = activeSyncTask
        let task = Task<SyncOutcome, Never> {
            if let previousTask {
                _ = await previousTask.value
            }
            return await self.performSync(token: token, gistId: gistId)
        }
        activeSyncTask = task
        let result = await task.value
        if activeSyncTask == task {
            activeSyncTask = nil
        }
        return result
    }

    private func performSync(token: String, gistId: String?) async -> SyncOutcome {
        let trimmedToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedToken.isEmpty else {
            return SyncOutcome(status: .notConfigured, gistId: gistId, document: nil, didChangeLocal: false)
        }

        let initialLocal: SyncDocument
        do {
            initialLocal = try store.load()
        } catch {
            return SyncOutcome(
                status: .error("Failed to load local data: \(error.localizedDescription)"),
                gistId: gistId,
                document: nil,
                didChangeLocal: false
            )
        }

        var resolvedGistIdForError = gistId
        do {
            let resolvedGistId: String
            if let gistId, !gistId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                resolvedGistId = gistId.trimmingCharacters(in: .whitespacesAndNewlines)
            } else if let discoveredId = try await client.findMyMindGist(token: trimmedToken) {
                resolvedGistId = discoveredId
            } else {
                let latestLocal = try store.load()
                let canonicalBytes = try MyMindJSON.encodeCanonical(latestLocal)
                let content = String(decoding: canonicalBytes, as: UTF8.self)
                let created = try await client.createGist(token: trimmedToken, content: content)
                let canonicalLocal = SyncEngine.merge(local: latestLocal, remote: latestLocal)
                if let etag = created.etag {
                    etagByGistId[created.id] = etag
                }
                cachedRemoteDocByGistId[created.id] = canonicalLocal
                return SyncOutcome(
                    status: .idle(lastSynced: Date()),
                    gistId: created.id,
                    document: latestLocal,
                    didChangeLocal: false
                )
            }
            resolvedGistIdForError = resolvedGistId

            let fetchResult = try await client.fetchGist(
                token: trimmedToken,
                gistId: resolvedGistId,
                ifNoneMatch: etagByGistId[resolvedGistId]
            )

            let remoteDoc: SyncDocument
            switch fetchResult {
            case .notModified:
                if let cached = cachedRemoteDocByGistId[resolvedGistId] {
                    remoteDoc = cached
                } else {
                    let freshResult = try await client.fetchGist(
                        token: trimmedToken,
                        gistId: resolvedGistId,
                        ifNoneMatch: nil
                    )
                    guard case .fetched(let gist) = freshResult else {
                        return SyncOutcome(
                            status: .idle(lastSynced: Date()),
                            gistId: resolvedGistId,
                            document: initialLocal,
                            didChangeLocal: false
                        )
                    }
                    remoteDoc = try decodeRemoteDocument(from: gist.content)
                    if let etag = gist.etag {
                        etagByGistId[resolvedGistId] = etag
                    }
                    cachedRemoteDocByGistId[resolvedGistId] = remoteDoc
                }

            case .fetched(let gist):
                remoteDoc = try decodeRemoteDocument(from: gist.content)
                if let etag = gist.etag {
                    etagByGistId[resolvedGistId] = etag
                }
                cachedRemoteDocByGistId[resolvedGistId] = remoteDoc
            }

            let latestLocal = try store.load()
            let merged = SyncEngine.merge(local: latestLocal, remote: remoteDoc)

            let mergedBytes = try MyMindJSON.encodeCanonical(merged)
            let localBytes = try MyMindJSON.encodeCanonical(latestLocal)
            let remoteBytes = try MyMindJSON.encodeCanonical(remoteDoc)

            var didChangeLocal = false
            if merged != latestLocal {
                try store.save(merged)
                didChangeLocal = mergedBytes != localBytes || Set(merged.entries) != Set(latestLocal.entries) || Set(merged.categories) != Set(latestLocal.categories)
            }

            if mergedBytes != remoteBytes {
                let patchContent = String(decoding: mergedBytes, as: UTF8.self)
                let updated = try await client.updateGist(
                    token: trimmedToken,
                    gistId: resolvedGistId,
                    content: patchContent
                )
                if let etag = updated.etag {
                    etagByGistId[resolvedGistId] = etag
                }
                cachedRemoteDocByGistId[resolvedGistId] = merged
            }

            return SyncOutcome(
                status: .idle(lastSynced: Date()),
                gistId: resolvedGistId,
                document: merged,
                didChangeLocal: didChangeLocal
            )
        } catch {
            return SyncOutcome(
                status: mapSyncError(error),
                gistId: resolvedGistIdForError,
                document: nil,
                didChangeLocal: false
            )
        }
    }

    private func decodeRemoteDocument(from rawContent: String) throws -> SyncDocument {
        let data = Data(rawContent.utf8)
        let decoded = try MyMindJSON.makeDecoder().decode(SyncDocument.self, from: data)
        guard decoded.schemaVersion == 1 else {
            throw RemoteSyncDataError.unsupportedSchemaVersion(decoded.schemaVersion)
        }
        return decoded
    }

    private func mapSyncError(_ error: Error) -> SyncStatus {
        if let gistError = error as? GitHubGistError {
            switch gistError {
            case .unauthorized:
                return .error("GitHub token expired — reconnect in Settings")
            default:
                return .error(gistError.localizedDescription)
            }
        }

        if error is DecodingError || error is RemoteSyncDataError {
            if let remoteError = error as? RemoteSyncDataError {
                return .error(remoteError.localizedDescription)
            }
            return .error("Remote sync data is corrupted — local data kept safe")
        }

        if error is URLError {
            return .offlineSavedLocally
        }
        let nsError = error as NSError
        if nsError.domain == NSURLErrorDomain {
            return .offlineSavedLocally
        }

        return .error(error.localizedDescription)
    }
}

private enum RemoteSyncDataError: Error, LocalizedError {
    case unsupportedSchemaVersion(Int)

    var errorDescription: String? {
        switch self {
        case .unsupportedSchemaVersion(let version):
            return "Unsupported remote sync schema version \(version) — local data kept safe"
        }
    }
}

private struct GistSummaryPayload: Decodable {
    let id: String
    let description: String?
    let files: [String: GistSummaryFilePayload]
}

private struct GistSummaryFilePayload: Decodable {
    let filename: String?
}

private struct GistDetailPayload: Decodable {
    let id: String
    let description: String?
    let files: [String: GistDetailFilePayload]
}

private struct GistDetailFilePayload: Decodable {
    let content: String?
    let truncated: Bool?
    let rawURL: String?

    enum CodingKeys: String, CodingKey {
        case content
        case truncated
        case rawURL = "raw_url"
    }
}

private struct CreateGistRequest: Encodable {
    let description: String
    let isPublic: Bool
    let files: [String: GistFileContentPayload]

    enum CodingKeys: String, CodingKey {
        case description
        case isPublic = "public"
        case files
    }
}

private struct UpdateGistRequest: Encodable {
    let description: String
    let files: [String: GistFileContentPayload]
}

private struct GistFileContentPayload: Encodable {
    let content: String
}

private struct GitHubErrorPayload: Decodable {
    let message: String?
}
