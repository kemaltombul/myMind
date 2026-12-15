package com.mymind.app.wallpaper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperAdvancePolicyTest {

    @Test
    fun advancesOnceOnScreenOffAndNeverOnAppSwitchWhileInteractive() {
        var fakeNowMs = 10_000L
        val policy = WallpaperAdvancePolicy(
            debounceMs = 2_000L,
            nowMs = { fakeNowMs }
        )

        // Switching away to an app and back to home screen while screen stays interactive must never advance.
        assertFalse(policy.shouldAdvanceOnVisibilityChange(visible = false, isInteractive = true))
        assertFalse(policy.shouldAdvanceOnVisibilityChange(visible = true, isInteractive = true))
        assertFalse(policy.shouldAdvanceOnVisibilityChange(visible = true, isInteractive = false))

        // Screen turning off triggers a single advance.
        assertTrue(policy.shouldAdvanceOnScreenOff())

        // Duplicate screen-off or visibility-off signals within 2 seconds are suppressed.
        fakeNowMs = 10_500L
        assertFalse(policy.shouldAdvanceOnScreenOff())
        assertFalse(policy.shouldAdvanceOnVisibilityChange(visible = false, isInteractive = false))

        fakeNowMs = 11_999L
        assertFalse(policy.shouldAdvanceOnScreenOff())

        // Once 2 seconds have elapsed, the next screen-off advances again.
        fakeNowMs = 12_000L
        assertTrue(policy.shouldAdvanceOnScreenOff())
    }

    @Test
    fun nonInteractiveHideAdvancesOnceAndSuppressesDuplicateScreenOffWithinDebounceWindow() {
        var fakeNowMs = 0L
        val policy = WallpaperAdvancePolicy(
            debounceMs = 2_000L,
            nowMs = { fakeNowMs }
        )

        // First advance at t=0ms succeeds even at epoch 0.
        assertTrue(policy.shouldAdvanceOnVisibilityChange(visible = false, isInteractive = false))

        fakeNowMs = 300L
        assertFalse(policy.shouldAdvanceOnScreenOff())

        fakeNowMs = 2_000L
        assertTrue(policy.shouldAdvanceOnScreenOff())

        // Reset clears debounce window immediately.
        fakeNowMs = 2_100L
        assertFalse(policy.shouldAdvanceOnScreenOff())
        policy.reset()
        assertTrue(policy.shouldAdvanceOnScreenOff())
    }
}
