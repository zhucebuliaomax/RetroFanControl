package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.BundledDefaultConfig
import io.github.zhucebuliaomax.retrocontrol.data.ChargeSpeedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.UsbThermalFanControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbThermalSettingsTest {
    @Test
    fun usbThermalDefaultCurve_matchesCalibratedPointsAndInterpolation() {
        val expected = listOf(
            FanCurvePoint(48, 20),
            FanCurvePoint(55, 40),
            FanCurvePoint(62, 65),
            FanCurvePoint(70, 100),
        )
        assertEquals(expected, UsbThermalFanControl.factoryPoints)
        assertEquals(expected, UsbThermalFanControl.initialPoints)

        val points = UsbThermalFanControl.factoryPoints
        assertEquals(0.0, FanCurveSerializer.interpolate(47.0, points), 0.001)
        assertEquals(20.0, FanCurveSerializer.interpolate(48.0, points), 0.001)
        assertEquals(30.0, FanCurveSerializer.interpolate(51.5, points), 0.001)
        assertEquals(40.0, FanCurveSerializer.interpolate(55.0, points), 0.001)
        assertEquals(52.5, FanCurveSerializer.interpolate(58.5, points), 0.001)
        assertEquals(65.0, FanCurveSerializer.interpolate(62.0, points), 0.001)
        assertEquals(82.5, FanCurveSerializer.interpolate(66.0, points), 0.001)
        assertEquals(100.0, FanCurveSerializer.interpolate(70.0, points), 0.001)
        assertEquals(100.0, FanCurveSerializer.interpolate(75.0, points), 0.001)
    }

    @Test
    fun usbThermalSlowCharge_bundledDefaultIsFalse() {
        assertFalse(BundledDefaultConfig.settingBoolean("usbThermalSlowChargeEnabled"))
        assertEquals("usb_thermal_slow_charge_enabled", Prefs.USB_THERMAL_SLOW_CHARGE_ENABLED)
    }

    @Test
    fun usbSlowChargeThresholds_haveValidHysteresis() {
        assertEquals(55.0, ChargeSpeedPreferences.USB_SLOW_CHARGE_TRIGGER_TEMP_C, 0.001)
        assertEquals(48.0, ChargeSpeedPreferences.USB_SLOW_CHARGE_RELEASE_TEMP_C, 0.001)
        assertTrue(
            ChargeSpeedPreferences.USB_SLOW_CHARGE_TRIGGER_TEMP_C >
                ChargeSpeedPreferences.USB_SLOW_CHARGE_RELEASE_TEMP_C
        )
    }
}
