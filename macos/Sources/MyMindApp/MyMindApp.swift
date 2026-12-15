import AppKit
import Foundation
import MyMindCore
import SwiftUI

@main
enum MyMindAppEntrypoint {
    @MainActor
    static func main() {
        if CommandLine.arguments.contains("--verify-resources") {
            let exitCode = verifyPackagedResources()
            Foundation.exit(exitCode)
        }
        MyMindApp.main()
    }

    private static func verifyPackagedResources() -> Int32 {
        do {
            let renderer = WallpaperRenderer()
            _ = try renderer.loadLoraFont(size: 24)
            let pngData = try renderer.renderPNG(
                text: "Küçük yolların kahramanı\nŞımarık ğüçöİ",
                pixelSize: CGSize(width: 640, height: 360)
            )
            let pngHeader: [UInt8] = [0x89, 0x50, 0x4E, 0x47]
            guard pngData.count > 128, Array(pngData.prefix(4)) == pngHeader else {
                fputs("ERROR: Rendered output is not a valid PNG.\n", stderr)
                return 1
            }
            print("Verified Bundle.module, Lora-Regular.ttf, and PNG rendering (\(pngData.count) bytes).")
            return 0
        } catch {
            fputs("ERROR: Packaged resource verification failed: \(error)\n", stderr)
            return 1
        }
    }
}

struct MyMindApp: App {
    @StateObject private var appState = AppState()

    var body: some Scene {
        MenuBarExtra("myMind", systemImage: "quote.opening") {
            MenuBarPopoverView()
                .environmentObject(appState)
                .onReceive(NotificationCenter.default.publisher(for: NSApplication.willTerminateNotification)) { _ in
                    appState.shutdown()
                }
        }
        .menuBarExtraStyle(.window)
    }
}
