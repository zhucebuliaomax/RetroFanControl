@file:OptIn(androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class)

package io.github.zhucebuliaomax.retrocontrol.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val DetailPaneMargin = 16.dp

private fun detailEntrance(widthFraction: Int) =
    slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) { it / widthFraction } +
        fadeIn(tween(220))

internal fun dashboardPaneValue(maxPartitions: Int, showDetail: Boolean) =
    calculateThreePaneScaffoldValue(
        maxHorizontalPartitions = if (showDetail) maxPartitions.coerceAtMost(2) else 1,
        adaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(),
        currentDestination = ThreePaneScaffoldDestinationItem<Nothing>(
            if (showDetail) ListDetailPaneScaffoldRole.Detail else ListDetailPaneScaffoldRole.List,
        ),
    )

@Composable
internal fun <T : Any> DashboardListDetail(
    directive: PaneScaffoldDirective,
    detailColor: Color,
    selected: T?,
    onBack: () -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable (T) -> Unit,
) {
    val listState = rememberSaveableStateHolder()
    val showList: @Composable () -> Unit = { listState.SaveableStateProvider("list", list) }
    if (directive.maxHorizontalPartitions == 1) {
        CompactListDetail(selected, onBack, showList, detail)
        return
    }

    BackHandler(enabled = selected != null, onBack = onBack)
    // Keep drawing the departing page while the list expands back to full width.
    var lastDetail by remember { mutableStateOf(selected) }
    if (selected != null) SideEffect { lastDetail = selected }
    // On return the list restores the selected row. Automatic pane focus would
    // instead move to the first focusable item, such as the Apps search field.
    val splitDirective = PaneScaffoldDirective(
        maxHorizontalPartitions = directive.maxHorizontalPartitions,
        horizontalPartitionSpacerSize = if (selected == null) 0.dp else DetailPaneMargin,
        maxVerticalPartitions = directive.maxVerticalPartitions,
        verticalPartitionSpacerSize = directive.verticalPartitionSpacerSize,
        defaultPanePreferredWidth = directive.defaultPanePreferredWidth,
        defaultPanePreferredHeight = directive.defaultPanePreferredHeight,
        excludedBounds = directive.excludedBounds,
        shouldAutoFocusCurrentDestination = selected != null && LocalInputModeManager.current.inputMode == InputMode.Keyboard,
    )
    ListDetailPaneScaffold(
        directive = splitDirective,
        value = dashboardPaneValue(directive.maxHorizontalPartitions, showDetail = selected != null),
        listPane = { AnimatedPane(Modifier.preferredWidth(320.dp)) { showList() } },
        detailPane = {
            AnimatedPane(enterTransition = detailEntrance(6)) {
                Surface(
                    modifier = Modifier.fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(top = DetailPaneMargin, end = DetailPaneMargin, bottom = DetailPaneMargin),
                    shape = MaterialTheme.shapes.extraLargeIncreased,
                    color = detailColor,
                ) {
                    val item = selected ?: lastDetail
                    if (item != null) {
                        AnimatedContent(
                            targetState = item,
                            transitionSpec = { detailEntrance(6) togetherWith fadeOut(tween(150)) },
                            label = "Switch detail",
                        ) { displayed -> detail(displayed) }
                    }
                }
            }
        },
    )
}

@Composable
private fun <T : Any> CompactListDetail(
    selected: T?,
    onBack: () -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable (T) -> Unit,
) {
    val state = remember { SeekableTransitionState(selected) }
    val transition = rememberTransition(state, label = "List and detail")
    val scope = rememberCoroutineScope()
    var backDirection by remember { mutableIntStateOf(1) }
    LaunchedEffect(selected) { state.animateTo(selected) }

    PredictiveBackHandler(enabled = selected != null) { events ->
        try {
            events.collect { event ->
                backDirection = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
                state.seekTo(event.progress * 0.45f, targetState = null)
            }
            onBack()
        } catch (cancelled: CancellationException) {
            scope.launch { state.animateTo(selected) }
            throw cancelled
        }
    }

    transition.AnimatedContent(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        transitionSpec = {
            if (targetState == null) {
                val revealList = scaleIn(tween(300), initialScale = 0.90f) +
                    slideInHorizontally(tween(300)) { -backDirection * it / 8 }
                val dismissDetail = slideOutHorizontally(tween(300, easing = LinearEasing)) { backDirection * it } +
                    scaleOut(tween(300), targetScale = 0.9f)
                (revealList togetherWith dismissDetail).apply { targetContentZIndex = -1f }
            } else {
                val recedeList = scaleOut(tween(300), targetScale = 0.92f) + fadeOut(tween(200))
                (detailEntrance(3) togetherWith recedeList).apply { targetContentZIndex = 1f }
            }
        },
    ) { displayed ->
        if (displayed == null) list() else detail(displayed)
    }
}
