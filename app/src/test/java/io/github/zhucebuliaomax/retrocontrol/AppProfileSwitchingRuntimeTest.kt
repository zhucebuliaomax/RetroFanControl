package io.github.zhucebuliaomax.retrocontrol

import android.content.Intent
import android.content.SharedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.AppControlProfile
import io.github.zhucebuliaomax.retrocontrol.data.BuiltInFanCurve
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ControlConfigRepository
import io.github.zhucebuliaomax.retrocontrol.data.ControlPreset
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetCatalog
import io.github.zhucebuliaomax.retrocontrol.data.ControlPresetConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanControlConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveCatalog
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionSource
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfileCatalog
import io.github.zhucebuliaomax.retrocontrol.data.PackageMetadata
import io.github.zhucebuliaomax.retrocontrol.data.PackageMetadataCache
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileConfig
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.service.AdaptiveForegroundPollPolicy
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundActivityEvent
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundAppMonitor
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundAppResolver
import io.github.zhucebuliaomax.retrocontrol.service.ForegroundEventStream
import io.github.zhucebuliaomax.retrocontrol.service.TileSyncEchoTracker
import io.github.zhucebuliaomax.retrocontrol.service.shouldResumeRuntimeForScreenAction
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProfileSwitchingRuntimeTest {

    private fun gameAndOffPresets(): ControlPresetConfig {
        val gamePreset = ControlPreset(
            id = ControlPresetCatalog.DEFAULT_ID,
            name = "Game",
            isDefault = true,
            fanCurveId = BuiltInFanCurve.PERFORMANCE.id,
        )
        val otherAppsPreset = ControlPreset(
            id = ControlPresetCatalog.OTHER_APPS_ID,
            name = "Other apps",
            isDefault = true,
            fanCurveId = null,
        )
        return ControlPresetConfig(
            catalog = ControlPresetCatalog(listOf(gamePreset, otherAppsPreset)),
            selectedPresetId = gamePreset.id,
            selectedNonGamePresetId = otherAppsPreset.id,
        )
    }

    @Test
    fun fanForegroundSync_gameToOffAppAndBackToGameReEnablesFanCurve() {
        val catalog = FanCurveCatalog()
        val presets = gameAndOffPresets()

        // 1. Enter game: fan switches to Performance and tile is enabled.
        val game1 = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = BuiltInFanCurve.NORMAL.id,
            fallbackProfileId = BuiltInFanCurve.NORMAL.id,
            previousSelection = FanSelectionConfig(
                source = FanSelectionSource.DirectCurve(BuiltInFanCurve.NORMAL.id),
                enabled = true,
            ),
            previouslyDisabledByApp = false,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = null,
            appIsGame = true,
        )
        assertEquals(BuiltInFanCurve.PERFORMANCE.id, game1.activeProfileId)
        assertEquals(
            FanSelectionConfig(
                source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
                enabled = true,
            ),
            game1.selection,
        )
        assertFalse(game1.disabledByApp)
        assertTrue(game1.persisted)

        // 2. Switch to non-game whose profile sets Fan = Off: tile mirrors OFF but remembers curve.
        val nonGame = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = game1.activeProfileId,
            fallbackProfileId = BuiltInFanCurve.PERFORMANCE.id,
            previousSelection = game1.selection,
            previouslyDisabledByApp = game1.disabledByApp,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = null,
            appIsGame = false,
        )
        assertNull(nonGame.activeProfileId)
        assertEquals(
            FanSelectionConfig(
                source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
                enabled = false,
            ),
            nonGame.selection,
        )
        assertTrue(nonGame.disabledByApp)
        assertTrue(nonGame.persisted)

        // 3. Switch to another Off app (e.g. Launcher -> Settings): stays Off and keeps disabledByApp.
        val secondOffApp = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = nonGame.activeProfileId,
            fallbackProfileId = BuiltInFanCurve.PERFORMANCE.id,
            previousSelection = nonGame.selection,
            previouslyDisabledByApp = nonGame.disabledByApp,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = null,
            appIsGame = false,
        )
        assertNull(secondOffApp.activeProfileId)
        assertFalse(secondOffApp.selection.enabled)
        assertTrue(secondOffApp.disabledByApp)
        assertTrue(secondOffApp.persisted)

        // 4. Switch back to Game: must NOT be stuck OFF; re-enables Performance curve!
        val game2 = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = secondOffApp.activeProfileId,
            fallbackProfileId = BuiltInFanCurve.PERFORMANCE.id,
            previousSelection = secondOffApp.selection,
            previouslyDisabledByApp = secondOffApp.disabledByApp,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = null,
            appIsGame = true,
        )
        assertEquals(BuiltInFanCurve.PERFORMANCE.id, game2.activeProfileId)
        assertEquals(
            FanSelectionConfig(
                source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
                enabled = true,
            ),
            game2.selection,
        )
        assertFalse(game2.disabledByApp)
        assertTrue(game2.persisted)
    }

    @Test
    fun fanForegroundSync_manualTileDisableStaysOffAcrossAppSwitchesIncludingOffApps() {
        val catalog = FanCurveCatalog()
        val presets = gameAndOffPresets()
        val manualOffSelection = FanSelectionConfig(
            source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
            enabled = false,
        )

        // Switching to a game while manually disabled keeps fan OFF.
        val onGame = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = null,
            fallbackProfileId = BuiltInFanCurve.PERFORMANCE.id,
            previousSelection = manualOffSelection,
            previouslyDisabledByApp = false,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = null,
            appIsGame = true,
        )
        assertNull(onGame.activeProfileId)
        assertFalse(onGame.selection.enabled)
        assertFalse(onGame.disabledByApp)
        assertFalse(onGame.persisted)

        // Visiting a non-game Off app while manually disabled must NOT flip disabledByApp to true.
        val onOffApp = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = null,
            fallbackProfileId = BuiltInFanCurve.PERFORMANCE.id,
            previousSelection = onGame.selection,
            previouslyDisabledByApp = onGame.disabledByApp,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = null,
            appIsGame = false,
        )
        assertNull(onOffApp.activeProfileId)
        assertFalse(onOffApp.disabledByApp)
        assertFalse(onOffApp.persisted)

        // Returning to a game afterwards STILL respects manual OFF.
        val backOnGame = FanSelectionPreferences.resolveForegroundSync(
            currentActiveProfileId = null,
            fallbackProfileId = BuiltInFanCurve.PERFORMANCE.id,
            previousSelection = onOffApp.selection,
            previouslyDisabledByApp = onOffApp.disabledByApp,
            presetConfig = presets,
            fanCatalog = catalog,
            appProfile = AppControlProfile(
                packageName = "com.example.game",
                fanCurveId = BuiltInFanCurve.QUIET.id,
            ),
            appIsGame = true,
        )
        assertNull(backOnGame.activeProfileId)
        assertFalse(backOnGame.disabledByApp)
        assertFalse(backOnGame.persisted)
    }

    @Test
    fun fanForegroundEffectiveProfile_allowsProfileEditAfterAppOffButBlocksManualOff() {
        val catalog = FanCurveCatalog()
        val presets = gameAndOffPresets()
        val offSelection = FanSelectionConfig(
            source = FanSelectionSource.DirectCurve(BuiltInFanCurve.PERFORMANCE.id),
            enabled = false,
        )
        val appWithQuiet = AppControlProfile(
            packageName = "com.android.settings",
            fanCurveId = BuiltInFanCurve.QUIET.id,
        )

        // App-mirrored Off: editing app profile to Quiet immediately resolves Quiet.
        assertEquals(
            BuiltInFanCurve.QUIET.id,
            FanSelectionPreferences.resolveForegroundEffectiveProfileId(
                selection = offSelection,
                disabledByApp = true,
                presetConfig = presets,
                fanCatalog = catalog,
                appProfile = appWithQuiet,
                appIsGame = false,
            ),
        )

        // Manual tile Off: editing app profile still stays Off until user re-enables tile.
        assertNull(
            FanSelectionPreferences.resolveForegroundEffectiveProfileId(
                selection = offSelection,
                disabledByApp = false,
                presetConfig = presets,
                fanCatalog = catalog,
                appProfile = appWithQuiet,
                appIsGame = false,
            ),
        )
    }

    @Test
    fun fanSelectionPrefs_distinguishesAppOffFromManualOffInSharedPreferences() {
        val prefs = InMemorySharedPreferences()
        val config = FanControlConfig(catalog = FanCurveCatalog(), activeProfileId = null)

        // App-off state stored in prefs: not manually disabled.
        prefs.edit()
            .putString(Prefs.FAN_SELECTION_SOURCE, "CURVE")
            .putString(Prefs.FAN_SELECTION_CURVE, BuiltInFanCurve.PERFORMANCE.id)
            .putBoolean(Prefs.FAN_TILE_ENABLED, false)
            .putBoolean(FanSelectionPreferences.KEY_FAN_TILE_APP_OFF, true)
            .apply()

        val appOffSelection = FanSelectionPreferences.load(prefs, config)
        assertFalse(appOffSelection.enabled)
        assertTrue(FanSelectionPreferences.isDisabledByApp(prefs))
        assertFalse(FanSelectionPreferences.isManuallyDisabled(prefs, appOffSelection))

        // Manual-off state stored in prefs: manually disabled.
        prefs.edit()
            .putBoolean(Prefs.FAN_TILE_ENABLED, false)
            .putBoolean(FanSelectionPreferences.KEY_FAN_TILE_APP_OFF, false)
            .apply()

        val manualOffSelection = FanSelectionPreferences.load(prefs, config)
        assertFalse(manualOffSelection.enabled)
        assertFalse(FanSelectionPreferences.isDisabledByApp(prefs))
        assertTrue(FanSelectionPreferences.isManuallyDisabled(prefs, manualOffSelection))
    }

    @Test
    fun screenResumePolicy_resumesOnScreenOnWhenUnlockedAndWaitsForUserPresentWhenLocked() {
        // Lock screen = None (or unlocked before lock timeout): ACTION_SCREEN_ON resumes immediately.
        assertTrue(
            shouldResumeRuntimeForScreenAction(
                action = Intent.ACTION_SCREEN_ON,
                keyguardLocked = false,
            ),
        )

        // Lock screen active: ACTION_SCREEN_ON does NOT resume yet; waits for ACTION_USER_PRESENT.
        assertFalse(
            shouldResumeRuntimeForScreenAction(
                action = Intent.ACTION_SCREEN_ON,
                keyguardLocked = true,
            ),
        )

        // ACTION_USER_PRESENT always resumes.
        assertTrue(
            shouldResumeRuntimeForScreenAction(
                action = Intent.ACTION_USER_PRESENT,
                keyguardLocked = false,
            ),
        )
        assertTrue(
            shouldResumeRuntimeForScreenAction(
                action = Intent.ACTION_USER_PRESENT,
                keyguardLocked = true,
            ),
        )

        // Unrelated or screen-off actions never resume.
        assertFalse(
            shouldResumeRuntimeForScreenAction(
                action = Intent.ACTION_SCREEN_OFF,
                keyguardLocked = false,
            ),
        )
        assertFalse(
            shouldResumeRuntimeForScreenAction(
                action = null,
                keyguardLocked = false,
            ),
        )
    }

    @Test
    fun tileSyncEchoTracker_suppressesSelfEchoesButPreservesRealUserTileClicks() {
        val tracker = TileSyncEchoTracker()

        // 1. Foreground sync mirrors button layout nintendo -> xbox.
        assertTrue(
            tracker.recordMirrorWrite(
                key = Prefs.BUTTON_LAYOUT_TILE_PROFILE,
                previousValue = "button-layout-nintendo",
                newValue = "button-layout-xbox",
            ),
        )
        // Async main-thread callback from that mirror write is suppressed.
        assertTrue(
            tracker.consumeIfMirrored(
                key = Prefs.BUTTON_LAYOUT_TILE_PROFILE,
                currentValue = "button-layout-xbox",
            ),
        )
        // Subsequent real user tile tap back to nintendo is NOT suppressed.
        assertFalse(
            tracker.consumeIfMirrored(
                key = Prefs.BUTTON_LAYOUT_TILE_PROFILE,
                currentValue = "button-layout-nintendo",
            ),
        )

        // 2. No-op mirror write (previous == new) records nothing so later user clicks are unaffected.
        assertFalse(
            tracker.recordMirrorWrite(
                key = Prefs.PERFORMANCE_TILE_PROFILE,
                previousValue = "performance-stock",
                newValue = "performance-stock",
            ),
        )
        assertFalse(
            tracker.consumeIfMirrored(
                key = Prefs.PERFORMANCE_TILE_PROFILE,
                currentValue = "performance-balanced",
            ),
        )

        // 3. Clearing a tile preference (non-null -> null) suppresses its mirror callback.
        assertTrue(
            tracker.recordMirrorWrite(
                key = Prefs.PERFORMANCE_TILE_PROFILE,
                previousValue = "performance-balanced",
                newValue = null,
            ),
        )
        assertTrue(
            tracker.consumeIfMirrored(
                key = Prefs.PERFORMANCE_TILE_PROFILE,
                currentValue = null,
            ),
        )
        assertFalse(
            tracker.consumeIfMirrored(
                key = Prefs.PERFORMANCE_TILE_PROFILE,
                currentValue = "performance-stock",
            ),
        )
    }

    @Test
    fun tileSyncEchoTracker_handlesRapidForegroundSwitchesAndConcurrentUserOverride() {
        val tracker = TileSyncEchoTracker()

        // Rapid double foreground switch before main-thread Looper drains: nintendo -> xbox -> nintendo.
        assertTrue(
            tracker.recordMirrorWrite(
                Prefs.BUTTON_LAYOUT_TILE_PROFILE,
                previousValue = "button-layout-nintendo",
                newValue = "button-layout-xbox",
            ),
        )
        assertTrue(
            tracker.recordMirrorWrite(
                Prefs.BUTTON_LAYOUT_TILE_PROFILE,
                previousValue = "button-layout-xbox",
                newValue = "button-layout-nintendo",
            ),
        )
        // Both queued callbacks read the latest prefs value ("button-layout-nintendo") and are suppressed.
        assertTrue(tracker.consumeIfMirrored(Prefs.BUTTON_LAYOUT_TILE_PROFILE, "button-layout-nintendo"))
        assertTrue(tracker.consumeIfMirrored(Prefs.BUTTON_LAYOUT_TILE_PROFILE, "button-layout-nintendo"))
        // Queue is now empty; a subsequent user click is NOT suppressed.
        assertFalse(tracker.consumeIfMirrored(Prefs.BUTTON_LAYOUT_TILE_PROFILE, "button-layout-xbox"))

        // Concurrent user click racing ahead of mirror callback: mirror wrote "xbox",
        // user immediately changed it to "custom" before callback ran.
        assertTrue(
            tracker.recordMirrorWrite(
                Prefs.BUTTON_LAYOUT_TILE_PROFILE,
                previousValue = "button-layout-nintendo",
                newValue = "button-layout-xbox",
            ),
        )
        // Callback observes "custom" != "xbox": must NOT suppress and clears stale state.
        assertFalse(tracker.consumeIfMirrored(Prefs.BUTTON_LAYOUT_TILE_PROFILE, "button-layout-custom"))
        assertFalse(tracker.consumeIfMirrored(Prefs.BUTTON_LAYOUT_TILE_PROFILE, "button-layout-xbox"))
    }

    @Test
    fun foregroundAppResolver_parsesActivityAndWindowDisplaysWithAndroid17Fallbacks() {
        // Android 17 dumpsys activity activities format.
        val activityLines = listOf(
            "ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)",
            "  Display #0 (activities from top to bottom):",
            "    topResumedActivity=null",
            "    ResumedActivity: ActivityRecord{4a8c12d u0 com.android.settings/.SubSettings t25}",
        )
        assertEquals(
            "com.android.settings",
            ForegroundAppResolver.parseActivityPackage(activityLines),
        )

        // Priority prefers topResumedActivity when present with a valid component.
        val topResumedLines = listOf(
            "    ResumedActivity: ActivityRecord{111 u0 com.android.launcher3/.Launcher t1}",
            "    topResumedActivity=ActivityRecord{222 u0 com.retroarch.aarch64/com.retroarch.browser.retroactivity.RetroActivityFuture t8}",
        )
        assertEquals(
            "com.retroarch.aarch64",
            ForegroundAppResolver.parseActivityPackage(topResumedLines),
        )

        // Android 17 dumpsys window displays output: mCurrentFocus preferred over mFocusedApp.
        val windowDisplayLines = listOf(
            "WINDOW MANAGER DISPLAY CONTENTS (dumpsys window displays)",
            "  Display: mDisplayId=0 (organized)",
            "    mCurrentFocus=Window{7f3a1b u0 org.ppsspp.ppsspp/org.ppsspp.ppsspp.PpssppActivity}",
            "    mFocusedApp=ActivityRecord{9c8d7e u0 com.android.launcher3/.Launcher t1}",
        )
        assertEquals(
            "org.ppsspp.ppsspp",
            ForegroundAppResolver.parseWindowPackage(windowDisplayLines),
        )

        // When mCurrentFocus is null or non-component (e.g. NotificationShade), falls back to mFocusedApp.
        val focusedAppFallbackLines = listOf(
            "  Display: mDisplayId=0",
            "    mCurrentFocus=Window{1234 u0 NotificationShade}",
            "    mFocusedApp=ActivityRecord{9c8d7e u0 com.example.game/.GameActivity t14}",
        )
        assertEquals(
            "com.example.game",
            ForegroundAppResolver.parseWindowPackage(focusedAppFallbackLines),
        )

        // Fallback order: activity activities -> window displays -> window windows, short-circuiting.
        var windowDisplaysRead = false
        var windowWindowsRead = false
        val fromDisplays = ForegroundAppResolver.resolvePackageName(
            readActivityLines = { emptyList() },
            readWindowDisplayLines = {
                windowDisplaysRead = true
                windowDisplayLines
            },
            readWindowLines = {
                windowWindowsRead = true
                listOf("mCurrentFocus=Window{1 u0 com.legacy.app/.Main}")
            },
        )
        assertEquals("org.ppsspp.ppsspp", fromDisplays)
        assertTrue(windowDisplaysRead)
        assertFalse(windowWindowsRead)

        // Falls through to window windows only when both activity and window displays yield nothing.
        val fromLegacyWindows = ForegroundAppResolver.resolvePackageName(
            readActivityLines = { emptyList() },
            readWindowDisplayLines = { emptyList() },
            readWindowLines = { listOf("  mCurrentFocus=Window{1 u0 com.legacy.app/.Main}") },
        )
        assertEquals("com.legacy.app", fromLegacyWindows)
    }

    @Test
    fun foregroundAppResolver_parsesLineage24EventsLogLinesAndRejectsMalformed() {
        assertEquals(
            ForegroundActivityEvent.Resumed(0, "com.iisulauncher"),
            ForegroundAppResolver.parseEventsLogLine(
                "I/wm_set_resumed_activity: [0,com.iisulauncher/.launcher.MainActivity,resumeTopActivity - onActivityStateChanged]",
            ),
        )
        assertEquals(
            ForegroundActivityEvent.Resumed(10, "org.ppsspp.ppsspp"),
            ForegroundAppResolver.parseEventsLogLine(
                "12-09 01:58:33.348  1753  3702 I wm_set_resumed_activity: [10,org.ppsspp.ppsspp/org.ppsspp.ppsspp.PpssppActivity,setFocusedTask-alreadyTop]",
            ),
        )
        assertEquals(
            ForegroundActivityEvent.FocusedTaskChanged,
            ForegroundAppResolver.parseEventsLogLine(
                "I/wm_focused_root_task: [0,0,1,118,bringingFoundTaskToFront]",
            ),
        )
        assertNull(ForegroundAppResolver.parseEventsLogLine("I/wm_set_resumed_activity: [-1,com.bad/.Main,x]"))
        assertNull(ForegroundAppResolver.parseEventsLogLine("I/wm_set_resumed_activity: [0,nodot/.Main,x]"))
        assertNull(ForegroundAppResolver.parseEventsLogLine("I/wm_set_resumed_activity: [0,com.foo..bar/.Main,x]"))
        assertNull(ForegroundAppResolver.parseEventsLogLine("I/am_proc_start: [0,123,1000,com.foo]"))
    }

    @Test
    fun adaptiveForegroundPollPolicy_backsOffWhenStableAndResetsOnSwitch() {
        val policy = AdaptiveForegroundPollPolicy()
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.a", 0L))
        // 3 fast polls after initial observation.
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.a", 1_500L))
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.a", 3_000L))
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.a", 4_500L))
        // After 10s stable -> medium backoff.
        assertEquals(AdaptiveForegroundPollPolicy.MEDIUM_INTERVAL_MS, policy.nextDelayMs("com.a", 10_000L))
        // After 30s stable -> slow backoff.
        assertEquals(AdaptiveForegroundPollPolicy.SLOW_INTERVAL_MS, policy.nextDelayMs("com.a", 30_000L))
        // App switch immediately resets back to fast interval for 3 fast polls.
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.b", 34_000L))
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.b", 35_500L))
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.b", 37_000L))
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.b", 38_500L))
        // Explicit resetToFast (e.g. unlock) resets back to fast interval even if package unchanged.
        assertEquals(AdaptiveForegroundPollPolicy.SLOW_INTERVAL_MS, policy.nextDelayMs("com.b", 90_000L))
        policy.resetToFast(95_000L)
        assertEquals(AdaptiveForegroundPollPolicy.FAST_INTERVAL_MS, policy.nextDelayMs("com.b", 96_000L))
    }

    @Test
    fun foregroundAppMonitor_eventStreamEmitsChangesAndHandlesFocusVerifyAndPause() = runBlocking {
        val queue = LinkedBlockingQueue<String>()
        val stopped = AtomicBoolean(false)
        val closed = AtomicBoolean(false)
        val resolveCalls = AtomicInteger(0)
        val resolvedPkg = AtomicReference("com.initial.app")
        val fakeStream = object : ForegroundEventStream {
            override fun startStreaming(): Boolean {
                stopped.set(false)
                return true
            }
            override fun stopStreaming() {
                stopped.set(true)
                queue.offer("__STOP__")
            }
            override fun readLine(): String? {
                val item = queue.take()
                return if (item == "__STOP__") null else item
            }
            override fun close() {
                closed.set(true)
                queue.offer("__STOP__")
            }
        }
        val emitted = mutableListOf<String?>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val monitor = ForegroundAppMonitor(
            scope = scope,
            ignoredPackages = setOf("io.github.zhucebuliaomax.retrocontrol", "com.android.systemui"),
            currentUserId = 0,
            resolveCurrentPackage = {
                resolveCalls.incrementAndGet()
                resolvedPkg.get()
            },
            eventStreamFactory = { fakeStream },
            focusedTaskVerifyDelayMs = 40L,
            onForegroundChanged = { pkg -> synchronized(emitted) { emitted.add(pkg) } },
        )
        try {
            monitor.startOrResume()
            // Wait for initial sync.
            repeat(40) {
                if (synchronized(emitted) { emitted.size >= 1 }) return@repeat
                delay(15L)
            }
            assertEquals(listOf("com.initial.app"), synchronized(emitted) { emitted.toList() })
            assertEquals(1, resolveCalls.get())

            // Ignored package and wrong user must NOT emit.
            queue.offer("I/wm_set_resumed_activity: [0,com.android.systemui/.Shade,x]")
            queue.offer("I/wm_set_resumed_activity: [10,com.other.user/.Main,x]")
            queue.offer("I/wm_set_resumed_activity: [0,org.ppsspp.ppsspp/.PpssppActivity,resume]")
            repeat(40) {
                if (synchronized(emitted) { emitted.size >= 2 }) return@repeat
                delay(15L)
            }
            assertEquals(
                listOf("com.initial.app", "org.ppsspp.ppsspp"),
                synchronized(emitted) { emitted.toList() },
            )
            // Zero extra dumpsys calls for direct resumed event!
            assertEquals(1, resolveCalls.get())

            // FocusedTaskChanged without subsequent Resumed triggers one debounced dumpsys verify.
            resolvedPkg.set("com.split.screen")
            queue.offer("I/wm_focused_root_task: [0,0,2,1,focus]")
            repeat(40) {
                if (synchronized(emitted) { emitted.size >= 3 }) return@repeat
                delay(15L)
            }
            assertEquals("com.split.screen", synchronized(emitted) { emitted.last() })
            assertEquals(2, resolveCalls.get())

            // Pause stops logcat streaming without closing persistent shell.
            monitor.pause()
            assertTrue(stopped.get())
            assertFalse(closed.get())
            assertEquals(ForegroundAppMonitor.Mode.IDLE, monitor.activeMode)

            monitor.destroy()
            assertTrue(closed.get())
        } finally {
            monitor.destroy()
            scope.cancel()
        }
    }

    @Test
    fun foregroundAppMonitor_fallsBackToAdaptivePollingWhenStreamUnavailable() = runBlocking {
        val failingStream = object : ForegroundEventStream {
            override fun startStreaming(): Boolean = false
            override fun stopStreaming() = Unit
            override fun readLine(): String? = null
            override fun close() = Unit
        }
        val emitted = mutableListOf<String?>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val monitor = ForegroundAppMonitor(
            scope = scope,
            ignoredPackages = emptySet(),
            resolveCurrentPackage = { "com.fallback.game" },
            eventStreamFactory = { failingStream },
            onForegroundChanged = { pkg -> synchronized(emitted) { emitted.add(pkg) } },
        )
        try {
            monitor.startOrResume()
            repeat(40) {
                if (monitor.activeMode == ForegroundAppMonitor.Mode.ADAPTIVE_POLLING &&
                    synchronized(emitted) { emitted.isNotEmpty() }
                ) return@repeat
                delay(15L)
            }
            assertEquals(ForegroundAppMonitor.Mode.ADAPTIVE_POLLING, monitor.activeMode)
            assertEquals(listOf("com.fallback.game"), synchronized(emitted) { emitted.toList() })
        } finally {
            monitor.destroy()
            scope.cancel()
        }
    }

    @Test
    fun controlConfigRepository_cachesCatalogsAndDetectsWritesWithoutStaleReads() {
        val prefs = InMemorySharedPreferences()
        prefs.edit()
            .putString(Prefs.FAN_CURVE_CATALOG, "fan_v1")
            .putString(Prefs.FAN_MODE, BuiltInFanCurve.NORMAL.id)
            .putString(Prefs.JOYSTICK_PROFILE_CATALOG, "joy_v1")
            .putString(Prefs.BUTTON_LAYOUT_PROFILE_CATALOG, "btn_v1")
            .putString(Prefs.PERFORMANCE_PROFILE_CATALOG, "perf_v1")
            .putString(Prefs.PRESET_CATALOG, "preset_v1")
            .putString(Prefs.SELECTED_GAME_PROFILE, ControlPresetCatalog.DEFAULT_ID)
            .putString(Prefs.SELECTED_NON_GAME_PROFILE, ControlPresetCatalog.OTHER_APPS_ID)
            .putString(Prefs.APP_PROFILE_CATALOG, "app_v1")
            .apply()

        val repo = ControlConfigRepository(
            loadFan = { p ->
                val mode = p.getString(Prefs.FAN_MODE, BuiltInFanCurve.NORMAL.id)
                FanControlConfig(
                    catalog = FanCurveCatalog(),
                    activeProfileId = if (mode == "OFF") null else mode,
                )
            },
            loadJoystick = { JoystickProfileCatalog() },
            loadButtonLayout = { ButtonLayoutProfileCatalog() },
            loadPerformance = { _, _ -> PerformanceProfileConfig() },
            loadPresets = { _, _, _, _, _ -> gameAndOffPresets() },
            loadAppProfiles = { p, _, _, _, _, _ ->
                if (p.getString(Prefs.APP_PROFILE_CATALOG, null) == "app_v2") {
                    mapOf("com.game.two" to AppControlProfile("com.game.two", fanCurveId = BuiltInFanCurve.QUIET.id))
                } else {
                    emptyMap()
                }
            },
        )

        val snap1 = repo.snapshot(prefs)
        assertEquals(1L, snap1.version)
        assertEquals(6, repo.totalCatalogDecodes)

        // Repeated reads on unchanged prefs incur ZERO catalog decodes and return identical snapshot.
        val snap2 = repo.snapshot(prefs)
        assertEquals(snap1, snap2)
        assertEquals(6, repo.totalCatalogDecodes)

        // Changing only FAN_MODE updates activeProfileId WITHOUT re-decoding FAN_CURVE_CATALOG or other catalogs!
        prefs.edit().putString(Prefs.FAN_MODE, BuiltInFanCurve.PERFORMANCE.id).apply()
        val snap3 = repo.snapshot(prefs)
        assertEquals(BuiltInFanCurve.PERFORMANCE.id, snap3.fanConfig.activeProfileId)
        assertEquals(2L, snap3.version)
        assertEquals(1, repo.fanCatalogDecodes)
        assertEquals(6, repo.totalCatalogDecodes)

        // Changing APP_PROFILE_CATALOG re-decodes ONLY app profiles (zero stale-read window).
        prefs.edit().putString(Prefs.APP_PROFILE_CATALOG, "app_v2").apply()
        val snap4 = repo.snapshot(prefs)
        assertEquals(BuiltInFanCurve.QUIET.id, snap4.appProfiles["com.game.two"]?.fanCurveId)
        assertEquals(3L, snap4.version)
        assertEquals(2, repo.appProfileCatalogDecodes)
        assertEquals(7, repo.totalCatalogDecodes)

        // Switching to a distinct SharedPreferences instance isolates cache cleanly.
        val otherPrefs = InMemorySharedPreferences()
        val snapOther = repo.snapshot(otherPrefs)
        assertTrue(snapOther.appProfiles.isEmpty())
        assertTrue(snapOther.version > snap4.version)
    }

    @Test
    fun packageMetadataCache_boundsCapacityEvictsLruAndInvalidatesOnPackageChange() {
        val cache = PackageMetadataCache(maxEntries = 2)
        var calls = 0
        val loader: (String) -> PackageMetadata = { pkg ->
            calls++
            PackageMetadata(isGame = pkg.contains("game"), label = "Label:$pkg")
        }

        assertTrue(cache.isGame("com.game.a", loader))
        assertEquals("Label:com.game.a", cache.label("com.game.a", loader))
        assertEquals(1, calls)
        assertEquals(1, cache.hitCount)

        assertFalse(cache.isGame("com.tool.b", loader))
        assertEquals(2, calls)
        // Touch com.game.a so com.tool.b becomes LRU.
        assertTrue(cache.isGame("com.game.a", loader))
        // Insert com.game.c -> evicts com.tool.b.
        assertTrue(cache.isGame("com.game.c", loader))
        assertEquals(2, cache.size)
        assertEquals(3, calls)

        // com.game.a is still cached; com.tool.b must reload.
        assertTrue(cache.isGame("com.game.a", loader))
        assertEquals(3, calls)
        assertFalse(cache.isGame("com.tool.b", loader))
        assertEquals(4, calls)

        // Invalidate triggers reload on next access.
        cache.invalidate("com.tool.b")
        assertFalse(cache.isGame("com.tool.b", loader))
        assertEquals(5, calls)
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (values[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int =
            (values[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long =
            (values[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float =
            (values[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = EditorImpl()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class EditorImpl : SharedPreferences.Editor {
            private val updates = linkedMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = value
            }
            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = value
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = value
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = value
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = value
            }
            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) updates[key] = null
            }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) values.clear()
                updates.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
        }
    }
}
