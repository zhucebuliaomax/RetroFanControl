package io.github.zhucebuliaomax.retrocontrol.data

object Prefs {
    val DEFAULT_OVERLAY_X = BundledDefaultConfig.settingInt("overlayX")
    val DEFAULT_OVERLAY_Y = BundledDefaultConfig.settingInt("overlayY")

    const val FILE = "retro_control"
    const val KERNEL_FAN_TRIP_ORIGINAL_PREFIX = "kernel_fan_trip_original_v1_"

    /** "OFF" or an active profile id. Kept under the legacy key for migration compatibility. */
    const val FAN_MODE = "fan_mode"
    const val LAST_FAN_CURVE = "last_fan_curve"
    const val FAN_CURVE_CATALOG = "fan_curve_catalog_v2"
    const val PRESET_CATALOG = "control_preset_catalog_v1"
    const val SELECTED_PRESET = "selected_control_preset"
    const val SELECTED_GAME_PROFILE = "selected_game_profile"
    const val SELECTED_NON_GAME_PROFILE = "selected_non_game_profile"
    const val FAN_SELECTION_SOURCE = "fan_selection_source"
    const val FAN_SELECTION_CURVE = "fan_selection_curve"
    const val FAN_TILE_ENABLED = "fan_tile_enabled"
    const val APP_PROFILE_CATALOG = "app_profile_catalog_v1"
    const val JOYSTICK_PROFILE_CATALOG = "joystick_profile_catalog_v1"
    const val BUTTON_LAYOUT_PROFILE_CATALOG = "button_layout_profile_catalog_v1"
    const val BUTTON_LAYOUT_TILE_PROFILE = "button_layout_tile_profile"
    const val JOYSTICK_SELECTION_SOURCE = "joystick_selection_source"
    const val JOYSTICK_SELECTION_PROFILE = "joystick_selection_profile"
    const val JOYSTICK_TILE_ENABLED = "joystick_tile_enabled"
    const val AMBILIGHT_TILE_ENABLED = "ambilight_tile_enabled"
    const val AMBILIGHT_BRIGHTNESS = "ambilight_brightness"
    const val AMBILIGHT_LEFT_STICK_LAYOUT = "ambilight_left_stick_layout"
    const val PERFORMANCE_PROFILE_CATALOG = "performance_profile_catalog_v1"
    const val PERFORMANCE_TILE_PROFILE = "performance_tile_profile"
    const val LAST_APPLIED_PERFORMANCE_PROFILE = "last_applied_performance_profile"
    const val CURRENT_FOREGROUND_APP = "current_foreground_app"
    const val SLOW_CHARGING_ENABLED = "slow_charging_enabled"

    // Version 1 migration keys.
    const val FAN_CURVE_QUIET = "fan_curve_quiet"
    const val FAN_CURVE_NORMAL = "fan_curve_normal"
    const val FAN_CURVE_PERFORMANCE = "fan_curve_performance"
    const val FAN_CURVE_CUSTOM = "fan_curve_custom"
    const val LEGACY_FAN_CURVE_CUSTOM = "fan_curve_points"

    const val OVERLAY_ENABLED = "overlay_enabled"
    const val OVERLAY_X = "overlay_x"
    const val OVERLAY_Y = "overlay_y"
    const val OVERLAY_DISPLAY_MODE = "overlay_display_mode"
    const val AUTO_START_ENABLED = "auto_start_enabled"
    const val PROFILE_SWITCH_TOASTS_ENABLED =
        "profile_switch_notifications_enabled"
    const val USB_THERMAL_CONTROL_ENABLED = "usb_thermal_control_enabled"
    const val USB_THERMAL_FAN_CURVE = "usb_thermal_fan_curve"
    const val USB_THERMAL_FAN_CURVE_DEFAULT = "usb_thermal_fan_curve_default"
    const val USB_THERMAL_SLOW_CHARGE_ENABLED = "usb_thermal_slow_charge_enabled"
    const val THERMAL_PROTECTION_DISABLED = "thermal_protection_disabled"
    const val ROOT_NOTICE_ACKNOWLEDGED = "root_notice_acknowledged"
    const val FIRST_LAUNCH_ACCESS_SHOWN = "first_launch_access_shown"

    const val RP6_TWEAKS_CACHED = "rp6_tweaks_cached_v1"
    const val RP6_TWEAKS_SENSOR_AVAILABLE = "rp6_tweaks_sensor_available"
    const val RP6_TWEAKS_SENSOR_ENABLED = "rp6_tweaks_sensor_enabled"
    const val RP6_TWEAKS_SENSOR_BOOT_BASELINE = "rp6_tweaks_sensor_boot_baseline"
    const val RP6_TWEAKS_LAUNCHER_AVAILABLE = "rp6_tweaks_launcher_available"
    const val RP6_TWEAKS_LAUNCHER_ENABLED = "rp6_tweaks_launcher_enabled"
    const val RP6_TWEAKS_ICON_MASK_ENABLED = "rp6_tweaks_icon_mask_enabled"
    const val RP6_TWEAKS_ICON_MASK_SHAPE = "rp6_tweaks_icon_mask_shape"
    const val RP6_TWEAKS_ICON_MASK_LOADED = "rp6_tweaks_icon_mask_loaded"
    const val RP6_TWEAKS_ICON_MASK_ANY_MOUNTED = "rp6_tweaks_icon_mask_any_mounted"
    const val RP6_TWEAKS_BOOT_COUNT = "rp6_tweaks_boot_count"
    const val RP6_TWEAKS_SENSOR_REBOOT_REQUIRED = "rp6_tweaks_sensor_reboot_required"
    const val RP6_TWEAKS_ICON_MASK_REBOOT_REQUIRED = "rp6_tweaks_icon_mask_reboot_required"

    fun isKernelFanTripBackup(key: String): Boolean =
        key.startsWith(KERNEL_FAN_TRIP_ORIGINAL_PREFIX)
}
