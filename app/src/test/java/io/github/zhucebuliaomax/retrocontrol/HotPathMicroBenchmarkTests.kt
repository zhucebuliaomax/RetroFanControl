package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.AppControlProfile
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInFanCurve
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInPerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ControlConfigRepository
import io.github.zhucebuliaomax.retrocontrol.data.ControlPreset
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetConfig
import io.github.zhucebuliaomax.retrocontrol.data.CpuFrequencyPolicy
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.FanControlConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.GamepadButtonMapping
import io.github.zhucebuliaomax.retrocontrol.data.GamepadTriggerMode
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfile
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.PackageMetadata
import io.github.zhucebuliaomax.retrocontrol.data.PackageMetadataCache
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileConfig
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileResolver
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickBrightnessThrottle
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickRgbMode
import io.github.zhucebuliaomax.retrocontrol.hardware.CpuFrequencyController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanResponseController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanRuntimePolicy
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickFrameBuffer
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedDiffPlanner
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedUpdate
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickRgbController
import io.github.zhucebuliaomax.retrocontrol.hardware.KernelFanThermalController
import io.github.zhucebuliaomax.retrocontrol.hardware.SocThermalMode
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalClassifier
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalKind
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalReading
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSensorReader
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSnapshot
import io.github.zhucebuliaomax.retrocontrol.hardware.buildJoystickLedWritePlan
import io.github.zhucebuliaomax.retrocontrol.hardware.hsvToPackedRgb
import io.github.zhucebuliaomax.retrocontrol.hardware.isBrightnessOnlyUpdate
import io.github.zhucebuliaomax.retrocontrol.service.AdaptiveForegroundPollPolicy
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundActivityEvent
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundAppResolver
import io.github.zhucebuliaomax.retrocontrol.service.TileSyncEchoTracker
import io.github.zhucebuliaomax.retrocontrol.ui.AppListFilter
import io.github.zhucebuliaomax.retrocontrol.ui.BoundedIconCache
import io.github.zhucebuliaomax.retrocontrol.ui.InstalledAppInfo
import io.github.zhucebuliaomax.retrocontrol.ui.filterInstalledApps
import io.github.zhucebuliaomax.retrocontrol.util.formatTemperature
import android.content.SharedPreferences
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM microbenchmark suite for RetroControl's runtime hot paths.
 *
 * All assertions validate deterministic functional correctness only (never wall-clock thresholds).
 * Structured metrics are printed to stdout for before/after regression tracking.
 */
class HotPathMicroBenchmarkTests {

    private data class BenchResult(
        val ops: Int,
        val totalNs: Long,
        val heapDeltaKb: Long,
        val checksum: Long,
    )

    private fun usedHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun runBenchmark(
        name: String,
        warmupOps: Int,
        measuredOps: Int,
        body: (Int) -> Long,
    ): BenchResult {
        var warmupAcc = 0L
        for (i in 0 until warmupOps) {
            warmupAcc = warmupAcc xor body(i)
        }
        val heapBefore = usedHeapBytes()
        var acc = warmupAcc and 1L
        val startNs = System.nanoTime()
        for (i in 0 until measuredOps) {
            acc = acc * 31L + body(i)
        }
        val elapsedNs = (System.nanoTime() - startNs).coerceAtLeast(1L)
        val heapDeltaKb = (usedHeapBytes() - heapBefore) / 1024L
        val totalMs = elapsedNs / 1_000_000.0
        val nsPerOp = elapsedNs.toDouble() / measuredOps.toDouble()
        println(
            String.format(
                Locale.US,
                "[BENCH] name=%s ops=%d totalMs=%.3f nsPerOp=%.1f heapDeltaKb=%d checksum=%d",
                name,
                measuredOps,
                totalMs,
                nsPerOp,
                heapDeltaKb,
                acc,
            )
        )
        return BenchResult(
            ops = measuredOps,
            totalNs = elapsedNs,
            heapDeltaKb = heapDeltaKb,
            checksum = acc,
        )
    }

    @Test
    fun benchThermalClassifyAndSnapshotAggregation() {
        val zoneSpecs = listOf(
            "thermal_zone0" to "cpu-0-0",
            "thermal_zone1" to "cpu-0-1",
            "thermal_zone2" to "cpu-0-2",
            "thermal_zone3" to "cpu-0-3",
            "thermal_zone4" to "cpu-1-0",
            "thermal_zone5" to "cpu-1-1",
            "thermal_zone6" to "cpu-1-2",
            "thermal_zone7" to "cpu-1-3",
            "thermal_zone8" to "cpuss-0",
            "thermal_zone9" to "cpuss-1",
            "thermal_zone10" to "cpuss-2",
            "thermal_zone11" to "cpuss-3",
            "thermal_zone12" to "gpuss-0",
            "thermal_zone13" to "gpuss-1",
            "thermal_zone14" to "gpuss-2",
            "thermal_zone15" to "gpuss-3",
            "thermal_zone20" to "ddr",
            "thermal_zone21" to "dram-therm",
            "thermal_zone30" to "battery",
            "thermal_zone53" to "usb-therm",
            "thermal_zone57" to "usb",
            "thermal_zone60" to "pm8550-tz",
            "thermal_zone61" to "skin-therm",
            "thermal_zone62" to "quiet-therm",
            "thermal_zone63" to "xo-therm",
            "thermal_zone64" to "chg-skin-therm",
        )
        val classifiedZones = zoneSpecs.mapNotNull { (zone, type) ->
            val kind = ThermalClassifier.classify(type) ?: return@mapNotNull null
            Triple(zone, type, kind)
        }
        assertEquals(21, classifiedZones.size)
        assertEquals(12, classifiedZones.count { it.third == ThermalKind.CPU })
        assertEquals(4, classifiedZones.count { it.third == ThermalKind.GPU })
        assertEquals(2, classifiedZones.count { it.third == ThermalKind.USB })

        var lastSnapshot = ThermalSnapshot()
        val result = runBenchmark(
            name = "thermal_classify_and_snapshot",
            warmupOps = 2_000,
            measuredOps = 20_000,
        ) { iter ->
            val drift = (iter and 0x0F) * 250.0
            val readings = ArrayList<ThermalReading>(classifiedZones.size)
            for (idx in classifiedZones.indices) {
                val (zone, type, kind) = classifiedZones[idx]
                val rawMillideg = 42_000.0 + (idx * 1_100.0) + drift
                val tempC = ThermalSensorReader.normalize(rawMillideg)
                readings.add(ThermalReading(zone, type, kind, tempC))
            }
            val snap = ThermalSnapshot(readings)
            lastSnapshot = snap
            val usbTemp = snap.usb?.tempC ?: 0.0
            val hotspot = snap.controlTempC(SocThermalMode.HOTSPOT)
            (snap.controlTempC * 100.0).toLong() xor
                (usbTemp * 100.0).toLong() xor
                (hotspot * 10.0).toLong()
        }

        assertEquals(20_000, result.ops)
        assertEquals("usb-therm", lastSnapshot.usb?.name)
        assertEquals("usb", lastSnapshot.usbHotspot?.name)
        assertTrue(lastSnapshot.controlTempC > 40.0)
        assertTrue(lastSnapshot.controlTempC(SocThermalMode.HOTSPOT) >= lastSnapshot.controlTempC)
    }

    @Test
    fun benchFanCurveSerializeParseAndInterpolateWithHysteresis() {
        val serialized = "percent|45:15,55:30,65:50,75:75,85:95,90:100"
        val parsed = FanCurveSerializer.parse(serialized)
        assertEquals(6, parsed.size)
        assertEquals(serialized, FanCurveSerializer.serialize(parsed))

        // Unsorted duplicate input to exercise sanitize() in realistic edit paths.
        val unsanitized = listOf(
            FanCurvePoint(85, 95),
            FanCurvePoint(45, 15),
            FanCurvePoint(65, 50),
            FanCurvePoint(55, 30),
            FanCurvePoint(90, 100),
            FanCurvePoint(75, 75),
        )

        var lastOut = 0.0
        val result = runBenchmark(
            name = "fan_curve_interpolate_hysteresis",
            warmupOps = 5_000,
            measuredOps = 100_000,
        ) { iter ->
            val temp = 38.0 + (iter % 60) * 1.0
            val active = (iter and 1) == 0
            val out = FanCurveSerializer.interpolateWithHysteresis(
                tempC = temp,
                points = if ((iter and 7) == 0) unsanitized else parsed,
                currentlyActive = active,
                hysteresisC = 4.0,
            )
            lastOut = out
            (out * 1_000.0).toLong()
        }

        assertEquals(100_000, result.ops)
        assertTrue(lastOut in 0.0..100.0)
        assertEquals(0.0, FanCurveSerializer.interpolateWithHysteresis(40.9, parsed, true, 4.0), 0.001)
        assertEquals(15.0, FanCurveSerializer.interpolateWithHysteresis(42.0, parsed, true, 4.0), 0.001)
        assertEquals(50.0, FanCurveSerializer.interpolate(65.0, parsed), 0.001)
    }

    @Test
    fun benchFanResponseControllerMultiTickLoop() {
        val appPoints = listOf(
            FanCurvePoint(48, 15),
            FanCurvePoint(58, 35),
            FanCurvePoint(68, 60),
            FanCurvePoint(78, 85),
            FanCurvePoint(85, 100),
        )
        val usbPoints = listOf(
            FanCurvePoint(45, 20),
            FanCurvePoint(52, 50),
            FanCurvePoint(60, 100),
        )
        val appController = FanResponseController()
        val usbController = FanResponseController.forUsbThermal()
        appController.resetImmediate(44.0, 0.0, 0L)
        usbController.resetImmediate(40.0, 0.0, 0L)

        var nowMs = 0L
        var lastUsbOut = 0.0
        var lastCombined = 0.0
        var lastPwm = 0
        val result = runBenchmark(
            name = "fan_response_multi_tick",
            warmupOps = 2_000,
            measuredOps = 50_000,
        ) { iter ->
            nowMs += 500L
            // Simulate realistic gaming thermal load with periodic transient spikes.
            val baseSoc = 50.0 + ((iter / 40) % 30)
            val socSpike = if (iter % 19 == 0) 18.0 else 0.0
            val appOut = appController.update(baseSoc + socSpike, nowMs, appPoints)
            val usbTemp = 42.0 + ((iter / 80) % 16)
            val usbOut = if (iter % 2 == 0) {
                usbController.update(usbTemp, nowMs, usbPoints)
            } else if (usbController.isRamping(nowMs)) {
                usbController.currentLevel(nowMs)
            } else {
                lastUsbOut
            }
            lastUsbOut = usbOut
            val combined = FanRuntimePolicy.combineOutputs(appOut, usbOut)
            val pwm = FanController.percentToPwm(combined.toInt())
            val below = FanRuntimePolicy.isSafelyBelowStart(baseSoc, appPoints.first().tempC)
            lastCombined = combined
            lastPwm = pwm
            (pwm.toLong() shl 16) xor (combined * 100.0).toLong() xor (if (below) 1L else 0L)
        }

        assertEquals(50_000, result.ops)
        assertTrue(lastCombined in 0.0..100.0)
        assertTrue(lastPwm == 0 || lastPwm in FanController.MIN_RELIABLE_PWM..255)
    }

    @Test
    fun benchJoystickLedWritePlanDiffing() {
        val paths = JoystickRgbController.ledPaths
        assertEquals(8, paths.size)

        var prevStates: Map<String, JoystickLedUpdate> = emptyMap()
        var changedFrames = 0
        var unchangedFrames = 0
        val result = runBenchmark(
            name = "joystick_led_write_plan_diff",
            warmupOps = 5_000,
            measuredOps = 80_000,
        ) { iter ->
            val unchanged = (iter and 3) == 3
            val brightness = if (iter == 0 || iter % 120 == 0) 42 + (iter % 40) else 42
            val updates = LinkedHashMap<String, JoystickLedUpdate>(8)
            for (idx in paths.indices) {
                val base = if (unchanged) iter - 1 else iter
                val r = (base * 7 + idx * 31) and 0xFF
                val g = (base * 11 + idx * 47) and 0xFF
                val b = (base * 13 + idx * 61) and 0xFF
                updates[paths[idx]] = JoystickLedUpdate(r, g, b, brightness)
            }
            val plan = buildJoystickLedWritePlan(
                updates = updates,
                previousStates = prevStates,
                force = false,
            )
            prevStates = plan.nextStates
            if (plan.script.isEmpty()) unchangedFrames++ else changedFrames++
            plan.script.length.toLong()
        }

        assertEquals(80_000, result.ops)
        assertTrue(changedFrames > 0)
        assertTrue(unchangedFrames > 0)
        assertEquals(8, prevStates.size)
    }

    @Test
    fun benchJoystickBrightnessThrottleAndUpdateDetection() {
        val throttle = JoystickBrightnessThrottle(initialBrightness = 42, minIntervalMs = 180L)
        val baseProfile = JoystickProfile(
            id = "rainbow-1",
            name = "Rainbow",
            mode = JoystickRgbMode.RAINBOW,
            red = 255,
            green = 100,
            blue = 0,
            brightness = 42,
        )
        val levels = intArrayOf(0, 10, 14, 21, 30, 42, 61, 87, 125, 179, 255)
        var nowMs = 1_000L
        var emits = 0
        var defers = 0

        val result = runBenchmark(
            name = "joystick_brightness_throttle",
            warmupOps = 5_000,
            measuredOps = 100_000,
        ) { iter ->
            nowMs += 30L
            val target = levels[iter % levels.size]
            val nextProfile = baseProfile.copy(brightness = target)
            val brightnessOnly = isBrightnessOnlyUpdate(baseProfile, nextProfile, force = false)
            val decision = when (val d = throttle.onTargetChanged(target, nowMs)) {
                is JoystickBrightnessThrottle.Decision.EmitNow -> {
                    emits++
                    d.brightness.toLong()
                }
                is JoystickBrightnessThrottle.Decision.Defer -> {
                    defers++
                    if (iter % 6 == 0) {
                        val elapsed = throttle.onIntervalElapsed(nowMs + d.delayMs)
                        if (elapsed is JoystickBrightnessThrottle.Decision.EmitNow) {
                            emits++
                            nowMs += d.delayMs
                        }
                    }
                    d.delayMs
                }
                JoystickBrightnessThrottle.Decision.None -> 0L
            }
            decision xor (if (brightnessOnly) 1L else 0L)
        }

        assertEquals(100_000, result.ops)
        assertTrue(emits > 0)
        assertTrue(defers > 0)
    }

    @Test
    fun benchForegroundDumpsysParsingAndProfileResolution() {
        val realisticActivityLines = buildList {
            add("ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)")
            add("  Display #0 (activities from top to bottom):")
            repeat(80) { i ->
                add("    * Task{task$i #10$i type=standard A=101$i:com.background.app$i}")
            }
            add("    ResumedActivity: ActivityRecord{4a8c12d u0 com.android.launcher3/.Launcher t1}")
            add("    topResumedActivity=ActivityRecord{9b2e11a u0 org.ppsspp.ppsspp/org.ppsspp.ppsspp.PpssppActivity t42}")
            repeat(30) { i ->
                add("    Proc #$i: ProcessRecord{abc$i 12$i:com.system.daemon$i/u0a$i}")
            }
        }
        val windowDisplayLines = listOf(
            "WINDOW MANAGER DISPLAY CONTENTS (dumpsys window displays)",
            "  Display: mDisplayId=0 (organized)",
            "    mCurrentFocus=Window{7f3a1b u0 org.ppsspp.ppsspp/org.ppsspp.ppsspp.PpssppActivity}",
            "    mFocusedApp=ActivityRecord{9c8d7e u0 com.android.launcher3/.Launcher t1}",
        )
        val policies = listOf(
            CpuFrequencyPolicy(
                id = 0,
                cpuIds = listOf(0, 1, 2),
                supportedFrequencies = listOf(307_200, 1_344_000, 1_785_600, 2_016_000),
                currentMinFrequency = 307_200,
                currentMaxFrequency = 2_016_000,
                stockMinFrequency = 307_200,
                stockMaxFrequency = 2_016_000,
            ),
            CpuFrequencyPolicy(
                id = 3,
                cpuIds = listOf(3, 4, 5, 6),
                supportedFrequencies = listOf(499_200, 1_920_000, 2_323_200, 2_707_200),
                currentMinFrequency = 499_200,
                currentMaxFrequency = 2_707_200,
                stockMinFrequency = 499_200,
                stockMaxFrequency = 2_803_200,
            ),
            CpuFrequencyPolicy(
                id = 7,
                cpuIds = listOf(7),
                supportedFrequencies = listOf(691_200, 2_188_800, 2_803_200, 3_187_200),
                currentMinFrequency = 691_200,
                currentMaxFrequency = 3_187_200,
                stockMinFrequency = 691_200,
                stockMaxFrequency = 3_187_200,
            ),
        )
        val perfConfig = PerformanceProfileConfig(
            policies = policies,
            profiles = PerformanceProfilePreferences.factoryProfiles(policies),
        )
        val fanCatalog = FanCurveCatalog()
        val buttonCatalog = ButtonLayoutProfileCatalog()
        val gamePreset = ControlPreset(
            id = ControlPresetCatalog.DEFAULT_ID,
            name = "Game",
            isDefault = true,
            fanCurveId = BuiltInFanCurve.PERFORMANCE.id,
            buttonLayoutId = ButtonLayoutProfileCatalog.XBOX_ID,
            performanceProfileId = BuiltInPerformanceProfile.BALANCED.id,
        )
        val otherPreset = ControlPreset(
            id = ControlPresetCatalog.OTHER_APPS_ID,
            name = "Other apps",
            isDefault = true,
            fanCurveId = null,
            buttonLayoutId = ButtonLayoutProfileCatalog.NINTENDO_ID,
            performanceProfileId = BuiltInPerformanceProfile.STOCK.id,
        )
        val presetConfig = ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(gamePreset, otherPreset)),
            selectedPresetId = gamePreset.id,
            selectedNonGamePresetId = otherPreset.id,
        )
        val appProfile = AppControlProfile(
            packageName = "org.ppsspp.ppsspp",
            fanCurveId = BuiltInFanCurve.NORMAL.id,
            buttonLayoutId = ButtonLayoutProfileCatalog.XBOX_ID,
            performanceProfileId = BuiltInPerformanceProfile.EFFICIENT.id,
        )
        val echoTracker = TileSyncEchoTracker()
        val initialSelection = FanSelectionConfig(
            source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
            enabled = true,
        )

        var lastPkg: String? = null
        var lastPerfId: String? = null
        val result = runBenchmark(
            name = "foreground_dumpsys_and_profile_resolve",
            warmupOps = 1_000,
            measuredOps = 15_000,
        ) { iter ->
            val pkg = if ((iter and 7) == 0) {
                ForegroundAppResolver.resolvePackageName(
                    readActivityLines = { emptyList() },
                    readWindowDisplayLines = { windowDisplayLines },
                    readWindowLines = { emptyList() },
                )
            } else {
                ForegroundAppResolver.parseActivityPackage(realisticActivityLines)
            }
            val isGame = (iter and 1) == 0
            val activeApp = if (isGame) appProfile else null
            val perfId = PerformanceProfileResolver.resolveTargetProfileId(
                profileConfig = perfConfig,
                presetConfig = presetConfig,
                appProfile = activeApp,
                appIsGame = isGame,
            )
            val buttonId = ButtonLayoutProfilePreferences.resolveTargetProfileId(
                appProfile = activeApp,
                presetConfig = presetConfig,
                catalog = buttonCatalog,
                appIsGame = isGame,
            )
            val fanSync = FanSelectionPreferences.resolveForegroundSync(
                currentActiveProfileId = BuiltInFanCurve.NORMAL.id,
                fallbackProfileId = BuiltInFanCurve.NORMAL.id,
                previousSelection = initialSelection,
                previouslyDisabledByApp = false,
                presetConfig = presetConfig,
                fanCatalog = fanCatalog,
                appProfile = activeApp,
                appIsGame = isGame,
            )
            if (echoTracker.recordMirrorWrite(Prefs.PERFORMANCE_TILE_PROFILE, "old", perfId)) {
                echoTracker.consumeIfMirrored(Prefs.PERFORMANCE_TILE_PROFILE, perfId)
            }
            lastPkg = pkg
            lastPerfId = perfId
            (pkg?.length?.toLong() ?: 0L) +
                (perfId?.length?.toLong() ?: 0L) +
                (buttonId?.length?.toLong() ?: 0L) +
                (fanSync.activeProfileId?.length?.toLong() ?: 0L)
        }

        assertEquals(15_000, result.ops)
        assertEquals("org.ppsspp.ppsspp", lastPkg)
        assertNotNull(lastPerfId)
    }

    @Test
    fun benchAppListFilterAndTemperatureFormatting() {
        val installedApps = List(200) { idx ->
            val isGame = idx % 3 == 0
            InstalledAppInfo(
                label = if (isGame) "Retro Emulator Game $idx" else "Utility Tool App $idx",
                packageName = if (isGame) "org.retro.game$idx" else "com.android.tool$idx",
                isGame = isGame,
                profileSummary = "Game · Normal",
            )
        }
        val queries = arrayOf("", "emulator", "tool 14", "retro.game9", "  ")
        val filters = AppListFilter.entries

        var lastFilteredCount = 0
        var lastFormatted = ""
        val result = runBenchmark(
            name = "app_list_filter_and_temp_format",
            warmupOps = 1_000,
            measuredOps = 15_000,
        ) { iter ->
            val filtered = filterInstalledApps(
                apps = installedApps,
                filter = filters[iter % filters.size],
                query = queries[iter % queries.size],
            )
            val tempText = formatTemperature(35.0 + (iter % 550) / 10.0)
            lastFilteredCount = filtered.size
            lastFormatted = tempText
            (filtered.size.toLong() shl 8) xor tempText.length.toLong()
        }

        assertEquals(15_000, result.ops)
        assertTrue(lastFilteredCount >= 0)
        assertTrue(lastFormatted.endsWith("℃"))
    }

    @Test
    fun benchHardwarePolicyTripAndGamepadScriptParsing() {
        val policyLines = listOf(
            "0|0 1 2|307200 691200 1075200 1344000 1785600 2016000|556800|2016000|307200|2016000",
            "3|3 4 5 6|499200 1036800 1555200 1920000 2323200 2707200|499200|2707200|499200|2803200",
            "7|7|691200 1344000 1920000 2457600 2803200 3187200|691200|3187200|691200|3187200",
        )
        val tripLines = listOf(
            "/sys/class/thermal/thermal_zone14|cpu-1-0|0|125000",
            "/sys/class/thermal/thermal_zone15|cpu-1-1|0|125000",
            "/sys/class/thermal/thermal_zone20|gpuss-0|1|125000",
            "/sys/class/thermal/thermal_zone21|gpuss-1|1|125000",
            "/sys/class/thermal/thermal_zone53|usb-therm|2|125000",
        )
        val modeLines = listOf(
            "/sys/class/thermal/thermal_zone14|enabled",
            "/sys/class/thermal/thermal_zone15|enabled",
            "/sys/class/thermal/thermal_zone20|enabled",
            "/sys/class/thermal/thermal_zone21|enabled",
            "/sys/class/thermal/thermal_zone53|disabled",
        )
        val gamepadRaw = listOf("nintendo", "c", "z", "both")
        val targetGamepad = GamepadController.State(
            layout = FaceButtonLayout.XBOX,
            m1 = GamepadButtonMapping.SCREENSHOT,
            m2 = GamepadButtonMapping.APP_SWITCH,
            triggerMode = GamepadTriggerMode.ANALOG,
        )
        val customPerf = PerformanceProfile(
            id = "bench-eco",
            customName = "Eco",
            maxFrequencies = mapOf(0 to 1_344_000, 3 to 1_920_000, 7 to 2_457_600),
        )

        var lastOwned = false
        var lastApplyLen = 0
        val result = runBenchmark(
            name = "hardware_policy_trip_gamepad_parse",
            warmupOps = 1_000,
            measuredOps = 20_000,
        ) { iter ->
            val policies = CpuFrequencyController.parsePolicyLines(policyLines)
            val cpuScript = CpuFrequencyController.buildApplyScript(customPerf, policies)
            val trips = KernelFanThermalController.parseDiscoveredFanTrips(tripLines)
            val modes = KernelFanThermalController.parseZoneModes(modeLines)
            val owned = KernelFanThermalController.hasExpectedOwnership(
                trips = trips,
                zoneModes = modes,
                disableThermalProtection = false,
            )
            val observed = GamepadController.parseObservedState(gamepadRaw)
            val padScript = GamepadController.buildApplyScript(observed, targetGamepad)
            lastOwned = owned
            lastApplyLen = cpuScript.length + padScript.length
            (lastApplyLen.toLong() shl 2) xor (if (owned) 1L else 0L) xor (iter and 3).toLong()
        }

        assertEquals(20_000, result.ops)
        assertTrue(lastOwned)
        assertTrue(lastApplyLen > 0)
        assertFalse(
            KernelFanThermalController.hasExpectedOwnership(
                trips = KernelFanThermalController.parseDiscoveredFanTrips(tripLines),
                zoneModes = KernelFanThermalController.parseZoneModes(modeLines),
                disableThermalProtection = true,
            )
        )
    }

    @Test
    fun benchTierBJoystickFrameBufferZeroAllocDiff() {
        val frame = JoystickFrameBuffer()
        val planner = JoystickLedDiffPlanner()
        val phases = floatArrayOf(0f, 270f, 180f, 90f, 180f, 90f, 0f, 270f)
        var changedFrames = 0
        var unchangedFrames = 0

        val result = runBenchmark(
            name = "joystick_frame_buffer_zero_alloc_diff",
            warmupOps = 5_000,
            measuredOps = 80_000,
        ) { iter ->
            val unchanged = (iter and 3) == 3
            val brightness = if (iter == 0 || iter % 120 == 0) 42 + (iter % 40) else 42
            val hueBase = ((if (unchanged) iter - 1 else iter) * 4f) % 360f
            frame.clear()
            for (idx in 0 until JoystickFrameBuffer.LED_COUNT) {
                val packed = hsvToPackedRgb((hueBase + phases[idx]) % 360f)
                frame.set(
                    index = idx,
                    red = (packed ushr 16) and 0xFF,
                    green = (packed ushr 8) and 0xFF,
                    blue = packed and 0xFF,
                    brightness = brightness,
                )
            }
            val compact = planner.planCompactCommand(frame, force = false)
            if (compact.isEmpty()) {
                unchangedFrames++
            } else {
                changedFrames++
                planner.commit(frame)
            }
            compact.length.toLong()
        }

        assertEquals(80_000, result.ops)
        assertTrue(changedFrames > 0)
        assertTrue(unchangedFrames > 0)
    }

    @Test
    fun benchTierBForegroundEventLogParsingAndBackoff() {
        val eventLines = arrayOf(
            "I/wm_set_resumed_activity: [0,org.ppsspp.ppsspp/org.ppsspp.ppsspp.PpssppActivity,resumeTopActivity - onActivityStateChanged]",
            "I/wm_set_resumed_activity: [0,com.iisulauncher/.launcher.MainActivity,realStartActivityLocked - onActivityStateChanged]",
            "I/wm_focused_root_task: [0,0,1,118,bringingFoundTaskToFront]",
            "12-09 01:58:33.348  1753  3702 I wm_set_resumed_activity: [0,com.retroarch.aarch64/.Main,setFocusedTask-alreadyTop]",
        )
        val policy = AdaptiveForegroundPollPolicy()
        var nowMs = 1_000L
        var resumedCount = 0
        var focusCount = 0

        val result = runBenchmark(
            name = "foreground_event_line_parse_and_backoff",
            warmupOps = 2_000,
            measuredOps = 50_000,
        ) { iter ->
            nowMs += 2_000L
            val parsed = ForegroundAppResolver.parseEventsLogLine(eventLines[iter % eventLines.size])
            val pkg = when (parsed) {
                is ForegroundActivityEvent.Resumed -> {
                    resumedCount++
                    parsed.packageName
                }
                ForegroundActivityEvent.FocusedTaskChanged -> {
                    focusCount++
                    "org.ppsspp.ppsspp"
                }
                null -> null
            }
            val delayMs = policy.nextDelayMs(pkg, nowMs)
            delayMs xor (pkg?.length?.toLong() ?: 0L)
        }

        assertEquals(50_000, result.ops)
        assertTrue(resumedCount > 0)
        assertTrue(focusCount > 0)
    }

    @Test
    fun benchTierBConfigRepositorySnapshotHitAndPackageCache() {
        val prefs = BenchmarkPrefs().apply {
            edit()
                .putString(Prefs.FAN_CURVE_CATALOG, "v2:cached")
                .putString(Prefs.FAN_MODE, BuiltInFanCurve.NORMAL.id)
                .putString(Prefs.JOYSTICK_PROFILE_CATALOG, "joy:v1")
                .putString(Prefs.BUTTON_LAYOUT_PROFILE_CATALOG, "btn:v1")
                .putString(Prefs.PERFORMANCE_PROFILE_CATALOG, "perf:v1")
                .putString(Prefs.PRESET_CATALOG, "preset:v1")
                .putString(Prefs.SELECTED_GAME_PROFILE, ControlPresetCatalog.DEFAULT_ID)
                .putString(Prefs.SELECTED_NON_GAME_PROFILE, ControlPresetCatalog.OTHER_APPS_ID)
                .putString(Prefs.APP_PROFILE_CATALOG, "app:v1")
                .apply()
        }
        val fanCatalog = FanCurveCatalog()
        val joyCatalog = JoystickProfileCatalog()
        val btnCatalog = ButtonLayoutProfileCatalog()
        val perfConfig = PerformanceProfileConfig()
        val presetConfig = ControlPresetConfig()
        val appProfiles = mapOf(
            "org.ppsspp.ppsspp" to AppControlProfile(
                packageName = "org.ppsspp.ppsspp",
                fanCurveId = BuiltInFanCurve.PERFORMANCE.id,
            ),
        )
        val repository = ControlConfigRepository(
            loadFan = { FanControlConfig(catalog = fanCatalog, activeProfileId = BuiltInFanCurve.NORMAL.id) },
            loadJoystick = { joyCatalog },
            loadButtonLayout = { btnCatalog },
            loadPerformance = { _, _ -> perfConfig },
            loadPresets = { _, _, _, _, _ -> presetConfig },
            loadAppProfiles = { _, _, _, _, _, _ -> appProfiles },
        )
        val packageCache = PackageMetadataCache(maxEntries = 128)
        val packages = arrayOf(
            "org.ppsspp.ppsspp",
            "com.iisulauncher",
            "com.retroarch.aarch64",
            "com.android.settings",
        )

        val result = runBenchmark(
            name = "config_repository_snapshot_hit_and_pkg_cache",
            warmupOps = 2_000,
            measuredOps = 50_000,
        ) { iter ->
            val pkg = packages[iter and 3]
            val snap = repository.snapshot(prefs)
            val meta = packageCache.getOrCompute(pkg) {
                PackageMetadata(isGame = it.contains("ppsspp") || it.contains("retroarch"), label = it)
            }
            val app = snap.appProfiles[pkg]
            snap.version xor (if (meta.isGame) 1L else 0L) xor (app?.fanCurveId?.length?.toLong() ?: 0L)
        }

        assertEquals(50_000, result.ops)
        assertEquals(6, repository.totalCatalogDecodes)
        assertEquals(4, packageCache.missCount)
        assertTrue(packageCache.hitCount >= 50_000)
    }

    @Test
    fun benchTierBAppIconLruCacheLookup() {
        val cache = BoundedIconCache<String, Int>(maxEntries = 48)
        val keys = Array(64) { idx -> "com.retro.app$idx" }
        for (i in 0 until 48) {
            cache.put(keys[i], i)
        }
        var hits = 0
        var misses = 0

        val result = runBenchmark(
            name = "app_icon_lru_cache_lookup",
            warmupOps = 2_000,
            measuredOps = 100_000,
        ) { iter ->
            // Simulate visible viewport locality (top 32 apps accessed 90% of the time).
            val idx = if ((iter % 10) == 0) (iter % 64) else (iter and 31)
            val key = keys[idx]
            val hit = cache.get(key)
            if (hit != null) {
                hits++
                hit.toLong()
            } else {
                misses++
                cache.put(key, idx)
                idx.toLong()
            }
        }

        assertEquals(100_000, result.ops)
        assertTrue(cache.size <= 48)
        assertTrue(hits > misses)
    }

    private class BenchmarkPrefs : SharedPreferences {
        private val values = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String?, defValue: String?): String? =
            (values[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val updates = HashMap<String, Any?>()
            private var cleared = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) updates[key] = value }
            override fun putStringSet(key: String?, v: MutableSet<String>?) = apply { if (key != null) updates[key] = v?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) updates[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) updates[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) updates[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) updates[key] = value }
            override fun remove(key: String?) = apply { if (key != null) updates[key] = null }
            override fun clear() = apply { cleared = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (cleared) values.clear()
                updates.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
    }
}
