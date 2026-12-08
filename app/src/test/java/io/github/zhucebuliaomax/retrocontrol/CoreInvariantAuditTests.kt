package io.github.zhucebuliaomax.retrocontrol

import android.os.BatteryManager
import io.github.zhucebuliaomax.retrocontrol.data.AppControlProfile
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInFanCurve
import io.github.zhucebuliaomax.retrocontrol.data.ControlPreset
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetConfig
import io.github.zhucebuliaomax.retrocontrol.data.CpuFrequencyPolicy
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.GamepadButtonMapping
import io.github.zhucebuliaomax.retrocontrol.data.GamepadTriggerMode
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3FixedLandscapeBackup
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3PrefsEditor
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickBrightnessThrottle
import io.github.zhucebuliaomax.retrocontrol.hardware.ActiveFanSource
import io.github.zhucebuliaomax.retrocontrol.hardware.BatteryConnectionReader
import io.github.zhucebuliaomax.retrocontrol.hardware.CpuFrequencyController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanResponseController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanRuntimePolicy
import io.github.zhucebuliaomax.retrocontrol.hardware.FanSensorHealth
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickFrameBuffer
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedDiffPlanner
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedUpdate
import io.github.zhucebuliaomax.retrocontrol.hardware.KernelFanThermalController
import io.github.zhucebuliaomax.retrocontrol.hardware.NativeFanZone
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalKind
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalReading
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSnapshot
import io.github.zhucebuliaomax.retrocontrol.hardware.buildJoystickLedWritePlan
import io.github.zhucebuliaomax.retrocontrol.hardware.restoreNativeFanZones
import io.github.zhucebuliaomax.retrocontrol.service.AdaptiveForegroundPollPolicy
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundAppResolver
import io.github.zhucebuliaomax.retrocontrol.service.TileSyncEchoTracker
import io.github.zhucebuliaomax.retrocontrol.ui.BoundedIconCache
import io.github.zhucebuliaomax.retrocontrol.ui.uniqueImportedName
import io.github.zhucebuliaomax.retrocontrol.util.formatTemperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Line 1 deep-audit test suite:
 * - `testCounterexample_*`: witness tests asserting the expected invariant on crafted inputs that
 *   break baseline `codex/dev@f884387`.
 * - `testInvariant_*`: deterministic SplitMix64 randomized stress tests for confirmed invariants.
 */
class CoreInvariantAuditTests {

    private class SeededRandom(seed: Long) {
        private var state: Long = seed

        fun nextLong(): Long {
            state += 0x9E3779B97F4A7C15UL.toLong()
            var z = state
            z = (z xor (z ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
            z = (z xor (z ushr 27)) * 0x94D049BB133111EBUL.toLong()
            return z xor (z ushr 31)
        }

        fun nextInt(bound: Int): Int {
            require(bound > 0)
            return ((nextLong() ushr 1) % bound.toLong()).toInt()
        }

        fun nextInt(minInclusive: Int, maxInclusive: Int): Int =
            minInclusive + nextInt(maxInclusive - minInclusive + 1)

        fun nextBoolean(): Boolean = (nextLong() and 1L) != 0L

        fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / (1L shl 53).toDouble()

        fun nextDouble(min: Double, max: Double): Double = min + nextDouble() * (max - min)
    }

    // ============================================================================================
    // Section 1: Verified Counterexamples (Expected to FAIL on baseline f884387)
    // ============================================================================================

    @Test
    fun testCounterexample_interpolateNaNCrashes() {
        val points = listOf(FanCurvePoint(40, 20), FanCurvePoint(80, 100))
        val output = FanCurveSerializer.interpolate(Double.NaN, points)
        assertTrue("Expected finite output on NaN input, got $output", output.isFinite())
        assertEquals(0.0, output, 0.0)
    }

    @Test
    fun testCounterexample_interpolateWithHysteresisNaNAndNaNHysteresis() {
        val points = listOf(FanCurvePoint(50, 20), FanCurvePoint(80, 100))

        // Inactive + NaN temperature must not throw IndexOutOfBoundsException(-2).
        val inactiveNaN = FanCurveSerializer.interpolateWithHysteresis(
            tempC = Double.NaN,
            points = points,
            currentlyActive = false,
        )
        assertEquals(0.0, inactiveNaN, 0.0)

        // Active + NaN temperature must not request non-zero speed.
        val activeNaN = FanCurveSerializer.interpolateWithHysteresis(
            tempC = Double.NaN,
            points = points,
            currentlyActive = true,
        )
        assertEquals(0.0, activeNaN, 0.0)

        // Active + NaN hysteresis at 20°C (30°C below start) must still stop the fan.
        val nanHysteresis = FanCurveSerializer.interpolateWithHysteresis(
            tempC = 20.0,
            points = points,
            currentlyActive = true,
            hysteresisC = Double.NaN,
        )
        assertEquals(0.0, nanHysteresis, 0.0)
    }

    @Test
    fun testCounterexample_fanResponseControllerNaNPoisonsState() {
        val directReset = FanResponseController()
        val resetLevel = directReset.resetImmediate(tempC = 50.0, percent = Double.NaN, nowMs = 0L)
        assertTrue("resetImmediate must produce finite output, got $resetLevel", resetLevel.isFinite())
        assertTrue("resetImmediate must stay in 0..100, got $resetLevel", resetLevel in 0.0..100.0)

        val controller = FanResponseController()
        controller.resetImmediate(tempC = 40.0, percent = 0.0, nowMs = 0L)
        for (sec in 1..10) {
            val out = controller.update(Double.NaN, sec * 1_000L) { t -> t }
            assertTrue("Output must stay finite at t=${sec}s, got $out", out.isFinite())
            assertTrue("Output must stay in 0..100 at t=${sec}s, got $out", out in 0.0..100.0)
        }
        val levelDuringOutage = controller.currentLevel(15_000L)
        assertTrue(
            "currentLevel must remain finite and in 0..100, got $levelDuringOutage",
            levelDuringOutage.isFinite() && levelDuringOutage in 0.0..100.0,
        )

        // After valid temperatures resume, controller must recover and converge to 30%.
        for (sec in 16..30) {
            controller.update(55.0, sec * 1_000L) { 30.0 }
        }
        assertEquals(30.0, controller.currentLevel(60_000L), 0.001)
    }

    @Test
    fun testCounterexample_fanResponseControllerTimestampRegressionTrapsExpiredSample() {
        val controller = FanResponseController(
            filterWindowMs = 8_000L,
            outputDeadbandPercent = 4.0,
            minWindowSamples = 3,
        )
        val curve: (Double) -> Double = { t -> if (t >= 80.0) 80.0 else 20.0 }

        controller.resetImmediate(tempC = 50.0, percent = 20.0, nowMs = 10_000L)
        // Out-of-order / regressed timestamps far earlier than the [10s, 18s] window.
        controller.update(90.0, 2_000L, curve)
        controller.update(90.0, 3_000L, curve)
        controller.update(90.0, 4_000L, curve)
        controller.update(90.0, 4_500L, curve)

        // All 3 samples actually inside [10_000, 18_000] are 50.0°C (target 20%).
        controller.update(50.0, 17_000L, curve)
        controller.update(50.0, 18_000L, curve)

        assertFalse(
            "Expired regressed samples must not trigger a ramp to 80%",
            controller.isRamping(18_000L),
        )
        assertEquals(20.0, controller.currentLevel(48_000L), 0.001)
    }

    @Test
    fun testCounterexample_batteryConnectionReaderPercentageOverflow() {
        val state = BatteryConnectionReader.fromExtras(
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            status = BatteryManager.BATTERY_STATUS_NOT_CHARGING,
            level = 30_000_000,
            scale = 30_000_000,
        )
        assertEquals(100, state.level)
        assertTrue("100% plugged & not charging must report batteryFull=true", state.batteryFull)
    }

    @Test
    fun testCounterexample_joystickLedWritePlanPartialColorDesyncsCache() {
        val path = "/sys/class/leds/left:stick:0"
        val initial = JoystickLedUpdate(red = 10, green = 20, blue = 30, brightness = 40)

        // Incomplete RGB update does not write multi_intensity.
        val partialPlan = buildJoystickLedWritePlan(
            updates = mapOf(path to JoystickLedUpdate(red = 255)),
            previousStates = mapOf(path to initial),
        )
        assertTrue(partialPlan.script.isBlank())

        // Because red=255 was never written, a subsequent complete update with red=255 MUST write!
        val followUp = buildJoystickLedWritePlan(
            updates = mapOf(path to JoystickLedUpdate(red = 255, green = 20, blue = 30, brightness = 40)),
            previousStates = partialPlan.nextStates,
        )
        assertTrue(
            "Hardware still has red=10; follow-up plan must emit multi_intensity write",
            followUp.script.contains("multi_intensity"),
        )
    }

    @Test
    fun testCounterexample_joystickBrightnessThrottleMinValueSentinelCollision() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 42, minIntervalMs = 180L)
        assertEquals(
            JoystickBrightnessThrottle.Decision.EmitNow(61),
            throttle.onTargetChanged(61, nowMs = Long.MIN_VALUE),
        )
        // 1 ms later is strictly inside the 180 ms cooldown window and must be deferred.
        assertEquals(
            JoystickBrightnessThrottle.Decision.Defer(179L),
            throttle.onTargetChanged(100, nowMs = Long.MIN_VALUE + 1L),
        )
    }

    @Test
    fun testCounterexample_cpuPolicyParserAcceptsNegativeIdAndDuplicates() {
        val parsed = CpuFrequencyController.parsePolicyLines(
            listOf(
                "-1|0|307200 1344000|307200|1344000|307200|1344000",
                "0|0 1|307200 1344000|307200|1344000|307200|1344000",
                "0|0 1|307200 1344000|307200|1344000|307200|1344000",
            ),
        )
        assertEquals(listOf(0), parsed.map { it.id })
    }

    @Test
    fun testCounterexample_ratioFrequencyAssumesAscendingSupportedFrequencies() {
        val descendingPolicy = CpuFrequencyPolicy(
            id = 0,
            cpuIds = listOf(0, 1, 2),
            supportedFrequencies = listOf(2_016_000, 1_785_600, 1_344_000, 307_200),
            currentMinFrequency = 307_200,
            currentMaxFrequency = 2_016_000,
            stockMinFrequency = 307_200,
            stockMaxFrequency = 2_016_000,
        )
        assertEquals(1_785_600, PerformanceProfilePreferences.ratioFrequency(descendingPolicy, 0.85))
    }

    @Test
    fun testCounterexample_launcherInitCircleDefaultReportsAppliedWhenNoMapCloseTag() {
        val emptySelfClosingXml =
            "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map />\n"
        val (updated, applied) = Launcher3PrefsEditor.initCircleDefault(emptySelfClosingXml)
        assertEquals(
            "applied flag must match whether icon_shape_model was actually inserted",
            updated.contains("""name="icon_shape_model""""),
            applied,
        )
    }

    @Test
    fun testCounterexample_foregroundAppResolverMatchesPrefixBeforeField() {
        val activityLines = listOf(
            "  prev=com.stale.app/.OldActivity topResumedActivity=null",
            "  ResumedActivity: ActivityRecord{123 u0 com.real.game/.GameActivity t5}",
        )
        assertEquals("com.real.game", ForegroundAppResolver.parseActivityPackage(activityLines))

        val windowLines = listOf(
            "  prev=com.stale.app/.OldActivity mCurrentFocus=null",
            "  mFocusedApp=ActivityRecord{123 u0 com.real.game/.GameActivity t5}",
        )
        assertEquals("com.real.game", ForegroundAppResolver.parseWindowPackage(windowLines))
    }

    @Test
    fun testCounterexample_controlPresetConfigNonGameFallbackUsesGamePreset() {
        val config = ControlPresetConfig(
            catalog = ControlPresetCatalog(),
            selectedPresetId = ControlPresetCatalog.DEFAULT_ID,
            selectedNonGamePresetId = "deleted-custom-id",
        )
        assertEquals(
            ControlPresetCatalog.OTHER_APPS_ID,
            config.defaultPreset(isGame = false).id,
        )
    }

    @Test
    fun testCounterexample_thermalSnapshotNaNReadingPoisonsControlTemp() {
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 50.0),
                ThermalReading("thermal_zone2", "cpu-1", ThermalKind.CPU, Double.NaN),
                ThermalReading("thermal_zone3", "gpu-0", ThermalKind.GPU, 60.0),
            ),
        )
        assertTrue(
            "controlTempC must remain finite when valid sensors exist, got ${snapshot.controlTempC}",
            snapshot.controlTempC.isFinite(),
        )
        assertEquals(60.0, snapshot.controlTempC, 0.001)
    }

    // ============================================================================================
    // Section 2: Confirmed Strong Invariants (Deterministic SplitMix64 Stress Tests)
    // ============================================================================================

    @Test
    fun testInvariant_fanCurveSerializeParseRoundTripAndMonotonicity() {
        val seed = 0x51A7_0001L
        val rng = SeededRandom(seed)
        repeat(300) { caseIndex ->
            val rawCount = rng.nextInt(2, 12)
            val rawPoints = List(rawCount) {
                FanCurvePoint(
                    tempC = rng.nextInt(20, 100),
                    speedPercent = rng.nextInt(0, 100),
                )
            }
            val sanitized = FanCurveSerializer.sanitize(rawPoints)
            val ctx = "seed=$seed caseIndex=$caseIndex rawPoints=$rawPoints"

            // Sanitize is idempotent and strictly sorted with unique temperatures.
            assertEquals(ctx, sanitized, FanCurveSerializer.sanitize(sanitized))
            for (i in 1 until sanitized.size) {
                assertTrue(ctx, sanitized[i - 1].tempC < sanitized[i].tempC)
            }

            if (sanitized.size >= 2) {
                // Serialize -> parse round-trip preserves sanitized points exactly.
                val roundTripped = FanCurveSerializer.parse(FanCurveSerializer.serialize(rawPoints))
                assertEquals(ctx, sanitized, roundTripped)
            }

            // Build a monotonic non-decreasing curve to verify interpolation monotonicity and bounds.
            val sortedTemps = sanitized.map { it.tempC }
            val monoSpeeds = List(sortedTemps.size) { rng.nextInt(0, 100) }.sorted()
            val monoCurve = sortedTemps.zip(monoSpeeds) { t, s -> FanCurvePoint(t, s) }

            val probes = listOf(
                Double.NEGATIVE_INFINITY,
                -50.0,
                0.0,
                19.9,
                monoCurve.first().tempC - 0.01,
                monoCurve.first().tempC.toDouble(),
                monoCurve.last().tempC.toDouble(),
                monoCurve.last().tempC + 0.01,
                125.0,
                Double.POSITIVE_INFINITY,
            ) + List(10) { rng.nextDouble(15.0, 105.0) }
            val sortedProbes = probes.sorted()

            var prevOut = -1.0
            for (temp in sortedProbes) {
                val out = FanCurveSerializer.interpolate(temp, monoCurve)
                assertTrue("$ctx temp=$temp out=$out", out.isFinite() && out in 0.0..100.0)
                assertTrue("$ctx non-monotonic at temp=$temp prev=$prevOut out=$out", out >= prevOut - 1e-9)
                if (temp < monoCurve.first().tempC) {
                    assertEquals("$ctx below start temp=$temp", 0.0, out, 0.0)
                }
                if (temp >= monoCurve.last().tempC) {
                    assertEquals("$ctx at/above last temp=$temp", monoCurve.last().speedPercent.toDouble(), out, 1e-9)
                }
                val hyst = rng.nextDouble(-5.0, 15.0)
                val inactive = FanCurveSerializer.interpolateWithHysteresis(temp, monoCurve, false, hyst)
                val active = FanCurveSerializer.interpolateWithHysteresis(temp, monoCurve, true, hyst)
                assertTrue("$ctx hyst=$hyst inactive=$inactive active=$active", active >= inactive - 1e-9)
                assertTrue("$ctx active bounds", active.isFinite() && active in 0.0..100.0)
                prevOut = out
            }
        }
    }

    @Test
    fun testInvariant_fanControllerPercentToPwmMonotonicAndFloor() {
        val seed = 0x51A7_0002L
        val rng = SeededRandom(seed)
        val extremes = listOf(Int.MIN_VALUE, -1000, -1, 0, 1, 15, 50, 99, 100, 101, 1000, Int.MAX_VALUE)
        val samples = (extremes + (-20..120).toList() + List(200) { rng.nextInt(-500, 500) }).sorted()

        var prevPwm = -1
        samples.forEachIndexed { caseIndex, percent ->
            val pwm = FanController.percentToPwm(percent)
            val ctx = "seed=$seed caseIndex=$caseIndex percent=$percent pwm=$pwm"
            assertTrue(ctx, pwm in 0..255)
            assertTrue(ctx, pwm >= prevPwm)
            when {
                percent <= 0 -> assertEquals(ctx, 0, pwm)
                percent >= 100 -> assertEquals(ctx, 255, pwm)
                else -> assertTrue(ctx, pwm in FanController.MIN_RELIABLE_PWM..255)
            }
            prevPwm = pwm
        }
    }

    @Test
    fun testInvariant_fanResponseControllerMonotonicTimeBoundsAndConvergence() {
        val seed = 0x51A7_0003L
        val rng = SeededRandom(seed)
        repeat(100) { caseIndex ->
            val startTemp = rng.nextInt(30, 55)
            val midTemp = rng.nextInt(startTemp + 5, 75)
            val endTemp = rng.nextInt(midTemp + 5, 95)
            val s1 = rng.nextInt(10, 40)
            val s2 = rng.nextInt(s1, 75)
            val s3 = rng.nextInt(s2, 100)
            val points = listOf(
                FanCurvePoint(startTemp, s1),
                FanCurvePoint(midTemp, s2),
                FanCurvePoint(endTemp, s3),
            )
            val controller = FanResponseController()
            var nowMs = rng.nextInt(0, 10_000).toLong()
            val initTemp = rng.nextDouble(20.0, 100.0)
            val initOut = controller.update(initTemp, nowMs, points)
            val ctx = "seed=$seed caseIndex=$caseIndex points=$points"
            assertTrue("$ctx initOut=$initOut", initOut.isFinite() && initOut in 0.0..100.0)

            // Random finite trajectory with strictly monotonic timestamps.
            repeat(40) { step ->
                nowMs += rng.nextInt(250, 3_500).toLong()
                val temp = rng.nextDouble(20.0, 100.0)
                val out = controller.update(temp, nowMs, points)
                assertTrue("$ctx step=$step out=$out", out.isFinite() && out in 0.0..100.0)
                val future = controller.currentLevel(nowMs + rng.nextInt(0, 60_000).toLong())
                assertTrue("$ctx step=$step future=$future", future.isFinite() && future in 0.0..100.0)
            }

            // Sustained cool temperature well below start - hysteresis must converge cleanly to 0%.
            val coolTemp = (startTemp - 10).toDouble()
            repeat(15) {
                nowMs += 1_000L
                val out = controller.update(coolTemp, nowMs, points)
                assertTrue("$ctx cool out=$out", out.isFinite() && out in 0.0..100.0)
            }
            val settledAt = nowMs + 60_000L
            assertFalse("$ctx should finish ramping by settledAt", controller.isRamping(settledAt))
            assertEquals("$ctx should settle to 0%", 0.0, controller.currentLevel(settledAt), 0.001)
        }
    }

    @Test
    fun testInvariant_fanRuntimePolicyArbitrationAndHysteresis() {
        val seed = 0x51A7_0004L
        val rng = SeededRandom(seed)
        val specialDoubles = listOf(
            null,
            Double.NaN,
            Double.NEGATIVE_INFINITY,
            Double.POSITIVE_INFINITY,
            -50.0,
            0.0,
            100.0,
            150.0,
        )
        repeat(300) { caseIndex ->
            val a = if (rng.nextBoolean()) {
                specialDoubles[rng.nextInt(specialDoubles.size)]
            } else {
                rng.nextDouble(-20.0, 120.0)
            }
            val b = if (rng.nextBoolean()) {
                specialDoubles[rng.nextInt(specialDoubles.size)]
            } else {
                rng.nextDouble(-20.0, 120.0)
            }
            val ab = FanRuntimePolicy.combineOutputs(a, b)
            val ba = FanRuntimePolicy.combineOutputs(b, a)
            val ctx = "seed=$seed caseIndex=$caseIndex a=$a b=$b"
            assertTrue(ctx, ab.isFinite() && ab in 0.0..100.0)
            assertEquals(ctx, ab, ba, 0.0)
            if (a != null && a.isFinite() && a in 0.0..100.0) {
                assertTrue(ctx, ab >= a)
            }

            val overlayVisible = rng.nextBoolean()
            val belowApp = rng.nextBoolean()
            val screenOffSettled = rng.nextBoolean()
            val batteryFull = rng.nextBoolean()
            val belowUsb = rng.nextBoolean()
            val bothInterval = FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.BOTH,
                overlayVisible,
                belowApp,
                screenOffSettled,
                batteryFull,
                belowUsb,
            )
            val appInterval = FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.APPLICATION,
                overlayVisible,
                belowApp,
                screenOffSettled,
                batteryFull,
                belowUsb,
            )
            val usbInterval = FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.USB,
                overlayVisible,
                belowApp,
                screenOffSettled,
                batteryFull,
                belowUsb,
            )
            assertEquals(ctx, minOf(appInterval, usbInterval), bothInterval)
            assertEquals(
                ctx,
                Long.MAX_VALUE,
                FanRuntimePolicy.sampleIntervalMs(ActiveFanSource.NONE, overlayVisible, belowApp),
            )

            // USB slow-charge override safety invariants.
            val featureEnabled = rng.nextBoolean()
            val plugged = rng.nextBoolean()
            val currentlyOverridden = rng.nextBoolean()
            val usbTemp = if (rng.nextInt(4) == 0) {
                specialDoubles[rng.nextInt(specialDoubles.size)]
            } else {
                rng.nextDouble(25.0, 80.0)
            }
            val nextOverride = FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = featureEnabled,
                externalPowerConnected = plugged,
                usbTempC = usbTemp,
                currentlyOverridden = currentlyOverridden,
            )
            if (!featureEnabled || !plugged) {
                assertFalse(ctx, nextOverride)
            } else if (usbTemp == null || !usbTemp.isFinite() || usbTemp <= 0.0) {
                assertEquals(ctx, currentlyOverridden, nextOverride)
            }
            // User manual slow charging is never turned off by USB override release.
            assertTrue(ctx, FanRuntimePolicy.effectiveSlowChargingEnabled(true, nextOverride))
            assertEquals(ctx, nextOverride, FanRuntimePolicy.effectiveSlowChargingEnabled(false, nextOverride))
        }
    }

    @Test
    fun testInvariant_fanSensorHealthFiveSecondHandback() {
        val seed = 0x51A7_0005L
        val rng = SeededRandom(seed)
        val invalidReadings = listOf(0.0, -0.1, -40.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)

        repeat(150) { caseIndex ->
            val health = FanSensorHealth()
            var nowMs = rng.nextInt(0, 50_000).toLong()
            var expectedMissingSince: Long? = null

            repeat(30) { step ->
                nowMs += rng.nextInt(0, 3_000).toLong()
                val isValid = rng.nextBoolean()
                val temp = if (isValid) {
                    rng.nextDouble(0.1, 120.0)
                } else {
                    invalidReadings[rng.nextInt(invalidReadings.size)]
                }
                val observedValid = health.observe(temp, nowMs)
                if (isValid) {
                    expectedMissingSince = null
                } else if (expectedMissingSince == null) {
                    expectedMissingSince = nowMs
                }
                val ctx = "seed=$seed caseIndex=$caseIndex step=$step nowMs=$nowMs temp=$temp"
                assertEquals(ctx, isValid, observedValid)
                assertEquals(ctx, expectedMissingSince != null, health.missing)
                val probeMs = nowMs + rng.nextInt(0, 6_000).toLong()
                val expectedHandback = expectedMissingSince?.let { probeMs - it >= 5_000L } == true
                assertEquals("$ctx probeMs=$probeMs", expectedHandback, health.shouldHandBack(probeMs))
            }
        }
    }

    @Test
    fun testInvariant_gamepadApplyScriptOrderAndIdempotence() {
        val seed = 0x51A7_0006L
        val rng = SeededRandom(seed)
        val layouts = FaceButtonLayout.entries
        val mappings = GamepadButtonMapping.entries
        val triggers = GamepadTriggerMode.entries

        repeat(200) { caseIndex ->
            val target = GamepadController.State(
                layout = layouts[rng.nextInt(layouts.size)],
                m1 = mappings[rng.nextInt(mappings.size)],
                m2 = mappings[rng.nextInt(mappings.size)],
                triggerMode = triggers[rng.nextInt(triggers.size)],
            )
            val observed = GamepadController.ObservedState(
                layout = if (rng.nextInt(4) == 0) null else layouts[rng.nextInt(layouts.size)],
                m1 = if (rng.nextInt(4) == 0) null else mappings[rng.nextInt(mappings.size)],
                m2 = if (rng.nextInt(4) == 0) null else mappings[rng.nextInt(mappings.size)],
                triggerMode = if (rng.nextInt(4) == 0) null else triggers[rng.nextInt(triggers.size)],
            )
            val ctx = "seed=$seed caseIndex=$caseIndex observed=$observed target=$target"

            // Identical target produces empty script.
            assertEquals(ctx, "", GamepadController.buildApplyScript(target, target))

            val script = GamepadController.buildApplyScript(observed, target)
            val lines = if (script.isEmpty()) emptyList() else script.lines()
            val expectedOrder = mutableListOf<String>()
            if (observed.m1 != target.m1) expectedOrder += "echo ${target.m1.sysfsValue} > ${GamepadController.M1_PATH}"
            if (observed.m2 != target.m2) expectedOrder += "echo ${target.m2.sysfsValue} > ${GamepadController.M2_PATH}"
            if (observed.triggerMode != target.triggerMode) {
                expectedOrder += "echo ${target.triggerMode.sysfsValue} > ${GamepadController.TRIGGER_PATH}"
            }
            if (observed.layout != target.layout) {
                expectedOrder += "echo ${target.layout.sysfsValue} > ${GamepadController.LAYOUT_PATH}"
            }
            assertEquals(ctx, expectedOrder, lines)
        }
    }

    @Test
    fun testInvariant_kernelFanTripParsingAndRestoreResilience() {
        val seed = 0x51A7_0007L
        val rng = SeededRandom(seed)
        val zonePathRegex = Regex("/sys/class/thermal/thermal_zone[0-9]+")
        val junkTokens = listOf("", " ", "|", "a|b|c|d|e", "/tmp/thermal_zone1|cpu|0|50000", "thermal_zone1|cpu|-2|50000")

        repeat(150) { caseIndex ->
            val lines = buildList {
                repeat(rng.nextInt(1, 10)) {
                    if (rng.nextBoolean()) {
                        val zoneId = rng.nextInt(0, 99)
                        val type = listOf("cpu-0", "gpuss-0", "usb-therm", "skin-therm", "battery", "ddr")[rng.nextInt(6)]
                        val tripIdx = rng.nextInt(0, 5)
                        val tempStr = if (rng.nextBoolean()) rng.nextInt(30_000, 125_000).toString() else ""
                        add("/sys/class/thermal/thermal_zone$zoneId|$type|$tripIdx|$tempStr")
                    } else {
                        add(junkTokens[rng.nextInt(junkTokens.size)])
                    }
                }
            }
            val ctx = "seed=$seed caseIndex=$caseIndex lines=$lines"
            val trips = KernelFanThermalController.parseDiscoveredFanTrips(lines)
            for (trip in trips) {
                assertTrue(ctx, zonePathRegex.matches(trip.zonePath))
                assertTrue(ctx, trip.zoneType.isNotEmpty())
                assertTrue(ctx, trip.tripIndex >= 0)
            }
            assertEquals(
                ctx,
                trips.size,
                trips.distinctBy { Triple(it.zonePath, it.zoneType, it.tripIndex) }.size,
            )

            // Restore attempts every zone even when random writes fail, returning true iff all succeed.
            val zoneCount = rng.nextInt(1, 5)
            val zones = List(zoneCount) { idx ->
                NativeFanZone(
                    path = "/sys/class/thermal/thermal_zone$idx",
                    mode = if (rng.nextBoolean()) "enabled" else "disabled",
                    governor = "step_wise",
                    temperatures = mapOf("/sys/class/thermal/thermal_zone$idx/trip_point_0_temp" to (45_000 + idx * 5_000)),
                )
            }
            val failPath = if (rng.nextBoolean()) "/sys/class/thermal/thermal_zone${rng.nextInt(zoneCount)}/trip_point_0_temp" else null
            val stopOk = rng.nextBoolean()
            val written = mutableMapOf<String, String>()
            val result = restoreNativeFanZones(
                zones = zones,
                read = { "user_space" },
                write = { path, value ->
                    if (path == failPath) {
                        false
                    } else {
                        written[path] = value
                        true
                    }
                },
                stopDirectPwm = { stopOk },
            )
            assertEquals(ctx, failPath == null && stopOk, result)
            // Every non-failing zone still had its governor and mode restored.
            zones.forEach { zone ->
                assertEquals(ctx, zone.governor, written["${zone.path}/policy"])
                assertEquals(ctx, zone.mode, written["${zone.path}/mode"])
            }
        }
    }

    @Test
    fun testInvariant_tileSyncEchoTrackerConsistency() {
        val seed = 0x51A7_0008L
        val rng = SeededRandom(seed)
        val keys = listOf("k_fan", "k_btn", "k_perf")
        val values = listOf<Any?>(null, "a", "b", "c", true, false)

        repeat(150) { caseIndex ->
            val tracker = TileSyncEchoTracker()
            val expectedCount = mutableMapOf<String, Int>()
            val expectedLatest = mutableMapOf<String, Any?>()
            val currentPref = mutableMapOf<String, Any?>()

            repeat(30) { step ->
                val key = keys[rng.nextInt(keys.size)]
                val ctx = "seed=$seed caseIndex=$caseIndex step=$step key=$key"
                when (rng.nextInt(3)) {
                    0 -> {
                        // Mirror write
                        val prev = currentPref[key]
                        val next = values[rng.nextInt(values.size)]
                        val recorded = tracker.recordMirrorWrite(key, prev, next)
                        assertEquals(ctx, prev != next, recorded)
                        if (recorded) {
                            currentPref[key] = next
                            expectedCount[key] = (expectedCount[key] ?: 0) + 1
                            expectedLatest[key] = next
                        }
                    }
                    1 -> {
                        // Consume with current pref value
                        val count = expectedCount[key] ?: 0
                        val expectedSuppressed = count > 0 && expectedLatest[key] == currentPref[key]
                        val actual = tracker.consumeIfMirrored(key, currentPref[key])
                        assertEquals(ctx, expectedSuppressed, actual)
                        if (expectedSuppressed) {
                            if (count <= 1) {
                                expectedCount.remove(key)
                                expectedLatest.remove(key)
                            } else {
                                expectedCount[key] = count - 1
                            }
                        } else {
                            expectedCount.remove(key)
                            expectedLatest.remove(key)
                        }
                    }
                    else -> {
                        // External user override followed by callback
                        val userValue = values[rng.nextInt(values.size)]
                        currentPref[key] = userValue
                        val count = expectedCount[key] ?: 0
                        val expectedSuppressed = count > 0 && expectedLatest[key] == userValue
                        val actual = tracker.consumeIfMirrored(key, userValue)
                        assertEquals(ctx, expectedSuppressed, actual)
                        if (expectedSuppressed) {
                            if (count <= 1) {
                                expectedCount.remove(key)
                                expectedLatest.remove(key)
                            } else {
                                expectedCount[key] = count - 1
                            }
                        } else {
                            expectedCount.remove(key)
                            expectedLatest.remove(key)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testInvariant_fanForegroundSyncManualOffNeverCleared() {
        val seed = 0x51A7_0009L
        val rng = SeededRandom(seed)
        val catalog = FanCurveCatalog()
        val gamePreset = ControlPreset(
            id = ControlPresetCatalog.DEFAULT_ID,
            name = "Game",
            isDefault = true,
            fanCurveId = BuiltInFanCurve.PERFORMANCE.id,
        )
        val offPreset = ControlPreset(
            id = ControlPresetCatalog.OTHER_APPS_ID,
            name = "Other apps",
            isDefault = true,
            fanCurveId = null,
        )
        val presetConfig = ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(gamePreset, offPreset)),
            selectedPresetId = gamePreset.id,
            selectedNonGamePresetId = offPreset.id,
        )
        val curveChoices = listOf(null, BuiltInFanCurve.QUIET.id, BuiltInFanCurve.NORMAL.id, BuiltInFanCurve.PERFORMANCE.id, "dangling")

        repeat(200) { caseIndex ->
            // Invariant A: manual tile OFF stays OFF across arbitrary foreground app switches.
            var selection = FanSelectionConfig(
                source = FanSelectionSource.DirectCurve(BuiltInFanCurve.NORMAL.id),
                enabled = false,
            )
            var disabledByApp = false
            var activeId: String? = null
            repeat(10) { step ->
                val appProfile = if (rng.nextBoolean()) {
                    AppControlProfile(
                        packageName = "pkg.$step",
                        fanCurveId = curveChoices[rng.nextInt(curveChoices.size)],
                    )
                } else {
                    null
                }
                val isGame = rng.nextBoolean()
                val res = FanSelectionPreferences.resolveForegroundSync(
                    currentActiveProfileId = activeId,
                    fallbackProfileId = BuiltInFanCurve.NORMAL.id,
                    previousSelection = selection,
                    previouslyDisabledByApp = disabledByApp,
                    presetConfig = presetConfig,
                    fanCatalog = catalog,
                    appProfile = appProfile,
                    appIsGame = isGame,
                )
                val ctx = "seed=$seed caseIndex=$caseIndex step=$step"
                assertNull(ctx, res.activeProfileId)
                assertFalse(ctx, res.selection.enabled)
                assertFalse(ctx, res.disabledByApp)
                assertFalse(ctx, res.persisted)
                selection = res.selection
                disabledByApp = res.disabledByApp
                activeId = res.activeProfileId
            }

            // Invariant B: enabled -> off-app -> game ALWAYS re-enables the game's curve.
            val toOff = FanSelectionPreferences.resolveForegroundSync(
                currentActiveProfileId = BuiltInFanCurve.PERFORMANCE.id,
                fallbackProfileId = BuiltInFanCurve.NORMAL.id,
                previousSelection = FanSelectionConfig(FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id), true),
                previouslyDisabledByApp = false,
                presetConfig = presetConfig,
                fanCatalog = catalog,
                appProfile = null,
                appIsGame = false,
            )
            val backToGame = FanSelectionPreferences.resolveForegroundSync(
                currentActiveProfileId = toOff.activeProfileId,
                fallbackProfileId = BuiltInFanCurve.NORMAL.id,
                previousSelection = toOff.selection,
                previouslyDisabledByApp = toOff.disabledByApp,
                presetConfig = presetConfig,
                fanCatalog = catalog,
                appProfile = null,
                appIsGame = true,
            )
            val ctx = "seed=$seed caseIndex=$caseIndex"
            assertTrue(ctx, toOff.disabledByApp)
            assertEquals(ctx, BuiltInFanCurve.PERFORMANCE.id, backToGame.activeProfileId)
            assertTrue(ctx, backToGame.selection.enabled)
            assertFalse(ctx, backToGame.disabledByApp)
        }
    }

    @Test
    fun testInvariant_launcher3BackupRoundTripAndIdempotence() {
        val seed = 0x51A7_000AL
        val rng = SeededRandom(seed)
        repeat(100) { caseIndex ->
            val hasFixedKey = rng.nextBoolean()
            val fixedVal = rng.nextBoolean()
            val hasFixedGrid = rng.nextBoolean()
            val extraKey = "pref_extra_$caseIndex"
            val xml = buildString {
                appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
                appendLine("<map>")
                if (hasFixedKey) {
                    appendLine("""    <boolean name="pref_fixed_landscape_mode" value="$fixedVal" />""")
                }
                if (hasFixedGrid) {
                    appendLine("""    <string name="idp_grid_name">fixed_landscape_mode</string>""")
                }
                appendLine("""    <boolean name="$extraKey" value="true" />""")
                appendLine("</map>")
            }
            val ctx = "seed=$seed caseIndex=$caseIndex hasFixedKey=$hasFixedKey fixedVal=$fixedVal hasFixedGrid=$hasFixedGrid"
            val originallyDisabled = Launcher3PrefsEditor.isFixedLandscapeDisabled(xml)
            val backup = Launcher3PrefsEditor.captureFixedLandscapeBackup(xml)
            assertEquals(ctx, backup, Launcher3FixedLandscapeBackup.decode(backup.encode()))

            val unfixedOnce = Launcher3PrefsEditor.applyUnfixLandscape(xml)
            val unfixedTwice = Launcher3PrefsEditor.applyUnfixLandscape(unfixedOnce)
            assertTrue(ctx, Launcher3PrefsEditor.isFixedLandscapeDisabled(unfixedOnce))
            assertEquals(ctx, unfixedOnce, unfixedTwice)
            assertTrue(ctx, unfixedOnce.contains(extraKey))

            val restored = Launcher3PrefsEditor.restoreFixedLandscape(unfixedOnce, backup)
            assertEquals(ctx, originallyDisabled, Launcher3PrefsEditor.isFixedLandscapeDisabled(restored))
            assertTrue(ctx, restored.contains(extraKey))
        }
    }

    @Test
    fun testInvariant_uniqueImportedNameUniquenessAndLengthBound() {
        val seed = 0x51A7_000BL
        val rng = SeededRandom(seed)
        val alphabet = "abcXYZ0123_- "
        val used = mutableSetOf<String>()

        repeat(200) { caseIndex ->
            val len = rng.nextInt(0, 60)
            val raw = buildString(len) {
                repeat(len) { append(alphabet[rng.nextInt(alphabet.length)]) }
            }
            val beforeSnapshot = used.toSet()
            val result = uniqueImportedName(raw, used)
            val ctx = "seed=$seed caseIndex=$caseIndex raw='$raw' result='$result'"
            assertTrue(ctx, result.isNotBlank())
            assertTrue(ctx, result.length <= 40)
            assertTrue(ctx, beforeSnapshot.none { it.equals(result, ignoreCase = true) })
            assertTrue(ctx, result in used)
        }
    }

    // -------------------------------------------------------------------------
    // Stage 3 regression tests for additional fixed static & boundary issues
    // -------------------------------------------------------------------------

    @Test
    fun testRegression_fanControllerWritePercentNaNReturnsFaultWithoutThrowing() {
        val nanResult = FanController.writePercent(Double.NaN)
        assertTrue(nanResult is FanController.WriteResult.Fault)
        assertEquals(
            FanController.ERROR_OUTPUT_INVALID,
            (nanResult as FanController.WriteResult.Fault).code,
        )
        val infResult = FanController.writePercent(Double.POSITIVE_INFINITY)
        assertTrue(infResult is FanController.WriteResult.Fault)
        assertEquals(0, FanController.sanitizePercent(Double.NaN))
        assertEquals(0, FanController.sanitizePercent(Double.NEGATIVE_INFINITY))
        assertEquals(100, FanController.sanitizePercent(150.0))
    }

    @Test
    fun testRegression_fanCurveLeadingZeroAnchorPreservesHysteresisBand() {
        val points = listOf(
            FanCurvePoint(45, 0),
            FanCurvePoint(60, 50),
            FanCurvePoint(80, 100),
        )
        // Inactive at 45°C stays off.
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(45.0, points, false, 4.0), 1e-6)
        // Active just below 45°C (within 4°C hysteresis band) stays on (>= 1%).
        assertTrue(FanCurveSerializer.interpolateWithHysteresis(43.0, points, true, 4.0) >= 1.0)
        // Active at or below stop threshold (45 - 4 = 41°C) turns off.
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(41.0, points, true, 4.0), 1e-6)
        // All-zero curve always returns 0%.
        val allZero = listOf(FanCurvePoint(40, 0), FanCurvePoint(80, 0))
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(70.0, allZero, true, 4.0), 1e-6)
    }

    @Test
    fun testRegression_tileSyncEchoTrackerBurstAndClearResetsPendingMirrors() {
        val tracker = TileSyncEchoTracker()
        assertTrue(tracker.recordMirrorWrite("k", "a", "b"))
        assertTrue(tracker.recordMirrorWrite("k", "b", "c"))
        // External override reverting to an earlier value ("b" != latest "c") must pass through and clear state.
        assertFalse(tracker.consumeIfMirrored("k", "b"))
        assertFalse(tracker.consumeIfMirrored("k", "c"))

        assertTrue(tracker.recordMirrorWrite("k", "b", "d"))
        tracker.clear()
        assertFalse(tracker.consumeIfMirrored("k", "d"))
    }

    @Test
    fun testRegression_fanRuntimePolicyFrequencySamplingGatedOnOverlayVisibility() {
        assertFalse(FanRuntimePolicy.shouldSampleFrequency(applicationSuspendedForScreenOff = false, overlayVisible = false))
        assertTrue(FanRuntimePolicy.shouldSampleFrequency(applicationSuspendedForScreenOff = false, overlayVisible = true))
        assertFalse(FanRuntimePolicy.shouldSampleFrequency(applicationSuspendedForScreenOff = true, overlayVisible = true))
        assertFalse(FanRuntimePolicy.shouldSampleFrequency(applicationSuspendedForScreenOff = true, overlayVisible = false))
    }

    @Test
    fun testRegression_displayFormattersThreadLocalTemperatureFormatting() {
        val formatted1 = formatTemperature(42.34)
        val formatted2 = formatTemperature(42.34)
        assertEquals(formatted1, formatted2)
        assertTrue(formatted1.endsWith("℃"))
    }

    @Test
    fun testRegression_cpuFrequencyControllerCachedPoliciesNonBlocking() {
        // Must return immediately without invoking root shell on JVM.
        val cached = CpuFrequencyController.cachedPolicies()
        assertTrue(cached.isEmpty() || cached.all { it.id >= 0 })
    }

    // -------------------------------------------------------------------------
    // Tier-B architectural optimization invariants (B-01 / B-02 / B-03 / B-04)
    // -------------------------------------------------------------------------

    @Test
    fun testInvariant_boundedIconCacheNeverExceedsMaxEntriesUnderRandomizedLoad() {
        val seed = 0xB010_0001L
        val rng = SeededRandom(seed)
        val capacity = 16
        val cache = BoundedIconCache<String, Int>(maxEntries = capacity)

        repeat(500) { step ->
            val key = "pkg.${rng.nextInt(0, 48)}"
            when (rng.nextInt(0, 4)) {
                0, 1 -> cache.put(key, step)
                2 -> cache.get(key)
                3 -> cache.markMissing(key)
                else -> cache.remove(key)
            }
            assertTrue(
                "seed=$seed step=$step size=${cache.size} exceeded capacity=$capacity",
                cache.size <= capacity,
            )
            if (cache.containsKey(key)) {
                assertFalse("Cached key $key must not simultaneously be marked missing", cache.isMissing(key))
            }
        }
    }

    @Test
    fun testInvariant_joystickLedDiffPlannerMatchesOracleAndPreservesUncommittedState() {
        val seed = 0xB030_0003L
        val rng = SeededRandom(seed)
        val planner = JoystickLedDiffPlanner()
        val frame = JoystickFrameBuffer()
        val hwR = IntArray(JoystickFrameBuffer.LED_COUNT) { -1 }
        val hwG = IntArray(JoystickFrameBuffer.LED_COUNT) { -1 }
        val hwB = IntArray(JoystickFrameBuffer.LED_COUNT) { -1 }
        val hwBr = IntArray(JoystickFrameBuffer.LED_COUNT) { -1 }

        repeat(300) { step ->
            frame.clear()
            val force = rng.nextInt(0, 20) == 0
            for (idx in 0 until JoystickFrameBuffer.LED_COUNT) {
                when (rng.nextInt(0, 4)) {
                    0 -> frame.set(
                        idx,
                        rng.nextInt(-20, 280),
                        rng.nextInt(-20, 280),
                        rng.nextInt(-20, 280),
                        rng.nextInt(-20, 280),
                    )
                    1 -> frame.setColor(
                        idx,
                        rng.nextInt(0, 255),
                        rng.nextInt(0, 255),
                        rng.nextInt(0, 255),
                    )
                    2 -> frame.setBrightness(idx, rng.nextInt(0, 255))
                    else -> Unit
                }
            }
            val compact = planner.planCompactCommand(frame, force = force)
            val fallback = planner.planFallbackScript(frame, force = force)
            assertEquals(
                "seed=$seed step=$step compact/fallback emptiness mismatch",
                compact.isEmpty(),
                fallback.isEmpty(),
            )
            val simulateWriteSuccess = rng.nextInt(0, 5) != 0
            if (simulateWriteSuccess) {
                // Apply planned commands to oracle hardware model and commit planner.
                if (compact.isNotEmpty()) {
                    compact.split(';').forEach { part ->
                        val tokens = part.split(' ')
                        val idx = tokens[1].toInt()
                        if (tokens[0] == "c") {
                            hwR[idx] = tokens[2].toInt()
                            hwG[idx] = tokens[3].toInt()
                            hwB[idx] = tokens[4].toInt()
                        } else if (tokens[0] == "b") {
                            hwBr[idx] = tokens[2].toInt()
                        }
                    }
                    planner.commit(frame)
                }
                // After successful apply+commit, oracle hardware must match every requested channel.
                for (idx in 0 until JoystickFrameBuffer.LED_COUNT) {
                    val bit = 1 shl idx
                    if ((frame.colorMask and bit) != 0) {
                        assertEquals("seed=$seed step=$step idx=$idx R mismatch", frame.red[idx], hwR[idx])
                        assertEquals("seed=$seed step=$step idx=$idx G mismatch", frame.green[idx], hwG[idx])
                        assertEquals("seed=$seed step=$step idx=$idx B mismatch", frame.blue[idx], hwB[idx])
                    }
                    if ((frame.brightnessMask and bit) != 0) {
                        assertEquals("seed=$seed step=$step idx=$idx Br mismatch", frame.brightness[idx], hwBr[idx])
                    }
                }
            } else {
                // Uncommitted failed write must NOT advance planner cache; re-planning same frame
                // must still emit identical commands.
                val retryCompact = planner.planCompactCommand(frame, force = force)
                assertEquals("seed=$seed step=$step uncommitted retry mismatch", compact, retryCompact)
            }
        }
    }

    @Test
    fun testInvariant_adaptiveForegroundPollPolicyMonotonicBackoffAndBoundedIntervals() {
        val seed = 0xB020_0002L
        val rng = SeededRandom(seed)
        val policy = AdaptiveForegroundPollPolicy()
        var nowMs = 0L
        var prevPkg: String? = null
        var prevDelay = AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS

        repeat(400) { step ->
            val dt = rng.nextInt(500, 12_000).toLong()
            nowMs += dt
            val switched = rng.nextInt(0, 12) == 0
            val pkg = if (switched || prevPkg == null) "com.app.${rng.nextInt(0, 20)}" else prevPkg
            val delayMs = policy.nextDelayMs(pkg, nowMs)
            assertTrue(
                "seed=$seed step=$step delay out of bounds: $delayMs",
                delayMs in AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS..AdaptiveForegroundPollPolicy.SLOW_INTERVAL_MS,
            )
            if (pkg == prevPkg) {
                assertTrue(
                    "seed=$seed step=$step backoff must be monotonically non-decreasing for same package ($prevDelay -> $delayMs)",
                    delayMs >= prevDelay,
                )
            } else {
                assertEquals(
                    "seed=$seed step=$step package change must reset to FAST interval",
                    AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS,
                    delayMs,
                )
            }
            prevPkg = pkg
            prevDelay = delayMs
        }
    }
}
