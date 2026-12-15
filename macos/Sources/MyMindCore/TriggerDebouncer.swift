import Foundation
import os

public final class TriggerDebouncer: Sendable {
    public let minimumInterval: TimeInterval
    private let lastFiredAt = OSAllocatedUnfairLock<Date?>(initialState: nil)

    public init(minimumInterval: TimeInterval = 3.0) {
        self.minimumInterval = max(0, minimumInterval)
    }

    public func shouldFire(at now: Date = Date()) -> Bool {
        lastFiredAt.withLock { lastFired in
            guard let last = lastFired else {
                lastFired = now
                return true
            }

            if now.timeIntervalSince(last) >= minimumInterval {
                lastFired = now
                return true
            }

            return false
        }
    }
}
