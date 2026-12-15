import XCTest
@testable import MyMindCore

final class TriggerDebouncerTests: XCTestCase {
    func testSuppressesRapidLockAndSleepWithinThreeSeconds() {
        let debouncer = TriggerDebouncer(minimumInterval: 3.0)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)

        XCTAssertTrue(debouncer.shouldFire(at: t0), "Initial event at t=0 should fire")
        XCTAssertFalse(
            debouncer.shouldFire(at: t0.addingTimeInterval(0.5)),
            "Event at t=0.5s should be suppressed"
        )
        XCTAssertFalse(
            debouncer.shouldFire(at: t0.addingTimeInterval(2.9)),
            "Event at t=2.9s should be suppressed without extending window"
        )
        XCTAssertTrue(
            debouncer.shouldFire(at: t0.addingTimeInterval(3.1)),
            "Event at t=3.1s should fire after 3.0s window expires"
        )
    }

    func testExactBoundaryAndIndependentWindows() {
        let debouncer = TriggerDebouncer(minimumInterval: 3.0)
        let t0 = Date(timeIntervalSince1970: 1_765_800_000)

        XCTAssertTrue(debouncer.shouldFire(at: t0))
        XCTAssertFalse(debouncer.shouldFire(at: t0.addingTimeInterval(2.999)))
        XCTAssertTrue(debouncer.shouldFire(at: t0.addingTimeInterval(3.0)))
        XCTAssertFalse(debouncer.shouldFire(at: t0.addingTimeInterval(4.5)))
        XCTAssertTrue(debouncer.shouldFire(at: t0.addingTimeInterval(6.0)))
    }
}
