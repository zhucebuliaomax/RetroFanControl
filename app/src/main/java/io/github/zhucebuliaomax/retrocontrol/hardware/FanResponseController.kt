package io.github.zhucebuliaomax.retrocontrol.hardware

import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import java.util.ArrayDeque
import kotlin.math.abs

/**
 * Filters temperature spikes with an 8-second sliding median window (retaining a
 * minimum sample floor), applies a 4% output deadband with start/stop curve
 * hysteresis, and ramps accepted targets at a fixed rate limit (2%/s up and
 * down by default) for smooth, non-intrusive acoustics. A user-initiated curve
 * change calls [resetImmediate] and deliberately bypasses all smoothing.
 */
class FanResponseController(
    private val filterWindowMs: Long = DEFAULT_FILTER_WINDOW_MS,
    private val outputDeadbandPercent: Double = DEFAULT_OUTPUT_DEADBAND_PERCENT,
    private val rampUpRatePercentPerSec: Double = DEFAULT_RAMP_UP_RATE_PERCENT_PER_SEC,
    private val rampDownRatePercentPerSec: Double = DEFAULT_RAMP_DOWN_RATE_PERCENT_PER_SEC,
    private val hysteresisC: Double = DEFAULT_HYSTERESIS_C,
    private val minWindowSamples: Int = DEFAULT_MIN_WINDOW_SAMPLES,
) {
    private data class Sample(val atMs: Long, val tempC: Double)

    private val samples = ArrayDeque<Sample>()
    private var windowOriginMs = 0L
    private var acceptedTempC: Double? = null
    private var rampStartPercent = 0.0
    private var rampTargetPercent = 0.0
    private var rampStartMs = 0L
    private var activeRampRatePercentPerSec = rampUpRatePercentPerSec
    private var curveActive = false

    fun resetImmediate(tempC: Double, percent: Double, nowMs: Long): Double {
        samples.clear()
        samples.addLast(Sample(nowMs, tempC))
        windowOriginMs = nowMs
        acceptedTempC = tempC
        rampStartPercent = percent.coerceIn(0.0, 100.0)
        rampTargetPercent = rampStartPercent
        rampStartMs = nowMs
        activeRampRatePercentPerSec = rampUpRatePercentPerSec
        curveActive = rampTargetPercent > 0.0
        return rampTargetPercent
    }

    fun update(tempC: Double, nowMs: Long, curve: (Double) -> Double): Double {
        if (acceptedTempC == null) return resetImmediate(tempC, curve(tempC), nowMs)

        val requiredSamples = minWindowSamples.coerceAtLeast(1)
        samples.addLast(Sample(nowMs, tempC))
        val cutoffMs = nowMs - filterWindowMs
        while (samples.size > requiredSamples && samples.first().atMs < cutoffMs) {
            samples.removeFirst()
        }

        val readyToEvaluate =
            samples.size >= requiredSamples && nowMs - windowOriginMs >= filterWindowMs
        if (readyToEvaluate) {
            val median = samples.map { it.tempC }.sorted().let { sorted ->
                val middle = sorted.size / 2
                if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0
                else sorted[middle]
            }
            val targetAtMedian = curve(median).coerceIn(0.0, 100.0)
            val crossesZeroBoundary = (targetAtMedian == 0.0) != (rampTargetPercent == 0.0)
            if (crossesZeroBoundary || abs(targetAtMedian - rampTargetPercent) >= outputDeadbandPercent) {
                val current = currentLevel(nowMs)
                acceptedTempC = median
                rampStartPercent = current
                rampTargetPercent = targetAtMedian
                rampStartMs = nowMs
                activeRampRatePercentPerSec =
                    if (targetAtMedian >= current) rampUpRatePercentPerSec else rampDownRatePercentPerSec
            }
        }
        return currentLevel(nowMs)
    }

    fun update(
        tempC: Double,
        nowMs: Long,
        points: List<FanCurvePoint>,
    ): Double = update(tempC, nowMs) { evaluatedTemp ->
        FanCurveSerializer.interpolateWithHysteresis(
            tempC = evaluatedTemp,
            points = points,
            currentlyActive = curveActive,
            hysteresisC = hysteresisC,
        ).also { target ->
            curveActive = target > 0.0
        }
    }

    fun currentLevel(nowMs: Long): Double {
        val delta = rampTargetPercent - rampStartPercent
        if (delta == 0.0 || activeRampRatePercentPerSec <= 0.0) return rampTargetPercent
        val elapsedSec = (nowMs - rampStartMs).coerceAtLeast(0L) / 1_000.0
        val maxStep = activeRampRatePercentPerSec * elapsedSec
        return if (maxStep >= abs(delta)) {
            rampTargetPercent
        } else if (delta > 0.0) {
            rampStartPercent + maxStep
        } else {
            rampStartPercent - maxStep
        }
    }

    fun isRamping(nowMs: Long): Boolean {
        val delta = abs(rampTargetPercent - rampStartPercent)
        if (delta == 0.0 || activeRampRatePercentPerSec <= 0.0) return false
        val elapsedSec = (nowMs - rampStartMs).coerceAtLeast(0L) / 1_000.0
        return activeRampRatePercentPerSec * elapsedSec < delta
    }

    companion object {
        const val DEFAULT_FILTER_WINDOW_MS = 8_000L
        const val DEFAULT_OUTPUT_DEADBAND_PERCENT = 4.0
        const val DEFAULT_RAMP_UP_RATE_PERCENT_PER_SEC = 2.0
        const val DEFAULT_RAMP_DOWN_RATE_PERCENT_PER_SEC = 2.0
        const val DEFAULT_HYSTERESIS_C = 4.0
        const val DEFAULT_MIN_WINDOW_SAMPLES = 3

        const val USB_FILTER_WINDOW_MS = 5_000L
        const val USB_RAMP_UP_RATE_PERCENT_PER_SEC = 4.0
        const val USB_RAMP_DOWN_RATE_PERCENT_PER_SEC = 2.0

        fun forUsbThermal(): FanResponseController = FanResponseController(
            filterWindowMs = USB_FILTER_WINDOW_MS,
            outputDeadbandPercent = DEFAULT_OUTPUT_DEADBAND_PERCENT,
            rampUpRatePercentPerSec = USB_RAMP_UP_RATE_PERCENT_PER_SEC,
            rampDownRatePercentPerSec = USB_RAMP_DOWN_RATE_PERCENT_PER_SEC,
            hysteresisC = DEFAULT_HYSTERESIS_C,
            minWindowSamples = DEFAULT_MIN_WINDOW_SAMPLES,
        )
    }
}
