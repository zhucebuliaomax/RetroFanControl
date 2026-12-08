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
    private var initialized = false
    private var windowOriginMs = 0L
    private var acceptedTempC: Double? = null
    private var rampStartPercent = 0.0
    private var rampTargetPercent = 0.0
    private var rampStartMs = 0L
    private var activeRampRatePercentPerSec = rampUpRatePercentPerSec
    private var curveActive = false

    fun resetImmediate(tempC: Double, percent: Double, nowMs: Long): Double {
        val safePercent = sanitizePercent(percent)
        samples.clear()
        if (tempC.isFinite()) {
            samples.addLast(Sample(nowMs, tempC))
            acceptedTempC = tempC
        } else {
            acceptedTempC = null
        }
        initialized = true
        windowOriginMs = nowMs
        rampStartPercent = safePercent
        rampTargetPercent = safePercent
        rampStartMs = nowMs
        activeRampRatePercentPerSec = rampUpRatePercentPerSec
        curveActive = rampTargetPercent > 0.0
        return rampTargetPercent
    }

    fun update(tempC: Double, nowMs: Long, curve: (Double) -> Double): Double {
        if (!tempC.isFinite()) return currentLevel(nowMs)
        if (!initialized) return resetImmediate(tempC, curve(tempC), nowMs)

        val requiredSamples = minWindowSamples.coerceAtLeast(1)
        val windowMs = filterWindowMs.coerceAtLeast(0L)
        val cutoffMs = if (nowMs < Long.MIN_VALUE + windowMs) Long.MIN_VALUE else nowMs - windowMs
        if (samples.isEmpty() || nowMs >= samples.last().atMs) {
            samples.addLast(Sample(nowMs, tempC))
        } else {
            val ordered = ArrayList<Sample>(samples.size + 1)
            var inserted = false
            for (existing in samples) {
                if (!inserted && nowMs < existing.atMs) {
                    ordered.add(Sample(nowMs, tempC))
                    inserted = true
                }
                ordered.add(existing)
            }
            if (!inserted) ordered.add(Sample(nowMs, tempC))
            samples.clear()
            ordered.forEach(samples::addLast)
        }
        while (samples.size > requiredSamples && samples.first().atMs < cutoffMs) {
            samples.removeFirst()
        }

        val readyToEvaluate =
            samples.size >= requiredSamples && nowMs - windowOriginMs >= windowMs
        if (readyToEvaluate) {
            val median = samples.map { it.tempC }.sorted().let { sorted ->
                val middle = sorted.size / 2
                if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0
                else sorted[middle]
            }
            val rawTarget = curve(median)
            if (rawTarget.isFinite()) {
                val targetAtMedian = rawTarget.coerceIn(0.0, 100.0)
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
            curveActive = target.isFinite() && target > 0.0
        }
    }

    fun currentLevel(nowMs: Long): Double {
        val start = sanitizePercent(rampStartPercent)
        val target = sanitizePercent(rampTargetPercent)
        val delta = target - start
        if (delta == 0.0 || !activeRampRatePercentPerSec.isFinite() || activeRampRatePercentPerSec <= 0.0) {
            return target
        }
        val elapsedSec = (nowMs - rampStartMs).coerceAtLeast(0L) / 1_000.0
        val maxStep = activeRampRatePercentPerSec * elapsedSec
        val level = if (!maxStep.isFinite() || maxStep >= abs(delta)) {
            target
        } else if (delta > 0.0) {
            start + maxStep
        } else {
            start - maxStep
        }
        return sanitizePercent(level)
    }

    fun isRamping(nowMs: Long): Boolean {
        val delta = abs(sanitizePercent(rampTargetPercent) - sanitizePercent(rampStartPercent))
        if (delta == 0.0 || !activeRampRatePercentPerSec.isFinite() || activeRampRatePercentPerSec <= 0.0) {
            return false
        }
        val elapsedSec = (nowMs - rampStartMs).coerceAtLeast(0L) / 1_000.0
        val maxStep = activeRampRatePercentPerSec * elapsedSec
        return maxStep.isFinite() && maxStep < delta
    }

    private fun sanitizePercent(value: Double): Double =
        if (value.isFinite()) value.coerceIn(0.0, 100.0) else 0.0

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
