package com.mmax.retrocontrol.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardSurfaceColorsTest {
    private val schemes = listOf(expressiveLightColorScheme(), darkColorScheme())

    @Test
    fun navigationAndPageUseTwoDistinctSurfacesInBothThemes() {
        for (scheme in schemes) {
            val colors = scheme.dashboardSurfaceColors()
            assertEquals(scheme.surfaceContainer, colors.navigation)
            assertEquals(scheme.surfaceBright, colors.page)
            assertTrue(colors.navigation.luminance() < colors.page.luminance())
        }
    }
}
