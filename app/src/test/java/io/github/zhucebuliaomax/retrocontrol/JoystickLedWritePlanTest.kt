package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickCommandTransport
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickFrameBuffer
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedDiffPlanner
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickLedUpdate
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickRgbController
import io.github.zhucebuliaomax.retrocontrol.hardware.PersistentSuJoystickTransport
import io.github.zhucebuliaomax.retrocontrol.hardware.ResilientJoystickWriter
import io.github.zhucebuliaomax.retrocontrol.hardware.buildJoystickLedWritePlan
import io.github.zhucebuliaomax.retrocontrol.hardware.hsvToPackedRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JoystickLedWritePlanTest {
    private val path = "/sys/class/leds/left:stick:0"

    private class FakeTransport(
        private val results: MutableList<Boolean> = mutableListOf(),
        private val throwOnExecute: Boolean = false,
    ) : JoystickCommandTransport {
        val commands = mutableListOf<String>()
        var closedCount = 0

        override fun executeCompact(command: String): Boolean {
            commands.add(command)
            if (throwOnExecute) throw RuntimeException("transport broken")
            return if (results.isNotEmpty()) results.removeAt(0) else true
        }

        override fun close() {
            closedCount++
        }
    }

    @Test
    fun firstFrameWritesColorAndBrightness() {
        val plan = buildJoystickLedWritePlan(
            updates = mapOf(path to JoystickLedUpdate(10, 20, 30, 40)),
            previousStates = emptyMap(),
        )

        assertTrue(plan.script.contains("multi_intensity"))
        assertTrue(plan.script.contains("brightness"))
        assertEquals(JoystickLedUpdate(10, 20, 30, 40), plan.nextStates[path])
    }

    @Test
    fun identicalFrameProducesNoWrites() {
        val state = JoystickLedUpdate(10, 20, 30, 40)
        val plan = buildJoystickLedWritePlan(
            updates = mapOf(path to state),
            previousStates = mapOf(path to state),
        )

        assertTrue(plan.script.isBlank())
    }

    @Test
    fun brightnessOnlyChangeDoesNotRewriteColor() {
        val plan = buildJoystickLedWritePlan(
            updates = mapOf(path to JoystickLedUpdate(10, 20, 30, 41)),
            previousStates = mapOf(path to JoystickLedUpdate(10, 20, 30, 40)),
        )

        assertFalse(plan.script.contains("multi_intensity"))
        assertTrue(plan.script.contains("brightness"))
    }

    @Test
    fun colorOnlyChangeDoesNotRewriteBrightness() {
        val plan = buildJoystickLedWritePlan(
            updates = mapOf(path to JoystickLedUpdate(11, 20, 30, 40)),
            previousStates = mapOf(path to JoystickLedUpdate(10, 20, 30, 40)),
        )

        assertTrue(plan.script.contains("multi_intensity"))
        assertFalse(plan.script.contains("/brightness"))
    }

    @Test
    fun partialBrightnessUpdatePreservesCachedColor() {
        val plan = buildJoystickLedWritePlan(
            updates = mapOf(path to JoystickLedUpdate(brightness = 0)),
            previousStates = mapOf(path to JoystickLedUpdate(10, 20, 30, 40)),
        )

        assertEquals(JoystickLedUpdate(10, 20, 30, 0), plan.nextStates[path])
        assertFalse(plan.script.contains("multi_intensity"))
    }

    @Test
    fun forceRewritesCompleteState() {
        val state = JoystickLedUpdate(10, 20, 30, 40)
        val plan = buildJoystickLedWritePlan(
            updates = mapOf(path to state),
            previousStates = mapOf(path to state),
            force = true,
        )

        assertTrue(plan.script.contains("multi_intensity"))
        assertTrue(plan.script.contains("brightness"))
    }

    @Test
    fun diffPlannerFirstFrameEmitsCompactAndFallbackWithClamping() {
        val planner = JoystickLedDiffPlanner()
        val buffer = JoystickFrameBuffer()
        buffer.set(0, -5, 300, 128, 999)

        assertEquals("c 0 0 255 128;b 0 255", planner.planCompactCommand(buffer))
        assertEquals(
            "echo \"0 255 128\" > $path/multi_intensity || exit 1\n" +
                "echo 255 > $path/brightness || exit 1\n",
            planner.planFallbackScript(buffer),
        )
    }

    @Test
    fun diffPlannerIdenticalFrameAfterCommitIsNoOp() {
        val planner = JoystickLedDiffPlanner()
        val buffer = JoystickFrameBuffer()
        buffer.setAll(10, 20, 30, 40)

        assertTrue(planner.planCompactCommand(buffer).isNotEmpty())
        planner.commit(buffer)

        assertEquals("", planner.planCompactCommand(buffer))
        assertEquals("", planner.planFallbackScript(buffer))
    }

    @Test
    fun diffPlannerColorOnlyAndBrightnessOnlyUpdates() {
        val planner = JoystickLedDiffPlanner()
        val buffer = JoystickFrameBuffer()
        buffer.set(0, 10, 20, 30, 40)
        planner.commit(buffer)

        buffer.clear()
        buffer.set(0, 11, 20, 30, 40)
        assertEquals("c 0 11 20 30", planner.planCompactCommand(buffer))
        assertFalse(planner.planFallbackScript(buffer).contains("/brightness"))
        planner.commit(buffer)

        buffer.clear()
        buffer.set(0, 11, 20, 30, 41)
        assertEquals("b 0 41", planner.planCompactCommand(buffer))
        assertFalse(planner.planFallbackScript(buffer).contains("multi_intensity"))
    }

    @Test
    fun diffPlannerForceRewritesUnchangedState() {
        val planner = JoystickLedDiffPlanner()
        val buffer = JoystickFrameBuffer()
        buffer.set(2, 10, 20, 30, 40)
        planner.commit(buffer)

        assertEquals("", planner.planCompactCommand(buffer, force = false))
        assertEquals("c 2 10 20 30;b 2 40", planner.planCompactCommand(buffer, force = true))
        val fallback = planner.planFallbackScript(buffer, force = true)
        assertTrue(fallback.contains("left:stick:2/multi_intensity"))
        assertTrue(fallback.contains("left:stick:2/brightness"))
    }

    @Test
    fun diffPlannerUncommittedFailureDoesNotMutateCacheAndInvalidateResets() {
        val planner = JoystickLedDiffPlanner()
        val buffer = JoystickFrameBuffer()
        buffer.set(0, 100, 150, 200, 50)

        val firstPlan = planner.planCompactCommand(buffer)
        assertEquals("c 0 100 150 200;b 0 50", firstPlan)
        // Not committed (simulates failed write): retry must emit the exact same commands.
        assertEquals(firstPlan, planner.planCompactCommand(buffer))
        assertTrue(planner.planFallbackScript(buffer).contains("100 150 200"))

        planner.commit(buffer)
        assertEquals("", planner.planCompactCommand(buffer))

        planner.invalidate()
        assertEquals(firstPlan, planner.planCompactCommand(buffer))
    }

    @Test
    fun diffPlannerPartialUpdatePreservesOtherChannelCacheAndNeverMarksUnknownKnown() {
        val planner = JoystickLedDiffPlanner()
        val buffer = JoystickFrameBuffer()
        buffer.set(0, 10, 20, 30, 40)
        planner.commit(buffer)

        // Brightness-only update on LED 0 must not desync cached color.
        buffer.clear()
        buffer.setBrightness(0, 0)
        assertEquals("b 0 0", planner.planCompactCommand(buffer))
        planner.commit(buffer)

        buffer.clear()
        buffer.set(0, 10, 20, 30, 0)
        assertEquals("", planner.planCompactCommand(buffer))

        buffer.clear()
        buffer.set(0, 15, 20, 30, 0)
        assertEquals("c 0 15 20 30", planner.planCompactCommand(buffer))

        // Color-only update on LED 1 must not mark LED 1 brightness as known.
        buffer.clear()
        buffer.setColor(1, 50, 60, 70)
        assertEquals("c 1 50 60 70", planner.planCompactCommand(buffer))
        planner.commit(buffer)

        buffer.clear()
        buffer.setBrightness(1, 0)
        assertEquals("b 1 0", planner.planCompactCommand(buffer))
    }

    @Test
    fun resilientWriterUsesPersistentTransportOnHappyPath() {
        val transport = FakeTransport()
        var factoryCalls = 0
        val fallbacks = mutableListOf<String>()
        val writer = ResilientJoystickWriter(
            persistentFactory = {
                factoryCalls++
                transport
            },
            fallbackExecutor = { script ->
                fallbacks.add(script)
                true
            },
        )

        assertTrue(writer.write("c 0 1 2 3", "echo \"1 2 3\" > $path/multi_intensity\n"))
        assertTrue(writer.write("b 0 42", "echo 42 > $path/brightness\n"))

        assertEquals(1, factoryCalls)
        assertEquals(listOf("c 0 1 2 3", "b 0 42"), transport.commands)
        assertTrue(fallbacks.isEmpty())
    }

    @Test
    fun resilientWriterFallsBackRespectsCooldownAndReconnects() {
        var nowMs = 10_000L
        val firstTransport = FakeTransport(results = mutableListOf(true, false))
        val secondTransport = FakeTransport(results = mutableListOf(true))
        var factoryCalls = 0
        val fallbacks = mutableListOf<String>()
        val writer = ResilientJoystickWriter(
            persistentFactory = {
                factoryCalls++
                if (factoryCalls == 1) firstTransport else secondTransport
            },
            fallbackExecutor = { script ->
                fallbacks.add(script)
                true
            },
            clockMs = { nowMs },
            reconnectCooldownMs = 5_000L,
        )

        // Happy path opens firstTransport.
        assertTrue(writer.write("b 0 10", "fallback-1"))
        assertEquals(1, factoryCalls)
        assertTrue(fallbacks.isEmpty())

        // Persistent write fails -> closes broken transport and immediately falls back.
        nowMs = 11_000L
        assertTrue(writer.write("b 0 20", "fallback-2"))
        assertEquals(1, firstTransport.closedCount)
        assertEquals(listOf("fallback-2"), fallbacks)

        // Inside cooldown -> skips persistent factory and goes straight to fallback.
        nowMs = 14_999L
        assertTrue(writer.write("b 0 30", "fallback-3"))
        assertEquals(1, factoryCalls)
        assertEquals(listOf("fallback-2", "fallback-3"), fallbacks)

        // Cooldown elapsed -> reconnects and succeeds on secondTransport.
        nowMs = 16_000L
        assertTrue(writer.write("b 0 40", "fallback-4"))
        assertEquals(2, factoryCalls)
        assertEquals(listOf("b 0 40"), secondTransport.commands)
        assertEquals(2, fallbacks.size)
    }

    @Test
    fun resilientWriterHandlesNullFactoryThrowingTransportAndClose() {
        var nowMs = 1_000L
        val throwingTransport = FakeTransport(throwOnExecute = true)
        val healthyTransport = FakeTransport()
        var phase = 0
        val fallbacks = mutableListOf<String>()
        val writer = ResilientJoystickWriter(
            persistentFactory = {
                when (phase) {
                    0 -> null
                    1 -> throwingTransport
                    else -> healthyTransport
                }
            },
            fallbackExecutor = { script ->
                fallbacks.add(script)
                true
            },
            clockMs = { nowMs },
            reconnectCooldownMs = 5_000L,
        )

        // Factory returns null -> fallback immediately.
        assertTrue(writer.write("b 0 1", "fb-null"))
        assertEquals(listOf("fb-null"), fallbacks)

        // After cooldown, throwing transport is closed and falls back.
        phase = 1
        nowMs += 5_000L
        assertTrue(writer.write("b 0 2", "fb-throw"))
        assertEquals(1, throwingTransport.closedCount)
        assertEquals(listOf("fb-null", "fb-throw"), fallbacks)

        // Explicit close resets cooldown and lets a healthy transport open cleanly.
        phase = 2
        writer.close()
        assertTrue(writer.write("b 0 3", "fb-healthy"))
        assertEquals(listOf("b 0 3"), healthyTransport.commands)

        writer.close()
        assertEquals(1, healthyTransport.closedCount)
    }

    @Test
    fun controllerRejectsStaleSessionTokenAndSuppressesDuplicates() {
        val transport = FakeTransport()
        val writer = ResilientJoystickWriter(
            persistentFactory = { transport },
            fallbackExecutor = { false },
        )

        JoystickRgbController.withWriterForTest(writer) {
            val staleSession = JoystickRgbController.newSession()
            val activeSession = JoystickRgbController.newSession()
            val buffer = JoystickFrameBuffer().apply { set(0, 12, 34, 56, 78) }

            assertFalse(JoystickRgbController.applyFrame(buffer, sessionToken = staleSession))
            assertFalse(JoystickRgbController.setAll(1, 2, 3, 4, sessionToken = staleSession))
            assertFalse(JoystickRgbController.setBrightness(5, sessionToken = staleSession))
            assertTrue(transport.commands.isEmpty())

            assertTrue(JoystickRgbController.applyFrame(buffer, sessionToken = activeSession))
            assertEquals(listOf("c 0 12 34 56;b 0 78"), transport.commands)

            // Identical frame is suppressed without sending another command.
            assertTrue(JoystickRgbController.applyFrame(buffer, sessionToken = activeSession))
            assertEquals(1, transport.commands.size)

            JoystickRgbController.closeWriter()
            assertEquals(1, transport.closedCount)
        }
    }

    @Test
    fun controllerInvalidatesCacheWhenWriteFails() {
        var allowFallback = false
        val fallbacks = mutableListOf<String>()
        val writer = ResilientJoystickWriter(
            persistentFactory = { null },
            fallbackExecutor = { script ->
                fallbacks.add(script)
                allowFallback
            },
        )

        JoystickRgbController.withWriterForTest(writer) {
            val session = JoystickRgbController.newSession()
            val buffer = JoystickFrameBuffer().apply { set(0, 90, 80, 70, 60) }

            assertFalse(JoystickRgbController.applyFrame(buffer, sessionToken = session))
            assertEquals(1, fallbacks.size)

            // Because previous write failed, cache was invalidated and identical frame retries.
            allowFallback = true
            assertTrue(JoystickRgbController.applyFrame(buffer, sessionToken = session))
            assertEquals(2, fallbacks.size)

            // Now committed: identical frame is suppressed.
            assertTrue(JoystickRgbController.applyFrame(buffer, sessionToken = session))
            assertEquals(2, fallbacks.size)
        }
    }

    @Test
    fun persistentInitScriptContainsAllLedPathsAndSafetyGuards() {
        val script = PersistentSuJoystickTransport.buildInitScript()
        assertTrue(script.contains("set -f"))
        assertTrue(script.contains("exec 2>/dev/null"))
        assertTrue(script.contains("print -r -- READY"))
        assertTrue(script.contains("EXIT"))
        JoystickRgbController.ledPaths.forEachIndexed { index, ledPath ->
            assertTrue(script.contains("c$index=$ledPath/multi_intensity"))
            assertTrue(script.contains("b$index=$ledPath/brightness"))
        }
    }

    @Test
    fun hsvToPackedRgbProducesExpectedPrimaryAndBoundaryColors() {
        assertEquals(0xFF0000, hsvToPackedRgb(0f))
        assertEquals(0xFFFF00, hsvToPackedRgb(60f))
        assertEquals(0x00FF00, hsvToPackedRgb(120f))
        assertEquals(0x00FFFF, hsvToPackedRgb(180f))
        assertEquals(0x0000FF, hsvToPackedRgb(240f))
        assertEquals(0xFF00FF, hsvToPackedRgb(300f))
        assertEquals(0xFF0000, hsvToPackedRgb(360f))
        assertEquals(0xFF00FF, hsvToPackedRgb(-60f))
        assertEquals(0xFFFFFF, hsvToPackedRgb(180f, saturation = 0f, value = 1f))
        assertEquals(0x000000, hsvToPackedRgb(180f, saturation = 1f, value = 0f))
    }
}
