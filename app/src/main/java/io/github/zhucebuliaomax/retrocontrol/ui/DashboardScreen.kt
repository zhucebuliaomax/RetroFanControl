@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.zhucebuliaomax.retrocontrol.ui

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.json.JSONObject
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.BuildConfig
import io.github.zhucebuliaomax.retrocontrol.RootAccessManager
import io.github.zhucebuliaomax.retrocontrol.data.ControlItemJson
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.AppProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.displayName
import io.github.zhucebuliaomax.retrocontrol.designsystem.FocusScrollMargin
import io.github.zhucebuliaomax.retrocontrol.designsystem.SettingsSegmentGroup
import io.github.zhucebuliaomax.retrocontrol.designsystem.bringIntoViewOnFocus
import io.github.zhucebuliaomax.retrocontrol.designsystem.settingsSegmentedColors
import io.github.zhucebuliaomax.retrocontrol.designsystem.settingsSegmentedShapes
import io.github.zhucebuliaomax.retrocontrol.feature.authorization.AuthorizationManagementSection
import io.github.zhucebuliaomax.retrocontrol.feature.authorization.AuthorizationUiState
import io.github.zhucebuliaomax.retrocontrol.feature.authorization.PermissionsManagementSection
import io.github.zhucebuliaomax.retrocontrol.feature.authorization.PermissionsUiState
import io.github.zhucebuliaomax.retrocontrol.feature.authorization.R as AuthorizationR
import io.github.zhucebuliaomax.retrocontrol.feature.fan.FanProfileItemUiState
import io.github.zhucebuliaomax.retrocontrol.feature.fan.FanProfileSectionState
import io.github.zhucebuliaomax.retrocontrol.feature.fan.FanProfilesSection
import io.github.zhucebuliaomax.retrocontrol.feature.fan.FanProfilesAddCurveButton
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickProfileEditorDialog
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickProfileUiState
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickProfilesSection
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.AddJoystickProfileButton
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickRgbMode
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.R as JoystickR
import io.github.zhucebuliaomax.retrocontrol.hardware.TelemetrySnapshot
import io.github.zhucebuliaomax.retrocontrol.service.SystemControlService
import io.github.zhucebuliaomax.retrocontrol.tile.OverlayPermissionActivity
import io.github.zhucebuliaomax.retrocontrol.util.formatFanPercent
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class ExportListKind { PRESET, FAN, JOYSTICK, BUTTON_LAYOUT, PERFORMANCE }

private data class PendingExportFile(
    val itemName: String,
    val json: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    vm: DashboardViewModel = viewModel(),
    startOnAccess: Boolean = false,
    notificationPermissionResultCount: Int = 0,
    onProfileSwitchToastsEnabled: (Boolean) -> Unit = {},
    onRefreshRoot: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val hasRoot by RootAccessManager.hasRoot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    var pendingExportFiles by remember { mutableStateOf<List<PendingExportFile>>(emptyList()) }
    val exportItemsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val treeUri = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }
        if (treeUri != null) {
            val (exported, failed) = context.exportControlFiles(treeUri, pendingExportFiles)
            Toast.makeText(
                context,
                resources.getString(R.string.items_export_result, exported, failed),
                Toast.LENGTH_SHORT,
            ).show()
            pendingExportFiles = emptyList()
        }
    }
    var showResetDataDialog by remember { mutableStateOf(false) }
    var showRebootDialog by remember { mutableStateOf(false) }
    val exportDataLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val success = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")
                    ?.bufferedWriter()
                    ?.use { it.write(vm.exportAllData()) }
                    ?: error("Unable to open export file")
            }.isSuccess
            Toast.makeText(
                context,
                if (success) R.string.data_exported else R.string.data_transfer_failed,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val importDataLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val success = runCatching {
                val json = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    ?: error("Unable to open import file")
                when (JSONObject(json).optString("format")) {
                    "retro-control-data" -> vm.importAllData(json)
                    "retro-control-item", "fan-curve" -> {
                        val result = vm.importControlItems(listOf(json))
                        check(result.imported == 1 && result.failed == 0)
                    }
                    else -> error("Unsupported data file")
                }
            }.isSuccess
            Toast.makeText(
                context,
                if (success) R.string.data_imported else R.string.data_transfer_failed,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var editingProfileId by remember { mutableStateOf<String?>(null) }
    var editingUsbThermalCurve by remember { mutableStateOf(false) }
    var restoreFanCurveFocusId by remember { mutableStateOf<String?>(null) }
    var editingPresetId by remember { mutableStateOf<String?>(null) }
    var restorePresetFocusId by remember { mutableStateOf<String?>(null) }
    var editingJoystickProfileId by remember { mutableStateOf<String?>(null) }
    var restoreJoystickFocusId by remember { mutableStateOf<String?>(null) }
    var editingButtonLayoutProfileId by remember { mutableStateOf<String?>(null) }
    var restoreButtonLayoutFocusId by remember { mutableStateOf<String?>(null) }
    var editingPerformanceProfileId by remember { mutableStateOf<String?>(null) }
    var restorePerformanceFocusId by remember { mutableStateOf<String?>(null) }
    val initialLocation = remember(startOnAccess) { initialDashboardLocation(startOnAccess) }
    var selectedDestination by rememberSaveable {
        mutableStateOf(initialLocation.first)
    }
    var selectedControl by rememberSaveable { mutableStateOf<ControlModule?>(null) }
    var selectedApp by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedSettingsPage by rememberSaveable {
        mutableStateOf(initialLocation.second)
    }
    var lastBackPressedAt by remember { mutableLongStateOf(0L) }
    var notificationsEnabled by remember {
        mutableStateOf(context.areFanNotificationsEnabled())
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        notificationsEnabled = context.areFanNotificationsEnabled()
    }
    var overlayPermissionGranted by remember {
        mutableStateOf(Settings.canDrawOverlays(context))
    }
    val fanProfileIds = remember(state.fanConfig.catalog.profiles) {
        state.fanConfig.catalog.profiles.map { it.id }
    }
    val fanProfileFocusRequesters = remember(fanProfileIds) {
        List(fanProfileIds.size + 1) { FocusRequester() }
    }
    val addCurveFocusRequester = remember { FocusRequester() }
    val joystickProfileIds = remember(state.joystickProfiles.profiles) {
        state.joystickProfiles.profiles.map { it.id }
    }
    val joystickProfileFocusRequesters = remember(joystickProfileIds) {
        List(joystickProfileIds.size + 1) { FocusRequester() }
    }
    val addJoystickProfileFocusRequester = remember { FocusRequester() }
    val buttonLayoutProfileIds = remember(state.buttonLayoutProfiles.profiles) {
        state.buttonLayoutProfiles.profiles.map { it.id }
    }
    val buttonLayoutProfileFocusRequesters = remember(buttonLayoutProfileIds) {
        List(buttonLayoutProfileIds.size) { FocusRequester() }
    }
    val addButtonLayoutProfileFocusRequester = remember { FocusRequester() }
    val performanceProfileIds = remember(state.performanceProfiles.profiles) {
        state.performanceProfiles.profiles.map { it.id }
    }
    val performanceProfileFocusRequesters = remember(performanceProfileIds) {
        List(performanceProfileIds.size) { FocusRequester() }
    }
    val addPerformanceProfileFocusRequester = remember { FocusRequester() }
    val presetIds = remember(state.presetConfig.catalog.presets) {
        state.presetConfig.catalog.presets.map { it.id }
    }
    val presetFocusRequesters = remember(presetIds) {
        List(presetIds.size) { FocusRequester() }
    }
    val addPresetFocusRequester = remember { FocusRequester() }
    val toolsFocusRequesters = remember { List(4) { FocusRequester() } }
    val toolsRebootFabFocusRequester = remember { FocusRequester() }
    val settingsPageFocusRequesters = remember {
        List(SettingsSubPage.entries.size) { FocusRequester() }
    }
    val settingsFocusRequesters = remember { List(13) { FocusRequester() } }
    val permissionsFocusRequesters = remember { List(5) { FocusRequester() } }
    val githubFocusRequester = remember { FocusRequester() }
    val navigationFocusRequesters = remember {
        List(DashboardDestination.entries.size) { FocusRequester() }
    }
    val controlFocusRequesters = remember {
        List(ControlModule.entries.size) { FocusRequester() }
    }

    DisposableEffect(lifecycleOwner, context, hasRoot) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = context.areFanNotificationsEnabled()
                overlayPermissionGranted = Settings.canDrawOverlays(context)
                if (hasRoot) vm.refreshRp6Tweaks()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(selectedDestination, hasRoot) {
        if (selectedDestination == DashboardDestination.TOOLS && hasRoot && !state.rp6Tweaks.loaded) {
            vm.refreshRp6Tweaks()
        }
    }

    LaunchedEffect(notificationPermissionResultCount, context) {
        if (notificationPermissionResultCount > 0) {
            notificationsEnabled = context.areFanNotificationsEnabled()
        }
    }

    val pressBackAgainToExit = stringResource(R.string.press_back_again_to_exit)
    val offName = stringResource(R.string.fan_mode_off)
    val joystickOffName = stringResource(JoystickR.string.joystick_off)
    fun fanCurveName(profileId: String?): String = profileId
        ?.let { state.fanConfig.catalog.profile(it)?.displayName(context) }
        ?: offName
    fun joystickProfileName(profileId: String?): String = profileId
        ?.let { state.joystickProfiles.profile(it)?.name }
        ?: joystickOffName
    val unmanagedButtonLayoutName = stringResource(R.string.button_layout_unmanaged)
    fun buttonLayoutProfileName(profileId: String?): String = profileId
        ?.let { state.buttonLayoutProfiles.profile(it)?.name }
        ?: unmanagedButtonLayoutName
    val stockPerformanceName = stringResource(R.string.performance_stock)
    fun performanceProfileName(profileId: String?): String = profileId
        ?.let { state.performanceProfiles.profile(it)?.displayName(context) }
        ?: stockPerformanceName
    fun joystickProfileUi(profileId: String): JoystickProfileUiState? =
        state.joystickProfiles.profile(profileId)?.let { profile ->
            JoystickProfileUiState(
                id = profile.id,
                name = profile.name,
                mode = profile.mode,
                red = profile.red,
                green = profile.green,
                blue = profile.blue,
                brightness = profile.brightness,
            )
        }
    val presetItems = remember(
        state.presetConfig.catalog.presets,
        state.fanConfig.catalog,
        state.joystickProfiles,
        state.buttonLayoutProfiles,
        state.performanceProfiles,
        context,
        offName,
        joystickOffName,
        unmanagedButtonLayoutName,
        stockPerformanceName,
    ) {
        state.presetConfig.catalog.presets.map { preset ->
            PresetListItemUiState(
                id = preset.id,
                name = preset.displayName(context),
                isDefault = preset.id in ControlPresetCatalog.factoryIds,
                fanCurveName = fanCurveName(preset.fanCurveId),
                joystickProfileName = joystickProfileName(preset.joystickId),
                buttonLayoutName = buttonLayoutProfileName(preset.buttonLayoutId),
                performanceProfileName = performanceProfileName(preset.performanceProfileId),
            )
        }
    }
    val appsWithProfileSummaries = remember(
        state.installedApps,
        state.appProfiles,
        state.presetConfig,
        state.fanConfig.catalog,
        state.joystickProfiles,
        state.buttonLayoutProfiles,
        state.performanceProfiles,
        context,
        offName,
        joystickOffName,
        unmanagedButtonLayoutName,
        stockPerformanceName,
    ) {
        state.installedApps.map { app ->
            val profile = state.appProfiles[app.packageName]
            val effectivePreset = AppProfilePreferences.effectivePreset(
                profile = profile,
                presetConfig = state.presetConfig,
                isGame = app.isGame,
            )
            val summary = buildList {
                add(effectivePreset.displayName(context))
                profile?.fanCurveId?.let { add(fanCurveName(it)) }
                profile?.joystickId?.let { add(joystickProfileName(it)) }
                profile?.buttonLayoutId?.let { add(buttonLayoutProfileName(it)) }
                profile?.performanceProfileId?.let { add(performanceProfileName(it)) }
            }.joinToString(" · ")
            app.copy(profileSummary = summary)
        }
    }

    fun encodedPreset(presetId: String): String? {
        val preset = state.presetConfig.catalog.preset(presetId) ?: return null
        val fanCurve = state.fanConfig.catalog.profile(preset.fanCurveId)
            ?.let { it.displayName(context) to it }
        val joystick = state.joystickProfiles.profile(preset.joystickId)
        val buttonLayout = state.buttonLayoutProfiles.profile(preset.buttonLayoutId)
        val performance = state.performanceProfiles.profile(preset.performanceProfileId)
            ?.let { it.displayName(context) to it }
        return ControlItemJson.encodePreset(
            preset,
            fanCurve,
            joystick,
            buttonLayout,
            performance,
            name = preset.displayName(context),
        )
    }

    fun controlExportFiles(kind: ExportListKind, selectedIds: Set<String>?): List<PendingExportFile> =
        when (kind) {
            ExportListKind.PRESET -> state.presetConfig.catalog.presets
                .filter { selectedIds == null || it.id in selectedIds }
                .mapNotNull { preset ->
                    encodedPreset(preset.id)?.let {
                        PendingExportFile(preset.displayName(context), it)
                    }
                }
            ExportListKind.FAN -> state.fanConfig.catalog.profiles
                .filter { selectedIds == null || it.id in selectedIds }
                .map {
                    val name = it.displayName(context)
                    PendingExportFile(name, ControlItemJson.encodeFanCurve(name, it))
                }
            ExportListKind.JOYSTICK -> state.joystickProfiles.profiles
                .filter { selectedIds == null || it.id in selectedIds }
                .map { PendingExportFile(it.name, ControlItemJson.encodeJoystick(it)) }
            ExportListKind.BUTTON_LAYOUT -> state.buttonLayoutProfiles.profiles
                .filter { selectedIds == null || it.id in selectedIds }
                .map { PendingExportFile(it.name, ControlItemJson.encodeButtonLayout(it)) }
            ExportListKind.PERFORMANCE -> state.performanceProfiles.profiles
                .filter { selectedIds == null || it.id in selectedIds }
                .map {
                    val name = it.displayName(context)
                    PendingExportFile(name, ControlItemJson.encodePerformance(name, it))
                }
        }

    fun beginControlExport(kind: ExportListKind, selectedIds: Set<String>? = null) {
        pendingExportFiles = controlExportFiles(kind, selectedIds)
        exportItemsLauncher.launch(controlItemsExportDirectoryIntent())
    }

    BackHandler {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressedAt <= 2_000L) {
            (context as? Activity)?.finish()
        } else {
            lastBackPressedAt = now
            Toast.makeText(
                context,
                pressBackAgainToExit,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    LaunchedEffect(
        editingProfileId,
        restoreFanCurveFocusId,
        fanProfileIds,
    ) {
        val restoreId = restoreFanCurveFocusId
        if (editingProfileId == null && restoreId != null) {
            withFrameNanos { }
            val selectedIndex = fanProfileIds
                .indexOf(restoreId)
                .takeIf { it >= 0 }
                ?.plus(1)
                ?: 0
            fanProfileFocusRequesters[selectedIndex].requestFocus()
            restoreFanCurveFocusId = null
        }
    }

    LaunchedEffect(
        editingPerformanceProfileId,
        restorePerformanceFocusId,
        performanceProfileIds,
    ) {
        val restoreId = restorePerformanceFocusId
        if (editingPerformanceProfileId == null && restoreId != null) {
            withFrameNanos { }
            performanceProfileIds.indexOf(restoreId)
                .takeIf { it >= 0 }
                ?.let { performanceProfileFocusRequesters[it].requestFocus() }
            restorePerformanceFocusId = null
        }
    }

    LaunchedEffect(editingPresetId, restorePresetFocusId, presetIds) {
        val restoreId = restorePresetFocusId
        if (editingPresetId == null && restoreId != null) {
            withFrameNanos { }
            val index = presetIds.indexOf(restoreId).takeIf { it >= 0 } ?: 0
            presetFocusRequesters[index].requestFocus()
            restorePresetFocusId = null
        }
    }

    LaunchedEffect(
        editingJoystickProfileId,
        restoreJoystickFocusId,
        joystickProfileIds,
    ) {
        val restoreId = restoreJoystickFocusId
        if (editingJoystickProfileId == null && restoreId != null) {
            withFrameNanos { }
            val index = joystickProfileIds.indexOf(restoreId)
                .takeIf { it >= 0 }
                ?.plus(1)
                ?: 0
            joystickProfileFocusRequesters[index].requestFocus()
            restoreJoystickFocusId = null
        }
    }

    LaunchedEffect(
        editingButtonLayoutProfileId,
        restoreButtonLayoutFocusId,
        buttonLayoutProfileIds,
    ) {
        val restoreId = restoreButtonLayoutFocusId
        if (editingButtonLayoutProfileId == null && restoreId != null) {
            withFrameNanos { }
            buttonLayoutProfileIds.indexOf(restoreId)
                .takeIf { it >= 0 }
                ?.let { buttonLayoutProfileFocusRequesters[it].requestFocus() }
            restoreButtonLayoutFocusId = null
        }
    }

    DisposableEffect(editingJoystickProfileId, context) {
        val profileId = editingJoystickProfileId
        if (profileId != null) {
            SystemControlService.previewJoystickProfile(context, profileId)
        }
        onDispose {
            if (profileId != null) {
                SystemControlService.stopJoystickProfilePreview(context)
            }
        }
    }

    DisposableEffect(editingProfileId, context) {
        val profileId = editingProfileId
        if (profileId != null) {
            SystemControlService.previewFanProfile(context, profileId)
        }
        onDispose {
            if (profileId != null) {
                SystemControlService.stopFanProfilePreview(context)
            }
        }
    }

    AdaptiveDashboardScaffold(
        selectedDestination = selectedDestination,
        onDestinationSelected = {
            selectedDestination = it
            selectedControl = null
            selectedApp = null
            selectedSettingsPage = null
        },
        selectedControl = selectedControl,
        onControlSelected = { selectedControl = it },
        selectedApp = selectedApp,
        selectedSettingsPage = selectedSettingsPage,
        onSettingsPageSelected = { selectedSettingsPage = it },
        installedApps = appsWithProfileSummaries,
        onAppSelected = { selectedApp = it },
        navigationFocusRequesters = navigationFocusRequesters,
        controlFocusRequesters = controlFocusRequesters,
        settingsPageFocusRequesters = settingsPageFocusRequesters,
        fanContent = {
            val fanProfileItems = remember(state.fanConfig.catalog.profiles, context) {
                state.fanConfig.catalog.profiles.map { profile ->
                    FanProfileItemUiState(
                        id = profile.id,
                        name = profile.displayName(context),
                        controlPointCount = profile.points.size,
                    )
                }
            }
            FanProfilesSection(
                state = FanProfileSectionState(profiles = fanProfileItems),
                onProfileSelected = { profileId ->
                    editingProfileId = profileId
                },
                showTitle = false,
                offModifier = Modifier
                    .focusRequester(fanProfileFocusRequesters[0])
                    .focusProperties {
                        up = FocusRequester.Default
                        down = if (fanProfileIds.isEmpty()) {
                            addCurveFocusRequester
                        } else {
                            fanProfileFocusRequesters[1]
                        }
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                profileModifier = { index ->
                    val focusIndex = index + 1
                    Modifier
                        .focusRequester(fanProfileFocusRequesters[focusIndex])
                        .focusProperties {
                            up = fanProfileFocusRequesters[focusIndex - 1]
                            down = if (index == fanProfileIds.lastIndex) {
                                addCurveFocusRequester
                            } else {
                                fanProfileFocusRequesters[focusIndex + 1]
                            }
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                },
            )
        },
        fanAction = {
            FanProfilesAddCurveButton(
                onClick = {
                    editingProfileId = vm.addFanCurve(
                        resources.getString(R.string.new_fan_curve)
                    )
                },
                modifier = Modifier
                    .focusRequester(addCurveFocusRequester)
                    .focusProperties {
                        up = fanProfileFocusRequesters.last()
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        joystickContent = {
            val joystickProfileItems = remember(state.joystickProfiles.profiles) {
                state.joystickProfiles.profiles.map { profile ->
                    JoystickProfileUiState(
                        id = profile.id,
                        name = profile.name,
                        mode = profile.mode,
                        red = profile.red,
                        green = profile.green,
                        blue = profile.blue,
                        brightness = profile.brightness,
                    )
                }
            }
            JoystickProfilesSection(
                profiles = joystickProfileItems,
                onProfileSelected = { editingJoystickProfileId = it },
                onDeleteProfile = vm::deleteJoystickProfile,
                offModifier = Modifier
                    .focusRequester(joystickProfileFocusRequesters[0])
                    .focusProperties {
                        up = FocusRequester.Default
                        down = if (joystickProfileIds.isEmpty()) {
                            addJoystickProfileFocusRequester
                        } else {
                            joystickProfileFocusRequesters[1]
                        }
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                profileModifier = { index ->
                    val focusIndex = index + 1
                    Modifier
                        .focusRequester(joystickProfileFocusRequesters[focusIndex])
                        .focusProperties {
                            up = joystickProfileFocusRequesters[focusIndex - 1]
                            down = if (index == joystickProfileIds.lastIndex) {
                                addJoystickProfileFocusRequester
                            } else {
                                joystickProfileFocusRequesters[focusIndex + 1]
                            }
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                },
            )
        },
        joystickAction = {
            AddJoystickProfileButton(
                onClick = {
                    editingJoystickProfileId = vm.addJoystickProfile(
                        resources.getString(JoystickR.string.joystick_new_profile)
                    )
                },
                modifier = Modifier
                    .focusRequester(addJoystickProfileFocusRequester)
                    .focusProperties {
                        up = joystickProfileFocusRequesters.last()
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        buttonLayoutContent = {
            ButtonLayoutProfilesSection(
                profiles = state.buttonLayoutProfiles.profiles,
                onProfileSelected = { editingButtonLayoutProfileId = it },
                onDeleteProfile = vm::deleteButtonLayoutProfile,
                profileModifier = { index ->
                    Modifier
                        .focusRequester(buttonLayoutProfileFocusRequesters[index])
                        .focusProperties {
                            up = buttonLayoutProfileFocusRequesters.getOrNull(index - 1)
                                ?: FocusRequester.Default
                            down = if (index == buttonLayoutProfileIds.lastIndex) {
                                addButtonLayoutProfileFocusRequester
                            } else {
                                buttonLayoutProfileFocusRequesters[index + 1]
                            }
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                },
            )
        },
        buttonLayoutAction = {
            AddButtonLayoutProfileButton(
                onClick = {
                    editingButtonLayoutProfileId = vm.addButtonLayoutProfile(
                        resources.getString(R.string.new_button_layout),
                    )
                },
                modifier = Modifier
                    .focusRequester(addButtonLayoutProfileFocusRequester)
                    .focusProperties {
                        up = buttonLayoutProfileFocusRequesters.lastOrNull()
                            ?: FocusRequester.Default
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        presetContent = {
            val gameProfile = state.presetConfig.defaultPreset(true)
            val nonGameProfile = state.presetConfig.defaultPreset(false)
            val presetProfileChoices = remember(state.presetConfig.catalog.presets, context) {
                state.presetConfig.catalog.presets.map {
                    AppProfileChoice(it.id, it.displayName(context))
                }
            }
            DefaultProfileSection(
                gameProfileId = gameProfile.id,
                gameProfileName = gameProfile.displayName(context),
                nonGameProfileId = nonGameProfile.id,
                nonGameProfileName = nonGameProfile.displayName(context),
                profileChoices = presetProfileChoices,
                onDefaultProfileSelected = { isGame, id ->
                    vm.selectDefaultProfile(isGame, id)
                },
                onProfileEdit = { editingPresetId = it },
                onAddProfile = {
                    editingPresetId = vm.addPreset(resources.getString(R.string.new_preset))
                },
            )
            Spacer(Modifier.height(24.dp))
            PresetManagementSection(
                presets = presetItems,
                onPresetClick = { editingPresetId = it },
                itemModifier = { index ->
                    Modifier
                        .focusRequester(presetFocusRequesters[index])
                        .focusProperties {
                            up = if (index == 0) {
                                FocusRequester.Default
                            } else {
                                presetFocusRequesters[index - 1]
                            }
                            down = if (index == presetItems.lastIndex) {
                                addPresetFocusRequester
                            } else {
                                presetFocusRequesters[index + 1]
                            }
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                },
            )
        },
        presetAction = {
            AddPresetButton(
                onClick = {
                    editingPresetId = vm.addPreset(resources.getString(R.string.new_preset))
                },
                modifier = Modifier
                    .focusRequester(addPresetFocusRequester)
                    .focusProperties {
                        up = presetFocusRequesters.lastOrNull() ?: FocusRequester.Default
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        performanceContent = {
            PerformanceProfilesSection(
                config = state.performanceProfiles,
                onProfileSelected = { editingPerformanceProfileId = it },
                onDeleteProfile = vm::deletePerformanceProfile,
                profileModifier = { index ->
                    Modifier
                        .focusRequester(performanceProfileFocusRequesters[index])
                        .focusProperties {
                            up = if (index == 0) {
                                FocusRequester.Default
                            } else {
                                performanceProfileFocusRequesters[index - 1]
                            }
                            down = if (index == performanceProfileIds.lastIndex) {
                                addPerformanceProfileFocusRequester
                            } else {
                                performanceProfileFocusRequesters[index + 1]
                            }
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                },
            )
        },
        performanceAction = {
            AddPerformanceProfileButton(
                onClick = {
                    vm.addPerformanceProfile(
                        resources.getString(R.string.new_performance_profile)
                    )?.let { editingPerformanceProfileId = it }
                },
                modifier = Modifier
                    .focusRequester(addPerformanceProfileFocusRequester)
                    .focusProperties {
                        up = performanceProfileFocusRequesters.lastOrNull()
                            ?: FocusRequester.Default
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        appProfileContent = { packageName ->
            val profile = state.appProfiles[packageName]
            val app = state.installedApps.firstOrNull { it.packageName == packageName }
            val effectivePreset = AppProfilePreferences.effectivePreset(
                profile = profile,
                presetConfig = state.presetConfig,
                isGame = app?.isGame == true,
            )
            AppProfileSection(
                profile = profile,
                selectedProfileName = appControlSummary(
                    overrideValue = profile?.presetId?.let {
                        state.presetConfig.catalog.preset(it)?.displayName(context)
                    },
                    inheritedValue = effectivePreset.displayName(context),
                    formatFollow = { resources.getString(R.string.follow_default_value, it) },
                ),
                selectedFanCurveName = appControlSummary(
                    overrideValue = profile?.fanCurveId?.let(::fanCurveName),
                    inheritedValue = fanCurveName(effectivePreset.fanCurveId),
                    formatFollow = { resources.getString(R.string.follow_profile_value, it) },
                ),
                selectedJoystickProfileName = appControlSummary(
                    overrideValue = profile?.joystickId?.let(::joystickProfileName),
                    inheritedValue = joystickProfileName(effectivePreset.joystickId),
                    formatFollow = { resources.getString(R.string.follow_profile_value, it) },
                ),
                selectedButtonLayoutName = appControlSummary(
                    overrideValue = profile?.buttonLayoutId?.let(::buttonLayoutProfileName),
                    inheritedValue = buttonLayoutProfileName(effectivePreset.buttonLayoutId),
                    formatFollow = { resources.getString(R.string.follow_profile_value, it) },
                ),
                selectedPerformanceProfileName = appControlSummary(
                    overrideValue = profile?.performanceProfileId?.let(::performanceProfileName),
                    inheritedValue = performanceProfileName(effectivePreset.performanceProfileId),
                    formatFollow = { resources.getString(R.string.follow_profile_value, it) },
                ),
                profileNotificationEnabled = effectivePreset.notificationEnabled,
                profileChoices = buildList {
                    add(
                        AppProfileChoice(
                            null,
                            resources.getString(R.string.follow_default),
                            effectivePreset.displayName(context),
                        )
                    )
                    state.presetConfig.catalog.presets.forEach {
                        add(AppProfileChoice(it.id, it.displayName(context)))
                    }
                },
                fanCurveChoices = buildList {
                    add(
                        AppProfileChoice(
                            null,
                            resources.getString(R.string.follow_profile),
                            fanCurveName(effectivePreset.fanCurveId),
                        )
                    )
                    state.fanConfig.catalog.profiles.forEach { fanProfile ->
                        add(AppProfileChoice(fanProfile.id, fanProfile.displayName(context)))
                    }
                },
                joystickChoices = buildList {
                    add(
                        AppProfileChoice(
                            null,
                            resources.getString(R.string.follow_profile),
                            joystickProfileName(effectivePreset.joystickId),
                        )
                    )
                    state.joystickProfiles.profiles.forEach { joystickProfile ->
                        add(AppProfileChoice(joystickProfile.id, joystickProfile.name))
                    }
                },
                buttonLayoutChoices = buildList {
                    add(
                        AppProfileChoice(
                            null,
                            resources.getString(R.string.follow_profile),
                            buttonLayoutProfileName(effectivePreset.buttonLayoutId),
                        )
                    )
                    state.buttonLayoutProfiles.profiles.forEach { buttonLayout ->
                        add(AppProfileChoice(buttonLayout.id, buttonLayout.name))
                    }
                },
                performanceChoices = buildList {
                    add(
                        AppProfileChoice(
                            null,
                            resources.getString(R.string.follow_profile),
                            performanceProfileName(effectivePreset.performanceProfileId),
                        )
                    )
                    state.performanceProfiles.profiles.forEach { performanceProfile ->
                        add(
                            AppProfileChoice(
                                performanceProfile.id,
                                performanceProfile.displayName(context),
                            )
                        )
                    }
                },
                onProfileSelected = { vm.setAppPreset(packageName, it) },
                onNotificationEnabledChange = {
                    vm.setAppNotificationEnabled(packageName, it)
                },
                onFanCurveSelected = {
                    vm.setAppFanCurve(packageName, it)
                },
                onJoystickSelected = { vm.setAppJoystickProfile(packageName, it) },
                onButtonLayoutSelected = { vm.setAppButtonLayout(packageName, it) },
                onPerformanceSelected = { vm.setAppPerformanceProfile(packageName, it) },
                onProfileEdit = { editingPresetId = it },
                onAddProfile = {
                    editingPresetId = vm.addPreset(resources.getString(R.string.new_preset))
                },
                onFanCurveEdit = { editingProfileId = it },
                onAddFanCurve = {
                    editingProfileId = vm.addFanCurve(resources.getString(R.string.new_fan_curve))
                },
                onJoystickEdit = { editingJoystickProfileId = it },
                onAddJoystick = {
                    editingJoystickProfileId = vm.addJoystickProfile(
                        resources.getString(JoystickR.string.joystick_new_profile)
                    )
                },
                onButtonLayoutEdit = { editingButtonLayoutProfileId = it },
                onAddButtonLayout = {
                    editingButtonLayoutProfileId = vm.addButtonLayoutProfile(
                        resources.getString(R.string.new_button_layout),
                    )
                },
                onPerformanceEdit = { editingPerformanceProfileId = it },
                onAddPerformance = {
                    vm.addPerformanceProfile(
                        resources.getString(R.string.new_performance_profile)
                    )?.let { editingPerformanceProfileId = it }
                },
            )
        },
        toolsContent = {
            val showApplyFailedToast = {
                Toast.makeText(context, R.string.tools_apply_failed, Toast.LENGTH_SHORT).show()
            }
            val rebootVisible = state.rp6Tweaks.rebootRequired
            ToolsSection(
                state = state.rp6Tweaks,
                hasRoot = hasRoot,
                onSensorOrientEnabledChange = { enabled ->
                    vm.setSensorOrientEnabled(enabled, onFailure = showApplyFailedToast)
                },
                onLauncherUnfixEnabledChange = { enabled ->
                    vm.setLauncherUnfixEnabled(enabled, onFailure = showApplyFailedToast)
                },
                onIconMaskEnabledChange = { enabled ->
                    vm.setIconMaskEnabled(enabled, onFailure = showApplyFailedToast)
                },
                onIconMaskShapeSelected = { shape ->
                    vm.setIconMaskShape(shape, onFailure = showApplyFailedToast)
                },
                sensorOrientModifier = Modifier
                    .focusRequester(toolsFocusRequesters[0])
                    .focusProperties {
                        up = FocusRequester.Default
                        down = toolsFocusRequesters[1]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                launcherUnfixModifier = Modifier
                    .focusRequester(toolsFocusRequesters[1])
                    .focusProperties {
                        up = toolsFocusRequesters[0]
                        down = toolsFocusRequesters[2]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                iconMaskModifier = Modifier
                    .focusRequester(toolsFocusRequesters[2])
                    .focusProperties {
                        up = toolsFocusRequesters[1]
                        down = when {
                            state.rp6Tweaks.iconMaskEnabled -> toolsFocusRequesters[3]
                            rebootVisible -> toolsRebootFabFocusRequester
                            else -> FocusRequester.Default
                        }
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                iconMaskShapeModifier = Modifier
                    .focusRequester(toolsFocusRequesters[3])
                    .focusProperties {
                        up = toolsFocusRequesters[2]
                        down = if (rebootVisible) {
                            toolsRebootFabFocusRequester
                        } else {
                            FocusRequester.Default
                        }
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        toolsAction = {
            val lastRowFocus = if (state.rp6Tweaks.iconMaskEnabled) {
                toolsFocusRequesters[3]
            } else {
                toolsFocusRequesters[2]
            }
            ToolsRebootFloatingActionButton(
                visible = state.rp6Tweaks.rebootRequired,
                onClick = { showRebootDialog = true },
                modifier = Modifier
                    .focusRequester(toolsRebootFabFocusRequester)
                    .focusProperties {
                        up = lastRowFocus
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        settingsContent = {
            val permissionsSelected = selectedSettingsPage == SettingsSubPage.PERMISSIONS
            val tilesSelected = selectedSettingsPage == SettingsSubPage.TILES
            SettingsSegmentGroup {
                SegmentedListItem(
                    selected = permissionsSelected,
                    onClick = { selectedSettingsPage = SettingsSubPage.PERMISSIONS },
                    colors = settingsSegmentedColors(),
                    shapes = settingsSegmentedShapes(index = 0, count = 2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(settingsPageFocusRequesters[SettingsSubPage.PERMISSIONS.ordinal])
                        .focusProperties {
                            up = FocusRequester.Default
                            down = settingsPageFocusRequesters[SettingsSubPage.TILES.ordinal]
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                        .bringIntoViewOnFocus(),
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.nav_permissions),
                            contentDescription = null,
                        )
                    },
                    trailingContent = {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                        )
                    },
                    content = {
                        Text(
                            text = stringResource(R.string.nav_permissions),
                            style = if (permissionsSelected) {
                                MaterialTheme.typography.titleMediumEmphasized
                            } else {
                                MaterialTheme.typography.bodyLargeEmphasized
                            },
                        )
                    },
                )
                SegmentedListItem(
                    selected = tilesSelected,
                    onClick = { selectedSettingsPage = SettingsSubPage.TILES },
                    colors = settingsSegmentedColors(),
                    shapes = settingsSegmentedShapes(index = 1, count = 2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(settingsPageFocusRequesters[SettingsSubPage.TILES.ordinal])
                        .focusProperties {
                            up = settingsPageFocusRequesters[SettingsSubPage.PERMISSIONS.ordinal]
                            down = settingsFocusRequesters[0]
                            left = FocusRequester.Default
                            right = FocusRequester.Default
                        }
                        .bringIntoViewOnFocus(),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.GridView,
                            contentDescription = null,
                        )
                    },
                    trailingContent = {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                        )
                    },
                    content = {
                        Text(
                            text = stringResource(R.string.nav_tiles),
                            style = if (tilesSelected) {
                                MaterialTheme.typography.titleMediumEmphasized
                            } else {
                                MaterialTheme.typography.bodyLargeEmphasized
                            },
                        )
                    },
                )
            }
            Spacer(Modifier.height(20.dp))
            AuthorizationManagementSection(
                state = AuthorizationUiState(
                    telemetryOverlayEnabled = state.overlayEnabled,
                    autoStartEnabled = state.autoStartEnabled,
                    profileSwitchToastsEnabled = state.profileSwitchToastsEnabled,
                    usbThermalControlEnabled = state.usbThermalControl.enabled,
                    usbThermalSlowChargeEnabled = state.usbThermalSlowChargeEnabled,
                    thermalProtectionDisabled = state.thermalProtectionDisabled,
                    overlayPermissionGranted = overlayPermissionGranted,
                    ambilightLeftStickLower = state.ambilightLeftStickLower,
                ),
                onTelemetryOverlayClick = {
                    if (!overlayPermissionGranted) {
                        context.startActivity(
                            Intent(context, OverlayPermissionActivity::class.java)
                        )
                    } else {
                        vm.setOverlayEnabled(!state.overlayEnabled)
                    }
                },
                onTelemetryOverlayEnabledChange = { checked ->
                    if (checked && !overlayPermissionGranted) {
                        context.startActivity(
                            Intent(context, OverlayPermissionActivity::class.java)
                        )
                    } else {
                        vm.setOverlayEnabled(checked)
                    }
                },
                onAutoStartEnabledChange = vm::setAutoStartEnabled,
                onProfileSwitchToastsEnabledChange = { enabled ->
                    vm.setProfileSwitchToastsEnabled(enabled)
                    onProfileSwitchToastsEnabled(enabled)
                },
                onUsbThermalControlEnabledChange = vm::setUsbThermalControlEnabled,
                onUsbThermalFanCurveClick = { editingUsbThermalCurve = true },
                onUsbThermalSlowChargeEnabledChange = vm::setUsbThermalSlowChargeEnabled,
                onThermalProtectionDisabledChange = vm::setThermalProtectionDisabled,
                onAmbilightLeftStickLowerChange = vm::setAmbilightLeftStickLower,
                onExportData = { exportDataLauncher.launch("RetroControl-data.json") },
                onImportData = {
                    importDataLauncher.launch(
                        arrayOf("application/json", "text/json", "text/plain"),
                    )
                },
                onResetData = { showResetDataDialog = true },
                autoStartModifier = Modifier
                    .focusRequester(settingsFocusRequesters[0])
                    .focusProperties {
                        up = settingsPageFocusRequesters[SettingsSubPage.TILES.ordinal]
                        down = settingsFocusRequesters[3]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                telemetryOverlayModifier = Modifier
                    .focusRequester(settingsFocusRequesters[3])
                    .focusProperties {
                        up = settingsFocusRequesters[0]
                        down = settingsFocusRequesters[4]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                profileSwitchToastsModifier = Modifier
                    .focusRequester(settingsFocusRequesters[4])
                    .focusProperties {
                        up = settingsFocusRequesters[3]
                        down = settingsFocusRequesters[5]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                ambilightModifier = Modifier
                    .focusRequester(settingsFocusRequesters[5])
                    .focusProperties {
                        up = settingsFocusRequesters[4]
                        down = settingsFocusRequesters[6]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                usbThermalModifier = Modifier
                    .focusRequester(settingsFocusRequesters[6])
                    .focusProperties {
                        up = settingsFocusRequesters[5]
                        down = if (state.usbThermalControl.enabled) {
                            settingsFocusRequesters[7]
                        } else {
                            settingsFocusRequesters[8]
                        }
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                usbThermalFanCurveModifier = Modifier
                    .focusRequester(settingsFocusRequesters[7])
                    .focusProperties {
                        up = settingsFocusRequesters[6]
                        down = settingsFocusRequesters[12]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                usbThermalSlowChargeModifier = Modifier
                    .focusRequester(settingsFocusRequesters[12])
                    .focusProperties {
                        up = settingsFocusRequesters[7]
                        down = settingsFocusRequesters[8]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                exportDataModifier = Modifier
                    .focusRequester(settingsFocusRequesters[8])
                    .focusProperties {
                        up = if (state.usbThermalControl.enabled) {
                            settingsFocusRequesters[12]
                        } else {
                            settingsFocusRequesters[6]
                        }
                        down = settingsFocusRequesters[9]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                importDataModifier = Modifier
                    .focusRequester(settingsFocusRequesters[9])
                    .focusProperties {
                        up = settingsFocusRequesters[8]
                        down = settingsFocusRequesters[10]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                resetDataModifier = Modifier
                    .focusRequester(settingsFocusRequesters[10])
                    .focusProperties {
                        up = settingsFocusRequesters[9]
                        down = settingsFocusRequesters[11]
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
                thermalProtectionModifier = Modifier
                    .focusRequester(settingsFocusRequesters[11])
                    .focusProperties {
                        up = settingsFocusRequesters[10]
                        down = githubFocusRequester
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
        permissionsContent = {
            PermissionsManagementSection(
                state = PermissionsUiState(
                    rootGranted = hasRoot,
                    overlayPermissionGranted = overlayPermissionGranted,
                    notificationsEnabled = notificationsEnabled,
                ),
                onRefreshRoot = onRefreshRoot,
                onOpenKernelSu = { context.openKernelSu() },
                onOpenOverlaySettings = { context.openOverlaySettings() },
                onOpenNotificationSettings = {
                    val channelSettings = context.channelNotificationSettingsIntent()
                    when (
                        resolveNotificationTapAction(
                            sdkInt = Build.VERSION.SDK_INT,
                            runtimePermissionGranted = context.hasPostNotificationsPermission(),
                            permissionPreviouslyRequested =
                                context.wasNotificationPermissionRequested(),
                            shouldShowRationale =
                                context.shouldShowNotificationPermissionRationale(),
                            appNotificationsEnabled = NotificationManagerCompat.from(context)
                                .areNotificationsEnabled(),
                            canResolveChannelSettings =
                                channelSettings.resolveActivity(context.packageManager) != null,
                        )
                    ) {
                        NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                context.markNotificationPermissionRequested()
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            } else {
                                context.openFanNotificationSettings(forceAppSettings = true)
                            }
                        }
                        NotificationPermissionAction.OPEN_APP_SETTINGS -> {
                            context.openFanNotificationSettings(forceAppSettings = true)
                        }
                        NotificationPermissionAction.OPEN_CHANNEL_SETTINGS -> {
                            context.startActivity(channelSettings)
                        }
                    }
                },
                onOpenAppInfo = { context.openAppInfo() },
                rootModifier = Modifier
                    .focusRequester(permissionsFocusRequesters[0])
                    .focusProperties {
                        up = FocusRequester.Default
                        down = permissionsFocusRequesters[1]
                    },
                kernelSuModifier = Modifier
                    .focusRequester(permissionsFocusRequesters[1])
                    .focusProperties {
                        up = permissionsFocusRequesters[0]
                        down = permissionsFocusRequesters[2]
                    },
                notificationsModifier = Modifier
                    .focusRequester(permissionsFocusRequesters[2])
                    .focusProperties {
                        up = permissionsFocusRequesters[1]
                        down = permissionsFocusRequesters[3]
                    },
                overlayModifier = Modifier
                    .focusRequester(permissionsFocusRequesters[3])
                    .focusProperties {
                        up = permissionsFocusRequesters[2]
                        down = permissionsFocusRequesters[4]
                    },
                appInfoModifier = Modifier
                    .focusRequester(permissionsFocusRequesters[4])
                    .focusProperties {
                        up = permissionsFocusRequesters[3]
                        down = FocusRequester.Default
                    },
            )
        },
        tilesContent = { TilesGuideSection() },
        footer = {
            AppFooter(
                linkModifier = Modifier
                    .focusRequester(githubFocusRequester)
                    .focusProperties {
                        up = settingsFocusRequesters[11]
                        down = FocusRequester.Default
                        left = FocusRequester.Default
                        right = FocusRequester.Default
                    },
            )
        },
    )

    if (showRebootDialog) {
        RebootConfirmationDialog(
            onConfirm = {
                showRebootDialog = false
                vm.rebootDevice(
                    onFailure = {
                        Toast.makeText(context, R.string.tools_reboot_failed, Toast.LENGTH_SHORT)
                            .show()
                    },
                )
            },
            onDismiss = { showRebootDialog = false },
        )
    }

    if (showResetDataDialog) {
        AlertDialog(
            onDismissRequest = { showResetDataDialog = false },
            title = { Text(stringResource(R.string.reset_all_data)) },
            text = { Text(stringResource(R.string.reset_all_data_confirmation)) },
            confirmButton = {
                Button(
                    onClick = {
                        vm.resetAllData()
                        showResetDataDialog = false
                        Toast.makeText(context, R.string.data_reset, Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(R.string.reset)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetDataDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    editingProfileId?.let { profileId ->
        val profile = state.fanConfig.catalog.profile(profileId) ?: return@let
        FanCurveEditorDialog(
            profileId = profile.id,
            profileName = profile.displayName(context),
            points = profile.points,
            defaultPoints = profile.defaultPoints,
            telemetryFlow = vm.telemetry,
            tempSelector = { it.thermal.controlTempC },
            onPointsChanged = { vm.setFanCurve(profile.id, it) },
            onSetDefault = { vm.setFanCurveAsDefault(profile.id, it) },
            onReset = { vm.resetFanCurve(profile.id) },
            onRename = { vm.renameFanCurve(profile.id, it) },
            onExport = { beginControlExport(ExportListKind.FAN, setOf(profile.id)) },
            onDelete = {
                vm.deleteFanCurve(profile.id)
                restoreFanCurveFocusId = profile.id
                editingProfileId = null
            },
            onDismiss = {
                restoreFanCurveFocusId = profile.id
                editingProfileId = null
            },
        )
    }

    if (editingUsbThermalCurve) {
        val profile = state.usbThermalControl.profile
        FanCurveEditorDialog(
            profileId = profile.id,
            profileName = stringResource(
                AuthorizationR.string.authorization_usb_thermal_fan_curve
            ),
            points = profile.points,
            defaultPoints = profile.defaultPoints,
            telemetryFlow = vm.telemetry,
            tempSelector = { it.thermal.usb?.tempC ?: 0.0 },
            onPointsChanged = vm::setUsbThermalFanCurve,
            onSetDefault = vm::setUsbThermalFanCurveAsDefault,
            onReset = vm::resetUsbThermalFanCurve,
            onRename = null,
            onExport = null,
            onDelete = null,
            onDismiss = { editingUsbThermalCurve = false },
        )
    }

    editingPresetId?.let { presetId ->
        val preset = state.presetConfig.catalog.preset(presetId) ?: return@let
        PresetEditorDialog(
            preset = preset,
            presetName = preset.displayName(context),
            fanCurveName = fanCurveName(preset.fanCurveId),
            fanCurveChoices = buildList {
                add(PresetFanCurveChoice(id = null, name = offName))
                state.fanConfig.catalog.profiles.forEach { profile ->
                    add(
                        PresetFanCurveChoice(
                            id = profile.id,
                            name = profile.displayName(context),
                        )
                    )
                }
            },
            onFanCurveSelected = {
                vm.setPresetFanCurve(preset.id, it)
            },
            onFanCurveEdit = { editingProfileId = it },
            onAddFanCurve = {
                editingProfileId = vm.addFanCurve(resources.getString(R.string.new_fan_curve))
            },
            joystickProfileName = joystickProfileName(preset.joystickId),
            joystickChoices = buildList {
                add(PresetJoystickChoice(id = null, name = joystickOffName))
                state.joystickProfiles.profiles.forEach { profile ->
                    add(PresetJoystickChoice(id = profile.id, name = profile.name))
                }
            },
            onJoystickSelected = { vm.setPresetJoystickProfile(preset.id, it) },
            onJoystickEdit = { editingJoystickProfileId = it },
            onAddJoystick = {
                editingJoystickProfileId = vm.addJoystickProfile(
                    resources.getString(JoystickR.string.joystick_new_profile)
                )
            },
            buttonLayoutName = buttonLayoutProfileName(preset.buttonLayoutId),
            buttonLayoutChoices = buildList {
                state.buttonLayoutProfiles.profiles.forEach { profile ->
                    add(PresetButtonLayoutChoice(profile.id, profile.name))
                }
            },
            onButtonLayoutSelected = { vm.setPresetButtonLayout(preset.id, it) },
            onButtonLayoutEdit = { editingButtonLayoutProfileId = it },
            onAddButtonLayout = {
                editingButtonLayoutProfileId = vm.addButtonLayoutProfile(
                    resources.getString(R.string.new_button_layout),
                )
            },
            performanceProfileName = performanceProfileName(preset.performanceProfileId),
            performanceChoices = buildList {
                state.performanceProfiles.profiles.forEach { profile ->
                    add(
                        PresetPerformanceChoice(
                            id = profile.id,
                            name = profile.displayName(context),
                        )
                    )
                }
            },
            onPerformanceSelected = {
                vm.setPresetPerformanceProfile(preset.id, it)
            },
            onNotificationEnabledChange = {
                vm.setPresetNotificationEnabled(preset.id, it)
            },
            onPerformanceEdit = { editingPerformanceProfileId = it },
            onAddPerformance = {
                vm.addPerformanceProfile(
                    resources.getString(R.string.new_performance_profile)
                )?.let { editingPerformanceProfileId = it }
            },
            onRename = { vm.renamePreset(preset.id, it) },
            onExport = { beginControlExport(ExportListKind.PRESET, setOf(preset.id)) },
            onDelete = {
                vm.deletePreset(preset.id)
                restorePresetFocusId = preset.id
                editingPresetId = null
            },
            onDismiss = {
                restorePresetFocusId = preset.id
                editingPresetId = null
            },
        )
    }

    editingPerformanceProfileId?.let { profileId ->
        val profile = state.performanceProfiles.profile(profileId) ?: return@let
        PerformanceProfileEditorDialog(
            profile = profile,
            policies = state.performanceProfiles.policies,
            onSave = { name, frequencies ->
                vm.updatePerformanceProfile(profile.id, name, frequencies)
                restorePerformanceFocusId = profile.id
                editingPerformanceProfileId = null
            },
            onExport = {
                beginControlExport(ExportListKind.PERFORMANCE, setOf(profile.id))
            },
            onDelete = {
                vm.deletePerformanceProfile(profile.id)
                restorePerformanceFocusId = profile.id
                editingPerformanceProfileId = null
            },
            onDismiss = {
                restorePerformanceFocusId = profile.id
                editingPerformanceProfileId = null
            },
        )
    }

    editingButtonLayoutProfileId?.let { profileId ->
        val profile = state.buttonLayoutProfiles.profile(profileId) ?: return@let
        ButtonLayoutProfileEditorDialog(
            profile = profile,
            onLayoutSelected = { vm.setButtonLayout(profile.id, it) },
            onM1Selected = { vm.setButtonLayoutM1(profile.id, it) },
            onM2Selected = { vm.setButtonLayoutM2(profile.id, it) },
            onTriggerModeSelected = { vm.setButtonLayoutTriggerMode(profile.id, it) },
            onRename = { vm.renameButtonLayoutProfile(profile.id, it) },
            onExport = {
                beginControlExport(ExportListKind.BUTTON_LAYOUT, setOf(profile.id))
            },
            onDelete = {
                vm.deleteButtonLayoutProfile(profile.id)
                restoreButtonLayoutFocusId = profile.id
                editingButtonLayoutProfileId = null
            },
            onDismiss = {
                restoreButtonLayoutFocusId = profile.id
                editingButtonLayoutProfileId = null
            },
        )
    }

    editingJoystickProfileId?.let { profileId ->
        val profile = joystickProfileUi(profileId) ?: return@let
        JoystickProfileEditorDialog(
            profile = profile,
            onModeSelected = { mode ->
                vm.setJoystickMode(profile.id, mode)
            },
            onColorSelected = { red, green, blue ->
                vm.setJoystickColor(profile.id, red, green, blue)
            },
            onBrightnessSelected = { vm.setJoystickBrightness(profile.id, it) },
            onRename = { vm.renameJoystickProfile(profile.id, it) },
            onExport = { beginControlExport(ExportListKind.JOYSTICK, setOf(profile.id)) },
            exportContentDescription = stringResource(R.string.export_items),
            onDelete = {
                vm.deleteJoystickProfile(profile.id)
                restoreJoystickFocusId = profile.id
                editingJoystickProfileId = null
            },
            onDismiss = {
                restoreJoystickFocusId = profile.id
                editingJoystickProfileId = null
            },
        )
    }

}

@Composable
private fun FanCurveEditorDialog(
    profileId: String,
    profileName: String,
    points: List<FanCurvePoint>,
    defaultPoints: List<FanCurvePoint>,
    telemetryFlow: StateFlow<TelemetrySnapshot>,
    tempSelector: (TelemetrySnapshot) -> Double,
    onPointsChanged: (List<FanCurvePoint>) -> Unit,
    onSetDefault: (List<FanCurvePoint>) -> Unit,
    onReset: () -> Unit,
    onRename: ((String) -> Unit)?,
    onExport: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val draft = remember(profileId) {
        mutableStateListOf<FanCurvePoint>().apply { addAll(points.sortedBy { it.tempC }) }
    }
    var selectedIndex by remember(profileId) { mutableIntStateOf(-1) }
    var showRenameDialog by remember(profileId) { mutableStateOf(false) }
    var renameDraft by remember(profileId) { mutableStateOf(profileName) }
    var showDeleteDialog by remember(profileId) { mutableStateOf(false) }
    LaunchedEffect(profileName, showRenameDialog) {
        if (!showRenameDialog) renameDraft = profileName
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.94f),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = profileName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onRename != null) {
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_edit_square),
                                contentDescription = stringResource(R.string.rename_curve),
                            )
                        }
                        if (onExport != null) {
                            IconButton(onClick = onExport) {
                                Icon(
                                    Icons.Default.FileUpload,
                                    contentDescription = stringResource(R.string.export_items),
                                )
                            }
                        }
                    }
                    if (onDelete != null) {
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(
                                Icons.Default.DeleteForever,
                                contentDescription = stringResource(R.string.delete_curve),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                BoxWithConstraints(Modifier.weight(1f)) {
                    val compact = maxWidth < 700.dp
                    val graph: @Composable (Modifier) -> Unit = { modifier ->
                        CurveGraphPanel(
                            modifier = modifier,
                            points = draft,
                            selectedIndex = selectedIndex,
                            telemetryFlow = telemetryFlow,
                            tempSelector = tempSelector,
                            onSelectedIndexChanged = { selectedIndex = it },
                            onCommit = { onPointsChanged(draft.toList()) },
                            onSetDefault = {
                                onSetDefault(draft.toList())
                            },
                            onReset = {
                                draft.clear()
                                draft.addAll(defaultPoints.sortedBy { it.tempC })
                                selectedIndex = -1
                                onReset()
                            },
                        )
                    }
                    val controls: @Composable (Modifier) -> Unit = { modifier ->
                        ControlPointList(
                            modifier = modifier,
                            points = draft,
                            selectedIndex = selectedIndex,
                            onSelectedIndexChanged = { selectedIndex = it },
                            onCommit = { onPointsChanged(draft.toList()) },
                        )
                    }

                    if (compact) {
                        Column(Modifier.fillMaxSize()) {
                            graph(
                                Modifier
                                    .fillMaxWidth()
                                    .height(280.dp)
                            )
                            Spacer(Modifier.height(14.dp))
                            controls(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxSize()) {
                            graph(
                                Modifier
                                    .weight(1.25f)
                                    .fillMaxHeight()
                            )
                            Spacer(Modifier.width(22.dp))
                            controls(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && onRename != null) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.rename_curve)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.curve_name)) },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameDraft.isNotBlank()) {
                            onRename(renameDraft)
                            showRenameDialog = false
                        }
                    },
                    enabled = renameDraft.isNotBlank(),
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showDeleteDialog && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.delete_curve)) },
            text = { Text(stringResource(R.string.delete_curve_confirmation, profileName)) },
            confirmButton = {
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(text = stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun CurveGraphPanel(
    modifier: Modifier,
    points: MutableList<FanCurvePoint>,
    selectedIndex: Int,
    telemetryFlow: StateFlow<TelemetrySnapshot>,
    tempSelector: (TelemetrySnapshot) -> Double,
    onSelectedIndexChanged: (Int) -> Unit,
    onCommit: () -> Unit,
    onSetDefault: () -> Unit,
    onReset: () -> Unit,
) {
    Column(modifier) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CurveFileButton(
                onClick = onSetDefault,
                icon = { Icon(Icons.Default.BookmarkAdd, null, Modifier.size(17.dp)) },
                label = stringResource(R.string.set_as_default),
            )
            CurveFileButton(
                onClick = onReset,
                icon = { Icon(Icons.Default.Restore, null, Modifier.size(17.dp)) },
                label = stringResource(R.string.reset),
            )
        }
        Spacer(Modifier.height(10.dp))
        CurveGraph(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            points = points,
            selectedIndex = selectedIndex,
            telemetryFlow = telemetryFlow,
            tempSelector = tempSelector,
            onSelectedIndexChanged = onSelectedIndexChanged,
            onCommit = onCommit,
        )
    }
}

@Composable
private fun CurveFileButton(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: String,
) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 5.dp),
    ) {
        icon()
        Spacer(Modifier.width(7.dp))
        Text(label)
    }
}

private fun controlItemsExportDirectoryIntent(): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloadsDocumentUri())
    }

private fun downloadsDocumentUri(): Uri = DocumentsContract.buildDocumentUri(
    "com.android.externalstorage.documents",
    "primary:Download",
)

private fun Context.exportControlFiles(
    treeUri: Uri,
    files: List<PendingExportFile>,
): Pair<Int, Int> {
    val resolver = contentResolver
    val parentUri = runCatching {
        DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
    }.getOrElse { return 0 to files.size }
    val usedNames = resolver.childDisplayNames(treeUri).toMutableSet()
    var exported = 0
    var failed = 0
    files.forEach { file ->
        val name = uniqueJsonFileName(file.itemName, usedNames)
        val success = runCatching {
            val uri = DocumentsContract.createDocument(
                resolver,
                parentUri,
                "application/json",
                name,
            ) ?: error("Unable to create export file")
            resolver.openOutputStream(uri, "wt")
                ?.bufferedWriter()
                ?.use { it.write(file.json) }
                ?: error("Unable to open export file")
        }.isSuccess
        if (success) {
            exported++
            usedNames += name
        } else {
            failed++
        }
    }
    return exported to failed
}

private fun android.content.ContentResolver.childDisplayNames(treeUri: Uri): Set<String> =
    runCatching {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }.orEmpty()
    }.getOrDefault(emptySet())

private fun uniqueJsonFileName(itemName: String, usedNames: Set<String>): String {
    val sanitized = itemName
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim()
        .trim('.')
        .ifBlank { "item" }
    val base = if (sanitized.endsWith(".json", ignoreCase = true)) {
        sanitized.dropLast(5).ifBlank { "item" }
    } else {
        sanitized
    }
    var suffix = 0
    var candidate: String
    do {
        candidate = if (suffix == 0) "$base.json" else "$base.$suffix.json"
        suffix++
    } while (usedNames.any { it.equals(candidate, ignoreCase = true) })
    return candidate
}

internal const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"

internal enum class NotificationPermissionAction {
    REQUEST_RUNTIME_PERMISSION,
    OPEN_APP_SETTINGS,
    OPEN_CHANNEL_SETTINGS,
}

internal fun resolveNotificationSettingsAction(
    appNotificationsEnabled: Boolean,
    canResolveChannelSettings: Boolean,
): NotificationPermissionAction = when {
    !appNotificationsEnabled -> NotificationPermissionAction.OPEN_APP_SETTINGS
    canResolveChannelSettings -> NotificationPermissionAction.OPEN_CHANNEL_SETTINGS
    else -> NotificationPermissionAction.OPEN_APP_SETTINGS
}

internal fun resolveNotificationTapAction(
    sdkInt: Int,
    runtimePermissionGranted: Boolean,
    permissionPreviouslyRequested: Boolean,
    shouldShowRationale: Boolean,
    appNotificationsEnabled: Boolean,
    canResolveChannelSettings: Boolean,
): NotificationPermissionAction {
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU && !runtimePermissionGranted) {
        return if (!permissionPreviouslyRequested || shouldShowRationale) {
            NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION
        } else {
            NotificationPermissionAction.OPEN_APP_SETTINGS
        }
    }
    return resolveNotificationSettingsAction(
        appNotificationsEnabled = appNotificationsEnabled,
        canResolveChannelSettings = canResolveChannelSettings,
    )
}

internal fun Context.markNotificationPermissionRequested() {
    getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE).edit {
        putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true)
    }
}

private fun Context.wasNotificationPermissionRequested(): Boolean =
    getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        .getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.hasPostNotificationsPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

private fun Context.shouldShowNotificationPermissionRationale(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val activity = findActivity() ?: return false
    return ActivityCompat.shouldShowRequestPermissionRationale(
        activity,
        Manifest.permission.POST_NOTIFICATIONS,
    )
}

private fun Context.areFanNotificationsEnabled(): Boolean {
    if (!hasPostNotificationsPermission()) return false
    if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
    val channel = getSystemService(NotificationManager::class.java)
        .getNotificationChannel(SystemControlService.CHANNEL_ID)
    return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
}

private fun Context.channelNotificationSettingsIntent(): Intent =
    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, SystemControlService.CHANNEL_ID)
    }

private fun Context.appNotificationSettingsIntent(): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    }

private fun Context.openFanNotificationSettings(forceAppSettings: Boolean = false) {
    val channelSettings = channelNotificationSettingsIntent()
    val action = if (forceAppSettings) {
        NotificationPermissionAction.OPEN_APP_SETTINGS
    } else {
        resolveNotificationSettingsAction(
            appNotificationsEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled(),
            canResolveChannelSettings = channelSettings.resolveActivity(packageManager) != null,
        )
    }
    startActivity(
        when (action) {
            NotificationPermissionAction.OPEN_CHANNEL_SETTINGS -> channelSettings
            NotificationPermissionAction.OPEN_APP_SETTINGS,
            NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION -> appNotificationSettingsIntent()
        }
    )
}

private fun Context.openAppInfo() {
    startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
    )
}

private fun Context.openOverlaySettings() {
    val appOverlaySettings = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.fromParts("package", packageName, null),
    )
    val generalOverlaySettings = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
    startActivity(
        if (appOverlaySettings.resolveActivity(packageManager) != null) {
            appOverlaySettings
        } else {
            generalOverlaySettings
        }
    )
}

private fun Context.openKernelSu() {
    val managerIntent = listOf(
        "me.weishu.kernelsu",
        "com.rifsxd.ksunext",
    ).firstNotNullOfOrNull { packageName ->
        packageManager.getLaunchIntentForPackage(packageName)
    }
    if (managerIntent != null) {
        startActivity(managerIntent)
    } else {
        Toast.makeText(this, R.string.kernelsu_not_found, Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun AppFooter(
    modifier: Modifier = Modifier,
    linkModifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val githubUrl = stringResource(R.string.github_url)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "RetroControl v${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Surface(
            onClick = {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, githubUrl.toUri())
                )
            },
            modifier = linkModifier.bringIntoViewOnFocus(),
            shape = RoundedCornerShape(8.dp),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_github),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.github),
                    style = MaterialTheme.typography.bodySmall,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = stringResource(R.string.open_github),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun CurveGraph(
    modifier: Modifier,
    points: MutableList<FanCurvePoint>,
    selectedIndex: Int,
    telemetryFlow: StateFlow<TelemetrySnapshot>,
    tempSelector: (TelemetrySnapshot) -> Double,
    onSelectedIndexChanged: (Int) -> Unit,
    onCommit: () -> Unit,
) {
    val telemetryState = telemetryFlow.collectAsStateWithLifecycle()
    val currentOnSelectedIndexChanged by rememberUpdatedState(onSelectedIndexChanged)
    val currentOnCommit by rememberUpdatedState(onCommit)
    var graphSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val hitRadius = with(density) { 24.dp.toPx() }
    val padLeft = with(density) { 45.dp.toPx() }
    val padRight = with(density) { 18.dp.toPx() }
    val padTop = with(density) { 18.dp.toPx() }
    val padBottom = with(density) { 34.dp.toPx() }

    fun graphWidth(size: IntSize) = (size.width - padLeft - padRight).coerceAtLeast(1f)
    fun graphHeight(size: IntSize) = (size.height - padTop - padBottom).coerceAtLeast(1f)
    fun pointOffset(point: FanCurvePoint, size: IntSize): Offset = Offset(
        x = padLeft + (point.tempC - 20f) / 80f * graphWidth(size),
        y = padTop + graphHeight(size) -
            point.speedPercent / 100f * graphHeight(size),
    )
    fun positionToPoint(position: Offset, index: Int, size: IntSize): FanCurvePoint {
        val rawTemp = (20f + ((position.x - padLeft) / graphWidth(size)) * 80f).roundToInt()
        val minTemp = if (index > 0) points[index - 1].tempC + 1 else 20
        val maxTemp = if (index < points.lastIndex) points[index + 1].tempC - 1 else 100
        return FanCurvePoint(
            tempC = rawTemp.coerceIn(minTemp, maxTemp),
            speedPercent = (
                ((padTop + graphHeight(size) - position.y) / graphHeight(size) * 100f) /
                    5f
                )
                .roundToInt()
                .times(5)
                .coerceIn(0, 100),
        )
    }
    fun nearestPoint(position: Offset, size: IntSize): Int =
        points.indices.minByOrNull { index ->
            val offset = pointOffset(points[index], size)
            hypot((offset.x - position.x).toDouble(), (offset.y - position.y).toDouble())
        }?.takeIf { index ->
            val offset = pointOffset(points[index], size)
            hypot((offset.x - position.x).toDouble(), (offset.y - position.y).toDouble()) <=
                hitRadius
        } ?: -1
    fun addPoint(position: Offset, size: IntSize) {
        if (
            position.x !in padLeft..(size.width - padRight) ||
            position.y !in padTop..(size.height - padBottom)
        ) return
        val temp = (20f + ((position.x - padLeft) / graphWidth(size)) * 80f)
            .roundToInt()
            .coerceIn(20, 100)
        if (points.any { it.tempC == temp }) return
        val speedPercent = (
            ((padTop + graphHeight(size) - position.y) / graphHeight(size) * 100f) / 5f
            )
            .roundToInt()
            .times(5)
            .coerceIn(0, 100)
        val updated = (points + FanCurvePoint(temp, speedPercent)).sortedBy { it.tempC }
        points.clear()
        points.addAll(updated)
        currentOnSelectedIndexChanged(points.indexOfFirst { it.tempC == temp })
        currentOnCommit()
    }

    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurfaceVariant
    val error = MaterialTheme.colorScheme.error
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.argb(170, 210, 210, 210)
            textSize = 20f
            isAntiAlias = true
        }
    }
    val dashedPathEffect = remember {
        PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
    }
    val curvePath = remember { Path() }
    val curveStroke = remember { Stroke(5f, cap = StrokeCap.Round) }
    val sortedPointsBuffer = remember { ArrayList<FanCurvePoint>() }
    val gridColor = remember(onSurface) { onSurface.copy(alpha = 0.09f) }
    val extensionColor = remember(primary) { primary.copy(alpha = 0.48f) }
    val pointHaloColor = remember(primary) { primary.copy(alpha = 0.24f) }
    val tempLineColor = remember(error) { error.copy(alpha = 0.75f) }
    val tempLabels = remember { (20..100 step 10).map { it to "$it°" } }
    val percentLabels = remember { (0..100 step 25).map { it to "$it%" } }

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .onSizeChanged { graphSize = it }
            .pointerInput(graphSize, points.size) {
                if (graphSize == IntSize.Zero) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val size = graphSize
                    val hit = nearestPoint(down.position, size)
                    val dragStart = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    }
                    if (dragStart == null) {
                        if (hit >= 0) {
                            currentOnSelectedIndexChanged(hit)
                        } else {
                            addPoint(down.position, size)
                        }
                    } else if (hit >= 0 && hit in points.indices) {
                        currentOnSelectedIndexChanged(hit)
                        var changed = false
                        val initialUpdated = positionToPoint(dragStart.position, hit, size)
                        if (initialUpdated != points[hit]) {
                            points[hit] = initialUpdated
                            changed = true
                        }
                        try {
                            drag(dragStart.id) { change ->
                                if (hit in points.indices) {
                                    val updated = positionToPoint(change.position, hit, size)
                                    if (updated != points[hit]) {
                                        points[hit] = updated
                                        changed = true
                                    }
                                    change.consume()
                                }
                            }
                        } finally {
                            if (changed) {
                                currentOnCommit()
                            }
                        }
                    }
                }
            }
    ) {
        val graphW = size.width - padLeft - padRight
        val graphH = size.height - padTop - padBottom
        fun tempToX(temp: Float) = padLeft + (temp - 20f) / 80f * graphW
        fun percentToY(percent: Float) = padTop + graphH - percent / 100f * graphH

        for (i in tempLabels.indices) {
            val (temp, label) = tempLabels[i]
            val x = tempToX(temp.toFloat())
            drawLine(
                gridColor,
                Offset(x, padTop),
                Offset(x, size.height - padBottom),
            )
            drawContext.canvas.nativeCanvas.drawText(
                label,
                x - 12f,
                size.height - 7f,
                labelPaint,
            )
        }
        for (i in percentLabels.indices) {
            val (percent, label) = percentLabels[i]
            val y = percentToY(percent.toFloat())
            drawLine(
                gridColor,
                Offset(padLeft, y),
                Offset(size.width - padRight, y),
            )
            drawContext.canvas.nativeCanvas.drawText(
                label,
                3f,
                y + 6f,
                labelPaint,
            )
        }

        sortedPointsBuffer.clear()
        var alreadySorted = true
        for (i in 0 until points.size) {
            val pt = points[i]
            if (i > 0 && pt.tempC < sortedPointsBuffer[i - 1].tempC) {
                alreadySorted = false
            }
            sortedPointsBuffer.add(pt)
        }
        if (!alreadySorted) {
            sortedPointsBuffer.sortBy { it.tempC }
        }

        if (sortedPointsBuffer.isNotEmpty()) {
            val first = sortedPointsBuffer.first()
            val last = sortedPointsBuffer.last()
            if (first.tempC > 20) {
                val firstX = tempToX(first.tempC.toFloat())
                val zeroY = percentToY(0f)
                drawLine(
                    extensionColor,
                    Offset(padLeft, zeroY),
                    Offset(firstX, zeroY),
                    strokeWidth = 2.5f,
                    pathEffect = dashedPathEffect,
                )
                drawLine(
                    extensionColor,
                    Offset(firstX, zeroY),
                    Offset(firstX, percentToY(first.speedPercent.toFloat())),
                    strokeWidth = 2.5f,
                    pathEffect = dashedPathEffect,
                )
            }
            if (last.tempC < 100) {
                val lastY = percentToY(last.speedPercent.toFloat())
                drawLine(
                    extensionColor,
                    Offset(tempToX(last.tempC.toFloat()), lastY),
                    Offset(size.width - padRight, lastY),
                    strokeWidth = 2.5f,
                    pathEffect = dashedPathEffect,
                )
            }
        }

        if (sortedPointsBuffer.size >= 2) {
            curvePath.rewind()
            for (index in sortedPointsBuffer.indices) {
                val point = sortedPointsBuffer[index]
                val x = tempToX(point.tempC.toFloat())
                val y = percentToY(point.speedPercent.toFloat())
                if (index == 0) curvePath.moveTo(x, y)
                else curvePath.lineTo(x, y)
            }
            drawPath(curvePath, primary, style = curveStroke)
        }
        for (index in sortedPointsBuffer.indices) {
            val point = sortedPointsBuffer[index]
            val center = Offset(
                tempToX(point.tempC.toFloat()),
                percentToY(point.speedPercent.toFloat()),
            )
            val selected = index == selectedIndex
            drawCircle(pointHaloColor, if (selected) 22f else 17f, center)
            drawCircle(primary, if (selected) 13f else 10f, center)
            drawCircle(Color.White, 4.5f, center)
        }
        val currentTempC = tempSelector(telemetryState.value)
        if (currentTempC in 20.0..100.0) {
            val x = tempToX(currentTempC.toFloat())
            drawLine(
                tempLineColor,
                Offset(x, padTop),
                Offset(x, size.height - padBottom),
                strokeWidth = 2f,
            )
        }
    }
}

@Composable
private fun ControlPointList(
    modifier: Modifier,
    points: MutableList<FanCurvePoint>,
    selectedIndex: Int,
    onSelectedIndexChanged: (Int) -> Unit,
    onCommit: () -> Unit,
) {
    val latestOnCommit by rememberUpdatedState(onCommit)
    var pendingSliderCommit by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (pendingSliderCommit) {
                pendingSliderCommit = false
                latestOnCommit()
            }
        }
    }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = stringResource(R.string.control_points),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        points.forEachIndexed { index, point ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { onSelectedIndexChanged(index) },
                shape = RoundedCornerShape(16.dp),
                color = if (index == selectedIndex) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(
                                R.string.control_point_value,
                                point.tempC,
                                formatFanPercent(point.speedPercent),
                            ),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (points.size > 2) {
                            IconButton(
                                onClick = {
                                    points.removeAt(index)
                                    onSelectedIndexChanged(-1)
                                    pendingSliderCommit = false
                                    onCommit()
                                },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.delete),
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                    Slider(
                        value = point.tempC.toFloat(),
                        onValueChange = { value ->
                            if (index in points.indices) {
                                val min = if (index > 0) points[index - 1].tempC + 1 else 20
                                val max = if (index < points.lastIndex) {
                                    points[index + 1].tempC - 1
                                } else {
                                    100
                                }
                                val current = points[index]
                                val updated = current.copy(
                                    tempC = value.roundToInt().coerceIn(min, max)
                                )
                                if (updated != current) {
                                    points[index] = updated
                                    pendingSliderCommit = true
                                }
                                onSelectedIndexChanged(index)
                            }
                        },
                        onValueChangeFinished = {
                            if (pendingSliderCommit) {
                                pendingSliderCommit = false
                                onCommit()
                            }
                        },
                        valueRange = 20f..100f,
                        modifier = Modifier.height(28.dp),
                    )
                    Slider(
                        value = point.speedPercent.toFloat(),
                        onValueChange = { value ->
                            if (index in points.indices) {
                                val current = points[index]
                                val updated = current.copy(
                                    speedPercent = (value / 5f)
                                        .roundToInt()
                                        .times(5)
                                        .coerceIn(0, 100)
                                )
                                if (updated != current) {
                                    points[index] = updated
                                    pendingSliderCommit = true
                                }
                                onSelectedIndexChanged(index)
                            }
                        },
                        onValueChangeFinished = {
                            if (pendingSliderCommit) {
                                pendingSliderCommit = false
                                onCommit()
                            }
                        },
                        valueRange = 0f..100f,
                        steps = 19,
                        modifier = Modifier.height(28.dp),
                        colors = SliderDefaults.colors(
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                val widestGap = (0 until points.lastIndex)
                    .maxByOrNull { points[it + 1].tempC - points[it].tempC }
                val temp = widestGap?.let {
                    (points[it].tempC + points[it + 1].tempC) / 2
                } ?: 50
                val speedPercent = widestGap?.let {
                    (points[it].speedPercent + points[it + 1].speedPercent) / 2
                } ?: 50
                if (points.none { it.tempC == temp }) {
                    val updated = (points + FanCurvePoint(temp, speedPercent))
                        .sortedBy { it.tempC }
                    points.clear()
                    points.addAll(updated)
                    onSelectedIndexChanged(points.indexOfFirst { it.tempC == temp })
                    pendingSliderCommit = false
                    onCommit()
                }
            },
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_point))
        }
        Spacer(Modifier.height(8.dp))
    }
}
