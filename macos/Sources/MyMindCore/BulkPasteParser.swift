import Foundation

public enum BulkPasteMode: String, CaseIterable, Sendable {
    case byLine
    case byBlankLine
}

public enum BulkPasteParser: Sendable {
    public static func parse(_ raw: String, mode: BulkPasteMode) -> [String] {
        let normalized = raw
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")

        let lines = normalized.components(separatedBy: "\n")

        switch mode {
        case .byLine:
            return lines
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }

        case .byBlankLine:
            var results: [String] = []
            var currentBlock: [String] = []

            for line in lines {
                let trimmed = line.trimmingCharacters(in: .whitespaces)
                if trimmed.isEmpty {
                    if !currentBlock.isEmpty {
                        results.append(currentBlock.joined(separator: "\n"))
                        currentBlock.removeAll(keepingCapacity: true)
                    }
                } else {
                    currentBlock.append(trimmed)
                }
            }

            if !currentBlock.isEmpty {
                results.append(currentBlock.joined(separator: "\n"))
            }

            return results
        }
    }
}
