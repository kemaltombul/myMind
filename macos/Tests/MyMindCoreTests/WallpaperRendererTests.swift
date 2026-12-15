import CoreGraphics
import CoreText
import ImageIO
import XCTest
@testable import MyMindCore

final class WallpaperRendererTests: XCTestCase {
    private struct DecodedImage {
        let width: Int
        let height: Int
        let bitsPerComponent: Int
        let bitsPerPixel: Int
        let bytesPerRow: Int
        let alphaInfo: CGImageAlphaInfo
        let isLittleEndian32: Bool
        let data: Data

        func forEachPixel(_ body: (_ x: Int, _ yFromTop: Int, _ r: UInt8, _ g: UInt8, _ b: UInt8) -> Void) {
            let bytesPerPixel = bitsPerPixel / 8
            data.withUnsafeBytes { rawBuffer in
                guard let base = rawBuffer.bindMemory(to: UInt8.self).baseAddress else { return }
                for yTop in 0..<height {
                    let rowBase = base + yTop * bytesPerRow
                    for x in 0..<width {
                        let px = rowBase + x * bytesPerPixel
                        let r: UInt8
                        let g: UInt8
                        let b: UInt8
                        if bytesPerPixel == 3 {
                            r = px[0]
                            g = px[1]
                            b = px[2]
                        } else if isLittleEndian32 {
                            switch alphaInfo {
                            case .first, .premultipliedFirst, .noneSkipFirst:
                                r = px[2]
                                g = px[1]
                                b = px[0]
                            default:
                                r = px[3]
                                g = px[2]
                                b = px[1]
                            }
                        } else {
                            switch alphaInfo {
                            case .first, .premultipliedFirst, .noneSkipFirst:
                                r = px[1]
                                g = px[2]
                                b = px[3]
                            default:
                                r = px[0]
                                g = px[1]
                                b = px[2]
                            }
                        }
                        body(x, yTop, r, g, b)
                    }
                }
            }
        }
    }

    private func decodePNG(_ pngData: Data) throws -> DecodedImage {
        let source = try XCTUnwrap(CGImageSourceCreateWithData(pngData as CFData, nil))
        let cgImage = try XCTUnwrap(CGImageSourceCreateImageAtIndex(source, 0, nil))
        let provider = try XCTUnwrap(cgImage.dataProvider)
        let data = try XCTUnwrap(provider.data as Data?)
        return DecodedImage(
            width: cgImage.width,
            height: cgImage.height,
            bitsPerComponent: cgImage.bitsPerComponent,
            bitsPerPixel: cgImage.bitsPerPixel,
            bytesPerRow: cgImage.bytesPerRow,
            alphaInfo: cgImage.alphaInfo,
            isLittleEndian32: cgImage.bitmapInfo.contains(.byteOrder32Little),
            data: data
        )
    }

    private func isBackgroundPixel(_ r: UInt8, _ g: UInt8, _ b: UInt8, tolerance: Int = 1) -> Bool {
        abs(Int(r) - 0x1E) <= tolerance &&
            abs(Int(g) - 0x1F) <= tolerance &&
            abs(Int(b) - 0x22) <= tolerance
    }

    private func assertInkPixelsOnlyInLowerLeftSafeBox(
        in image: DecodedImage,
        requireLowerHalfOnly: Bool = false,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        let width = image.width
        let height = image.height
        let safeMinX = Int(floor(Double(width) * WallpaperSpec.leftInsetRatio))
        let safeMaxX = Int(ceil(Double(width) * (WallpaperSpec.leftInsetRatio + WallpaperSpec.maxWidthRatio)))
        let safeMinYFromTop = Int(floor(Double(height) * WallpaperSpec.topInsetRatio))
        let safeMaxYFromTop = Int(ceil(Double(height) * (1.0 - WallpaperSpec.bottomInsetRatio)))

        var inkPixelCount = 0
        var brightestInkChannel: UInt8 = 0
        var firstOutsideSafeBox: (x: Int, yTop: Int, rgb: (UInt8, UInt8, UInt8))?
        var minInkYTop = Int.max
        var maxInkYTop = Int.min

        image.forEachPixel { x, yTop, r, g, b in
            if !isBackgroundPixel(r, g, b, tolerance: 1) {
                inkPixelCount += 1
                brightestInkChannel = max(brightestInkChannel, max(r, max(g, b)))
                minInkYTop = min(minInkYTop, yTop)
                maxInkYTop = max(maxInkYTop, yTop)

                let insideX = x >= safeMinX && x < safeMaxX
                let insideY = yTop >= safeMinYFromTop && yTop < safeMaxYFromTop
                if (!insideX || !insideY) && firstOutsideSafeBox == nil {
                    firstOutsideSafeBox = (x, yTop, (r, g, b))
                }
            }
        }

        XCTAssertGreaterThan(inkPixelCount, 0, "Expected rendered text ink pixels in PNG", file: file, line: line)
        XCTAssertGreaterThan(
            brightestInkChannel,
            180,
            "Expected bright off-white #ECEEF2 ink pixels",
            file: file,
            line: line
        )
        if let leak = firstOutsideSafeBox {
            XCTFail(
                "Found non-background pixel \(leak.rgb) outside safe box at (x: \(leak.x), yFromTop: \(leak.yTop)); safe x: [\(safeMinX), \(safeMaxX)), yFromTop: [\(safeMinYFromTop), \(safeMaxYFromTop))",
                file: file,
                line: line
            )
        }
        if requireLowerHalfOnly {
            XCTAssertGreaterThan(
                minInkYTop,
                height / 2,
                "Expected short quote ink pixels to be visually in the lower half (yFromTop > \(height / 2)), got minInkYTop=\(minInkYTop)",
                file: file,
                line: line
            )
            XCTAssertLessThan(maxInkYTop, safeMaxYFromTop, file: file, line: line)
        }
    }

    func testBundledLoraFontLoadsAndSupportsTurkishGlyphs() throws {
        let renderer = WallpaperRenderer()
        let font = try renderer.loadLoraFont(size: 32)

        let postScriptName = CTFontCopyPostScriptName(font) as String
        XCTAssertTrue(postScriptName.localizedCaseInsensitiveContains("Lora"), "Unexpected font: \(postScriptName)")

        let sample = "Küçük yolların kahramanı büyük yolların şaklabanı İĞÜŞÖÇ"
        let utf16 = Array(sample.utf16)
        var glyphs = [CGGlyph](repeating: 0, count: utf16.count)
        let supported = CTFontGetGlyphsForCharacters(font, utf16, &glyphs, utf16.count)

        XCTAssertTrue(supported, "Expected Lora-Regular.ttf to support all Turkish characters")
        XCTAssertFalse(glyphs.contains(0), "Expected non-zero glyph ID for every character in sample")
    }

    func testEmptyTextRendersSolidDarkGrayBackgroundPNG() throws {
        let renderer = WallpaperRenderer()
        let pixelSize = CGSize(width: 1440, height: 900)

        for input in [nil, "", "   \n  "] as [String?] {
            let pngData = try renderer.renderPNG(text: input, pixelSize: pixelSize)
            let image = try decodePNG(pngData)

            XCTAssertEqual(image.width, 1440)
            XCTAssertEqual(image.height, 900)
            XCTAssertEqual(image.bitsPerComponent, 8)

            var mismatch: (x: Int, y: Int, rgb: (UInt8, UInt8, UInt8))?
            image.forEachPixel { x, y, r, g, b in
                if !isBackgroundPixel(r, g, b, tolerance: 1), mismatch == nil {
                    mismatch = (x, y, (r, g, b))
                }
            }
            if let mismatch {
                XCTFail("Expected #1E1F22 at (\(mismatch.x), \(mismatch.y)), got \(mismatch.rgb)")
            }
        }
    }

    func testShortQuotePlacesTextInLowerLeftSafeZoneOnly() throws {
        let renderer = WallpaperRenderer()
        let pixelSize = CGSize(width: 2560, height: 1600)
        let text = "Yoluna baş koy"

        let metrics = renderer.measureLayout(text: text, pixelSize: pixelSize)
        XCTAssertFalse(metrics.clipped)
        XCTAssertGreaterThan(metrics.boundingRect.width, 0)
        XCTAssertGreaterThan(metrics.boundingRect.height, 0)
        XCTAssertEqual(metrics.fontSize, 1600 * 0.036, accuracy: 0.01)

        // CoreGraphics bottom-left origin bounds check
        XCTAssertGreaterThanOrEqual(metrics.boundingRect.minX, 0.07 * 2560)
        XCTAssertLessThanOrEqual(metrics.boundingRect.maxX, (0.07 + 0.46) * 2560)
        XCTAssertGreaterThanOrEqual(metrics.boundingRect.minY, 0.13 * 1600)
        XCTAssertLessThanOrEqual(metrics.boundingRect.maxY, (1.0 - 0.10) * 1600)
        XCTAssertLessThan(metrics.boundingRect.maxY, 0.5 * 1600)

        let pngData = try renderer.renderPNG(text: text, pixelSize: pixelSize)
        let image = try decodePNG(pngData)
        XCTAssertEqual(image.width, 2560)
        XCTAssertEqual(image.height, 1600)
        XCTAssertEqual(image.bitsPerComponent, 8)

        // Top-right quadrant must remain pure #1E1F22
        var topRightLeak: (x: Int, yTop: Int, rgb: (UInt8, UInt8, UInt8))?
        image.forEachPixel { x, yTop, r, g, b in
            if x >= image.width / 2, yTop < image.height / 2, !isBackgroundPixel(r, g, b, tolerance: 1), topRightLeak == nil {
                topRightLeak = (x, yTop, (r, g, b))
            }
        }
        if let topRightLeak {
            XCTFail("Top-right quadrant contaminated at (\(topRightLeak.x), \(topRightLeak.yTop)): \(topRightLeak.rgb)")
        }

        // Visually right-side up: all ink strictly inside lower-left safe box & lower half
        assertInkPixelsOnlyInLowerLeftSafeBox(in: image, requireLowerHalfOnly: true)
    }

    func testLongTenLineTurkishLyricAndUnbrokenWordScaleDownWithoutClipping() throws {
        let renderer = WallpaperRenderer()
        let pixelSize = CGSize(width: 1440, height: 900)
        let maxStartingFontSize = pixelSize.height * 0.036

        let tenLineLyric = [
            "Küçük yolların kahramanı olur bazen insan hiç beklemeden",
            "Büyük yolların şaklabanı kalır ardında sessiz gecelerden",
            "İnce bir yağmur yağar şehrin taş sokaklarına sabaha karşı",
            "Ğ harfi gibi yumuşak geçer zamanın izi eski duvarlardan",
            "Ümit dediğin şey bir kıvılcımdır karanlık pencerenin ardında",
            "Şarkılar susunca başlar asıl hikaye kalbin derinliklerinde",
            "Ömür dediğin bir nefeslik rüzgar gibidir dağların yamacında",
            "Çiçekler açar yine de en soğuk kışların tam ortasında",
            "Yoluna baş koymuş olanlar dönmez bir adım bile geriye",
            "Aydınlık yarınlar bekler sabırla yürüyenleri her sabah"
        ].joined(separator: "\n")

        let lyricMetrics = renderer.measureLayout(text: tenLineLyric, pixelSize: pixelSize)
        XCTAssertFalse(lyricMetrics.clipped)
        XCTAssertLessThan(lyricMetrics.fontSize, maxStartingFontSize)
        XCTAssertGreaterThanOrEqual(lyricMetrics.fontSize, 12.0)
        XCTAssertGreaterThanOrEqual(lyricMetrics.boundingRect.minX, 0.07 * 1440)
        XCTAssertLessThanOrEqual(lyricMetrics.boundingRect.maxX, (0.07 + 0.46) * 1440)
        XCTAssertGreaterThanOrEqual(lyricMetrics.boundingRect.minY, 0.13 * 900)
        XCTAssertLessThanOrEqual(lyricMetrics.boundingRect.maxY, (1.0 - 0.10) * 900)

        let lyricPNG = try renderer.renderPNG(text: tenLineLyric, pixelSize: pixelSize)
        let lyricImage = try decodePNG(lyricPNG)
        XCTAssertEqual(lyricImage.width, 1440)
        XCTAssertEqual(lyricImage.height, 900)
        assertInkPixelsOnlyInLowerLeftSafeBox(in: lyricImage, requireLowerHalfOnly: false)

        let unbrokenWord = "Muvaffakiyetsizleştiriveremeyebileceklerimizd"
        XCTAssertEqual(unbrokenWord.count, 45)

        let wordMetrics = renderer.measureLayout(text: unbrokenWord, pixelSize: pixelSize)
        XCTAssertFalse(wordMetrics.clipped)
        XCTAssertLessThan(wordMetrics.fontSize, maxStartingFontSize)
        XCTAssertGreaterThanOrEqual(wordMetrics.fontSize, 12.0)
        XCTAssertGreaterThanOrEqual(wordMetrics.boundingRect.minX, 0.07 * 1440)
        XCTAssertLessThanOrEqual(wordMetrics.boundingRect.maxX, (0.07 + 0.46) * 1440)
        XCTAssertGreaterThanOrEqual(wordMetrics.boundingRect.minY, 0.13 * 900)
        XCTAssertLessThanOrEqual(wordMetrics.boundingRect.maxY, (1.0 - 0.10) * 900)

        let wordPNG = try renderer.renderPNG(text: unbrokenWord, pixelSize: pixelSize)
        let wordImage = try decodePNG(wordPNG)
        XCTAssertEqual(wordImage.width, 1440)
        XCTAssertEqual(wordImage.height, 900)
        assertInkPixelsOnlyInLowerLeftSafeBox(in: wordImage, requireLowerHalfOnly: true)
    }

    func testExtremeUnbrokenWordFallsBackToCharacterWrappingWithinSafeWidth() throws {
        let renderer = WallpaperRenderer()
        let pixelSize = CGSize(width: 1440, height: 900)
        let hugeWord = String(repeating: "şğüöçıİ", count: 24) // 168 unbroken chars

        let metrics = renderer.measureLayout(text: hugeWord, pixelSize: pixelSize)
        XCTAssertFalse(metrics.clipped)
        XCTAssertEqual(metrics.fontSize, 12.0, accuracy: 0.01)
        XCTAssertGreaterThanOrEqual(metrics.boundingRect.minX, 0.07 * 1440)
        XCTAssertLessThanOrEqual(metrics.boundingRect.maxX, (0.07 + 0.46) * 1440)
        XCTAssertGreaterThanOrEqual(metrics.boundingRect.minY, 0.13 * 900)
        XCTAssertLessThanOrEqual(metrics.boundingRect.maxY, (1.0 - 0.10) * 900)

        let pngData = try renderer.renderPNG(text: hugeWord, pixelSize: pixelSize)
        let image = try decodePNG(pngData)
        assertInkPixelsOnlyInLowerLeftSafeBox(in: image, requireLowerHalfOnly: false)
    }

    func testMultiLineTextRendersTopToBottomRightSideUpAndRespectsLineHeightMultiple() throws {
        let renderer = WallpaperRenderer()
        let pixelSize = CGSize(width: 1440, height: 900)

        // Verify 1.45 line height multiple produces expected multi-line expansion vs single line
        let oneLine = renderer.measureLayout(text: "Line one", pixelSize: pixelSize)
        let twoLines = renderer.measureLayout(text: "Line one\nLine two", pixelSize: pixelSize)
        XCTAssertGreaterThan(twoLines.boundingRect.height, oneLine.boundingRect.height * 2.0)

        // Render wide first line above narrow "." second line and verify orientation directly in PNG raster rows
        let text = "MMMMMMMMMMMMMMM\n."
        let pngData = try renderer.renderPNG(text: text, pixelSize: pixelSize)
        let image = try decodePNG(pngData)
        assertInkPixelsOnlyInLowerLeftSafeBox(in: image, requireLowerHalfOnly: true)

        var inkPoints: [(x: Int, yTop: Int)] = []
        image.forEachPixel { x, yTop, r, g, b in
            if !isBackgroundPixel(r, g, b, tolerance: 1) {
                inkPoints.append((x, yTop))
            }
        }

        let minY = try XCTUnwrap(inkPoints.map(\.yTop).min())
        let maxY = try XCTUnwrap(inkPoints.map(\.yTop).max())
        let splitY = minY + (maxY - minY) / 2

        let topBandMaxX = try XCTUnwrap(inkPoints.filter { $0.yTop <= splitY }.map(\.x).max())
        let bottomBandMaxX = try XCTUnwrap(inkPoints.filter { $0.yTop > splitY }.map(\.x).max())

        XCTAssertGreaterThan(topBandMaxX, 400, "Wide first line should sit visually above second line")
        XCTAssertLessThan(bottomBandMaxX, 160, "Narrow '.' second line should sit visually below first line")
    }

    func testRenderPNGRejectsInvalidSizesAndMissingOrCorruptFont() throws {
        let renderer = WallpaperRenderer()
        XCTAssertThrowsError(try renderer.renderPNG(text: "Test", pixelSize: .zero)) { error in
            XCTAssertEqual(error as? WallpaperRendererError, .invalidSize(.zero))
        }
        XCTAssertThrowsError(try renderer.renderPNG(text: "Test", pixelSize: CGSize(width: -10, height: 900))) { error in
            XCTAssertEqual(error as? WallpaperRendererError, .invalidSize(CGSize(width: -10, height: 900)))
        }

        let missingURL = FileManager.default.temporaryDirectory.appendingPathComponent("missing-\(UUID().uuidString).ttf")
        let missingRenderer = WallpaperRenderer(fontURL: missingURL)
        XCTAssertThrowsError(try missingRenderer.loadLoraFont(size: 24)) { error in
            XCTAssertEqual(error as? WallpaperRendererError, .fontResourceNotFound)
        }
        XCTAssertThrowsError(try missingRenderer.renderPNG(text: "Test", pixelSize: CGSize(width: 800, height: 600))) { error in
            XCTAssertEqual(error as? WallpaperRendererError, .fontResourceNotFound)
        }

        let corruptURL = FileManager.default.temporaryDirectory.appendingPathComponent("corrupt-\(UUID().uuidString).ttf")
        try Data("not a valid font".utf8).write(to: corruptURL)
        defer { try? FileManager.default.removeItem(at: corruptURL) }

        let corruptRenderer = WallpaperRenderer(fontURL: corruptURL)
        XCTAssertThrowsError(try corruptRenderer.loadLoraFont(size: 24)) { error in
            XCTAssertEqual(error as? WallpaperRendererError, .fontRegistrationFailed)
        }
    }

    func testRenderPNGAndMeasureLayoutHandleNonFiniteSizesWithoutTrapping() throws {
        let renderer = WallpaperRenderer()
        let nonFiniteSizes: [CGSize] = [
            CGSize(width: CGFloat.nan, height: 900),
            CGSize(width: 1440, height: CGFloat.nan),
            CGSize(width: CGFloat.infinity, height: 900),
            CGSize(width: 1440, height: CGFloat.infinity),
            CGSize(width: -CGFloat.infinity, height: 900),
            CGSize(width: CGFloat(Int.max) * 4.0, height: 900)
        ]

        for size in nonFiniteSizes {
            XCTAssertThrowsError(try renderer.renderPNG(text: "Yoluna baş koy", pixelSize: size)) { error in
                guard case WallpaperRendererError.invalidSize = error else {
                    XCTFail("Expected invalidSize error for \(size), got \(error)")
                    return
                }
            }

            let metrics = renderer.measureLayout(text: "Yoluna baş koy", pixelSize: size)
            XCTAssertTrue(metrics.fontSize.isFinite)
            XCTAssertTrue(metrics.boundingRect.origin.x.isFinite)
            XCTAssertTrue(metrics.boundingRect.origin.y.isFinite)
            XCTAssertTrue(metrics.boundingRect.width.isFinite)
            XCTAssertTrue(metrics.boundingRect.height.isFinite)

            let box = WallpaperSpec.safeBox(for: size)
            XCTAssertTrue(box.origin.x.isFinite)
            XCTAssertTrue(box.origin.y.isFinite)
            XCTAssertTrue(box.width.isFinite)
            XCTAssertTrue(box.height.isFinite)
        }
    }

    func testZeroWidthUnicodeTokensDoNotShrinkFontSizeToMinimum() throws {
        let renderer = WallpaperRenderer()
        let pixelSize = CGSize(width: 2560, height: 1600)
        let expectedFontSize = pixelSize.height * 0.036

        for sample in [
            "Yoluna \u{200B} baş koy",
            "Yoluna\u{00AD}baş koy",
            "Yoluna \u{200E} baş koy",
            "Yoluna \u{2060} baş koy",
            "Yoluna \u{FEFF} baş koy"
        ] {
            let metrics = renderer.measureLayout(text: sample, pixelSize: pixelSize)
            XCTAssertFalse(metrics.clipped)
            XCTAssertEqual(metrics.fontSize, expectedFontSize, accuracy: 0.01)
            XCTAssertGreaterThanOrEqual(metrics.boundingRect.minX, 0.07 * 2560)
            XCTAssertLessThanOrEqual(metrics.boundingRect.maxX, (0.07 + 0.46) * 2560)
            XCTAssertGreaterThanOrEqual(metrics.boundingRect.minY, 0.13 * 1600)
            XCTAssertLessThanOrEqual(metrics.boundingRect.maxY, (1.0 - 0.10) * 1600)
        }
    }
}
