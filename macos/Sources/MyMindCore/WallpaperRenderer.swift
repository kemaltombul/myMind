import CoreGraphics
import CoreText
import Foundation
import ImageIO
import os
import UniformTypeIdentifiers

public enum WallpaperSpec: Sendable {
    public static let backgroundHex: UInt32 = 0x1E1F22
    public static let textHex: UInt32 = 0xECEEF2
    public static let leftInsetRatio: CGFloat = 0.07
    public static let bottomInsetRatio: CGFloat = 0.13
    public static let topInsetRatio: CGFloat = 0.10
    public static let maxWidthRatio: CGFloat = 0.46
    public static let lineHeightMultiple: CGFloat = 1.45
    public static let initialFontHeightRatio: CGFloat = 0.036
    public static let fontSizeStep: CGFloat = 2.0
    public static let minFontSize: CGFloat = 12.0

    static func isValidPixelSize(_ pixelSize: CGSize) -> Bool {
        pixelSize.width.isFinite &&
            pixelSize.height.isFinite &&
            pixelSize.width > 0 &&
            pixelSize.height > 0 &&
            pixelSize.width <= CGFloat(Int32.max) &&
            pixelSize.height <= CGFloat(Int32.max)
    }

    public static func safeBox(for pixelSize: CGSize) -> CGRect {
        guard isValidPixelSize(pixelSize) else {
            return .zero
        }
        let x = pixelSize.width * leftInsetRatio
        let y = pixelSize.height * bottomInsetRatio
        let boxWidth = pixelSize.width * maxWidthRatio
        let boxHeight = max(0, pixelSize.height * (1.0 - bottomInsetRatio - topInsetRatio))
        return CGRect(x: x, y: y, width: boxWidth, height: boxHeight)
    }
}

public struct WallpaperLayoutMetrics: Equatable, Sendable {
    public let fontSize: CGFloat
    public let boundingRect: CGRect
    public let clipped: Bool

    public init(fontSize: CGFloat, boundingRect: CGRect, clipped: Bool) {
        self.fontSize = fontSize
        self.boundingRect = boundingRect
        self.clipped = clipped
    }
}

public enum WallpaperRendererError: Error, Equatable, Sendable {
    case invalidSize(CGSize)
    case fontResourceNotFound
    case fontRegistrationFailed
    case graphicsContextCreationFailed
    case pngEncodingFailed
}

private struct SendableBox<Value>: @unchecked Sendable {
    let value: Value
}

private struct MeasuredLine {
    let line: CTLine
    let origin: CGPoint
}

private struct SolvedLayout {
    let metrics: WallpaperLayoutMetrics
    let lines: [MeasuredLine]
    let drawOffset: CGPoint
    let safeBox: CGRect
}

public final class WallpaperRenderer: Sendable {
    private static let descriptorCache = OSAllocatedUnfairLock<[URL: SendableBox<CTFontDescriptor>]>(initialState: [:])
    private static let measureFrameHeight: CGFloat = 1_000_000

    private let customFontURL: URL?

    public init(fontURL: URL? = nil) {
        self.customFontURL = fontURL
    }

    public func loadLoraFont(size: CGFloat) throws -> CTFont {
        let descriptor = try loadFontDescriptor()
        let clampedSize = max(1.0, size)
        return CTFontCreateWithFontDescriptor(descriptor, clampedSize, nil)
    }

    public func measureLayout(text: String, pixelSize: CGSize) -> WallpaperLayoutMetrics {
        let srgb = CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB()
        let textColor = Self.makeCGColor(hex: WallpaperSpec.textHex, colorSpace: srgb)
        let fontProvider: (CGFloat) -> CTFont = { size in
            if let loaded = try? self.loadLoraFont(size: size) {
                return loaded
            }
            return CTFontCreateWithName("Georgia" as CFString, max(1.0, size), nil)
        }
        return solveLayout(
            text: text,
            pixelSize: pixelSize,
            textColor: textColor,
            fontProvider: fontProvider
        ).metrics
    }

    public func renderPNG(text: String?, pixelSize: CGSize) throws -> Data {
        guard WallpaperSpec.isValidPixelSize(pixelSize) else {
            throw WallpaperRendererError.invalidSize(pixelSize)
        }
        let roundedWidth = pixelSize.width.rounded()
        let roundedHeight = pixelSize.height.rounded()
        guard let width = Int(exactly: roundedWidth),
              let height = Int(exactly: roundedHeight),
              width > 0,
              height > 0 else {
            throw WallpaperRendererError.invalidSize(pixelSize)
        }

        // Verify the bundled font loads cleanly even when rendering empty text.
        _ = try loadFontDescriptor()

        guard let srgb = CGColorSpace(name: CGColorSpace.sRGB) else {
            throw WallpaperRendererError.graphicsContextCreationFailed
        }

        let bitmapInfo = CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.premultipliedLast.rawValue
        guard let context = CGContext(
            data: nil,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: width * 4,
            space: srgb,
            bitmapInfo: bitmapInfo
        ) else {
            throw WallpaperRendererError.graphicsContextCreationFailed
        }

        let backgroundColor = Self.makeCGColor(hex: WallpaperSpec.backgroundHex, colorSpace: srgb)
        context.setFillColor(backgroundColor)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))

        let trimmed = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty, let rawText = text {
            let textColor = Self.makeCGColor(hex: WallpaperSpec.textHex, colorSpace: srgb)
            let targetSize = CGSize(width: CGFloat(width), height: CGFloat(height))

            // Ensure font loading errors propagate rather than silently substituting a fallback font.
            _ = try loadLoraFont(size: WallpaperSpec.minFontSize)
            let layout = solveLayout(
                text: rawText,
                pixelSize: targetSize,
                textColor: textColor,
                fontProvider: { size in
                    (try? self.loadLoraFont(size: size)) ?? CTFontCreateWithName("Georgia" as CFString, max(1.0, size), nil)
                }
            )

            if !layout.lines.isEmpty {
                context.saveGState()
                context.clip(to: layout.safeBox)
                context.setAllowsAntialiasing(true)
                context.setShouldAntialias(true)
                context.setAllowsFontSmoothing(false)
                context.textMatrix = .identity

                for item in layout.lines {
                    context.textPosition = CGPoint(
                        x: layout.drawOffset.x + item.origin.x,
                        y: layout.drawOffset.y + item.origin.y
                    )
                    CTLineDraw(item.line, context)
                }
                context.restoreGState()
            }
        }

        guard let cgImage = context.makeImage() else {
            throw WallpaperRendererError.pngEncodingFailed
        }

        let outputData = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(
            outputData,
            UTType.png.identifier as CFString,
            1,
            nil
        ) else {
            throw WallpaperRendererError.pngEncodingFailed
        }
        CGImageDestinationAddImage(destination, cgImage, nil)
        guard CGImageDestinationFinalize(destination) else {
            throw WallpaperRendererError.pngEncodingFailed
        }

        return outputData as Data
    }

    private func resolveFontURL() throws -> URL {
        if let customFontURL {
            guard FileManager.default.fileExists(atPath: customFontURL.path) else {
                throw WallpaperRendererError.fontResourceNotFound
            }
            return customFontURL
        }

        if let direct = Bundle.module.url(forResource: "Lora-Regular", withExtension: "ttf") {
            return direct
        }
        if let nested = Bundle.module.url(forResource: "Lora-Regular", withExtension: "ttf", subdirectory: "Resources") {
            return nested
        }
        throw WallpaperRendererError.fontResourceNotFound
    }

    private func loadFontDescriptor() throws -> CTFontDescriptor {
        let url = try resolveFontURL()
        if let cached = Self.descriptorCache.withLock({ $0[url] }) {
            return cached.value
        }

        guard let descriptors = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor],
              let first = descriptors.first else {
            throw WallpaperRendererError.fontRegistrationFailed
        }

        let box = SendableBox(value: first)
        Self.descriptorCache.withLock { cache in
            cache[url] = box
        }
        return first
    }

    private static func makeCGColor(hex: UInt32, colorSpace: CGColorSpace) -> CGColor {
        let r = CGFloat((hex >> 16) & 0xFF) / 255.0
        let g = CGFloat((hex >> 8) & 0xFF) / 255.0
        let b = CGFloat(hex & 0xFF) / 255.0
        return CGColor(colorSpace: colorSpace, components: [r, g, b, 1.0]) ?? CGColor(gray: 0.5, alpha: 1.0)
    }

    private func solveLayout(
        text: String,
        pixelSize: CGSize,
        textColor: CGColor,
        fontProvider: (CGFloat) -> CTFont
    ) -> SolvedLayout {
        let normalized = text
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .precomposedStringWithCanonicalMapping
            .trimmingCharacters(in: .whitespacesAndNewlines)

        let safeBox = WallpaperSpec.safeBox(for: pixelSize)
        guard WallpaperSpec.isValidPixelSize(pixelSize) else {
            return SolvedLayout(
                metrics: WallpaperLayoutMetrics(
                    fontSize: WallpaperSpec.minFontSize,
                    boundingRect: .zero,
                    clipped: !normalized.isEmpty
                ),
                lines: [],
                drawOffset: .zero,
                safeBox: safeBox
            )
        }

        let startSize = max(
            WallpaperSpec.minFontSize,
            pixelSize.height * WallpaperSpec.initialFontHeightRatio
        )

        guard !normalized.isEmpty else {
            return SolvedLayout(
                metrics: WallpaperLayoutMetrics(
                    fontSize: startSize,
                    boundingRect: CGRect(x: safeBox.minX, y: safeBox.minY, width: 0, height: 0),
                    clipped: false
                ),
                lines: [],
                drawOffset: .zero,
                safeBox: safeBox
            )
        }

        let innerBox = Self.insetSafeBox(safeBox)
        guard innerBox.width > 0, innerBox.height > 0 else {
            return SolvedLayout(
                metrics: WallpaperLayoutMetrics(
                    fontSize: WallpaperSpec.minFontSize,
                    boundingRect: CGRect(x: safeBox.minX, y: safeBox.minY, width: 0, height: 0),
                    clipped: true
                ),
                lines: [],
                drawOffset: .zero,
                safeBox: safeBox
            )
        }

        let tokens = normalized
            .components(separatedBy: .whitespacesAndNewlines)
            .filter { !$0.isEmpty }

        for candidateSize in Self.candidateFontSizes(startingAt: startSize) {
            let font = fontProvider(candidateSize)
            let wordsFitWidth = allTokensFit(tokens, font: font, maxWidth: innerBox.width)
            if !wordsFitWidth && candidateSize > WallpaperSpec.minFontSize {
                continue
            }

            let breakMode: CTLineBreakMode = wordsFitWidth ? .byWordWrapping : .byCharWrapping
            let layoutWidth = max(1.0, innerBox.width - (breakMode == .byCharWrapping ? 2.0 : 0.0))
            let candidateLayout = measureFrame(
                normalized,
                font: font,
                textColor: textColor,
                lineBreakMode: breakMode,
                availableWidth: layoutWidth
            )

            let fitsWidth = candidateLayout.totalWidth <= innerBox.width
            let fitsHeight = candidateLayout.totalHeight <= innerBox.height && candidateLayout.allCharactersVisible

            if fitsWidth && fitsHeight && (wordsFitWidth || breakMode == .byCharWrapping) {
                let boundingRect = CGRect(
                    x: innerBox.minX,
                    y: innerBox.minY,
                    width: candidateLayout.totalWidth,
                    height: candidateLayout.totalHeight
                )
                let drawOffset = CGPoint(
                    x: innerBox.minX - candidateLayout.blockMinX,
                    y: innerBox.minY - candidateLayout.blockMinY
                )
                return SolvedLayout(
                    metrics: WallpaperLayoutMetrics(
                        fontSize: candidateSize,
                        boundingRect: boundingRect,
                        clipped: false
                    ),
                    lines: candidateLayout.lines,
                    drawOffset: drawOffset,
                    safeBox: safeBox
                )
            }
        }

        // Even at minFontSize with character wrapping fallback, text overflows safeBox height or width.
        let minFont = fontProvider(WallpaperSpec.minFontSize)
        let fallbackLayout = measureFrame(
            normalized,
            font: minFont,
            textColor: textColor,
            lineBreakMode: .byCharWrapping,
            availableWidth: max(1.0, innerBox.width - 2.0)
        )

        let clampedWidth = min(innerBox.width, fallbackLayout.totalWidth)
        let clampedHeight = min(innerBox.height, fallbackLayout.totalHeight)
        let topAlignedMinY = max(innerBox.minY, innerBox.maxY - clampedHeight)
        let boundingRect = CGRect(
            x: innerBox.minX,
            y: topAlignedMinY,
            width: clampedWidth,
            height: clampedHeight
        )
        let drawOffset = CGPoint(
            x: innerBox.minX - fallbackLayout.blockMinX,
            y: innerBox.maxY - fallbackLayout.blockMaxY
        )
        return SolvedLayout(
            metrics: WallpaperLayoutMetrics(
                fontSize: WallpaperSpec.minFontSize,
                boundingRect: boundingRect,
                clipped: true
            ),
            lines: fallbackLayout.lines,
            drawOffset: drawOffset,
            safeBox: safeBox
        )
    }

    private static func insetSafeBox(_ safeBox: CGRect) -> CGRect {
        // Inset drawing bounds slightly inside safeBox so anti-aliased glyph edges never bleed outside.
        let aaPadding = min(2.0, min(safeBox.width, safeBox.height) * 0.05)
        let innerMinX = ceil(safeBox.minX) + aaPadding
        let innerMaxX = floor(safeBox.maxX) - aaPadding
        let innerMinY = ceil(safeBox.minY) + aaPadding
        let innerMaxY = floor(safeBox.maxY) - aaPadding
        return CGRect(
            x: innerMinX,
            y: innerMinY,
            width: max(0, innerMaxX - innerMinX),
            height: max(0, innerMaxY - innerMinY)
        )
    }

    private static func candidateFontSizes(startingAt startSize: CGFloat) -> [CGFloat] {
        var candidates: [CGFloat] = []
        var size = startSize
        while true {
            candidates.append(size)
            if size <= WallpaperSpec.minFontSize {
                break
            }
            size = max(WallpaperSpec.minFontSize, size - WallpaperSpec.fontSizeStep)
        }
        return candidates
    }

    private func allTokensFit(_ tokens: [String], font: CTFont, maxWidth: CGFloat) -> Bool {
        let attributes: [NSAttributedString.Key: Any] = [
            NSAttributedString.Key(kCTFontAttributeName as String): font
        ]
        for token in tokens {
            let attr = NSAttributedString(string: token, attributes: attributes)
            let line = CTLineCreateWithAttributedString(attr)
            let typoWidth = CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil))
            let glyphBounds = CTLineGetBoundsWithOptions(line, .useGlyphPathBounds)
            let hasInk = !glyphBounds.isNull && !glyphBounds.isEmpty && (glyphBounds.width > 0 || glyphBounds.height > 0)
            let minX = hasInk ? min(0.0, glyphBounds.minX) : 0.0
            let maxX = hasInk ? max(typoWidth, glyphBounds.maxX) : typoWidth
            if (maxX - minX) > maxWidth {
                return false
            }
        }
        return true
    }

    private struct MeasuredFrame {
        let lines: [MeasuredLine]
        let blockMinX: CGFloat
        let blockMaxX: CGFloat
        let blockMinY: CGFloat
        let blockMaxY: CGFloat
        let allCharactersVisible: Bool

        var totalWidth: CGFloat { max(0, blockMaxX - blockMinX) }
        var totalHeight: CGFloat { max(0, blockMaxY - blockMinY) }
    }

    private func measureFrame(
        _ text: String,
        font: CTFont,
        textColor: CGColor,
        lineBreakMode: CTLineBreakMode,
        availableWidth: CGFloat
    ) -> MeasuredFrame {
        var alignment = CTTextAlignment.left
        var lineHeightMultiple = WallpaperSpec.lineHeightMultiple
        var breakMode = lineBreakMode

        let paragraphStyle = withUnsafePointer(to: &alignment) { alignPtr in
            withUnsafePointer(to: &lineHeightMultiple) { lineHeightPtr in
                withUnsafePointer(to: &breakMode) { breakPtr in
                    let settings = [
                        CTParagraphStyleSetting(
                            spec: .alignment,
                            valueSize: MemoryLayout<CTTextAlignment>.size,
                            value: alignPtr
                        ),
                        CTParagraphStyleSetting(
                            spec: .lineHeightMultiple,
                            valueSize: MemoryLayout<CGFloat>.size,
                            value: lineHeightPtr
                        ),
                        CTParagraphStyleSetting(
                            spec: .lineBreakMode,
                            valueSize: MemoryLayout<CTLineBreakMode>.size,
                            value: breakPtr
                        )
                    ]
                    return settings.withUnsafeBufferPointer { buffer in
                        CTParagraphStyleCreate(buffer.baseAddress!, buffer.count)
                    }
                }
            }
        }

        let attributes: [NSAttributedString.Key: Any] = [
            NSAttributedString.Key(kCTFontAttributeName as String): font,
            NSAttributedString.Key(kCTForegroundColorAttributeName as String): textColor,
            NSAttributedString.Key(kCTParagraphStyleAttributeName as String): paragraphStyle
        ]

        let attrString = NSAttributedString(string: text, attributes: attributes)
        let framesetter = CTFramesetterCreateWithAttributedString(attrString)
        let path = CGPath(
            rect: CGRect(x: 0, y: 0, width: availableWidth, height: Self.measureFrameHeight),
            transform: nil
        )
        let frame = CTFramesetterCreateFrame(framesetter, CFRangeMake(0, 0), path, nil)

        let visibleRange = CTFrameGetVisibleStringRange(frame)
        let allVisible = visibleRange.length == (text as NSString).length

        let ctLines = (CTFrameGetLines(frame) as? [CTLine]) ?? []
        guard !ctLines.isEmpty else {
            return MeasuredFrame(
                lines: [],
                blockMinX: 0,
                blockMaxX: 0,
                blockMinY: 0,
                blockMaxY: 0,
                allCharactersVisible: allVisible
            )
        }

        var origins = [CGPoint](repeating: .zero, count: ctLines.count)
        CTFrameGetLineOrigins(frame, CFRangeMake(0, 0), &origins)

        var measuredLines: [MeasuredLine] = []
        measuredLines.reserveCapacity(ctLines.count)

        var blockMinX = CGFloat.greatestFiniteMagnitude
        var blockMaxX = -CGFloat.greatestFiniteMagnitude
        var blockMinY = CGFloat.greatestFiniteMagnitude
        var blockMaxY = -CGFloat.greatestFiniteMagnitude

        for (index, line) in ctLines.enumerated() {
            let origin = origins[index]
            measuredLines.append(MeasuredLine(line: line, origin: origin))

            var ascent: CGFloat = 0
            var descent: CGFloat = 0
            var leading: CGFloat = 0
            let rawWidth = CGFloat(CTLineGetTypographicBounds(line, &ascent, &descent, &leading))
            let trailingWhitespace = CGFloat(CTLineGetTrailingWhitespaceWidth(line))
            let typoWidth = max(0, rawWidth - trailingWhitespace)

            let glyphBounds = CTLineGetBoundsWithOptions(line, .useGlyphPathBounds)
            let hasInk = !glyphBounds.isNull && !glyphBounds.isEmpty && (glyphBounds.width > 0 || glyphBounds.height > 0)

            let lineMinX = hasInk ? min(origin.x, origin.x + glyphBounds.minX) : origin.x
            let lineMaxX = hasInk ? max(origin.x + typoWidth, origin.x + glyphBounds.maxX) : (origin.x + typoWidth)
            let lineMinY = hasInk ? min(origin.y - descent, origin.y + glyphBounds.minY) : (origin.y - descent)
            let lineMaxY = hasInk ? max(origin.y + ascent, origin.y + glyphBounds.maxY) : (origin.y + ascent)

            blockMinX = min(blockMinX, lineMinX)
            blockMaxX = max(blockMaxX, lineMaxX)
            blockMinY = min(blockMinY, lineMinY)
            blockMaxY = max(blockMaxY, lineMaxY)
        }

        if blockMinX == .greatestFiniteMagnitude {
            blockMinX = 0
            blockMaxX = 0
            blockMinY = 0
            blockMaxY = 0
        }

        return MeasuredFrame(
            lines: measuredLines,
            blockMinX: blockMinX,
            blockMaxX: blockMaxX,
            blockMinY: blockMinY,
            blockMaxY: blockMaxY,
            allCharactersVisible: allVisible
        )
    }
}
