@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class,
)

package io.github.zhucebuliaomax.retrocontrol.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.designsystem.FocusScrollMargin
import io.github.zhucebuliaomax.retrocontrol.designsystem.LocalSettingsItemContainerColor
import io.github.zhucebuliaomax.retrocontrol.designsystem.bringIntoViewOnFocus
import io.github.zhucebuliaomax.retrocontrol.designsystem.settingsSegmentedColors
import io.github.zhucebuliaomax.retrocontrol.designsystem.settingsSegmentedShapes
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

internal enum class AppListFilter(@param:StringRes val label: Int) {
    GAME(R.string.filter_games),
    OTHER(R.string.nav_apps),
    ALL(R.string.filter_all),
}

internal fun filterInstalledApps(
    apps: List<InstalledAppInfo>,
    filter: AppListFilter,
    query: String,
): List<InstalledAppInfo> {
    val term = query.trim()
    if (term.isNotEmpty()) return apps.filter {
        it.label.contains(term, ignoreCase = true) || it.packageName.contains(term, ignoreCase = true)
    }
    return when (filter) {
        AppListFilter.ALL -> apps
        AppListFilter.GAME -> apps.filter { it.isGame }
        AppListFilter.OTHER -> apps.filterNot { it.isGame }
    }
}

internal data class DashboardSurfaceColors(
    val navigation: Color,
    val list: Color,
    val listItem: Color,
    val detail: Color,
)

internal fun ColorScheme.dashboardSurfaceColors(hasRail: Boolean) = DashboardSurfaceColors(
    navigation = surfaceContainer,
    list = if (hasRail) surfaceContainer else surfaceBright,
    listItem = if (hasRail) surfaceBright else surfaceContainer,
    detail = surfaceBright,
)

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
    TOOLS(
        R.string.nav_tools,
        R.drawable.nav_tools_outlined,
        R.drawable.nav_tools_filled,
    ),
    SETTINGS(
        R.string.nav_access,
        R.drawable.nav_access_outlined,
        R.drawable.nav_access_filled,
    ),
}

internal enum class SettingsSubPage(@param:StringRes val label: Int) {
    PERMISSIONS(R.string.nav_permissions),
    TILES(R.string.nav_tiles),
}

internal fun initialDashboardLocation(
    startOnAccess: Boolean,
): Pair<DashboardDestination, SettingsSubPage?> = if (startOnAccess) {
    DashboardDestination.SETTINGS to SettingsSubPage.PERMISSIONS
} else {
    DashboardDestination.CONTROLS to null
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
    selectedSettingsPage: SettingsSubPage?,
    onSettingsPageSelected: (SettingsSubPage?) -> Unit,
    installedApps: List<InstalledAppInfo>,
    cachedAppIcon: (String) -> ImageBitmap? = { null },
    loadAppIcon: suspend (String) -> ImageBitmap? = { null },
    navigationFocusRequesters: List<FocusRequester>,
    controlFocusRequesters: List<FocusRequester>,
    settingsPageFocusRequesters: List<FocusRequester>,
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
    toolsContent: @Composable () -> Unit,
    toolsAction: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    permissionsContent: @Composable () -> Unit,
    tilesContent: @Composable () -> Unit,
    footer: @Composable () -> Unit,
) {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = calculatePaneScaffoldDirective(adaptiveInfo)
    val navigationSuiteType = NavigationSuiteScaffoldDefaults.navigationSuiteType(adaptiveInfo)
    val isNavigationBar = navigationSuiteType == NavigationSuiteType.NavigationBar ||
        navigationSuiteType == NavigationSuiteType.ShortNavigationBarCompact ||
        navigationSuiteType == NavigationSuiteType.ShortNavigationBarMedium

    val paneColors = MaterialTheme.colorScheme.dashboardSurfaceColors(hasRail = !isNavigationBar)
    NavigationSuiteScaffold(
        modifier = Modifier
            .background(paneColors.list)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .clipToBounds()
            .then(if (isNavigationBar) Modifier.imePadding() else Modifier),
        navigationItems = {
            DashboardDestination.entries.forEachIndexed { index, destination ->
                val selected = destination == selectedDestination
                NavigationSuiteItem(
                    selected = selected,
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
            shortNavigationBarContainerColor = paneColors.navigation,
            wideNavigationRailColors = WideNavigationRailDefaults.colors(containerColor = paneColors.navigation),
            navigationBarContainerColor = paneColors.navigation,
            navigationRailContainerColor = paneColors.navigation,
        ),
        navigationItemVerticalArrangement = Arrangement.Center,
        containerColor = paneColors.navigation,
    ) {
        CompositionLocalProvider(LocalBlockDownFocusExit provides !isNavigationBar) {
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
                    cachedAppIcon = cachedAppIcon,
                    loadAppIcon = loadAppIcon,
                    directive = directive,
                    appProfileContent = appProfileContent,
                )

                DashboardDestination.TOOLS -> DashboardPage(
                    title = stringResource(R.string.nav_tools),
                    pageColor = paneColors.list,
                    itemColor = paneColors.listItem,
                    floatingAction = toolsAction,
                ) {
                    toolsContent()
                }

                DashboardDestination.SETTINGS -> SettingsPage(
                    paneColors = paneColors,
                    selectedPage = selectedSettingsPage,
                    onPageSelected = onSettingsPageSelected,
                    directive = directive,
                    pageFocusRequesters = settingsPageFocusRequesters,
                    settingsContent = settingsContent,
                    permissionsContent = permissionsContent,
                    tilesContent = tilesContent,
                    footer = footer,
                )
            }
        }
    }
}

private val LocalBlockDownFocusExit = staticCompositionLocalOf { false }

internal fun shouldBlockPaneFocusExit(
    direction: FocusDirection,
    blockDownExit: Boolean,
): Boolean = when (direction) {
    FocusDirection.Up -> true
    FocusDirection.Down -> blockDownExit
    else -> false
}

private fun Modifier.keepVerticalFocusInPane(blockDownExit: Boolean): Modifier = focusProperties {
    onExit = {
        if (shouldBlockPaneFocusExit(requestedFocusDirection, blockDownExit)) {
            cancelFocusChange()
        }
    }
}

@Composable
private fun DashboardPane(
    pageColor: Color,
    modifier: Modifier = Modifier,
    itemColor: Color? = null,
    topBar: @Composable () -> Unit = {},
    floatingAction: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val blockDownExit = LocalBlockDownFocusExit.current
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .keepVerticalFocusInPane(blockDownExit = blockDownExit)
            .focusGroup(),
        containerColor = pageColor,
        topBar = topBar,
        floatingActionButton = floatingAction,
    ) { insets ->
        Box(Modifier.fillMaxSize().consumeWindowInsets(insets)) {
            CompositionLocalProvider(LocalSettingsItemContainerColor provides itemColor) {
                FocusScrollMargin(topInset = insets.calculateTopPadding()) { content(insets) }
            }
        }
    }
}

@Composable
private fun DashboardPage(
    title: String,
    pageColor: Color,
    itemColor: Color,
    contentModifier: Modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    floatingAction: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    DashboardPane(
        pageColor = pageColor,
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        itemColor = itemColor,
        floatingAction = floatingAction,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = pageColor,
                    scrolledContainerColor = pageColor,
                ),
                scrollBehavior = scroll,
            )
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(contentModifier) { content() }
        }
    }
}

@Composable
private fun DashboardDetailPage(
    title: String,
    pageColor: Color,
    contentModifier: Modifier,
    floatingAction: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    DashboardPane(pageColor = pageColor, floatingAction = floatingAction) { insets ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets)) {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
            Column(contentModifier) { content() }
        }
    }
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
    var returnFocus by remember { mutableStateOf<ControlModule?>(null) }
    val inputMode = LocalInputModeManager.current
    DashboardListDetail(
        directive = directive,
        detailColor = paneColors.detail,
        selected = selectedControl,
        onBack = {
            if (inputMode.inputMode == InputMode.Keyboard) returnFocus = selectedControl
            onControlSelected(null)
        },
        list = {
            ControlListPane(selectedControl, onControlSelected, controlFocusRequesters, paneColors)
            LaunchedEffect(returnFocus) {
                returnFocus?.let { controlFocusRequesters[it.ordinal].requestFocus() }
                returnFocus = null
            }
        },
    ) { control ->
        DashboardDetailPage(
            title = stringResource(control.label),
            contentModifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            pageColor = paneColors.detail,
            floatingAction = when (control) {
                ControlModule.FAN -> fanAction
                ControlModule.JOYSTICK -> joystickAction
                ControlModule.BUTTON_LAYOUT -> buttonLayoutAction
                ControlModule.PRESET -> presetAction
                ControlModule.CORE -> performanceAction
            },
        ) {
            when (control) {
                ControlModule.FAN -> fanContent()
                ControlModule.JOYSTICK -> joystickContent()
                ControlModule.BUTTON_LAYOUT -> buttonLayoutContent()
                ControlModule.PRESET -> presetContent()
                ControlModule.CORE -> performanceContent()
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
    DashboardPage(
        title = stringResource(R.string.control_title),
        pageColor = paneColors.list,
        itemColor = paneColors.listItem,
        contentModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ControlModuleRow(
            control = ControlModule.PRESET,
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

@Composable
private fun ControlModuleRow(
    control: ControlModule,
    index: Int,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        colors = settingsSegmentedColors(),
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
    cachedAppIcon: (String) -> ImageBitmap? = { null },
    loadAppIcon: suspend (String) -> ImageBitmap? = { null },
    directive: PaneScaffoldDirective,
    appProfileContent: @Composable (String) -> Unit,
) {
    var returnFocus by remember { mutableStateOf<String?>(null) }
    DashboardListDetail(
        directive = directive,
        detailColor = paneColors.detail,
        selected = selectedApp,
        onBack = {
            returnFocus = selectedApp
            onAppSelected(null)
        },
        list = {
            AppListPane(
                selectedApp = selectedApp,
                installedApps = installedApps,
                onAppSelected = onAppSelected,
                paneColors = paneColors,
                returnFocus = returnFocus,
                onFocusRestored = { returnFocus = null },
                cachedAppIcon = cachedAppIcon,
                loadAppIcon = loadAppIcon,
            )
        },
    ) { app ->
        DashboardDetailPage(
            title = installedApps.firstOrNull { it.packageName == app }?.label ?: app,
            contentModifier = Modifier.fillMaxWidth().padding(16.dp),
            pageColor = paneColors.detail,
        ) {
            appProfileContent(app)
        }
    }
}

@Composable
private fun SettingsPage(
    paneColors: DashboardSurfaceColors,
    selectedPage: SettingsSubPage?,
    onPageSelected: (SettingsSubPage?) -> Unit,
    directive: PaneScaffoldDirective,
    pageFocusRequesters: List<FocusRequester>,
    settingsContent: @Composable () -> Unit,
    permissionsContent: @Composable () -> Unit,
    tilesContent: @Composable () -> Unit,
    footer: @Composable () -> Unit,
) {
    var returnFocus by remember { mutableStateOf<SettingsSubPage?>(null) }
    val inputMode = LocalInputModeManager.current
    DashboardListDetail(
        directive = directive,
        detailColor = paneColors.detail,
        selected = selectedPage,
        onBack = {
            if (inputMode.inputMode == InputMode.Keyboard) returnFocus = selectedPage
            onPageSelected(null)
        },
        list = {
            DashboardPage(
                title = stringResource(R.string.nav_access),
                pageColor = paneColors.list,
                itemColor = paneColors.listItem,
            ) {
                settingsContent()
                Spacer(Modifier.size(32.dp))
                footer()
            }
            LaunchedEffect(returnFocus) {
                returnFocus?.let { pageFocusRequesters[it.ordinal].requestFocus() }
                returnFocus = null
            }
        },
    ) { page ->
        DashboardDetailPage(
            title = stringResource(page.label),
            contentModifier = Modifier.fillMaxWidth().padding(16.dp),
            pageColor = paneColors.detail,
        ) {
            when (page) {
                SettingsSubPage.PERMISSIONS -> permissionsContent()
                SettingsSubPage.TILES -> tilesContent()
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
    cachedAppIcon: (String) -> ImageBitmap? = { null },
    loadAppIcon: suspend (String) -> ImageBitmap? = { null },
) {
    val search = rememberTextFieldState()
    val query = search.text.toString()
    var appFilter by rememberSaveable { mutableStateOf(AppListFilter.GAME) }
    var searchFieldFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val finishEditing = {
        keyboardController?.hide()
        if (searchFieldFocused) focusManager.clearFocus()
    }
    val filteredApps = remember(installedApps, query, appFilter) {
        filterInstalledApps(installedApps, appFilter, query)
    }
    BackHandler(enabled = selectedApp == null && query.isNotEmpty()) {
        search.clearText()
        finishEditing()
    }
    val state = rememberLazyListState()
    val resultsFocus = remember { FocusRequester() }
    val returningRowFocus = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(state, search) {
        snapshotFlow { search.text.toString() to appFilter }.drop(1).collect { state.scrollToItem(0) }
    }
    LaunchedEffect(returnFocus, filteredApps) {
        if (returnFocus == null) return@LaunchedEffect
        val index = filteredApps.indexOfFirst { it.packageName == returnFocus }
        if (index >= 0) {
            if (state.layoutInfo.visibleItemsInfo.none { it.key == returnFocus }) {
                state.scrollToItem(index)
                snapshotFlow { state.layoutInfo.visibleItemsInfo.any { it.key == returnFocus } }.first { it }
            }
            if (inputMode.inputMode == InputMode.Keyboard) returningRowFocus.requestFocus()
        }
        onFocusRestored()
    }
    DashboardPane(
        pageColor = paneColors.list,
        itemColor = paneColors.listItem,
        topBar = {
            AppSearchHeader(
                search = search,
                filter = appFilter,
                pageColor = paneColors.list,
                resultsFocus = if (filteredApps.isEmpty()) FocusRequester.Default else resultsFocus,
                onFocusChanged = { searchFieldFocused = it },
                onSubmit = finishEditing,
                onSelectFilter = {
                    appFilter = it
                    search.clearText()
                    finishEditing()
                },
            )
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().focusRequester(resultsFocus),
            state = state,
            contentPadding = insets + PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            if (filteredApps.isEmpty()) {
                item { Text(stringResource(R.string.no_apps_found), Modifier.padding(16.dp)) }
            } else {
                itemsIndexed(filteredApps, key = { _, app -> app.packageName }) { index, app ->
                    val restoreFocus = if (app.packageName == returnFocus) {
                        Modifier.focusRequester(returningRowFocus)
                    } else Modifier
                    SegmentedListItem(
                        selected = selectedApp == app.packageName,
                        colors = settingsSegmentedColors(),
                        onClick = {
                            finishEditing()
                            onAppSelected(app.packageName)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .then(restoreFocus)
                            .bringIntoViewOnFocus(),
                        shapes = settingsSegmentedShapes(
                            index = index,
                            count = filteredApps.size,
                        ),
                        leadingContent = {
                            LazyAppIcon(
                                packageName = app.packageName,
                                cachedAppIcon = cachedAppIcon,
                                loadAppIcon = loadAppIcon,
                            )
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

@Composable
private fun LazyAppIcon(
    packageName: String,
    cachedAppIcon: (String) -> ImageBitmap?,
    loadAppIcon: suspend (String) -> ImageBitmap?,
) {
    var bitmap by remember(packageName) { mutableStateOf(cachedAppIcon(packageName)) }
    LaunchedEffect(packageName) {
        if (bitmap == null) {
            bitmap = loadAppIcon(packageName)
        }
    }
    val iconModifier = Modifier
        .size(42.dp)
        .clip(CircleShape)
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = iconModifier,
        )
    } else {
        Box(
            modifier = iconModifier.background(
                MaterialTheme.colorScheme.surfaceContainerHighest
            ),
        )
    }
}

@Composable
private fun AppSearchHeader(
    search: TextFieldState,
    filter: AppListFilter,
    pageColor: Color,
    resultsFocus: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onSelectFilter: (AppListFilter) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .background(pageColor)
            .pointerInput(Unit) {} // Block taps on list rows scrolled behind the header.
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Results are already displayed inline in the pane.
        val searchColor = SearchBarDefaults.colors().containerColor
        SearchBarDefaults.InputField(
            textFieldState = search,
            searchBarState = rememberSearchBarState(),
            onSearch = { onSubmit() },
            keyboardOptions = KeyboardOptions(showKeyboardOnFocus = false),
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth()
                .onFocusChanged { onFocusChanged(it.isFocused) },
            colors = SearchBarDefaults.inputFieldColors(
                focusedContainerColor = searchColor,
                unfocusedContainerColor = searchColor,
            ),
            placeholder = { Text(stringResource(R.string.search_apps)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (search.text.isNotEmpty()) {
                {
                    IconButton(onClick = { search.clearText() }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear_search))
                    }
                }
            } else null,
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (category in AppListFilter.entries) {
                val selected = filter == category
                FilterChip(
                    selected = selected,
                    onClick = { onSelectFilter(category) },
                    modifier = Modifier.focusProperties { down = resultsFocus }
                        .semantics { role = Role.RadioButton },
                    label = { Text(stringResource(category.label)) },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                Icons.Default.Check, contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        }
                    } else null,
                )
            }
        }
    }
}
