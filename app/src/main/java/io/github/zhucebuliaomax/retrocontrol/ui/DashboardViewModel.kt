package io.github.zhucebuliaomax.retrocontrol.ui

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.SharedPreferences
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.core.content.edit
import io.github.zhucebuliaomax.retrocontrol.RootAccessManager
import io.github.zhucebuliaomax.retrocontrol.data.AppControlProfile
import io.github.zhucebuliaomax.retrocontrol.data.AppProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.AmbilightPreferences
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInFanCurve
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInPerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.BundledDefaultConfig
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ChargeSpeedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FaceButtonLayout
import io.github.zhucebuliaomax.retrocontrol.data.GamepadButtonMapping
import io.github.zhucebuliaomax.retrocontrol.data.GamepadTriggerMode
import io.github.zhucebuliaomax.retrocontrol.data.ControlConfigRepository
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetConfig
import io.github.zhucebuliaomax.retrocontrol.data.ControlItemJson
import io.github.zhucebuliaomax.retrocontrol.data.FanControlConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.PresetPreferences
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileConfig
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.IconMaskShape
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksPreferences
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksState
import io.github.zhucebuliaomax.retrocontrol.data.UsbThermalFanControl
import io.github.zhucebuliaomax.retrocontrol.data.UsbThermalFanCurvePreferences
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.JoystickSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.JoystickSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.displayName
import io.github.zhucebuliaomax.retrocontrol.feature.joystick.JoystickRgbMode
import io.github.zhucebuliaomax.retrocontrol.hardware.TelemetryRepository
import io.github.zhucebuliaomax.retrocontrol.hardware.TelemetrySnapshot
import io.github.zhucebuliaomax.retrocontrol.hardware.CpuFrequencyController
import io.github.zhucebuliaomax.retrocontrol.hardware.Rp6TweaksController
import io.github.zhucebuliaomax.retrocontrol.service.SystemControlService
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
    val isGame: Boolean,
    val profileSummary: String = "",
)

data class DashboardState(
    val fanConfig: FanControlConfig = FanControlConfig(),
    val presetConfig: ControlPresetConfig = ControlPresetConfig(),
    val joystickProfiles: JoystickProfileCatalog = JoystickProfileCatalog(),
    val buttonLayoutProfiles: ButtonLayoutProfileCatalog = ButtonLayoutProfileCatalog(),
    val performanceProfiles: PerformanceProfileConfig = PerformanceProfileConfig(),
    val fanSelection: FanSelectionConfig = FanSelectionConfig(
        source = io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource.FollowPreset,
        enabled = true,
    ),
    val overlayEnabled: Boolean = BundledDefaultConfig.settingBoolean("overlayEnabled"),
    val autoStartEnabled: Boolean = BundledDefaultConfig.settingBoolean("autoStartEnabled"),
    val profileSwitchToastsEnabled: Boolean = false,
    val usbThermalControl: UsbThermalFanControl = UsbThermalFanControl(),
    val usbThermalSlowChargeEnabled: Boolean =
        BundledDefaultConfig.settingBoolean("usbThermalSlowChargeEnabled"),
    val thermalProtectionDisabled: Boolean =
        BundledDefaultConfig.settingBoolean("thermalProtectionDisabled"),
    val ambilightLeftStickLower: Boolean = false,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val appProfiles: Map<String, AppControlProfile> = emptyMap(),
    val rp6Tweaks: Rp6TweaksState = Rp6TweaksState(),
)

data class ControlImportResult(
    val imported: Int,
    val failed: Int,
)

internal data class PendingExportFile(
    val itemName: String,
    val json: String,
)

data class DataTransferState(
    val inProgress: Boolean = false,
)

sealed interface DataTransferFeedback {
    data object DataExported : DataTransferFeedback
    data object DataImported : DataTransferFeedback
    data object TransferFailed : DataTransferFeedback
    data class ItemsExported(val exported: Int, val failed: Int) : DataTransferFeedback
}

class DashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(Prefs.FILE, Application.MODE_PRIVATE)
    private val appIconLoader = AppIconLoader(application)
    private val transferMutex = Mutex()
    private val mutableTransferState = MutableStateFlow(DataTransferState())
    val transferState: StateFlow<DataTransferState> = mutableTransferState.asStateFlow()
    private val transferFeedbackChannel = Channel<DataTransferFeedback>(Channel.BUFFERED)
    val transferFeedback: Flow<DataTransferFeedback> = transferFeedbackChannel.receiveAsFlow()
    private val bootCount = runCatching {
        Settings.Global.getInt(application.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)
    private val rp6TweaksMutex = Mutex()
    private val pendingRp6TweakMutations = AtomicInteger(0)
    private val mutableState = MutableStateFlow(
        DashboardState(
            rp6Tweaks = Rp6TweaksPreferences.load(prefs, bootCount),
        )
    )
    val state: StateFlow<DashboardState> = mutableState.asStateFlow()
    val telemetry: StateFlow<TelemetrySnapshot> = TelemetryRepository.state

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && isIgnoredDashboardPrefKey(key)) {
            return@OnSharedPreferenceChangeListener
        }
        if (key == Prefs.JOYSTICK_PROFILE_CATALOG) {
            val updated = JoystickProfilePreferences.load(prefs)
            val currentIds = mutableState.value.joystickProfiles.profiles.map { it.id }
            val updatedIds = updated.profiles.map { it.id }
            if (currentIds == updatedIds) {
                mutableState.update { it.copy(joystickProfiles = updated) }
                return@OnSharedPreferenceChangeListener
            }
        }
        if (key == Prefs.FAN_CURVE_CATALOG) {
            val updated = FanCurvePreferences.load(prefs)
            val currentIds = mutableState.value.fanConfig.catalog.profiles.map { it.id }
            val updatedIds = updated.catalog.profiles.map { it.id }
            if (currentIds == updatedIds) {
                mutableState.update {
                    it.copy(fanConfig = it.fanConfig.copy(catalog = updated.catalog))
                }
                return@OnSharedPreferenceChangeListener
            }
        }
        if (
            key == Prefs.USB_THERMAL_CONTROL_ENABLED ||
            key == Prefs.USB_THERMAL_FAN_CURVE ||
            key == Prefs.USB_THERMAL_FAN_CURVE_DEFAULT
        ) {
            val updated = UsbThermalFanCurvePreferences.load(prefs)
            mutableState.update { it.copy(usbThermalControl = updated) }
            return@OnSharedPreferenceChangeListener
        }
        loadPreferences()
    }

    init {
        loadPreferences()
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        viewModelScope.launch {
            RootAccessManager.hasRoot.collectLatest { granted ->
                if (granted) {
                    refreshPerformancePolicies()
                    refreshRp6Tweaks()
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val launcherApps = application.getSystemService(LauncherApps::class.java)
            val apps = runCatching {
                launcherApps.getActivityList(null, Process.myUserHandle())
                    .distinctBy { it.applicationInfo.packageName }
                    .map { activity ->
                        InstalledAppInfo(
                            label = activity.label.toString(),
                            packageName = activity.applicationInfo.packageName,
                            isGame = activity.applicationInfo.category ==
                                ApplicationInfo.CATEGORY_GAME,
                        )
                    }
                    .sortedWith(
                        compareBy(String.CASE_INSENSITIVE_ORDER, InstalledAppInfo::label)
                            .thenBy(InstalledAppInfo::packageName)
                    )
            }.getOrDefault(emptyList())
            mutableState.update { it.copy(installedApps = apps) }
        }
    }

    override fun onCleared() {
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        appIconLoader.clear()
    }

    fun cachedAppIcon(packageName: String): ImageBitmap? = appIconLoader.getCached(packageName)

    suspend fun loadAppIcon(packageName: String): ImageBitmap? = appIconLoader.load(packageName)

    private fun loadPreferences() {
        val initialSnapshot = ControlConfigRepository.shared.snapshot(
            prefs = prefs,
            policies = mutableState.value.performanceProfiles.policies,
        )
        val fanConfig = FanSelectionPreferences.apply(prefs, initialSnapshot.fanConfig)
        val snapshot = if (fanConfig.activeProfileId == initialSnapshot.fanConfig.activeProfileId) {
            initialSnapshot
        } else {
            ControlConfigRepository.shared.snapshot(
                prefs = prefs,
                policies = mutableState.value.performanceProfiles.policies,
            )
        }
        mutableState.update {
            it.copy(
                fanConfig = fanConfig,
                presetConfig = snapshot.presetConfig,
                joystickProfiles = snapshot.joystickCatalog,
                buttonLayoutProfiles = snapshot.buttonLayoutCatalog,
                performanceProfiles = snapshot.performanceConfig,
                fanSelection = FanSelectionPreferences.load(prefs, fanConfig),
                appProfiles = snapshot.appProfiles,
                overlayEnabled = prefs.getBoolean(
                    Prefs.OVERLAY_ENABLED,
                    BundledDefaultConfig.settingBoolean("overlayEnabled"),
                ),
                autoStartEnabled = prefs.getBoolean(
                    Prefs.AUTO_START_ENABLED,
                    BundledDefaultConfig.settingBoolean("autoStartEnabled"),
                ),
                profileSwitchToastsEnabled = prefs.getBoolean(
                    Prefs.PROFILE_SWITCH_TOASTS_ENABLED,
                    false,
                ),
                usbThermalControl = UsbThermalFanCurvePreferences.load(prefs),
                usbThermalSlowChargeEnabled =
                    ChargeSpeedPreferences.isUsbThermalSlowChargeEnabled(prefs),
                thermalProtectionDisabled = prefs.getBoolean(
                    Prefs.THERMAL_PROTECTION_DISABLED,
                    BundledDefaultConfig.settingBoolean("thermalProtectionDisabled"),
                ),
                ambilightLeftStickLower = AmbilightPreferences.leftStickLayout(prefs) ==
                    AmbilightPreferences.LeftStickLayout.LOWER,
            )
        }
    }

    fun selectFanProfile(profileId: String?) {
        val config = if (profileId == null) {
            FanCurvePreferences.select(prefs, null)
        } else {
            FanSelectionPreferences.selectDirectCurve(prefs, profileId)
        }
        mutableState.update { it.copy(fanConfig = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun importControlItems(jsonFiles: List<String>): ControlImportResult {
        var imported = 0
        var failed = 0
        fun importPreset(item: ControlItemJson.Item.Preset): String {
            val current = mutableState.value
            var preset = item.value
            item.fanCurve?.let { fanCurve ->
                val config = FanCurvePreferences.addImported(
                    prefs, fanCurve.name, fanCurve.points, fanCurve.defaultPoints,
                )
                preset = preset.copy(fanCurveId = config.catalog.profiles.last().id)
            }
            item.joystick?.let { joystick ->
                val catalog = JoystickProfilePreferences.addImported(prefs, joystick.value)
                preset = preset.copy(joystickId = catalog.profiles.last().id)
            }
            item.buttonLayout?.let { buttonLayout ->
                val catalog = ButtonLayoutProfilePreferences.addImported(prefs, buttonLayout.value)
                preset = preset.copy(buttonLayoutId = catalog.profiles.last().id)
            }
            item.performance?.let { performance ->
                val config = PerformanceProfilePreferences.addImported(
                    prefs, current.performanceProfiles.policies,
                    performance.name, performance.maxFrequencies,
                )
                preset = preset.copy(performanceProfileId = config.profiles.last().id)
            }
            val fanIds = FanCurvePreferences.load(prefs).catalog.profiles
                .mapTo(mutableSetOf()) { it.id }
            val joystickIds = JoystickProfilePreferences.load(prefs).profiles
                .mapTo(mutableSetOf()) { it.id }
            val performanceIds = PerformanceProfilePreferences.load(
                prefs, current.performanceProfiles.policies,
            ).profiles.mapTo(mutableSetOf()) { it.id }
            val buttonLayoutIds = ButtonLayoutProfilePreferences.load(prefs).profiles
                .mapTo(mutableSetOf()) { it.id }
            val config = PresetPreferences.addImported(
                prefs = prefs,
                preset = preset,
                availableFanCurveIds = fanIds,
                availableJoystickProfileIds = joystickIds,
                availablePerformanceProfileIds = performanceIds
                    .takeIf { current.performanceProfiles.policies.isNotEmpty() },
                availableButtonLayoutProfileIds = buttonLayoutIds,
            )
            return config.catalog.presets.last().id
        }
        jsonFiles.forEach { json ->
            val success = runCatching {
                when (val item = ControlItemJson.decode(json)) {
                    is ControlItemJson.Item.FanCurve -> FanCurvePreferences.addImported(
                        prefs = prefs,
                        name = item.name,
                        points = item.points,
                        defaultPoints = item.defaultPoints,
                    )
                    is ControlItemJson.Item.Joystick -> JoystickProfilePreferences.addImported(
                        prefs = prefs,
                        profile = item.value,
                    )
                    is ControlItemJson.Item.ButtonLayout -> {
                        ButtonLayoutProfilePreferences.addImported(prefs, item.value)
                    }
                    is ControlItemJson.Item.Performance -> PerformanceProfilePreferences.addImported(
                        prefs = prefs,
                        policies = mutableState.value.performanceProfiles.policies,
                        name = item.name,
                        maxFrequencies = item.maxFrequencies,
                    )
                    is ControlItemJson.Item.Preset -> {
                        importPreset(item)
                    }
                }
            }.isSuccess
            if (success) {
                imported++
                loadPreferences()
            } else {
                failed++
            }
        }
        if (imported > 0) SystemControlService.startOrUpdate(getApplication())
        return ControlImportResult(imported = imported, failed = failed)
    }

    fun addFanCurve(name: String): String {
        val existingIds = mutableState.value.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val template = mutableState.value.fanConfig.activeProfile?.points
            ?: BuiltInFanCurve.NORMAL.factoryPoints
        val config = FanCurvePreferences.add(prefs, name, template)
        mutableState.update { it.copy(fanConfig = config) }
        SystemControlService.startOrUpdate(getApplication())
        return requireNotNull(config.catalog.profiles.firstOrNull { it.id !in existingIds }?.id)
    }

    fun setFanCurve(profileId: String, points: List<FanCurvePoint>) {
        val sanitized = FanCurveSerializer.sanitize(points)
        if (sanitized.size < 2) return
        val current = mutableState.value.fanConfig.catalog.profile(profileId)
        if (current != null && current.points == sanitized) return
        val config = runCatching {
            FanCurvePreferences.savePoints(prefs, profileId, sanitized)
        }.getOrNull() ?: return
        mutableState.update { it.copy(fanConfig = config) }
        SystemControlService.updateFan(getApplication())
    }

    fun setFanCurveAsDefault(profileId: String, points: List<FanCurvePoint>) {
        val config = runCatching {
            FanCurvePreferences.setCurrentAsDefault(prefs, profileId, points)
        }.getOrNull() ?: return
        mutableState.update { it.copy(fanConfig = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun resetFanCurve(profileId: String) {
        val config = FanCurvePreferences.reset(prefs, profileId)
        mutableState.update { it.copy(fanConfig = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun renameFanCurve(profileId: String, name: String) {
        val config = FanCurvePreferences.rename(prefs, profileId, name)
        mutableState.update { it.copy(fanConfig = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun deleteFanCurve(profileId: String) {
        val catalogConfig = FanCurvePreferences.delete(prefs, profileId)
        val curveIds = catalogConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val joystickIds = joystickProfileIds()
        val performanceIds = mutableState.value.performanceProfiles.profiles
            .mapTo(mutableSetOf()) { it.id }
            .takeIf { mutableState.value.performanceProfiles.policies.isNotEmpty() }
        val presets = PresetPreferences.load(
            prefs,
            curveIds,
            joystickIds,
            performanceIds,
        )
        AppProfilePreferences.load(
            prefs = prefs,
            availablePresetIds = presets.catalog.presets.mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = curveIds,
            availableJoystickProfileIds = joystickIds,
            availablePerformanceProfileIds = performanceIds,
        )
        val config = FanSelectionPreferences.apply(prefs, catalogConfig)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun addPreset(name: String): String {
        val curveIds = mutableState.value.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val (_, id) = PresetPreferences.add(prefs, name, curveIds, joystickProfileIds())
        loadPreferences()
        return id
    }

    fun renamePreset(presetId: String, name: String) {
        val curveIds = mutableState.value.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        PresetPreferences.rename(prefs, presetId, name, curveIds, joystickProfileIds())
        loadPreferences()
    }

    fun deletePreset(presetId: String) {
        val curveIds = mutableState.value.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        PresetPreferences.delete(prefs, presetId, curveIds, joystickProfileIds())
        FanSelectionPreferences.apply(prefs)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setPresetFanCurve(presetId: String, profileId: String?) {
        val curveIds = mutableState.value.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        PresetPreferences.setFanCurve(
            prefs, presetId, profileId, curveIds, joystickProfileIds(),
        )
        FanSelectionPreferences.apply(prefs)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun selectGlobalPreset(presetId: String) {
        val curveIds = mutableState.value.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        PresetPreferences.select(prefs, presetId, curveIds, joystickProfileIds())
        FanSelectionPreferences.apply(prefs)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun selectDefaultProfile(isGame: Boolean, profileId: String) {
        val state = mutableState.value
        PresetPreferences.selectDefault(
            prefs = prefs,
            presetId = profileId,
            isGame = isGame,
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAppPreset(packageName: String, presetId: String?) {
        val state = mutableState.value
        AppProfilePreferences.setPreset(
            prefs = prefs,
            packageName = packageName,
            presetId = presetId,
            availablePresetIds = state.presetConfig.catalog.presets
                .mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAppFanCurve(packageName: String, profileId: String?) {
        val state = mutableState.value
        AppProfilePreferences.setFanCurve(
            prefs = prefs,
            packageName = packageName,
            fanCurveId = profileId,
            availablePresetIds = state.presetConfig.catalog.presets
                .mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAppNotificationEnabled(packageName: String, enabled: Boolean?) {
        val state = mutableState.value
        AppProfilePreferences.setNotificationEnabled(
            prefs = prefs,
            packageName = packageName,
            enabled = enabled,
            availablePresetIds = state.presetConfig.catalog.presets
                .mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
    }

    fun addJoystickProfile(name: String): String {
        val (_, id) = JoystickProfilePreferences.add(prefs, name)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
        return id
    }

    fun renameJoystickProfile(profileId: String, name: String) {
        val updated = JoystickProfilePreferences.rename(prefs, profileId, name)
        mutableState.update { it.copy(joystickProfiles = updated) }
        SystemControlService.ensureJoystickUpdated(getApplication())
    }

    fun setJoystickMode(profileId: String, mode: JoystickRgbMode) {
        if (mutableState.value.joystickProfiles.profile(profileId)?.mode == mode) {
            return
        }
        val updated = JoystickProfilePreferences.setMode(prefs, profileId, mode)
        mutableState.update { it.copy(joystickProfiles = updated) }
        SystemControlService.ensureJoystickUpdated(getApplication())
    }

    fun setJoystickColor(profileId: String, red: Int, green: Int, blue: Int) {
        val r = red.coerceIn(0, 255)
        val g = green.coerceIn(0, 255)
        val b = blue.coerceIn(0, 255)
        val current = mutableState.value.joystickProfiles.profile(profileId)
        if (current != null && current.red == r && current.green == g && current.blue == b) {
            return
        }
        val updated = JoystickProfilePreferences.setColor(prefs, profileId, r, g, b)
        mutableState.update { it.copy(joystickProfiles = updated) }
        SystemControlService.ensureJoystickUpdated(getApplication())
    }

    fun setJoystickBrightness(profileId: String, brightness: Int) {
        val normalized = brightness.coerceIn(0, 255)
        if (mutableState.value.joystickProfiles.profile(profileId)?.brightness == normalized) {
            return
        }
        val updated = JoystickProfilePreferences.setBrightness(prefs, profileId, normalized)
        mutableState.update { it.copy(joystickProfiles = updated) }
        SystemControlService.ensureJoystickUpdated(getApplication())
    }

    fun deleteJoystickProfile(profileId: String) {
        val catalog = JoystickProfilePreferences.delete(prefs, profileId)
        val joystickIds = catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val curveIds = mutableState.value.fanConfig.catalog.profiles
            .mapTo(mutableSetOf()) { it.id }
        val presetConfig = PresetPreferences.load(prefs, curveIds, joystickIds)
        AppProfilePreferences.load(
            prefs = prefs,
            availablePresetIds = presetConfig.catalog.presets.mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = curveIds,
            availableJoystickProfileIds = joystickIds,
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setPresetJoystickProfile(presetId: String, profileId: String?) {
        val state = mutableState.value
        PresetPreferences.setJoystickProfile(
            prefs = prefs,
            presetId = presetId,
            joystickProfileId = profileId,
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setPresetNotificationEnabled(presetId: String, enabled: Boolean) {
        val state = mutableState.value
        PresetPreferences.setNotificationEnabled(
            prefs = prefs,
            presetId = presetId,
            enabled = enabled,
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
    }

    fun addButtonLayoutProfile(name: String): String {
        val (_, id) = ButtonLayoutProfilePreferences.add(prefs, name)
        loadPreferences()
        return id
    }

    fun renameButtonLayoutProfile(profileId: String, name: String) {
        ButtonLayoutProfilePreferences.rename(prefs, profileId, name)
        loadPreferences()
    }

    fun setButtonLayout(profileId: String, layout: FaceButtonLayout) {
        ButtonLayoutProfilePreferences.setLayout(prefs, profileId, layout)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setButtonLayoutM1(profileId: String, mapping: GamepadButtonMapping) {
        ButtonLayoutProfilePreferences.setM1(prefs, profileId, mapping)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setButtonLayoutM2(profileId: String, mapping: GamepadButtonMapping) {
        ButtonLayoutProfilePreferences.setM2(prefs, profileId, mapping)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setButtonLayoutTriggerMode(profileId: String, triggerMode: GamepadTriggerMode) {
        ButtonLayoutProfilePreferences.setTriggerMode(prefs, profileId, triggerMode)
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun deleteButtonLayoutProfile(profileId: String) {
        val catalog = ButtonLayoutProfilePreferences.delete(prefs, profileId)
        val state = mutableState.value
        val buttonLayoutIds = catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val fanIds = state.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val joystickIds = state.joystickProfiles.profiles.mapTo(mutableSetOf()) { it.id }
        val performanceIds = state.performanceProfiles.profiles.mapTo(mutableSetOf()) { it.id }
            .takeIf { state.performanceProfiles.policies.isNotEmpty() }
        val presets = PresetPreferences.load(
            prefs,
            fanIds,
            joystickIds,
            performanceIds,
            buttonLayoutIds,
        )
        AppProfilePreferences.load(
            prefs = prefs,
            availablePresetIds = presets.catalog.presets.mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = fanIds,
            availableJoystickProfileIds = joystickIds,
            availablePerformanceProfileIds = performanceIds,
            availableButtonLayoutProfileIds = buttonLayoutIds,
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setPresetButtonLayout(presetId: String, profileId: String?) {
        val state = mutableState.value
        PresetPreferences.setButtonLayout(
            prefs = prefs,
            presetId = presetId,
            buttonLayoutProfileId = profileId,
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
            availablePerformanceProfileIds = state.performanceProfiles.profiles
                .mapTo(mutableSetOf()) { it.id }
                .takeIf { state.performanceProfiles.policies.isNotEmpty() },
            availableButtonLayoutProfileIds = buttonLayoutProfileIds(),
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAppButtonLayout(packageName: String, profileId: String?) {
        val state = mutableState.value
        AppProfilePreferences.setButtonLayout(
            prefs = prefs,
            packageName = packageName,
            buttonLayoutProfileId = profileId,
            availablePresetIds = state.presetConfig.catalog.presets
                .mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
            availablePerformanceProfileIds = state.performanceProfiles.profiles
                .mapTo(mutableSetOf()) { it.id }
                .takeIf { state.performanceProfiles.policies.isNotEmpty() },
            availableButtonLayoutProfileIds = buttonLayoutProfileIds(),
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun addPerformanceProfile(name: String): String? {
        val policies = mutableState.value.performanceProfiles.policies
        val result = PerformanceProfilePreferences.add(prefs, policies, name) ?: return null
        mutableState.update { it.copy(performanceProfiles = result.first) }
        loadPreferences()
        return result.second
    }

    fun updatePerformanceProfile(
        profileId: String,
        name: String,
        maxFrequencies: Map<Int, Int>,
    ) {
        val policies = mutableState.value.performanceProfiles.policies
        PerformanceProfilePreferences.update(
            prefs = prefs,
            policies = policies,
            profileId = profileId,
            name = name,
            maxFrequencies = maxFrequencies,
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun deletePerformanceProfile(profileId: String) {
        val state = mutableState.value
        val config = PerformanceProfilePreferences.delete(
            prefs,
            state.performanceProfiles.policies,
            profileId,
        )
        val performanceIds = config.profiles.mapTo(mutableSetOf()) { it.id }
        val fanIds = state.fanConfig.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val joystickIds = state.joystickProfiles.profiles.mapTo(mutableSetOf()) { it.id }
        val presets = PresetPreferences.load(
            prefs,
            fanIds,
            joystickIds,
            performanceIds,
        )
        AppProfilePreferences.load(
            prefs = prefs,
            availablePresetIds = presets.catalog.presets.mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = fanIds,
            availableJoystickProfileIds = joystickIds,
            availablePerformanceProfileIds = performanceIds,
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setPresetPerformanceProfile(presetId: String, profileId: String?) {
        val state = mutableState.value
        PresetPreferences.setPerformanceProfile(
            prefs = prefs,
            presetId = presetId,
            performanceProfileId = profileId,
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
            availablePerformanceProfileIds = state.performanceProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAppPerformanceProfile(packageName: String, profileId: String?) {
        val state = mutableState.value
        AppProfilePreferences.setPerformanceProfile(
            prefs = prefs,
            packageName = packageName,
            performanceProfileId = profileId,
            availablePresetIds = state.presetConfig.catalog.presets
                .mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
            availablePerformanceProfileIds = state.performanceProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAppJoystickProfile(packageName: String, profileId: String?) {
        val state = mutableState.value
        AppProfilePreferences.setJoystickProfile(
            prefs = prefs,
            packageName = packageName,
            joystickProfileId = profileId,
            availablePresetIds = state.presetConfig.catalog.presets
                .mapTo(mutableSetOf()) { it.id },
            availableFanCurveIds = state.fanConfig.catalog.profiles
                .mapTo(mutableSetOf()) { it.id },
            availableJoystickProfileIds = state.joystickProfiles.profiles
                .mapTo(mutableSetOf()) { it.id },
        )
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun exportAllData(): String {
        val state = mutableState.value
        val context = getApplication<Application>()
        val items = JSONArray()
        fun addItem(sourceId: String, json: String) {
            items.put(JSONObject(json).put("sourceId", sourceId))
        }
        state.fanConfig.catalog.profiles.forEach {
            addItem(it.id, ControlItemJson.encodeFanCurve(it.displayName(context), it))
        }
        state.joystickProfiles.profiles.forEach {
            addItem(it.id, ControlItemJson.encodeJoystick(it))
        }
        state.buttonLayoutProfiles.profiles.forEach {
            addItem(it.id, ControlItemJson.encodeButtonLayout(it))
        }
        state.performanceProfiles.profiles.filter(PerformanceProfile::isEditable).forEach {
            addItem(it.id, ControlItemJson.encodePerformance(it.displayName(context), it))
        }
        state.presetConfig.catalog.presets.forEach {
            addItem(it.id, ControlItemJson.encodePreset(it, name = it.displayName(context)))
        }

        val apps = JSONArray()
        state.appProfiles.values
            .filter { profile ->
                profile.presetId != null || profile.fanCurveId != null ||
                    profile.joystickId != null || profile.buttonLayoutId != null ||
                    profile.performanceProfileId != null
            }
            .sortedBy(AppControlProfile::packageName)
            .forEach { profile ->
                apps.put(
                    JSONObject()
                        .put("packageName", profile.packageName)
                        .put("presetId", profile.presetId ?: JSONObject.NULL)
                        .put("fanCurveId", profile.fanCurveId ?: JSONObject.NULL)
                        .put("joystickId", profile.joystickId ?: JSONObject.NULL)
                        .put("buttonLayoutId", profile.buttonLayoutId ?: JSONObject.NULL)
                        .put(
                            "performanceProfileId",
                            profile.performanceProfileId ?: JSONObject.NULL,
                        )
                )
            }

        val settings = JSONObject()
        settings.put("gamePresetId", state.presetConfig.selectedPresetId)
        settings.put("nonGamePresetId", state.presetConfig.selectedNonGamePresetId)
        (state.fanSelection.source as? FanSelectionSource.DirectCurve)?.let {
            settings.put("fanCurveId", it.profileId)
        } ?: settings.put("fanCurveId", JSONObject.NULL)
        settings.put("fanEnabled", state.fanSelection.enabled)
        val joystickSelection = JoystickSelectionPreferences.load(prefs, state.joystickProfiles)
        (joystickSelection.source as? JoystickSelectionSource.DirectProfile)?.let {
            settings.put("joystickProfileId", it.profileId)
        } ?: settings.put("joystickProfileId", JSONObject.NULL)
        settings.put("joystickEnabled", joystickSelection.enabled)
        settings.put(
            "buttonLayoutTileId",
            ButtonLayoutTilePreferences.selectedProfileId(prefs, state.buttonLayoutProfiles)
                ?: JSONObject.NULL,
        )
        settings.put(
            "performanceTileId",
            PerformanceTilePreferences.selectedProfileId(prefs, state.performanceProfiles)
                ?: JSONObject.NULL,
        )
        settings.put("overlayEnabled", state.overlayEnabled)
        settings.put("autoStartEnabled", state.autoStartEnabled)
        settings.put("profileSwitchToastsEnabled", state.profileSwitchToastsEnabled)
        settings.put("usbThermalControlEnabled", state.usbThermalControl.enabled)
        settings.put(
            "usbThermalFanCurve",
            FanCurveSerializer.serialize(state.usbThermalControl.profile.points),
        )
        settings.put(
            "usbThermalFanCurveDefault",
            FanCurveSerializer.serialize(state.usbThermalControl.profile.defaultPoints),
        )
        settings.put("usbThermalSlowChargeEnabled", state.usbThermalSlowChargeEnabled)
        settings.put("thermalProtectionDisabled", state.thermalProtectionDisabled)
        settings.put(
            "slowChargingEnabled",
            prefs.getBoolean(Prefs.SLOW_CHARGING_ENABLED, false),
        )
        settings.put("overlayX", prefs.getInt(Prefs.OVERLAY_X, Prefs.DEFAULT_OVERLAY_X))
        settings.put("overlayY", prefs.getInt(Prefs.OVERLAY_Y, Prefs.DEFAULT_OVERLAY_Y))

        return JSONObject()
            .put("format", "retro-control-data")
            .put("version", 1)
            .put("items", items)
            .put("apps", apps)
            .put("settings", settings)
            .toString(2)
    }

    fun importAllData(json: String) {
        val root = JSONObject(json)
        require(root.optString("format") == "retro-control-data") { "Unsupported data file" }
        require(root.optInt("version", -1) == 1) { "Unsupported data version" }
        val entries = root.getJSONArray("items").let { array ->
            buildList {
                repeat(array.length()) { index ->
                    val value = array.getJSONObject(index)
                    val sourceId = value.getString("sourceId").takeIf(String::isNotBlank)
                        ?: error("A data item requires an id")
                    add(sourceId to ControlItemJson.decode(value.toString()))
                }
            }
        }
        val apps = root.optJSONArray("apps") ?: JSONArray()
        val settings = root.optJSONObject("settings") ?: JSONObject()
        val context = getApplication<Application>()
        val policies = mutableState.value.performanceProfiles.policies
        val fanIds = mutableMapOf<String, String>()
        val joystickIds = mutableMapOf<String, String>()
        val buttonLayoutIds = mutableMapOf<String, String>()
        val performanceIds = mutableMapOf<String, String>()
        val presetIds = mutableMapOf<String, String>()
        BuiltInPerformanceProfile.entries.associateTo(performanceIds) { it.id to it.id }

        val fanNames = mutableState.value.fanConfig.catalog.profiles
            .mapTo(mutableSetOf()) { it.displayName(context) }
        entries.forEach { (sourceId, item) ->
            if (item !is ControlItemJson.Item.FanCurve) return@forEach
            val config = FanCurvePreferences.addImported(
                prefs,
                uniqueImportedName(item.name, fanNames),
                item.points,
                item.defaultPoints,
            )
            fanIds[sourceId] = requireNotNull(config.catalog.profiles.lastOrNull()).id
        }

        val joystickNames = JoystickProfilePreferences.load(prefs).profiles
            .mapTo(mutableSetOf()) { it.name }
        entries.forEach { (sourceId, item) ->
            if (item !is ControlItemJson.Item.Joystick) return@forEach
            val catalog = JoystickProfilePreferences.addImported(
                prefs,
                item.value.copy(name = uniqueImportedName(item.name, joystickNames)),
            )
            joystickIds[sourceId] = requireNotNull(catalog.profiles.lastOrNull()).id
        }

        val buttonNames = ButtonLayoutProfilePreferences.load(prefs).profiles
            .mapTo(mutableSetOf()) { it.name }
        entries.forEach { (sourceId, item) ->
            if (item !is ControlItemJson.Item.ButtonLayout) return@forEach
            val catalog = ButtonLayoutProfilePreferences.addImported(
                prefs,
                item.value.copy(name = uniqueImportedName(item.name, buttonNames)),
            )
            buttonLayoutIds[sourceId] = requireNotNull(catalog.profiles.lastOrNull()).id
        }

        val performanceNames = PerformanceProfilePreferences.load(prefs, policies).profiles
            .mapTo(mutableSetOf()) { it.displayName(context) }
        entries.forEach { (sourceId, item) ->
            if (item !is ControlItemJson.Item.Performance) return@forEach
            val config = PerformanceProfilePreferences.addImported(
                prefs,
                policies,
                uniqueImportedName(item.name, performanceNames),
                item.maxFrequencies,
            )
            performanceIds[sourceId] = requireNotNull(config.profiles.lastOrNull()).id
        }

        fun mapped(id: String?, ids: Map<String, String>): String? = id?.let(ids::get)
        val fanIdSet = FanCurvePreferences.load(prefs).catalog.profiles.mapTo(mutableSetOf()) { it.id }
        val joystickIdSet = JoystickProfilePreferences.load(prefs).profiles
            .mapTo(mutableSetOf()) { it.id }
        val buttonIdSet = ButtonLayoutProfilePreferences.load(prefs).profiles
            .mapTo(mutableSetOf()) { it.id }
        val performanceIdSet = PerformanceProfilePreferences.load(prefs, policies).profiles
            .mapTo(mutableSetOf()) { it.id }
        val presetNames = mutableState.value.presetConfig.catalog.presets
            .mapTo(mutableSetOf()) { it.displayName(context) }
        entries.forEach { (sourceId, item) ->
            if (item !is ControlItemJson.Item.Preset) return@forEach
            val imported = item.value.copy(
                name = uniqueImportedName(item.name, presetNames),
                fanCurveId = mapped(item.value.fanCurveId, fanIds),
                joystickId = mapped(item.value.joystickId, joystickIds),
                buttonLayoutId = mapped(item.value.buttonLayoutId, buttonLayoutIds),
                performanceProfileId = mapped(
                    item.value.performanceProfileId,
                    performanceIds,
                ),
            )
            val config = PresetPreferences.addImported(
                prefs,
                imported,
                fanIdSet,
                joystickIdSet,
                performanceIdSet,
                buttonIdSet,
            )
            presetIds[sourceId] = requireNotNull(config.catalog.presets.lastOrNull()).id
        }

        val presetIdSet = PresetPreferences.load(
            prefs,
            fanIdSet,
            joystickIdSet,
            performanceIdSet,
            buttonIdSet,
        ).catalog.presets.mapTo(mutableSetOf()) { it.id }
        val installedPackages = mutableState.value.installedApps.mapTo(mutableSetOf()) {
            it.packageName
        }
        val existingAppProfiles = mutableState.value.appProfiles
        val importedAppProfiles = buildMap<String, AppControlProfile> {
            repeat(apps.length()) { index ->
                val app = apps.getJSONObject(index)
                val packageName = app.optString("packageName")
                if (packageName !in installedPackages) return@repeat
                put(
                    packageName,
                    AppControlProfile(
                        packageName = packageName,
                        presetId = mapped(app.nullableString("presetId"), presetIds),
                        fanCurveId = mapped(app.nullableString("fanCurveId"), fanIds),
                        joystickId = mapped(app.nullableString("joystickId"), joystickIds),
                        buttonLayoutId = mapped(app.nullableString("buttonLayoutId"), buttonLayoutIds),
                        performanceProfileId = mapped(
                            app.nullableString("performanceProfileId"),
                            performanceIds,
                        ),
                        notificationEnabled = existingAppProfiles[packageName]?.notificationEnabled,
                    ),
                )
            }
        }
        if (importedAppProfiles.isNotEmpty()) {
            AppProfilePreferences.putBatch(
                prefs = prefs,
                updates = importedAppProfiles,
                availablePresetIds = presetIdSet,
                availableFanCurveIds = fanIdSet,
                availableJoystickProfileIds = joystickIdSet,
                availablePerformanceProfileIds = performanceIdSet,
                availableButtonLayoutProfileIds = buttonIdSet,
            )
        }

        mapped(settings.nullableString("gamePresetId"), presetIds)?.let {
            PresetPreferences.selectDefault(
                prefs, it, true, fanIdSet, joystickIdSet, performanceIdSet, buttonIdSet,
            )
        }
        mapped(settings.nullableString("nonGamePresetId"), presetIds)?.let {
            PresetPreferences.selectDefault(
                prefs, it, false, fanIdSet, joystickIdSet, performanceIdSet, buttonIdSet,
            )
        }
        mapped(settings.nullableString("fanCurveId"), fanIds)?.let {
            FanSelectionPreferences.selectDirectCurve(prefs, it)
        } ?: FanSelectionPreferences.selectFollowPreset(prefs)
        if (settings.optBoolean("fanEnabled", true) !=
            FanSelectionPreferences.load(prefs, FanCurvePreferences.load(prefs)).enabled
        ) {
            FanSelectionPreferences.toggle(prefs)
        }
        mapped(settings.nullableString("joystickProfileId"), joystickIds)?.let {
            JoystickSelectionPreferences.selectDirectProfile(prefs, it)
        } ?: JoystickSelectionPreferences.selectFollowProfile(prefs)
        if (settings.optBoolean("joystickEnabled", true) !=
            JoystickSelectionPreferences.load(
                prefs,
                JoystickProfilePreferences.load(prefs),
            ).enabled
        ) {
            JoystickSelectionPreferences.toggle(prefs)
        }
        if (settings.has("buttonLayoutTileId")) {
            mapped(settings.nullableString("buttonLayoutTileId"), buttonLayoutIds)?.let {
                ButtonLayoutTilePreferences.select(prefs, it)
            } ?: ButtonLayoutTilePreferences.clearSelection(prefs)
        }
        if (settings.has("performanceTileId")) {
            mapped(settings.nullableString("performanceTileId"), performanceIds)?.let {
                PerformanceTilePreferences.select(prefs, it)
            } ?: PerformanceTilePreferences.clearSelection(prefs)
        }
        prefs.edit {
            settings.copyBoolean("overlayEnabled", Prefs.OVERLAY_ENABLED, this)
            settings.copyBoolean("autoStartEnabled", Prefs.AUTO_START_ENABLED, this)
            settings.copyBoolean(
                "profileSwitchToastsEnabled",
                Prefs.PROFILE_SWITCH_TOASTS_ENABLED,
                this,
            )
            settings.copyBoolean(
                "thermalProtectionDisabled",
                Prefs.THERMAL_PROTECTION_DISABLED,
                this,
            )
            settings.copyBoolean(
                "slowChargingEnabled",
                Prefs.SLOW_CHARGING_ENABLED,
                this,
            )
            putBoolean(
                Prefs.USB_THERMAL_SLOW_CHARGE_ENABLED,
                settings.optBoolean(
                    "usbThermalSlowChargeEnabled",
                    BundledDefaultConfig.settingBoolean("usbThermalSlowChargeEnabled"),
                ),
            )
            if (settings.has("overlayX")) putInt(Prefs.OVERLAY_X, settings.getInt("overlayX"))
            if (settings.has("overlayY")) putInt(Prefs.OVERLAY_Y, settings.getInt("overlayY"))
        }
        if (settings.has("usbThermalFanCurve")) {
            val factory = UsbThermalFanControl.factoryPoints
            UsbThermalFanCurvePreferences.replace(
                prefs = prefs,
                enabled = settings.optBoolean("usbThermalControlEnabled", true),
                points = FanCurveSerializer.parse(
                    settings.optString("usbThermalFanCurve"),
                    factory,
                ),
                defaultPoints = FanCurveSerializer.parse(
                    settings.optString("usbThermalFanCurveDefault"),
                    factory,
                ),
            )
        } else if (settings.has("usbThermalControlEnabled")) {
            UsbThermalFanCurvePreferences.setEnabled(
                prefs,
                settings.getBoolean("usbThermalControlEnabled"),
            )
        }
        loadPreferences()
        SystemControlService.startOrUpdate(context)
    }

    fun exportAllDataToUri(uri: Uri) {
        runDataTransfer {
            val context = getApplication<Application>()
            val success = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")
                    ?.bufferedWriter()
                    ?.use { it.write(exportAllData()) }
                    ?: error("Unable to open export file")
            }.isSuccess
            if (success) DataTransferFeedback.DataExported else DataTransferFeedback.TransferFailed
        }
    }

    fun importDataFromUri(uri: Uri) {
        runDataTransfer {
            val context = getApplication<Application>()
            val success = runCatching {
                val json = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    ?: error("Unable to open import file")
                when (JSONObject(json).optString("format")) {
                    "retro-control-data" -> importAllData(json)
                    "retro-control-item", "fan-curve" -> {
                        val result = importControlItems(listOf(json))
                        check(result.imported == 1 && result.failed == 0)
                    }
                    else -> error("Unsupported data file")
                }
            }.isSuccess
            if (success) DataTransferFeedback.DataImported else DataTransferFeedback.TransferFailed
        }
    }

    internal fun exportControlFilesToTree(treeUri: Uri, files: List<PendingExportFile>) {
        runDataTransfer {
            val context = getApplication<Application>()
            val (exported, failed) = context.exportControlFiles(treeUri, files)
            DataTransferFeedback.ItemsExported(exported = exported, failed = failed)
        }
    }

    private fun runDataTransfer(block: () -> DataTransferFeedback) {
        viewModelScope.launch(Dispatchers.IO) {
            transferMutex.withLock {
                mutableTransferState.value = DataTransferState(inProgress = true)
                val feedback = try {
                    block()
                } finally {
                    mutableTransferState.value = DataTransferState(inProgress = false)
                }
                transferFeedbackChannel.send(feedback)
            }
        }
    }

    fun resetAllData() {
        val thermalTripBackups = retainedPreferencesOnReset(prefs.all)
        prefs.edit {
            clear()
            thermalTripBackups.forEach { (key, value) -> putInt(key, value as Int) }
        }
        loadPreferences()
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(Prefs.OVERLAY_ENABLED, enabled) }
        mutableState.update { it.copy(overlayEnabled = enabled) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setAutoStartEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(Prefs.AUTO_START_ENABLED, enabled) }
        mutableState.update { it.copy(autoStartEnabled = enabled) }
    }

    fun setAmbilightLeftStickLower(lower: Boolean) {
        AmbilightPreferences.setLeftStickLayout(
            prefs,
            if (lower) AmbilightPreferences.LeftStickLayout.LOWER
            else AmbilightPreferences.LeftStickLayout.UPPER,
        )
        mutableState.update { it.copy(ambilightLeftStickLower = lower) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setProfileSwitchToastsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(Prefs.PROFILE_SWITCH_TOASTS_ENABLED, enabled) }
        mutableState.update { it.copy(profileSwitchToastsEnabled = enabled) }
    }

    fun setUsbThermalControlEnabled(enabled: Boolean) {
        val config = UsbThermalFanCurvePreferences.setEnabled(prefs, enabled)
        mutableState.update { it.copy(usbThermalControl = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setUsbThermalFanCurve(points: List<FanCurvePoint>) {
        val sanitized = FanCurveSerializer.sanitize(points)
        if (sanitized.size < 2) return
        if (mutableState.value.usbThermalControl.profile.points == sanitized) return
        val config = runCatching {
            UsbThermalFanCurvePreferences.savePoints(prefs, sanitized)
        }.getOrNull() ?: return
        mutableState.update { it.copy(usbThermalControl = config) }
        SystemControlService.updateFan(getApplication())
    }

    fun setUsbThermalFanCurveAsDefault(points: List<FanCurvePoint>) {
        val config = runCatching {
            UsbThermalFanCurvePreferences.setCurrentAsDefault(prefs, points)
        }.getOrNull() ?: return
        mutableState.update { it.copy(usbThermalControl = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun resetUsbThermalFanCurve() {
        val config = UsbThermalFanCurvePreferences.reset(prefs)
        mutableState.update { it.copy(usbThermalControl = config) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setUsbThermalSlowChargeEnabled(enabled: Boolean) {
        ChargeSpeedPreferences.setUsbThermalSlowChargeEnabled(prefs, enabled)
        mutableState.update { it.copy(usbThermalSlowChargeEnabled = enabled) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun setThermalProtectionDisabled(disabled: Boolean) {
        prefs.edit { putBoolean(Prefs.THERMAL_PROTECTION_DISABLED, disabled) }
        mutableState.update { it.copy(thermalProtectionDisabled = disabled) }
        SystemControlService.startOrUpdate(getApplication())
    }

    fun refreshRp6Tweaks() {
        if (!RootAccessManager.hasRoot.value) return
        if (pendingRp6TweakMutations.get() > 0) return
        viewModelScope.launch {
            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                rp6TweaksMutex.withLock {
                    if (pendingRp6TweakMutations.get() > 0) null
                    else Rp6TweaksController.readState()
                }
            }
            if (result != null && pendingRp6TweakMutations.get() == 0) {
                result.onSuccess { tweaks ->
                    Rp6TweaksPreferences.save(prefs, tweaks, bootCount)
                    mutableState.update { it.copy(rp6Tweaks = tweaks) }
                }
            }
        }
    }

    fun setSensorOrientEnabled(enabled: Boolean, onFailure: () -> Unit = {}) {
        runRp6TweakUpdate(
            optimistic = { it.withOptimisticSensorOrient(enabled) },
            onFailure = onFailure,
        ) { _, next ->
            Rp6TweaksController.setSensorOrientEnabled(enabled, next)
        }
    }

    fun setLauncherUnfixEnabled(enabled: Boolean, onFailure: () -> Unit = {}) {
        runRp6TweakUpdate(
            optimistic = { it.withOptimisticLauncherUnfix(enabled) },
            onFailure = onFailure,
        ) { _, next ->
            Rp6TweaksController.setLauncherUnfixEnabled(enabled, next)
        }
    }

    fun setIconMaskEnabled(enabled: Boolean, onFailure: () -> Unit = {}) {
        runRp6TweakUpdate(
            optimistic = { it.withOptimisticIconMaskEnabled(enabled) },
            onFailure = onFailure,
        ) { _, _ ->
            Rp6TweaksController.setIconMaskEnabled(getApplication(), enabled)
        }
    }

    fun setIconMaskShape(shape: IconMaskShape, onFailure: () -> Unit = {}) {
        val current = mutableState.value.rp6Tweaks
        if (current.iconMaskEnabled && current.iconMaskShape == shape) return
        runRp6TweakUpdate(
            optimistic = { it.withOptimisticIconMaskShape(shape) },
            // Let the shape-picker dialog finish dismissing cleanly before OMS triggers asset updates.
            preExecuteDelayMs = 220L,
            onFailure = onFailure,
        ) { previous, _ ->
            Rp6TweaksController.setIconMaskShape(getApplication(), shape, previous)
        }
    }

    fun rebootDevice(onFailure: () -> Unit = {}) {
        viewModelScope.launch {
            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                Rp6TweaksController.rebootDevice()
            }
            if (result.isFailure) onFailure()
        }
    }

    private fun runRp6TweakUpdate(
        optimistic: (Rp6TweaksState) -> Rp6TweaksState,
        preExecuteDelayMs: Long = 0L,
        onFailure: () -> Unit,
        block: (previous: Rp6TweaksState, next: Rp6TweaksState) -> Result<Rp6TweaksState>,
    ) {
        val previous = mutableState.value.rp6Tweaks
        val next = optimistic(previous)
        Rp6TweaksPreferences.save(prefs, next, bootCount)
        mutableState.update { it.copy(rp6Tweaks = next) }

        pendingRp6TweakMutations.incrementAndGet()
        viewModelScope.launch {
            if (preExecuteDelayMs > 0L) delay(preExecuteDelayMs)
            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                rp6TweaksMutex.withLock { block(previous, next) }
            }
            val remaining = pendingRp6TweakMutations.decrementAndGet()
            result
                .onSuccess { reconciled ->
                    if (remaining == 0) {
                        Rp6TweaksPreferences.save(prefs, reconciled, bootCount)
                        mutableState.update { it.copy(rp6Tweaks = reconciled) }
                    }
                }
                .onFailure {
                    if (remaining == 0) {
                        Rp6TweaksPreferences.save(prefs, previous, bootCount)
                        mutableState.update { it.copy(rp6Tweaks = previous) }
                        refreshRp6Tweaks()
                    }
                    onFailure()
                }
        }
    }

    private fun joystickProfileIds(): Set<String> =
        mutableState.value.joystickProfiles.profiles.mapTo(mutableSetOf()) { it.id }

    private fun buttonLayoutProfileIds(): Set<String> =
        mutableState.value.buttonLayoutProfiles.profiles.mapTo(mutableSetOf()) { it.id }

    private fun refreshPerformancePolicies() {
        viewModelScope.launch(Dispatchers.IO) {
            val policies = CpuFrequencyController.detectPolicies(forceRefresh = true)
            val config = PerformanceProfilePreferences.load(prefs, policies)
            mutableState.update { it.copy(performanceProfiles = config) }
            loadPreferences()
        }
    }
}

internal fun uniqueImportedName(name: String, usedNames: MutableSet<String>): String {
    val clean = name.trim().take(40).ifBlank { "Imported" }
    if (usedNames.none { it.equals(clean, ignoreCase = true) }) {
        usedNames += clean
        return clean
    }
    var index = 1
    while (true) {
        val suffix = ".$index"
        val candidate = clean.take(40 - suffix.length) + suffix
        if (usedNames.none { it.equals(candidate, ignoreCase = true) }) {
            usedNames += candidate
            return candidate
        }
        index++
    }
}

private fun JSONObject.nullableString(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf(String::isNotBlank)

private fun JSONObject.copyBoolean(
    sourceKey: String,
    targetKey: String,
    editor: SharedPreferences.Editor,
) {
    if (has(sourceKey)) editor.putBoolean(targetKey, getBoolean(sourceKey))
}

internal fun retainedPreferencesOnReset(values: Map<String, *>): Map<String, *> =
    values.filterKeys(Prefs::isKernelFanTripBackup)

private val IGNORED_DASHBOARD_PREF_KEYS = setOf(
    Prefs.OVERLAY_X,
    Prefs.OVERLAY_Y,
    Prefs.OVERLAY_DISPLAY_MODE,
    Prefs.CURRENT_FOREGROUND_APP,
    Prefs.LAST_APPLIED_PERFORMANCE_PROFILE,
    Prefs.SLOW_CHARGING_ENABLED,
    Prefs.ROOT_NOTICE_ACKNOWLEDGED,
    Prefs.FIRST_LAUNCH_ACCESS_SHOWN,
    Prefs.AMBILIGHT_TILE_ENABLED,
    Prefs.AMBILIGHT_BRIGHTNESS,
    Prefs.JOYSTICK_SELECTION_SOURCE,
    Prefs.JOYSTICK_SELECTION_PROFILE,
    Prefs.JOYSTICK_TILE_ENABLED,
    Prefs.BUTTON_LAYOUT_TILE_PROFILE,
    Prefs.PERFORMANCE_TILE_PROFILE,
    KEY_NOTIFICATION_PERMISSION_REQUESTED,
)

private fun isIgnoredDashboardPrefKey(key: String): Boolean =
    key in IGNORED_DASHBOARD_PREF_KEYS ||
        Prefs.isKernelFanTripBackup(key) ||
        key.startsWith("rp6_tweaks_")

internal fun Context.exportControlFiles(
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

internal fun ContentResolver.childDisplayNames(treeUri: Uri): Set<String> =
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

internal fun uniqueJsonFileName(itemName: String, usedNames: Set<String>): String {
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
