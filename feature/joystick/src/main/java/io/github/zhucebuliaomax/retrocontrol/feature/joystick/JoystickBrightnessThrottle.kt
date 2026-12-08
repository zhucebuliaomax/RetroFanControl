package io.github.zhucebuliaomax.retrocontrol.feature.joystick

/**
 * Gates joystick brightness updates so hardware writes only occur outside a minimum safe interval.
 *
 * Updates arriving inside the interval are collapsed to the latest requested value and dispatched
 * once the interval elapses, ensuring smooth UI dragging without queuing stale LED writes.
 */
class JoystickBrightnessThrottle(
    initialBrightness: Int,
    val minIntervalMs: Long = DEFAULT_SAFE_INTERVAL_MS,
) {
    init {
        require(minIntervalMs >= 0L) { "minIntervalMs must be non-negative" }
    }

    sealed interface Decision {
        data object None : Decision
        data class EmitNow(val brightness: Int) : Decision
        data class Defer(val delayMs: Long) : Decision
    }

    private var hasEmitted: Boolean = false
    private var lastEmittedAtMs: Long = 0L
    private var lastEmittedBrightness: Int = initialBrightness.coerceIn(0, 255)
    private var pendingBrightness: Int? = null

    val hasPending: Boolean
        get() = pendingBrightness != null && pendingBrightness != lastEmittedBrightness

    fun onTargetChanged(brightness: Int, nowMs: Long): Decision {
        val target = brightness.coerceIn(0, 255)
        if (target == lastEmittedBrightness) {
            pendingBrightness = null
            return Decision.None
        }
        val remainingMs = remainingCooldownMs(nowMs)
        return if (remainingMs == 0L) {
            emit(target, nowMs)
        } else {
            pendingBrightness = target
            Decision.Defer(remainingMs)
        }
    }

    fun onIntervalElapsed(nowMs: Long): Decision {
        val target = pendingBrightness ?: return Decision.None
        if (target == lastEmittedBrightness) {
            pendingBrightness = null
            return Decision.None
        }
        val remainingMs = remainingCooldownMs(nowMs)
        return if (remainingMs == 0L) {
            emit(target, nowMs)
        } else {
            Decision.Defer(remainingMs)
        }
    }

    fun flushPending(nowMs: Long): Int? {
        val target = pendingBrightness?.takeIf { it != lastEmittedBrightness } ?: return null
        hasEmitted = true
        lastEmittedAtMs = nowMs
        lastEmittedBrightness = target
        pendingBrightness = null
        return target
    }

    fun syncExternal(brightness: Int) {
        lastEmittedBrightness = brightness.coerceIn(0, 255)
        if (pendingBrightness == lastEmittedBrightness) {
            pendingBrightness = null
        }
    }

    private fun remainingCooldownMs(nowMs: Long): Long {
        if (!hasEmitted || minIntervalMs == 0L) return 0L
        if (nowMs < lastEmittedAtMs) return minIntervalMs
        val elapsed = nowMs - lastEmittedAtMs
        return if (elapsed < 0L || elapsed >= minIntervalMs) {
            0L
        } else {
            (minIntervalMs - elapsed).coerceAtLeast(1L)
        }
    }

    private fun emit(target: Int, nowMs: Long): Decision.EmitNow {
        hasEmitted = true
        lastEmittedAtMs = nowMs
        lastEmittedBrightness = target
        pendingBrightness = null
        return Decision.EmitNow(target)
    }

    companion object {
        const val DEFAULT_SAFE_INTERVAL_MS = 180L
    }
}
