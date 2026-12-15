import AppKit
import Foundation
import MyMindCore
import os

private struct PixelDimensions: Hashable {
    let width: Int
    let height: Int
}

@MainActor
public final class WallpaperController {
    private let renderer: WallpaperRenderer
    private let outputDirectory: URL
    private let debouncer: TriggerDebouncer
    private let logger = Logger(subsystem: "com.mymind.app", category: "WallpaperController")

    private var slotToggleByDisplayKey: [String: Bool] = [:]
    private var registeredObservers: [(center: NotificationCenter, token: NSObjectProtocol)] = []
    private var advanceTriggerHandler: (@MainActor () -> Void)?
    private var screenParamsChangedHandler: (@MainActor () -> Void)?

    public init(
        renderer: WallpaperRenderer,
        outputDirectory: URL,
        debouncer: TriggerDebouncer = TriggerDebouncer(minimumInterval: 3.0)
    ) {
        self.renderer = renderer
        self.outputDirectory = outputDirectory
        self.debouncer = debouncer
    }

    public func applyCurrentEntry(_ entry: Entry?) {
        let screens = NSScreen.screens
        guard !screens.isEmpty else {
            return
        }

        do {
            try FileManager.default.createDirectory(at: outputDirectory, withIntermediateDirectories: true)
        } catch {
            logger.error("Failed to create wallpaper directory: \(error.localizedDescription, privacy: .public)")
            return
        }

        let trimmed = entry?.text.trimmingCharacters(in: .whitespacesAndNewlines)
        let renderText = (trimmed?.isEmpty == false) ? entry?.text : nil

        var renderedCache: [PixelDimensions: Data] = [:]

        for (index, screen) in screens.enumerated() {
            let scale = max(1.0, screen.backingScaleFactor)
            let width = max(1, Int((screen.frame.size.width * scale).rounded()))
            let height = max(1, Int((screen.frame.size.height * scale).rounded()))
            let dimensions = PixelDimensions(width: width, height: height)

            let pngData: Data
            if let cached = renderedCache[dimensions] {
                pngData = cached
            } else {
                do {
                    let rendered = try renderer.renderPNG(
                        text: renderText,
                        pixelSize: CGSize(width: CGFloat(width), height: CGFloat(height))
                    )
                    renderedCache[dimensions] = rendered
                    pngData = rendered
                } catch {
                    logger.error("Failed to render wallpaper PNG: \(error.localizedDescription, privacy: .public)")
                    continue
                }
            }

            let key = Self.displayKey(for: screen, fallbackIndex: index)
            let useSlotB = nextSlotIsB(for: key, screen: screen)
            let slotSuffix = useSlotB ? "b" : "a"
            let fileURL = outputDirectory.appendingPathComponent("wallpaper-\(key)-\(slotSuffix).png")

            do {
                try pngData.write(to: fileURL, options: [.atomic])
                try NSWorkspace.shared.setDesktopImageURL(fileURL, for: screen, options: [:])
                slotToggleByDisplayKey[key] = useSlotB
            } catch {
                logger.error("Failed to set wallpaper for display \(key, privacy: .public): \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    public func startObserving(
        onAdvanceTrigger: @escaping @MainActor () -> Void,
        onScreenParamsChanged: @escaping @MainActor () -> Void
    ) {
        stopObserving()

        advanceTriggerHandler = onAdvanceTrigger
        screenParamsChangedHandler = onScreenParamsChanged

        let workspaceCenter = NSWorkspace.shared.notificationCenter
        let distributedCenter = DistributedNotificationCenter.default()
        let appCenter = NotificationCenter.default

        let sleepToken = workspaceCenter.addObserver(
            forName: NSWorkspace.screensDidSleepNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Self.runOnMainActor { [weak self] in
                self?.handleAdvanceNotification()
            }
        }
        registeredObservers.append((workspaceCenter, sleepToken))

        let willSleepToken = workspaceCenter.addObserver(
            forName: NSWorkspace.willSleepNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Self.runOnMainActor { [weak self] in
                self?.handleAdvanceNotification()
            }
        }
        registeredObservers.append((workspaceCenter, willSleepToken))

        let lockToken = distributedCenter.addObserver(
            forName: Notification.Name("com.apple.screenIsLocked"),
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Self.runOnMainActor { [weak self] in
                self?.handleAdvanceNotification()
            }
        }
        registeredObservers.append((distributedCenter, lockToken))

        let screenParamsToken = appCenter.addObserver(
            forName: NSApplication.didChangeScreenParametersNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Self.runOnMainActor { [weak self] in
                self?.screenParamsChangedHandler?()
            }
        }
        registeredObservers.append((appCenter, screenParamsToken))
    }

    public func stopObserving() {
        for registration in registeredObservers {
            registration.center.removeObserver(registration.token)
        }
        registeredObservers.removeAll()
        advanceTriggerHandler = nil
        screenParamsChangedHandler = nil
    }

    private func handleAdvanceNotification() {
        guard debouncer.shouldFire(at: Date()) else {
            return
        }
        advanceTriggerHandler?()
    }

    private func nextSlotIsB(for displayKey: String, screen: NSScreen) -> Bool {
        if let lastWasB = slotToggleByDisplayKey[displayKey] {
            return !lastWasB
        }
        let currentName = NSWorkspace.shared.desktopImageURL(for: screen)?.lastPathComponent
        return currentName == "wallpaper-\(displayKey)-a.png"
    }

    private static func displayKey(for screen: NSScreen, fallbackIndex: Int) -> String {
        if let screenNumber = screen.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber {
            return String(screenNumber.uint32Value)
        }
        return "screen-\(fallbackIndex)"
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
