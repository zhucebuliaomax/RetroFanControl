package io.github.zhucebuliaomax.retrocontrol

import android.os.BatteryManager
import io.github.zhucebuliaomax.retrocontrol.hardware.BatteryConnectionReader
import io.github.zhucebuliaomax.retrocontrol.hardware.BatteryConnectionState
import io.github.zhucebuliaomax.retrocontrol.hardware.KernelFanThermalController
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KernelFanThermalTest {
    @Test
    fun discoverFanTripsScript_scansAllThermalZonesWithoutNameWhitelist() {
        val script = KernelFanThermalController.buildDiscoverFanTripsScript()

        assertTrue(script.contains("/sys/class/thermal/thermal_zone*"))
        assertTrue(script.contains("cdev[0-9]*"))
        assertTrue(script.contains("pwm-fan"))
        assertFalse(script.contains("*cpu*"))
        assertFalse(script.contains("*CPU*"))
        assertFalse(script.contains("*gpu*"))
        assertFalse(script.contains("*GPU*"))
        assertFalse(script.contains("*usb*"))
        assertFalse(script.contains("*USB*"))
        assertFalse(script.contains("case "))
    }

    @Test
    fun parseDiscoveredFanTrips_includesStandardAndArbitraryZonesAndDeduplicates() {
        val trips = KernelFanThermalController.parseDiscoveredFanTrips(
            listOf(
                "/sys/class/thermal/thermal_zone14|cpu-1-0|0|55000",
                "/sys/class/thermal/thermal_zone20|gpuss-0|1|60000",
                "/sys/class/thermal/thermal_zone53|usb-therm|2|43000",
                "/sys/class/thermal/thermal_zone61|skin-therm|0|45000",
                "/sys/class/thermal/thermal_zone62|soc-therm|1|50000",
                "/sys/class/thermal/thermal_zone63|quiet-therm|0|44000",
                "/sys/class/thermal/thermal_zone64|battery|0|42000",
                "/sys/class/thermal/thermal_zone65|ddr|2|70000",
                // Duplicate entry should be removed
                "/sys/class/thermal/thermal_zone61|skin-therm|0|45000",
                // Second trip on same zone should be retained
                "/sys/class/thermal/thermal_zone14|cpu-1-0|1|",
            ),
        )

        assertEquals(9, trips.size)
        assertEquals(ThermalKind.CPU, trips[0].kind)
        assertEquals(ThermalKind.GPU, trips[1].kind)
        assertEquals(ThermalKind.USB, trips[2].kind)
        assertNull(trips[3].kind)
        assertEquals("skin-therm", trips[3].zoneType)
        assertNull(trips[4].kind)
        assertEquals("soc-therm", trips[4].zoneType)
        assertNull(trips[5].kind)
        assertEquals("quiet-therm", trips[5].zoneType)
        assertEquals(ThermalKind.BATTERY, trips[6].kind)
        assertEquals(ThermalKind.DDR, trips[7].kind)
        assertEquals(1, trips[8].tripIndex)
        assertNull(trips[8].currentTemp)
    }

    @Test
    fun parseDiscoveredFanTrips_rejectsMalformedLinesAndInvalidPaths() {
        val trips = KernelFanThermalController.parseDiscoveredFanTrips(
            listOf(
                "",
                "   ",
                "/sys/class/thermal/thermal_zone14|cpu-1-0|0",
                "/sys/class/thermal/thermal_zone14|cpu-1-0|0|55000|extra",
                "/sys/class/thermal/thermal_zone14||0|55000",
                "/sys/class/thermal/thermal_zone14|cpu-1-0|abc|55000",
                "/sys/class/thermal/thermal_zone14|cpu-1-0|-1|55000",
                "/tmp/thermal_zone14|cpu-1-0|0|55000",
                "/sys/class/thermal/thermal_zone|cpu-1-0|0|55000",
                "/sys/class/thermal/thermal_zone14a|cpu-1-0|0|55000",
                "/sys/class/thermal/thermal_zone14/../thermal_zone1|cpu-1-0|0|55000",
                "/sys/class/thermal/cooling_device0|cpu-1-0|0|55000",
                "/sys/class/thermal/thermal_zone70|skin-therm|0|125000",
            ),
        )

        assertEquals(1, trips.size)
        assertEquals("/sys/class/thermal/thermal_zone70", trips.single().zonePath)
        assertEquals("skin-therm", trips.single().zoneType)
        assertNull(trips.single().kind)
        assertEquals(125_000, trips.single().currentTemp)
    }

    @Test
    fun targetZoneMode_enforcesThermalProtectionPolicyPerKind() {
        assertEquals("disabled", KernelFanThermalController.targetZoneMode(ThermalKind.USB, false))
        assertEquals("disabled", KernelFanThermalController.targetZoneMode(ThermalKind.USB, true))

        assertEquals("enabled", KernelFanThermalController.targetZoneMode(ThermalKind.CPU, false))
        assertEquals("disabled", KernelFanThermalController.targetZoneMode(ThermalKind.CPU, true))

        assertEquals("enabled", KernelFanThermalController.targetZoneMode(ThermalKind.GPU, false))
        assertEquals("disabled", KernelFanThermalController.targetZoneMode(ThermalKind.GPU, true))

        assertEquals("enabled", KernelFanThermalController.targetZoneMode(ThermalKind.DDR, false))
        assertEquals("enabled", KernelFanThermalController.targetZoneMode(ThermalKind.DDR, true))

        assertEquals("enabled", KernelFanThermalController.targetZoneMode(ThermalKind.BATTERY, false))
        assertEquals("enabled", KernelFanThermalController.targetZoneMode(ThermalKind.BATTERY, true))

        assertEquals("enabled", KernelFanThermalController.targetZoneMode(null, false))
        assertEquals("enabled", KernelFanThermalController.targetZoneMode(null, true))
    }

    @Test
    fun readZoneModesScriptAndParser_batchesDistinctZones() {
        val script = KernelFanThermalController.buildReadZoneModesScript(
            listOf(
                "/sys/class/thermal/thermal_zone14",
                "/sys/class/thermal/thermal_zone14",
                "/sys/class/thermal/thermal_zone53",
            ),
        )

        assertEquals(1, Regex("/sys/class/thermal/thermal_zone14/mode").findAll(script).count())
        assertEquals(1, Regex("/sys/class/thermal/thermal_zone53/mode").findAll(script).count())

        val parsed = KernelFanThermalController.parseZoneModes(
            listOf(
                "/sys/class/thermal/thermal_zone14|enabled",
                "/sys/class/thermal/thermal_zone53|disabled",
                "/sys/class/thermal/thermal_zone61|invalid",
                "/tmp/thermal_zone62|enabled",
                "malformed",
            ),
        )

        assertEquals(
            mapOf(
                "/sys/class/thermal/thermal_zone14" to "enabled",
                "/sys/class/thermal/thermal_zone53" to "disabled",
            ),
            parsed,
        )
    }

    @Test
    fun hasExpectedOwnership_validatesTripTempsAndTargetZoneModes() {
        val trips = KernelFanThermalController.parseDiscoveredFanTrips(
            listOf(
                "/sys/class/thermal/thermal_zone14|cpu-1-0|0|125000",
                "/sys/class/thermal/thermal_zone20|gpuss-0|1|125000",
                "/sys/class/thermal/thermal_zone53|usb-therm|2|125000",
                "/sys/class/thermal/thermal_zone61|skin-therm|0|125000",
                "/sys/class/thermal/thermal_zone64|battery|0|125000",
            ),
        )
        val normalModes = mapOf(
            "/sys/class/thermal/thermal_zone14" to "enabled",
            "/sys/class/thermal/thermal_zone20" to "enabled",
            "/sys/class/thermal/thermal_zone53" to "disabled",
            "/sys/class/thermal/thermal_zone61" to "enabled",
            "/sys/class/thermal/thermal_zone64" to "enabled",
        )
        val protectionDisabledModes = mapOf(
            "/sys/class/thermal/thermal_zone14" to "disabled",
            "/sys/class/thermal/thermal_zone20" to "disabled",
            "/sys/class/thermal/thermal_zone53" to "disabled",
            "/sys/class/thermal/thermal_zone61" to "enabled",
            "/sys/class/thermal/thermal_zone64" to "enabled",
        )

        assertFalse(KernelFanThermalController.hasExpectedOwnership(emptyList(), normalModes, false))
        assertTrue(KernelFanThermalController.hasExpectedOwnership(trips, normalModes, false))
        assertFalse(KernelFanThermalController.hasExpectedOwnership(trips, normalModes, true))
        assertTrue(KernelFanThermalController.hasExpectedOwnership(trips, protectionDisabledModes, true))

        // Non-CPU/GPU zones must remain enabled even when thermal protection is disabled
        val skinDisabled = protectionDisabledModes + ("/sys/class/thermal/thermal_zone61" to "disabled")
        assertFalse(KernelFanThermalController.hasExpectedOwnership(trips, skinDisabled, true))

        // Missing mode fails ownership check
        assertFalse(
            KernelFanThermalController.hasExpectedOwnership(
                trips,
                normalModes - "/sys/class/thermal/thermal_zone53",
                false,
            ),
        )

        // Drifted trip temp fails ownership check
        val driftedTrips = trips.map {
            if (it.zoneType == "skin-therm") it.copy(currentTemp = 45_000) else it
        }
        assertFalse(KernelFanThermalController.hasExpectedOwnership(driftedTrips, normalModes, false))
    }

    @Test
    fun batteryConnectionState_detectsBatteryFullCorrectly() {
        val defaultState = BatteryConnectionState(
            powerConnected = true,
            charging = true,
            level = 80,
        )
        assertFalse(defaultState.batteryFull)

        val statusFull = BatteryConnectionReader.fromExtras(
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            status = BatteryManager.BATTERY_STATUS_FULL,
            level = 99,
            scale = 100,
        )
        assertTrue(statusFull.batteryFull)
        assertTrue(statusFull.powerConnected)
        assertFalse(statusFull.charging)

        val pluggedAt100NotCharging = BatteryConnectionReader.fromExtras(
            plugged = BatteryManager.BATTERY_PLUGGED_USB,
            status = BatteryManager.BATTERY_STATUS_NOT_CHARGING,
            level = 100,
            scale = 100,
        )
        assertTrue(pluggedAt100NotCharging.batteryFull)

        val pluggedAt100StillCharging = BatteryConnectionReader.fromExtras(
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            level = 100,
            scale = 100,
        )
        assertFalse(pluggedAt100StillCharging.batteryFull)
        assertTrue(pluggedAt100StillCharging.charging)

        val unpluggedAt100 = BatteryConnectionReader.fromExtras(
            plugged = 0,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            level = 100,
            scale = 100,
        )
        assertFalse(unpluggedAt100.batteryFull)
        assertFalse(unpluggedAt100.powerConnected)

        val pluggedAt99NotCharging = BatteryConnectionReader.fromExtras(
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            status = BatteryManager.BATTERY_STATUS_NOT_CHARGING,
            level = 99,
            scale = 100,
        )
        assertFalse(pluggedAt99NotCharging.batteryFull)
    }
}
