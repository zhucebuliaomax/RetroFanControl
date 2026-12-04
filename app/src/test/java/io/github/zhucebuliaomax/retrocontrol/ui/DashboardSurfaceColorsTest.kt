package io.github.zhucebuliaomax.retrocontrol.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardSurfaceColorsTest {
    private val schemes = listOf(expressiveLightColorScheme(), darkColorScheme())

    @Test
    fun railAndPrimaryPageShareTheFilledRailColor() {
        for (scheme in schemes) {
            val colors = scheme.dashboardSurfaceColors(hasRail = true)
            assertEquals(scheme.surfaceContainer, colors.navigation)
            assertEquals(colors.navigation, colors.list)
            assertEquals(scheme.surfaceBright, colors.listItem)
            assertEquals(scheme.surfaceBright, colors.detail)
            assertTrue(colors.listItem.luminance() > colors.list.luminance())
        }
    }

    @Test
    fun compactPagesKeepTheirSharedPageBackgroundAndRowColor() {
        for (scheme in schemes) {
            val colors = scheme.dashboardSurfaceColors(hasRail = false)
            assertEquals(scheme.surfaceContainer, colors.navigation)
            assertEquals(scheme.surfaceBright, colors.list)
            assertEquals(colors.list, colors.detail)
            assertEquals(scheme.surfaceContainer, colors.listItem)
        }
    }
}
