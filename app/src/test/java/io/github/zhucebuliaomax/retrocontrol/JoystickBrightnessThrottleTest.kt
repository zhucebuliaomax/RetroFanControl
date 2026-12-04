package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfile
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickBrightnessThrottle
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickRgbMode
import io.github.zhucebuliaomax.retrocontrol.hardware.isBrightnessOnlyUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JoystickBrightnessThrottleTest {

    @Test
    fun firstChangeEmitsImmediatelyAndSubsequentChangesInsideIntervalAreDeferred() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 42, minIntervalMs = 180L)

        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(61),
            throttle.onTargetChanged(61, nowMs = 1_000L),
        )
        assertFalse(throttle.hasPending)

        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(150L),
            throttle.onTargetChanged(87, nowMs = 1_030L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(100L),
            throttle.onTargetChanged(179, nowMs = 1_080L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(50L),
            throttle.onTargetChanged(255, nowMs = 1_130L),
        )
        assertTrue(throttle.hasPending)

        // Waking early still stays inside the safe interval.
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(10L),
            throttle.onIntervalElapsed(nowMs = 1_170L),
        )
        // Once outside the safe interval, only the latest brightness is emitted.
        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(255),
            throttle.onIntervalElapsed(nowMs = 1_180L),
        )
        assertFalse(throttle.hasPending)
        assertEquals(
            JoystickBrightnessThrottle.Decision.None,
            throttle.onIntervalElapsed(nowMs = 1_400L),
        )
    }

    @Test
    fun returningToLastEmittedBrightnessInsideIntervalCancelsPendingUpdate() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 42, minIntervalMs = 180L)

        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(61),
            throttle.onTargetChanged(61, nowMs = 1_000L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(140L),
            throttle.onTargetChanged(125, nowMs = 1_040L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.None,
            throttle.onTargetChanged(61, nowMs = 1_090L),
        )
        assertFalse(throttle.hasPending)
        assertEquals(
            JoystickBrightnessThrottle.Decision.None,
            throttle.onIntervalElapsed(nowMs = 1_200L),
        )
    }

    @Test
    fun trailingEmissionStartsFreshSafeIntervalWindow() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 10, minIntervalMs = 180L)

        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(21),
            throttle.onTargetChanged(21, nowMs = 100L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(130L),
            throttle.onTargetChanged(42, nowMs = 150L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(42),
            throttle.onIntervalElapsed(nowMs = 280L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(140L),
            throttle.onTargetChanged(87, nowMs = 320L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(87),
            throttle.onIntervalElapsed(nowMs = 460L),
        )
    }

    @Test
    fun flushPendingReturnsUnsentBrightnessOnDispose() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 42, minIntervalMs = 180L)

        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(61),
            throttle.onTargetChanged(61, nowMs = 1_000L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(120L),
            throttle.onTargetChanged(179, nowMs = 1_060L),
        )

        assertEquals(179, throttle.flushPending(nowMs = 1_090L))
        assertFalse(throttle.hasPending)
        assertNull(throttle.flushPending(nowMs = 1_095L))
    }

    @Test
    fun syncExternalPreventsRedundantEmitForSameBrightness() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 42, minIntervalMs = 180L)
        throttle.syncExternal(125)

        assertEquals(
            JoystickBrightnessThrottle.Decision.None,
            throttle.onTargetChanged(125, nowMs = 500L),
        )
        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(179),
            throttle.onTargetChanged(179, nowMs = 500L),
        )
    }

    @Test
    fun brightnessOnlyUpdateDetectionMatchesOnlyNonForcedBrightnessChanges() {
        val base = JoystickProfile(
            id = "p1",
            name = "Rainbow",
            mode = JoystickRgbMode.RAINBOW,
            red = 255,
            green = 100,
            blue = 0,
            brightness = 42,
        )

        assertTrue(isBrightnessOnlyUpdate(base, base.copy(brightness = 125), force = false))
        assertFalse(isBrightnessOnlyUpdate(base, base.copy(brightness = 125), force = true))
        assertFalse(isBrightnessOnlyUpdate(base, base.copy(brightness = 42), force = false))
        assertFalse(isBrightnessOnlyUpdate(base, base.copy(red = 0, brightness = 125), force = false))
        assertFalse(
            isBrightnessOnlyUpdate(
                base,
                base.copy(mode = JoystickRgbMode.WAVE, brightness = 125),
                force = false,
            )
        )
        assertFalse(
            isBrightnessOnlyUpdate(
                base.copy(mode = JoystickRgbMode.OFF),
                base.copy(mode = JoystickRgbMode.OFF, brightness = 125),
                force = false,
            )
        )
        assertFalse(isBrightnessOnlyUpdate(null, base, force = false))
        assertFalse(isBrightnessOnlyUpdate(base, null, force = false))
    }
}
