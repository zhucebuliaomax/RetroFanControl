package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.BuiltInFanCurve
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInPerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.AppControlProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.GamepadButtonMapping
import io.github.zhucebuliaomax.retrocontrol.data.GamepadTriggerMode
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveProfile
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.ControlPreset
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.PresetPreferences
import io.github.zhucebuliaomax.retrocontrol.hardware.FanResponseController
import io.github.zhucebuliaomax.retrocontrol.hardware.ActiveFanSource
import io.github.zhucebuliaomax.retrocontrol.hardware.FanSensorHealth
import io.github.zhucebuliaomax.retrocontrol.hardware.FanZoneRuntimeState
import io.github.zhucebuliaomax.retrocontrol.hardware.NativeFanZone
import io.github.zhucebuliaomax.retrocontrol.hardware.buildReleaseFanCoolingDemandScript
import io.github.zhucebuliaomax.retrocontrol.hardware.restoreNativeFanZones
import io.github.zhucebuliaomax.retrocontrol.hardware.FanRuntimePolicy
import io.github.zhucebuliaomax.retrocontrol.data.UsbThermalFanControl
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalReading
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSnapshot
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalKind
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSensorReader
import io.github.zhucebuliaomax.retrocontrol.ui.uniqueImportedName
import io.github.zhucebuliaomax.retrocontrol.ui.retainedPreferencesOnReset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetroControlTest {
    @Test
    fun releaseFanCoolingDemandScript_flushesDisabledUsbZoneAndRestoresModes() {
        val script = buildReleaseFanCoolingDemandScript(
            fanPath = "/sys/class/thermal/cooling_device36",
            zones = listOf(
                FanZoneRuntimeState("/sys/class/thermal/thermal_zone14", "enabled", "step_wise"),
                FanZoneRuntimeState("/sys/class/thermal/thermal_zone53", "disabled", "step_wise"),
            ),
        )

        val disableZ14 = script.indexOf("echo disabled > /sys/class/thermal/thermal_zone14/mode")
        val flushZ14 = script.indexOf(
            "echo 0 > /sys/class/thermal/cooling_device36/cur_state 2>/dev/null || exit 1; " +
                "echo enabled > /sys/class/thermal/thermal_zone14/mode 2>/dev/null || exit 1; " +
                "echo disabled > /sys/class/thermal/thermal_zone14/mode 2>/dev/null || exit 1; "
        )
        val flushZ53 = script.indexOf(
            "echo 0 > /sys/class/thermal/cooling_device36/cur_state 2>/dev/null || exit 1; " +
                "echo enabled > /sys/class/thermal/thermal_zone53/mode 2>/dev/null || exit 1; " +
                "echo disabled > /sys/class/thermal/thermal_zone53/mode 2>/dev/null || exit 1; "
        )
        val restoreCall = script.indexOf("restore_fan_zones || exit 1; trap - EXIT;")
        val verifyZero = script.indexOf("[ \"\$(cat /sys/class/thermal/cooling_device36/cur_state 2>/dev/null)\" = 0 ]")

        assertTrue(script.contains("echo step_wise > /sys/class/thermal/thermal_zone14/policy"))
        assertTrue(script.contains("echo enabled > /sys/class/thermal/thermal_zone14/mode"))
        assertTrue(script.contains("echo step_wise > /sys/class/thermal/thermal_zone53/policy"))
        assertTrue(script.contains("echo disabled > /sys/class/thermal/thermal_zone53/mode"))
        assertTrue(script.contains("trap restore_fan_zones EXIT;"))
        assertTrue(disableZ14 in 0 until flushZ14)
        assertTrue(flushZ14 in 0 until flushZ53)
        assertTrue(flushZ53 in 0 until restoreCall)
        assertTrue(restoreCall in 0 until verifyZero)
    }

    @Test
    fun failedHandbackRestoresOtherZonesAndCanBeRetried() {
        val zones = listOf(
            NativeFanZone("cpu", "enabled", "step_wise", mapOf("cpu/trip" to 55000)),
            NativeFanZone("usb", "disabled", "step_wise", mapOf("usb/trip" to 43000)),
        )
        val nodes = mutableMapOf("cpu/trip" to "125000", "usb/trip" to "125000")
        var failCpu = true
        val write = { path: String, value: String ->
            if (failCpu && path == "cpu/trip") false else {
                nodes[path] = value
                true
            }
        }
        assertFalse(restoreNativeFanZones(zones, nodes::get, write) { true })
        assertEquals("43000", nodes["usb/trip"])
        assertEquals("enabled", nodes["cpu/mode"])
        assertEquals("disabled", nodes["usb/mode"])
        assertEquals("step_wise", nodes["usb/policy"])
        failCpu = false
        assertTrue(restoreNativeFanZones(zones, nodes::get, write) { true })
        assertEquals("55000", nodes["cpu/trip"])
    }

    @Test
    fun missingFanTemperaturePreservesOutputUntilHandbackAndCanRecover() {
        val health = FanSensorHealth()
        assertFalse(health.observe(0.0, 100))
        assertFalse(health.shouldHandBack(5_099))
        assertFalse(health.observe(Double.NaN, 5_100))
        assertTrue(health.shouldHandBack(5_100))
        assertTrue(health.observe(35.0, 6_000))
        assertFalse(health.missing)
        assertFalse(health.shouldHandBack(8_000))
    }

    @Test
    fun usbThermalFanCurve_matchesBundledDefaultConfiguration() {
        val points = UsbThermalFanControl.factoryPoints

        assertEquals(0.0, FanCurveSerializer.interpolate(47.9, points), 0.0)
        assertEquals(20.0, FanCurveSerializer.interpolate(48.0, points), 0.0)
        assertEquals(40.0, FanCurveSerializer.interpolate(55.0, points), 0.0)
        assertEquals(65.0, FanCurveSerializer.interpolate(62.0, points), 0.0)
        assertEquals(100.0, FanCurveSerializer.interpolate(70.0, points), 0.0)
    }

    @Test
    fun reset_preservesOnlyKernelFanTripBackups() {
        val retained = retainedPreferencesOnReset(
            mapOf(
                "kernel_fan_trip_original_v1_usb_therm_2" to 43_000,
                "usb_thermal_disabled" to true,
                "fan_mode" to "normal",
            )
        )

        assertEquals(
            mapOf("kernel_fan_trip_original_v1_usb_therm_2" to 43_000),
            retained,
        )
    }

    @Test
    fun fanSelection_directCurveOverridesGlobalPreset() {
        val preset = ControlPreset(
            id = ControlPresetCatalog.DEFAULT_ID,
            name = "Default",
            isDefault = true,
            fanCurveId = BuiltInFanCurve.QUIET.id,
        )
        val presets = ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(preset)),
            selectedPresetId = preset.id,
            selectedNonGamePresetId = preset.id,
        )
        val catalog = FanCurveCatalog()

        assertEquals(
            BuiltInFanCurve.QUIET.id,
            FanSelectionPreferences.resolveTargetProfileId(
                FanSelectionConfig(FanSelectionSource.FollowPreset, enabled = true),
                presets,
                catalog,
            ),
        )
        assertEquals(
            BuiltInFanCurve.PERFORMANCE.id,
            FanSelectionPreferences.resolveTargetProfileId(
                FanSelectionConfig(
                    FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
                    enabled = true,
                ),
                presets,
                catalog,
            ),
        )
        assertNull(
            FanSelectionPreferences.resolveTargetProfileId(
                FanSelectionConfig(FanSelectionSource.FollowPreset, enabled = false),
                presets,
                catalog,
            )
        )
    }

    @Test
    fun foregroundAppCurveResolvesIndependentlyOfTileSelection() {
        val preset = ControlPreset(
            id = ControlPresetCatalog.DEFAULT_ID,
            name = "Default",
            isDefault = true,
            fanCurveId = BuiltInFanCurve.QUIET.id,
        )
        val presets = ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(preset)),
            selectedPresetId = preset.id,
            selectedNonGamePresetId = preset.id,
        )

        assertEquals(
            BuiltInFanCurve.PERFORMANCE.id,
            FanSelectionPreferences.resolveAppTargetProfileId(
                presetConfig = presets,
                fanCatalog = FanCurveCatalog(),
                appProfile = AppControlProfile(
                    packageName = "example.game",
                    fanCurveId = BuiltInFanCurve.PERFORMANCE.id,
                ),
                appIsGame = true,
            ),
        )
        assertEquals(
            BuiltInFanCurve.QUIET.id,
            FanSelectionPreferences.resolveAppTargetProfileId(
                presetConfig = presets,
                fanCatalog = FanCurveCatalog(),
                appProfile = AppControlProfile(packageName = "example.app"),
            ),
        )
    }

    @Test
    fun foregroundAppWithoutCurveDisablesTileButRemembersPreviousCurve() {
        val selection = FanSelectionPreferences.selectionForAppTarget(
            targetId = null,
            previousSelection = FanSelectionConfig(
                source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
                enabled = true,
            ),
            fallbackProfileId = BuiltInFanCurve.QUIET.id,
            fanCatalog = FanCurveCatalog(),
        )

        assertEquals(
            FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
            selection.source,
        )
        assertEquals(false, selection.enabled)
    }

    @Test
    fun presetCatalog_keepsBuiltInDefaultWhenCustomPresetIsRemoved() {
        val default = ControlPresetCatalog.defaultPreset()
        val custom = ControlPreset(id = "custom", name = "Custom")
        val catalog = ControlPresetCatalog(listOf(default, custom)).remove(custom.id)

        assertEquals(listOf(default), catalog.presets)
    }

    @Test
    fun presetCatalog_startsWithSeparateGameAndOtherAppsProfiles() {
        val config = ControlPresetConfig()

        assertEquals(
            listOf("Game", "Other apps"),
            config.catalog.presets.map { it.name },
        )
        assertEquals(ControlPresetCatalog.DEFAULT_ID, config.selectedPresetId)
        assertEquals(ControlPresetCatalog.OTHER_APPS_ID, config.selectedNonGamePresetId)
    }

    @Test
    fun defaultProfiles_areResolvedByAppCategory() {
        val game = ControlPreset(id = "game", name = "Game", fanCurveId = BuiltInFanCurve.PERFORMANCE.id)
        val other = ControlPreset(id = "other", name = "Other", fanCurveId = BuiltInFanCurve.QUIET.id)
        val config = ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(ControlPresetCatalog.defaultPreset(), game, other)),
            selectedPresetId = game.id,
            selectedNonGamePresetId = other.id,
        )

        assertEquals(game, config.defaultPreset(isGame = true))
        assertEquals(other, config.defaultPreset(isGame = false))
    }

    @Test
    fun removedControl_isNoLongerResolvable() {
        val catalog = FanCurveCatalog().remove(BuiltInFanCurve.NORMAL.id)

        assertNull(catalog.profile(BuiltInFanCurve.NORMAL.id))
    }

    @Test
    fun deletedControls_fallBackToPresetDefaults() {
        val preset = ControlPreset(
            id = "game",
            name = "Game",
            fanCurveId = "deleted-fan",
            joystickId = "deleted-joystick",
            buttonLayoutId = "deleted-buttons",
            performanceProfileId = "deleted-performance",
        )

        val normalized = PresetPreferences.normalizeControlReferences(
            preset = preset,
            availableFanCurveIds = setOf(BuiltInFanCurve.NORMAL.id),
            availableJoystickProfileIds = setOf("available-joystick"),
            availablePerformanceProfileIds = setOf(BuiltInPerformanceProfile.STOCK.id),
            availableButtonLayoutProfileIds = setOf(ButtonLayoutProfileCatalog.NINTENDO_ID),
        )

        assertNull(normalized.fanCurveId)
        assertNull(normalized.joystickId)
        assertNull(normalized.buttonLayoutId)
        assertEquals(BuiltInPerformanceProfile.STOCK.id, normalized.performanceProfileId)
    }

    @Test
    fun legacyProfile_withoutFrequencyProfile_migratesToStock() {
        val normalized = PresetPreferences.normalizeControlReferences(
            preset = ControlPreset(
                id = "legacy",
                name = "Legacy",
                performanceProfileId = null,
            ),
            availableFanCurveIds = setOf(BuiltInFanCurve.NORMAL.id),
            availableJoystickProfileIds = emptySet(),
            availablePerformanceProfileIds = setOf(BuiltInPerformanceProfile.STOCK.id),
            availableButtonLayoutProfileIds = emptySet(),
        )

        assertEquals(BuiltInPerformanceProfile.STOCK.id, normalized.performanceProfileId)
        assertNull(normalized.buttonLayoutId)
    }

    @Test
    fun curveInterpolation_isLinearAndBounded() {
        val points = listOf(FanCurvePoint(40, 25), FanCurvePoint(60, 75))
        assertEquals(0.0, FanCurveSerializer.interpolate(20.0, points), 0.001)
        assertEquals(50.0, FanCurveSerializer.interpolate(50.0, points), 0.001)
        assertEquals(75.0, FanCurveSerializer.interpolate(80.0, points), 0.001)
    }

    @Test
    fun serializer_removesDuplicateTemperatures() {
        val parsed = FanCurveSerializer.parse("40:2,40:7,60:6")
        assertEquals(listOf(40, 60), parsed.map { it.tempC })
        assertEquals(2, parsed.size)
    }

    @Test
    fun catalogCurves_areIndependentAndEditable() {
        val customQuiet = listOf(FanCurvePoint(35, 15), FanCurvePoint(80, 90))
        val catalog = FanCurveCatalog()
        val quiet = requireNotNull(catalog.profile(BuiltInFanCurve.QUIET.id))
        val updated = catalog.replace(quiet.withPoints(customQuiet))

        assertEquals(customQuiet, updated.profile(BuiltInFanCurve.QUIET.id)?.points)
        assertEquals(
            BuiltInFanCurve.NORMAL.initialPoints,
            updated.profile(BuiltInFanCurve.NORMAL.id)?.points,
        )
        assertEquals(
            BuiltInFanCurve.PERFORMANCE.initialPoints,
            updated.profile(BuiltInFanCurve.PERFORMANCE.id)?.points,
        )
        assertEquals(3, updated.profiles.size)
    }

    @Test
    fun resetBaseline_isOwnedByEachCurve() {
        val original = listOf(FanCurvePoint(40, 20), FanCurvePoint(80, 80))
        val changed = listOf(FanCurvePoint(40, 30), FanCurvePoint(80, 90))
        val profile = FanCurveProfile(
            id = "test",
            customName = "Test",
            points = original,
            defaultPoints = original,
        )

        assertEquals(changed, profile.withCurrentAsDefault(changed).reset().points)
    }

    @Test
    fun transientSpike_isRejectedByEightSecondMedian() {
        val controller = FanResponseController()
        controller.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        val samples = listOf(50.0, 50.0, 75.0, 75.0, 50.0, 50.0, 50.0, 50.0)
        samples.forEachIndexed { index, temp ->
            controller.update(temp, (index + 1) * 1_000L) { t -> if (t < 60.0) 25.0 else 90.0 }
        }
        assertEquals(25.0, controller.currentLevel(12_000L), 0.001)
    }

    @Test
    fun sustainedChange_rampsSlowlyUpAndDownAtTwoPercentPerSecond() {
        val controller = FanResponseController()
        controller.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        // 8 s sliding window reaches median >= 60 at t = 8 s -> +50% takes 25 s at 2%/s.
        for (sec in 1..33) {
            controller.update(60.0, sec * 1_000L) { t -> if (t >= 60.0) 75.0 else 25.0 }
            when (sec) {
                8 -> assertEquals(25.0, controller.currentLevel(8_000L), 0.001)
                18 -> assertEquals(45.0, controller.currentLevel(18_000L), 0.001)
                33 -> assertEquals(75.0, controller.currentLevel(33_000L), 0.001)
            }
        }

        // Cooling ramps down gently at 2%/s once the 8 s sliding window median drops below 60 (at t = 38 s).
        for (sec in 34..38) {
            controller.update(40.0, sec * 1_000L) { t -> if (t >= 60.0) 75.0 else 25.0 }
        }
        assertEquals(75.0, controller.currentLevel(38_000L), 0.001)
        assertEquals(55.0, controller.currentLevel(48_000L), 0.001)
        assertEquals(25.0, controller.currentLevel(63_000L), 0.001)
    }

    @Test
    fun sustainedChange_doesNotRequireAnExactWindowBoundary() {
        val controller = FanResponseController()
        controller.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)

        // Jittered samples crossing the 8 s warm-up trigger a 2%/s ramp from 25% to 75%.
        val timestamps = listOf(1_317L, 2_641L, 4_112L, 5_590L, 7_020L, 8_140L)
        timestamps.forEach { atMs ->
            controller.update(70.0, atMs) { 75.0 }
        }

        assertEquals(25.0, controller.currentLevel(8_140L), 0.001)
        assertEquals(35.0, controller.currentLevel(13_140L), 0.001)
        assertEquals(75.0, controller.currentLevel(33_140L), 0.001)
    }

    @Test
    fun outputDeadband_ignoresSmallCurveOutputChange() {
        val controller = FanResponseController()
        controller.resetImmediate(tempC = 50.0, percent = 25.0, nowMs = 0L)
        repeat(10) { index ->
            controller.update(57.0, (index + 1) * 1_000L) { t -> t * 0.5 }
        }
        assertEquals(25.0, controller.currentLevel(20_000L), 0.001)
    }

    @Test
    fun curveSwitch_canResetImmediately() {
        val controller = FanResponseController()
        controller.resetImmediate(50.0, 25.0, 0L)
        assertEquals(90.0, controller.resetImmediate(50.0, 90.0, 100L), 0.001)
        assertEquals(90.0, controller.currentLevel(100L), 0.001)
    }

    @Test
    fun thermalClassification_keepsOnlyRequestedKinds() {
        assertEquals(ThermalKind.CPU, ThermalSensorReader.classify("cpu-1-3"))
        assertEquals(ThermalKind.CPU, ThermalSensorReader.classify("cpuss-0"))
        assertEquals(ThermalKind.CPU, ThermalSensorReader.classify("mtktscpu"))
        assertEquals(ThermalKind.GPU, ThermalSensorReader.classify("gpuss-7"))
        assertEquals(ThermalKind.GPU, ThermalSensorReader.classify("GPU-thermal"))
        assertEquals(ThermalKind.DDR, ThermalSensorReader.classify("ddr"))
        assertEquals(ThermalKind.DDR, ThermalSensorReader.classify("dram-thermal"))
        assertEquals(ThermalKind.BATTERY, ThermalSensorReader.classify("battery"))
        assertEquals(ThermalKind.BATTERY, ThermalSensorReader.classify("battery-thermal"))
        assertEquals(ThermalKind.USB, ThermalSensorReader.classify("usb-therm"))
        assertNull(ThermalSensorReader.classify("vbat"))
        assertNull(ThermalSensorReader.classify("pm8550_tz"))
    }

    @Test
    fun controlTemperature_usesHotterComponentAverage() {
        val thermal = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 40.0),
                ThermalReading("thermal_zone2", "cpu-1", ThermalKind.CPU, 50.0),
                ThermalReading("thermal_zone3", "gpu-0", ThermalKind.GPU, 51.0),
                ThermalReading("thermal_zone4", "gpu-1", ThermalKind.GPU, 55.0),
            )
        )

        assertEquals(45.0, thermal.cpuSummary.averageC, 0.001)
        assertEquals(53.0, thermal.gpuSummary.averageC, 0.001)
        assertEquals(53.0, thermal.controlTempC, 0.001)
    }

    @Test
    fun temperatureNormalization_supportsMilliCelsius() {
        assertEquals(42.5, ThermalSensorReader.normalize(42_500.0), 0.001)
        assertEquals(42.5, ThermalSensorReader.normalize(42.5), 0.001)
        assertTrue(ThermalSensorReader.normalize(-40_960.0) < 0.0)
    }

    @Test
    fun temperatureSummary_reportsHottestSensorName() {
        val thermal = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpuss-0", ThermalKind.CPU, 42.0),
                ThermalReading("thermal_zone6", "cpu-1-1", ThermalKind.CPU, 47.5),
            )
        )

        assertEquals(44.75, thermal.cpuSummary.averageC, 0.001)
        assertEquals(47.5, thermal.cpuSummary.maxC, 0.001)
        assertEquals("cpu-1-1", thermal.cpuSummary.hottest?.name)
    }

    @Test
    fun buttonLayoutCatalog_startsWithNintendoThenXbox() {
        val catalog = ButtonLayoutProfileCatalog()

        assertEquals(
            listOf(ButtonLayoutProfileCatalog.NINTENDO_ID, ButtonLayoutProfileCatalog.XBOX_ID),
            catalog.profiles.map { it.id },
        )
        assertEquals(
            ButtonLayoutProfileCatalog.NINTENDO_ID,
            ControlPresetCatalog.defaultPreset().buttonLayoutId,
        )
        assertEquals(
            BuiltInPerformanceProfile.STOCK.id,
            ControlPresetCatalog.defaultPreset().performanceProfileId,
        )
        assertEquals(FaceButtonLayout.NINTENDO, ButtonLayoutProfile("custom", "Custom").layout)
    }

    @Test
    fun builtInButtonLayouts_haveFixedNamesAndLayouts() {
        val profiles = ButtonLayoutProfileCatalog.factoryProfiles()

        assertEquals("Nintendo", profiles[0].name)
        assertEquals(FaceButtonLayout.NINTENDO, profiles[0].layout)
        assertEquals("Xbox", profiles[1].name)
        assertEquals(FaceButtonLayout.XBOX, profiles[1].layout)
    }

    @Test
    fun duplicateBackButtonMapping_isAllowed() {
        val profile = ButtonLayoutProfile(
            id = "buttons",
            name = "Buttons",
            m1 = GamepadButtonMapping.START,
            m2 = GamepadButtonMapping.START,
        ).normalized()

        assertEquals(GamepadButtonMapping.START, profile.m1)
        assertEquals(GamepadButtonMapping.START, profile.m2)
    }

    @Test
    fun appButtonLayoutOverride_takesPriorityOverPreset() {
        val presetButtons = ButtonLayoutProfile("preset-buttons", "Preset")
        val appButtons = ButtonLayoutProfile("app-buttons", "App")
        val preset = ControlPreset(
            id = "game",
            name = "Game",
            buttonLayoutId = presetButtons.id,
        )
        val config = ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(ControlPresetCatalog.defaultPreset(), preset)),
            selectedPresetId = preset.id,
            selectedNonGamePresetId = preset.id,
        )
        val app = AppControlProfile(
            packageName = "example.game",
            buttonLayoutId = appButtons.id,
        )

        assertEquals(
            appButtons.id,
            ButtonLayoutProfilePreferences.resolveTargetProfileId(
                app,
                config,
                ButtonLayoutProfileCatalog(listOf(presetButtons, appButtons)),
                appIsGame = true,
            ),
        )
    }

    @Test
    fun gamepadStateParser_usesDriverValues() {
        assertEquals(
            GamepadController.State(
                FaceButtonLayout.NINTENDO,
                GamepadButtonMapping.L2,
                GamepadButtonMapping.RIGHT,
                GamepadTriggerMode.DIGITAL,
            ),
            GamepadController.parseState(listOf("nintendo", "l2", "right", "digital")),
        )
    }

    @Test
    fun gamepadApplyScript_writesBackButtonsBeforeHotpluggingLayout() {
        val current = GamepadController.State(
            FaceButtonLayout.XBOX,
            GamepadButtonMapping.NONE,
            GamepadButtonMapping.NONE,
            GamepadTriggerMode.BOTH,
        )
        val target = GamepadController.State(
            FaceButtonLayout.NINTENDO,
            GamepadButtonMapping.A,
            GamepadButtonMapping.B,
            GamepadTriggerMode.DIGITAL,
        )
        val lines = GamepadController.buildApplyScript(current, target).lines()

        assertTrue(lines[0].contains("m0_function"))
        assertTrue(lines[1].contains("m1_function"))
        assertTrue(lines[2].contains("/triggers"))
        assertTrue(lines[3].contains("/layout"))
    }

    @Test
    fun buttonLayoutTile_cyclesAllProfilesAndWraps() {
        val catalog = ButtonLayoutProfileCatalog(
            listOf(
                ButtonLayoutProfile("first", "First"),
                ButtonLayoutProfile("second", "Second"),
            ),
        )

        assertEquals(
            "first",
            ButtonLayoutTilePreferences.nextProfile(catalog, null)?.id,
        )
        assertEquals(
            "second",
            ButtonLayoutTilePreferences.nextProfile(
                catalog,
                "first",
            )?.id,
        )
        assertEquals(
            "first",
            ButtonLayoutTilePreferences.nextProfile(catalog, "second")?.id,
        )
    }

    @Test
    fun importedNames_getSmallestAvailableNumericSuffix() {
        val names = mutableSetOf("Profile", "Profile.1")

        assertEquals("Profile.2", uniqueImportedName("Profile", names))
        assertEquals("Other", uniqueImportedName("Other", names))
    }

    @Test
    fun fanRuntime_runsBothApplicationAndUsbWhenInteractiveAndCharging() {
        assertEquals(
            ActiveFanSource.BOTH,
            FanRuntimePolicy.selectSource(
                applicationCurveEnabled = true,
                applicationSuspendedForScreenOff = false,
                usbCurveEnabled = true,
                externalPowerConnected = true,
            ),
        )
        assertEquals(
            ActiveFanSource.APPLICATION,
            FanRuntimePolicy.selectSource(
                applicationCurveEnabled = true,
                applicationSuspendedForScreenOff = false,
                usbCurveEnabled = true,
                externalPowerConnected = false,
            ),
        )
        assertEquals(65.0, FanRuntimePolicy.combineOutputs(15.0, 65.0), 0.001)
        assertEquals(45.0, FanRuntimePolicy.combineOutputs(45.0, 20.0), 0.001)
        assertEquals(0.0, FanRuntimePolicy.combineOutputs(null, null), 0.001)
    }

    @Test
    fun fanRuntime_usesUsbOnlyWhenApplicationCurveCannotRun() {
        assertEquals(
            ActiveFanSource.USB,
            FanRuntimePolicy.selectSource(true, true, true, true),
        )
        assertEquals(
            ActiveFanSource.USB,
            FanRuntimePolicy.selectSource(false, false, true, true),
        )
        assertEquals(
            ActiveFanSource.NONE,
            FanRuntimePolicy.selectSource(false, false, true, false),
        )
    }

    @Test
    fun fanRuntime_slowsScreenOffUsbPollingWhenBatteryFullAndCool() {
        assertEquals(
            FanRuntimePolicy.SCREEN_OFF_FULL_COOL_USB_INTERVAL_MS,
            FanRuntimePolicy.usbSampleIntervalMs(
                screenOffSettled = true,
                batteryFull = true,
                belowUsbStart = true,
            ),
        )
        assertEquals(
            FanRuntimePolicy.SCREEN_OFF_CHARGING_SAMPLE_INTERVAL_MS,
            FanRuntimePolicy.usbSampleIntervalMs(
                screenOffSettled = true,
                batteryFull = true,
                belowUsbStart = false,
            ),
        )
        assertEquals(
            FanRuntimePolicy.SCREEN_OFF_CHARGING_SAMPLE_INTERVAL_MS,
            FanRuntimePolicy.usbSampleIntervalMs(
                screenOffSettled = true,
                batteryFull = false,
                belowUsbStart = true,
            ),
        )
    }

    @Test
    fun fanRuntime_usbSlowChargeOverrideUsesHysteresisAndPreservesManualSlowCharge() {
        // Stays off below trigger
        assertFalse(
            FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = true,
                externalPowerConnected = true,
                usbTempC = 54.9,
                currentlyOverridden = false,
            ),
        )
        // Triggers at 55°C
        assertTrue(
            FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = true,
                externalPowerConnected = true,
                usbTempC = 55.0,
                currentlyOverridden = false,
            ),
        )
        // Holds between 48°C and 55°C
        assertTrue(
            FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = true,
                externalPowerConnected = true,
                usbTempC = 50.0,
                currentlyOverridden = true,
            ),
        )
        // Releases at 48°C
        assertFalse(
            FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = true,
                externalPowerConnected = true,
                usbTempC = 48.0,
                currentlyOverridden = true,
            ),
        )
        // Immediately releases when unplugged or feature disabled
        assertFalse(
            FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = true,
                externalPowerConnected = false,
                usbTempC = 60.0,
                currentlyOverridden = true,
            ),
        )
        assertFalse(
            FanRuntimePolicy.resolveUsbSlowChargeOverride(
                featureEnabled = false,
                externalPowerConnected = true,
                usbTempC = 60.0,
                currentlyOverridden = true,
            ),
        )
        // User manual slow charging is never turned off when override releases
        assertTrue(FanRuntimePolicy.effectiveSlowChargingEnabled(userSlowChargingEnabled = true, usbThermalSlowChargeOverride = false))
        assertTrue(FanRuntimePolicy.effectiveSlowChargingEnabled(userSlowChargingEnabled = false, usbThermalSlowChargeOverride = true))
        assertFalse(FanRuntimePolicy.effectiveSlowChargingEnabled(userSlowChargingEnabled = false, usbThermalSlowChargeOverride = false))
    }

    @Test
    fun fanRuntime_overlayKeepsOriginalSamplingCadence() {
        assertEquals(
            500L,
            FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.APPLICATION,
                overlayVisible = true,
                belowApplicationStart = true,
            ),
        )
        assertEquals(300L, FanRuntimePolicy.responseIntervalMs(overlayVisible = true))
    }

    @Test
    fun fanRuntime_rechecksCoolApplicationAtLowRate() {
        assertTrue(FanRuntimePolicy.isSafelyBelowStart(44.0, 50))
        assertEquals(
            3_000L,
            FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.APPLICATION,
                overlayVisible = false,
                belowApplicationStart = true,
            ),
        )
        assertEquals(1_000L, FanRuntimePolicy.sampleIntervalMs(
            ActiveFanSource.APPLICATION,
            overlayVisible = false,
            belowApplicationStart = false,
        ))
    }

    @Test
    fun fanRuntime_screenOffChargingSamplesUsbAtInteractiveCadence() {
        assertEquals(
            1_000L,
            FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.USB,
                overlayVisible = false,
                belowApplicationStart = false,
                screenOffSettled = true,
            ),
        )
        assertEquals(
            2_000L,
            FanRuntimePolicy.sampleIntervalMs(
                ActiveFanSource.USB,
                overlayVisible = false,
                belowApplicationStart = false,
                screenOffSettled = false,
            ),
        )
    }

    @Test
    fun fanRuntime_onlyFullySuspendsScreenOffWithoutExternalPower() {
        assertTrue(FanRuntimePolicy.shouldSuspendAllSampling(true, false))
        assertFalse(FanRuntimePolicy.shouldSuspendAllSampling(true, true))
        assertFalse(FanRuntimePolicy.shouldSuspendAllSampling(false, false))
        assertFalse(FanRuntimePolicy.shouldSamplePresentation(true))
        assertTrue(FanRuntimePolicy.shouldSamplePresentation(false))
    }

    @Test
    fun fanRuntime_screenOffGraceSettlesAfterFiveSeconds() {
        assertFalse(FanRuntimePolicy.screenOffGraceElapsed(null, 10_000L))
        assertFalse(FanRuntimePolicy.screenOffGraceElapsed(10_000L, 14_999L))
        assertTrue(FanRuntimePolicy.screenOffGraceElapsed(10_000L, 15_000L))
        assertTrue(FanRuntimePolicy.screenOffGraceElapsed(10_000L, 20_000L))
    }

    @Test
    fun usbSensorSelectionPrefersUsbTherm() {
        assertEquals(
            "usb-therm",
            ThermalSensorReader.selectUsbType(listOf("usb", "usb-therm")),
        )
    }
}
