package io.github.zhucebuliaomax.retrocontrol.hardware

import android.content.Context
import android.util.Base64
import android.util.Log
import io.github.zhucebuliaomax.retrocontrol.data.IconMaskShape
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3FixedLandscapeBackup
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3PrefsEditor
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksPolicy
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksState
import com.topjohnwu.superuser.Shell
import java.io.File

/**
 * Root controller integrating the three RP6 LineageOS 24 system tweaks:
 * - QMI8658 sensor orientation fix
 * - Launcher3 unfix landscape (fixes portrait recents animation)
 * - Switchable adaptive icon mask RRO overlays
 */
object Rp6TweaksController {
    private const val TAG = "Rp6TweaksController"

    private const val RETRO_ADB_ROOT = "/data/adb/retrocontrol"
    private const val BACKUP_DIR = "$RETRO_ADB_ROOT/backups"

    // Sensor orientation fix
    private const val SENSOR_TARGET =
        "/mnt/vendor/persist/sensors/registry/registry/qmi8658_0_platform.orient"
    private const val SENSOR_EXPECTED =
        """{"qmi8658_0_platform.orient":{"owner":"qmi8658","x":{"type":"str","ver":"1","data":"-y"},"y":{"type":"str","ver":"1","data":"+x"},"z":{"type":"str","ver":"1","data":"+z"}}}"""
    private const val SENSOR_STOCK_FALLBACK =
        """{"qmi8658_0_platform.orient":{"owner":"qmi8658","x":{"type":"str","ver":"0","data":"-x"},"y":{"type":"str","ver":"0","data":"-y"},"z":{"type":"str","ver":"0","data":"+z"}}}"""
    private const val SENSOR_SELINUX_CTX = "u:object_r:vendor_persist_sensors_file:s0"
    private const val SENSOR_BACKUP = "$BACKUP_DIR/qmi8658_0_platform.orient"
    private const val SENSOR_LEGACY_MODULE = "rp6-sensor-orient-fix"
    private const val SENSOR_LEGACY_BACKUP =
        "/data/adb/modules/$SENSOR_LEGACY_MODULE/backup/qmi8658_0_platform.orient"
    private const val SENSOR_BOOT_BASELINE_FILE = "/dev/retrocontrol_rp6_sensor_boot_baseline"

    // Launcher3 unfix landscape
    private const val LAUNCHER_PKG = "com.android.launcher3"
    private const val LAUNCHER_PREFS_DIR = "/data/data/$LAUNCHER_PKG/shared_prefs"
    private const val LAUNCHER_PREFS_FILE = "$LAUNCHER_PREFS_DIR/$LAUNCHER_PKG.prefs.xml"
    private val LAUNCHER_PREFS_CANDIDATES = listOf(
        "/data/data/$LAUNCHER_PKG/shared_prefs/$LAUNCHER_PKG.prefs.xml",
        "/data/user/0/$LAUNCHER_PKG/shared_prefs/$LAUNCHER_PKG.prefs.xml",
        "/data_mirror/data_ce/null/0/$LAUNCHER_PKG/shared_prefs/$LAUNCHER_PKG.prefs.xml",
    )
    private const val LAUNCHER_META_BACKUP = "$BACKUP_DIR/launcher3_fixed_landscape.meta"
    private const val LAUNCHER_LEGACY_MODULE = "rp6-launcher-unfix-landscape"
    private const val LAUNCHER_LEGACY_BACKUP =
        "/data/adb/modules/$LAUNCHER_LEGACY_MODULE/backup/$LAUNCHER_PKG.prefs.xml"

    // Icon mask fix
    private const val ICON_MASK_ROOT = "$RETRO_ADB_ROOT/icon-mask"
    private const val ICON_MASK_OVERLAYS_DIR = "$ICON_MASK_ROOT/overlays"
    private const val ICON_MASK_STATE_DIR = "$ICON_MASK_ROOT/state"
    private const val ICON_MASK_MODE_FILE = "$ICON_MASK_STATE_DIR/mode"
    private const val ICON_MASK_LAUNCHER_MARK = "$ICON_MASK_STATE_DIR/launcher_shape_initialized"
    private const val POST_FS_DATA_SCRIPT = "/data/adb/post-fs-data.d/retrocontrol_rp6_icon_mask.sh"
    private const val SERVICE_SCRIPT = "/data/adb/service.d/retrocontrol_rp6_icon_mask.sh"
    private const val ICON_MASK_LEGACY_MODULE = "rp6-icon-mask-fix"
    private const val ICON_MASK_LEGACY_DIR = "/data/adb/modules/$ICON_MASK_LEGACY_MODULE"
    private const val ICON_MASK_LEGACY_MODE = "$ICON_MASK_LEGACY_DIR/state/mode"
    private const val ICON_MASK_LEGACY_MARK =
        "$ICON_MASK_LEGACY_DIR/state/launcher_shape_initialized"
    private const val ASSETS_OVERLAYS_DIR = "rp6_tweaks/overlays"

    fun readState(): Result<Rp6TweaksState> = runCatching {
        val launcherChecks = LAUNCHER_PREFS_CANDIDATES.joinToString("\n") { candidate ->
            """if [ -z "${'$'}launcher_file" ] && [ -f '$candidate' ]; then launcher_file='$candidate'; fi"""
        }
        val legacyIconDir = ICON_MASK_LEGACY_DIR
        val script = """
            sensor_avail=0
            sensor_b64=""
            if [ -f '$SENSOR_TARGET' ]; then
              sensor_avail=1
              sensor_b64="$(base64 '$SENSOR_TARGET' 2>/dev/null | tr -d '\r\n')"
            fi
            sensor_base=""
            if [ -f '$SENSOR_BOOT_BASELINE_FILE' ]; then
              sensor_base="$(cat '$SENSOR_BOOT_BASELINE_FILE' 2>/dev/null | tr -d '\r\n')"
            fi
            launcher_file=""
            $launcherChecks
            launcher_b64=""
            if [ -n "${'$'}launcher_file" ]; then
              launcher_b64="$(base64 "${'$'}launcher_file" 2>/dev/null | tr -d '\r\n')"
            fi
            retro_script=0
            [ -f '$POST_FS_DATA_SCRIPT' ] && retro_script=1
            legacy_icon=0
            if [ -d '$legacyIconDir' ] && [ ! -f '$legacyIconDir/disable' ] && [ ! -f '$legacyIconDir/remove' ]; then
              legacy_icon=1
            fi
            any_mounted_fs=0
            if [ -f '/product/overlay/${IconMaskShape.NO_ROUND_APK}' ] || [ -f '/product/overlay/RP6IconMaskSquareOverlay.apk' ]; then
              any_mounted_fs=1
            fi
            saved_mode=""
            if [ -f '$ICON_MASK_MODE_FILE' ]; then
              saved_mode="$(cat '$ICON_MASK_MODE_FILE' 2>/dev/null | tr -d '\r\n')"
            elif [ "${'$'}legacy_icon" = "1" ] && [ -f '$ICON_MASK_LEGACY_MODE' ]; then
              saved_mode="$(cat '$ICON_MASK_LEGACY_MODE' 2>/dev/null | tr -d '\r\n')"
            fi
            echo "SENSOR_AVAIL=${'$'}sensor_avail"
            echo "SENSOR_B64=${'$'}sensor_b64"
            echo "SENSOR_BASE=${'$'}sensor_base"
            echo "LAUNCHER_AVAIL=$([ -n "${'$'}launcher_file" ] && echo 1 || echo 0)"
            echo "LAUNCHER_B64=${'$'}launcher_b64"
            echo "RETRO_SCRIPT=${'$'}retro_script"
            echo "LEGACY_ICON=${'$'}legacy_icon"
            echo "ANY_MOUNTED_FS=${'$'}any_mounted_fs"
            echo "SAVED_MODE=${'$'}saved_mode"
            echo "OVERLAY_LIST_BEGIN"
            cmd overlay list android 2>/dev/null
            echo "OVERLAY_LIST_END"
        """.trimIndent()

        val outputLines = Shell.cmd(script).exec().out
        val fields = mutableMapOf<String, String>()
        val overlayLines = mutableListOf<String>()
        var inOverlayList = false
        for (line in outputLines) {
            when {
                line == "OVERLAY_LIST_BEGIN" -> inOverlayList = true
                line == "OVERLAY_LIST_END" -> inOverlayList = false
                inOverlayList -> overlayLines += line
                else -> {
                    val idx = line.indexOf('=')
                    if (idx > 0) {
                        fields[line.substring(0, idx)] = line.substring(idx + 1)
                    }
                }
            }
        }

        val sensorAvailable = fields["SENSOR_AVAIL"] == "1"
        val sensorCurrentContent = decodeBase64OrNull(fields["SENSOR_B64"])
        val sensorEnabled = sensorCurrentContent?.trim() == SENSOR_EXPECTED
        val sensorBootBaseline = if (sensorAvailable) {
            when (fields["SENSOR_BASE"]) {
                "1" -> true
                "0" -> false
                else -> {
                    val value = if (sensorEnabled) "1" else "0"
                    runShellOutput("printf '%s' '$value' > '$SENSOR_BOOT_BASELINE_FILE'")
                    sensorEnabled
                }
            }
        } else {
            false
        }
        val sensorRebootRequired = sensorAvailable && Rp6TweaksPolicy.computeSensorRebootRequired(
            currentOnDiskEnabled = sensorEnabled,
            bootBaselineEnabled = sensorBootBaseline,
        )

        val launcherAvailable = fields["LAUNCHER_AVAIL"] == "1"
        val launcherXml = decodeBase64OrNull(fields["LAUNCHER_B64"])
        val launcherUnfixEnabled =
            launcherXml != null && Launcher3PrefsEditor.isFixedLandscapeDisabled(launcherXml)

        val retroScriptInstalled = fields["RETRO_SCRIPT"] == "1"
        val legacyIconMaskEnabled = fields["LEGACY_ICON"] == "1"
        val iconMaskEnabled = retroScriptInstalled || legacyIconMaskEnabled

        val overlayListOutput = overlayLines.joinToString("\n")
        val allOverlaysRegistered = IconMaskShape.allOverlayPackages.all { pkg ->
            overlayListOutput.contains(pkg)
        }
        val anyOverlayMounted = fields["ANY_MOUNTED_FS"] == "1" ||
            IconMaskShape.allOverlayPackages.any { pkg -> overlayListOutput.contains(pkg) }

        val savedShape = IconMaskShape.fromId(fields["SAVED_MODE"]?.ifBlank { null })
        val effectiveShape = if (iconMaskEnabled) {
            if (retroScriptInstalled && !allOverlaysRegistered) {
                savedShape
            } else {
                Rp6TweaksPolicy.detectActiveIconMaskShape(overlayListOutput, savedShape)
            }
        } else {
            IconMaskShape.CIRCLE
        }

        val iconMaskRebootRequired = Rp6TweaksPolicy.computeIconMaskRebootRequired(
            retroControlScriptInstalled = retroScriptInstalled,
            legacyModuleEnabled = legacyIconMaskEnabled,
            allOverlaysRegistered = allOverlaysRegistered,
            anyOverlayMounted = anyOverlayMounted,
        )

        Rp6TweaksState(
            loaded = true,
            busy = false,
            sensorOrientAvailable = sensorAvailable,
            sensorOrientEnabled = sensorEnabled,
            sensorOrientBootBaseline = sensorBootBaseline,
            sensorOrientRebootRequired = sensorRebootRequired,
            launcherUnfixAvailable = launcherAvailable,
            launcherUnfixEnabled = launcherUnfixEnabled,
            iconMaskEnabled = iconMaskEnabled,
            iconMaskShape = effectiveShape,
            iconMaskOverlaysLoaded = allOverlaysRegistered,
            iconMaskAnyOverlayMounted = anyOverlayMounted,
            iconMaskRebootRequired = iconMaskRebootRequired,
        )
    }

    fun setSensorOrientEnabled(
        enabled: Boolean,
        currentState: Rp6TweaksState,
    ): Result<Rp6TweaksState> = runCatching {
        val probeScript = """
            avail=0
            cur_b64=""
            if [ -f '$SENSOR_TARGET' ]; then
              avail=1
              cur_b64="$(base64 '$SENSOR_TARGET' 2>/dev/null | tr -d '\r\n')"
            fi
            base=""
            [ -f '$SENSOR_BOOT_BASELINE_FILE' ] && base="$(cat '$SENSOR_BOOT_BASELINE_FILE' 2>/dev/null | tr -d '\r\n')"
            bak_b64=""
            if [ -f '$SENSOR_BACKUP' ]; then
              bak_b64="$(base64 '$SENSOR_BACKUP' 2>/dev/null | tr -d '\r\n')"
            elif [ -f '$SENSOR_LEGACY_BACKUP' ]; then
              bak_b64="$(base64 '$SENSOR_LEGACY_BACKUP' 2>/dev/null | tr -d '\r\n')"
            fi
            has_bak=0
            [ -f '$SENSOR_BACKUP' ] && has_bak=1
            has_legacy_bak=0
            [ -f '$SENSOR_LEGACY_BACKUP' ] && has_legacy_bak=1
            echo "AVAIL=${'$'}avail"
            echo "CUR_B64=${'$'}cur_b64"
            echo "BASE=${'$'}base"
            echo "BAK_B64=${'$'}bak_b64"
            echo "HAS_BAK=${'$'}has_bak"
            echo "HAS_LEGACY_BAK=${'$'}has_legacy_bak"
        """.trimIndent()
        val fields = parseKeyValues(Shell.cmd(probeScript).exec().out)
        check(fields["AVAIL"] == "1") { "Sensor registry file not found" }

        val currentContent = decodeBase64OrNull(fields["CUR_B64"]) ?: ""
        val currentlyFixed = currentContent.trim() == SENSOR_EXPECTED
        val bootBaseline = when (fields["BASE"]) {
            "1" -> true
            "0" -> false
            else -> currentlyFixed
        }

        val targetContent = if (enabled) {
            SENSOR_EXPECTED
        } else {
            decodeBase64OrNull(fields["BAK_B64"])?.takeIf { it.isNotBlank() } ?: SENSOR_STOCK_FALLBACK
        }
        val encoded = Base64.encodeToString(targetContent.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val baselineChar = if (bootBaseline) "1" else "0"
        val needsBackup = enabled && fields["HAS_BAK"] != "1"
        val backupCmd = when {
            !needsBackup -> ""
            fields["HAS_LEGACY_BAK"] == "1" -> "mkdir -p '$BACKUP_DIR' && cp -f '$SENSOR_LEGACY_BACKUP' '$SENSOR_BACKUP'"
            !currentlyFixed -> "mkdir -p '$BACKUP_DIR' && cp -f '$SENSOR_TARGET' '$SENSOR_BACKUP'"
            else -> ""
        }
        val writeCmd = if (enabled && currentlyFixed) {
            ""
        } else {
            """
            tmp='${SENSOR_TARGET}.tmp.$$'
            printf '%s' '$encoded' | base64 -d > "${'$'}tmp" || exit 1
            chown system:system "${'$'}tmp" 2>/dev/null || chown 1000:1000 "${'$'}tmp"
            chmod 0600 "${'$'}tmp"
            chcon '$SENSOR_SELINUX_CTX' "${'$'}tmp" 2>/dev/null || true
            mv -f "${'$'}tmp" '$SENSOR_TARGET' || { rm -f "${'$'}tmp"; exit 1; }
            chown system:system '$SENSOR_TARGET' 2>/dev/null || chown 1000:1000 '$SENSOR_TARGET'
            chmod 0600 '$SENSOR_TARGET'
            chcon '$SENSOR_SELINUX_CTX' '$SENSOR_TARGET' 2>/dev/null || true
            fsync '$SENSOR_TARGET' 2>/dev/null || true
            """.trimIndent()
        }

        runShellOrThrow(
            """
            [ -f '$SENSOR_BOOT_BASELINE_FILE' ] || printf '%s' '$baselineChar' > '$SENSOR_BOOT_BASELINE_FILE'
            [ -d '/data/adb/modules/$SENSOR_LEGACY_MODULE' ] && touch '/data/adb/modules/$SENSOR_LEGACY_MODULE/disable'
            $backupCmd
            $writeCmd
            """.trimIndent()
        )

        currentState.copy(
            loaded = true,
            busy = false,
            sensorOrientAvailable = true,
            sensorOrientEnabled = enabled,
            sensorOrientBootBaseline = bootBaseline,
            sensorOrientRebootRequired = Rp6TweaksPolicy.computeSensorRebootRequired(
                currentOnDiskEnabled = enabled,
                bootBaselineEnabled = bootBaseline,
            ),
        )
    }

    fun setLauncherUnfixEnabled(
        enabled: Boolean,
        currentState: Rp6TweaksState,
    ): Result<Rp6TweaksState> = runCatching {
        val launcherChecks = LAUNCHER_PREFS_CANDIDATES.joinToString("\n") { candidate ->
            """if [ -z "${'$'}launcher_file" ] && [ -f '$candidate' ]; then launcher_file='$candidate'; fi"""
        }
        val probeScript = """
            launcher_file=""
            $launcherChecks
            cur_b64=""
            if [ -n "${'$'}launcher_file" ]; then
              cur_b64="$(base64 "${'$'}launcher_file" 2>/dev/null | tr -d '\r\n')"
            fi
            meta_b64=""
            [ -f '$LAUNCHER_META_BACKUP' ] && meta_b64="$(base64 '$LAUNCHER_META_BACKUP' 2>/dev/null | tr -d '\r\n')"
            legacy_b64=""
            [ -f '$LAUNCHER_LEGACY_BACKUP' ] && legacy_b64="$(base64 '$LAUNCHER_LEGACY_BACKUP' 2>/dev/null | tr -d '\r\n')"
            echo "FILE=${'$'}launcher_file"
            echo "CUR_B64=${'$'}cur_b64"
            echo "META_B64=${'$'}meta_b64"
            echo "LEGACY_B64=${'$'}legacy_b64"
        """.trimIndent()
        val fields = parseKeyValues(Shell.cmd(probeScript).exec().out)
        val launcherPrefsFile = fields["FILE"]?.takeIf { it.isNotBlank() }
            ?: error("Launcher3 preferences file not found")
        val currentXml = decodeBase64OrNull(fields["CUR_B64"])
            ?: error("Unable to read Launcher3 preferences")
        val existingMeta = decodeBase64OrNull(fields["META_B64"])
        val legacyXml = decodeBase64OrNull(fields["LEGACY_B64"])

        val newMetaEncoded: String?
        val updatedXml: String
        if (enabled) {
            newMetaEncoded = if (existingMeta == null) {
                val backup = Launcher3PrefsEditor.captureFixedLandscapeBackup(legacyXml ?: currentXml)
                Base64.encodeToString(backup.encode().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            } else {
                null
            }
            updatedXml = Launcher3PrefsEditor.applyUnfixLandscape(currentXml)
        } else {
            newMetaEncoded = null
            val backup = Launcher3FixedLandscapeBackup.decode(existingMeta)
                ?: legacyXml?.let { Launcher3PrefsEditor.captureFixedLandscapeBackup(it) }
            updatedXml = Launcher3PrefsEditor.restoreFixedLandscape(currentXml, backup)
        }

        val prefsDir = File(launcherPrefsFile).parent ?: LAUNCHER_PREFS_DIR
        val xmlEncoded = Base64.encodeToString(updatedXml.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val backupCmd = if (newMetaEncoded != null) {
            """
            mkdir -p '$BACKUP_DIR'
            meta_tmp='${LAUNCHER_META_BACKUP}.tmp.$$'
            printf '%s' '$newMetaEncoded' | base64 -d > "${'$'}meta_tmp" || exit 1
            chmod 0644 "${'$'}meta_tmp"
            mv -f "${'$'}meta_tmp" '$LAUNCHER_META_BACKUP' || { rm -f "${'$'}meta_tmp"; exit 1; }
            fsync '$LAUNCHER_META_BACKUP' 2>/dev/null || true
            """.trimIndent()
        } else {
            ""
        }

        // Stage the updated XML with matching owner/mode/SELinux context first, then SIGKILL
        // Launcher3 right before the atomic rename so it cannot flush stale SharedPreferences
        // and immediately respawns via SystemUI's TouchInteractionService binding.
        runShellOrThrow(
            """
            [ -d '/data/adb/modules/$LAUNCHER_LEGACY_MODULE' ] && touch '/data/adb/modules/$LAUNCHER_LEGACY_MODULE/disable'
            $backupCmd
            owner="$(/system/bin/stat -c '%u:%g' '$prefsDir' 2>/dev/null)"
            ctx="$(/system/bin/stat -c '%C' '$prefsDir' 2>/dev/null)"
            tmp='${launcherPrefsFile}.tmp.$$'
            printf '%s' '$xmlEncoded' | base64 -d > "${'$'}tmp" || exit 1
            [ -n "${'$'}owner" ] && /system/bin/chown "${'$'}owner" "${'$'}tmp" 2>/dev/null || true
            /system/bin/chmod 660 "${'$'}tmp" 2>/dev/null || true
            [ -n "${'$'}ctx" ] && /system/bin/chcon "${'$'}ctx" "${'$'}tmp" 2>/dev/null || true
            for pid in $(pidof '$LAUNCHER_PKG' 2>/dev/null); do kill -9 "${'$'}pid" 2>/dev/null || true; done
            mv -f "${'$'}tmp" '$launcherPrefsFile' || { rm -f "${'$'}tmp"; exit 1; }
            [ -n "${'$'}owner" ] && /system/bin/chown "${'$'}owner" '$launcherPrefsFile' 2>/dev/null || true
            /system/bin/chmod 660 '$launcherPrefsFile' 2>/dev/null || true
            [ -n "${'$'}ctx" ] && /system/bin/chcon "${'$'}ctx" '$launcherPrefsFile' 2>/dev/null || true
            fsync '$launcherPrefsFile' 2>/dev/null || true
            """.trimIndent()
        )

        currentState.copy(
            loaded = true,
            busy = false,
            launcherUnfixAvailable = true,
            launcherUnfixEnabled = enabled,
        )
    }

    fun setIconMaskEnabled(context: Context, enabled: Boolean): Result<Rp6TweaksState> = runCatching {
        disableLegacyModule(ICON_MASK_LEGACY_MODULE)

        if (enabled) {
            installIconMaskAssetsAndScripts(context)
            writePlainRootFile(ICON_MASK_MODE_FILE, "${IconMaskShape.CIRCLE.id}\n")
            disableAllIconMaskOverlays()
            ensureLauncher3CircleInitialized()
        } else {
            disableAllIconMaskOverlays()
            restoreLauncher3CircleDefaultIfApplied()
            runShellOrThrow(
                "rm -f '$POST_FS_DATA_SCRIPT' '$SERVICE_SCRIPT' '$ICON_MASK_MODE_FILE' '$ICON_MASK_LAUNCHER_MARK'"
            )
        }

        readState().getOrThrow()
    }

    fun setIconMaskShape(
        context: Context,
        shape: IconMaskShape,
        previousState: Rp6TweaksState,
    ): Result<Rp6TweaksState> = runCatching {
        val probe = parseKeyValues(
            Shell.cmd(
                """
                installed=0
                [ -f '$POST_FS_DATA_SCRIPT' ] && [ -f '$ICON_MASK_OVERLAYS_DIR/RP6IconMaskCloverOverlay.apk' ] && installed=1
                has_mark=0
                [ -f '$ICON_MASK_LAUNCHER_MARK' ] && has_mark=1
                echo "INSTALLED=${'$'}installed"
                echo "HAS_MARK=${'$'}has_mark"
                """.trimIndent()
            ).exec().out
        )
        val alreadyInstalled = probe["INSTALLED"] == "1"
        val hasLauncherMark = probe["HAS_MARK"] == "1"

        if (!alreadyInstalled) {
            disableLegacyModule(ICON_MASK_LEGACY_MODULE)
            installIconMaskAssetsAndScripts(context)
        }
        if (shape != IconMaskShape.CIRCLE && !hasLauncherMark) {
            ensureLauncher3CircleInitialized()
        }

        val overlayCmd = buildIconMaskSwitchShellCommand(
            previousShape = previousState.iconMaskShape,
            targetShape = shape,
        )
        runShellOrThrow(
            """
            [ -d '/data/adb/modules/$ICON_MASK_LEGACY_MODULE' ] && touch '/data/adb/modules/$ICON_MASK_LEGACY_MODULE/disable'
            mkdir -p '$ICON_MASK_STATE_DIR'
            printf '%s\n' '${shape.id}' > '$ICON_MASK_MODE_FILE'
            $overlayCmd
            """.trimIndent()
        )

        if (previousState.iconMaskOverlaysLoaded) {
            previousState.copy(
                loaded = true,
                busy = false,
                iconMaskEnabled = true,
                iconMaskShape = shape,
                iconMaskRebootRequired = false,
            )
        } else {
            readState().getOrThrow()
        }
    }

    internal fun buildIconMaskSwitchShellCommand(
        previousShape: IconMaskShape,
        targetShape: IconMaskShape,
    ): String {
        if (targetShape == IconMaskShape.CIRCLE) {
            val prevPkg = previousShape.overlayPackage
            return if (prevPkg != null) {
                """
                cmd overlay disable '$prevPkg' >/dev/null 2>&1 || true
                cmd overlay disable '${IconMaskShape.NO_ROUND_PACKAGE}' >/dev/null 2>&1 || true
                """.trimIndent()
            } else {
                IconMaskShape.allOverlayPackages.joinToString("\n") { pkg ->
                    "cmd overlay disable '$pkg' >/dev/null 2>&1 || true"
                }
            }
        }
        val targetPkg = targetShape.overlayPackage ?: return ""
        val prevPkg = previousShape.overlayPackage
        val enableNoRound = if (previousShape == IconMaskShape.CIRCLE) {
            "cmd overlay enable '${IconMaskShape.NO_ROUND_PACKAGE}' >/dev/null 2>&1 || true\n"
        } else {
            ""
        }
        val fallbackDisablePrev = if (prevPkg != null && prevPkg != targetPkg) {
            "  cmd overlay disable '$prevPkg' >/dev/null 2>&1 || true\n"
        } else {
            ""
        }
        return buildString {
            append(enableNoRound)
            appendLine("if ! cmd overlay enable-exclusive --category '$targetPkg' >/dev/null 2>&1; then")
            append(fallbackDisablePrev)
            appendLine("  cmd overlay enable '$targetPkg' >/dev/null 2>&1 || true")
            append("fi")
        }
    }

    fun rebootDevice(): Result<Unit> = runCatching {
        val result = Shell.cmd("svc power reboot || reboot").exec()
        check(result.isSuccess) { "Reboot command failed (code ${result.code})" }
    }

    private fun installIconMaskAssetsAndScripts(context: Context) {
        val stageDir = File(context.cacheDir, "rp6_icon_mask_stage")
        stageDir.deleteRecursively()
        check(stageDir.mkdirs()) { "Unable to create overlay staging directory" }
        try {
            IconMaskShape.allOverlayApkFileNames.forEach { fileName ->
                val outFile = File(stageDir, fileName)
                context.assets.open("$ASSETS_OVERLAYS_DIR/$fileName").use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
            }

            runShellOrThrow(
                """
                mkdir -p '$ICON_MASK_OVERLAYS_DIR' '$ICON_MASK_STATE_DIR' '/data/adb/post-fs-data.d' '/data/adb/service.d'
                if [ ! -f '$ICON_MASK_LAUNCHER_MARK' ] && [ -f '$ICON_MASK_LEGACY_MARK' ]; then
                  cp -f '$ICON_MASK_LEGACY_MARK' '$ICON_MASK_LAUNCHER_MARK'
                fi
                rm -f '$ICON_MASK_OVERLAYS_DIR'/*.apk
                cp -f '${stageDir.absolutePath}'/*.apk '$ICON_MASK_OVERLAYS_DIR/'
                chown -R 0:0 '$ICON_MASK_OVERLAYS_DIR' 2>/dev/null || true
                chmod 0755 '$ICON_MASK_OVERLAYS_DIR' '$ICON_MASK_STATE_DIR'
                chmod 0644 '$ICON_MASK_OVERLAYS_DIR'/*.apk
                chcon -R u:object_r:system_file:s0 '$ICON_MASK_OVERLAYS_DIR' 2>/dev/null || true
                """.trimIndent()
            )
        } finally {
            stageDir.deleteRecursively()
        }

        writeExecutableRootScript(POST_FS_DATA_SCRIPT, buildPostFsDataScript())
        writeExecutableRootScript(SERVICE_SCRIPT, buildServiceScript())
    }

    private fun ensureLauncher3CircleInitialized() {
        if (shellTest("-f '$ICON_MASK_LAUNCHER_MARK'")) return
        val launcherPrefsFile = resolveLauncherPrefsFile() ?: return

        val currentXml = readFileAsText(launcherPrefsFile) ?: return
        val (updatedXml, applied) = Launcher3PrefsEditor.initCircleDefault(currentXml)
        runShellOrThrow("mkdir -p '$ICON_MASK_STATE_DIR'")
        if (applied) {
            writeLauncherPrefsFile(launcherPrefsFile, updatedXml)
            writePlainRootFile(ICON_MASK_LAUNCHER_MARK, "applied\n")
        } else {
            writePlainRootFile(ICON_MASK_LAUNCHER_MARK, "skipped\n")
        }
    }

    private fun restoreLauncher3CircleDefaultIfApplied() {
        val mark = readFileAsText(ICON_MASK_LAUNCHER_MARK)?.trim()
            ?: readFileAsText(ICON_MASK_LEGACY_MARK)?.trim()
        if (mark != "applied") return
        val launcherPrefsFile = resolveLauncherPrefsFile() ?: return

        val currentXml = readFileAsText(launcherPrefsFile) ?: return
        val restoredXml = Launcher3PrefsEditor.restoreCircleDefault(currentXml)
        if (restoredXml != currentXml) {
            writeLauncherPrefsFile(launcherPrefsFile, restoredXml)
        }
    }

    private fun resolveLauncherPrefsFile(): String? =
        LAUNCHER_PREFS_CANDIDATES.firstOrNull { path -> shellTest("-f '$path'") }

    private fun disableAllIconMaskOverlays() {
        val cmds = IconMaskShape.allOverlayPackages.joinToString("\n") { pkg ->
            "cmd overlay disable '$pkg' >/dev/null 2>&1 || true"
        }
        runShellOutput(cmds)
    }

    private fun writeLauncherPrefsFile(prefsFile: String, content: String) {
        val prefsDir = File(prefsFile).parent ?: LAUNCHER_PREFS_DIR
        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        runShellOrThrow(
            """
            owner="$(/system/bin/stat -c '%u:%g' '$prefsDir' 2>/dev/null)"
            ctx="$(/system/bin/stat -c '%C' '$prefsDir' 2>/dev/null)"
            tmp='${prefsFile}.tmp.$$'
            printf '%s' '$encoded' | base64 -d > "${'$'}tmp" || exit 1
            [ -n "${'$'}owner" ] && /system/bin/chown "${'$'}owner" "${'$'}tmp" 2>/dev/null || true
            /system/bin/chmod 660 "${'$'}tmp" 2>/dev/null || true
            [ -n "${'$'}ctx" ] && /system/bin/chcon "${'$'}ctx" "${'$'}tmp" 2>/dev/null || true
            for pid in $(pidof '$LAUNCHER_PKG' 2>/dev/null); do kill -9 "${'$'}pid" 2>/dev/null || true; done
            mv -f "${'$'}tmp" '$prefsFile' || { rm -f "${'$'}tmp"; exit 1; }
            [ -n "${'$'}owner" ] && /system/bin/chown "${'$'}owner" '$prefsFile' 2>/dev/null || true
            /system/bin/chmod 660 '$prefsFile' 2>/dev/null || true
            [ -n "${'$'}ctx" ] && /system/bin/chcon "${'$'}ctx" '$prefsFile' 2>/dev/null || true
            fsync '$prefsFile' 2>/dev/null || true
            """.trimIndent()
        )
    }

    private fun writePlainRootFile(path: String, content: String) {
        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        runShellOrThrow(
            """
            tmp='${path}.tmp.$$'
            printf '%s' '$encoded' | base64 -d > "${'$'}tmp" || exit 1
            chmod 0644 "${'$'}tmp"
            mv -f "${'$'}tmp" '$path' || { rm -f "${'$'}tmp"; exit 1; }
            fsync '$path' 2>/dev/null || true
            """.trimIndent()
        )
    }

    private fun writeExecutableRootScript(path: String, script: String) {
        val encoded = Base64.encodeToString(script.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        runShellOrThrow(
            """
            tmp='${path}.tmp.$$'
            printf '%s' '$encoded' | base64 -d > "${'$'}tmp" || exit 1
            chown 0:0 "${'$'}tmp" 2>/dev/null || true
            chmod 0755 "${'$'}tmp"
            mv -f "${'$'}tmp" '$path' || { rm -f "${'$'}tmp"; exit 1; }
            chown 0:0 '$path' 2>/dev/null || true
            chmod 0755 '$path'
            fsync '$path' 2>/dev/null || true
            """.trimIndent()
        )
    }

    private fun parseKeyValues(lines: List<String>): Map<String, String> = buildMap {
        for (line in lines) {
            val idx = line.indexOf('=')
            if (idx > 0) {
                put(line.substring(0, idx), line.substring(idx + 1))
            }
        }
    }

    private fun isLegacyModuleEnabled(moduleId: String): Boolean {
        val dir = "/data/adb/modules/$moduleId"
        return Shell.cmd("[ -d '$dir' ] && [ ! -f '$dir/disable' ] && [ ! -f '$dir/remove' ]")
            .exec()
            .isSuccess
    }

    private fun disableLegacyModule(moduleId: String) {
        val dir = "/data/adb/modules/$moduleId"
        runShellOutput("if [ -d '$dir' ]; then touch '$dir/disable'; fi")
    }

    private fun shellTest(expr: String): Boolean =
        Shell.cmd("[ $expr ]").exec().isSuccess

    private fun readFileAsText(path: String): String? {
        val res = Shell.cmd("if [ -f '$path' ]; then base64 '$path' | tr -d '\\r\\n'; fi").exec()
        if (!res.isSuccess) return null
        return decodeBase64OrNull(res.out.joinToString("").trim())
    }

    private fun decodeBase64OrNull(encoded: String?): String? {
        val clean = encoded?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return runCatching {
            String(Base64.decode(clean, Base64.DEFAULT), Charsets.UTF_8)
        }.onFailure {
            Log.w(TAG, "Failed to decode base64 payload", it)
        }.getOrNull()
    }

    private fun runShellOutput(command: String): String {
        val res = Shell.cmd(command).exec()
        return res.out.joinToString("\n")
    }

    private fun runShellOrThrow(command: String) {
        val res = Shell.cmd(command).exec()
        if (!res.isSuccess) {
            val detail = (res.err + res.out).joinToString(" | ").ifBlank { "exit ${res.code}" }
            error("Root command failed: $detail")
        }
    }

    internal fun buildPostFsDataScript(): String = """
        #!/system/bin/sh
        OVERLAY_SRC="$ICON_MASK_OVERLAYS_DIR"
        STAGE_DIR="/dev/rp6_icon_mask_overlays"
        TARGET_DIR="/product/overlay"

        [ -d "${'$'}OVERLAY_SRC" ] || exit 0
        [ -d "${'$'}TARGET_DIR" ] || exit 0

        # Stage APKs in tmpfs (/dev) because /data (f2fs+fscrypt) cannot be used directly as overlayfs lowerdir
        if [ ! -f "${'$'}{TARGET_DIR}/RP6IconMaskCloverOverlay.apk" ]; then
          rm -rf "${'$'}STAGE_DIR"
          mkdir -p "${'$'}STAGE_DIR" || exit 0
          cp -f "${'$'}{OVERLAY_SRC}"/*.apk "${'$'}{STAGE_DIR}/" 2>/dev/null || exit 0
          chown -R 0:0 "${'$'}STAGE_DIR" 2>/dev/null || true
          chmod 0755 "${'$'}STAGE_DIR" 2>/dev/null || true
          chmod 0644 "${'$'}STAGE_DIR"/*.apk 2>/dev/null || true
          chcon -R u:object_r:system_file:s0 "${'$'}STAGE_DIR" 2>/dev/null || true

          mount -t overlay -o "ro,lowerdir=${'$'}{STAGE_DIR}:${'$'}{TARGET_DIR}" KSU "${'$'}TARGET_DIR" 2>/dev/null || true
        fi
    """.trimIndent() + "\n"

    internal fun buildServiceScript(): String = buildString {
        appendLine("#!/system/bin/sh")
        appendLine("STATE_DIR=\"$ICON_MASK_STATE_DIR\"")
        appendLine("MODE_FILE=\"$ICON_MASK_MODE_FILE\"")
        appendLine("LAUNCHER_INIT_MARK=\"$ICON_MASK_LAUNCHER_MARK\"")
        appendLine("LAUNCHER_PKG=\"$LAUNCHER_PKG\"")
        appendLine("PREFS_DIR=\"$LAUNCHER_PREFS_DIR\"")
        appendLine("PREFS_FILE=\"$LAUNCHER_PREFS_FILE\"")
        appendLine()
        appendLine("i=0")
        appendLine("while [ \"\$i\" -lt 120 ]; do")
        appendLine("  if [ \"\$(getprop sys.boot_completed)\" = \"1\" ] && cmd overlay list android 2>/dev/null | grep -Fq \"${IconMaskShape.NO_ROUND_PACKAGE}\"; then")
        appendLine("    break")
        appendLine("  fi")
        appendLine("  sleep 2")
        appendLine("  i=\$((i + 1))")
        appendLine("done")
        appendLine()
        appendLine("if cmd overlay list android 2>/dev/null | grep -Fq \"${IconMaskShape.NO_ROUND_PACKAGE}\"; then")
        appendLine("  mode=\"circle\"")
        appendLine("  if [ -f \"\$MODE_FILE\" ]; then")
        appendLine("    mode=\"\$(cat \"\$MODE_FILE\" 2>/dev/null | tr -d '\\r\\n')\"")
        appendLine("  fi")
        appendLine()
        appendLine("  case \"\$mode\" in")
        IconMaskShape.shapeOverlays.forEach { shape ->
            appendLine("    ${shape.id})")
            IconMaskShape.shapeOverlays
                .filter { it != shape }
                .forEach { other ->
                    appendLine("      cmd overlay disable '${other.overlayPackage}' >/dev/null 2>&1 || true")
                }
            appendLine("      cmd overlay enable '${IconMaskShape.NO_ROUND_PACKAGE}' >/dev/null 2>&1 || true")
            appendLine("      cmd overlay enable '${shape.overlayPackage}' >/dev/null 2>&1 || true")
            appendLine("      ;;")
        }
        appendLine("    *)")
        IconMaskShape.allOverlayPackages.forEach { pkg ->
            appendLine("      cmd overlay disable '$pkg' >/dev/null 2>&1 || true")
        }
        appendLine("      ;;")
        appendLine("  esac")
        appendLine()
        appendLine("  i=0")
        appendLine("  while [ \"\$i\" -lt 60 ]; do")
        appendLine("    [ -f \"\$PREFS_FILE\" ] && break")
        appendLine("    sleep 2")
        appendLine("    i=\$((i + 1))")
        appendLine("  done")
        appendLine()
        appendLine("  if [ ! -f \"\$LAUNCHER_INIT_MARK\" ] && [ -f \"\$PREFS_FILE\" ]; then")
        appendLine("    mkdir -p \"\$STATE_DIR\"")
        appendLine("    if grep -q 'name=\"icon_shape_model\"' \"\$PREFS_FILE\"; then")
        appendLine("      printf '%s\\n' \"skipped\" > \"\$LAUNCHER_INIT_MARK\"")
        appendLine("    else")
        appendLine("      am force-stop \"\$LAUNCHER_PKG\" 2>/dev/null || killall \"\$LAUNCHER_PKG\" 2>/dev/null || true")
        appendLine("      sleep 1")
        appendLine("      work=\"\${PREFS_FILE}.work.\$\$\"")
        appendLine("      awk '/<\\/map>/ { print \"    <string name=\\\"icon_shape_model\\\">circle</string>\" } { print }' \"\$PREFS_FILE\" > \"\$work\"")
        appendLine("      owner=\"\$(/system/bin/stat -c '%u:%g' \"\$PREFS_DIR\" 2>/dev/null)\"")
        appendLine("      ctx=\"\$(/system/bin/stat -c '%C' \"\$PREFS_DIR\" 2>/dev/null)\"")
        appendLine("      tmp=\"\${PREFS_FILE}.tmp.\$\$\"")
        appendLine("      if cp -f \"\$work\" \"\$tmp\"; then")
        appendLine("        [ -n \"\$owner\" ] && /system/bin/chown \"\$owner\" \"\$tmp\" 2>/dev/null || true")
        appendLine("        /system/bin/chmod 660 \"\$tmp\" 2>/dev/null || true")
        appendLine("        [ -n \"\$ctx\" ] && /system/bin/chcon \"\$ctx\" \"\$tmp\" 2>/dev/null || true")
        appendLine("        if mv -f \"\$tmp\" \"\$PREFS_FILE\"; then")
        appendLine("          [ -n \"\$owner\" ] && /system/bin/chown \"\$owner\" \"\$PREFS_FILE\" 2>/dev/null || true")
        appendLine("          /system/bin/chmod 660 \"\$PREFS_FILE\" 2>/dev/null || true")
        appendLine("          [ -n \"\$ctx\" ] && /system/bin/chcon \"\$ctx\" \"\$PREFS_FILE\" 2>/dev/null || true")
        appendLine("          sync")
        appendLine("          printf '%s\\n' \"applied\" > \"\$LAUNCHER_INIT_MARK\"")
        appendLine("        else")
        appendLine("          rm -f \"\$tmp\"")
        appendLine("        fi")
        appendLine("      fi")
        appendLine("      rm -f \"\$work\"")
        appendLine("    fi")
        appendLine("  fi")
        appendLine("fi")
    }
}
