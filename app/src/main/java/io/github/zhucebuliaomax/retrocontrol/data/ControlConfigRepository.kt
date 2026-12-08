package io.github.zhucebuliaomax.retrocontrol.data

import android.content.SharedPreferences

/**
 * Immutable point-in-time snapshot of all control catalogs, presets, and per-app profiles.
 *
 * All ID sets and maps exposed by a snapshot are never mutated after publication.
 */
data class ControlConfigSnapshot(
    val version: Long,
    val fanConfig: FanControlConfig,
    val fanIds: Set<String>,
    val joystickCatalog: JoystickProfileCatalog,
    val joystickIds: Set<String>,
    val buttonLayoutCatalog: ButtonLayoutProfileCatalog,
    val buttonLayoutIds: Set<String>,
    val performanceConfig: PerformanceProfileConfig,
    val performanceIds: Set<String>?,
    val presetConfig: ControlPresetConfig,
    val presetIds: Set<String>,
    val appProfiles: Map<String, AppControlProfile>,
)

/**
 * Thread-safe, versioned in-memory repository for [ControlConfigSnapshot].
 *
 * Each domain is cached against the raw [SharedPreferences] values it depends on (plus any
 * upstream ID sets / CPU policies). Because raw values are checked on every [snapshot] call
 * using a fast pointer-equality shortcut (`===` before `==`), any write to [SharedPreferences]
 * from any thread is observed immediately with zero stale-read window, even before asynchronous
 * `OnSharedPreferenceChangeListener` callbacks fire.
 */
class ControlConfigRepository internal constructor(
    private val loadFan: (SharedPreferences) -> FanControlConfig = FanCurvePreferences::load,
    private val loadJoystick: (SharedPreferences) -> JoystickProfileCatalog =
        JoystickProfilePreferences::load,
    private val loadButtonLayout: (SharedPreferences) -> ButtonLayoutProfileCatalog =
        ButtonLayoutProfilePreferences::load,
    private val loadPerformance: (
        SharedPreferences,
        List<CpuFrequencyPolicy>,
    ) -> PerformanceProfileConfig = PerformanceProfilePreferences::load,
    private val loadPresets: (
        SharedPreferences,
        Set<String>,
        Set<String>,
        Set<String>?,
        Set<String>?,
    ) -> ControlPresetConfig = PresetPreferences::load,
    private val loadAppProfiles: (
        SharedPreferences,
        Set<String>,
        Set<String>,
        Set<String>,
        Set<String>?,
        Set<String>?,
    ) -> Map<String, AppControlProfile> = AppProfilePreferences::load,
) {
    constructor() : this(
        loadFan = FanCurvePreferences::load,
        loadJoystick = JoystickProfilePreferences::load,
        loadButtonLayout = ButtonLayoutProfilePreferences::load,
        loadPerformance = PerformanceProfilePreferences::load,
        loadPresets = PresetPreferences::load,
        loadAppProfiles = AppProfilePreferences::load,
    )
    private val lock = Any()

    private var cachedPrefsIdentity: SharedPreferences? = null
    private var version: Long = 0L
    private var cachedSnapshot: ControlConfigSnapshot? = null

    // Fan domain cache
    private var cachedRawFanCatalog: String? = null
    private var cachedFanCatalog: FanCurveCatalog? = null
    private var cachedFanIds: Set<String> = emptySet()
    private var cachedFanMode: String? = null
    private var cachedLastFanCurve: String? = null
    private var cachedFanConfig: FanControlConfig? = null

    // Joystick domain cache
    private var cachedRawJoystickCatalog: String? = null
    private var cachedJoystickCatalog: JoystickProfileCatalog? = null
    private var cachedJoystickIds: Set<String> = emptySet()

    // Button layout domain cache
    private var cachedRawButtonCatalog: String? = null
    private var cachedButtonLayoutCatalog: ButtonLayoutProfileCatalog? = null
    private var cachedButtonLayoutIds: Set<String> = emptySet()

    // Performance domain cache
    private var cachedRawPerfCatalog: String? = null
    private var cachedPolicies: List<CpuFrequencyPolicy>? = null
    private var cachedPerformanceConfig: PerformanceProfileConfig? = null
    private var cachedPerformanceIds: Set<String>? = null

    // Preset domain cache
    private var cachedRawPresetCatalog: String? = null
    private var cachedRawSelectedPreset: String? = null
    private var cachedRawSelectedGame: String? = null
    private var cachedRawSelectedNonGame: String? = null
    private var cachedPresetFanIds: Set<String>? = null
    private var cachedPresetJoystickIds: Set<String>? = null
    private var cachedPresetPerformanceIds: Set<String>? = null
    private var cachedPresetButtonLayoutIds: Set<String>? = null
    private var cachedPresetConfig: ControlPresetConfig? = null
    private var cachedPresetIds: Set<String> = emptySet()

    // App profiles domain cache
    private var hasCachedAppProfiles: Boolean = false
    private var cachedRawAppCatalog: String? = null
    private var cachedAppPresetIds: Set<String>? = null
    private var cachedAppFanIds: Set<String>? = null
    private var cachedAppJoystickIds: Set<String>? = null
    private var cachedAppPerformanceIds: Set<String>? = null
    private var cachedAppButtonLayoutIds: Set<String>? = null
    private var cachedAppProfiles: Map<String, AppControlProfile> = emptyMap()

    @Volatile
    internal var fanCatalogDecodes: Int = 0
        private set

    @Volatile
    internal var joystickCatalogDecodes: Int = 0
        private set

    @Volatile
    internal var buttonLayoutCatalogDecodes: Int = 0
        private set

    @Volatile
    internal var performanceCatalogDecodes: Int = 0
        private set

    @Volatile
    internal var presetCatalogDecodes: Int = 0
        private set

    @Volatile
    internal var appProfileCatalogDecodes: Int = 0
        private set

    internal val totalCatalogDecodes: Int
        get() = synchronized(lock) {
            fanCatalogDecodes +
                joystickCatalogDecodes +
                buttonLayoutCatalogDecodes +
                performanceCatalogDecodes +
                presetCatalogDecodes +
                appProfileCatalogDecodes
        }

    fun snapshot(
        prefs: SharedPreferences,
        policies: List<CpuFrequencyPolicy> = emptyList(),
    ): ControlConfigSnapshot {
        return synchronized(lock) {
        if (prefs !== cachedPrefsIdentity) {
            clearCachedDomainsLocked()
            cachedPrefsIdentity = prefs
        }

        var rebuilt = false

        // 1. Fan domain
        val rawFanCatalog = prefs.getString(Prefs.FAN_CURVE_CATALOG, null)
        val rawFanMode = prefs.getString(Prefs.FAN_MODE, null)
        val rawLastFanCurve = prefs.getString(Prefs.LAST_FAN_CURVE, null)
        val fanUnchanged = cachedFanConfig != null &&
            rawFanCatalog != null &&
            sameString(cachedRawFanCatalog, rawFanCatalog) &&
            sameString(cachedFanMode, rawFanMode) &&
            sameString(cachedLastFanCurve, rawLastFanCurve)
        if (!fanUnchanged) {
            val catalog = cachedFanCatalog
            val fastMode = if (
                catalog != null &&
                rawFanCatalog != null &&
                sameString(cachedRawFanCatalog, rawFanCatalog)
            ) {
                tryResolveFanModeWithoutPersistence(rawFanMode, catalog)
            } else {
                FastFanModeResult.Fallback
            }

            when (fastMode) {
                is FastFanModeResult.Resolved -> {
                    val previousConfig = cachedFanConfig
                    if (previousConfig == null || previousConfig.activeProfileId != fastMode.activeProfileId) {
                        cachedFanConfig = FanControlConfig(
                            catalog = catalog!!,
                            activeProfileId = fastMode.activeProfileId,
                        )
                        rebuilt = true
                    }
                    cachedFanMode = rawFanMode
                    cachedLastFanCurve = rawLastFanCurve
                }
                FastFanModeResult.Fallback -> {
                    val loaded = loadFan(prefs)
                    fanCatalogDecodes += 1
                    cachedRawFanCatalog = prefs.getString(Prefs.FAN_CURVE_CATALOG, null)
                    cachedFanMode = prefs.getString(Prefs.FAN_MODE, null)
                    cachedLastFanCurve = prefs.getString(Prefs.LAST_FAN_CURVE, null)
                    cachedFanCatalog = loaded.catalog
                    val newFanIds = loaded.catalog.profiles.mapTo(LinkedHashSet()) { it.id }
                    if (cachedFanIds != newFanIds) {
                        cachedFanIds = newFanIds
                    }
                    cachedFanConfig = loaded
                    rebuilt = true
                }
            }
        }

        // 2. Joystick domain
        val rawJoystickCatalog = prefs.getString(Prefs.JOYSTICK_PROFILE_CATALOG, null)
        val joystickUnchanged = cachedJoystickCatalog != null &&
            rawJoystickCatalog != null &&
            sameString(cachedRawJoystickCatalog, rawJoystickCatalog)
        if (!joystickUnchanged) {
            val loaded = loadJoystick(prefs)
            joystickCatalogDecodes += 1
            cachedRawJoystickCatalog = prefs.getString(Prefs.JOYSTICK_PROFILE_CATALOG, null)
            cachedJoystickCatalog = loaded
            val newJoystickIds = loaded.profiles.mapTo(LinkedHashSet()) { it.id }
            if (cachedJoystickIds != newJoystickIds) {
                cachedJoystickIds = newJoystickIds
            }
            rebuilt = true
        }

        // 3. Button layout domain
        val rawButtonCatalog = prefs.getString(Prefs.BUTTON_LAYOUT_PROFILE_CATALOG, null)
        val buttonUnchanged = cachedButtonLayoutCatalog != null &&
            rawButtonCatalog != null &&
            sameString(cachedRawButtonCatalog, rawButtonCatalog)
        if (!buttonUnchanged) {
            val loaded = loadButtonLayout(prefs)
            buttonLayoutCatalogDecodes += 1
            cachedRawButtonCatalog = prefs.getString(Prefs.BUTTON_LAYOUT_PROFILE_CATALOG, null)
            cachedButtonLayoutCatalog = loaded
            val newButtonIds = loaded.profiles.mapTo(LinkedHashSet()) { it.id }
            if (cachedButtonLayoutIds != newButtonIds) {
                cachedButtonLayoutIds = newButtonIds
            }
            rebuilt = true
        }

        // 4. Performance domain
        val rawPerfCatalog = prefs.getString(Prefs.PERFORMANCE_PROFILE_CATALOG, null)
        val perfUnchanged = cachedPerformanceConfig != null &&
            sameString(cachedRawPerfCatalog, rawPerfCatalog) &&
            (rawPerfCatalog != null || policies.isEmpty()) &&
            samePolicies(cachedPolicies, policies)
        if (!perfUnchanged) {
            val policiesSnapshot = policies.toList()
            val loaded = loadPerformance(prefs, policiesSnapshot)
            performanceCatalogDecodes += 1
            cachedRawPerfCatalog = prefs.getString(Prefs.PERFORMANCE_PROFILE_CATALOG, null)
            cachedPolicies = policiesSnapshot
            cachedPerformanceConfig = loaded
            val newPerfIds = if (policiesSnapshot.isEmpty()) {
                null
            } else {
                loaded.profiles.mapTo(LinkedHashSet()) { it.id }
            }
            if (cachedPerformanceIds != newPerfIds) {
                cachedPerformanceIds = newPerfIds
            }
            rebuilt = true
        }

        // 5. Preset domain
        val rawPresetCatalog = prefs.getString(Prefs.PRESET_CATALOG, null)
        val rawSelectedPreset = prefs.getString(Prefs.SELECTED_PRESET, null)
        val rawSelectedGame = prefs.getString(Prefs.SELECTED_GAME_PROFILE, null)
        val rawSelectedNonGame = prefs.getString(Prefs.SELECTED_NON_GAME_PROFILE, null)
        val fanIds = cachedFanIds
        val joystickIds = cachedJoystickIds
        val performanceIds = cachedPerformanceIds
        val buttonLayoutIds = cachedButtonLayoutIds
        val presetUnchanged = cachedPresetConfig != null &&
            rawPresetCatalog != null &&
            rawSelectedGame != null &&
            rawSelectedNonGame != null &&
            sameString(cachedRawPresetCatalog, rawPresetCatalog) &&
            sameString(cachedRawSelectedPreset, rawSelectedPreset) &&
            sameString(cachedRawSelectedGame, rawSelectedGame) &&
            sameString(cachedRawSelectedNonGame, rawSelectedNonGame) &&
            sameSet(cachedPresetFanIds, fanIds) &&
            sameSet(cachedPresetJoystickIds, joystickIds) &&
            sameSet(cachedPresetPerformanceIds, performanceIds) &&
            sameSet(cachedPresetButtonLayoutIds, buttonLayoutIds)
        if (!presetUnchanged) {
            val loaded = loadPresets(
                prefs,
                fanIds,
                joystickIds,
                performanceIds,
                buttonLayoutIds,
            )
            presetCatalogDecodes += 1
            cachedRawPresetCatalog = prefs.getString(Prefs.PRESET_CATALOG, null)
            cachedRawSelectedPreset = prefs.getString(Prefs.SELECTED_PRESET, null)
            cachedRawSelectedGame = prefs.getString(Prefs.SELECTED_GAME_PROFILE, null)
            cachedRawSelectedNonGame = prefs.getString(Prefs.SELECTED_NON_GAME_PROFILE, null)
            cachedPresetFanIds = fanIds
            cachedPresetJoystickIds = joystickIds
            cachedPresetPerformanceIds = performanceIds
            cachedPresetButtonLayoutIds = buttonLayoutIds
            cachedPresetConfig = loaded
            val newPresetIds = loaded.catalog.presets.mapTo(LinkedHashSet()) { it.id }
            if (cachedPresetIds != newPresetIds) {
                cachedPresetIds = newPresetIds
            }
            rebuilt = true
        }

        // 6. App profiles domain
        val rawAppCatalog = prefs.getString(Prefs.APP_PROFILE_CATALOG, null)
        val presetIds = cachedPresetIds
        val appProfilesUnchanged = hasCachedAppProfiles &&
            sameString(cachedRawAppCatalog, rawAppCatalog) &&
            (
                rawAppCatalog == null || (
                    sameSet(cachedAppPresetIds, presetIds) &&
                        sameSet(cachedAppFanIds, fanIds) &&
                        sameSet(cachedAppJoystickIds, joystickIds) &&
                        sameSet(cachedAppPerformanceIds, performanceIds) &&
                        sameSet(cachedAppButtonLayoutIds, buttonLayoutIds)
                    )
                )
        if (!appProfilesUnchanged) {
            val loaded = loadAppProfiles(
                prefs,
                presetIds,
                fanIds,
                joystickIds,
                performanceIds,
                buttonLayoutIds,
            )
            appProfileCatalogDecodes += 1
            hasCachedAppProfiles = true
            cachedRawAppCatalog = prefs.getString(Prefs.APP_PROFILE_CATALOG, null)
            cachedAppPresetIds = presetIds
            cachedAppFanIds = fanIds
            cachedAppJoystickIds = joystickIds
            cachedAppPerformanceIds = performanceIds
            cachedAppButtonLayoutIds = buttonLayoutIds
            cachedAppProfiles = loaded
            rebuilt = true
        }

        val existing = cachedSnapshot
        if (!rebuilt && existing != null) {
            return@synchronized existing
        }

        version += 1L
        val next = ControlConfigSnapshot(
            version = version,
            fanConfig = cachedFanConfig!!,
            fanIds = cachedFanIds,
            joystickCatalog = cachedJoystickCatalog!!,
            joystickIds = cachedJoystickIds,
            buttonLayoutCatalog = cachedButtonLayoutCatalog!!,
            buttonLayoutIds = cachedButtonLayoutIds,
            performanceConfig = cachedPerformanceConfig!!,
            performanceIds = cachedPerformanceIds,
            presetConfig = cachedPresetConfig!!,
            presetIds = cachedPresetIds,
            appProfiles = cachedAppProfiles,
        )
        cachedSnapshot = next
        next
        }
    }

    fun clear() {
        synchronized(lock) {
            clearCachedDomainsLocked()
            cachedPrefsIdentity = null
        }
    }

    private fun clearCachedDomainsLocked() {
        cachedSnapshot = null

        cachedRawFanCatalog = null
        cachedFanCatalog = null
        cachedFanIds = emptySet()
        cachedFanMode = null
        cachedLastFanCurve = null
        cachedFanConfig = null

        cachedRawJoystickCatalog = null
        cachedJoystickCatalog = null
        cachedJoystickIds = emptySet()

        cachedRawButtonCatalog = null
        cachedButtonLayoutCatalog = null
        cachedButtonLayoutIds = emptySet()

        cachedRawPerfCatalog = null
        cachedPolicies = null
        cachedPerformanceConfig = null
        cachedPerformanceIds = null

        cachedRawPresetCatalog = null
        cachedRawSelectedPreset = null
        cachedRawSelectedGame = null
        cachedRawSelectedNonGame = null
        cachedPresetFanIds = null
        cachedPresetJoystickIds = null
        cachedPresetPerformanceIds = null
        cachedPresetButtonLayoutIds = null
        cachedPresetConfig = null
        cachedPresetIds = emptySet()

        hasCachedAppProfiles = false
        cachedRawAppCatalog = null
        cachedAppPresetIds = null
        cachedAppFanIds = null
        cachedAppJoystickIds = null
        cachedAppPerformanceIds = null
        cachedAppButtonLayoutIds = null
        cachedAppProfiles = emptyMap()
    }

    private sealed interface FastFanModeResult {
        data class Resolved(val activeProfileId: String?) : FastFanModeResult
        data object Fallback : FastFanModeResult
    }

    /**
     * Resolves [rawFanMode] against a cached [catalog] without re-parsing the fan catalog when
     * [FanCurvePreferences.load] would not need to persist any migration or normalization writes.
     */
    private fun tryResolveFanModeWithoutPersistence(
        rawFanMode: String?,
        catalog: FanCurveCatalog,
    ): FastFanModeResult {
        if (rawFanMode == null) return FastFanModeResult.Fallback
        if (rawFanMode == FAN_MODE_OFF) return FastFanModeResult.Resolved(null)
        if (rawFanMode.equals(FAN_MODE_OFF, ignoreCase = true)) return FastFanModeResult.Fallback
        val migratedId = when (rawFanMode.uppercase()) {
            "QUIET" -> BuiltInFanCurve.QUIET.id
            "NORMAL" -> BuiltInFanCurve.NORMAL.id
            "PERFORMANCE", "SPORT" -> BuiltInFanCurve.PERFORMANCE.id
            "CUSTOM" -> BuiltInFanCurve.LEGACY_CUSTOM.id
            else -> rawFanMode
        }
        if (migratedId != rawFanMode) return FastFanModeResult.Fallback
        return if (catalog.profile(rawFanMode) != null) {
            FastFanModeResult.Resolved(rawFanMode)
        } else {
            FastFanModeResult.Fallback
        }
    }

    private fun sameString(a: String?, b: String?): Boolean = a === b || a == b

    private fun sameSet(a: Set<String>?, b: Set<String>?): Boolean = a === b || a == b

    private fun samePolicies(
        a: List<CpuFrequencyPolicy>?,
        b: List<CpuFrequencyPolicy>,
    ): Boolean = a === b || a == b

    companion object {
        private const val FAN_MODE_OFF = "OFF"
        val shared: ControlConfigRepository = ControlConfigRepository()
    }
}
