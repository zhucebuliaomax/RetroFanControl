package io.github.zhucebuliaomax.retrocontrol.hardware

import io.github.zhucebuliaomax.retrocontrol.data.ChargeSpeedPreferences

/** Active fan control mode derived from application and USB curve eligibility. */
enum class ActiveFanSource { APPLICATION, USB, BOTH, NONE }

/** Eligibility of each independent fan curve path for the current device state. */
data class ActiveFanSources(
    val applicationActive: Boolean,
    val usbActive: Boolean,
) {
    val anyActive: Boolean get() = applicationActive || usbActive

    fun toSource(): ActiveFanSource = when {
        applicationActive && usbActive -> ActiveFanSource.BOTH
        applicationActive -> ActiveFanSource.APPLICATION
        usbActive -> ActiveFanSource.USB
        else -> ActiveFanSource.NONE
    }
}

/** Pure runtime decisions shared by the service and unit tests. */
object FanRuntimePolicy {
    const val SCREEN_OFF_SETTLE_DELAY_MS = 5_000L
    const val OVERLAY_SAMPLE_INTERVAL_MS = 500L
    const val NORMAL_SAMPLE_INTERVAL_MS = 1_000L
    const val BELOW_START_SAMPLE_INTERVAL_MS = 3_000L
    const val USB_SAMPLE_INTERVAL_MS = 2_000L
    const val SCREEN_OFF_CHARGING_SAMPLE_INTERVAL_MS = NORMAL_SAMPLE_INTERVAL_MS
    const val SCREEN_OFF_FULL_COOL_USB_INTERVAL_MS = 8_000L
    const val OWNERSHIP_VERIFY_INTERVAL_MS = 60_000L
    const val OVERLAY_RESPONSE_INTERVAL_MS = 300L
    const val NORMAL_RESPONSE_INTERVAL_MS = 500L
    const val BELOW_START_MARGIN_C = 5.0

    fun resolveActiveSources(
        applicationCurveEnabled: Boolean,
        applicationSuspendedForScreenOff: Boolean,
        usbCurveEnabled: Boolean,
        externalPowerConnected: Boolean,
    ): ActiveFanSources = ActiveFanSources(
        applicationActive = applicationCurveEnabled && !applicationSuspendedForScreenOff,
        usbActive = usbCurveEnabled && externalPowerConnected,
    )

    fun selectSource(
        applicationCurveEnabled: Boolean,
        applicationSuspendedForScreenOff: Boolean,
        usbCurveEnabled: Boolean,
        externalPowerConnected: Boolean,
    ): ActiveFanSource = resolveActiveSources(
        applicationCurveEnabled = applicationCurveEnabled,
        applicationSuspendedForScreenOff = applicationSuspendedForScreenOff,
        usbCurveEnabled = usbCurveEnabled,
        externalPowerConnected = externalPowerConnected,
    ).toSource()

    fun combineOutputs(
        applicationPercent: Double?,
        usbPercent: Double?,
    ): Double = maxOf(
        applicationPercent?.takeIf { it.isFinite() } ?: 0.0,
        usbPercent?.takeIf { it.isFinite() } ?: 0.0,
    ).coerceIn(0.0, 100.0)

    fun applicationSampleIntervalMs(
        overlayVisible: Boolean,
        belowApplicationStart: Boolean,
    ): Long = when {
        overlayVisible -> OVERLAY_SAMPLE_INTERVAL_MS
        belowApplicationStart -> BELOW_START_SAMPLE_INTERVAL_MS
        else -> NORMAL_SAMPLE_INTERVAL_MS
    }

    fun usbSampleIntervalMs(
        screenOffSettled: Boolean,
        batteryFull: Boolean = false,
        belowUsbStart: Boolean = false,
    ): Long = when {
        screenOffSettled && batteryFull && belowUsbStart -> SCREEN_OFF_FULL_COOL_USB_INTERVAL_MS
        screenOffSettled -> SCREEN_OFF_CHARGING_SAMPLE_INTERVAL_MS
        else -> USB_SAMPLE_INTERVAL_MS
    }

    fun sampleIntervalMs(
        source: ActiveFanSource,
        overlayVisible: Boolean,
        belowApplicationStart: Boolean,
        screenOffSettled: Boolean = false,
        batteryFull: Boolean = false,
        belowUsbStart: Boolean = false,
    ): Long = when (source) {
        ActiveFanSource.APPLICATION ->
            applicationSampleIntervalMs(overlayVisible, belowApplicationStart)
        ActiveFanSource.USB ->
            usbSampleIntervalMs(screenOffSettled, batteryFull, belowUsbStart)
        ActiveFanSource.BOTH -> minOf(
            applicationSampleIntervalMs(overlayVisible, belowApplicationStart),
            usbSampleIntervalMs(screenOffSettled, batteryFull, belowUsbStart),
        )
        ActiveFanSource.NONE -> Long.MAX_VALUE
    }

    fun resolveUsbSlowChargeOverride(
        featureEnabled: Boolean,
        externalPowerConnected: Boolean,
        usbTempC: Double?,
        currentlyOverridden: Boolean,
        triggerTempC: Double = ChargeSpeedPreferences.USB_SLOW_CHARGE_TRIGGER_TEMP_C,
        releaseTempC: Double = ChargeSpeedPreferences.USB_SLOW_CHARGE_RELEASE_TEMP_C,
    ): Boolean {
        if (!featureEnabled || !externalPowerConnected) return false
        val temp = usbTempC?.takeIf { it.isFinite() && it > 0.0 } ?: return currentlyOverridden
        return when {
            temp >= triggerTempC -> true
            temp <= releaseTempC -> false
            else -> currentlyOverridden
        }
    }

    fun effectiveSlowChargingEnabled(
        userSlowChargingEnabled: Boolean,
        usbThermalSlowChargeOverride: Boolean,
    ): Boolean = userSlowChargingEnabled || usbThermalSlowChargeOverride

    fun shouldSuspendAllSampling(
        screenOffSettled: Boolean,
        externalPowerConnected: Boolean,
    ): Boolean = screenOffSettled && !externalPowerConnected

    fun shouldSamplePresentation(screenOffSettled: Boolean): Boolean = !screenOffSettled

    fun shouldSampleFrequency(
        applicationSuspendedForScreenOff: Boolean,
        overlayVisible: Boolean,
    ): Boolean = shouldSamplePresentation(applicationSuspendedForScreenOff) && overlayVisible

    fun screenOffGraceElapsed(screenOffStartedAtMs: Long?, nowMs: Long): Boolean =
        screenOffStartedAtMs != null &&
            nowMs - screenOffStartedAtMs >= SCREEN_OFF_SETTLE_DELAY_MS

    fun responseIntervalMs(overlayVisible: Boolean): Long =
        if (overlayVisible) OVERLAY_RESPONSE_INTERVAL_MS else NORMAL_RESPONSE_INTERVAL_MS

    fun isSafelyBelowStart(controlTempC: Double, firstPointTempC: Int?): Boolean =
        firstPointTempC != null &&
            controlTempC > 0.0 &&
            controlTempC <= firstPointTempC - BELOW_START_MARGIN_C
}

/** Keeps the last verified output during a short sensor outage, then returns control to the kernel. */
internal class FanSensorHealth {
    private var missingSinceMs: Long? = null
    val missing: Boolean get() = missingSinceMs != null

    fun observe(temperature: Double, nowMs: Long): Boolean {
        if (temperature.isFinite() && temperature > 0.0) {
            reset()
            return true
        }
        if (!missing) missingSinceMs = nowMs
        return false
    }

    fun shouldHandBack(nowMs: Long): Boolean =
        missingSinceMs?.let { nowMs - it >= 5_000L } == true

    fun reset() { missingSinceMs = null }
}
