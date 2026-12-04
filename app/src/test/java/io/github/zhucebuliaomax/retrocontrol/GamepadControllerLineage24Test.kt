package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.GamepadButtonMapping
import io.github.zhucebuliaomax.retrocontrol.data.GamepadTriggerMode
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.ui.labelRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GamepadControllerLineage24Test {
    private val lineage24NewMappings = listOf(
        GamepadButtonMapping.C to "c",
        GamepadButtonMapping.Z to "z",
        GamepadButtonMapping.MODE to "mode",
        GamepadButtonMapping.ASSIST to "assist",
        GamepadButtonMapping.APP_SWITCH to "app_switch",
        GamepadButtonMapping.DND to "dnd",
        GamepadButtonMapping.BRIGHTNESS_DOWN to "brightness_down",
        GamepadButtonMapping.BRIGHTNESS_UP to "brightness_up",
        GamepadButtonMapping.VOLUME_DOWN to "volume_down",
        GamepadButtonMapping.VOLUME_UP to "volume_up",
        GamepadButtonMapping.SCREENSHOT to "screenshot",
        GamepadButtonMapping.POWER to "power",
    )

    @Test
    fun gamepadButtonMapping_matchesAll31AynPartsSysfsValuesInOrder() {
        val expected = listOf(
            "none", "home", "select", "start", "back",
            "a", "b", "x", "y",
            "l1", "l2", "l3", "r1", "r2", "r3",
            "down", "up", "left", "right",
            "c", "z", "mode", "assist", "app_switch", "dnd",
            "brightness_down", "brightness_up", "volume_down", "volume_up",
            "screenshot", "power",
        )

        assertEquals(31, GamepadButtonMapping.entries.size)
        assertEquals(expected, GamepadButtonMapping.entries.map { it.sysfsValue })
        assertEquals(31, GamepadButtonMapping.entries.map { it.labelRes }.distinct().size)
    }

    @Test
    fun parseState_parsesLineage24DefaultsAndAll12NewMappings() {
        assertEquals(
            GamepadController.State(
                layout = FaceButtonLayout.XBOX,
                m1 = GamepadButtonMapping.C,
                m2 = GamepadButtonMapping.Z,
                triggerMode = GamepadTriggerMode.BOTH,
            ),
            GamepadController.parseState(listOf("xbox", "c", "z", "both")),
        )

        lineage24NewMappings.forEach { (mapping, sysfsValue) ->
            val state = GamepadController.parseState(
                listOf("nintendo", sysfsValue, sysfsValue, "analog"),
            )
            assertEquals(FaceButtonLayout.NINTENDO, state.layout)
            assertEquals(mapping, state.m1)
            assertEquals(mapping, state.m2)
            assertEquals(GamepadTriggerMode.ANALOG, state.triggerMode)
        }
    }

    @Test
    fun parseState_remainsStrictOnUnknownAndIncompleteValues() {
        assertThrows(IllegalArgumentException::class.java) {
            GamepadController.parseState(listOf("xbox", "c", "z"))
        }
        assertThrows(IllegalStateException::class.java) {
            GamepadController.parseState(listOf("future_layout", "c", "z", "both"))
        }
        assertThrows(IllegalStateException::class.java) {
            GamepadController.parseState(listOf("xbox", "future_m1", "z", "both"))
        }
        assertThrows(IllegalStateException::class.java) {
            GamepadController.parseState(listOf("xbox", "c", "future_m2", "both"))
        }
        assertThrows(IllegalStateException::class.java) {
            GamepadController.parseState(listOf("xbox", "c", "z", "future_trigger"))
        }
    }

    @Test
    fun parseObservedState_toleratesUnknownDriverValuesWhileRequiringFourLines() {
        val observed = GamepadController.parseObservedState(
            listOf("future_layout", "future_m1", "future_m2", "future_trigger"),
        )

        assertNull(observed.layout)
        assertNull(observed.m1)
        assertNull(observed.m2)
        assertNull(observed.triggerMode)

        val partial = GamepadController.parseObservedState(
            listOf("nintendo", "future_m1", "z", "digital"),
        )
        assertEquals(FaceButtonLayout.NINTENDO, partial.layout)
        assertNull(partial.m1)
        assertEquals(GamepadButtonMapping.Z, partial.m2)
        assertEquals(GamepadTriggerMode.DIGITAL, partial.triggerMode)

        assertThrows(IllegalArgumentException::class.java) {
            GamepadController.parseObservedState(listOf("nintendo", "c", "z"))
        }
    }

    @Test
    fun buildApplyScript_writesAllUnknownFieldsInM1M2TriggerLayoutOrder() {
        val observed = GamepadController.parseObservedState(
            listOf("future_layout", "future_m1", "future_m2", "future_trigger"),
        )
        val target = GamepadController.State(
            layout = FaceButtonLayout.XBOX,
            m1 = GamepadButtonMapping.SCREENSHOT,
            m2 = GamepadButtonMapping.APP_SWITCH,
            triggerMode = GamepadTriggerMode.ANALOG,
        )

        val lines = GamepadController.buildApplyScript(observed, target).lines()

        assertEquals(
            listOf(
                "echo screenshot > ${GamepadController.M1_PATH}",
                "echo app_switch > ${GamepadController.M2_PATH}",
                "echo analog > ${GamepadController.TRIGGER_PATH}",
                "echo xbox > ${GamepadController.LAYOUT_PATH}",
            ),
            lines,
        )
    }

    @Test
    fun buildApplyScript_writesOnlyUnknownOrDifferingFieldsWithoutUnnecessaryLayoutHotplug() {
        val observed = GamepadController.parseObservedState(
            listOf("nintendo", "future_m1", "z", "both"),
        )
        val target = GamepadController.State(
            layout = FaceButtonLayout.NINTENDO,
            m1 = GamepadButtonMapping.NONE,
            m2 = GamepadButtonMapping.POWER,
            triggerMode = GamepadTriggerMode.BOTH,
        )

        val lines = GamepadController.buildApplyScript(observed, target).lines()

        assertEquals(
            listOf(
                "echo none > ${GamepadController.M1_PATH}",
                "echo power > ${GamepadController.M2_PATH}",
            ),
            lines,
        )
    }

    @Test
    fun buildApplyScript_returnsEmptyWhenObservedMatchesTargetIncludingLineage24Defaults() {
        val observed = GamepadController.parseObservedState(
            listOf("xbox", "c", "z", "both"),
        )
        val target = GamepadController.State(
            layout = FaceButtonLayout.XBOX,
            m1 = GamepadButtonMapping.C,
            m2 = GamepadButtonMapping.Z,
            triggerMode = GamepadTriggerMode.BOTH,
        )

        assertEquals("", GamepadController.buildApplyScript(observed, target))
        assertEquals("", GamepadController.buildApplyScript(target, target))
    }

    @Test
    fun buildApplyScript_stateOverloadSupportsNewLineage24Mappings() {
        val current = GamepadController.State(
            layout = FaceButtonLayout.NINTENDO,
            m1 = GamepadButtonMapping.C,
            m2 = GamepadButtonMapping.Z,
            triggerMode = GamepadTriggerMode.BOTH,
        )
        val target = GamepadController.State(
            layout = FaceButtonLayout.XBOX,
            m1 = GamepadButtonMapping.BRIGHTNESS_DOWN,
            m2 = GamepadButtonMapping.VOLUME_UP,
            triggerMode = GamepadTriggerMode.DIGITAL,
        )

        assertEquals(
            listOf(
                "echo brightness_down > ${GamepadController.M1_PATH}",
                "echo volume_up > ${GamepadController.M2_PATH}",
                "echo digital > ${GamepadController.TRIGGER_PATH}",
                "echo xbox > ${GamepadController.LAYOUT_PATH}",
            ),
            GamepadController.buildApplyScript(current, target).lines(),
        )
    }

    @Test
    fun buttonLayoutProfileAndCatalog_preserveAllNewLineage24Mappings() {
        var catalog = ButtonLayoutProfileCatalog()
        lineage24NewMappings.forEachIndexed { index, (mapping, _) ->
            val custom = ButtonLayoutProfile(
                id = "lineage24-$index",
                name = "Lineage24 $index",
                layout = FaceButtonLayout.XBOX,
                m1 = mapping,
                m2 = mapping,
                triggerMode = GamepadTriggerMode.ANALOG,
            )
            catalog = catalog.plus(custom)
            val stored = requireNotNull(catalog.profile(custom.id))
            assertEquals(mapping, stored.m1)
            assertEquals(mapping, stored.m2)
        }

        val updatedBuiltIn = requireNotNull(catalog.profile(ButtonLayoutProfileCatalog.XBOX_ID))
            .copy(m1 = GamepadButtonMapping.C, m2 = GamepadButtonMapping.Z)
        val replaced = catalog.replace(updatedBuiltIn)
        val xbox = requireNotNull(replaced.profile(ButtonLayoutProfileCatalog.XBOX_ID))
        assertEquals(GamepadButtonMapping.C, xbox.m1)
        assertEquals(GamepadButtonMapping.Z, xbox.m2)
    }
}
