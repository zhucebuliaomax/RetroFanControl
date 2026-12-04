package io.github.zhucebuliaomax.retrocontrol.ui

import io.github.zhucebuliaomax.retrocontrol.R
import org.junit.Assert.assertEquals
import org.junit.Test

class TilesGuideCatalogTest {
    @Test
    fun catalogCoversAllSevenQuickSettingsTilesInOrder() {
        assertEquals(
            listOf(
                R.string.tile_fan_label,
                R.string.tile_joystick_label,
                R.string.tile_button_layout_label,
                R.string.tile_performance_label,
                R.string.tile_ambilight_label,
                R.string.tile_overlay_label,
                R.string.tile_charge_speed_label,
            ),
            TileGuideCatalog.map { it.titleRes },
        )
    }

    @Test
    fun catalogHasExpectedIconCountsAndDistinctDrawables() {
        assertEquals(
            listOf(2, 2, 2, 5, 2, 1, 3),
            TileGuideCatalog.map { it.items.size },
        )
        val iconResources = TileGuideCatalog.flatMap { card -> card.items.map { it.iconRes } }
        assertEquals(17, iconResources.size)
        assertEquals(17, iconResources.toSet().size)
        val footerResources = TileGuideCatalog.map { it.footerRes }
        assertEquals(7, footerResources.toSet().size)
    }

    @Test
    fun settingsSubPagesIncludePermissionsAndTilesWithExpectedInitialLocation() {
        assertEquals(
            listOf(SettingsSubPage.PERMISSIONS, SettingsSubPage.TILES),
            SettingsSubPage.entries,
        )
        assertEquals(
            DashboardDestination.SETTINGS to SettingsSubPage.PERMISSIONS,
            initialDashboardLocation(startOnAccess = true),
        )
        assertEquals(
            DashboardDestination.CONTROLS to null,
            initialDashboardLocation(startOnAccess = false),
        )
    }
}
