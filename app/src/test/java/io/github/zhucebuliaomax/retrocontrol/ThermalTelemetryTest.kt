package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.hardware.SocThermalMode
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalKind
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalReading
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSensorReader
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThermalTelemetryTest {
    @Test
    fun thermalSnapshot_selectsUsbThermEvenWhenUsbAppearsEarlier() {
        val usbHotspotZone = ThermalReading("thermal_zone14", "usb", ThermalKind.USB, 52.0)
        val usbThermZone = ThermalReading("thermal_zone53", "usb-therm", ThermalKind.USB, 41.5)
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 48.0),
                usbHotspotZone,
                usbThermZone,
            )
        )

        assertEquals(listOf(usbHotspotZone, usbThermZone), snapshot.usbReadings)
        assertEquals(usbThermZone, snapshot.usb)
        assertEquals(usbHotspotZone, snapshot.usbHotspot)
    }

    @Test
    fun thermalSnapshot_usbFallsBackToUsbPrefixAndTracksUsbHotspot() {
        val plainUsb = ThermalReading("thermal_zone14", "usb", ThermalKind.USB, 51.0)
        val usbConn = ThermalReading("thermal_zone30", "usb-conn", ThermalKind.USB, 42.0)
        val usbPort = ThermalReading("thermal_zone31", "usb-port", ThermalKind.USB, 43.0)
        val snapshot = ThermalSnapshot(listOf(plainUsb, usbConn, usbPort))

        assertEquals(usbConn, snapshot.usb)
        assertEquals(plainUsb, snapshot.usbHotspot)
    }

    @Test
    fun thermalSnapshot_usbHotspotFallsBackToOtherUsbZoneWhenNoPlainUsbExists() {
        val usbTherm = ThermalReading("thermal_zone20", "usb-therm", ThermalKind.USB, 39.0)
        val usbConn = ThermalReading("thermal_zone21", "usb-conn", ThermalKind.USB, 44.0)
        val snapshot = ThermalSnapshot(listOf(usbConn, usbTherm))

        assertEquals(usbTherm, snapshot.usb)
        assertEquals(usbConn, snapshot.usbHotspot)
    }

    @Test
    fun thermalSnapshot_usbFallsBackToArbitraryZoneWithNullHotspotWhenOnlyOneUsbZone() {
        val singleUsb = ThermalReading("thermal_zone14", "typec_therm", ThermalKind.USB, 46.0)
        val snapshot = ThermalSnapshot(listOf(singleUsb))

        assertEquals(listOf(singleUsb), snapshot.usbReadings)
        assertEquals(singleUsb, snapshot.usb)
        assertNull(snapshot.usbHotspot)
    }

    @Test
    fun thermalSnapshot_usbAndHotspotAreNullWhenNoUsbReadingsPresent() {
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone2", "battery", ThermalKind.BATTERY, 34.0),
            )
        )

        assertEquals(emptyList<ThermalReading>(), snapshot.usbReadings)
        assertNull(snapshot.usb)
        assertNull(snapshot.usbHotspot)
    }

    @Test
    fun selectUsbReadingAndType_followConsistentPriority() {
        val arbitrary = ThermalReading("thermal_zone10", "usb", ThermalKind.USB, 50.0)
        val prefixed = ThermalReading("thermal_zone11", "USB-conn", ThermalKind.USB, 44.0)
        val primary = ThermalReading("thermal_zone12", "USB-Therm", ThermalKind.USB, 40.0)

        assertEquals(primary, ThermalSensorReader.selectUsbReading(listOf(arbitrary, prefixed, primary)))
        assertEquals(prefixed, ThermalSensorReader.selectUsbReading(listOf(arbitrary, prefixed)))
        assertEquals(arbitrary, ThermalSensorReader.selectUsbReading(listOf(arbitrary)))
        assertNull(ThermalSensorReader.selectUsbReading(emptyList()))

        assertEquals("usb-therm", ThermalSensorReader.selectUsbType(listOf("usb", "usb-conn", " USB-Therm ")))
        assertEquals("usb-conn", ThermalSensorReader.selectUsbType(listOf("usb", "USB-Conn")))
        assertEquals("usb", ThermalSensorReader.selectUsbType(listOf("usb")))
        assertNull(ThermalSensorReader.selectUsbType(emptyList()))
    }

    @Test
    fun controlTemp_multiSensorCpuUsesAverageByDefaultAndPreservesHotspotMode() {
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-prime-0", ThermalKind.CPU, 85.0),
                ThermalReading("thermal_zone2", "cpu-gold-0", ThermalKind.CPU, 83.0),
                ThermalReading("thermal_zone3", "cpu-silver-0", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone4", "cpu-silver-1", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone5", "cpu-silver-2", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone6", "cpu-silver-3", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone7", "cpu-little-0", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone8", "cpu-little-1", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone9", "gpuss-0", ThermalKind.GPU, 60.0),
                ThermalReading("thermal_zone10", "gpuss-1", ThermalKind.GPU, 62.0),
            )
        )

        assertEquals(84.0, snapshot.cpuSummary.hotspotAverageC, 0.001)
        assertEquals(54.75, snapshot.cpuSummary.averageC, 0.001)
        assertEquals(85.0, snapshot.cpuSummary.maxC, 0.001)
        assertEquals(61.0, snapshot.gpuSummary.hotspotAverageC, 0.001)
        assertEquals(61.0, snapshot.gpuSummary.averageC, 0.001)

        assertEquals(61.0, snapshot.controlTempC, 0.001)
        assertEquals(84.0, snapshot.controlTempC(SocThermalMode.HOTSPOT), 0.001)
        assertEquals(61.0, snapshot.controlTempC(SocThermalMode.AVERAGE), 0.001)
    }

    @Test
    fun controlTemp_singleHotPrimeCoreUsesAllCoreAverageByDefault() {
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-prime", ThermalKind.CPU, 85.0),
                ThermalReading("thermal_zone2", "cpu-1", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone3", "cpu-2", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone4", "cpu-3", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone5", "cpu-4", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone6", "cpu-5", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone7", "cpu-6", ThermalKind.CPU, 45.0),
                ThermalReading("thermal_zone8", "cpu-7", ThermalKind.CPU, 45.0),
            )
        )

        assertEquals(65.0, snapshot.cpuSummary.hotspotAverageC, 0.001)
        assertEquals(50.0, snapshot.cpuSummary.averageC, 0.001)
        assertEquals(50.0, snapshot.controlTempC, 0.001)
        assertEquals(65.0, snapshot.controlTempC(SocThermalMode.HOTSPOT), 0.001)
        assertEquals(50.0, snapshot.controlTempC(SocThermalMode.AVERAGE), 0.001)
    }

    @Test
    fun controlTemp_twoSensorComponentsMatchAverageInBothModes() {
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 40.0),
                ThermalReading("thermal_zone2", "cpu-1", ThermalKind.CPU, 50.0),
                ThermalReading("thermal_zone3", "gpu-0", ThermalKind.GPU, 51.0),
                ThermalReading("thermal_zone4", "gpu-1", ThermalKind.GPU, 55.0),
            )
        )

        assertEquals(snapshot.cpuSummary.averageC, snapshot.cpuSummary.hotspotAverageC, 0.001)
        assertEquals(snapshot.gpuSummary.averageC, snapshot.gpuSummary.hotspotAverageC, 0.001)
        assertEquals(53.0, snapshot.controlTempC, 0.001)
        assertEquals(53.0, snapshot.controlTempC(SocThermalMode.AVERAGE), 0.001)
    }

    @Test
    fun controlTemp_usesGpuAverageByDefaultWhenHotterThanCpuAverage() {
        val snapshot = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 65.0),
                ThermalReading("thermal_zone2", "cpu-1", ThermalKind.CPU, 63.0),
                ThermalReading("thermal_zone3", "cpu-2", ThermalKind.CPU, 60.0),
                ThermalReading("thermal_zone4", "cpu-3", ThermalKind.CPU, 60.0),
                ThermalReading("thermal_zone5", "gpu-0", ThermalKind.GPU, 78.0),
                ThermalReading("thermal_zone6", "gpu-1", ThermalKind.GPU, 76.0),
                ThermalReading("thermal_zone7", "gpu-2", ThermalKind.GPU, 50.0),
                ThermalReading("thermal_zone8", "gpu-3", ThermalKind.GPU, 50.0),
            )
        )

        assertEquals(77.0, snapshot.gpuSummary.hotspotAverageC, 0.001)
        assertEquals(64.0, snapshot.cpuSummary.hotspotAverageC, 0.001)
        assertEquals(63.5, snapshot.controlTempC, 0.001)
        assertEquals(77.0, snapshot.controlTempC(SocThermalMode.HOTSPOT), 0.001)
        assertEquals(63.5, snapshot.controlTempC(SocThermalMode.AVERAGE), 0.001)
    }

    @Test
    fun controlTemp_handlesEmptyAndSingleSensorSnapshots() {
        val empty = ThermalSnapshot()
        assertEquals(0, empty.cpuSummary.count)
        assertEquals(0.0, empty.cpuSummary.averageC, 0.001)
        assertEquals(0.0, empty.cpuSummary.hotspotAverageC, 0.001)
        assertEquals(0.0, empty.controlTempC, 0.001)
        assertEquals(0.0, empty.controlTempC(SocThermalMode.HOTSPOT), 0.001)
        assertEquals(0.0, empty.controlTempC(SocThermalMode.AVERAGE), 0.001)

        val singleCpu = ThermalSnapshot(
            listOf(ThermalReading("thermal_zone1", "cpu-0", ThermalKind.CPU, 67.5))
        )
        assertEquals(67.5, singleCpu.cpuSummary.hotspotAverageC, 0.001)
        assertEquals(67.5, singleCpu.cpuSummary.averageC, 0.001)
        assertEquals(67.5, singleCpu.controlTempC, 0.001)
        assertEquals(67.5, singleCpu.controlTempC(SocThermalMode.AVERAGE), 0.001)

        val singleGpu = ThermalSnapshot(
            listOf(ThermalReading("thermal_zone2", "gpu-0", ThermalKind.GPU, 71.0))
        )
        assertEquals(71.0, singleGpu.gpuSummary.hotspotAverageC, 0.001)
        assertEquals(71.0, singleGpu.controlTempC, 0.001)
        assertEquals(71.0, singleGpu.controlTempC(SocThermalMode.AVERAGE), 0.001)

        val nonSocOnly = ThermalSnapshot(
            listOf(
                ThermalReading("thermal_zone3", "ddr", ThermalKind.DDR, 55.0),
                ThermalReading("thermal_zone4", "battery", ThermalKind.BATTERY, 38.0),
                ThermalReading("thermal_zone5", "usb-therm", ThermalKind.USB, 45.0),
            )
        )
        assertEquals(0.0, nonSocOnly.controlTempC, 0.001)
        assertEquals(0.0, nonSocOnly.controlTempC(SocThermalMode.AVERAGE), 0.001)
    }
}
