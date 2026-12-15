import Foundation

public enum DefaultCategory {
    public static let sentencesId = "cat-sentences"
    public static let idiomsId = "cat-idioms"
    public static let lyricsId = "cat-lyrics"

    public static let sentencesName = "Sentences"
    public static let idiomsName = "Idioms"
    public static let lyricsName = "Lyrics"

    public static let allIds: Set<String> = [sentencesId, idiomsId, lyricsId]

    public static func makeDefaults(now: Date = Date()) -> [Category] {
        [
            Category(
                id: sentencesId,
                name: sentencesName,
                isDefault: true,
                createdAt: now,
                updatedAt: now,
                deletedAt: nil
            ),
            Category(
                id: idiomsId,
                name: idiomsName,
                isDefault: true,
                createdAt: now,
                updatedAt: now,
                deletedAt: nil
            ),
            Category(
                id: lyricsId,
                name: lyricsName,
                isDefault: true,
                createdAt: now,
                updatedAt: now,
                deletedAt: nil
            )
        ]
    }
}

public struct Category: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String
    public var name: String
    public var isDefault: Bool
    public var createdAt: Date
    public var updatedAt: Date
    public var deletedAt: Date?

    public init(
        id: String,
        name: String,
        isDefault: Bool,
        createdAt: Date,
        updatedAt: Date,
        deletedAt: Date? = nil
    ) {
        self.id = id
        self.name = name
        self.isDefault = isDefault
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.deletedAt = deletedAt
    }

    private enum CodingKeys: String, CodingKey {
        case id
        case name
        case isDefault
        case createdAt
        case updatedAt
        case deletedAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        name = try container.decode(String.self, forKey: .name)
        isDefault = try container.decode(Bool.self, forKey: .isDefault)
        createdAt = try container.decode(Date.self, forKey: .createdAt)
        updatedAt = try container.decode(Date.self, forKey: .updatedAt)
        deletedAt = try container.decodeIfPresent(Date.self, forKey: .deletedAt)
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(name, forKey: .name)
        try container.encode(isDefault, forKey: .isDefault)
        try container.encode(createdAt, forKey: .createdAt)
        try container.encode(updatedAt, forKey: .updatedAt)
        if let deletedAt {
            try container.encode(deletedAt, forKey: .deletedAt)
        } else {
            try container.encodeNil(forKey: .deletedAt)
        }
    }
}

public struct Entry: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String
    public var text: String
    public var categoryId: String
    public var createdAt: Date
    public var updatedAt: Date
    public var deletedAt: Date?

    public init(
        id: String,
        text: String,
        categoryId: String,
        createdAt: Date,
        updatedAt: Date,
        deletedAt: Date? = nil
    ) {
        self.id = id
        self.text = text
        self.categoryId = categoryId
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.deletedAt = deletedAt
    }

    private enum CodingKeys: String, CodingKey {
        case id
        case text
        case categoryId
        case createdAt
        case updatedAt
        case deletedAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        text = try container.decode(String.self, forKey: .text)
        categoryId = try container.decode(String.self, forKey: .categoryId)
        createdAt = try container.decode(Date.self, forKey: .createdAt)
        updatedAt = try container.decode(Date.self, forKey: .updatedAt)
        deletedAt = try container.decodeIfPresent(Date.self, forKey: .deletedAt)
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(id, forKey: .id)
        try container.encode(text, forKey: .text)
        try container.encode(categoryId, forKey: .categoryId)
        try container.encode(createdAt, forKey: .createdAt)
        try container.encode(updatedAt, forKey: .updatedAt)
        if let deletedAt {
            try container.encode(deletedAt, forKey: .deletedAt)
        } else {
            try container.encodeNil(forKey: .deletedAt)
        }
    }
}

public struct SyncDocument: Codable, Equatable, Sendable {
    public var schemaVersion: Int
    public var categories: [Category]
    public var entries: [Entry]

    public init(
        schemaVersion: Int = 1,
        categories: [Category],
        entries: [Entry]
    ) {
        self.schemaVersion = schemaVersion
        self.categories = categories
        self.entries = entries
    }

    public var activeCategories: [Category] {
        categories.filter { $0.deletedAt == nil }
    }

    public var activeEntries: [Entry] {
        entries.filter { $0.deletedAt == nil }
    }
}

public enum SyncStatus: Equatable, Sendable {
    case notConfigured
    case idle(lastSynced: Date?)
    case syncing
    case offlineSavedLocally
    case error(String)
}

public enum MyMindJSON: Sendable {
    public static func makeEncoder() -> JSONEncoder {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        encoder.dateEncodingStrategy = .custom { date, encoder in
            var container = encoder.singleValueContainer()
            try container.encode(formatISO8601UTC(date))
        }
        return encoder
    }

    public static func makeDecoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let container = try decoder.singleValueContainer()
            let raw = try container.decode(String.self)
            guard let date = parseISO8601UTC(raw) else {
                throw DecodingError.dataCorruptedError(
                    in: container,
                    debugDescription: "Invalid ISO-8601 date string: \(raw)"
                )
            }
            return date
        }
        return decoder
    }

    public static func encodeCanonical(_ document: SyncDocument) throws -> Data {
        let sorted = SyncDocument(
            schemaVersion: document.schemaVersion,
            categories: document.categories.sorted { $0.id < $1.id },
            entries: document.entries.sorted { $0.id < $1.id }
        )
        return try makeEncoder().encode(sorted)
    }

    public static func formatISO8601UTC(_ date: Date) -> String {
        let totalMillis = Int64((date.timeIntervalSince1970 * 1000.0).rounded())
        var seconds = totalMillis / 1000
        var millis = Int(totalMillis % 1000)
        if millis < 0 {
            seconds -= 1
            millis += 1000
        }

        let base = Date(timeIntervalSince1970: Double(seconds)).formatted(
            Date.ISO8601FormatStyle(
                includingFractionalSeconds: false,
                timeZone: .gmt
            )
        )
        guard millis != 0 else {
            return base
        }

        let digits = String(millis)
        let padding = String(repeating: "0", count: max(0, 3 - digits.count))
        return "\(base.dropLast()).\(padding)\(digits)Z"
    }

    public static func normalizeDate(_ date: Date) -> Date {
        let formatted = formatISO8601UTC(date)
        return parseISO8601UTC(formatted) ?? date
    }

    public static func parseISO8601UTC(_ raw: String) -> Date? {
        if let date = try? Date.ISO8601FormatStyle(includingFractionalSeconds: true, timeZone: .gmt).parse(raw) {
            return date
        }
        if let date = try? Date.ISO8601FormatStyle(includingFractionalSeconds: false, timeZone: .gmt).parse(raw) {
            return date
        }
        let fractionalFormatter = ISO8601DateFormatter()
        fractionalFormatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = fractionalFormatter.date(from: raw) {
            return date
        }
        let standardFormatter = ISO8601DateFormatter()
        standardFormatter.formatOptions = [.withInternetDateTime]
        return standardFormatter.date(from: raw)
    }
}
