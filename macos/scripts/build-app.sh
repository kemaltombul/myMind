#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MACOS_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$MACOS_DIR/.." && pwd)"
DIST_DIR="$REPO_ROOT/dist"
APP_DIR="$DIST_DIR/myMind.app"
CONTENTS_DIR="$APP_DIR/Contents"
MACOS_BIN_DIR="$CONTENTS_DIR/MacOS"
RESOURCES_DIR="$CONTENTS_DIR/Resources"
FONT_PATH="$MACOS_DIR/Sources/MyMindCore/Resources/Lora-Regular.ttf"

echo "Running MyMindCoreTests..."
swift test --package-path "$MACOS_DIR"

echo "Building release MyMindApp..."
swift build -c release --package-path "$MACOS_DIR" --product MyMindApp

RELEASE_BIN_DIR="$(swift build -c release --package-path "$MACOS_DIR" --show-bin-path)"
BUILT_EXEC="$RELEASE_BIN_DIR/MyMindApp"
BUILT_RESOURCE_BUNDLE="$RELEASE_BIN_DIR/myMind_MyMindCore.bundle"

if [[ ! -x "$BUILT_EXEC" ]]; then
    echo "ERROR: Built executable not found at $BUILT_EXEC" >&2
    exit 1
fi

if [[ ! -d "$BUILT_RESOURCE_BUNDLE" ]]; then
    echo "ERROR: Built resource bundle not found at $BUILT_RESOURCE_BUNDLE" >&2
    exit 1
fi

echo "Assembling $APP_DIR..."
mkdir -p "$DIST_DIR"
rm -rf "$APP_DIR"
mkdir -p "$MACOS_BIN_DIR" "$RESOURCES_DIR"

cp "$BUILT_EXEC" "$MACOS_BIN_DIR/MyMindApp"
chmod 755 "$MACOS_BIN_DIR/MyMindApp"
cp -R "$BUILT_RESOURCE_BUNDLE" "$RESOURCES_DIR/myMind_MyMindCore.bundle"

cat > "$CONTENTS_DIR/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleDevelopmentRegion</key>
    <string>en</string>
    <key>CFBundleDisplayName</key>
    <string>myMind</string>
    <key>CFBundleExecutable</key>
    <string>MyMindApp</string>
    <key>CFBundleIconFile</key>
    <string>AppIcon</string>
    <key>CFBundleIdentifier</key>
    <string>com.mymind.app</string>
    <key>CFBundleInfoDictionaryVersion</key>
    <string>6.0</string>
    <key>CFBundleName</key>
    <string>myMind</string>
    <key>CFBundlePackageType</key>
    <string>APPL</string>
    <key>CFBundleShortVersionString</key>
    <string>1.0.0</string>
    <key>CFBundleVersion</key>
    <string>1</string>
    <key>LSMinimumSystemVersion</key>
    <string>14.0</string>
    <key>LSUIElement</key>
    <true/>
    <key>NSHighResolutionCapable</key>
    <true/>
    <key>NSSupportsAutomaticTermination</key>
    <false/>
    <key>NSSupportsSuddenTermination</key>
    <false/>
</dict>
</plist>
PLIST

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

ICONSET_DIR="$TMP_DIR/AppIcon.iconset"
mkdir -p "$ICONSET_DIR"

cat > "$TMP_DIR/make_icon.swift" <<'SWIFT'
import CoreGraphics
import CoreText
import Foundation
import ImageIO
import UniformTypeIdentifiers

let iconsetPath = CommandLine.arguments[1]
let fontPath = CommandLine.arguments[2]

let fontURL = URL(fileURLWithPath: fontPath) as CFURL
guard let descriptors = CTFontManagerCreateFontDescriptorsFromURL(fontURL) as? [CTFontDescriptor],
      let fontDescriptor = descriptors.first else {
    fputs("Failed to load Lora font descriptor\n", stderr)
    exit(1)
}

guard let colorSpace = CGColorSpace(name: CGColorSpace.sRGB) else {
    fputs("Failed to create sRGB color space\n", stderr)
    exit(1)
}

func makeColor(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ a: CGFloat = 1.0) -> CGColor {
    CGColor(colorSpace: colorSpace, components: [r / 255.0, g / 255.0, b / 255.0, a])!
}

let bgColor = makeColor(0x1E, 0x1F, 0x22)
let strokeColor = makeColor(0x2F, 0x32, 0x3A)
let textColor = makeColor(0xEC, 0xEE, 0xF2)

let specs: [(name: String, pixels: Int)] = [
    ("icon_16x16.png", 16),
    ("icon_16x16@2x.png", 32),
    ("icon_32x32.png", 32),
    ("icon_32x32@2x.png", 64),
    ("icon_128x128.png", 128),
    ("icon_128x128@2x.png", 256),
    ("icon_256x256.png", 256),
    ("icon_256x256@2x.png", 512),
    ("icon_512x512.png", 512),
    ("icon_512x512@2x.png", 1024),
]

let bitmapInfo = CGBitmapInfo.byteOrder32Big.rawValue | CGImageAlphaInfo.premultipliedLast.rawValue

for spec in specs {
    let px = spec.pixels
    let size = CGFloat(px)
    guard let ctx = CGContext(
        data: nil,
        width: px,
        height: px,
        bitsPerComponent: 8,
        bytesPerRow: px * 4,
        space: colorSpace,
        bitmapInfo: bitmapInfo
    ) else {
        fputs("Failed to create CGContext for \(spec.name)\n", stderr)
        exit(1)
    }

    ctx.clear(CGRect(x: 0, y: 0, width: size, height: size))

    let inset = size * 0.08
    let cardRect = CGRect(x: inset, y: inset, width: size - inset * 2.0, height: size - inset * 2.0)
    let cornerRadius = cardRect.width * 0.22
    let cardPath = CGPath(roundedRect: cardRect, cornerWidth: cornerRadius, cornerHeight: cornerRadius, transform: nil)

    ctx.addPath(cardPath)
    ctx.setFillColor(bgColor)
    ctx.fillPath()

    ctx.addPath(cardPath)
    ctx.setStrokeColor(strokeColor)
    ctx.setLineWidth(max(1.0, size * 0.018))
    ctx.strokePath()

    let fontSize = size * 0.56
    let font = CTFontCreateWithFontDescriptor(fontDescriptor, fontSize, nil)
    let attrs: [NSAttributedString.Key: Any] = [
        NSAttributedString.Key(kCTFontAttributeName as String): font,
        NSAttributedString.Key(kCTForegroundColorAttributeName as String): textColor,
    ]
    let attrString = NSAttributedString(string: "“", attributes: attrs)
    let line = CTLineCreateWithAttributedString(attrString)
    let bounds = CTLineGetBoundsWithOptions(line, .useGlyphPathBounds)

    ctx.setAllowsAntialiasing(true)
    ctx.setShouldAntialias(true)
    ctx.textMatrix = .identity
    ctx.textPosition = CGPoint(
        x: (size - bounds.width) * 0.5 - bounds.minX,
        y: (size - bounds.height) * 0.5 - bounds.minY
    )
    CTLineDraw(line, ctx)

    guard let image = ctx.makeImage() else {
        fputs("Failed to create CGImage for \(spec.name)\n", stderr)
        exit(1)
    }

    let outURL = URL(fileURLWithPath: iconsetPath).appendingPathComponent(spec.name)
    guard let destination = CGImageDestinationCreateWithURL(
        outURL as CFURL,
        UTType.png.identifier as CFString,
        1,
        nil
    ) else {
        fputs("Failed to create PNG destination for \(spec.name)\n", stderr)
        exit(1)
    }
    CGImageDestinationAddImage(destination, image, nil)
    guard CGImageDestinationFinalize(destination) else {
        fputs("Failed to write \(spec.name)\n", stderr)
        exit(1)
    }
}
SWIFT

echo "Generating AppIcon.icns..."
swiftc -O "$TMP_DIR/make_icon.swift" -o "$TMP_DIR/make_icon"
"$TMP_DIR/make_icon" "$ICONSET_DIR" "$FONT_PATH"
iconutil -c icns "$ICONSET_DIR" -o "$RESOURCES_DIR/AppIcon.icns"

echo "Signing $APP_DIR..."
xattr -cr "$APP_DIR"
codesign --force --sign - "$RESOURCES_DIR/myMind_MyMindCore.bundle"
codesign --force --deep --sign - "$APP_DIR"

echo "Built $APP_DIR successfully."
