package io.github.zhucebuliaomax.retrocontrol

import android.content.Intent
import android.os.BatteryManager
import io.github.zhucebuliaomax.retrocontrol.data.AppControlProfile
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInPerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ControlPreset
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetConfig
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.GamepadButtonMapping
import io.github.zhucebuliaomax.retrocontrol.data.GamepadTriggerMode
import io.github.zhucebuliaomax.retrocontrol.data.IconMaskShape
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfile
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3FixedLandscapeBackup
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3PrefsEditor
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileConfig
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileResolver
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.PresetPreferences
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksPolicy
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickBrightnessThrottle
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickRgbMode
import io.github.zhucebuliaomax.retrocontrol.hardware.ActiveFanSource
import io.github.zhucebuliaomax.retrocontrol.hardware.BatteryConnectionReader
import io.github.zhucebuliaomax.retrocontrol.hardware.CpuFrequencyController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanResponseController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanRuntimePolicy
import io.github.zhucebuliaomax.retrocontrol.hardware.FanSensorHealth
import io.github.zhucebuliaomax.retrocontrol.hardware.FanZoneRuntimeState
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedUpdate
import io.github.zhucebuliaomax.retrocontrol.hardware.KernelFanThermalController
import io.github.zhucebuliaomax.retrocontrol.hardware.NativeFanZone
import io.github.zhucebuliaomax.retrocontrol.hardware.SocThermalMode
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalClassifier
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalKind
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalReading
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSensorReader
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSnapshot
import io.github.zhucebuliaomax.retrocontrol.hardware.buildJoystickLedWritePlan
import io.github.zhucebuliaomax.retrocontrol.hardware.buildReleaseFanCoolingDemandScript
import io.github.zhucebuliaomax.retrocontrol.hardware.isBrightnessOnlyUpdate
import io.github.zhucebuliaomax.retrocontrol.hardware.restoreNativeFanZones
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundAppResolver
import io.github.zhucebuliaomax.retrocontrol.service.TileSyncEchoTracker
import io.github.zhucebuliaomax.retrocontrol.service.shouldResumeRuntimeForScreenAction
import io.github.zhucebuliaomax.retrocontrol.ui.NotificationPermissionAction
import io.github.zhucebuliaomax.retrocontrol.ui.resolveNotificationSettingsAction
import io.github.zhucebuliaomax.retrocontrol.ui.resolveNotificationTapAction
import io.github.zhucebuliaomax.retrocontrol.ui.retainedPreferencesOnReset
import io.github.zhucebuliaomax.retrocontrol.ui.uniqueImportedName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Deterministic randomized property tests converted from historical logic, state-machine,
 * parser, and hardware-control fixes across the RetroControl git history.
 */
class HistoricalFixPropertyTests {

    /**
     * Lightweight deterministic 64-bit SplitMix64 PRNG so every property test reproduces
     * identical randomized sequences across JVM runs.
     */
    private class SeededRandom(seed: Long) {
        private var state: Long = seed

        fun nextLong(): Long {
            state += -0x61c8864680b583ebL // 0x9e3779b97f4a7c15
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xbf58476d1ce4e5b9
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94d049bb133111eb
            return z xor (z ushr 31)
        }

        fun nextInt(bound: Int): Int {
            require(bound > 0) { "bound must be positive: $bound" }
            return ((nextLong() ushr 1) % bound.toLong()).toInt()
        }

        fun nextInt(minInclusive: Int, maxInclusive: Int): Int {
            require(minInclusive <= maxInclusive) { "Invalid range: $minInclusive..$maxInclusive" }
            val span = maxInclusive.toLong() - minInclusive.toLong() + 1L
            return (minInclusive.toLong() + ((nextLong() ushr 1) % span)).toInt()
        }

        fun nextDouble(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53).toDouble())

        fun nextDouble(min: Double, max: Double): Double = min + nextDouble() * (max - min)

        fun nextBoolean(): Boolean = (nextLong() and 1L) != 0L

        fun <T> choose(items: List<T>): T = items[nextInt(items.size)]

        fun <T> shuffle(items: List<T>): List<T> {
            val copy = items.toMutableList()
            for (i in copy.lastIndex downTo 1) {
                val j = nextInt(i + 1)
                val tmp = copy[i]
                copy[i] = copy[j]
                copy[j] = tmp
            }
            return copy
        }
    }

    private fun failCtx(seed: Long, caseIndex: Int, input: String): String =
        "[seed=0x${seed.toULong().toString(16)} case=$caseIndex input=$input]"

    /**
     * Guards historical fixes:
     * - `2cefd1c` (fan curve temperature response & interpolation bounds)
     * - `807902f` (start/stop curve hysteresis & minimum reliable non-zero PWM protection)
     * - `abbfc54` (USB fan curve calibration & serialization)
     * - `f884387` (fan curve hysteresis consistency with softened response policy)
     *
     * Original bug classes:
     * - Duplicate or unsorted temperatures corrupting linear interpolation segments.
     * - Rapid fan start/stop chatter right at the curve start temperature without hysteresis.
     * - Non-zero low fan percentages stalling hardware below `MIN_RELIABLE_PWM` (38/255).
     */
    @Test
    fun fanCurveSerializer_roundTripInterpolationHysteresisAndPwmFloorProperties() {
        val seed = 0xF41C001L
        val rng = SeededRandom(seed)

        repeat(200) { caseIndex ->
            val pointCount = rng.nextInt(2, 8)
            val temps = (20..100).toList().let { rng.shuffle(it) }.take(pointCount).sorted()
            var runningSpeed = rng.nextInt(1, 35)
            val monotonicPoints = temps.mapIndexed { idx, temp ->
                if (idx > 0) {
                    runningSpeed = (runningSpeed + rng.nextInt(0, 20)).coerceAtMost(100)
                }
                FanCurvePoint(tempC = temp, speedPercent = runningSpeed)
            }
            // Inject unsorted order and duplicate temperatures to verify sanitize/parse robustness.
            val duplicated = rng.shuffle(
                monotonicPoints + monotonicPoints.first().copy(speedPercent = rng.nextInt(1, 100))
            )
            val sanitized = FanCurveSerializer.sanitize(duplicated)
            val serialized = FanCurveSerializer.serialize(duplicated)
            val reparsed = FanCurveSerializer.parse(serialized)
            val ctx = failCtx(seed, caseIndex, "points=$monotonicPoints serialized=$serialized")

            assertEquals("$ctx round-trip parse must equal sanitize", sanitized, reparsed)
            assertTrue(
                "$ctx sanitized temperatures must be strictly ascending",
                sanitized.zipWithNext().all { (a, b) -> a.tempC < b.tempC },
            )

            // Legacy 0..8 step string parsing must deduplicate, sort, and clamp to 0..100%.
            val legacyString = monotonicPoints.joinToString(",") { pt ->
                "${pt.tempC}:${rng.nextInt(-2, 12)}"
            }
            val parsedLegacy = FanCurveSerializer.parse(legacyString)
            assertEquals("$ctx legacy point count", monotonicPoints.size, parsedLegacy.size)
            assertTrue(
                "$ctx legacy speeds bounded in 0..100",
                parsedLegacy.all { it.speedPercent in 0..100 },
            )

            // Interpolation invariants over monotonic points.
            val startTemp = monotonicPoints.first().tempC.toDouble()
            val endTemp = monotonicPoints.last().tempC.toDouble()
            val probeTemps = buildList {
                add(startTemp - rng.nextDouble(0.1, 25.0))
                add(startTemp)
                monotonicPoints.forEach { add(it.tempC.toDouble()) }
                monotonicPoints.zipWithNext().forEach { (a, b) ->
                    add(a.tempC + (b.tempC - a.tempC) * rng.nextDouble(0.05, 0.95))
                }
                add(endTemp)
                add(endTemp + rng.nextDouble(0.1, 30.0))
            }.sorted()

            var prevOut = -1.0
            for (temp in probeTemps) {
                val out = FanCurveSerializer.interpolate(temp, monotonicPoints)
                val tCtx = failCtx(seed, caseIndex, "temp=$temp points=$monotonicPoints")
                assertTrue("$tCtx output finite and in 0..100: $out", out.isFinite() && out in 0.0..100.0)
                if (temp < startTemp) {
                    assertEquals("$tCtx below start must be 0", 0.0, out, 1e-6)
                }
                if (temp >= endTemp) {
                    assertEquals(
                        "$tCtx at/above end must clamp to last speed",
                        monotonicPoints.last().speedPercent.toDouble(),
                        out,
                        1e-6,
                    )
                }
                assertTrue("$tCtx monotonic non-decreasing ($prevOut <= $out)", out + 1e-9 >= prevOut)
                prevOut = out
            }

            // Hysteresis invariants for non-zero start speed curves.
            val hysteresis = rng.nextDouble(-3.0, 12.0)
            val effectiveHyst = hysteresis.coerceAtLeast(0.0)
            val stopTemp = startTemp - effectiveHyst
            val hystProbes = listOf(
                stopTemp - 2.0,
                stopTemp,
                if (effectiveHyst > 0.2) stopTemp + effectiveHyst * 0.5 else startTemp - 0.5,
                startTemp,
                startTemp + 5.0,
            )
            for (temp in hystProbes) {
                val inactive = FanCurveSerializer.interpolateWithHysteresis(
                    tempC = temp,
                    points = monotonicPoints,
                    currentlyActive = false,
                    hysteresisC = hysteresis,
                )
                val active = FanCurveSerializer.interpolateWithHysteresis(
                    tempC = temp,
                    points = monotonicPoints,
                    currentlyActive = true,
                    hysteresisC = hysteresis,
                )
                val hCtx = failCtx(
                    seed,
                    caseIndex,
                    "temp=$temp hyst=$hysteresis start=$startTemp stop=$stopTemp points=$monotonicPoints",
                )
                assertEquals(
                    "$hCtx inactive hysteresis must match plain interpolate",
                    FanCurveSerializer.interpolate(temp, monotonicPoints),
                    inactive,
                    1e-6,
                )
                assertTrue("$hCtx active >= inactive ($active >= $inactive)", active + 1e-9 >= inactive)
                when {
                    temp >= startTemp -> assertEquals("$hCtx active at/above start", inactive, active, 1e-6)
                    temp <= stopTemp -> assertEquals("$hCtx active at/below stop must be 0", 0.0, active, 1e-6)
                    else -> assertEquals(
                        "$hCtx active inside hysteresis band holds start speed",
                        monotonicPoints.first().speedPercent.toDouble(),
                        active,
                        1e-6,
                    )
                }
            }

            // Minimum reliable PWM floor and monotonicity across out-of-range percentages.
            val p1 = rng.nextInt(-50, 150)
            val p2 = rng.nextInt(p1, 150)
            val pwm1 = FanController.percentToPwm(p1)
            val pwm2 = FanController.percentToPwm(p2)
            val pCtx = failCtx(seed, caseIndex, "p1=$p1 p2=$p2 pwm1=$pwm1 pwm2=$pwm2")
            assertTrue("$pCtx percentToPwm must be monotonic", pwm1 <= pwm2)
            if (p1 <= 0) assertEquals("$pCtx non-positive percent -> 0 PWM", 0, pwm1)
            if (p1 in 1..100) {
                assertTrue(
                    "$pCtx non-zero percent must be >= MIN_RELIABLE_PWM",
                    pwm1 in FanController.MIN_RELIABLE_PWM..255,
                )
            }
            if (p2 >= 100) assertEquals("$pCtx >=100% -> 255 PWM", 255, pwm2)
        }
    }

    /**
     * Guards historical fixes:
     * - `2cefd1c` (output-based deadband replacing temperature deadband)
     * - `750f62f` (jittered sampling window evaluation without prematurely dropping samples)
     * - `1e0c5e7` (`isRamping` tracking for adaptive response loop cadence)
     * - `807902f` (sliding window median, minimum sample floor, asymmetric ramp, zero-boundary deadband bypass)
     * - `f884387` (8s median / 4% deadband / 2%/s rate-limited ramp and 5s / 4%-up / 2%-down USB preset)
     *
     * Original bug classes:
     * - Transient 1-2s thermal spikes triggering audible fan surges (including under 3s slow polling).
     * - Jittered sample timestamps failing to satisfy exact window boundaries.
     * - Small non-zero deadband blocking genuine 0% <-> low-% start/stop transitions.
     * - Sudden output jumps or rate-limit violations on mid-ramp target reversals.
     */
    @Test
    fun fanResponseController_warmupSpikeImmunityDeadbandAndRateLimitProperties() {
        val seed = 0xF42E002L
        val rng = SeededRandom(seed)

        repeat(150) { caseIndex ->
            val windowMs = rng.nextInt(3, 10) * 1_000L
            val deadband = rng.nextDouble(2.0, 6.0)
            val rampUpRate = rng.nextDouble(1.0, 6.0)
            val rampDownRate = rng.nextDouble(1.0, 6.0)
            val minSamples = rng.nextInt(3, 5)
            val cfgDesc =
                "win=${windowMs}ms db=$deadband up=$rampUpRate down=$rampDownRate minSamples=$minSamples"

            // 1. Warm-up guard: no ramp starts before BOTH filterWindowMs and minSamples are reached.
            run {
                val controller = FanResponseController(
                    filterWindowMs = windowMs,
                    outputDeadbandPercent = deadband,
                    rampUpRatePercentPerSec = rampUpRate,
                    rampDownRatePercentPerSec = rampDownRate,
                    minWindowSamples = minSamples,
                )
                val initialLevel = rng.nextDouble(0.0, 40.0)
                val targetLevel = (initialLevel + deadband + rng.nextDouble(10.0, 40.0)).coerceAtMost(100.0)
                controller.resetImmediate(tempC = 45.0, percent = initialLevel, nowMs = 0L)

                // Feed multiple high samples strictly before windowMs expires.
                var nowMs = 0L
                val stepMs = (windowMs / (minSamples + 2)).coerceAtLeast(250L)
                while (nowMs + stepMs < windowMs) {
                    nowMs += stepMs
                    val level = controller.update(85.0, nowMs) { targetLevel }
                    val ctx = failCtx(seed, caseIndex, "$cfgDesc warmup nowMs=$nowMs")
                    assertEquals("$ctx must not move during warm-up", initialLevel, level, 1e-6)
                    assertFalse("$ctx must not ramp during warm-up", controller.isRamping(nowMs))
                }
                // Cross warm-up with jittered timestamp -> target must now be accepted and ramp.
                nowMs = windowMs + rng.nextInt(1, 900)
                controller.update(85.0, nowMs) { targetLevel }
                val afterCtx = failCtx(seed, caseIndex, "$cfgDesc postWarmup nowMs=$nowMs target=$targetLevel")
                assertTrue("$afterCtx must begin ramping after warm-up", controller.isRamping(nowMs))
                val finishDelayMs = ceil((targetLevel - initialLevel) / rampUpRate * 1_000.0).toLong() + 10L
                assertEquals(
                    "$afterCtx must converge to target",
                    targetLevel,
                    controller.currentLevel(nowMs + finishDelayMs),
                    1e-6,
                )
                assertFalse(
                    "$afterCtx must stop ramping after completion",
                    controller.isRamping(nowMs + finishDelayMs),
                )
            }

            // 2. Single-spike immunity even under slow polling (minWindowSamples floor).
            run {
                val controller = FanResponseController(
                    filterWindowMs = windowMs,
                    outputDeadbandPercent = deadband,
                    rampUpRatePercentPerSec = rampUpRate,
                    rampDownRatePercentPerSec = rampDownRate,
                    minWindowSamples = minSamples,
                )
                val basePct = rng.nextDouble(15.0, 40.0)
                val spikePct = 95.0
                val slowPollMs = rng.nextInt(1_000, 4_000).toLong()
                controller.resetImmediate(tempC = 48.0, percent = basePct, nowMs = 0L)
                var t = 0L
                val curve: (Double) -> Double = { temp -> if (temp >= 70.0) spikePct else basePct }
                // Establish baseline covering >= windowMs and >= minSamples.
                repeat(minSamples + 2) {
                    t += slowPollMs
                    controller.update(48.0, t, curve)
                }
                // Inject one isolated 95°C spike followed by baseline recovery.
                t += slowPollMs
                val atSpike = controller.update(95.0, t, curve)
                val spikeCtx = failCtx(seed, caseIndex, "$cfgDesc slowPoll=${slowPollMs}ms t=$t")
                assertEquals("$spikeCtx isolated spike must not penetrate median", basePct, atSpike, 1e-6)
                assertFalse("$spikeCtx isolated spike must not trigger ramp", controller.isRamping(t))
                t += slowPollMs
                assertEquals(
                    "$spikeCtx recovery after single spike must stay at baseline",
                    basePct,
                    controller.update(48.0, t, curve),
                    1e-6,
                )
            }

            // 3. Deadband ignores small non-zero deltas, but NEVER blocks zero-boundary crossings.
            run {
                val basePct = rng.nextDouble(20.0, 70.0)
                val smallDelta = rng.nextDouble(0.2, deadband - 0.1) * if (rng.nextBoolean()) 1.0 else -1.0
                val ignoredTarget = basePct + smallDelta
                val ignoredCtrl = FanResponseController(
                    filterWindowMs = windowMs,
                    outputDeadbandPercent = deadband,
                    rampUpRatePercentPerSec = rampUpRate,
                    rampDownRatePercentPerSec = rampDownRate,
                    minWindowSamples = minSamples,
                )
                ignoredCtrl.resetImmediate(55.0, basePct, 0L)
                var t = 0L
                repeat(minSamples + 4) {
                    t += (windowMs / minSamples).coerceAtLeast(1_000L)
                    ignoredCtrl.update(56.0, t) { ignoredTarget }
                }
                val dbCtx = failCtx(seed, caseIndex, "$cfgDesc base=$basePct ignoredTarget=$ignoredTarget")
                assertEquals("$dbCtx small non-zero delta must be suppressed", basePct, ignoredCtrl.currentLevel(t + 20_000L), 1e-6)

                // Crossing 0 -> tiny (< deadband) MUST still trigger.
                val tinyNonZero = rng.nextDouble(0.5, deadband - 0.1)
                val startCtrl = FanResponseController(
                    filterWindowMs = windowMs,
                    outputDeadbandPercent = deadband,
                    rampUpRatePercentPerSec = rampUpRate,
                    rampDownRatePercentPerSec = rampDownRate,
                    minWindowSamples = minSamples,
                )
                startCtrl.resetImmediate(40.0, 0.0, 0L)
                t = 0L
                repeat(minSamples + 4) {
                    t += (windowMs / minSamples).coerceAtLeast(1_000L)
                    startCtrl.update(55.0, t) { tinyNonZero }
                }
                val startFinishMs = ceil(tinyNonZero / rampUpRate * 1_000.0).toLong() + 50L
                assertEquals(
                    "$dbCtx zero->tiny crossing must bypass deadband",
                    tinyNonZero,
                    startCtrl.currentLevel(t + startFinishMs),
                    1e-6,
                )

                // Crossing tiny (< deadband) -> 0 MUST still trigger.
                val stopCtrl = FanResponseController(
                    filterWindowMs = windowMs,
                    outputDeadbandPercent = deadband,
                    rampUpRatePercentPerSec = rampUpRate,
                    rampDownRatePercentPerSec = rampDownRate,
                    minWindowSamples = minSamples,
                )
                stopCtrl.resetImmediate(55.0, tinyNonZero, 0L)
                t = 0L
                repeat(minSamples + 4) {
                    t += (windowMs / minSamples).coerceAtLeast(1_000L)
                    stopCtrl.update(40.0, t) { 0.0 }
                }
                val stopFinishMs = ceil(tinyNonZero / rampDownRate * 1_000.0).toLong() + 50L
                assertEquals(
                    "$dbCtx tiny->zero crossing must bypass deadband",
                    0.0,
                    stopCtrl.currentLevel(t + stopFinishMs),
                    1e-6,
                )
            }

            // 4. Multi-step trajectory: rate limits, continuity on reversal, and [0, 100] bounds.
            run {
                val controller = if (caseIndex % 3 == 0) {
                    FanResponseController.forUsbThermal()
                } else {
                    FanResponseController(
                        filterWindowMs = windowMs,
                        outputDeadbandPercent = deadband,
                        rampUpRatePercentPerSec = rampUpRate,
                        rampDownRatePercentPerSec = rampDownRate,
                        minWindowSamples = minSamples,
                    )
                }
                val maxUp = if (caseIndex % 3 == 0) FanResponseController.USB_RAMP_UP_RATE_PERCENT_PER_SEC else rampUpRate
                val maxDown = if (caseIndex % 3 == 0) FanResponseController.USB_RAMP_DOWN_RATE_PERCENT_PER_SEC else rampDownRate
                val points = listOf(
                    FanCurvePoint(45, 20),
                    FanCurvePoint(65, 55),
                    FanCurvePoint(85, 100),
                )
                var nowMs = 1_000L
                var prevLevel = controller.update(rng.nextDouble(30.0, 95.0), nowMs, points)
                repeat(25) { step ->
                    val dtMs = rng.nextInt(300, 2_500).toLong()
                    nowMs += dtMs
                    val temp = rng.nextDouble(25.0, 100.0)
                    val levelBeforeUpdate = controller.currentLevel(nowMs)
                    val levelAfterUpdate = controller.update(temp, nowMs, points)
                    val sCtx = failCtx(seed, caseIndex, "$cfgDesc step=$step dt=${dtMs}ms temp=$temp")

                    assertTrue(
                        "$sCtx level bounded in 0..100: $levelAfterUpdate",
                        levelAfterUpdate.isFinite() && levelAfterUpdate in 0.0..100.0,
                    )
                    assertEquals(
                        "$sCtx update must be continuous with currentLevel(nowMs)",
                        levelBeforeUpdate,
                        levelAfterUpdate,
                        1e-6,
                    )
                    val dtSec = dtMs / 1_000.0
                    val diff = levelAfterUpdate - prevLevel
                    if (diff > 0.0) {
                        assertTrue(
                            "$sCtx ramp-up rate exceeded: diff=$diff max=${maxUp * dtSec}",
                            diff <= maxUp * dtSec + 1e-5,
                        )
                    } else if (diff < 0.0) {
                        assertTrue(
                            "$sCtx ramp-down rate exceeded: diff=$diff max=${maxDown * dtSec}",
                            -diff <= maxDown * dtSec + 1e-5,
                        )
                    }
                    prevLevel = levelAfterUpdate
                }
                val settleMs = ceil(100.0 / minOf(maxUp, maxDown) * 1_000.0).toLong() + 100L
                assertFalse(
                    "${failCtx(seed, caseIndex, cfgDesc)} must finish ramping after settle time",
                    controller.isRamping(nowMs + settleMs),
                )
            }
        }
    }

    /**
     * Guards historical fixes:
     * - `34f7532`, `750f62f` (semantic thermal classification ignoring unknown PMIC/charger zones)
     * - `7b5cd13`, `5d13df6` (unified USB sensor priority `usb-therm > usb-* > arbitrary` and hotspot summary)
     * - `f884387` (default SoC `controlTempC` using `SocThermalMode.AVERAGE` while preserving `HOTSPOT` mode)
     *
     * Original bug classes:
     * - Unknown PMIC/charger/skin sensors or hot USB sensors polluting SoC fan control temperature.
     * - Plain `"usb"` zone listed before `"usb-therm"` hijacking USB fan control telemetry.
     * - Mismatched USB sensor selection between `ThermalSnapshot` and `ThermalSensorReader`.
     */
    @Test
    fun thermalClassifierAndTelemetry_classificationAggregationAndUsbSelectionProperties() {
        val seed = 0x7E2A003L
        val rng = SeededRandom(seed)

        val unknownPrefixes = listOf("pm8550_tz", "vbat", "skin-therm", "quiet-therm", "soc-therm", "xo-therm", "chg-therm")
        val usbVariants = listOf("usb-therm", "USB-Therm", " usb-conn ", "usb-port", "usb", "USB", "typec_usb", "usb_ic")

        repeat(200) { caseIndex ->
            // 1. ThermalClassifier precedence & case/trim invariance.
            val unknownName = rng.choose(unknownPrefixes) + "-${rng.nextInt(0, 9)}"
            val uCtx = failCtx(seed, caseIndex, "unknown=$unknownName")
            assertNull("$uCtx unknown zone must classify as null", ThermalClassifier.classify(unknownName))
            assertNull("$uCtx reader classify must match classifier", ThermalSensorReader.classify(unknownName))

            val pad = if (rng.nextBoolean()) "  " else ""
            val mixedCpu = "${pad}CpU-${rng.nextInt(0, 9)}$pad"
            val mixedGpu = "${pad}gPuSs-${rng.nextInt(0, 7)}$pad"
            val mixedDdr = "${pad}${if (rng.nextBoolean()) "DdR" else "dRaM"}-0$pad"
            val mixedBatt = "${pad}BaTtErY-cpu-gpu$pad" // battery takes top precedence
            val mixedUsb = "${pad}uSb-ThErM$pad"
            assertEquals("$uCtx cpu", ThermalKind.CPU, ThermalClassifier.classify(mixedCpu))
            assertEquals("$uCtx gpu", ThermalKind.GPU, ThermalClassifier.classify(mixedGpu))
            assertEquals("$uCtx ddr", ThermalKind.DDR, ThermalClassifier.classify(mixedDdr))
            assertEquals("$uCtx battery precedence", ThermalKind.BATTERY, ThermalClassifier.classify(mixedBatt))
            assertEquals("$uCtx usb", ThermalKind.USB, ThermalClassifier.classify(mixedUsb))

            // 2. Normalization milli-Celsius vs Celsius preserves sign.
            val rawC = rng.nextDouble(-60.0, 125.0)
            val milli = rawC * 1_000.0
            if (abs(rawC) < 1_000.0) {
                assertEquals("$uCtx celsius stays unchanged", rawC, ThermalSensorReader.normalize(rawC), 1e-6)
            }
            if (abs(milli) >= 1_000.0) {
                assertEquals("$uCtx milli-celsius divides by 1000", rawC, ThermalSensorReader.normalize(milli), 1e-6)
            }

            // 3. ThermalSnapshot SoC aggregation & non-SoC isolation.
            val cpuCount = rng.nextInt(0, 9)
            val gpuCount = rng.nextInt(0, 5)
            val usbCount = rng.nextInt(0, 5)
            var zoneIdx = 0
            val cpuReadings = List(cpuCount) {
                ThermalReading("thermal_zone${zoneIdx++}", "cpu-$it", ThermalKind.CPU, rng.nextDouble(25.0, 98.0))
            }
            val gpuReadings = List(gpuCount) {
                ThermalReading("thermal_zone${zoneIdx++}", "gpuss-$it", ThermalKind.GPU, rng.nextDouble(25.0, 98.0))
            }
            val nonSocReadings = buildList {
                if (rng.nextBoolean()) {
                    add(ThermalReading("thermal_zone${zoneIdx++}", "ddr", ThermalKind.DDR, rng.nextDouble(70.0, 120.0)))
                }
                if (rng.nextBoolean()) {
                    add(ThermalReading("thermal_zone${zoneIdx++}", "battery", ThermalKind.BATTERY, rng.nextDouble(70.0, 120.0)))
                }
                repeat(usbCount) {
                    val name = rng.choose(usbVariants)
                    add(ThermalReading("thermal_zone${zoneIdx++}", name, ThermalKind.USB, rng.nextDouble(30.0, 120.0)))
                }
            }
            val allReadings = rng.shuffle(cpuReadings + gpuReadings + nonSocReadings)
            val socOnly = ThermalSnapshot(cpuReadings + gpuReadings)
            val full = ThermalSnapshot(allReadings)
            val sCtx = failCtx(seed, caseIndex, "cpu=$cpuCount gpu=$gpuCount usb=$usbCount")

            // Non-SoC sensors must NEVER influence controlTempC in either mode.
            assertEquals("$sCtx default controlTempC == AVERAGE", full.controlTempC(SocThermalMode.AVERAGE), full.controlTempC, 1e-9)
            assertEquals("$sCtx non-SoC must not affect AVERAGE", socOnly.controlTempC(SocThermalMode.AVERAGE), full.controlTempC(SocThermalMode.AVERAGE), 1e-9)
            assertEquals("$sCtx non-SoC must not affect HOTSPOT", socOnly.controlTempC(SocThermalMode.HOTSPOT), full.controlTempC(SocThermalMode.HOTSPOT), 1e-9)
            assertTrue(
                "$sCtx AVERAGE <= HOTSPOT",
                full.controlTempC(SocThermalMode.AVERAGE) <= full.controlTempC(SocThermalMode.HOTSPOT) + 1e-9,
            )

            // Summary mathematical invariants for CPU and GPU.
            listOf("cpu" to full.cpuSummary, "gpu" to full.gpuSummary).forEach { (label, summary) ->
                if (summary.count == 0) {
                    assertEquals("$sCtx empty $label avg", 0.0, summary.averageC, 1e-9)
                    assertEquals("$sCtx empty $label hotspot", 0.0, summary.hotspotAverageC, 1e-9)
                    assertNull("$sCtx empty $label hottest", summary.hottest)
                } else {
                    assertTrue(
                        "$sCtx $label avg <= hotspot <= max",
                        summary.averageC <= summary.hotspotAverageC + 1e-9 &&
                            summary.hotspotAverageC <= summary.maxC + 1e-9,
                    )
                    if (summary.count <= ThermalSnapshot.HOTSPOT_SENSOR_COUNT) {
                        assertEquals("$sCtx $label <=2 sensors avg==hotspot", summary.averageC, summary.hotspotAverageC, 1e-9)
                    }
                    assertEquals("$sCtx $label hottest temp == maxC", summary.maxC, summary.hottest!!.tempC, 1e-9)
                }
            }

            // 4. Unified USB sensor selection priority and hotspot exclusion.
            val usbList = full.usbReadings
            val expectedUsb = usbList.firstOrNull { it.name.trim().lowercase() == "usb-therm" }
                ?: usbList.firstOrNull { it.name.trim().lowercase().startsWith("usb-") }
                ?: usbList.firstOrNull()
            assertEquals("$sCtx snapshot.usb priority", expectedUsb, full.usb)
            assertEquals(
                "$sCtx selectUsbType matches snapshot.usb",
                expectedUsb?.name?.trim()?.lowercase(),
                ThermalSensorReader.selectUsbType(usbList.map { it.name }),
            )
            if (usbList.size <= 1) {
                assertNull("$sCtx <=1 USB sensor has null hotspot", full.usbHotspot)
            } else {
                assertNotNull("$sCtx >=2 USB sensors must select hotspot", full.usbHotspot)
                assertNotEquals("$sCtx usbHotspot must differ from primary usb", full.usb, full.usbHotspot)
                val hasPlainOther = usbList.any { it.name.trim().lowercase() == "usb" && it != full.usb }
                if (hasPlainOther) {
                    assertEquals("$sCtx hotspot prefers plain 'usb'", "usb", full.usbHotspot!!.name.trim().lowercase())
                }
            }
        }
    }

    /**
     * Guards historical fixes:
     * - `3f683fa`, `cc7ffa5` (USB thermal zone disabled mode & fan-control write verification)
     * - `4a77113`, `86d0fee` (native fan handback best-effort retry across partial write faults)
     * - `6594ed7` (flushing disabled thermal-zone cooling targets like `usb-therm` in `releaseFanCoolingDemand`)
     * - `d0b66b1` (generalized kernel fan trip discovery without name whitelist & ownership verification)
     *
     * Original bug classes:
     * - Name-whitelisted discovery missing `skin-therm`/`soc-therm` pwm-fan trips that later overrode user PWM.
     * - `step_wise` retaining stale cooling demand inside already-disabled thermal zones (`usb-therm`).
     * - Partial write failure during native handback aborting restoration of remaining healthy zones.
     */
    @Test
    fun kernelFanThermal_tripParsingOwnershipVerificationAndHandbackProperties() {
        val seed = 0x6E24004L
        val rng = SeededRandom(seed)

        val zoneTypes = listOf("cpu-1-0", "gpuss-0", "usb-therm", "skin-therm", "soc-therm", "quiet-therm", "ddr", "battery")
        val malformedLines = listOf(
            "",
            "   ",
            "/sys/class/thermal/thermal_zone14|cpu-1-0|0",
            "/sys/class/thermal/thermal_zone14|cpu-1-0|0|55000|extra",
            "/sys/class/thermal/thermal_zone14||0|55000",
            "/sys/class/thermal/thermal_zone14|cpu-1-0|-1|55000",
            "/sys/class/thermal/thermal_zone14|cpu-1-0|nan|55000",
            "/tmp/thermal_zone14|cpu-1-0|0|55000",
            "/sys/class/thermal/thermal_zone14/../thermal_zone1|cpu-1-0|0|55000",
            "/sys/class/thermal/cooling_device0|cpu-1-0|0|55000",
        )

        repeat(150) { caseIndex ->
            // 1. Generalized trip parsing & path-traversal rejection.
            val zoneCount = rng.nextInt(1, 7)
            val zoneIds = (1..99).toList().let { rng.shuffle(it) }.take(zoneCount)
            val disableProtection = rng.nextBoolean()
            val expectedModes = linkedMapOf<String, String>()
            val validLines = mutableListOf<String>()
            val expectedKeys = linkedSetOf<Triple<String, String, Int>>()

            for (zId in zoneIds) {
                val zPath = "/sys/class/thermal/thermal_zone$zId"
                val zType = rng.choose(zoneTypes)
                val kind = ThermalClassifier.classify(zType)
                expectedModes[zPath] = KernelFanThermalController.targetZoneMode(kind, disableProtection)
                val tripCount = rng.nextInt(1, 3)
                for (tripIdx in 0 until tripCount) {
                    val tempStr = if (rng.nextInt(5) == 0) "" else KernelFanThermalController.DISABLED_TRIP_TEMP_MILLIDEGREES.toString()
                    val line = "$zPath|$zType|$tripIdx|$tempStr"
                    validLines += line
                    expectedKeys += Triple(zPath, zType, tripIdx)
                    if (rng.nextBoolean()) validLines += line // duplicate entry
                }
            }
            val injectedMalformed = List(rng.nextInt(1, 5)) { rng.choose(malformedLines) }
            val parsedTrips = KernelFanThermalController.parseDiscoveredFanTrips(
                rng.shuffle(validLines + injectedMalformed),
            )
            val ctx = failCtx(seed, caseIndex, "zones=$zoneIds disableProt=$disableProtection")

            assertEquals("$ctx parsed unique trip count", expectedKeys.size, parsedTrips.size)
            assertEquals(
                "$ctx parsed unique trip keys",
                expectedKeys,
                parsedTrips.map { Triple(it.zonePath, it.zoneType, it.tripIndex) }.toSet(),
            )

            // 2. targetZoneMode & hasExpectedOwnership invariants.
            parsedTrips.forEach { trip ->
                val mode = KernelFanThermalController.targetZoneMode(trip.kind, disableProtection)
                when (trip.kind) {
                    ThermalKind.USB -> assertEquals("$ctx USB always disabled", "disabled", mode)
                    ThermalKind.CPU, ThermalKind.GPU -> assertEquals(
                        "$ctx CPU/GPU follows disableProtection",
                        if (disableProtection) "disabled" else "enabled",
                        mode,
                    )
                    else -> assertEquals("$ctx non-CPU/GPU/USB stays enabled", "enabled", mode)
                }
            }
            val ownedTrips = parsedTrips.map {
                it.copy(currentTemp = KernelFanThermalController.DISABLED_TRIP_TEMP_MILLIDEGREES)
            }
            assertTrue(
                "$ctx valid owned trips + modes must verify true",
                KernelFanThermalController.hasExpectedOwnership(ownedTrips, expectedModes, disableProtection),
            )
            // Drifting any single trip temp must fail ownership.
            val driftIdx = rng.nextInt(ownedTrips.size)
            val driftedTrips = ownedTrips.mapIndexed { idx, trip ->
                if (idx == driftIdx) trip.copy(currentTemp = rng.nextInt(35_000, 95_000)) else trip
            }
            assertFalse(
                "$ctx drifted trip temp must fail ownership",
                KernelFanThermalController.hasExpectedOwnership(driftedTrips, expectedModes, disableProtection),
            )
            // Flipping or omitting any single zone mode must fail ownership.
            val flipZone = rng.choose(expectedModes.keys.toList())
            val flippedModes = expectedModes.toMutableMap().apply {
                this[flipZone] = if (this[flipZone] == "enabled") "disabled" else "enabled"
            }
            assertFalse(
                "$ctx flipped zone mode must fail ownership",
                KernelFanThermalController.hasExpectedOwnership(ownedTrips, flippedModes, disableProtection),
            )
            assertFalse(
                "$ctx missing zone mode must fail ownership",
                KernelFanThermalController.hasExpectedOwnership(ownedTrips, expectedModes - flipZone, disableProtection),
            )

            // 3. releaseFanCoolingDemand script flushes ALL zones (including disabled ones) & installs EXIT trap.
            val fanPath = "/sys/class/thermal/cooling_device${rng.nextInt(0, 64)}"
            val zoneStates = zoneIds.map { zId ->
                FanZoneRuntimeState(
                    path = "/sys/class/thermal/thermal_zone$zId",
                    mode = if (rng.nextBoolean()) "enabled" else "disabled",
                    policy = if (rng.nextInt(4) == 0) "user_space" else "step_wise",
                )
            }
            val script = buildReleaseFanCoolingDemandScript(fanPath, zoneStates)
            val trapIdx = script.indexOf("trap restore_fan_zones EXIT;")
            val restoreCallIdx = script.indexOf("restore_fan_zones || exit 1; trap - EXIT;")
            val verifyIdx = script.indexOf("[ \"\$(cat $fanPath/cur_state 2>/dev/null)\" = 0 ]")
            assertTrue("$ctx script installs EXIT trap before restore", trapIdx in 0 until restoreCallIdx)
            assertTrue("$ctx script verifies cur_state=0 after restore", restoreCallIdx in 0 until verifyIdx)
            val bodySlice = script.substring(trapIdx, restoreCallIdx)
            for (z in zoneStates) {
                val flushSnippet = "echo 0 > $fanPath/cur_state 2>/dev/null || exit 1; " +
                    "echo enabled > ${z.path}/mode 2>/dev/null || exit 1; " +
                    "echo disabled > ${z.path}/mode 2>/dev/null || exit 1;"
                val flushIdx = script.indexOf(flushSnippet)
                assertTrue(
                    "$ctx zone ${z.path} (mode=${z.mode}) must be flushed between trap and restore",
                    flushIdx in (trapIdx + 1) until restoreCallIdx,
                )
                assertTrue("$ctx restore writes original policy", script.contains("echo ${z.policy} > ${z.path}/policy"))
                assertTrue("$ctx restore writes original mode", script.contains("echo ${z.mode} > ${z.path}/mode"))
                val hasRebind = bodySlice.contains("echo user_space > ${z.path}/policy")
                assertEquals("$ctx rebind iff policy != user_space", z.policy != "user_space", hasRebind)
            }

            // 4. restoreNativeFanZones attempts all zones despite faults and converges on retry.
            val nativeZones = zoneIds.map { zId ->
                val zPath = "/sys/class/thermal/thermal_zone$zId"
                NativeFanZone(
                    path = zPath,
                    mode = if (rng.nextBoolean()) "enabled" else "disabled",
                    governor = if (rng.nextBoolean()) "step_wise" else "power_allocator",
                    temperatures = (0 until rng.nextInt(1, 3)).associate { tIdx ->
                        "$zPath/trip_point_${tIdx}_temp" to rng.nextInt(40_000, 90_000)
                    },
                )
            }
            val sysfs = mutableMapOf<String, String>()
            nativeZones.forEach { z ->
                sysfs["${z.path}/mode"] = "disabled"
                sysfs["${z.path}/policy"] = if (rng.nextBoolean()) z.governor else "user_space"
                z.temperatures.keys.forEach { tripPath -> sysfs[tripPath] = "125000" }
            }
            val allTripPaths = nativeZones.flatMap { it.temperatures.keys }
            val failingTrip = rng.choose(allTripPaths)
            val failPwm = rng.nextBoolean()
            val attempted = mutableSetOf<String>()
            val firstPass = restoreNativeFanZones(
                zones = nativeZones,
                read = sysfs::get,
                write = { path, value ->
                    attempted += path
                    if (path == failingTrip) false else {
                        sysfs[path] = value
                        true
                    }
                },
                stopDirectPwm = { !failPwm },
            )
            assertFalse("$ctx injected trip fault must report failure", firstPass)
            // Every OTHER trip and every zone mode must STILL have been attempted and written!
            allTripPaths.filter { it != failingTrip }.forEach { healthyTrip ->
                assertTrue("$ctx healthy trip $healthyTrip must still be attempted", healthyTrip in attempted)
            }
            nativeZones.forEach { z ->
                assertEquals("$ctx mode restored even when sibling trip fails", z.mode, sysfs["${z.path}/mode"])
            }
            // Retry with faults cleared must succeed and restore every node completely.
            val secondPass = restoreNativeFanZones(
                zones = nativeZones,
                read = sysfs::get,
                write = { path, value ->
                    sysfs[path] = value
                    true
                },
                stopDirectPwm = { true },
            )
            assertTrue("$ctx retry after fault clears must succeed", secondPass)
            nativeZones.forEach { z ->
                z.temperatures.forEach { (tripPath, expectedTemp) ->
                    assertEquals("$ctx trip temp restored", expectedTemp.toString(), sysfs[tripPath])
                }
                assertEquals("$ctx governor restored", z.governor, sysfs["${z.path}/policy"])
                assertEquals("$ctx mode restored", z.mode, sysfs["${z.path}/mode"])
            }
        }
    }

    /**
     * Guards historical fixes:
     * - `1e0c5e7`, `4a77113` (adaptive sampling intervals, screen-off grace period, full suspension without power)
     * - `86d0fee` (`FanSensorHealth` 5s sensor-outage grace & recovery before kernel handback)
     * - `d0b66b1` (`BatteryConnectionReader.fromExtras` battery-full detection across plugged/status combos)
     * - `1b982a6` (dual App+USB max arbitration, `BOTH` polling cadence, USB overheat slow-charge hysteresis)
     *
     * Original bug classes:
     * - USB thermal curve suppressed whenever interactive app curve was active (`selectSource` exclusivity).
     * - Non-finite / NaN fan percentages propagating into combined output.
     * - USB overheat slow-charge oscillating near threshold or overriding user's manual slow-charging toggle.
     * - Transient 1-4s sensor read glitches immediately handing fan control back to the kernel.
     */
    @Test
    fun fanRuntimePolicy_dualSourceArbitrationSamplingSlowChargeHealthAndBatteryProperties() {
        val seed = 0xA2B1005L
        val rng = SeededRandom(seed)

        // 1. Exhaustive 16-state source arbitration & sampling interval invariants.
        var comboIdx = 0
        for (appEnabled in listOf(false, true)) {
            for (appSuspended in listOf(false, true)) {
                for (usbEnabled in listOf(false, true)) {
                    for (extPower in listOf(false, true)) {
                        val sources = FanRuntimePolicy.resolveActiveSources(
                            applicationCurveEnabled = appEnabled,
                            applicationSuspendedForScreenOff = appSuspended,
                            usbCurveEnabled = usbEnabled,
                            externalPowerConnected = extPower,
                        )
                        val source = FanRuntimePolicy.selectSource(appEnabled, appSuspended, usbEnabled, extPower)
                        val ctx = failCtx(seed, comboIdx++, "app=$appEnabled susp=$appSuspended usb=$usbEnabled pwr=$extPower")
                        assertEquals("$ctx applicationActive", appEnabled && !appSuspended, sources.applicationActive)
                        assertEquals("$ctx usbActive", usbEnabled && extPower, sources.usbActive)
                        assertEquals("$ctx toSource consistency", sources.toSource(), source)
                        assertEquals("$ctx anyActive consistency", source != ActiveFanSource.NONE, sources.anyActive)

                        val overlay = rng.nextBoolean()
                        val belowApp = rng.nextBoolean()
                        val settled = rng.nextBoolean()
                        val full = rng.nextBoolean()
                        val belowUsb = rng.nextBoolean()
                        val interval = FanRuntimePolicy.sampleIntervalMs(source, overlay, belowApp, settled, full, belowUsb)
                        when (source) {
                            ActiveFanSource.NONE -> assertEquals("$ctx NONE -> MAX_VALUE", Long.MAX_VALUE, interval)
                            ActiveFanSource.APPLICATION -> assertEquals(
                                "$ctx APPLICATION interval",
                                FanRuntimePolicy.applicationSampleIntervalMs(overlay, belowApp),
                                interval,
                            )
                            ActiveFanSource.USB -> assertEquals(
                                "$ctx USB interval",
                                FanRuntimePolicy.usbSampleIntervalMs(settled, full, belowUsb),
                                interval,
                            )
                            ActiveFanSource.BOTH -> assertEquals(
                                "$ctx BOTH uses faster of app and usb",
                                minOf(
                                    FanRuntimePolicy.applicationSampleIntervalMs(overlay, belowApp),
                                    FanRuntimePolicy.usbSampleIntervalMs(settled, full, belowUsb),
                                ),
                                interval,
                            )
                        }
                    }
                }
            }
        }

        val edgeDoubles = listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -15.0, 0.0, 125.0)

        repeat(200) { caseIndex ->
            // 2. combineOutputs: commutative, finite, bounded in [0, 100], dominates clamped finite inputs.
            val a = if (rng.nextInt(4) == 0) rng.choose(edgeDoubles) else rng.nextDouble(-20.0, 120.0)
            val b = if (rng.nextInt(4) == 0) rng.choose(edgeDoubles) else rng.nextDouble(-20.0, 120.0)
            val ab = FanRuntimePolicy.combineOutputs(a, b)
            val ba = FanRuntimePolicy.combineOutputs(b, a)
            val cCtx = failCtx(seed, caseIndex, "a=$a b=$b")
            assertTrue("$cCtx finite & bounded: $ab", ab.isFinite() && ab in 0.0..100.0)
            assertEquals("$cCtx commutative", ab, ba, 0.0)
            if (a != null && a.isFinite()) {
                assertTrue("$cCtx dominates clamped a", ab >= a.coerceIn(0.0, 100.0) - 1e-9)
            }
            if (b != null && b.isFinite()) {
                assertTrue("$cCtx dominates clamped b", ab >= b.coerceIn(0.0, 100.0) - 1e-9)
            }

            // 3. USB slow-charge override hysteresis & manual slow-charge preservation.
            val trigger = rng.nextDouble(50.0, 65.0)
            val release = trigger - rng.nextDouble(2.0, 12.0)
            var overridden = false
            repeat(15) { step ->
                val featureOn = rng.nextInt(6) != 0
                val plugged = rng.nextInt(6) != 0
                val temp = when (rng.nextInt(8)) {
                    0 -> null
                    1 -> Double.NaN
                    2 -> -5.0
                    else -> rng.nextDouble(35.0, 72.0)
                }
                val next = FanRuntimePolicy.resolveUsbSlowChargeOverride(
                    featureEnabled = featureOn,
                    externalPowerConnected = plugged,
                    usbTempC = temp,
                    currentlyOverridden = overridden,
                    triggerTempC = trigger,
                    releaseTempC = release,
                )
                val uCtx = failCtx(
                    seed,
                    caseIndex,
                    "step=$step feat=$featureOn pwr=$plugged temp=$temp prev=$overridden trig=$trigger rel=$release",
                )
                val expected = when {
                    !featureOn || !plugged -> false
                    temp == null || !temp.isFinite() || temp <= 0.0 -> overridden
                    temp >= trigger -> true
                    temp <= release -> false
                    else -> overridden
                }
                assertEquals("$uCtx slow-charge override transition", expected, next)
                val userManual = rng.nextBoolean()
                val effective = FanRuntimePolicy.effectiveSlowChargingEnabled(userManual, next)
                if (userManual) assertTrue("$uCtx must never disable manual slow charging", effective)
                if (next) assertTrue("$uCtx active override must enable slow charging", effective)
                overridden = next
            }

            // 4. FanSensorHealth 5-second outage grace window & recovery.
            val health = FanSensorHealth()
            var nowMs = rng.nextInt(1_000, 100_000).toLong()
            var firstMissingAt: Long? = null
            repeat(12) { step ->
                nowMs += rng.nextInt(100, 3_000).toLong()
                val valid = rng.nextInt(3) == 0
                val temp = if (valid) rng.nextDouble(1.0, 105.0) else rng.choose(listOf(0.0, -10.0, Double.NaN, Double.POSITIVE_INFINITY))
                val ok = health.observe(temp, nowMs)
                if (valid) {
                    firstMissingAt = null
                } else if (firstMissingAt == null) {
                    firstMissingAt = nowMs
                }
                val hCtx = failCtx(seed, caseIndex, "healthStep=$step now=$nowMs temp=$temp firstMissing=$firstMissingAt")
                assertEquals("$hCtx observe return", valid, ok)
                assertEquals("$hCtx missing flag", firstMissingAt != null, health.missing)
                val expectedHandback = firstMissingAt != null && (nowMs - firstMissingAt) >= 5_000L
                assertEquals("$hCtx shouldHandBack", expectedHandback, health.shouldHandBack(nowMs))
            }

            // 5. BatteryConnectionReader.fromExtras invariants.
            val plugged = rng.choose(
                listOf(
                    0,
                    BatteryManager.BATTERY_PLUGGED_AC,
                    BatteryManager.BATTERY_PLUGGED_USB,
                    BatteryManager.BATTERY_PLUGGED_WIRELESS,
                )
            )
            val status = rng.choose(
                listOf(
                    BatteryManager.BATTERY_STATUS_UNKNOWN,
                    BatteryManager.BATTERY_STATUS_CHARGING,
                    BatteryManager.BATTERY_STATUS_DISCHARGING,
                    BatteryManager.BATTERY_STATUS_NOT_CHARGING,
                    BatteryManager.BATTERY_STATUS_FULL,
                )
            )
            val level = rng.nextInt(-10, 120)
            val scale = rng.choose(listOf(-1, 0, 100, 200))
            val batt = BatteryConnectionReader.fromExtras(plugged, status, level, scale)
            val bCtx = failCtx(seed, caseIndex, "plugged=$plugged status=$status level=$level scale=$scale")
            assertEquals("$bCtx powerConnected", plugged != 0, batt.powerConnected)
            assertEquals("$bCtx charging", status == BatteryManager.BATTERY_STATUS_CHARGING, batt.charging)
            assertTrue("$bCtx level clamped 0..100", batt.level in 0..100)
            val rawPct = if (level >= 0 && scale > 0) level * 100 / scale else 0
            val expectedFull = status == BatteryManager.BATTERY_STATUS_FULL ||
                (plugged != 0 && rawPct >= 100 && status != BatteryManager.BATTERY_STATUS_CHARGING)
            assertEquals("$bCtx batteryFull", expectedFull, batt.batteryFull)
        }
    }

    /**
     * Guards historical fixes:
     * - `0d2f982` (separate game vs non-game default presets)
     * - `107fe9a` (foreground app sync remembering previous curve when switching to an Off app)
     * - `45f0560` (missing/deleted performance profiles defaulting to Stock)
     * - `d440f0e` (distinguishing app-mirrored OFF from manual tile OFF so returning to a game re-enables the fan)
     *
     * Original bug classes:
     * - Leaving a game for a non-game app with Fan=Off permanently locking the fan tile OFF when returning to a game.
     * - Visiting an Off app while manually disabled accidentally flipping `disabledByApp` to `true` and breaking manual OFF.
     * - Legacy or custom presets with deleted/null performance profiles falling back to null instead of Stock.
     */
    @Test
    fun appProfileSwitching_fanSelectionStateMachineAndPresetNormalizationProperties() {
        val seed = 0x57A7006L
        val rng = SeededRandom(seed)
        val fanCatalog = FanCurveCatalog()
        val validCurveIds = fanCatalog.profiles.map { it.id }
        val maybeCurveIds = validCurveIds + listOf(null, "deleted-curve")

        repeat(150) { caseIndex ->
            val gamePreset = ControlPreset(
                id = ControlPresetCatalog.DEFAULT_ID,
                name = "Game",
                isDefault = true,
                fanCurveId = rng.choose(validCurveIds + null),
            )
            val otherPreset = ControlPreset(
                id = ControlPresetCatalog.OTHER_APPS_ID,
                name = "Other apps",
                isDefault = true,
                fanCurveId = rng.choose(validCurveIds + null),
            )
            val customPreset = ControlPreset(
                id = "custom-preset",
                name = "Custom",
                fanCurveId = rng.choose(validCurveIds + null),
            )
            val presetConfig = ControlPresetConfig(
                catalog = ControlPresetCatalog(listOf(gamePreset, otherPreset, customPreset)),
                selectedPresetId = gamePreset.id,
                selectedNonGamePresetId = otherPreset.id,
            )

            var selection = FanSelectionConfig(
                source = if (rng.nextBoolean()) {
                    FanSelectionSource.DirectCurve(rng.choose(validCurveIds))
                } else {
                    FanSelectionSource.FollowPreset
                },
                enabled = rng.nextBoolean(),
            )
            var disabledByApp = if (selection.enabled) false else rng.nextBoolean()
            var activeProfileId: String? = if (selection.enabled) rng.choose(validCurveIds) else null
            var fallbackProfileId: String? = rng.choose(validCurveIds + null)

            repeat(12) { step ->
                val isManuallyOffBefore = !selection.enabled && !disabledByApp
                val appIsGame = rng.nextBoolean()
                val appProfile = if (rng.nextBoolean()) {
                    null
                } else {
                    AppControlProfile(
                        packageName = "com.example.app$step",
                        presetId = rng.choose(listOf(null, customPreset.id, "missing-preset")),
                        fanCurveId = rng.choose(maybeCurveIds),
                    )
                }

                val sync = FanSelectionPreferences.resolveForegroundSync(
                    currentActiveProfileId = activeProfileId,
                    fallbackProfileId = fallbackProfileId,
                    previousSelection = selection,
                    previouslyDisabledByApp = disabledByApp,
                    presetConfig = presetConfig,
                    fanCatalog = fanCatalog,
                    appProfile = appProfile,
                    appIsGame = appIsGame,
                )
                val effective = FanSelectionPreferences.resolveForegroundEffectiveProfileId(
                    selection = selection,
                    disabledByApp = disabledByApp,
                    presetConfig = presetConfig,
                    fanCatalog = fanCatalog,
                    appProfile = appProfile,
                    appIsGame = appIsGame,
                )
                val expectedAppTarget = FanSelectionPreferences.resolveAppTargetProfileId(
                    presetConfig = presetConfig,
                    fanCatalog = fanCatalog,
                    appProfile = appProfile,
                    appIsGame = appIsGame,
                )
                val ctx = failCtx(
                    seed,
                    caseIndex,
                    "step=$step manualOff=$isManuallyOffBefore prevSel=$selection prevAppOff=$disabledByApp " +
                        "appIsGame=$appIsGame app=$appProfile target=$expectedAppTarget",
                )

                assertEquals("$ctx effective must equal sync.activeProfileId", sync.activeProfileId, effective)

                if (isManuallyOffBefore) {
                    // Manual OFF is an absorbing state across all foreground app switches.
                    assertNull("$ctx manual OFF must keep activeProfileId null", sync.activeProfileId)
                    assertFalse("$ctx manual OFF must keep selection disabled", sync.selection.enabled)
                    assertFalse("$ctx manual OFF must never flip disabledByApp true", sync.disabledByApp)
                    assertFalse("$ctx manual OFF must not persist", sync.persisted)
                } else {
                    assertTrue("$ctx non-manual state must persist on sync", sync.persisted)
                    assertEquals("$ctx sync activeProfileId must match resolved app target", expectedAppTarget, sync.activeProfileId)
                    if (expectedAppTarget != null) {
                        assertTrue("$ctx non-null app target must re-enable selection", sync.selection.enabled)
                        assertFalse("$ctx non-null app target must clear disabledByApp", sync.disabledByApp)
                        assertEquals(
                            "$ctx non-null app target selects DirectCurve",
                            FanSelectionSource.DirectCurve(expectedAppTarget),
                            sync.selection.source,
                        )
                    } else {
                        assertFalse("$ctx null app target disables selection", sync.selection.enabled)
                        assertTrue("$ctx null app target marks disabledByApp=true", sync.disabledByApp)
                        val prevDirect = selection.source as? FanSelectionSource.DirectCurve
                        if (prevDirect != null && fanCatalog.profile(prevDirect.profileId) != null) {
                            assertEquals("$ctx app-OFF remembers prior DirectCurve", prevDirect, sync.selection.source)
                        }
                    }
                }

                // Advance state; occasionally simulate a user tile toggle.
                activeProfileId = sync.activeProfileId
                if (activeProfileId != null) fallbackProfileId = activeProfileId
                selection = sync.selection
                disabledByApp = sync.disabledByApp
                if (rng.nextInt(5) == 0) {
                    selection = selection.copy(enabled = !selection.enabled)
                    disabledByApp = false
                    activeProfileId = if (selection.enabled) {
                        (selection.source as? FanSelectionSource.DirectCurve)?.profileId ?: validCurveIds.first()
                    } else {
                        null
                    }
                }
            }

            // Preset reference normalization (`45f0560`): missing/deleted performance profile defaults to Stock.
            val hasStock = rng.nextBoolean()
            val perfSet: Set<String>? = when (rng.nextInt(3)) {
                0 -> null
                1 -> if (hasStock) setOf(BuiltInPerformanceProfile.STOCK.id, "perf-custom") else setOf("perf-custom")
                else -> emptySet()
            }
            val rawPreset = ControlPreset(
                id = "p-$caseIndex",
                name = "P$caseIndex",
                isDefault = rng.nextBoolean(),
                fanCurveId = rng.choose(listOf(null, "quiet", "deleted-fan")),
                joystickId = rng.choose(listOf(null, "joy-1", "deleted-joy")),
                buttonLayoutId = rng.choose(listOf(null, "btn-1", "deleted-btn")),
                performanceProfileId = rng.choose(listOf(null, BuiltInPerformanceProfile.STOCK.id, "perf-custom", "deleted-perf")),
            )
            val norm = PresetPreferences.normalizeControlReferences(
                preset = rawPreset,
                availableFanCurveIds = setOf("quiet"),
                availableJoystickProfileIds = setOf("joy-1"),
                availablePerformanceProfileIds = perfSet,
                availableButtonLayoutProfileIds = setOf("btn-1"),
            )
            val nCtx = failCtx(seed, caseIndex, "rawPreset=$rawPreset perfSet=$perfSet")
            assertEquals("$nCtx fan normalized", rawPreset.fanCurveId?.takeIf { it == "quiet" }, norm.fanCurveId)
            assertEquals("$nCtx joy normalized", rawPreset.joystickId?.takeIf { it == "joy-1" }, norm.joystickId)
            assertEquals("$nCtx btn normalized", rawPreset.buttonLayoutId?.takeIf { it == "btn-1" }, norm.buttonLayoutId)
            val expectedPerf = when {
                perfSet == null -> rawPreset.performanceProfileId
                rawPreset.performanceProfileId in perfSet -> rawPreset.performanceProfileId
                BuiltInPerformanceProfile.STOCK.id in perfSet -> BuiltInPerformanceProfile.STOCK.id
                else -> null
            }
            assertEquals("$nCtx perf normalized to Stock fallback", expectedPerf, norm.performanceProfileId)
        }
    }

    /**
     * Guards historical fix `d440f0e` (per-app profile switching runtime state machine & Android 17 detection):
     * - `TileSyncEchoTracker` self-echo suppression vs real user tile override.
     * - `shouldResumeRuntimeForScreenAction` screen-on unlocked vs keyguard-locked resume policy.
     * - `ForegroundAppResolver` Android 17 `dumpsys activity activities` / `window displays` / `window windows` parsing & priority.
     *
     * Original bug classes:
     * - Foreground mirror writes triggering the service's own SharedPreferences listener and bouncing tiles/state.
     * - Lock-screen = None failing to resume foreground polling because `ACTION_USER_PRESENT` never fired.
     * - Android 17 omitting legacy `mResumedActivity` or putting `NotificationShade` in `mCurrentFocus`.
     */
    @Test
    fun tileSyncEchoTracker_screenResumeAndForegroundAppResolverProperties() {
        val seed = 0xEC40007L
        val rng = SeededRandom(seed)

        // 1. Exhaustive screen resume policy truth table.
        val actions = listOf(
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_SCREEN_OFF,
            null,
            "com.example.OTHER_ACTION",
        )
        actions.forEachIndexed { idx, action ->
            for (locked in listOf(false, true)) {
                val actual = shouldResumeRuntimeForScreenAction(action, locked)
                val expected = when (action) {
                    Intent.ACTION_USER_PRESENT -> true
                    Intent.ACTION_SCREEN_ON -> !locked
                    else -> false
                }
                assertEquals(
                    "${failCtx(seed, idx, "action=$action locked=$locked")} screen resume decision",
                    expected,
                    actual,
                )
            }
        }

        val keys = listOf(
            Prefs.BUTTON_LAYOUT_TILE_PROFILE,
            Prefs.PERFORMANCE_TILE_PROFILE,
            Prefs.FAN_TILE_ENABLED,
        )
        val vals = listOf<Any?>(null, "a", "b", "c", true, false)

        repeat(200) { caseIndex ->
            // 2. TileSyncEchoTracker invariants across independent keys.
            val tracker = TileSyncEchoTracker()
            val primaryKey = rng.choose(keys)
            val otherKey = keys.first { it != primaryKey }

            // No-op mirror write records nothing.
            val sameVal = rng.choose(vals)
            val tCtx = failCtx(seed, caseIndex, "key=$primaryKey sameVal=$sameVal")
            assertFalse("$tCtx no-op mirror write must return false", tracker.recordMirrorWrite(primaryKey, sameVal, sameVal))
            assertFalse("$tCtx no-op must not suppress callback", tracker.consumeIfMirrored(primaryKey, sameVal))

            // Burst of k distinct writes ending at finalVal suppresses exactly k callbacks of finalVal.
            val burstLen = rng.nextInt(1, 6)
            var prev = rng.choose(vals)
            repeat(burstLen) {
                val next = vals.filter { it != prev }.let { rng.choose(it) }
                assertTrue("$tCtx distinct mirror write must record", tracker.recordMirrorWrite(primaryKey, prev, next))
                prev = next
            }
            val finalVal = prev
            // Record an independent key to ensure no cross-key interference.
            val otherNext = "other-$caseIndex"
            assertTrue("$tCtx other key record", tracker.recordMirrorWrite(otherKey, null, otherNext))

            if (rng.nextBoolean()) {
                // Normal Looper drain: exactly burstLen echoes suppressed, next real user click passes through.
                repeat(burstLen) { cb ->
                    assertTrue(
                        "$tCtx echo #$cb for $finalVal must be suppressed",
                        tracker.consumeIfMirrored(primaryKey, finalVal),
                    )
                }
                assertFalse(
                    "$tCtx callback after queue drained must not be suppressed",
                    tracker.consumeIfMirrored(primaryKey, finalVal),
                )
            } else {
                // Concurrent external override: mismatched value passes through immediately & clears stale queue.
                val externalVal = vals.filter { it != finalVal }.let { rng.choose(it) }
                assertFalse(
                    "$tCtx external value $externalVal != $finalVal must pass through",
                    tracker.consumeIfMirrored(primaryKey, externalVal),
                )
                assertFalse(
                    "$tCtx stale mirror state must be cleared after external override",
                    tracker.consumeIfMirrored(primaryKey, finalVal),
                )
            }
            // Independent key must remain intact.
            assertTrue("$tCtx independent key unaffected", tracker.consumeIfMirrored(otherKey, otherNext))
            assertFalse("$tCtx independent key drained", tracker.consumeIfMirrored(otherKey, otherNext))

            // 3. ForegroundAppResolver field priority & fallback short-circuiting.
            val pkgTop = "com.top.game$caseIndex"
            val pkgMResumed = "org.mresumed.app$caseIndex"
            val pkgResumed = "io.resumed.pkg$caseIndex"
            val userId = rng.nextInt(0, 15)
            val includeTop = rng.nextBoolean()
            val includeMResumed = rng.nextBoolean()
            val includeResumed = rng.nextBoolean()
            val activityLines = rng.shuffle(
                buildList {
                    add("  Display #0 (activities from top to bottom):")
                    add("    topResumedActivity=null")
                    if (includeTop) add("    topResumedActivity=ActivityRecord{abc u$userId $pkgTop/.MainActivity t1}")
                    if (includeMResumed) add("    mResumedActivity: ActivityRecord{def u$userId $pkgMResumed/com.foo.Bar t2}")
                    if (includeResumed) add("    ResumedActivity: ActivityRecord{ghi u$userId $pkgResumed/.Sub t3}")
                }
            )
            val expectedActivityPkg = when {
                includeTop -> pkgTop
                includeMResumed -> pkgMResumed
                includeResumed -> pkgResumed
                else -> null
            }
            val rCtx = failCtx(seed, caseIndex, "top=$includeTop mRes=$includeMResumed res=$includeResumed")
            assertEquals("$rCtx activity priority", expectedActivityPkg, ForegroundAppResolver.parseActivityPackage(activityLines))

            val pkgFocus = "com.focus.emu$caseIndex"
            val pkgFocusedApp = "com.focused.launcher$caseIndex"
            val hasComponentFocus = rng.nextBoolean()
            val hasFocusedApp = rng.nextBoolean()
            val windowLines = rng.shuffle(
                buildList {
                    add("    mCurrentFocus=Window{111 u$userId NotificationShade}")
                    if (hasComponentFocus) add("    mCurrentFocus=Window{222 u$userId $pkgFocus/.GameActivity}")
                    if (hasFocusedApp) add("    mFocusedApp=ActivityRecord{333 u$userId $pkgFocusedApp/.Home t5}")
                }
            )
            val expectedWindowPkg = when {
                hasComponentFocus -> pkgFocus
                hasFocusedApp -> pkgFocusedApp
                else -> null
            }
            assertEquals("$rCtx window priority", expectedWindowPkg, ForegroundAppResolver.parseWindowPackage(windowLines))

            // Short-circuit verification in resolvePackageName.
            var readDisplays = false
            var readWindows = false
            val legacyPkg = "com.legacy.win$caseIndex"
            val resolved = ForegroundAppResolver.resolvePackageName(
                readActivityLines = { activityLines },
                readWindowDisplayLines = {
                    readDisplays = true
                    windowLines
                },
                readWindowLines = {
                    readWindows = true
                    listOf("    mCurrentFocus=Window{999 u0 $legacyPkg/.Main}")
                },
            )
            when {
                expectedActivityPkg != null -> {
                    assertEquals("$rCtx resolved from activity", expectedActivityPkg, resolved)
                    assertFalse("$rCtx must short-circuit before displays", readDisplays)
                    assertFalse("$rCtx must short-circuit before legacy windows", readWindows)
                }
                expectedWindowPkg != null -> {
                    assertEquals("$rCtx resolved from window displays", expectedWindowPkg, resolved)
                    assertTrue("$rCtx must read displays", readDisplays)
                    assertFalse("$rCtx must short-circuit before legacy windows", readWindows)
                }
                else -> {
                    assertEquals("$rCtx fallback to legacy windows", legacyPkg, resolved)
                    assertTrue("$rCtx must read displays", readDisplays)
                    assertTrue("$rCtx must read legacy windows", readWindows)
                }
            }
        }
    }

    /**
     * Guards historical fixes:
     * - `01e97e8`, `567b304` (Moorechip gamepad sysfs write ordering & tile profile cycling)
     * - `10f2bc5` (LineageOS 24's 12 new AynParts mappings + tolerant pre-write sysfs reads for unknown values)
     *
     * Original bug classes:
     * - Unrecognized future/LineageOS sysfs values (like `c`/`z` before `10f2bc5`) throwing during pre-write read and blocking profile application.
     * - Writing `layout` or `triggers` before back buttons (`m0_function`/`m1_function`), causing hotplug races.
     */
    @Test
    fun gamepadController_lineage24ParsingTolerantReadsWriteOrderAndTileCycleProperties() {
        val seed = 0x6A3E008L
        val rng = SeededRandom(seed)
        val layouts = FaceButtonLayout.entries
        val mappings = GamepadButtonMapping.entries
        val triggers = GamepadTriggerMode.entries

        // Sysfs values must be globally unique per enum and non-blank.
        assertEquals(layouts.size, layouts.map { it.sysfsValue }.distinct().size)
        assertEquals(mappings.size, mappings.map { it.sysfsValue }.distinct().size)
        assertEquals(triggers.size, triggers.map { it.sysfsValue }.distinct().size)

        repeat(250) { caseIndex ->
            val current = GamepadController.State(
                layout = rng.choose(layouts),
                m1 = rng.choose(mappings),
                m2 = rng.choose(mappings),
                triggerMode = rng.choose(triggers),
            )
            val target = GamepadController.State(
                layout = rng.choose(layouts),
                m1 = rng.choose(mappings),
                m2 = rng.choose(mappings),
                triggerMode = rng.choose(triggers),
            )
            val ctx = failCtx(seed, caseIndex, "current=$current target=$target")

            // 1. Round-trip with optional leading noise & whitespace.
            val noise = List(rng.nextInt(0, 3)) { "noise-$it" }
            val rawValid = noise + listOf(
                " ${current.layout.sysfsValue} ",
                "\t${current.m1.sysfsValue}",
                "${current.m2.sysfsValue} ",
                " ${current.triggerMode.sysfsValue}\t",
            )
            assertEquals("$ctx parseState round-trip", current, GamepadController.parseState(rawValid))
            val observedValid = GamepadController.parseObservedState(rawValid)
            assertEquals(
                "$ctx parseObservedState matches valid state",
                GamepadController.ObservedState(current.layout, current.m1, current.m2, current.triggerMode),
                observedValid,
            )

            // 2. Incomplete (< 4 lines) fails both parsers with IllegalArgumentException.
            val shortCount = rng.nextInt(0, 3)
            val shortLines = rawValid.takeLast(shortCount)
            assertThrows(IllegalArgumentException::class.java) { GamepadController.parseState(shortLines) }
            assertThrows(IllegalArgumentException::class.java) { GamepadController.parseObservedState(shortLines) }

            // 3. Unknown future driver values tolerated in parseObservedState but rejected in strict parseState.
            val mask = rng.nextInt(1, 15) // at least one of the 4 fields unknown
            val unknownLayout = (mask and 1) != 0
            val unknownM1 = (mask and 2) != 0
            val unknownM2 = (mask and 4) != 0
            val unknownTrig = (mask and 8) != 0
            val rawWithUnknowns = listOf(
                if (unknownLayout) "future_layout_$caseIndex" else current.layout.sysfsValue,
                if (unknownM1) "future_m1_$caseIndex" else current.m1.sysfsValue,
                if (unknownM2) "future_m2_$caseIndex" else current.m2.sysfsValue,
                if (unknownTrig) "future_trig_$caseIndex" else current.triggerMode.sysfsValue,
            )
            val observed = GamepadController.parseObservedState(rawWithUnknowns)
            assertEquals("$ctx unknown layout -> null", if (unknownLayout) null else current.layout, observed.layout)
            assertEquals("$ctx unknown m1 -> null", if (unknownM1) null else current.m1, observed.m1)
            assertEquals("$ctx unknown m2 -> null", if (unknownM2) null else current.m2, observed.m2)
            assertEquals("$ctx unknown trig -> null", if (unknownTrig) null else current.triggerMode, observed.triggerMode)
            assertThrows(IllegalStateException::class.java) { GamepadController.parseState(rawWithUnknowns) }

            // 4. buildApplyScript writes ONLY differing/unknown fields in strict M1 -> M2 -> TRIGGER -> LAYOUT order.
            val script = GamepadController.buildApplyScript(observed, target)
            val lines = if (script.isEmpty()) emptyList() else script.lines()
            val expectedLines = buildList {
                if (observed.m1 != target.m1) add("echo ${target.m1.sysfsValue} > ${GamepadController.M1_PATH}")
                if (observed.m2 != target.m2) add("echo ${target.m2.sysfsValue} > ${GamepadController.M2_PATH}")
                if (observed.triggerMode != target.triggerMode) {
                    add("echo ${target.triggerMode.sysfsValue} > ${GamepadController.TRIGGER_PATH}")
                }
                if (observed.layout != target.layout) add("echo ${target.layout.sysfsValue} > ${GamepadController.LAYOUT_PATH}")
            }
            assertEquals("$ctx buildApplyScript exact diff & ordering", expectedLines, lines)
            assertEquals("$ctx identical State yields empty script", "", GamepadController.buildApplyScript(target, target))

            // 5. Tile profile cycling covers every entry and wraps cleanly.
            val catSize = rng.nextInt(1, 7)
            val profiles = List(catSize) { i -> ButtonLayoutProfile("id-$i", "Layout $i") }
            val catalog = ButtonLayoutProfileCatalog(profiles)
            val visited = mutableListOf<String>()
            var curId: String? = null
            repeat(catSize) {
                val next = requireNotNull(ButtonLayoutTilePreferences.nextProfile(catalog, curId))
                visited += next.id
                curId = next.id
            }
            assertEquals("$ctx cycle visits all profiles in order", profiles.map { it.id }, visited)
            assertEquals(
                "$ctx cycle wraps back to first profile",
                profiles.first().id,
                ButtonLayoutTilePreferences.nextProfile(catalog, curId)?.id,
            )
        }
    }

    /**
     * Guards historical fixes:
     * - `9b641ec` (LED write plan change suppression, partial update preservation, and channel clamping)
     * - `d515999` (`JoystickBrightnessThrottle` safe-interval rate limiting, coalescing, cancel-on-return, and `isBrightnessOnlyUpdate`)
     *
     * Original bug classes:
     * - Rapid brightness slider drags flooding root shell LED writes and queuing stale values.
     * - Redundant color/brightness sysfs writes when only one attribute changed or values stayed identical.
     * - Brightness-only updates accidentally restarting full joystick effect coroutines.
     */
    @Test
    fun joystickControl_brightnessThrottleAndLedWritePlanProperties() {
        val seed = 0x1ED0009L
        val rng = SeededRandom(seed)
        val allPaths = listOf(
            "/sys/class/leds/left:stick:0",
            "/sys/class/leds/left:stick:1",
            "/sys/class/leds/right:stick:0",
            "/sys/class/leds/right:stick:1",
        )

        repeat(150) { caseIndex ->
            // 1. JoystickBrightnessThrottle randomized stream invariants.
            val minIntervalMs = rng.nextInt(0, 400).toLong()
            val initialRaw = rng.nextInt(-30, 300)
            val throttle = JoystickBrightnessThrottle(initialRaw, minIntervalMs)
            var nowMs = rng.nextInt(0, 5_000).toLong()
            var expectedLastEmitted = initialRaw.coerceIn(0, 255)
            var lastEmitTimeMs: Long? = null
            var latestDesired = expectedLastEmitted

            repeat(30) { step ->
                nowMs += rng.nextInt(0, 250).toLong()
                when (rng.nextInt(10)) {
                    in 0..5 -> {
                        val rawTarget = rng.nextInt(-40, 320)
                        val clamped = rawTarget.coerceIn(0, 255)
                        val decision = throttle.onTargetChanged(rawTarget, nowMs)
                        val ctx = failCtx(
                            seed,
                            caseIndex,
                            "minInt=$minIntervalMs step=$step now=$nowMs raw=$rawTarget lastEmit=$expectedLastEmitted lastTime=$lastEmitTimeMs",
                        )
                        latestDesired = clamped
                        when (decision) {
                            JoystickBrightnessThrottle.Decision.None -> {
                                assertEquals("$ctx None only when target == lastEmitted", expectedLastEmitted, clamped)
                                assertFalse("$ctx None clears hasPending", throttle.hasPending)
                            }
                            is JoystickBrightnessThrottle.Decision.EmitNow -> {
                                assertEquals("$ctx EmitNow emits clamped target", clamped, decision.brightness)
                                assertNotEquals("$ctx EmitNow must not re-emit identical brightness", expectedLastEmitted, decision.brightness)
                                if (lastEmitTimeMs != null) {
                                    assertTrue(
                                        "$ctx safe interval violated: dt=${nowMs - lastEmitTimeMs} < $minIntervalMs",
                                        nowMs - lastEmitTimeMs >= minIntervalMs,
                                    )
                                }
                                expectedLastEmitted = decision.brightness
                                lastEmitTimeMs = nowMs
                                assertFalse("$ctx EmitNow clears hasPending", throttle.hasPending)
                            }
                            is JoystickBrightnessThrottle.Decision.Defer -> {
                                assertNotEquals("$ctx Defer only when target != lastEmitted", expectedLastEmitted, clamped)
                                assertTrue("$ctx Defer delay positive", decision.delayMs >= 1L)
                                assertTrue("$ctx Defer sets hasPending", throttle.hasPending)
                                assertNotNull("$ctx Defer requires prior emit", lastEmitTimeMs)
                                assertTrue(
                                    "$ctx Defer only inside cooldown",
                                    nowMs - lastEmitTimeMs!! < minIntervalMs,
                                )
                            }
                        }
                    }
                    6, 7 -> {
                        val decision = throttle.onIntervalElapsed(nowMs)
                        val ctx = failCtx(seed, caseIndex, "minInt=$minIntervalMs step=$step elapsed now=$nowMs")
                        when (decision) {
                            JoystickBrightnessThrottle.Decision.None -> assertFalse("$ctx None implies no pending", throttle.hasPending)
                            is JoystickBrightnessThrottle.Decision.EmitNow -> {
                                assertEquals("$ctx elapsed emits latest coalesced target", latestDesired, decision.brightness)
                                assertNotEquals("$ctx elapsed never duplicates", expectedLastEmitted, decision.brightness)
                                if (lastEmitTimeMs != null) {
                                    assertTrue(
                                        "$ctx elapsed safe interval violated",
                                        nowMs - lastEmitTimeMs >= minIntervalMs,
                                    )
                                }
                                expectedLastEmitted = decision.brightness
                                lastEmitTimeMs = nowMs
                                assertFalse("$ctx elapsed clears hasPending", throttle.hasPending)
                            }
                            is JoystickBrightnessThrottle.Decision.Defer -> {
                                assertTrue("$ctx early wakeup stays pending", throttle.hasPending)
                                assertTrue("$ctx early wakeup positive delay", decision.delayMs >= 1L)
                            }
                        }
                    }
                    8 -> {
                        val flushed = throttle.flushPending(nowMs)
                        val ctx = failCtx(seed, caseIndex, "minInt=$minIntervalMs step=$step flush now=$nowMs")
                        if (flushed != null) {
                            assertEquals("$ctx flush returns latest coalesced target", latestDesired, flushed)
                            assertNotEquals("$ctx flush never duplicates", expectedLastEmitted, flushed)
                            expectedLastEmitted = flushed
                            lastEmitTimeMs = nowMs
                        } else {
                            assertEquals("$ctx null flush means already converged", expectedLastEmitted, latestDesired)
                        }
                        assertFalse("$ctx flush leaves no pending", throttle.hasPending)
                    }
                    else -> {
                        val extRaw = rng.nextInt(-20, 300)
                        val extClamped = extRaw.coerceIn(0, 255)
                        throttle.syncExternal(extRaw)
                        expectedLastEmitted = extClamped
                        if (!throttle.hasPending) latestDesired = extClamped
                    }
                }
            }
            // Eventual consistency: after advancing by minIntervalMs, onIntervalElapsed converges to latestDesired.
            nowMs += minIntervalMs + 1L
            val finalDecision = throttle.onIntervalElapsed(nowMs)
            val endCtx = failCtx(seed, caseIndex, "minInt=$minIntervalMs final desired=$latestDesired last=$expectedLastEmitted")
            if (latestDesired != expectedLastEmitted) {
                assertEquals(
                    "$endCtx must converge to latest desired brightness",
                    JoystickBrightnessThrottle.Decision.EmitNow(latestDesired),
                    finalDecision,
                )
            } else {
                assertEquals("$endCtx already converged -> None", JoystickBrightnessThrottle.Decision.None, finalDecision)
            }
            assertFalse("$endCtx no pending after convergence", throttle.hasPending)

            // 2. isBrightnessOnlyUpdate exact predicate verification.
            val modes = JoystickRgbMode.entries
            val p1 = JoystickProfile(
                id = "j1",
                name = "J1",
                mode = rng.choose(modes),
                red = rng.nextInt(0, 255),
                green = rng.nextInt(0, 255),
                blue = rng.nextInt(0, 255),
                brightness = rng.nextInt(0, 255),
            )
            val p2 = p1.copy(
                mode = if (rng.nextBoolean()) p1.mode else rng.choose(modes),
                red = if (rng.nextBoolean()) p1.red else rng.nextInt(0, 255),
                green = if (rng.nextBoolean()) p1.green else rng.nextInt(0, 255),
                blue = if (rng.nextBoolean()) p1.blue else rng.nextInt(0, 255),
                brightness = if (rng.nextBoolean()) p1.brightness else rng.nextInt(0, 255),
            )
            val force = rng.nextBoolean()
            val expectedBOnly = !force &&
                p1.mode == p2.mode &&
                p1.mode != JoystickRgbMode.OFF &&
                p1.red == p2.red &&
                p1.green == p2.green &&
                p1.blue == p2.blue &&
                p1.brightness != p2.brightness
            assertEquals(
                "${failCtx(seed, caseIndex, "p1=$p1 p2=$p2 force=$force")} isBrightnessOnlyUpdate",
                expectedBOnly,
                isBrightnessOnlyUpdate(p1, p2, force),
            )

            // 3. buildJoystickLedWritePlan clamping, idempotence, partial preservation, and force flag.
            var cached = emptyMap<String, JoystickLedUpdate>()
            repeat(6) { frame ->
                val updates = allPaths.associateWith {
                    when (rng.nextInt(3)) {
                        0 -> JoystickLedUpdate(
                            red = rng.nextInt(-30, 300),
                            green = rng.nextInt(-30, 300),
                            blue = rng.nextInt(-30, 300),
                            brightness = rng.nextInt(-30, 300),
                        )
                        1 -> JoystickLedUpdate(brightness = rng.nextInt(-30, 300)) // brightness-only
                        else -> JoystickLedUpdate(
                            red = rng.nextInt(-30, 300),
                            green = rng.nextInt(-30, 300),
                            blue = rng.nextInt(-30, 300),
                        ) // color-only
                    }
                }
                val plan = buildJoystickLedWritePlan(updates, cached, force = false)
                val lCtx = failCtx(seed, caseIndex, "frame=$frame updates=$updates cached=$cached")

                // Clamped nextStates and partial preservation.
                updates.forEach { (path, raw) ->
                    val next = requireNotNull(plan.nextStates[path])
                    val prev = cached[path]
                    assertEquals("$lCtx red clamped/preserved", raw.red?.coerceIn(0, 255) ?: prev?.red, next.red)
                    assertEquals("$lCtx green clamped/preserved", raw.green?.coerceIn(0, 255) ?: prev?.green, next.green)
                    assertEquals("$lCtx blue clamped/preserved", raw.blue?.coerceIn(0, 255) ?: prev?.blue, next.blue)
                    assertEquals("$lCtx brightness clamped/preserved", raw.brightness?.coerceIn(0, 255) ?: prev?.brightness, next.brightness)

                    if (raw.red == null && raw.green == null && raw.blue == null) {
                        assertFalse(
                            "$lCtx brightness-only must not write multi_intensity for $path",
                            plan.script.contains("$path/multi_intensity"),
                        )
                    }
                    if (raw.brightness == null) {
                        assertFalse(
                            "$lCtx color-only must not write brightness for $path",
                            plan.script.contains("$path/brightness"),
                        )
                    }
                }

                // Re-applying identical updates with force=false MUST suppress all writes!
                val replay = buildJoystickLedWritePlan(updates, plan.nextStates, force = false)
                assertTrue("$lCtx identical replay must produce blank script", replay.script.isBlank())
                assertEquals("$lCtx identical replay preserves state", plan.nextStates, replay.nextStates)

                // Re-applying with force=true MUST emit every present field!
                val forced = buildJoystickLedWritePlan(updates, plan.nextStates, force = true)
                updates.forEach { (path, raw) ->
                    if (raw.red != null && raw.green != null && raw.blue != null) {
                        assertTrue("$lCtx forced must write multi_intensity for $path", forced.script.contains("$path/multi_intensity"))
                    }
                    if (raw.brightness != null) {
                        assertTrue("$lCtx forced must write brightness for $path", forced.script.contains("$path/brightness"))
                    }
                }

                cached = plan.nextStates
            }
        }
    }

    /**
     * Guards historical fixes:
     * - `0b0b69c` (CPU frequency policy parsing preserving CPU 0, ratio snapping, safe apply scripts)
     * - `45f0560` (app vs preset performance profile resolution)
     *
     * Original bug classes:
     * - CPU `0` dropped by positive-only integer parsing (`allowZero = true` needed for `cpuIds`).
     * - Non-stock frequency caps failing when `scaling_min_freq` exceeded requested `scaling_max_freq`.
     * - Stock profile leaving `scaling_max_freq` read-only (`0444`) instead of restoring `0644`.
     */
    @Test
    fun cpuFrequencyAndPerformanceProfile_parsingRatioSnappingAndScriptProperties() {
        val seed = 0xC90F010L
        val rng = SeededRandom(seed)

        repeat(150) { caseIndex ->
            val policyCount = rng.nextInt(1, 4)
            val policyIds = buildList {
                add(0) // Always exercise CPU 0 preservation
                var nextId = rng.nextInt(1, 4)
                repeat(policyCount - 1) {
                    add(nextId)
                    nextId += rng.nextInt(1, 4)
                }
            }
            val rawLines = mutableListOf<String>()
            for (pid in policyIds) {
                val freqs = List(rng.nextInt(3, 8)) { rng.nextInt(300, 3_200) * 1_000 }.distinct().sorted()
                val cpus = List(rng.nextInt(1, 4)) { pid + it }
                val sMin = freqs.first()
                val sMax = freqs.last()
                val stockMax = sMax + rng.nextInt(0, 2) * 100_000
                rawLines += "$pid|${cpus.joinToString(" ")}|${rng.shuffle(freqs + listOf(0, -100)).joinToString(" ")}|$sMin|$sMax|$sMin|$stockMax"
            }
            // Inject malformed lines that must be silently ignored.
            rawLines += listOf("", "bad|line", "x|0|1000|1000|1000|1000|1000", "9|9||0|0|0|0")
            val parsed = CpuFrequencyController.parsePolicyLines(rng.shuffle(rawLines))
            val ctx = failCtx(seed, caseIndex, "policyIds=$policyIds")

            assertEquals("$ctx sorted policy ids", policyIds.sorted(), parsed.map { it.id })
            assertTrue("$ctx CPU 0 preserved in policy0", 0 in parsed.first().cpuIds)
            parsed.forEach { policy ->
                assertTrue("$ctx supported freqs strictly positive", policy.supportedFrequencies.all { it > 0 })
                assertTrue(
                    "$ctx supported freqs strictly ascending",
                    policy.supportedFrequencies.zipWithNext().all { (a, b) -> a < b },
                )
                // Ratio snapping always returns a supported frequency minimizing distance to target.
                val ratio = rng.nextDouble(-0.5, 1.5)
                val snapped = PerformanceProfilePreferences.ratioFrequency(policy, ratio)
                val target = policy.supportedFrequencies.last() * ratio.coerceIn(0.0, 1.0)
                val minDist = policy.supportedFrequencies.minOf { abs(it - target) }
                assertTrue("$ctx snapped freq in supported list", snapped in policy.supportedFrequencies)
                assertEquals("$ctx snapped freq minimizes distance", minDist, abs(snapped - target), 1e-6)
            }

            // Stock vs capped apply script invariants.
            val factory = PerformanceProfilePreferences.factoryProfiles(parsed)
            val stock = factory.first { it.isStock }
            val stockScript = CpuFrequencyController.buildApplyScript(stock, parsed)
            assertFalse("$ctx stock script must never chmod 0444", stockScript.contains("chmod 0444"))
            parsed.forEach { policy ->
                assertTrue("$ctx stock restores 0644 max", stockScript.contains("chmod 0644 ${policy.scalingMaxPath}"))
                assertTrue("$ctx stock writes stockMax", stockScript.contains("echo ${policy.stockMaxFrequency} > ${policy.scalingMaxPath}"))
            }

            val capped = factory.first { it.builtIn == BuiltInPerformanceProfile.EFFICIENT }
            val cappedScript = CpuFrequencyController.buildApplyScript(capped, parsed)
            parsed.forEach { policy ->
                val targetFreq = requireNotNull(capped.maxFrequencies[policy.id])
                assertTrue("$ctx capped guards scaling_min_freq", cappedScript.contains("${policy.path}/scaling_min_freq"))
                assertTrue("$ctx capped writes targetFreq", cappedScript.contains("echo $targetFreq > ${policy.scalingMaxPath}"))
                assertTrue("$ctx capped locks max with 0444", cappedScript.contains("chmod 0444 ${policy.scalingMaxPath}"))
            }

            // PerformanceProfileResolver: app override beats preset; invalid app override falls back to preset.
            val profileConfig = PerformanceProfileConfig(policies = parsed, profiles = factory)
            val gamePerfId = rng.choose(factory).id
            val otherPerfId = rng.choose(factory).id
            val presetConfig = ControlPresetConfig(
                catalog = ControlPresetCatalog(
                    listOf(
                        ControlPreset(ControlPresetCatalog.DEFAULT_ID, "Game", isDefault = true, performanceProfileId = gamePerfId),
                        ControlPreset(ControlPresetCatalog.OTHER_APPS_ID, "Other", isDefault = true, performanceProfileId = otherPerfId),
                    )
                ),
                selectedPresetId = ControlPresetCatalog.DEFAULT_ID,
                selectedNonGamePresetId = ControlPresetCatalog.OTHER_APPS_ID,
            )
            val appIsGame = rng.nextBoolean()
            val overrideId = rng.choose(listOf(null, "deleted-perf", rng.choose(factory).id))
            val resolved = PerformanceProfileResolver.resolveTargetProfileId(
                profileConfig = profileConfig,
                presetConfig = presetConfig,
                appProfile = AppControlProfile("com.example.p", performanceProfileId = overrideId),
                appIsGame = appIsGame,
            )
            val expectedResolved = if (overrideId != null && profileConfig.profile(overrideId) != null) {
                overrideId
            } else {
                if (appIsGame) gamePerfId else otherPerfId
            }
            assertEquals("$ctx PerformanceProfileResolver priority", expectedResolved, resolved)
        }
    }

    /**
     * Guards historical fixes:
     * - `ec3fba6` (Android 13+ notification permission request vs app settings vs channel settings routing)
     * - `86d0fee` (`retainedPreferencesOnReset` preserving kernel fan trip backups across config reset)
     * - `38db608` (`uniqueImportedName` case-insensitive deduplication and 40-char truncation)
     *
     * Original bug classes:
     * - Opening channel settings when app-level notifications were disabled (dead-end UI on Android 13+).
     * - Re-requesting `POST_NOTIFICATIONS` after permanent denial instead of routing to App Settings.
     * - Resetting settings wiping kernel fan trip original backups needed to restore native policy.
     */
    @Test
    fun notificationRoutingResetRetentionAndImportNamingProperties() {
        val seed = 0x4071011L
        val rng = SeededRandom(seed)

        // 1. Exhaustive Android 26..37 x 32-boolean decision table for notification permission routing.
        var caseIdx = 0
        for (sdkInt in 26..37) {
            for (granted in listOf(false, true)) {
                for (prevRequested in listOf(false, true)) {
                    for (rationale in listOf(false, true)) {
                        for (appEnabled in listOf(false, true)) {
                            for (canResolveChannel in listOf(false, true)) {
                                val actual = resolveNotificationTapAction(
                                    sdkInt = sdkInt,
                                    runtimePermissionGranted = granted,
                                    permissionPreviouslyRequested = prevRequested,
                                    shouldShowRationale = rationale,
                                    appNotificationsEnabled = appEnabled,
                                    canResolveChannelSettings = canResolveChannel,
                                )
                                val expected = when {
                                    sdkInt >= 33 && !granted -> if (!prevRequested || rationale) {
                                        NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION
                                    } else {
                                        NotificationPermissionAction.OPEN_APP_SETTINGS
                                    }
                                    !appEnabled -> NotificationPermissionAction.OPEN_APP_SETTINGS
                                    canResolveChannel -> NotificationPermissionAction.OPEN_CHANNEL_SETTINGS
                                    else -> NotificationPermissionAction.OPEN_APP_SETTINGS
                                }
                                val ctx = failCtx(
                                    seed,
                                    caseIdx++,
                                    "sdk=$sdkInt granted=$granted prevReq=$prevRequested rat=$rationale " +
                                        "appEn=$appEnabled chanRes=$canResolveChannel",
                                )
                                assertEquals("$ctx tap action", expected, actual)
                                if (sdkInt < 33) {
                                    assertNotEquals("$ctx API<33 never requests runtime perm", NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION, actual)
                                    assertEquals(
                                        "$ctx API<33 matches settings action",
                                        resolveNotificationSettingsAction(appEnabled, canResolveChannel),
                                        actual,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. retainedPreferencesOnReset preserves ONLY kernel fan trip backup keys.
        val nonBackupKeys = listOf(
            Prefs.FAN_MODE,
            Prefs.USB_THERMAL_CONTROL_ENABLED,
            Prefs.SLOW_CHARGING_ENABLED,
            Prefs.APP_PROFILE_CATALOG,
            "kernel_fan_trip_original_v0_old",
            "other_key",
        )
        repeat(100) { caseIndex ->
            val backupCount = rng.nextInt(0, 5)
            val expectedBackups = (0 until backupCount).associate { i ->
                "${Prefs.KERNEL_FAN_TRIP_ORIGINAL_PREFIX}zone_${caseIndex}_$i" to rng.nextInt(40_000, 95_000)
            }
            val noiseMap = nonBackupKeys.filter { rng.nextBoolean() }.associateWith { "val-$caseIndex" }
            val retained = retainedPreferencesOnReset(expectedBackups + noiseMap)
            val ctx = failCtx(seed, caseIndex, "backups=${expectedBackups.keys} noise=${noiseMap.keys}")
            assertEquals("$ctx must retain exclusively kernel trip backups", expectedBackups, retained)
            assertTrue("$ctx every retained key passes isKernelFanTripBackup", retained.keys.all(Prefs::isKernelFanTripBackup))
        }

        // 3. uniqueImportedName enforces non-blank, <= 40 chars, and case-insensitive uniqueness.
        val rawPool = listOf(
            "",
            "   ",
            "Profile",
            "profile",
            "PROFILE",
            "A".repeat(45),
            "  Long Custom Curve Name Exceeding Forty Characters Easily  ",
        )
        repeat(100) { caseIndex ->
            val used = mutableSetOf<String>()
            val results = mutableListOf<String>()
            repeat(rng.nextInt(5, 18)) {
                results += uniqueImportedName(rng.choose(rawPool), used)
            }
            val ctx = failCtx(seed, caseIndex, "results=$results")
            assertTrue("$ctx all non-blank", results.all { it.isNotBlank() })
            assertTrue("$ctx all length <= 40", results.all { it.length <= 40 })
            assertEquals(
                "$ctx all case-insensitively unique",
                results.size,
                results.map { it.lowercase() }.distinct().size,
            )
            assertEquals("$ctx used set tracks all returned names", results.toSet(), used)
        }
    }

    /**
     * Guards historical commit `b2492d4` (RP6 Tweaks Launcher3 XML transformations, backup round-trip,
     * and reboot-requirement state machine).
     *
     * Original bug classes:
     * - Restoring Launcher3 fixed-landscape preferences clobbering unrelated user settings (`icon_shape_model`, custom grids).
     * - Removing `pref_fixed_landscape_mode` incorrectly when it existed originally (or leaving it behind when originally absent).
     * - Stale reboot banners remaining after toggling a tweak back to its boot baseline.
     */
    @Test
    fun rp6Tweaks_launcherXmlRoundTripAndRebootPolicyProperties() {
        val seed = 0x2960012L
        val rng = SeededRandom(seed)

        repeat(150) { caseIndex ->
            val origFixedKey: Boolean? = rng.choose(listOf(null, true, false))
            val origGrid: String? = rng.choose(listOf(null, "fixed_landscape_mode", "5_by_5"))
            val origShape: String? = rng.choose(listOf(null, "circle", "squircle"))
            val unrelatedKey = "pref_custom_flag_$caseIndex"
            val unrelatedVal = rng.nextBoolean().toString()

            val stockXml = buildString {
                appendLine("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
                appendLine("<map>")
                if (origFixedKey != null) {
                    appendLine("""    <boolean name="pref_fixed_landscape_mode" value="$origFixedKey" />""")
                }
                if (origGrid != null) {
                    appendLine("""    <string name="idp_grid_name">$origGrid</string>""")
                }
                if (origShape != null) {
                    appendLine("""    <string name="icon_shape_model">$origShape</string>""")
                }
                appendLine("""    <boolean name="$unrelatedKey" value="$unrelatedVal" />""")
                appendLine("</map>")
            }
            val ctx = failCtx(seed, caseIndex, "fixed=$origFixedKey grid=$origGrid shape=$origShape")

            // 1. Backup capture + encode/decode round-trip.
            val backup = Launcher3PrefsEditor.captureFixedLandscapeBackup(stockXml)
            assertEquals("$ctx backup encode/decode round-trip", backup, Launcher3FixedLandscapeBackup.decode(backup.encode()))
            assertEquals("$ctx backup hadFixedLandscapeKey", origFixedKey != null, backup.hadFixedLandscapeKey)
            assertEquals("$ctx backup originalFixedLandscapeValue", origFixedKey, backup.originalFixedLandscapeValue)
            assertEquals("$ctx backup hadFixedLandscapeGrid", origGrid == "fixed_landscape_mode", backup.hadFixedLandscapeGrid)

            // 2. applyUnfixLandscape always disables fixed landscape while preserving unrelated prefs & custom grids.
            val unfixed = Launcher3PrefsEditor.applyUnfixLandscape(stockXml)
            assertTrue("$ctx unfixed must report disabled", Launcher3PrefsEditor.isFixedLandscapeDisabled(unfixed))
            assertTrue("$ctx unfixed preserves unrelated key", unfixed.contains("""name="$unrelatedKey" value="$unrelatedVal""""))
            if (origGrid == "5_by_5") {
                assertTrue("$ctx unfixed preserves custom grid", unfixed.contains("""<string name="idp_grid_name">5_by_5</string>"""))
            } else {
                assertFalse("$ctx unfixed removes fixed_landscape_mode grid", unfixed.contains("fixed_landscape_mode</string>"))
            }

            // 3. initCircleDefault respects existing custom shape and restoreCircleDefault only removes circle.
            val (withCircleInit, circleApplied) = Launcher3PrefsEditor.initCircleDefault(unfixed)
            assertEquals("$ctx circle init applied iff absent", origShape == null, circleApplied)
            if (origShape == "squircle") {
                assertEquals("$ctx custom shape untouched by init", unfixed, withCircleInit)
                assertEquals("$ctx custom shape untouched by restore", withCircleInit, Launcher3PrefsEditor.restoreCircleDefault(withCircleInit))
            } else {
                assertTrue("$ctx circle shape present", withCircleInit.contains("""<string name="icon_shape_model">circle</string>"""))
                assertFalse(
                    "$ctx restoreCircleDefault removes circle",
                    Launcher3PrefsEditor.restoreCircleDefault(withCircleInit).contains("icon_shape_model"),
                )
            }

            // 4. restoreFixedLandscape restores original fixed-landscape state without clobbering unrelated keys.
            val restored = Launcher3PrefsEditor.restoreFixedLandscape(withCircleInit, backup)
            assertTrue("$ctx restored preserves unrelated key", restored.contains("""name="$unrelatedKey" value="$unrelatedVal""""))
            when (origFixedKey) {
                null -> assertFalse("$ctx restored removes originally absent key", restored.contains("pref_fixed_landscape_mode"))
                true -> assertTrue("$ctx restored restores value=true", restored.contains("""name="pref_fixed_landscape_mode" value="true""""))
                false -> assertTrue("$ctx restored restores value=false", restored.contains("""name="pref_fixed_landscape_mode" value="false""""))
            }
            if (origGrid == "fixed_landscape_mode") {
                assertTrue("$ctx restored restores fixed_landscape_mode grid", restored.contains("""<string name="idp_grid_name">fixed_landscape_mode</string>"""))
            } else if (origGrid == "5_by_5") {
                assertTrue("$ctx restored preserves custom grid", restored.contains("""<string name="idp_grid_name">5_by_5</string>"""))
            }
        }

        // 5. Exhaustive reboot-policy truth tables.
        var pIdx = 0
        for (current in listOf(false, true)) {
            for (baseline in listOf(false, true)) {
                assertEquals(
                    "${failCtx(seed, pIdx++, "cur=$current base=$baseline")} sensor reboot",
                    current != baseline,
                    Rp6TweaksPolicy.computeSensorRebootRequired(current, baseline),
                )
            }
        }
        for (script in listOf(false, true)) {
            for (legacy in listOf(false, true)) {
                for (allReg in listOf(false, true)) {
                    for (anyMount in listOf(false, true)) {
                        val expected = (script && !allReg) || (!script && !legacy && anyMount)
                        assertEquals(
                            "${failCtx(seed, pIdx++, "script=$script legacy=$legacy allReg=$allReg anyMount=$anyMount")} icon mask reboot",
                            expected,
                            Rp6TweaksPolicy.computeIconMaskRebootRequired(script, legacy, allReg, anyMount),
                        )
                    }
                }
            }
        }

        // 6. Active shape detection across all custom RRO shapes.
        IconMaskShape.shapeOverlays.forEachIndexed { idx, shape ->
            val output = """
                android
                [x] ${IconMaskShape.NO_ROUND_PACKAGE}
                [x] ${shape.overlayPackage}
            """.trimIndent()
            assertEquals(
                "${failCtx(seed, idx, "shape=${shape.id}")} detectActiveIconMaskShape",
                shape,
                Rp6TweaksPolicy.detectActiveIconMaskShape(output, IconMaskShape.CIRCLE),
            )
        }
    }
}
