package io.github.zhucebuliaomax.retrocontrol.data

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Adaptive icon mask shapes supported by the integrated RP6 icon mask overlays.
 *
 * [CIRCLE] represents the native circular mask (all custom mask RROs disabled while
 * keeping the overlay mount ready for instant live switching without rebooting).
 */
enum class IconMaskShape(
    val id: String,
    val overlayPackage: String?,
    val apkFileName: String?,
    val previewPathData: String,
) {
    CIRCLE(
        id = "circle",
        overlayPackage = null,
        apkFileName = null,
        previewPathData = "M50,0 C77.61,0 100,22.39 100,50 C100,77.61 77.61,100 50,100 C22.39,100 0,77.61 0,50 C0,22.39 22.39,0 50,0 Z",
    ),
    SQUARE(
        id = "square",
        overlayPackage = "org.rp6.overlay.iconmask.square",
        apkFileName = "RP6IconMaskSquareOverlay.apk",
        previewPathData = "M50,0L100,0 100,100 0,100 0,0z",
    ),
    ROUNDED_RECT(
        id = "rounded_rect",
        overlayPackage = "org.rp6.overlay.iconmask.roundedrect",
        apkFileName = "RP6IconMaskRoundedRectOverlay.apk",
        previewPathData = "M50,0L88,0 C94.4,0 100,5.4 100 12 L100,88 C100,94.6 94.6,100 88 100 L12,100 C5.4,100 0,94.6 0,88 L0 12 C0 5.4 5.4 0 12 0 L50,0 Z",
    ),
    ROUNDED_SQUARE(
        id = "rounded_square",
        overlayPackage = "org.rp6.overlay.iconmask.roundedsquare",
        apkFileName = "RP6IconMaskRoundedSquareOverlay.apk",
        previewPathData = "M22,0 L78,0 C90.15,0 100,9.85 100,22 L100,78 C100,90.15 90.15,100 78,100 L22,100 C9.85,100 0,90.15 0,78 L0,22 C0,9.85 9.85,0 22,0 Z",
    ),
    SQUIRCLE(
        id = "squircle",
        overlayPackage = "org.rp6.overlay.iconmask.squircle",
        apkFileName = "RP6IconMaskSquircleOverlay.apk",
        previewPathData = "M50,0 C10,0 0,10 0,50 0,90 10,100 50,100 90,100 100,90 100,50 100,10 90,0 50,0 Z",
    ),
    TEARDROP(
        id = "teardrop",
        overlayPackage = "org.rp6.overlay.iconmask.teardrop",
        apkFileName = "RP6IconMaskTeardropOverlay.apk",
        previewPathData = "M50,0 A50,50,0,0,1,100,50 L100,85 A15,15,0,0,1,85,100 L50,100 A50,50,0,0,1,50,0 Z",
    ),
    PEBBLE(
        id = "pebble",
        overlayPackage = "org.rp6.overlay.iconmask.pebble",
        apkFileName = "RP6IconMaskPebbleOverlay.apk",
        previewPathData = "M55,0 C82.5,0 100,17.5 100,45 C100,79.5 79.5,100 45,100 C17.5,100 0,82.5 0,55 C0,20.5 20.5,0 55,0 Z",
    ),
    ARCH(
        id = "arch",
        overlayPackage = "org.rp6.overlay.iconmask.arch",
        apkFileName = "RP6IconMaskArchOverlay.apk",
        previewPathData = "M0,50 A50,50,0,0,1,100,50 L100,84 A16,16,0,0,1,84,100 L16,100 A16,16,0,0,1,0,84 Z",
    ),
    HEXAGON(
        id = "hexagon",
        overlayPackage = "org.rp6.overlay.iconmask.hexagon",
        apkFileName = "RP6IconMaskHexagonOverlay.apk",
        previewPathData = "M43.07,4 Q50,0 56.93,4 L86.37,21 Q93.3,25 93.3,33 L93.3,67 Q93.3,75 86.37,79 L56.93,96 Q50,100 43.07,96 L13.63,79 Q6.7,75 6.7,67 L6.7,33 Q6.7,25 13.63,21 Z",
    ),
    CLOVER(
        id = "clover",
        overlayPackage = "org.rp6.overlay.iconmask.clover",
        apkFileName = "RP6IconMaskCloverOverlay.apk",
        previewPathData = "M50,9 A29,29,0,1,1,91,50 A29,29,0,1,1,50,91 A29,29,0,1,1,9,50 A29,29,0,1,1,50,9 Z",
    ),
    ;

    companion object {
        const val NO_ROUND_PACKAGE = "org.rp6.overlay.icon.noround"
        const val NO_ROUND_APK = "RP6IconNoRoundOverlay.apk"

        val shapeOverlays: List<IconMaskShape> = entries.filter { it.overlayPackage != null }

        val allOverlayPackages: List<String> =
            listOf(NO_ROUND_PACKAGE) + shapeOverlays.mapNotNull { it.overlayPackage }

        val allOverlayApkFileNames: List<String> =
            listOf(NO_ROUND_APK) + shapeOverlays.mapNotNull { it.apkFileName }

        fun fromId(id: String?): IconMaskShape =
            entries.firstOrNull { it.id == id?.trim() } ?: CIRCLE
    }
}

data class Rp6TweaksState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val sensorOrientAvailable: Boolean = true,
    val sensorOrientEnabled: Boolean = false,
    val sensorOrientBootBaseline: Boolean = false,
    val sensorOrientRebootRequired: Boolean = false,
    val launcherUnfixAvailable: Boolean = true,
    val launcherUnfixEnabled: Boolean = false,
    val iconMaskEnabled: Boolean = false,
    val iconMaskShape: IconMaskShape = IconMaskShape.CIRCLE,
    val iconMaskOverlaysLoaded: Boolean = false,
    val iconMaskAnyOverlayMounted: Boolean = false,
    val iconMaskRebootRequired: Boolean = false,
) {
    val rebootRequired: Boolean
        get() = sensorOrientRebootRequired || iconMaskRebootRequired

    fun withOptimisticSensorOrient(enabled: Boolean): Rp6TweaksState = copy(
        loaded = true,
        sensorOrientEnabled = enabled,
        sensorOrientRebootRequired = Rp6TweaksPolicy.computeSensorRebootRequired(
            currentOnDiskEnabled = enabled,
            bootBaselineEnabled = sensorOrientBootBaseline,
        ),
    )

    fun withOptimisticLauncherUnfix(enabled: Boolean): Rp6TweaksState = copy(
        loaded = true,
        launcherUnfixEnabled = enabled,
    )

    fun withOptimisticIconMaskEnabled(enabled: Boolean): Rp6TweaksState = copy(
        loaded = true,
        iconMaskEnabled = enabled,
        iconMaskShape = IconMaskShape.CIRCLE,
        iconMaskRebootRequired = Rp6TweaksPolicy.computeIconMaskRebootRequired(
            retroControlScriptInstalled = enabled,
            legacyModuleEnabled = false,
            allOverlaysRegistered = iconMaskOverlaysLoaded,
            anyOverlayMounted = iconMaskAnyOverlayMounted,
        ),
    )

    fun withOptimisticIconMaskShape(shape: IconMaskShape): Rp6TweaksState = copy(
        loaded = true,
        iconMaskEnabled = true,
        iconMaskShape = shape,
        iconMaskRebootRequired = Rp6TweaksPolicy.computeIconMaskRebootRequired(
            retroControlScriptInstalled = true,
            legacyModuleEnabled = false,
            allOverlaysRegistered = iconMaskOverlaysLoaded,
            anyOverlayMounted = iconMaskAnyOverlayMounted,
        ),
    )
}

/** Local SharedPreferences cache so the Tweaks page renders immediately with zero lag or flicker. */
object Rp6TweaksPreferences {
    fun load(prefs: SharedPreferences, currentBootCount: Int): Rp6TweaksState {
        if (!prefs.getBoolean(Prefs.RP6_TWEAKS_CACHED, false)) {
            return Rp6TweaksState()
        }
        val storedBootCount = prefs.getInt(Prefs.RP6_TWEAKS_BOOT_COUNT, Int.MIN_VALUE)
        val sameBoot = currentBootCount >= 0 && storedBootCount == currentBootCount
        val sensorEnabled = prefs.getBoolean(Prefs.RP6_TWEAKS_SENSOR_ENABLED, false)
        val iconMaskEnabled = prefs.getBoolean(Prefs.RP6_TWEAKS_ICON_MASK_ENABLED, false)
        val sensorBaseline = if (sameBoot) {
            prefs.getBoolean(Prefs.RP6_TWEAKS_SENSOR_BOOT_BASELINE, sensorEnabled)
        } else {
            sensorEnabled
        }
        val overlaysLoaded = if (sameBoot) {
            prefs.getBoolean(Prefs.RP6_TWEAKS_ICON_MASK_LOADED, false)
        } else {
            iconMaskEnabled
        }
        val anyMounted = if (sameBoot) {
            prefs.getBoolean(Prefs.RP6_TWEAKS_ICON_MASK_ANY_MOUNTED, false)
        } else {
            iconMaskEnabled
        }
        return Rp6TweaksState(
            loaded = true,
            busy = false,
            sensorOrientAvailable = prefs.getBoolean(Prefs.RP6_TWEAKS_SENSOR_AVAILABLE, true),
            sensorOrientEnabled = sensorEnabled,
            sensorOrientBootBaseline = sensorBaseline,
            sensorOrientRebootRequired = sameBoot &&
                prefs.getBoolean(Prefs.RP6_TWEAKS_SENSOR_REBOOT_REQUIRED, false),
            launcherUnfixAvailable = prefs.getBoolean(Prefs.RP6_TWEAKS_LAUNCHER_AVAILABLE, true),
            launcherUnfixEnabled = prefs.getBoolean(Prefs.RP6_TWEAKS_LAUNCHER_ENABLED, false),
            iconMaskEnabled = iconMaskEnabled,
            iconMaskShape = IconMaskShape.fromId(
                prefs.getString(Prefs.RP6_TWEAKS_ICON_MASK_SHAPE, IconMaskShape.CIRCLE.id)
            ),
            iconMaskOverlaysLoaded = overlaysLoaded,
            iconMaskAnyOverlayMounted = anyMounted,
            iconMaskRebootRequired = sameBoot &&
                prefs.getBoolean(Prefs.RP6_TWEAKS_ICON_MASK_REBOOT_REQUIRED, false),
        )
    }

    fun save(prefs: SharedPreferences, state: Rp6TweaksState, currentBootCount: Int) {
        prefs.edit {
            putBoolean(Prefs.RP6_TWEAKS_CACHED, true)
            putInt(Prefs.RP6_TWEAKS_BOOT_COUNT, currentBootCount)
            putBoolean(Prefs.RP6_TWEAKS_SENSOR_AVAILABLE, state.sensorOrientAvailable)
            putBoolean(Prefs.RP6_TWEAKS_SENSOR_ENABLED, state.sensorOrientEnabled)
            putBoolean(Prefs.RP6_TWEAKS_SENSOR_BOOT_BASELINE, state.sensorOrientBootBaseline)
            putBoolean(Prefs.RP6_TWEAKS_SENSOR_REBOOT_REQUIRED, state.sensorOrientRebootRequired)
            putBoolean(Prefs.RP6_TWEAKS_LAUNCHER_AVAILABLE, state.launcherUnfixAvailable)
            putBoolean(Prefs.RP6_TWEAKS_LAUNCHER_ENABLED, state.launcherUnfixEnabled)
            putBoolean(Prefs.RP6_TWEAKS_ICON_MASK_ENABLED, state.iconMaskEnabled)
            putString(Prefs.RP6_TWEAKS_ICON_MASK_SHAPE, state.iconMaskShape.id)
            putBoolean(Prefs.RP6_TWEAKS_ICON_MASK_LOADED, state.iconMaskOverlaysLoaded)
            putBoolean(Prefs.RP6_TWEAKS_ICON_MASK_ANY_MOUNTED, state.iconMaskAnyOverlayMounted)
            putBoolean(Prefs.RP6_TWEAKS_ICON_MASK_REBOOT_REQUIRED, state.iconMaskRebootRequired)
        }
    }
}

data class Launcher3FixedLandscapeBackup(
    val hadFixedLandscapeKey: Boolean,
    val originalFixedLandscapeValue: Boolean?,
    val hadFixedLandscapeGrid: Boolean,
) {
    fun encode(): String = buildString {
        appendLine("had_key=$hadFixedLandscapeKey")
        appendLine("orig_value=${originalFixedLandscapeValue?.toString() ?: "none"}")
        appendLine("had_grid=$hadFixedLandscapeGrid")
    }

    companion object {
        fun decode(raw: String?): Launcher3FixedLandscapeBackup? {
            if (raw.isNullOrBlank()) return null
            val map = raw.lineSequence()
                .mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                }
                .toMap()
            val hadKey = map["had_key"]?.toBooleanStrictOrNull() ?: return null
            val origValue = when (map["orig_value"]) {
                "true" -> true
                "false" -> false
                "none" -> null
                else -> return null
            }
            val hadGrid = map["had_grid"]?.toBooleanStrictOrNull() ?: return null
            return Launcher3FixedLandscapeBackup(
                hadFixedLandscapeKey = hadKey,
                originalFixedLandscapeValue = origValue,
                hadFixedLandscapeGrid = hadGrid,
            )
        }
    }
}

/** Pure XML transformations for Launcher3 SharedPreferences, shared across tweaks and unit tests. */
object Launcher3PrefsEditor {
    private val fixedLandscapeTagRegex = Regex(
        """[ \t]*<boolean\s+name="pref_fixed_landscape_mode"\s+value="(true|false)"\s*/>\r?\n?"""
    )
    private val fixedLandscapeGridTagRegex = Regex(
        """[ \t]*<string\s+name="idp_grid_name">fixed_landscape_mode</string>\r?\n?"""
    )
    private val anyGridNameRegex = Regex("""name="idp_grid_name"""")
    private val anyIconShapeModelRegex = Regex("""name="icon_shape_model"""")
    private val circleIconShapeLineRegex = Regex(
        """[ \t]*<string\s+name="icon_shape_model">circle</string>\r?\n?"""
    )
    private val emptyMapTagRegex = Regex("""<map\s*/>""")

    fun isFixedLandscapeDisabled(xml: String): Boolean {
        val match = fixedLandscapeTagRegex.find(xml) ?: return false
        if (match.groupValues[1] != "false") return false
        return !fixedLandscapeGridTagRegex.containsMatchIn(xml)
    }

    fun captureFixedLandscapeBackup(xml: String): Launcher3FixedLandscapeBackup {
        val match = fixedLandscapeTagRegex.find(xml)
        return Launcher3FixedLandscapeBackup(
            hadFixedLandscapeKey = match != null,
            originalFixedLandscapeValue = match?.groupValues?.get(1)?.toBooleanStrictOrNull(),
            hadFixedLandscapeGrid = fixedLandscapeGridTagRegex.containsMatchIn(xml),
        )
    }

    fun applyUnfixLandscape(xml: String): String {
        val withoutGrid = fixedLandscapeGridTagRegex.replace(xml, "")
        return if (fixedLandscapeTagRegex.containsMatchIn(withoutGrid)) {
            fixedLandscapeTagRegex.replace(withoutGrid) { match ->
                match.value.replace("""value="true"""", """value="false"""")
            }
        } else {
            insertBeforeMapClose(
                withoutGrid,
                """    <boolean name="pref_fixed_landscape_mode" value="false" />""",
            )
        }
    }

    fun restoreFixedLandscape(xml: String, backup: Launcher3FixedLandscapeBackup?): String {
        if (backup == null) {
            return if (fixedLandscapeTagRegex.containsMatchIn(xml)) {
                fixedLandscapeTagRegex.replace(xml) { match ->
                    match.value.replace("""value="false"""", """value="true"""")
                }
            } else {
                xml
            }
        }
        var updated = when {
            !backup.hadFixedLandscapeKey -> fixedLandscapeTagRegex.replace(xml, "")
            backup.originalFixedLandscapeValue != null -> {
                val targetValue = backup.originalFixedLandscapeValue.toString()
                if (fixedLandscapeTagRegex.containsMatchIn(xml)) {
                    fixedLandscapeTagRegex.replace(xml) { match ->
                        match.value
                            .replace("""value="false"""", """value="$targetValue"""")
                            .replace("""value="true"""", """value="$targetValue"""")
                    }
                } else {
                    insertBeforeMapClose(
                        xml,
                        """    <boolean name="pref_fixed_landscape_mode" value="$targetValue" />""",
                    )
                }
            }
            else -> xml
        }
        if (backup.hadFixedLandscapeGrid && !anyGridNameRegex.containsMatchIn(updated)) {
            updated = insertBeforeMapClose(
                updated,
                """    <string name="idp_grid_name">fixed_landscape_mode</string>""",
            )
        }
        return updated
    }

    /**
     * Sets Launcher3's `icon_shape_model` to `circle` only if unset, so the stock launcher
     * stays circular by default while remaining freely editable in Wallpaper & Style.
     */
    fun initCircleDefault(xml: String): Pair<String, Boolean> {
        if (anyIconShapeModelRegex.containsMatchIn(xml)) {
            return xml to false
        }
        val updated = insertBeforeMapClose(
            xml,
            """    <string name="icon_shape_model">circle</string>""",
        )
        val applied = updated != xml && updated.contains("""name="icon_shape_model"""")
        return updated to applied
    }

    /** Removes our initialized `circle` entry only if the user hasn't customized it. */
    fun restoreCircleDefault(xml: String): String {
        if (!circleIconShapeLineRegex.containsMatchIn(xml)) return xml
        return circleIconShapeLineRegex.replace(xml, "")
    }

    private fun insertBeforeMapClose(xml: String, line: String): String {
        val closeIndex = xml.lastIndexOf("</map>")
        if (closeIndex >= 0) {
            val prefix = xml.substring(0, closeIndex)
            val needsNewline = prefix.isNotEmpty() && !prefix.endsWith('\n')
            return buildString {
                append(prefix)
                if (needsNewline) append('\n')
                append(line)
                append('\n')
                append(xml.substring(closeIndex))
            }
        }
        val emptyMapMatch = emptyMapTagRegex.find(xml) ?: return xml
        return buildString {
            append(xml.substring(0, emptyMapMatch.range.first))
            append("<map>\n")
            append(line)
            append("\n</map>")
            append(xml.substring(emptyMapMatch.range.last + 1))
        }
    }
}

/** Pure reboot-requirement evaluators so state transitions are deterministic and testable. */
object Rp6TweaksPolicy {
    fun computeSensorRebootRequired(
        currentOnDiskEnabled: Boolean,
        bootBaselineEnabled: Boolean,
    ): Boolean = currentOnDiskEnabled != bootBaselineEnabled

    fun computeIconMaskRebootRequired(
        retroControlScriptInstalled: Boolean,
        legacyModuleEnabled: Boolean,
        allOverlaysRegistered: Boolean,
        anyOverlayMounted: Boolean,
    ): Boolean {
        if (retroControlScriptInstalled && !allOverlaysRegistered) return true
        if (!retroControlScriptInstalled && !legacyModuleEnabled && anyOverlayMounted) return true
        return false
    }

    fun detectActiveIconMaskShape(
        overlayListOutput: String,
        savedShape: IconMaskShape,
    ): IconMaskShape {
        val enabledPackages = overlayListOutput.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("[x] ") }
            .map { it.removePrefix("[x] ").trim() }
            .toSet()

        if (IconMaskShape.NO_ROUND_PACKAGE !in enabledPackages) {
            return if (savedShape == IconMaskShape.CIRCLE) IconMaskShape.CIRCLE else savedShape
        }
        val matched = IconMaskShape.shapeOverlays.firstOrNull { shape ->
            shape.overlayPackage in enabledPackages
        }
        return matched ?: savedShape
    }
}
