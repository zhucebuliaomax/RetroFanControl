@file:OptIn(androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class)

package com.mmax.retrocontrol.ui

import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardPaneNavigationTest {
    @Test
    fun openingOrReturningToAListNeverReservesSpaceForDetail() {
        for (partitions in 1..3) {
            val list = dashboardPaneValue(partitions, showDetail = false)
            assertEquals(PaneAdaptedValue.Expanded, list[ListDetailPaneScaffoldRole.List])
            assertEquals(PaneAdaptedValue.Hidden, list[ListDetailPaneScaffoldRole.Detail])
        }
    }

    @Test
    fun selectingADetailKeepsTheListOnlyWhenItFitsAlongside() {
        for (partitions in 1..3) {
            val detail = dashboardPaneValue(partitions, showDetail = true)
            assertEquals(PaneAdaptedValue.Expanded, detail[ListDetailPaneScaffoldRole.Detail])
            assertEquals(
                if (partitions == 1) PaneAdaptedValue.Hidden else PaneAdaptedValue.Expanded,
                detail[ListDetailPaneScaffoldRole.List],
            )
        }
    }
}
