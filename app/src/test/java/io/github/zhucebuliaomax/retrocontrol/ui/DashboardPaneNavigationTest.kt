@file:OptIn(androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class)

package io.github.zhucebuliaomax.retrocontrol.ui

import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.ui.focus.FocusDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun verticalFocusExitRespectsPaneBoundaries() {
        assertTrue(shouldBlockPaneFocusExit(FocusDirection.Up, blockDownExit = true))
        assertTrue(shouldBlockPaneFocusExit(FocusDirection.Up, blockDownExit = false))

        assertTrue(shouldBlockPaneFocusExit(FocusDirection.Down, blockDownExit = true))
        assertFalse(shouldBlockPaneFocusExit(FocusDirection.Down, blockDownExit = false))

        assertFalse(shouldBlockPaneFocusExit(FocusDirection.Left, blockDownExit = true))
        assertFalse(shouldBlockPaneFocusExit(FocusDirection.Left, blockDownExit = false))
        assertFalse(shouldBlockPaneFocusExit(FocusDirection.Right, blockDownExit = true))
        assertFalse(shouldBlockPaneFocusExit(FocusDirection.Right, blockDownExit = false))
    }
}
