package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.hardware.FanController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanResponseController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FanResponseAndHysteresisTest {
    @Test
    fun slidingWindow_requiresEightSecondWarmupBeforeEvaluating() {
        val controller = FanResponseController()
        val curve: (Double) -> Double = { t ->
            when {
                t >= 65.0 -> 80.0
                t >= 50.0 -> 40.0
                else -> 0.0
            }
        }
        controller.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)

        // Even with >=3 samples, changes before the 8 s window warms up do not move the target.
        assertEquals(0.0, controller.update(55.0, 2_000L, curve), 0.001)
        assertEquals(0.0, controller.update(55.0, 4_000L, curve), 0.001)
        assertEquals(0.0, controller.update(55.0, 6_000L, curve), 0.001)
        assertFalse(controller.isRamping(6_000L))

        // At 8 s the 0 ms sample is inside cutoff and window [45, 55, 55, 55, 55] has median 55 -> 40%.
        // Rate-limited at 2%/s: 40% takes 20 s to reach.
        assertEquals(0.0, controller.update(55.0, 8_000L, curve), 0.001)
        assertTrue(controller.isRamping(8_000L))
        assertEquals(4.0, controller.currentLevel(10_000L), 0.001)
        assertEquals(20.0, controller.currentLevel(18_000L), 0.001)
        assertEquals(40.0, controller.currentLevel(28_000L), 0.001)
        assertFalse(controller.isRamping(28_000L))
    }

    @Test
    fun slidingWindow_rejectsTwoSecondNinetyDegreeSpikeUnderNormalAndOverlaySampling() {
        val curve: (Double) -> Double = { t -> if (t >= 80.0) 75.0 else 30.0 }

        // Normal 1 s cadence: 70°C baseline with a 2 s burst to 95°C.
        val normalController = FanResponseController()
        normalController.resetImmediate(tempC = 70.0, percent = 30.0, nowMs = 0L)
        val normalTemps = listOf(
            70.0, 70.0, 70.0, 70.0, 70.0, 70.0, 70.0, 70.0,
            95.0, 95.0,
            70.0, 70.0, 70.0, 70.0,
        )
        normalTemps.forEachIndexed { index, temp ->
            val atMs = (index + 1) * 1_000L
            assertEquals(30.0, normalController.update(temp, atMs, curve), 0.001)
            assertFalse(normalController.isRamping(atMs))
        }

        // Overlay 500 ms cadence: 70°C baseline with a 2 s (4-sample) burst to 95°C.
        val overlayController = FanResponseController()
        overlayController.resetImmediate(tempC = 70.0, percent = 30.0, nowMs = 0L)
        val overlayTemps = List(16) { 70.0 } + List(4) { 95.0 } + List(10) { 70.0 }
        overlayTemps.forEachIndexed { index, temp ->
            val atMs = (index + 1) * 500L
            assertEquals(30.0, overlayController.update(temp, atMs, curve), 0.001)
            assertFalse(overlayController.isRamping(atMs))
        }
    }

    @Test
    fun slidingWindow_retainsMinimumSampleFloorUnderSlowThreeSecondPolling() {
        val controller = FanResponseController()
        val curve: (Double) -> Double = { t -> if (t >= 60.0) 60.0 else 0.0 }
        controller.resetImmediate(tempC = 44.0, percent = 0.0, nowMs = 0L)

        // Slow 3 s below-start polling: single 92°C glitch must not penetrate even after >8 s.
        assertEquals(0.0, controller.update(44.0, 3_000L, curve), 0.001)
        assertEquals(0.0, controller.update(44.0, 6_000L, curve), 0.001)
        assertEquals(0.0, controller.update(92.0, 9_000L, curve), 0.001)
        assertFalse(controller.isRamping(9_000L))
        assertEquals(0.0, controller.update(44.0, 12_000L, curve), 0.001)
        assertFalse(controller.isRamping(12_000L))
    }

    @Test
    fun rateLimitedRamp_scalesDurationProportionallyAndReversesSmoothlyMidRamp() {
        val controller = FanResponseController()
        controller.resetImmediate(tempC = 50.0, percent = 20.0, nowMs = 0L)

        // Feed sustained 70°C samples until 8 s warm-up completes -> target 40% (+20% => 10 s at 2%/s).
        for (sec in 1..18) {
            controller.update(70.0, sec * 1_000L) { t -> if (t >= 65.0) 40.0 else 20.0 }
            when (sec) {
                8 -> {
                    assertTrue(controller.isRamping(8_000L))
                    assertEquals(20.0, controller.currentLevel(8_000L), 0.001)
                }
                11 -> assertEquals(26.0, controller.currentLevel(11_000L), 0.001)
                13 -> assertEquals(30.0, controller.currentLevel(13_000L), 0.001)
                17 -> assertTrue(controller.isRamping(17_999L))
                18 -> {
                    assertEquals(40.0, controller.currentLevel(18_000L), 0.001)
                    assertFalse(controller.isRamping(18_000L))
                }
            }
        }

        // Cool back down: at 1 s cadence, the 5th 50°C sample (t=23 s) flips the 8 s window median (<65°C) -> -20% => 10 s at 2%/s.
        for (sec in 19..23) {
            controller.update(50.0, sec * 1_000L) { t -> if (t >= 65.0) 40.0 else 20.0 }
        }
        assertTrue(controller.isRamping(23_000L))
        assertEquals(40.0, controller.currentLevel(23_000L), 0.001)

        // Reverse mid-ramp: feeding 80°C starting at t=24 s flips the median at t=28 s right when level hits 30% -> +20% => 10 s at 2%/s.
        for (sec in 24..28) {
            controller.update(80.0, sec * 1_000L) { t ->
                when {
                    t >= 75.0 -> 50.0
                    t >= 65.0 -> 40.0
                    else -> 20.0
                }
            }
        }
        assertEquals(30.0, controller.currentLevel(28_000L), 0.001)
        assertTrue(controller.isRamping(28_000L))
        assertEquals(40.0, controller.currentLevel(33_000L), 0.001)
        assertEquals(50.0, controller.currentLevel(38_000L), 0.001)
        assertFalse(controller.isRamping(38_000L))
    }

    @Test
    fun deadband_allowsZeroBoundaryCrossingsWhileIgnoringSmallNonZeroDeltas() {
        val deadbandController = FanResponseController(outputDeadbandPercent = 4.0)
        deadbandController.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        for (sec in 1..8) {
            deadbandController.update(52.0, sec * 1_000L) { 28.5 }
        }
        assertEquals(25.0, deadbandController.currentLevel(20_000L), 0.001)

        val startController = FanResponseController(outputDeadbandPercent = 4.0)
        startController.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)
        for (sec in 1..8) {
            startController.update(50.0, sec * 1_000L) { 3.0 }
        }
        assertEquals(2.0, startController.currentLevel(9_000L), 0.001)
        assertEquals(3.0, startController.currentLevel(9_500L), 0.001)

        val stopController = FanResponseController(outputDeadbandPercent = 4.0)
        stopController.resetImmediate(tempC = 50.0, percent = 3.0, nowMs = 0L)
        for (sec in 1..8) {
            stopController.update(45.0, sec * 1_000L) { 0.0 }
        }
        assertEquals(1.0, stopController.currentLevel(9_000L), 0.001)
        assertEquals(0.0, stopController.currentLevel(9_500L), 0.001)
    }

    @Test
    fun usbThermalPreset_usesFiveSecondWindowAndGentleFourUpTwoDownRates() {
        val usbController = FanResponseController.forUsbThermal()
        val curve: (Double) -> Double = { t ->
            when {
                t >= 55.0 -> 40.0
                t >= 48.0 -> 20.0
                else -> 0.0
            }
        }
        usbController.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)

        // 5 s warm-up: 20% ramp-up at 4%/s takes 5 s while samples continue at 1 s cadence.
        for (sec in 1..4) {
            assertEquals(0.0, usbController.update(50.0, sec * 1_000L, curve), 0.001)
        }
        assertEquals(0.0, usbController.update(50.0, 5_000L, curve), 0.001)
        for (sec in 6..10) {
            usbController.update(50.0, sec * 1_000L, curve)
            if (sec == 7) assertEquals(8.0, usbController.currentLevel(7_000L), 0.001)
        }
        assertEquals(20.0, usbController.currentLevel(10_000L), 0.001)

        // Cool down to 0%: at 1 s cadence over 5 s window, the 3rd 40°C sample (t=13 s) flips median <48°C -> 10 s at 2%/s.
        for (sec in 11..13) {
            usbController.update(40.0, sec * 1_000L, curve)
        }
        assertEquals(20.0, usbController.currentLevel(13_000L), 0.001)
        assertEquals(10.0, usbController.currentLevel(18_000L), 0.001)
        assertEquals(0.0, usbController.currentLevel(23_000L), 0.001)
    }

    @Test
    fun interpolateWithHysteresis_appliesStartAndStopBand() {
        val points = listOf(FanCurvePoint(50, 20), FanCurvePoint(80, 100))

        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(60.0, emptyList(), true), 0.001)

        // Inactive: off below 50 C, turns on at 50 C.
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(49.9, points, currentlyActive = false), 0.001)
        assertEquals(20.0, FanCurveSerializer.interpolateWithHysteresis(50.0, points, currentlyActive = false), 0.001)
        assertEquals(60.0, FanCurveSerializer.interpolateWithHysteresis(65.0, points, currentlyActive = false), 0.001)

        // Active with 4 C hysteresis: stays running down to 46.5 C, stops at 46.0 C.
        assertEquals(60.0, FanCurveSerializer.interpolateWithHysteresis(65.0, points, currentlyActive = true), 0.001)
        assertEquals(20.0, FanCurveSerializer.interpolateWithHysteresis(50.0, points, currentlyActive = true), 0.001)
        assertEquals(20.0, FanCurveSerializer.interpolateWithHysteresis(48.0, points, currentlyActive = true), 0.001)
        assertEquals(20.0, FanCurveSerializer.interpolateWithHysteresis(46.5, points, currentlyActive = true), 0.001)
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(46.0, points, currentlyActive = true), 0.001)
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(45.0, points, currentlyActive = true), 0.001)

        // After stopping (inactive): does not re-trigger at 48 C until reaching 50 C again.
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(48.0, points, currentlyActive = false), 0.001)
        assertEquals(20.0, FanCurveSerializer.interpolateWithHysteresis(50.0, points, currentlyActive = false), 0.001)

        // Zero or negative hysteresis still preserves active output at startTemp.
        assertEquals(
            20.0,
            FanCurveSerializer.interpolateWithHysteresis(50.0, points, currentlyActive = true, hysteresisC = 0.0),
            0.001,
        )
        assertEquals(
            0.0,
            FanCurveSerializer.interpolateWithHysteresis(49.9, points, currentlyActive = true, hysteresisC = -2.0),
            0.001,
        )
    }

    @Test
    fun responseController_pointsOverloadEnforcesStartStopHysteresis() {
        val points = listOf(FanCurvePoint(50, 20), FanCurvePoint(80, 100))
        val controller = FanResponseController(hysteresisC = 4.0)
        controller.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)

        // Starts at 50 C after 8 s warm-up and ramps up to 20% at 2%/s (10 s).
        for (sec in 1..8) {
            controller.update(50.0, sec * 1_000L, points)
        }
        assertEquals(10.0, controller.currentLevel(13_000L), 0.001)
        assertEquals(20.0, controller.currentLevel(18_000L), 0.001)

        // Stays running at 48 C and 46.5 C (within 4 C hysteresis band).
        for (sec in 19..24) {
            controller.update(48.0, sec * 1_000L, points)
        }
        assertEquals(20.0, controller.currentLevel(24_000L), 0.001)
        for (sec in 25..30) {
            controller.update(46.5, sec * 1_000L, points)
        }
        assertEquals(20.0, controller.currentLevel(30_000L), 0.001)

        // Stops at 46.0 C and ramps down to 0% at 2%/s (10 s).
        for (sec in 31..35) {
            controller.update(46.0, sec * 1_000L, points)
        }
        assertEquals(20.0, controller.currentLevel(35_000L), 0.001)
        assertEquals(10.0, controller.currentLevel(40_000L), 0.001)
        assertEquals(0.0, controller.currentLevel(45_000L), 0.001)

        // Does not re-trigger at 48 C while inactive.
        for (sec in 46..54) {
            controller.update(48.0, sec * 1_000L, points)
        }
        assertEquals(0.0, controller.currentLevel(54_000L), 0.001)

        // Re-triggers when reaching 50 C again and ramps at 2%/s.
        for (sec in 55..59) {
            controller.update(50.0, sec * 1_000L, points)
        }
        assertEquals(10.0, controller.currentLevel(64_000L), 0.001)
        assertEquals(20.0, controller.currentLevel(69_000L), 0.001)
    }

    @Test
    fun responseController_pointsOverloadInitializesActiveStateOnFirstUpdate() {
        val points = listOf(FanCurvePoint(50, 20), FanCurvePoint(80, 100))
        val controller = FanResponseController(hysteresisC = 4.0)

        assertEquals(20.0, controller.update(50.0, 1_000L, points), 0.001)
        for (sec in 2..10) {
            controller.update(48.0, sec * 1_000L, points)
        }
        assertEquals(20.0, controller.currentLevel(15_000L), 0.001)
    }

    @Test
    fun fanController_percentToPwmProtectsMinimumReliableNonZeroPwm() {
        assertEquals(0, FanController.percentToPwm(0))
        assertEquals(FanController.MIN_RELIABLE_PWM, FanController.percentToPwm(1))
        assertEquals(38, FanController.percentToPwm(1))
        assertEquals(38, FanController.percentToPwm(10))
        assertEquals(38, FanController.percentToPwm(15))
        assertEquals(128, FanController.percentToPwm(50))
        assertEquals(255, FanController.percentToPwm(100))
        assertEquals(0, FanController.percentToPwm(-5))
        assertEquals(255, FanController.percentToPwm(120))
    }
}
