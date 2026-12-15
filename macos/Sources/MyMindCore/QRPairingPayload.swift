import CoreGraphics
import CoreImage
import Foundation

public enum QRPairingPayloadError: Error, Equatable, LocalizedError, Sendable {
    case unsupportedVersion(Int)
    case emptyToken
    case emptyGistId
    case invalidJSON
    case encodingFailed

    public var errorDescription: String? {
        switch self {
        case .unsupportedVersion(let version):
            return "Unsupported QR pairing version: \(version)"
        case .emptyToken:
            return "QR pairing payload token cannot be empty."
        case .emptyGistId:
            return "QR pairing payload gistId cannot be empty."
        case .invalidJSON:
            return "QR pairing payload is not valid JSON."
        case .encodingFailed:
            return "Failed to encode QR pairing payload."
        }
    }
}

public struct QRPairingPayload: Codable, Equatable, Sendable {
    public static let currentVersion = 1

    public var v: Int
    public var token: String
    public var gistId: String

    private enum CodingKeys: String, CodingKey {
        case v
        case token
        case gistId
    }

    public init(v: Int = QRPairingPayload.currentVersion, token: String, gistId: String) {
        self.v = v
        self.token = token
        self.gistId = gistId
    }

    public func encode() throws -> String {
        let normalized = try validated()
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        guard let data = try? encoder.encode(normalized),
              let string = String(data: data, encoding: .utf8) else {
            throw QRPairingPayloadError.encodingFailed
        }
        return string
    }

    public static func decode(_ raw: String) throws -> QRPairingPayload {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let data = trimmed.data(using: .utf8), !data.isEmpty else {
            throw QRPairingPayloadError.invalidJSON
        }

        let decoded: QRPairingPayload
        do {
            decoded = try JSONDecoder().decode(QRPairingPayload.self, from: data)
        } catch {
            throw QRPairingPayloadError.invalidJSON
        }

        return try decoded.validated()
    }

    public func renderQRImage(size: CGFloat = 240) -> CGImage? {
        guard size.isFinite, size > 0, size <= 16_384,
              let encoded = try? encode(),
              let messageData = encoded.data(using: .utf8),
              let filter = CIFilter(name: "CIQRCodeGenerator") else {
            return nil
        }

        filter.setValue(messageData, forKey: "inputMessage")
        filter.setValue("M", forKey: "inputCorrectionLevel")

        guard let outputImage = filter.outputImage else {
            return nil
        }

        let extent = outputImage.extent.integral
        guard extent.width > 0, extent.height > 0 else {
            return nil
        }

        let ciContext = CIContext(options: [.useSoftwareRenderer: false])
        guard let baseQR = ciContext.createCGImage(outputImage, from: extent) else {
            return nil
        }

        let targetPixels = max(1, Int(size.rounded()))
        guard let colorSpace = CGColorSpace(name: CGColorSpace.sRGB) else {
            return nil
        }

        let bitmapInfo = CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.premultipliedLast.rawValue
        guard let context = CGContext(
            data: nil,
            width: targetPixels,
            height: targetPixels,
            bitsPerComponent: 8,
            bytesPerRow: targetPixels * 4,
            space: colorSpace,
            bitmapInfo: bitmapInfo
        ) else {
            return nil
        }

        let white = CGColor(colorSpace: colorSpace, components: [1, 1, 1, 1]) ?? CGColor(gray: 1.0, alpha: 1.0)
        context.setFillColor(white)
        context.fill(CGRect(x: 0, y: 0, width: targetPixels, height: targetPixels))
        context.interpolationQuality = .none

        let moduleWidth = Int(extent.width)
        let drawRect: CGRect
        if targetPixels >= moduleWidth {
            let paddedModules = targetPixels >= (moduleWidth + 2) ? (moduleWidth + 2) : moduleWidth
            let scale = max(1, targetPixels / paddedModules)
            let side = moduleWidth * scale
            let origin = (targetPixels - side) / 2
            drawRect = CGRect(x: origin, y: origin, width: side, height: side)
        } else {
            drawRect = CGRect(x: 0, y: 0, width: targetPixels, height: targetPixels)
        }

        context.draw(baseQR, in: drawRect)
        return context.makeImage()
    }

    private func validated() throws -> QRPairingPayload {
        guard v == Self.currentVersion else {
            throw QRPairingPayloadError.unsupportedVersion(v)
        }

        let trimmedToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedToken.isEmpty else {
            throw QRPairingPayloadError.emptyToken
        }

        let trimmedGistId = gistId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedGistId.isEmpty else {
            throw QRPairingPayloadError.emptyGistId
        }

        return QRPairingPayload(v: v, token: trimmedToken, gistId: trimmedGistId)
    }
}
