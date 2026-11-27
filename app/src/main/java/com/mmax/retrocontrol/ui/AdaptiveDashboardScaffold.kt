@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class,
)

package com.mmax.retrocontrol.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculateThreePaneScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mmax.retrocontrol.R
import com.mmax.retrocontrol.designsystem.FocusScrollMargin
import com.mmax.retrocontrol.designsystem.bringIntoViewOnFocus
import com.mmax.retrocontrol.designsystem.settingsSegmentedColors
import com.mmax.retrocontrol.designsystem.settingsSegmentedShapes

private enum class AppListFilter {
    GAME,
    OTHER,
    ALL,
}

internal data class DashboardSurfaceColors(
    val rail: Color,
    val list: Color,
    val detail: Color,
    val listItem: Color,
)

internal fun ColorScheme.dashboardSurfaceColors(showBothPanes: Boolean): DashboardSurfaceColors =
    if (showBothPanes) {
        DashboardSurfaceColors(rail = surfaceDim, list = surfaceContainer, detail = surfaceBright, listItem = surface)
    } else {
        DashboardSurfaceColors(rail = surfaceContainer, list = surface, detail = surface, listItem = surfaceContainer)
    }

internal enum class DashboardDestination(
    @param:StringRes val label: Int,
    @param:DrawableRes val outlinedIcon: Int,
    @param:DrawableRes val filledIcon: Int,
) {
    CONTROLS(
        R.string.nav_controls,
        R.drawable.nav_controls_outlined,
        R.drawable.nav_controls_filled,
    ),
    APPS(
        R.string.nav_apps,
        R.drawable.nav_apps_outlined,
        R.drawable.nav_apps_filled,
    ),
    SETTINGS(
        R.string.nav_access,
        R.drawable.nav_access_outlined,
        R.drawable.nav_access_filled,
    ),
    PERMISSIONS(
        R.string.nav_permissions,
        R.drawable.nav_permissions,
        R.drawable.nav_permissions,
    ),
}

internal enum class ControlModule(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    PRESET(R.string.control_preset, R.drawable.nav_controls_outlined),
    FAN(R.string.control_fan, R.drawable.ic_tile_fan_on),
    JOYSTICK(R.string.control_joystick, R.drawable.ic_tile_joystick_on),
    BUTTON_LAYOUT(R.string.control_button_layout, R.drawable.ic_tile_button_layout),
    CORE(R.string.control_core, R.drawable.ic_tile_performance),
}

/**
 * Landscape-first Material layout. Window size classes keep the list/detail
 * behavior usable when the same activity is resized or shown in multi-window.
 */
@Composable
internal fun AdaptiveDashboardScaffold(
    selectedDestination: DashboardDestination,
    onDestinationSelected: (DashboardDestination) -> Unit,
    selectedControl: ControlModule?,
    onControlSelected: (ControlModule?) -> Unit,
    selectedApp: String?,
    onAppSelected: (String?) -> Unit,
    installedApps: List<InstalledAppInfo>,
    navigationFocusRequesters: List<FocusRequester>,
    controlFocusRequesters: List<FocusRequester>,
    fanContent: @Composable () -> Unit,
    fanAction: @Composable () -> Unit,
    joystickContent: @Composable () -> Unit,
    joystickAction: @Composable () -> Unit,
    buttonLayoutContent: @Composable () -> Unit,
    buttonLayoutAction: @Composable () -> Unit,
    presetContent: @Composable () -> Unit,
    presetAction: @Composable () -> Unit,
    performanceContent: @Composable () -> Unit,
    performanceAction: @Composable () -> Unit,
    appProfileContent: @Composable (String) -> Unit,
    settingsContent: @Composable () -> Unit,
    permissionsContent: @Composable () -> Unit,
    footer: @Composable () -> Unit,
) {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = calculatePaneScaffoldDirective(adaptiveInfo)
    val navigationSuiteType = NavigationSuiteScaffoldDefaults.navigationSuiteType(adaptiveInfo)
    val isNavigationBar = navigationSuiteType == NavigationSuiteType.NavigationBar ||
        navigationSuiteType == NavigationSuiteType.ShortNavigationBarCompact ||
        navigationSuiteType == NavigationSuiteType.ShortNavigationBarMedium

    val colors = MaterialTheme.colorScheme
    val showBothPanes = directive.maxHorizontalPartitions > 1
    val paneColors = colors.dashboardSurfaceColors(showBothPanes)
    val navigationItemColors = if (showBothPanes && !isNavigationBar) {
        WideNavigationRailItemDefaults.colors(
            selectedIndicatorColor = colors.secondary,
            selectedIconColor = colors.onSecondary,
            selectedTextColorStartIconPosition = colors.onSecondary,
            selectedTextColorTopIconPosition = colors.onSurface,
        )
    } else null
    NavigationSuiteScaffold(
        modifier = if (isNavigationBar) Modifier.imePadding() else Modifier,
        navigationItems = {
            DashboardDestination.entries.forEachIndexed { index, destination ->
                val selected = destination == selectedDestination
                NavigationSuiteItem(
                    selected = selected,
                    colors = navigationItemColors,
                    onClick = { onDestinationSelected(destination) },
                    icon = {
                        Icon(
                            painter = painterResource(
                                if (selected) destination.filledIcon else destination.outlinedIcon
                            ),
                            contentDescription = null,
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(destination.label),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier
                        .focusRequester(navigationFocusRequesters[index])
                        .focusProperties {
                            if (isNavigationBar) {
                                left = if (index == 0) {
                                    FocusRequester.Default
                                } else {
                                    navigationFocusRequesters[index - 1]
                                }
                                right = if (index == DashboardDestination.entries.lastIndex) {
                                    FocusRequester.Default
                                } else {
                                    navigationFocusRequesters[index + 1]
                                }
                            } else {
                                up = if (index == 0) {
                                    FocusRequester.Cancel
                                } else {
                                    navigationFocusRequesters[index - 1]
                                }
                                down = if (index == DashboardDestination.entries.lastIndex) {
                                    FocusRequester.Cancel
                                } else {
                                    navigationFocusRequesters[index + 1]
                                }
                            }
                        },
                    navigationSuiteType = navigationSuiteType,
                )
            }
        },
        navigationSuiteType = navigationSuiteType,
        navigationSuiteColors = NavigationSuiteDefaults.colors(
            shortNavigationBarContainerColor = colors.surfaceContainer,
            wideNavigationRailColors = WideNavigationRailDefaults.colors(containerColor = paneColors.rail),
            navigationBarContainerColor = colors.surfaceContainer,
            navigationRailContainerColor = paneColors.rail,
        ),
        navigationItemVerticalArrangement = Arrangement.Center,
        containerColor = paneColors.list,
    ) {
        when (selectedDestination) {
            DashboardDestination.CONTROLS -> ControlsPage(
                paneColors = paneColors,
                selectedControl = selectedControl,
                onControlSelected = onControlSelected,
                directive = directive,
                controlFocusRequesters = controlFocusRequesters,
                fanContent = fanContent,
                fanAction = fanAction,
                joystickContent = joystickContent,
                joystickAction = joystickAction,
                buttonLayoutContent = buttonLayoutContent,
                buttonLayoutAction = buttonLayoutAction,
                presetContent = presetContent,
                presetAction = presetAction,
                performanceContent = performanceContent,
                performanceAction = performanceAction,
            )

            DashboardDestination.APPS -> AppsPage(
                paneColors = paneColors,
                selectedApp = selectedApp,
                onAppSelected = onAppSelected,
                installedApps = installedApps,
                directive = directive,
                appProfileContent = appProfileContent,
            )

            DashboardDestination.SETTINGS -> DashboardPage(
                title = stringResource(R.string.nav_access),
            ) {
                settingsContent()
            }

            DashboardDestination.PERMISSIONS -> DashboardPage(
                title = stringResource(R.string.nav_permissions),
            ) {
                permissionsContent()
                Spacer(Modifier.size(32.dp))
                footer()
            }
        }
    }
}

/** Material owns app-bar measurement, scroll, FAB placement and system insets. */
@Composable
private fun DashboardPane(
    title: String,
    detail: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingAction: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val smallBar = detail || LocalConfiguration.current.screenHeightDp < 600
    val scroll = if (smallBar) {
        TopAppBarDefaults.pinnedScrollBehavior()
    } else {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }
    val titleContent: @Composable () -> Unit = {
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val barColors = TopAppBarDefaults.topAppBarColors(containerColor = containerColor)
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
        containerColor = containerColor,
        topBar = {
            if (smallBar) {
                TopAppBar(
                    title = titleContent,
                    navigationIcon = {
                        if (onBack != null) IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_to_list))
                        }
                    },
                    actions = actions,
                    colors = barColors,
                    scrollBehavior = scroll,
                )
            } else {
                MediumFlexibleTopAppBar(
                    title = titleContent,
                    actions = actions,
                    colors = barColors,
                    scrollBehavior = scroll,
                )
            }
        },
        floatingActionButton = floatingAction,
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).focusGroup()) {
            FocusScrollMargin { content() }
        }
    }
}

@Composable
private fun DashboardPage(title: String, content: @Composable () -> Unit) {
    DashboardPane(title) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(vertical = 12.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun DashboardListDetail(
    directive: PaneScaffoldDirective,
    hasSelection: Boolean,
    onBack: () -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable (onBack: (() -> Unit)?) -> Unit,
) {
    val singlePane = directive.maxHorizontalPartitions == 1
    val role = if (hasSelection) ListDetailPaneScaffoldRole.Detail else ListDetailPaneScaffoldRole.List
    val value = calculateThreePaneScaffoldValue(
        maxHorizontalPartitions = directive.maxHorizontalPartitions.coerceAtMost(2),
        adaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(),
        currentDestination = ThreePaneScaffoldDestinationItem<Nothing>(role),
    )
    BackHandler(enabled = singlePane && hasSelection, onBack = onBack)
    ListDetailPaneScaffold(
        directive = directive,
        value = value,
        listPane = { AnimatedPane(Modifier.preferredWidth(320.dp)) { list() } },
        detailPane = { AnimatedPane { detail(if (singlePane) onBack else null) } },
    )
}

@Composable
private fun ControlsPage(
    paneColors: DashboardSurfaceColors,
    selectedControl: ControlModule?,
    onControlSelected: (ControlModule?) -> Unit,
    directive: PaneScaffoldDirective,
    controlFocusRequesters: List<FocusRequester>,
    fanContent: @Composable () -> Unit,
    fanAction: @Composable () -> Unit,
    joystickContent: @Composable () -> Unit,
    joystickAction: @Composable () -> Unit,
    buttonLayoutContent: @Composable () -> Unit,
    buttonLayoutAction: @Composable () -> Unit,
    presetContent: @Composable () -> Unit,
    presetAction: @Composable () -> Unit,
    performanceContent: @Composable () -> Unit,
    performanceAction: @Composable () -> Unit,
) {
    val wide = directive.maxHorizontalPartitions > 1
    val visibleControl = selectedControl ?: ControlModule.PRESET.takeIf { wide }
    var returnFocus by remember { mutableStateOf<ControlModule?>(null) }
    val inputMode = LocalInputModeManager.current
    DashboardListDetail(
        directive = directive,
        hasSelection = selectedControl != null,
        onBack = {
            if (inputMode.inputMode == InputMode.Keyboard) returnFocus = selectedControl
            onControlSelected(null)
        },
        list = {
            ControlListPane(visibleControl, onControlSelected, controlFocusRequesters, paneColors)
            LaunchedEffect(returnFocus) {
                returnFocus?.let { controlFocusRequesters[it.ordinal].requestFocus() }
                returnFocus = null
            }
        },
    ) { back ->
        if (visibleControl != null) {
            key(visibleControl) {
                DashboardPane(
                    title = stringResource(visibleControl.label),
                    containerColor = paneColors.detail,
                    detail = true,
                    onBack = back,
                    floatingAction = when (visibleControl) {
                        ControlModule.FAN -> fanAction
                        ControlModule.JOYSTICK -> joystickAction
                        ControlModule.BUTTON_LAYOUT -> buttonLayoutAction
                        ControlModule.PRESET -> presetAction
                        ControlModule.CORE -> performanceAction
                    },
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    ) {
                        when (visibleControl) {
                            ControlModule.FAN -> fanContent()
                            ControlModule.JOYSTICK -> joystickContent()
                            ControlModule.BUTTON_LAYOUT -> buttonLayoutContent()
                            ControlModule.PRESET -> presetContent()
                            ControlModule.CORE -> performanceContent()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlListPane(
    selectedControl: ControlModule?,
    onControlSelected: (ControlModule) -> Unit,
    focusRequesters: List<FocusRequester>,
    paneColors: DashboardSurfaceColors,
) {
    DashboardPane(title = stringResource(R.string.control_title), containerColor = paneColors.list) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            ControlModuleRow(
                control = ControlModule.PRESET,
                containerColor = paneColors.listItem,
                index = 0,
                count = 1,
                selected = selectedControl == ControlModule.PRESET,
                modifier = Modifier
                    .focusRequester(focusRequesters[ControlModule.PRESET.ordinal])
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = focusRequesters[ControlModule.FAN.ordinal]
                    },
                onClick = { onControlSelected(ControlModule.PRESET) },
            )
            Spacer(Modifier.size(12.dp))
            val standardControls = listOf(
                ControlModule.FAN,
                ControlModule.JOYSTICK,
                ControlModule.BUTTON_LAYOUT,
                ControlModule.CORE,
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                standardControls.forEachIndexed { index, control ->
                    ControlModuleRow(
                        control = control,
                        containerColor = paneColors.listItem,
                        index = index,
                        count = standardControls.size,
                        selected = control == selectedControl,
                        modifier = Modifier
                            .focusRequester(focusRequesters[control.ordinal])
                            .focusProperties {
                                up = if (index == 0) {
                                    focusRequesters[ControlModule.PRESET.ordinal]
                                } else {
                                    focusRequesters[standardControls[index - 1].ordinal]
                                }
                                down = if (index == standardControls.lastIndex) {
                                    FocusRequester.Default
                                } else {
                                    focusRequesters[standardControls[index + 1].ordinal]
                                }
                            },
                        onClick = { onControlSelected(control) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlModuleRow(
    control: ControlModule,
    containerColor: Color,
    index: Int,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        colors = settingsSegmentedColors(containerColor),
        modifier = modifier
            .fillMaxWidth()
            .bringIntoViewOnFocus(),
        shapes = settingsSegmentedShapes(
            index = index,
            count = count,
        ),
        leadingContent = { Icon(painterResource(control.icon), contentDescription = null) },
        trailingContent = {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
            )
        },
        content = {
            Text(
                text = stringResource(control.label),
                style = if (selected) {
                    MaterialTheme.typography.titleMediumEmphasized
                } else {
                    MaterialTheme.typography.titleMedium
                },
            )
        },
    )
}

@Composable
private fun AppsPage(
    paneColors: DashboardSurfaceColors,
    selectedApp: String?,
    onAppSelected: (String?) -> Unit,
    installedApps: List<InstalledAppInfo>,
    directive: PaneScaffoldDirective,
    appProfileContent: @Composable (String) -> Unit,
) {
    var returnFocus by remember { mutableStateOf<String?>(null) }
    val inputMode = LocalInputModeManager.current
    DashboardListDetail(
        directive = directive,
        hasSelection = selectedApp != null,
        onBack = {
            if (inputMode.inputMode == InputMode.Keyboard) returnFocus = selectedApp
            onAppSelected(null)
        },
        list = {
            AppListPane(
                selectedApp, installedApps, onAppSelected,
                paneColors = paneColors,
                returnFocus = returnFocus, onFocusRestored = { returnFocus = null },
                listActive = selectedApp == null || directive.maxHorizontalPartitions > 1,
            )
        },
    ) { back ->
        if (selectedApp != null) {
            key(selectedApp) {
                DashboardPane(
                    title = installedApps.firstOrNull { it.packageName == selectedApp }?.label ?: selectedApp,
                    containerColor = paneColors.detail,
                    detail = true,
                    onBack = back,
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    ) { appProfileContent(selectedApp) }
                }
            }
        } else if (directive.maxHorizontalPartitions > 1) {
            Box(
                Modifier.fillMaxSize().background(paneColors.detail).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.apps_summary), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AppListPane(
    selectedApp: String?,
    installedApps: List<InstalledAppInfo>,
    onAppSelected: (String) -> Unit,
    paneColors: DashboardSurfaceColors,
    returnFocus: String?,
    onFocusRestored: () -> Unit,
    listActive: Boolean,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var appFilter by rememberSaveable { mutableStateOf(AppListFilter.GAME) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    var searchFieldFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }
    var focusSearch by remember { mutableStateOf(false) }
    val filteredApps = remember(installedApps, query, appFilter) {
        val normalized = query.trim()
        installedApps.filter { app ->
            val matchesCategory = when (appFilter) {
                AppListFilter.GAME -> app.isGame
                AppListFilter.OTHER -> !app.isGame
                AppListFilter.ALL -> true
            }
            val matchesQuery = normalized.isEmpty() ||
                app.label.contains(normalized, ignoreCase = true) ||
                app.packageName.contains(normalized, ignoreCase = true)
            matchesQuery && (normalized.isNotEmpty() || matchesCategory)
        }
    }
    LaunchedEffect(focusSearch) {
        if (focusSearch) {
            searchFocusRequester.requestFocus()
            focusSearch = false
        }
    }
    BackHandler(enabled = listActive && (searchFieldFocused || searchExpanded)) {
        keyboardController?.hide()
        focusManager.clearFocus()
        searchExpanded = false
        query = ""
    }
    DashboardPane(title = stringResource(R.string.nav_apps), containerColor = paneColors.list, actions = {
        IconButton(
            onClick = {
                searchExpanded = true
                focusSearch = true
            },
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = stringResource(R.string.search_apps),
            )
        }
        Box {
            IconButton(
                onClick = { filterMenuExpanded = true },
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_filter_alt),
                    contentDescription = stringResource(R.string.filter_apps),
                    tint = if (appFilter == AppListFilter.ALL) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            DropdownMenu(
                expanded = filterMenuExpanded,
                onDismissRequest = { filterMenuExpanded = false },
            ) {
                val filters = listOf(
                    AppListFilter.GAME to R.string.filter_games,
                    AppListFilter.OTHER to R.string.filter_other,
                    AppListFilter.ALL to R.string.filter_all,
                )
                filters.forEach { (filter, label) ->
                    val selected = appFilter == filter
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = {
                            appFilter = filter
                            filterMenuExpanded = false
                        },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (searchExpanded) {
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                        .onFocusChanged { searchFieldFocused = it.isFocused },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    placeholder = { Text(stringResource(R.string.search_apps)) },
                    shape = MaterialTheme.shapes.extraLarge,
                )
            }
            if (filteredApps.isEmpty()) {
                Text(stringResource(R.string.no_apps_found), Modifier.padding(16.dp))
            } else {
                val state = rememberLazyListState()
                LaunchedEffect(returnFocus, filteredApps) {
                    if (returnFocus == null) return@LaunchedEffect
                    val index = filteredApps.indexOfFirst { it.packageName == returnFocus }
                    if (index < 0) onFocusRestored()
                    else if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
                }
                LazyColumn(
                    state = state,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    itemsIndexed(filteredApps, key = { _, app -> app.packageName }) { index, app ->
                        val restoreRequester = remember { FocusRequester() }
                        if (app.packageName == returnFocus) {
                            LaunchedEffect(returnFocus) {
                                restoreRequester.requestFocus()
                                onFocusRestored()
                            }
                        }
                        SegmentedListItem(
                            selected = selectedApp == app.packageName,
                            colors = settingsSegmentedColors(paneColors.listItem),
                            onClick = {
                                if (searchFieldFocused) focusManager.clearFocus()
                                keyboardController?.hide()
                                onAppSelected(app.packageName)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(restoreRequester)
                                .bringIntoViewOnFocus(),
                            shapes = settingsSegmentedShapes(
                                index = index,
                                count = filteredApps.size,
                            ),
                            leadingContent = {
                                app.icon?.let { bitmap ->
                                    Image(
                                        bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape),
                                    )
                                }
                            },
                            supportingContent = {
                                Text(
                                    text = app.profileSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                Icon(Icons.Default.ChevronRight, contentDescription = null)
                            },
                            content = {
                                Text(
                                    text = app.label,
                                    style = if (selectedApp == app.packageName) {
                                        MaterialTheme.typography.titleMediumEmphasized
                                    } else {
                                        MaterialTheme.typography.titleMedium
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
