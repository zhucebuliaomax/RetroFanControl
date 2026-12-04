package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.data.IconMaskShape
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3FixedLandscapeBackup
import io.github.zhucebuliaomax.retrocontrol.data.Launcher3PrefsEditor
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksPolicy
import io.github.zhucebuliaomax.retrocontrol.data.Rp6TweaksState
import io.github.zhucebuliaomax.retrocontrol.hardware.Rp6TweaksController
import io.github.zhucebuliaomax.retrocontrol.ui.DashboardDestination
import io.github.zhucebuliaomax.retrocontrol.ui.SettingsSubPage
import io.github.zhucebuliaomax.retrocontrol.ui.initialDashboardLocation
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rp6TweaksTest {

    @Test
    fun toolsDestinationSitsBetweenAppsAndSettings() {
        val entries = DashboardDestination.entries
        assertEquals(
            listOf(
                DashboardDestination.CONTROLS,
                DashboardDestination.APPS,
                DashboardDestination.TOOLS,
                DashboardDestination.SETTINGS,
            ),
            entries,
        )
    }

    @Test
    fun onboardingOpensPermissionsInsideSettings() {
        assertEquals(
            DashboardDestination.SETTINGS to SettingsSubPage.PERMISSIONS,
            initialDashboardLocation(startOnAccess = true),
        )
        assertEquals(
            DashboardDestination.CONTROLS to null,
            initialDashboardLocation(startOnAccess = false),
        )
    }

    @Test
    fun launcherUnfixApplyAndRestorePreservesUnrelatedPrefs() {
        val stockXml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <boolean name="pref_fixed_landscape_mode" value="true" />
                <string name="idp_grid_name">fixed_landscape_mode</string>
                <boolean name="pref_add_icon_to_home" value="true" />
            </map>
        """.trimIndent() + "\n"

        assertFalse(Launcher3PrefsEditor.isFixedLandscapeDisabled(stockXml))
        val backup = Launcher3PrefsEditor.captureFixedLandscapeBackup(stockXml)
        val encoded = backup.encode()
        assertEquals(backup, Launcher3FixedLandscapeBackup.decode(encoded))

        val applied = Launcher3PrefsEditor.applyUnfixLandscape(stockXml)
        assertTrue(Launcher3PrefsEditor.isFixedLandscapeDisabled(applied))
        assertFalse(applied.contains("fixed_landscape_mode</string>"))
        assertTrue(applied.contains("""name="pref_add_icon_to_home" value="true""""))

        // Simulate user/icon-mask-fix adding icon_shape_model while unfix is active.
        val (withShape, addedShape) = Launcher3PrefsEditor.initCircleDefault(applied)
        assertTrue(addedShape)
        assertTrue(withShape.contains("""<string name="icon_shape_model">circle</string>"""))

        val restored = Launcher3PrefsEditor.restoreFixedLandscape(withShape, backup)
        assertFalse(Launcher3PrefsEditor.isFixedLandscapeDisabled(restored))
        assertTrue(restored.contains("""name="pref_fixed_landscape_mode" value="true""""))
        assertTrue(restored.contains("""<string name="idp_grid_name">fixed_landscape_mode</string>"""))
        // Unrelated icon_shape_model must remain intact.
        assertTrue(restored.contains("""<string name="icon_shape_model">circle</string>"""))
    }

    @Test
    fun launcherUnfixRestoreRemovesInsertedKeyWhenOriginallyAbsent() {
        val stockXml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <boolean name="pref_add_icon_to_home" value="true" />
            </map>
        """.trimIndent() + "\n"

        val backup = Launcher3PrefsEditor.captureFixedLandscapeBackup(stockXml)
        assertFalse(backup.hadFixedLandscapeKey)
        assertEquals(null, backup.originalFixedLandscapeValue)

        val applied = Launcher3PrefsEditor.applyUnfixLandscape(stockXml)
        assertTrue(Launcher3PrefsEditor.isFixedLandscapeDisabled(applied))

        val restored = Launcher3PrefsEditor.restoreFixedLandscape(applied, backup)
        assertFalse(restored.contains("pref_fixed_landscape_mode"))
        assertTrue(restored.contains("pref_add_icon_to_home"))
    }

    @Test
    fun iconShapeCircleInitRespectsCustomUserShape() {
        val customXml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="icon_shape_model">squircle</string>
            </map>
        """.trimIndent() + "\n"

        val (unchanged, applied) = Launcher3PrefsEditor.initCircleDefault(customXml)
        assertFalse(applied)
        assertEquals(customXml, unchanged)
        assertEquals(customXml, Launcher3PrefsEditor.restoreCircleDefault(customXml))
    }

    @Test
    fun iconShapeCircleRestoreRemovesOnlyInitializedCircle() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="icon_shape_model">circle</string>
                <boolean name="pref_add_icon_to_home" value="true" />
            </map>
        """.trimIndent() + "\n"

        val restored = Launcher3PrefsEditor.restoreCircleDefault(xml)
        assertFalse(restored.contains("icon_shape_model"))
        assertTrue(restored.contains("pref_add_icon_to_home"))
    }

    @Test
    fun sensorRebootPolicyTracksDiffAgainstBootBaseline() {
        assertFalse(Rp6TweaksPolicy.computeSensorRebootRequired(false, false))
        assertTrue(Rp6TweaksPolicy.computeSensorRebootRequired(true, false))
        assertFalse(Rp6TweaksPolicy.computeSensorRebootRequired(true, true))
        assertTrue(Rp6TweaksPolicy.computeSensorRebootRequired(false, true))
    }

    @Test
    fun iconMaskRebootPolicyCoversEnableRevertLiveSwitchAndDisable() {
        // Fresh off
        assertFalse(
            Rp6TweaksPolicy.computeIconMaskRebootRequired(
                retroControlScriptInstalled = false,
                legacyModuleEnabled = false,
                allOverlaysRegistered = false,
                anyOverlayMounted = false,
            )
        )
        // Freshly enabled -> reboot required to mount RROs
        assertTrue(
            Rp6TweaksPolicy.computeIconMaskRebootRequired(
                retroControlScriptInstalled = true,
                legacyModuleEnabled = false,
                allOverlaysRegistered = false,
                anyOverlayMounted = false,
            )
        )
        // Reverted before reboot -> reboot no longer needed
        assertFalse(
            Rp6TweaksPolicy.computeIconMaskRebootRequired(
                retroControlScriptInstalled = false,
                legacyModuleEnabled = false,
                allOverlaysRegistered = false,
                anyOverlayMounted = false,
            )
        )
        // After reboot, all overlays loaded -> live shape changes do not need reboot
        assertFalse(
            Rp6TweaksPolicy.computeIconMaskRebootRequired(
                retroControlScriptInstalled = true,
                legacyModuleEnabled = false,
                allOverlaysRegistered = true,
                anyOverlayMounted = true,
            )
        )
        // Disabled while mounted -> reboot required to cleanly unmount /product/overlay
        assertTrue(
            Rp6TweaksPolicy.computeIconMaskRebootRequired(
                retroControlScriptInstalled = false,
                legacyModuleEnabled = false,
                allOverlaysRegistered = true,
                anyOverlayMounted = true,
            )
        )
        // Legacy module active, untouched -> no unexpected reboot banner
        assertFalse(
            Rp6TweaksPolicy.computeIconMaskRebootRequired(
                retroControlScriptInstalled = false,
                legacyModuleEnabled = true,
                allOverlaysRegistered = false,
                anyOverlayMounted = true,
            )
        )
    }

    @Test
    fun detectActiveIconMaskShapeMatchesEnabledOverlay() {
        val output = """
            android
            [x] org.rp6.overlay.icon.noround
            [ ] org.rp6.overlay.iconmask.square
            [x] org.rp6.overlay.iconmask.clover
        """.trimIndent()
        assertEquals(
            IconMaskShape.CLOVER,
            Rp6TweaksPolicy.detectActiveIconMaskShape(output, IconMaskShape.CIRCLE),
        )
    }

    @Test
    fun optimisticTransitionsUpdateToggleAndRebootStateImmediately() {
        val initial = Rp6TweaksState(
            loaded = true,
            sensorOrientBootBaseline = false,
            iconMaskOverlaysLoaded = false,
            iconMaskAnyOverlayMounted = false,
        )

        val sensorOn = initial.withOptimisticSensorOrient(true)
        assertTrue(sensorOn.sensorOrientEnabled)
        assertTrue(sensorOn.sensorOrientRebootRequired)
        assertTrue(sensorOn.rebootRequired)

        val sensorReverted = sensorOn.withOptimisticSensorOrient(false)
        assertFalse(sensorReverted.sensorOrientEnabled)
        assertFalse(sensorReverted.sensorOrientRebootRequired)
        assertFalse(sensorReverted.rebootRequired)

        val launcherOn = initial.withOptimisticLauncherUnfix(true)
        assertTrue(launcherOn.launcherUnfixEnabled)
        assertFalse(launcherOn.rebootRequired)

        val maskOnBeforeBoot = initial.withOptimisticIconMaskEnabled(true)
        assertTrue(maskOnBeforeBoot.iconMaskEnabled)
        assertEquals(IconMaskShape.CIRCLE, maskOnBeforeBoot.iconMaskShape)
        assertTrue(maskOnBeforeBoot.iconMaskRebootRequired)

        val maskLoaded = initial.copy(
            iconMaskEnabled = true,
            iconMaskOverlaysLoaded = true,
            iconMaskAnyOverlayMounted = true,
        )
        val liveShape = maskLoaded.withOptimisticIconMaskShape(IconMaskShape.CLOVER)
        assertEquals(IconMaskShape.CLOVER, liveShape.iconMaskShape)
        assertFalse(liveShape.iconMaskRebootRequired)

        val disabledAfterBoot = liveShape.withOptimisticIconMaskEnabled(false)
        assertFalse(disabledAfterBoot.iconMaskEnabled)
        assertTrue(disabledAfterBoot.iconMaskRebootRequired)
    }

    @Test
    fun allIconMaskOverlayAssetsExistAndHaveUniqueMetadata() {
        assertEquals(IconMaskShape.CIRCLE, IconMaskShape.fromId(null))
        assertEquals(IconMaskShape.CIRCLE, IconMaskShape.fromId("unknown"))

        val ids = IconMaskShape.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)

        val pkgs = IconMaskShape.allOverlayPackages
        assertEquals(pkgs.size, pkgs.toSet().size)

        val apks = IconMaskShape.allOverlayApkFileNames
        assertEquals(apks.size, apks.toSet().size)

        val assetsDir = File("src/main/assets/rp6_tweaks/overlays")
        assertTrue("Expected overlay assets dir at ${assetsDir.absolutePath}", assetsDir.isDirectory)
        apks.forEach { apk ->
            val file = File(assetsDir, apk)
            assertTrue("Missing bundled RRO APK: ${file.absolutePath}", file.isFile && file.length() > 0)
        }
    }

    @Test
    fun generatedBootScriptsHaveValidShebangAndPosixSyntax() {
        val postFsData = Rp6TweaksController.buildPostFsDataScript()
        val service = Rp6TweaksController.buildServiceScript()

        assertTrue(postFsData.startsWith("#!/system/bin/sh\n"))
        assertTrue(service.startsWith("#!/system/bin/sh\n"))
        IconMaskShape.shapeOverlays.forEach { shape ->
            assertTrue("service script missing case for ${shape.id}", service.contains("${shape.id})"))
            assertTrue(
                "service script missing package ${shape.overlayPackage}",
                service.contains(shape.overlayPackage!!),
            )
        }

        listOf("post-fs-data" to postFsData, "service" to service).forEach { (name, script) ->
            val tmp = File.createTempFile("rp6-$name-", ".sh")
            try {
                tmp.writeText(script)
                val proc = ProcessBuilder("sh", "-n", tmp.absolutePath)
                    .redirectErrorStream(true)
                    .start()
                val out = proc.inputStream.bufferedReader().readText()
                assertEquals("POSIX sh -n failed for $name: $out", 0, proc.waitFor())
            } finally {
                tmp.delete()
            }
        }
    }

    @Test
    fun iconMaskLiveSwitchUsesSingleAtomicExclusiveCommandBetweenCustomShapes() {
        val customToCustom = Rp6TweaksController.buildIconMaskSwitchShellCommand(
            previousShape = IconMaskShape.SQUARE,
            targetShape = IconMaskShape.CLOVER,
        )
        assertTrue(customToCustom.contains("cmd overlay enable-exclusive --category '${IconMaskShape.CLOVER.overlayPackage}'"))
        assertFalse(customToCustom.contains(IconMaskShape.NO_ROUND_PACKAGE))

        val circleToCustom = Rp6TweaksController.buildIconMaskSwitchShellCommand(
            previousShape = IconMaskShape.CIRCLE,
            targetShape = IconMaskShape.SQUARE,
        )
        assertTrue(circleToCustom.contains("cmd overlay enable '${IconMaskShape.NO_ROUND_PACKAGE}'"))
        assertTrue(circleToCustom.contains("cmd overlay enable-exclusive --category '${IconMaskShape.SQUARE.overlayPackage}'"))

        val customToCircle = Rp6TweaksController.buildIconMaskSwitchShellCommand(
            previousShape = IconMaskShape.CLOVER,
            targetShape = IconMaskShape.CIRCLE,
        )
        assertTrue(customToCircle.contains("cmd overlay disable '${IconMaskShape.CLOVER.overlayPackage}'"))
        assertTrue(customToCircle.contains("cmd overlay disable '${IconMaskShape.NO_ROUND_PACKAGE}'"))
        assertFalse(customToCircle.contains(IconMaskShape.SQUARE.overlayPackage!!))
    }
}
