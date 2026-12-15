import XCTest
import os
@testable import MyMindCore

private struct MergeFixtureFile: Decodable {
    let cases: [MergeFixtureCase]
}

private struct MergeFixtureCase: Decodable {
    let name: String
    let local: SyncDocument
    let remote: SyncDocument
    let expected: SyncDocument
}

private final class StubGitHubGistClient: GitHubGistClient, @unchecked Sendable {
    private let lock = NSLock()

    var findHandler: (@Sendable (String) async throws -> String?)?
    var createHandler: (@Sendable (String, String) async throws -> RemoteGist)?
    var fetchHandler: (@Sendable (String, String, String?) async throws -> GistFetchResult)?
    var updateHandler: (@Sendable (String, String, String) async throws -> RemoteGist)?

    private(set) var fetchIfNoneMatchHistory: [String?] = []
    private(set) var updateContents: [String] = []
    private(set) var createCount = 0

    func findMyMindGist(token: String) async throws -> String? {
        if let findHandler {
            return try await findHandler(token)
        }
        return nil
    }

    func createGist(token: String, content: String) async throws -> RemoteGist {
        lock.withLock { createCount += 1 }
        if let createHandler {
            return try await createHandler(token, content)
        }
        return RemoteGist(id: "created-gist", content: content, etag: "\"created-etag\"")
    }

    func fetchGist(token: String, gistId: String, ifNoneMatch: String?) async throws -> GistFetchResult {
        lock.withLock { fetchIfNoneMatchHistory.append(ifNoneMatch) }
        if let fetchHandler {
            return try await fetchHandler(token, gistId, ifNoneMatch)
        }
        return .notModified
    }

    func updateGist(token: String, gistId: String, content: String) async throws -> RemoteGist {
        lock.withLock { updateContents.append(content) }
        if let updateHandler {
            return try await updateHandler(token, gistId, content)
        }
        return RemoteGist(id: gistId, content: content, etag: "\"updated-etag\"")
    }
}

private final class MockURLProtocol: URLProtocol, @unchecked Sendable {
    nonisolated(unsafe) static var requestHandler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.requestHandler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        do {
            let (response, data) = try handler(request)
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

final class SyncEngineTests: XCTestCase {
    private func makeTempStoreURL() -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("mymind-sync-\(UUID().uuidString)", isDirectory: true)
        return dir.appendingPathComponent("mymind-data.json")
    }

    private func sharedFixturesURL() -> URL {
        URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // MyMindCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // macos
            .deletingLastPathComponent() // repo root
            .appendingPathComponent("shared/fixtures/sync-merge-fixtures.json")
    }

    func testSharedCrossPlatformMergeFixtures() throws {
        let fixtureURL = sharedFixturesURL()
        let data = try Data(contentsOf: fixtureURL)
        let fixtureFile = try MyMindJSON.makeDecoder().decode(MergeFixtureFile.self, from: data)

        let names = fixtureFile.cases.map(\.name)
        XCTAssertEqual(names, [
            "disjoint_adds",
            "lww_newer_wins",
            "offline_delete_tombstone_wins",
            "equal_timestamp_delete_tiebreak",
            "turkish_unicode_preserved"
        ])

        for testCase in fixtureFile.cases {
            let merged = SyncEngine.merge(local: testCase.local, remote: testCase.remote)
            XCTAssertEqual(merged, testCase.expected, "Merge mismatch in fixture case '\(testCase.name)'")

            // Idempotency and canonical encoding check.
            let reMerged = SyncEngine.merge(local: merged, remote: testCase.remote)
            XCTAssertEqual(reMerged, testCase.expected, "Re-merge failed for '\(testCase.name)'")
        }
    }

    func testCorruptedRemoteJsonPreservesLocalDataAndReturnsError() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        let saved = try store.addEntry(text: "Keep me safe locally", categoryId: DefaultCategory.sentencesId, now: t0)

        let client = StubGitHubGistClient()
        client.fetchHandler = { _, gistId, _ in
            .fetched(RemoteGist(id: gistId, content: "{corrupted json!!!", etag: "\"bad\""))
        }

        let coordinator = SyncCoordinator(store: store, client: client)
        let outcome = await coordinator.sync(token: "ghp_valid", gistId: "gist-123")

        guard case .error(let message) = outcome.status else {
            return XCTFail("Expected .error status, got \(outcome.status)")
        }
        XCTAssertFalse(message.isEmpty)
        XCTAssertFalse(outcome.didChangeLocal)

        let afterDoc = try store.load()
        XCTAssertEqual(afterDoc.entries, [saved])
    }

    func testHttp401ReturnsTokenExpiredMessageWithoutLosingLocalData() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        let saved = try store.addEntry(text: "Survives 401", categoryId: DefaultCategory.sentencesId, now: t0)

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MockURLProtocol.self]
        let session = URLSession(configuration: config)

        MockURLProtocol.requestHandler = { request in
            XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer ghp_expired")
            XCTAssertEqual(request.value(forHTTPHeaderField: "Accept"), "application/vnd.github+json")
            let response = HTTPURLResponse(
                url: request.url!,
                statusCode: 401,
                httpVersion: nil,
                headerFields: nil
            )!
            return (response, Data("{\"message\":\"Bad credentials\"}".utf8))
        }

        let client = URLSessionGitHubGistClient(session: session)
        let coordinator = SyncCoordinator(store: store, client: client)
        let outcome = await coordinator.sync(token: "ghp_expired", gistId: "gist-123")

        XCTAssertEqual(outcome.status, .error("GitHub token expired — reconnect in Settings"))
        XCTAssertFalse(outcome.didChangeLocal)
        XCTAssertEqual(try store.load().entries, [saved])
    }

    func testNetworkErrorReturnsOfflineSavedLocallyWithoutLosingLocalData() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        let saved = try store.addEntry(text: "Offline entry", categoryId: DefaultCategory.idiomsId, now: t0)

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MockURLProtocol.self]
        let session = URLSession(configuration: config)

        MockURLProtocol.requestHandler = { _ in
            throw URLError(.notConnectedToInternet)
        }

        let client = URLSessionGitHubGistClient(session: session)
        let coordinator = SyncCoordinator(store: store, client: client)
        let outcome = await coordinator.sync(token: "ghp_token", gistId: "gist-123")

        XCTAssertEqual(outcome.status, .offlineSavedLocally)
        XCTAssertFalse(outcome.didChangeLocal)
        XCTAssertEqual(try store.load().entries, [saved])
    }

    func testSkipsPatchWhenMergedEqualsRemoteAndUsesEtag() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        _ = try store.addEntry(text: "Already synced line", categoryId: DefaultCategory.sentencesId, now: t0)
        let canonicalDoc = SyncEngine.merge(local: try store.load(), remote: try store.load())
        let remoteContent = String(decoding: try MyMindJSON.makeEncoder().encode(canonicalDoc), as: UTF8.self)

        let client = StubGitHubGistClient()
        client.fetchHandler = { _, gistId, ifNoneMatch in
            if ifNoneMatch == "\"etag-v1\"" {
                return .notModified
            }
            return .fetched(RemoteGist(id: gistId, content: remoteContent, etag: "\"etag-v1\""))
        }

        let coordinator = SyncCoordinator(store: store, client: client)

        // First sync fetches remote, notices merged == remote, skips PATCH.
        let first = await coordinator.sync(token: "ghp_ok", gistId: "gist-1")
        guard case .idle(let syncedAt1) = first.status, syncedAt1 != nil else {
            return XCTFail("Expected .idle with timestamp, got \(first.status)")
        }
        XCTAssertEqual(client.fetchIfNoneMatchHistory, [nil])
        XCTAssertEqual(client.updateContents.count, 0)

        // Second sync sends If-None-Match ETag, gets 304 Not Modified, skips PATCH.
        let second = await coordinator.sync(token: "ghp_ok", gistId: "gist-1")
        guard case .idle = second.status else {
            return XCTFail("Expected .idle on 304, got \(second.status)")
        }
        XCTAssertEqual(client.fetchIfNoneMatchHistory, [nil, "\"etag-v1\""])
        XCTAssertEqual(client.updateContents.count, 0)

        // Local edit followed by 304 remote still PATCHes the local change.
        let t1 = Date(timeIntervalSince1970: 1_765_800_060)
        _ = try store.addEntry(text: "Edited offline after ETag", categoryId: DefaultCategory.lyricsId, now: t1)
        let third = await coordinator.sync(token: "ghp_ok", gistId: "gist-1")
        guard case .idle = third.status else {
            return XCTFail("Expected .idle after pushing local edit, got \(third.status)")
        }
        XCTAssertEqual(client.updateContents.count, 1)
    }

    func testURLSessionClientDiscoversOrCreatesPrivateGistWithExactHeaders() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        _ = try store.load()

        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MockURLProtocol.self]
        let session = URLSession(configuration: config)

        let callLog = NSLock()
        var recordedRequests: [(method: String, path: String, body: String?)] = []

        MockURLProtocol.requestHandler = { request in
            let bodyData: Data?
            if let stream = request.httpBodyStream {
                stream.open()
                var data = Data()
                let buf = UnsafeMutablePointer<UInt8>.allocate(capacity: 4096)
                defer { buf.deallocate(); stream.close() }
                while stream.hasBytesAvailable {
                    let read = stream.read(buf, maxLength: 4096)
                    if read > 0 { data.append(buf, count: read) } else { break }
                }
                bodyData = data
            } else {
                bodyData = request.httpBody
            }
            let bodyString = bodyData.flatMap { String(data: $0, encoding: .utf8) }
            callLog.withLock {
                recordedRequests.append((request.httpMethod ?? "", request.url?.path ?? "", bodyString))
            }

            XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer ghp_new")
            XCTAssertEqual(request.value(forHTTPHeaderField: "Accept"), "application/vnd.github+json")

            if request.httpMethod == "GET" && request.url?.path == "/gists" {
                let resp = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
                return (resp, Data("[]".utf8))
            }
            if request.httpMethod == "POST" && request.url?.path == "/gists" {
                let resp = HTTPURLResponse(
                    url: request.url!,
                    statusCode: 201,
                    httpVersion: nil,
                    headerFields: ["ETag": "\"created-1\""]
                )!
                let payload = """
                {
                  "id": "new-private-gist",
                  "description": "myMind Sync Data",
                  "files": {
                    "mymind-data.json": {
                      "content": "{\\"schemaVersion\\":1,\\"categories\\":[],\\"entries\\":[]}"
                    }
                  }
                }
                """
                return (resp, Data(payload.utf8))
            }
            XCTFail("Unexpected request: \(request.httpMethod ?? "") \(request.url?.absoluteString ?? "")")
            let resp = HTTPURLResponse(url: request.url!, statusCode: 500, httpVersion: nil, headerFields: nil)!
            return (resp, Data())
        }

        let client = URLSessionGitHubGistClient(session: session)
        let coordinator = SyncCoordinator(store: store, client: client)
        let outcome = await coordinator.sync(token: "ghp_new", gistId: nil)

        XCTAssertEqual(outcome.gistId, "new-private-gist")
        guard case .idle = outcome.status else {
            return XCTFail("Expected .idle, got \(outcome.status)")
        }

        XCTAssertEqual(recordedRequests.map(\.method), ["GET", "POST"])
        let postBody = try XCTUnwrap(recordedRequests.last?.body)
        XCTAssertTrue(postBody.contains("\"public\":false") || postBody.contains("\"public\" : false"))
        XCTAssertTrue(postBody.contains("myMind Sync Data"))
        XCTAssertTrue(postBody.contains("mymind-data.json"))
    }

    func testFindMyMindGistMatchesExactDescriptionAndFilenameAndEqualTimestampLiveTieBreak() async throws {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MockURLProtocol.self]
        let session = URLSession(configuration: config)

        MockURLProtocol.requestHandler = { request in
            let payload = """
            [
              {
                "id": "wrong-desc",
                "description": "Other Gist",
                "files": { "mymind-data.json": { "filename": "mymind-data.json" } }
              },
              {
                "id": "wrong-file",
                "description": "myMind Sync Data",
                "files": { "other.json": { "filename": "other.json" } }
              },
              {
                "id": "matching-gist",
                "description": "myMind Sync Data",
                "files": { "mymind-data.json": { "filename": "mymind-data.json" } }
              }
            ]
            """
            let resp = HTTPURLResponse(url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
            return (resp, Data(payload.utf8))
        }

        let client = URLSessionGitHubGistClient(session: session)
        let found = try await client.findMyMindGist(token: "ghp_ok")
        XCTAssertEqual(found, "matching-gist")

        // Equal-timestamp live tiebreak chooses lexicographically larger (text/name, categoryId).
        let t = Date(timeIntervalSince1970: 1_765_800_000)
        let catA = Category(id: "c1", name: "Alpha", isDefault: false, createdAt: t, updatedAt: t, deletedAt: nil)
        let catB = Category(id: "c1", name: "Zeta", isDefault: false, createdAt: t, updatedAt: t, deletedAt: nil)
        let entryA = Entry(id: "e1", text: "Alpha", categoryId: "cat-sentences", createdAt: t, updatedAt: t, deletedAt: nil)
        let entryB = Entry(id: "e1", text: "Zeta", categoryId: "cat-idioms", createdAt: t, updatedAt: t, deletedAt: nil)

        let merged = SyncEngine.merge(
            local: SyncDocument(schemaVersion: 1, categories: [catA], entries: [entryA]),
            remote: SyncDocument(schemaVersion: 1, categories: [catB], entries: [entryB])
        )
        XCTAssertEqual(merged.categories.first?.name, "Zeta")
        XCTAssertEqual(merged.entries.first?.text, "Zeta")
    }

    func testConcurrentLocalMutationDuringSyncIsNeverClobbered() async throws {
        let url = makeTempStoreURL()
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }

        let store = LocalStore(fileURL: url)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)
        // Seed initial entries so canonical encoding does meaningful work during merge/patch.
        for i in 0..<20 {
            _ = try store.addEntry(text: "Seeded entry \(i)", categoryId: DefaultCategory.sentencesId, now: t0)
        }

        let remoteEntry = Entry(
            id: "remote-entry-1",
            text: "Added remotely",
            categoryId: DefaultCategory.idiomsId,
            createdAt: t0,
            updatedAt: t0.addingTimeInterval(30),
            deletedAt: nil
        )
        let remoteDoc = SyncDocument(
            schemaVersion: 1,
            categories: DefaultCategory.makeDefaults(now: t0),
            entries: [remoteEntry]
        )
        let remoteContent = String(decoding: try MyMindJSON.makeEncoder().encode(remoteDoc), as: UTF8.self)

        let client = StubGitHubGistClient()
        let coordinator = SyncCoordinator(store: store, client: client)

        // Mutate store mid-fetch AND concurrently while sync merges and patches.
        let midFetchCreatedId = OSAllocatedUnfairLock<String?>(initialState: nil)
        client.fetchHandler = { _, gistId, _ in
            let added = try store.addEntry(
                text: "Added mid-fetch",
                categoryId: DefaultCategory.lyricsId,
                now: t0.addingTimeInterval(60)
            )
            midFetchCreatedId.withLock { $0 = added.id }
            return .fetched(RemoteGist(id: gistId, content: remoteContent, etag: "\"etag-race\""))
        }

        let concurrentIds = try await withThrowingTaskGroup(of: String?.self) { group in
            group.addTask {
                _ = await coordinator.sync(token: "ghp_ok", gistId: "gist-race")
                return nil
            }
            for i in 0..<30 {
                group.addTask {
                    try await Task.sleep(nanoseconds: UInt64(i % 5) * 200_000)
                    let created = try store.addEntry(
                        text: "Racing local write \(i)",
                        categoryId: DefaultCategory.sentencesId,
                        now: t0.addingTimeInterval(Double(100 + i))
                    )
                    return created.id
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

        // Follow-up sync confirms everything converges cleanly on both local and remote.
        client.fetchHandler = { _, gistId, _ in
            .fetched(RemoteGist(id: gistId, content: client.updateContents.last ?? remoteContent, etag: "\"etag-race-2\""))
        }
        let followUp = await coordinator.sync(token: "ghp_ok", gistId: "gist-race")
        guard case .idle = followUp.status else {
            return XCTFail("Expected .idle on follow-up sync, got \(followUp.status)")
        }

        let finalLocal = try store.load()
        let finalIds = Set(finalLocal.entries.map(\.id))
        let capturedMidFetchId = try XCTUnwrap(midFetchCreatedId.withLock { $0 })

        XCTAssertTrue(finalIds.contains(capturedMidFetchId), "Mid-fetch local entry was lost")
        XCTAssertTrue(finalIds.contains(remoteEntry.id), "Remote entry was lost")
        XCTAssertTrue(concurrentIds.isSubset(of: finalIds), "Concurrent local entries were overwritten by sync")
        XCTAssertEqual(finalLocal.entries.count, 20 + 1 + 1 + 30)
    }
}
