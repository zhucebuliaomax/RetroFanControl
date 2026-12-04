package io.github.zhucebuliaomax.retrocontrol.data

import io.github.zhucebuliaomax.retrocontrol.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetLocalizationTest {
    @Test
    fun factoryPresetsStartLocalizedAndSwitchToCustomNameOnRename() {
        val game = ControlPresetCatalog.defaultPreset()
        val other = ControlPresetCatalog.otherAppsPreset()

        assertFalse(game.hasCustomName)
        assertFalse(other.hasCustomName)
        assertEquals(R.string.preset_default_game, game.localizedDefaultLabelRes())
        assertEquals(R.string.preset_default_other_apps, other.localizedDefaultLabelRes())

        val blankRenamed = game.renamed("   ")
        assertFalse(blankRenamed.hasCustomName)
        assertEquals(game.name, blankRenamed.name)
        assertEquals(R.string.preset_default_game, blankRenamed.localizedDefaultLabelRes())

        val renamed = game.renamed("My Game")
        assertTrue(renamed.hasCustomName)
        assertEquals("My Game", renamed.name)
        assertNull(renamed.localizedDefaultLabelRes())
    }

    @Test
    fun nonFactoryPresetsDefaultToCustomName() {
        val custom = ControlPreset(id = "custom-preset", name = "Custom")

        assertTrue(custom.hasCustomName)
        assertNull(custom.localizedDefaultLabelRes())
    }

    @Test
    fun legacyNamesMigrateWithoutCustomFlagAndExplicitFlagIsPreserved() {
        assertFalse(
            PresetPreferences.resolveHasCustomName(
                id = ControlPresetCatalog.DEFAULT_ID,
                name = "Game",
                explicitCustomName = null,
            ),
        )
        assertFalse(
            PresetPreferences.resolveHasCustomName(
                id = ControlPresetCatalog.DEFAULT_ID,
                name = "Games",
                explicitCustomName = null,
            ),
        )
        assertFalse(
            PresetPreferences.resolveHasCustomName(
                id = ControlPresetCatalog.OTHER_APPS_ID,
                name = "Other apps",
                explicitCustomName = null,
            ),
        )
        assertTrue(
            PresetPreferences.resolveHasCustomName(
                id = ControlPresetCatalog.DEFAULT_ID,
                name = "Custom Game",
                explicitCustomName = null,
            ),
        )
        assertTrue(
            PresetPreferences.resolveHasCustomName(
                id = "custom-1",
                name = "Action",
                explicitCustomName = null,
            ),
        )
        assertTrue(
            PresetPreferences.resolveHasCustomName(
                id = ControlPresetCatalog.DEFAULT_ID,
                name = "Game",
                explicitCustomName = true,
            ),
        )
        assertFalse(
            PresetPreferences.resolveHasCustomName(
                id = ControlPresetCatalog.DEFAULT_ID,
                name = "Games",
                explicitCustomName = false,
            ),
        )
    }
}
