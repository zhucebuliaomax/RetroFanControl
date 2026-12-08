package io.github.zhucebuliaomax.retrocontrol.hardware

import com.topjohnwu.superuser.Shell

data class JoystickLedState(
    val red: Int,
    val green: Int,
    val blue: Int,
    val brightness: Int,
) {
    fun normalized(): JoystickLedState = copy(
        red = red.coerceIn(0, 255),
        green = green.coerceIn(0, 255),
        blue = blue.coerceIn(0, 255),
        brightness = brightness.coerceIn(0, 255),
    )
}

internal data class JoystickLedUpdate(
    val red: Int? = null,
    val green: Int? = null,
    val blue: Int? = null,
    val brightness: Int? = null,
)

internal data class JoystickLedWritePlan(
    val script: String,
    val nextStates: Map<String, JoystickLedUpdate>,
)

internal fun buildJoystickLedWritePlan(
    updates: Map<String, JoystickLedUpdate>,
    previousStates: Map<String, JoystickLedUpdate>,
    force: Boolean = false,
): JoystickLedWritePlan {
    val nextStates = previousStates.toMutableMap()
    val script = buildString(updates.size * 64) {
        updates.forEach { (path, rawUpdate) ->
            val update = JoystickLedUpdate(
                red = rawUpdate.red?.coerceIn(0, 255),
                green = rawUpdate.green?.coerceIn(0, 255),
                blue = rawUpdate.blue?.coerceIn(0, 255),
                brightness = rawUpdate.brightness?.coerceIn(0, 255),
            )
            val previous = previousStates[path]
            val hasCompleteColor = update.red != null && update.green != null && update.blue != null
            val colorChanged = hasCompleteColor && (
                force || previous == null || previous.red != update.red ||
                    previous.green != update.green || previous.blue != update.blue
                )
            if (colorChanged) {
                append("echo \"")
                    .append(update.red).append(' ')
                    .append(update.green).append(' ')
                    .append(update.blue).append("\" > ")
                    .append(path).append("/multi_intensity || exit 1\n")
            }
            val brightnessChanged = update.brightness != null &&
                (force || previous?.brightness != update.brightness)
            if (brightnessChanged) {
                append("echo ").append(update.brightness).append(" > ")
                    .append(path).append("/brightness || exit 1\n")
            }
            if (hasCompleteColor || update.brightness != null) {
                nextStates[path] = JoystickLedUpdate(
                    red = if (hasCompleteColor) update.red else previous?.red,
                    green = if (hasCompleteColor) update.green else previous?.green,
                    blue = if (hasCompleteColor) update.blue else previous?.blue,
                    brightness = update.brightness ?: previous?.brightness,
                )
            }
        }
    }
    return JoystickLedWritePlan(script, nextStates)
}

class JoystickFrameBuffer {
    val red = IntArray(LED_COUNT)
    val green = IntArray(LED_COUNT)
    val blue = IntArray(LED_COUNT)
    val brightness = IntArray(LED_COUNT)
    var colorMask: Int = 0
    var brightnessMask: Int = 0

    fun isEmpty(): Boolean = (colorMask or brightnessMask) == 0

    fun clear() {
        colorMask = 0
        brightnessMask = 0
    }

    fun set(index: Int, red: Int, green: Int, blue: Int, brightness: Int) {
        if (index !in 0 until LED_COUNT) return
        this.red[index] = red.coerceIn(0, 255)
        this.green[index] = green.coerceIn(0, 255)
        this.blue[index] = blue.coerceIn(0, 255)
        this.brightness[index] = brightness.coerceIn(0, 255)
        val bit = 1 shl index
        colorMask = colorMask or bit
        brightnessMask = brightnessMask or bit
    }

    fun setColor(index: Int, red: Int, green: Int, blue: Int) {
        if (index !in 0 until LED_COUNT) return
        this.red[index] = red.coerceIn(0, 255)
        this.green[index] = green.coerceIn(0, 255)
        this.blue[index] = blue.coerceIn(0, 255)
        colorMask = colorMask or (1 shl index)
    }

    fun setBrightness(index: Int, brightness: Int) {
        if (index !in 0 until LED_COUNT) return
        this.brightness[index] = brightness.coerceIn(0, 255)
        brightnessMask = brightnessMask or (1 shl index)
    }

    fun setAll(red: Int, green: Int, blue: Int, brightness: Int) {
        val r = red.coerceIn(0, 255)
        val g = green.coerceIn(0, 255)
        val b = blue.coerceIn(0, 255)
        val br = brightness.coerceIn(0, 255)
        for (i in 0 until LED_COUNT) {
            this.red[i] = r
            this.green[i] = g
            this.blue[i] = b
            this.brightness[i] = br
        }
        colorMask = ALL_LEDS_MASK
        brightnessMask = ALL_LEDS_MASK
    }

    fun setAllBrightness(brightness: Int) {
        val br = brightness.coerceIn(0, 255)
        for (i in 0 until LED_COUNT) {
            this.brightness[i] = br
        }
        brightnessMask = ALL_LEDS_MASK
    }

    companion object {
        const val LED_COUNT: Int = 8
        internal const val ALL_LEDS_MASK: Int = (1 shl LED_COUNT) - 1
    }
}

internal class JoystickLedDiffPlanner(
    private val paths: List<String> = JoystickRgbController.ledPaths,
) {
    private val prevRed = IntArray(JoystickFrameBuffer.LED_COUNT)
    private val prevGreen = IntArray(JoystickFrameBuffer.LED_COUNT)
    private val prevBlue = IntArray(JoystickFrameBuffer.LED_COUNT)
    private val prevBrightness = IntArray(JoystickFrameBuffer.LED_COUNT)
    private var colorKnownMask: Int = 0
    private var brightnessKnownMask: Int = 0
    private val compactBuilder = StringBuilder(256)
    private val fallbackBuilder = StringBuilder(512)

    init {
        require(paths.size == JoystickFrameBuffer.LED_COUNT) {
            "Expected ${JoystickFrameBuffer.LED_COUNT} LED paths, got ${paths.size}"
        }
    }

    fun invalidate() {
        colorKnownMask = 0
        brightnessKnownMask = 0
    }

    fun planCompactCommand(
        buffer: JoystickFrameBuffer,
        force: Boolean = false,
    ): String {
        compactBuilder.setLength(0)
        val cMask = buffer.colorMask
        val bMask = buffer.brightnessMask
        for (i in 0 until JoystickFrameBuffer.LED_COUNT) {
            val bit = 1 shl i
            if ((cMask and bit) != 0) {
                val r = buffer.red[i].coerceIn(0, 255)
                val g = buffer.green[i].coerceIn(0, 255)
                val b = buffer.blue[i].coerceIn(0, 255)
                val known = (colorKnownMask and bit) != 0
                if (force || !known || prevRed[i] != r || prevGreen[i] != g || prevBlue[i] != b) {
                    if (compactBuilder.isNotEmpty()) compactBuilder.append(';')
                    compactBuilder.append("c ")
                        .append(i).append(' ')
                        .append(r).append(' ')
                        .append(g).append(' ')
                        .append(b)
                }
            }
            if ((bMask and bit) != 0) {
                val br = buffer.brightness[i].coerceIn(0, 255)
                val known = (brightnessKnownMask and bit) != 0
                if (force || !known || prevBrightness[i] != br) {
                    if (compactBuilder.isNotEmpty()) compactBuilder.append(';')
                    compactBuilder.append("b ")
                        .append(i).append(' ')
                        .append(br)
                }
            }
        }
        return if (compactBuilder.isEmpty()) "" else compactBuilder.toString()
    }

    fun planFallbackScript(
        buffer: JoystickFrameBuffer,
        force: Boolean = false,
    ): String {
        fallbackBuilder.setLength(0)
        val cMask = buffer.colorMask
        val bMask = buffer.brightnessMask
        for (i in 0 until JoystickFrameBuffer.LED_COUNT) {
            val bit = 1 shl i
            if ((cMask and bit) != 0) {
                val r = buffer.red[i].coerceIn(0, 255)
                val g = buffer.green[i].coerceIn(0, 255)
                val b = buffer.blue[i].coerceIn(0, 255)
                val known = (colorKnownMask and bit) != 0
                if (force || !known || prevRed[i] != r || prevGreen[i] != g || prevBlue[i] != b) {
                    fallbackBuilder.append("echo \"")
                        .append(r).append(' ')
                        .append(g).append(' ')
                        .append(b).append("\" > ")
                        .append(paths[i]).append("/multi_intensity || exit 1\n")
                }
            }
            if ((bMask and bit) != 0) {
                val br = buffer.brightness[i].coerceIn(0, 255)
                val known = (brightnessKnownMask and bit) != 0
                if (force || !known || prevBrightness[i] != br) {
                    fallbackBuilder.append("echo ")
                        .append(br).append(" > ")
                        .append(paths[i]).append("/brightness || exit 1\n")
                }
            }
        }
        return if (fallbackBuilder.isEmpty()) "" else fallbackBuilder.toString()
    }

    fun commit(buffer: JoystickFrameBuffer) {
        val cMask = buffer.colorMask and JoystickFrameBuffer.ALL_LEDS_MASK
        val bMask = buffer.brightnessMask and JoystickFrameBuffer.ALL_LEDS_MASK
        for (i in 0 until JoystickFrameBuffer.LED_COUNT) {
            val bit = 1 shl i
            if ((cMask and bit) != 0) {
                prevRed[i] = buffer.red[i].coerceIn(0, 255)
                prevGreen[i] = buffer.green[i].coerceIn(0, 255)
                prevBlue[i] = buffer.blue[i].coerceIn(0, 255)
            }
            if ((bMask and bit) != 0) {
                prevBrightness[i] = buffer.brightness[i].coerceIn(0, 255)
            }
        }
        colorKnownMask = colorKnownMask or cMask
        brightnessKnownMask = brightnessKnownMask or bMask
    }
}

/** Root-backed, change-suppressing writer for the eight RP6 joystick RGB LEDs. */
object JoystickRgbController {
    val ledPaths: List<String> = listOf(
        "/sys/class/leds/left:stick:0",
        "/sys/class/leds/left:stick:1",
        "/sys/class/leds/left:stick:2",
        "/sys/class/leds/left:stick:3",
        "/sys/class/leds/right:stick:0",
        "/sys/class/leds/right:stick:1",
        "/sys/class/leds/right:stick:2",
        "/sys/class/leds/right:stick:3",
    )

    private val pathToIndex: Map<String, Int> =
        ledPaths.withIndex().associate { (index, path) -> path to index }
    private val planner = JoystickLedDiffPlanner(ledPaths)
    private val reusableBuffer = JoystickFrameBuffer()
    private var writer: ResilientJoystickWriter = createDefaultWriter()
    private var lastCustomStates: Map<String, JoystickLedUpdate> = emptyMap()
    private var session: Long = 0L

    private fun createDefaultWriter(): ResilientJoystickWriter = ResilientJoystickWriter(
        persistentFactory = { PersistentSuJoystickTransport.open() },
        fallbackExecutor = { script -> Shell.cmd(script).exec().isSuccess },
    )

    @Synchronized
    fun newSession(): Long = ++session

    @Synchronized
    fun currentSession(): Long = session

    @Synchronized
    fun invalidate() {
        planner.invalidate()
        lastCustomStates = emptyMap()
    }

    @Synchronized
    fun closeWriter() {
        writer.close()
    }

    @Synchronized
    fun applyFrame(
        buffer: JoystickFrameBuffer,
        force: Boolean = false,
        sessionToken: Long? = null,
    ): Boolean {
        if (sessionToken != null && sessionToken != session) return false
        return applyBufferLocked(buffer, force)
    }

    @Synchronized
    fun applyFrame(
        states: Map<String, JoystickLedState>,
        force: Boolean = false,
        sessionToken: Long? = null,
    ): Boolean {
        if (sessionToken != null && sessionToken != session) return false
        if (states.isEmpty()) return true
        reusableBuffer.clear()
        var allStandardPaths = true
        for ((path, state) in states) {
            val index = pathToIndex[path]
            if (index == null) {
                allStandardPaths = false
                break
            }
            reusableBuffer.set(index, state.red, state.green, state.blue, state.brightness)
        }
        if (!allStandardPaths) {
            return applyLegacyFrameLocked(states, force)
        }
        return applyBufferLocked(reusableBuffer, force)
    }

    @Synchronized
    fun setAll(
        red: Int,
        green: Int,
        blue: Int,
        brightness: Int,
        force: Boolean = false,
        sessionToken: Long? = null,
    ): Boolean {
        if (sessionToken != null && sessionToken != session) return false
        reusableBuffer.setAll(red, green, blue, brightness)
        return applyBufferLocked(reusableBuffer, force)
    }

    @Synchronized
    fun setBrightness(
        brightness: Int,
        force: Boolean = false,
        sessionToken: Long? = null,
    ): Boolean {
        if (sessionToken != null && sessionToken != session) return false
        reusableBuffer.clear()
        reusableBuffer.setAllBrightness(brightness)
        return applyBufferLocked(reusableBuffer, force)
    }

    fun turnOff(force: Boolean = false): Boolean = setBrightness(0, force)

    @Synchronized
    internal fun <T> withWriterForTest(
        testWriter: ResilientJoystickWriter,
        block: () -> T,
    ): T {
        val previousWriter = writer
        writer = testWriter
        invalidate()
        return try {
            block()
        } finally {
            testWriter.close()
            writer = previousWriter
            invalidate()
        }
    }

    private fun applyBufferLocked(
        buffer: JoystickFrameBuffer,
        force: Boolean,
    ): Boolean {
        if (lastCustomStates.isNotEmpty()) {
            lastCustomStates = emptyMap()
        }
        val compact = planner.planCompactCommand(buffer, force)
        if (compact.isEmpty()) return true
        val success = writer.write(compact) {
            planner.planFallbackScript(buffer, force)
        }
        if (success) {
            planner.commit(buffer)
        } else {
            planner.invalidate()
        }
        return success
    }

    private fun applyLegacyFrameLocked(
        states: Map<String, JoystickLedState>,
        force: Boolean,
    ): Boolean {
        planner.invalidate()
        val updates = states.mapValues { (_, state) ->
            state.normalized().let {
                JoystickLedUpdate(it.red, it.green, it.blue, it.brightness)
            }
        }
        val plan = buildJoystickLedWritePlan(updates, lastCustomStates, force)
        if (plan.script.isBlank()) return true
        val success = Shell.cmd(plan.script).exec().isSuccess
        lastCustomStates = if (success) plan.nextStates else emptyMap()
        return success
    }
}
