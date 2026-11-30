package com.mmax.retrocontrol.hardware

import com.mmax.retrocontrol.data.FanCurvePoint
import com.mmax.retrocontrol.data.FanCurveSerializer
import java.util.ArrayDeque
import kotlin.math.abs

/**
 * Filters temperature spikes with a sliding time window, applies an
 * output-based deadband with optional start/stop curve hysteresis, and ramps
 * accepted curve targets asymmetrically (faster ramp-up, smoother ramp-down).
 * A user-initiated curve change calls [resetImmediate] and deliberately
 * bypasses all smoothing.
 */
class FanResponseController(
    private val filterWindowMs: Long = 3_000L,
    private val outputDeadbandPercent: Double = 3.0,
    private val rampDurationMs: Long = 5_000L,
    private val rampUpDurationMs: Long = 2_000L,
    private val hysteresisC: Double = 4.0,
) {
    private data class Sample(val atMs: Long, val tempC: Double)

    private val samples = ArrayDeque<Sample>()
    private var windowOriginMs = 0L
    private var acceptedTempC: Double? = null
    private var rampStartPercent = 0.0
    private var rampTargetPercent = 0.0
    private var rampStartMs = 0L
    private var activeRampDurationMs = rampDurationMs
    private var curveActive = false

    fun resetImmediate(tempC: Double, percent: Double, nowMs: Long): Double {
        samples.clear()
        samples.addLast(Sample(nowMs, tempC))
        windowOriginMs = nowMs
        acceptedTempC = tempC
        rampStartPercent = percent.coerceIn(0.0, 100.0)
        rampTargetPercent = rampStartPercent
        rampStartMs = nowMs
        activeRampDurationMs = rampDurationMs
        curveActive = rampTargetPercent > 0.0
        return rampTargetPercent
    }

    fun update(tempC: Double, nowMs: Long, curve: (Double) -> Double): Double {
        if (acceptedTempC == null) return resetImmediate(tempC, curve(tempC), nowMs)

        samples.addLast(Sample(nowMs, tempC))
        val cutoffMs = nowMs - filterWindowMs
        while (samples.size > 1 && samples.first().atMs < cutoffMs) {
            samples.removeFirst()
        }

        val readyToEvaluate = samples.size >= 3 || nowMs - windowOriginMs >= filterWindowMs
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
                activeRampDurationMs = if (targetAtMedian > current) rampUpDurationMs else rampDurationMs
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
        if (activeRampDurationMs <= 0L) return rampTargetPercent
        val progress = ((nowMs - rampStartMs).toDouble() / activeRampDurationMs).coerceIn(0.0, 1.0)
        return rampStartPercent + (rampTargetPercent - rampStartPercent) * progress
    }

    fun isRamping(nowMs: Long): Boolean =
        rampStartPercent != rampTargetPercent &&
            activeRampDurationMs > 0L &&
            nowMs - rampStartMs < activeRampDurationMs
}
