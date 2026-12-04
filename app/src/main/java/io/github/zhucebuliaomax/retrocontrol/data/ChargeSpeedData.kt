package io.github.zhucebuliaomax.retrocontrol.data

import android.content.SharedPreferences
import androidx.core.content.edit

object ChargeSpeedPreferences {
    const val USB_SLOW_CHARGE_TRIGGER_TEMP_C = 55.0
    const val USB_SLOW_CHARGE_RELEASE_TEMP_C = 48.0

    fun isSlowChargingEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(Prefs.SLOW_CHARGING_ENABLED, false)

    fun setSlowChargingEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit { putBoolean(Prefs.SLOW_CHARGING_ENABLED, enabled) }
    }

    fun isUsbThermalSlowChargeEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(
            Prefs.USB_THERMAL_SLOW_CHARGE_ENABLED,
            BundledDefaultConfig.settingBoolean("usbThermalSlowChargeEnabled"),
        )

    fun setUsbThermalSlowChargeEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit { putBoolean(Prefs.USB_THERMAL_SLOW_CHARGE_ENABLED, enabled) }
    }
}
