package io.github.zhucebuliaomax.retrocontrol.tile

import android.content.Context
import android.content.SharedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.AppProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInPerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.ControlConfigRepository
import io.github.zhucebuliaomax.retrocontrol.data.PresetPreferences
import io.github.zhucebuliaomax.retrocontrol.data.Prefs

/** Saves a tile change to the current game, or to the shared preset for other apps. */
internal object CurrentAppControls {
    fun setFan(context: Context, prefs: SharedPreferences, profileId: String?) =
        withCatalogs(prefs, performanceIds = null) { packageName, catalogs ->
            if (AppProfilePreferences.isGame(context, packageName)) {
                AppProfilePreferences.setFanCurve(
                    prefs, packageName, profileId, catalogs.presetIds, catalogs.fanIds,
                    catalogs.joystickIds, catalogs.performanceIds, catalogs.buttonIds,
                )
            } else PresetPreferences.setFanCurve(
                prefs, catalogs.nonGamePresetId, profileId, catalogs.fanIds,
                catalogs.joystickIds, catalogs.performanceIds, catalogs.buttonIds,
            )
        }

    fun setJoystick(context: Context, prefs: SharedPreferences, profileId: String?) =
        withCatalogs(prefs, performanceIds = null) { packageName, catalogs ->
            if (AppProfilePreferences.isGame(context, packageName)) {
                AppProfilePreferences.setJoystickProfile(
                    prefs, packageName, profileId, catalogs.presetIds, catalogs.fanIds,
                    catalogs.joystickIds, catalogs.performanceIds, catalogs.buttonIds,
                )
            } else PresetPreferences.setJoystickProfile(
                prefs, catalogs.nonGamePresetId, profileId, catalogs.fanIds,
                catalogs.joystickIds, catalogs.performanceIds, catalogs.buttonIds,
            )
        }

    fun setButtonLayout(context: Context, prefs: SharedPreferences, profileId: String?) =
        withCatalogs(prefs, performanceIds = null) { packageName, catalogs ->
            if (AppProfilePreferences.isGame(context, packageName)) {
                AppProfilePreferences.setButtonLayout(
                    prefs, packageName, profileId, catalogs.presetIds, catalogs.fanIds,
                    catalogs.joystickIds, catalogs.performanceIds, catalogs.buttonIds,
                )
            } else PresetPreferences.setButtonLayout(
                prefs, catalogs.nonGamePresetId, profileId, catalogs.fanIds,
                catalogs.joystickIds, catalogs.performanceIds, catalogs.buttonIds,
            )
        }

    fun setPerformance(
        context: Context,
        prefs: SharedPreferences,
        profileId: String?,
        availablePerformanceProfileIds: Set<String>? = null,
    ) {
        val resolvedPerformanceIds = availablePerformanceProfileIds ?: knownPerformanceIds(prefs)
        withCatalogs(prefs, performanceIds = resolvedPerformanceIds) { packageName, catalogs ->
            if (AppProfilePreferences.isGame(context, packageName)) {
                AppProfilePreferences.setPerformanceProfile(
                    prefs, packageName, profileId, catalogs.presetIds, catalogs.fanIds,
                    catalogs.joystickIds, resolvedPerformanceIds, catalogs.buttonIds,
                )
            } else PresetPreferences.setPerformanceProfile(
                prefs, catalogs.nonGamePresetId, profileId, catalogs.fanIds,
                catalogs.joystickIds, resolvedPerformanceIds, catalogs.buttonIds,
            )
        }
    }

    private fun knownPerformanceIds(prefs: SharedPreferences): Set<String> = buildSet {
        BuiltInPerformanceProfile.entries.forEach { add(it.id) }
        ControlConfigRepository.shared.snapshot(prefs).performanceConfig.profiles
            .forEach { add(it.id) }
    }

    private inline fun withCatalogs(
        prefs: SharedPreferences,
        performanceIds: Set<String>?,
        block: (String, Catalogs) -> Unit,
    ) {
        val packageName = prefs.getString(Prefs.CURRENT_FOREGROUND_APP, null)
            ?.takeIf(String::isNotBlank) ?: return
        val snapshot = ControlConfigRepository.shared.snapshot(prefs)
        val presetConfig = if (performanceIds == null) {
            snapshot.presetConfig
        } else {
            PresetPreferences.load(
                prefs,
                snapshot.fanIds,
                snapshot.joystickIds,
                performanceIds,
                snapshot.buttonLayoutIds,
            )
        }
        val presetIds = if (performanceIds == null) {
            snapshot.presetIds
        } else {
            presetConfig.catalog.presets.mapTo(mutableSetOf()) { it.id }
        }
        block(
            packageName,
            Catalogs(
                presetIds,
                presetConfig.selectedNonGamePresetId,
                snapshot.fanIds,
                snapshot.joystickIds,
                performanceIds,
                snapshot.buttonLayoutIds,
            ),
        )
    }

    private data class Catalogs(
        val presetIds: Set<String>,
        val nonGamePresetId: String,
        val fanIds: Set<String>,
        val joystickIds: Set<String>,
        val performanceIds: Set<String>?,
        val buttonIds: Set<String>,
    )
}
