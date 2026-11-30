package com.mmax.retrocontrol

import com.mmax.retrocontrol.data.FanCurvePoint
import com.mmax.retrocontrol.data.FanCurveSerializer
import com.mmax.retrocontrol.hardware.FanController
import com.mmax.retrocontrol.hardware.FanResponseController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FanResponseAndHysteresisTest {
    @Test
    fun slidingWindow_evaluatesContinuouslyWithoutBatchResetLagAtTwoSecondInterval() {
        val controller = FanResponseController()
        val curve: (Double) -> Double = { t ->
            when {
                t >= 65.0 -> 80.0
                t >= 50.0 -> 40.0
                else -> 0.0
            }
        }
        controller.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)

        // First 2 s sample has not yet warmed up the 3 s window (only 2 samples).
        assertEquals(0.0, controller.update(55.0, 2_000L, curve), 0.001)
        assertFalse(controller.isRamping(2_000L))

        // At 4 s the 0 ms sample ages out; window is [55, 55] and ramps up over 2 s.
        assertEquals(0.0, controller.update(55.0, 4_000L, curve), 0.001)
        assertTrue(controller.isRamping(4_000L))
        assertEquals(20.0, controller.currentLevel(5_000L), 0.001)
        assertEquals(40.0, controller.currentLevel(6_000L), 0.001)
        assertFalse(controller.isRamping(6_000L))

        // Temperature steps to 70 C: at 6 s window is [55, 70] (median 62.5 -> 40%).
        assertEquals(40.0, controller.update(70.0, 6_000L, curve), 0.001)
        // At 8 s the sliding window immediately becomes [70, 70] without batch-clear reset lag.
        assertEquals(40.0, controller.update(70.0, 8_000L, curve), 0.001)
        assertTrue(controller.isRamping(8_000L))
        assertEquals(60.0, controller.currentLevel(9_000L), 0.001)
        assertEquals(80.0, controller.currentLevel(10_000L), 0.001)
    }

    @Test
    fun slidingWindow_handlesThreeSecondAndJitteredIntervalsWithoutResetLag() {
        val controller = FanResponseController()
        val curve: (Double) -> Double = { t ->
            when {
                t >= 65.0 -> 80.0
                t >= 50.0 -> 50.0
                else -> 0.0
            }
        }
        controller.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)

        // At 3 s elapsed, window [45, 60] has median 52.5 -> immediately triggers 50%.
        assertEquals(0.0, controller.update(60.0, 3_000L, curve), 0.001)
        assertEquals(25.0, controller.currentLevel(4_000L), 0.001)
        assertEquals(50.0, controller.currentLevel(5_000L), 0.001)

        // Jittered >3 s interval (3.15 s later) evicts stale entries while keeping the latest sample.
        assertEquals(50.0, controller.update(70.0, 6_150L, curve), 0.001)
        assertEquals(65.0, controller.currentLevel(7_150L), 0.001)
        assertEquals(80.0, controller.currentLevel(8_150L), 0.001)
    }

    @Test
    fun slidingWindow_acceptsJitteredFastSamplesOnceThreeSamplesCollected() {
        val controller = FanResponseController()
        controller.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)

        // 2nd sample (size 2, elapsed < 3 s) does not evaluate yet.
        assertEquals(25.0, controller.update(70.0, 317L) { 75.0 }, 0.001)
        assertFalse(controller.isRamping(317L))

        // 3rd sample (size 3) immediately evaluates median [50, 70, 70] = 70 -> starts 2 s ramp up.
        assertEquals(25.0, controller.update(70.0, 641L) { 75.0 }, 0.001)
        assertTrue(controller.isRamping(641L))
        assertEquals(50.0, controller.currentLevel(1_641L), 0.001)
        assertEquals(75.0, controller.currentLevel(2_641L), 0.001)
        assertFalse(controller.isRamping(2_641L))
    }

    @Test
    fun slidingWindow_rejectsTransientSpikeUnderFastAndOneSecondSampling() {
        val fastController = FanResponseController()
        val curve: (Double) -> Double = { t -> if (t < 60.0) 25.0 else 90.0 }
        fastController.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        listOf(50.0, 85.0, 50.0, 50.0, 50.0, 50.0).forEachIndexed { index, temp ->
            assertEquals(25.0, fastController.update(temp, (index + 1) * 500L, curve), 0.001)
        }
        assertEquals(25.0, fastController.currentLevel(6_000L), 0.001)

        val oneSecondController = FanResponseController()
        oneSecondController.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        listOf(50.0, 85.0, 50.0, 50.0, 50.0, 50.0).forEachIndexed { index, temp ->
            assertEquals(25.0, oneSecondController.update(temp, (index + 1) * 1_000L, curve), 0.001)
        }
        assertEquals(25.0, oneSecondController.currentLevel(9_000L), 0.001)
    }

    @Test
    fun asymmetricRamp_rampsUpOverTwoSecondsAndDownOverFiveSeconds() {
        val controller = FanResponseController()
        val curve: (Double) -> Double = { t -> if (t >= 60.0) 80.0 else 20.0 }
        controller.resetImmediate(tempC = 50.0, percent = 20.0, nowMs = 0L)

        // Ramp up: accepted at t = 1,000 ms (3 samples: [50, 65, 65]).
        controller.update(65.0, 500L, curve)
        controller.update(65.0, 1_000L, curve)
        assertTrue(controller.isRamping(1_000L))
        assertEquals(20.0, controller.currentLevel(1_000L), 0.001)
        assertEquals(50.0, controller.currentLevel(2_000L), 0.001)
        assertTrue(controller.isRamping(2_999L))
        assertEquals(80.0, controller.currentLevel(3_000L), 0.001)
        assertFalse(controller.isRamping(3_000L))

        // Ramp down: at t = 4,000 ms, cutoff = 1,000 ms -> window [65, 45], median 55 -> 20%.
        controller.update(45.0, 4_000L, curve)
        assertTrue(controller.isRamping(4_000L))
        assertEquals(80.0, controller.currentLevel(4_000L), 0.001)
        assertEquals(50.0, controller.currentLevel(6_500L), 0.001)
        assertTrue(controller.isRamping(8_999L))
        assertEquals(20.0, controller.currentLevel(9_000L), 0.001)
        assertFalse(controller.isRamping(9_000L))
    }

    @Test
    fun deadband_allowsZeroBoundaryCrossingsWhileIgnoringSmallNonZeroDeltas() {
        val deadbandController = FanResponseController(outputDeadbandPercent = 3.0)
        deadbandController.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        deadbandController.update(52.0, 3_000L) { 27.0 }
        assertEquals(25.0, deadbandController.currentLevel(10_000L), 0.001)

        val startController = FanResponseController(outputDeadbandPercent = 3.0)
        startController.resetImmediate(tempC = 45.0, percent = 0.0, nowMs = 0L)
        startController.update(50.0, 3_000L) { 2.0 }
        assertEquals(1.0, startController.currentLevel(4_000L), 0.001)
        assertEquals(2.0, startController.currentLevel(5_000L), 0.001)

        val stopController = FanResponseController(outputDeadbandPercent = 3.0)
        stopController.resetImmediate(tempC = 50.0, percent = 2.0, nowMs = 0L)
        stopController.update(45.0, 3_000L) { 0.0 }
        assertEquals(1.0, stopController.currentLevel(5_500L), 0.001)
        assertEquals(0.0, stopController.currentLevel(8_000L), 0.001)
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

        // Starts at 50 C and ramps up to 20% over 2 s.
        controller.update(50.0, 1_000L, points)
        controller.update(50.0, 2_000L, points)
        assertEquals(10.0, controller.currentLevel(3_000L), 0.001)
        assertEquals(20.0, controller.currentLevel(4_000L), 0.001)

        // Stays running at 48 C and 46.5 C (within 4 C hysteresis band).
        controller.update(48.0, 8_000L, points)
        assertEquals(20.0, controller.currentLevel(12_000L), 0.001)
        controller.update(46.5, 13_000L, points)
        assertEquals(20.0, controller.currentLevel(17_000L), 0.001)

        // Stops at 46.0 C and ramps down over 5 s.
        controller.update(46.0, 18_000L, points)
        assertEquals(10.0, controller.currentLevel(20_500L), 0.001)
        assertEquals(0.0, controller.currentLevel(23_000L), 0.001)

        // Does not re-trigger at 48 C while inactive.
        controller.update(48.0, 27_000L, points)
        assertEquals(0.0, controller.currentLevel(30_000L), 0.001)

        // Re-triggers when reaching 50 C again.
        controller.update(50.0, 31_000L, points)
        assertEquals(10.0, controller.currentLevel(32_000L), 0.001)
        assertEquals(20.0, controller.currentLevel(33_000L), 0.001)
    }

    @Test
    fun responseController_pointsOverloadInitializesActiveStateOnFirstUpdate() {
        val points = listOf(FanCurvePoint(50, 20), FanCurvePoint(80, 100))
        val controller = FanResponseController(hysteresisC = 4.0)

        assertEquals(20.0, controller.update(50.0, 1_000L, points), 0.001)
        controller.update(48.0, 5_000L, points)
        assertEquals(20.0, controller.currentLevel(10_000L), 0.001)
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
