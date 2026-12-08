package io.github.zhucebuliaomax.retrocontrol.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.zhucebuliaomax.retrocontrol.MainActivity
import io.github.zhucebuliaomax.retrocontrol.R
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePreferences
import io.github.zhucebuliaomax.retrocontrol.data.AppProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfile
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.ButtonLayoutTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.BundledDefaultConfig
import io.github.zhucebuliaomax.retrocontrol.data.ControlConfigRepository
import io.github.zhucebuliaomax.retrocontrol.data.ControlConfigSnapshot
import io.github.zhucebuliaomax.retrocontrol.data.CpuFrequencyPolicy
import io.github.zhucebuliaomax.retrocontrol.data.FanSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.FanControlConfig
import io.github.zhucebuliaomax.retrocontrol.data.FanCurveSerializer
import io.github.zhucebuliaomax.retrocontrol.data.PackageMetadataCache
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfileResolver
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceTilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.PerformanceProfile
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.ChargeSpeedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.UsbThermalFanControl
import io.github.zhucebuliaomax.retrocontrol.data.UsbThermalFanCurvePreferences
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfile
import io.github.zhucebuliaomax.retrocontrol.data.JoystickProfilePreferences
import io.github.zhucebuliaomax.retrocontrol.data.JoystickSelectionPreferences
import io.github.zhucebuliaomax.retrocontrol.data.displayName
import io.github.zhucebuliaomax.retrocontrol.hardware.FanController
import io.github.zhucebuliaomax.retrocontrol.hardware.FanResponseController
import io.github.zhucebuliaomax.retrocontrol.hardware.ActiveFanSource
import io.github.zhucebuliaomax.retrocontrol.hardware.FanSensorHealth
import io.github.zhucebuliaomax.retrocontrol.hardware.FanRuntimePolicy
import io.github.zhucebuliaomax.retrocontrol.hardware.CpuFrequencyController
import io.github.zhucebuliaomax.retrocontrol.hardware.JoystickEffectEngine
import io.github.zhucebuliaomax.retrocontrol.data.AmbilightPreferences
import io.github.zhucebuliaomax.retrocontrol.hardware.GamepadController
import io.github.zhucebuliaomax.retrocontrol.hardware.TelemetryRepository
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSensorReader
import io.github.zhucebuliaomax.retrocontrol.hardware.ThermalSnapshot
import io.github.zhucebuliaomax.retrocontrol.hardware.KernelFanThermalController
import io.github.zhucebuliaomax.retrocontrol.overlay.TelemetryOverlay
import io.github.zhucebuliaomax.retrocontrol.tile.FanQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.AmbilightQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.OverlayTileService
import io.github.zhucebuliaomax.retrocontrol.tile.JoystickQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.PerformanceQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.ButtonLayoutQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.ChargeSpeedQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.hardware.ChargeSpeedController
import io.github.zhucebuliaomax.retrocontrol.hardware.BatteryConnectionReader
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * The foreground service owns fan, gamepad, joystick RGB, charging speed, and CPU
 * frequency-profile writes plus telemetry polling.
 *
 * CPU writes are limited to cpufreq policy minimum/maximum nodes. It never changes
 * governors, GPU settings, or refresh-rate settings. Fan ownership is managed separately.
 */
class SystemControlService : Service() {

    companion object {
        private const val TAG = "SystemControlService"
        // The old service's handback must finish before a replacement service acquires the fan.
        private val fanDispatcher = Executors.newSingleThreadExecutor { work ->
            Thread(work, "RetroControl-fan")
        }.asCoroutineDispatcher()
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        const val CHANNEL_ID = "fan_control"
        private const val NOTIFICATION_ID = 1
        private const val JOYSTICK_THERMAL_SAMPLE_INTERVAL_MS = 2_000L
        private const val MIN_FAN_LOOP_SLEEP_MS = 50L
        private const val MAX_FAN_LOOP_SLEEP_MS =
            FanRuntimePolicy.SCREEN_OFF_FULL_COOL_USB_INTERVAL_MS
        const val ACTION_UPDATE = "io.github.zhucebuliaomax.retrocontrol.UPDATE"
        const val ACTION_UPDATE_FAN = "io.github.zhucebuliaomax.retrocontrol.UPDATE_FAN"
        private const val ACTION_UPDATE_JOYSTICK = "io.github.zhucebuliaomax.retrocontrol.UPDATE_JOYSTICK"
        const val ACTION_SET_PROJECTION_INTENT =
            "io.github.zhucebuliaomax.retrocontrol.SET_PROJECTION_INTENT"
        private const val ACTION_PREVIEW_JOYSTICK_PROFILE =
            "io.github.zhucebuliaomax.retrocontrol.PREVIEW_JOYSTICK_PROFILE"
        private const val ACTION_STOP_JOYSTICK_PROFILE_PREVIEW =
            "io.github.zhucebuliaomax.retrocontrol.STOP_JOYSTICK_PROFILE_PREVIEW"
        private const val ACTION_PREVIEW_FAN_PROFILE =
            "io.github.zhucebuliaomax.retrocontrol.PREVIEW_FAN_PROFILE"
        private const val ACTION_STOP_FAN_PROFILE_PREVIEW =
            "io.github.zhucebuliaomax.retrocontrol.STOP_FAN_PROFILE_PREVIEW"
        const val EXTRA_PROJECTION_INTENT = "projection_intent"
        private const val EXTRA_JOYSTICK_PROFILE_ID = "joystick_profile_id"
        private const val EXTRA_FAN_PROFILE_ID = "fan_profile_id"
        @Volatile
        private var isRunning = false

        fun startOrUpdate(context: Context) {
            context.startForegroundService(
                Intent(context, SystemControlService::class.java).setAction(ACTION_UPDATE)
            )
        }

        fun updateFan(context: Context) {
            context.startForegroundService(
                Intent(context, SystemControlService::class.java).setAction(ACTION_UPDATE_FAN)
            )
        }

        fun ensureJoystickUpdated(context: Context) {
            if (isRunning) return
            context.startForegroundService(
                Intent(context, SystemControlService::class.java).setAction(ACTION_UPDATE_JOYSTICK)
            )
        }

        fun previewJoystickProfile(context: Context, profileId: String) {
            context.startForegroundService(
                Intent(context, SystemControlService::class.java)
                    .setAction(ACTION_PREVIEW_JOYSTICK_PROFILE)
                    .putExtra(EXTRA_JOYSTICK_PROFILE_ID, profileId)
            )
        }

        fun stopJoystickProfilePreview(context: Context) {
            context.startForegroundService(
                Intent(context, SystemControlService::class.java)
                    .setAction(ACTION_STOP_JOYSTICK_PROFILE_PREVIEW)
            )
        }

        fun previewFanProfile(context: Context, profileId: String) {
            context.startForegroundService(
                Intent(context, SystemControlService::class.java)
                    .setAction(ACTION_PREVIEW_FAN_PROFILE)
                    .putExtra(EXTRA_FAN_PROFILE_ID, profileId)
            )
        }

        fun stopFanProfilePreview(context: Context) {
            context.startForegroundService(
                Intent(context, SystemControlService::class.java)
                    .setAction(ACTION_STOP_FAN_PROFILE_PREVIEW)
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: SharedPreferences

    private val fanJournal by lazy { getSharedPreferences("fan_kernel_ownership", MODE_PRIVATE) }
    private var reconcilePreviousOwnership = true
    private var waitingForSensor = false
    private var fanJob: Job? = null
    private var foregroundAppMonitor: ForegroundAppMonitor? = null
    private var screenOffJob: Job? = null
    private var performanceJob: Job? = null
    private var buttonLayoutJob: Job? = null
    private var profileSwitchToast: Toast? = null
    private val overlayAdjustmentMutex = Mutex()
    private val fanLifecycleMutex = Mutex()
    private val tileSyncMutex = Mutex()
    private val fanLoopWakeSignal = Channel<Unit>(Channel.CONFLATED)
    private val screenOffWakeLockGuard = Any()
    private val screenOffWakeLock: PowerManager.WakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:ScreenOffSettle")
            .apply { setReferenceCounted(false) }
    }
    @Volatile
    private var overlay: TelemetryOverlay? = null
    private lateinit var joystickEffects: JoystickEffectEngine
    @Volatile
    private var foregroundNotificationStarted = false
    @Volatile
    private var lastPublishedNotificationSignature: String? = null
    @Volatile
    private var fanControlFaultCode: String? = null
    @Volatile
    private var fanControlReady = false
    private var screenReceiverRegistered = false
    private var chargingReceiverRegistered = false
    private var packageReceiverRegistered = false
    @Volatile
    private var lastChargingPowerConnected = false

    @Volatile
    private var lastBatteryCharging = false

    @Volatile
    private var lastBatteryFull = false

    @Volatile
    private var usbThermalSlowChargeEnabled = false

    @Volatile
    private var usbThermalSlowChargeOverride = false

    @Volatile
    private var lastAppliedSlowChargeState: Boolean? = null

    @Volatile
    private var ownershipVerifyRequested = false

    @Volatile
    private var foregroundPackageName: String? = null

    @Volatile
    private var fanConfig = FanControlConfig()

    @Volatile
    private var usbThermalControl = UsbThermalFanControl()

    @Volatile
    private var frequencyPolicies = emptyList<CpuFrequencyPolicy>()

    @Volatile
    private var activePerformanceProfile: PerformanceProfile? = null

    @Volatile
    private var joystickProfile: JoystickProfile? = null

    @Volatile
    private var lastJoystickTileSummary: List<Pair<String, String>> = emptyList()

    @Volatile
    private var previewJoystickProfileId: String? = null

    @Volatile
    private var previewFanProfileId: String? = null

    @Volatile
    private var applicationFanRevision = 0L

    @Volatile
    private var usbFanRevision = 0L

    @Volatile
    private var overlayEnabled = false

    @Volatile
    private var fanSuspendedForScreenOff = false

    @Volatile
    private var screenOffStartedAtMs: Long? = null

    @Volatile
    private var screenOffGeneration = 0L

    @Volatile
    private var performanceRequestInitialized = false

    @Volatile
    private var lastRequestedPerformanceProfileId: String? = null

    @Volatile
    private var buttonLayoutRequestInitialized = false

    @Volatile
    private var lastRequestedButtonLayoutProfile: ButtonLayoutProfile? = null

    private val tileSyncEchoTracker = TileSyncEchoTracker()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_OFF) {
                disableOverlayForScreenOff()
                beginScreenOffGracePeriod()
                joystickEffects.suspendForScreenOff()
                return
            }
            val keyguardLocked = getSystemService(KeyguardManager::class.java)
                ?.isKeyguardLocked == true
            if (shouldResumeRuntimeForScreenAction(action, keyguardLocked)) {
                resumeFanAfterUnlock()
                joystickEffects.resumeAfterScreenOn()
            }
        }
    }

    private val chargingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val actionName = intent?.action
            if (actionName != Intent.ACTION_BATTERY_CHANGED &&
                actionName != Intent.ACTION_POWER_CONNECTED &&
                actionName != Intent.ACTION_POWER_DISCONNECTED
            ) return
            val observedBattery = if (actionName == Intent.ACTION_BATTERY_CHANGED) {
                BatteryConnectionReader.fromIntent(intent)
            } else {
                BatteryConnectionReader.read(applicationContext)
            }
            val battery = observedBattery.copy(
                powerConnected = when (actionName) {
                    Intent.ACTION_POWER_CONNECTED -> true
                    Intent.ACTION_POWER_DISCONNECTED -> false
                    else -> observedBattery.powerConnected
                },
            )
            val powerChanged = lastChargingPowerConnected != battery.powerConnected
            val chargingChanged = lastBatteryCharging != battery.charging
            val batteryFullChanged = lastBatteryFull != battery.batteryFull
            lastChargingPowerConnected = battery.powerConnected
            lastBatteryCharging = battery.charging
            lastBatteryFull = battery.batteryFull
            if (powerChanged) {
                usbFanRevision++
                if (battery.powerConnected) {
                    ownershipVerifyRequested = true
                } else {
                    releaseUsbThermalSlowChargeOverride()
                }
            }
            if (powerChanged || batteryFullChanged) {
                wakeFanLoop()
            }
            if (powerChanged && fanSuspendedForScreenOff) {
                scope.launch(fanDispatcher) { reconcileScreenOffFanRuntime() }
            }
            joystickEffects.onBatteryLevelChanged(battery.level)
            if (powerChanged || chargingChanged) {
                ChargeSpeedQuickSettingsTile.requestRefresh(applicationContext)
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val pkg = intent?.data?.schemeSpecificPart?.takeIf(String::isNotBlank) ?: return
            PackageMetadataCache.shared.invalidate(pkg)
        }
    }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && isMirroredTilePreferenceKey(key) &&
            tileSyncEchoTracker.consumeIfMirrored(key, readMirroredPrefValue(key))
        ) {
            return@OnSharedPreferenceChangeListener
        }
        when (key) {
            Prefs.FAN_MODE,
            Prefs.FAN_CURVE_CATALOG,
            Prefs.FAN_CURVE_QUIET,
            Prefs.FAN_CURVE_NORMAL,
            Prefs.FAN_CURVE_PERFORMANCE,
            Prefs.FAN_CURVE_CUSTOM,
            Prefs.LEGACY_FAN_CURVE_CUSTOM -> loadFanPreferences()
            Prefs.PRESET_CATALOG,
            Prefs.SELECTED_PRESET,
            Prefs.SELECTED_GAME_PROFILE,
            Prefs.SELECTED_NON_GAME_PROFILE,
            Prefs.APP_PROFILE_CATALOG -> {
                val foreground = foregroundPackageName
                val appIsGame = PackageMetadataCache.shared.isGame(this, foreground)
                val snapshot = configSnapshot()
                if (foreground.isNullOrBlank()) {
                    loadFanPreferences(snapshot = snapshot, foregroundIsGame = appIsGame)
                } else {
                    syncFanToForegroundApp(
                        packageName = foreground,
                        snapshot = snapshot,
                        foregroundIsGame = appIsGame,
                    )
                }
                loadJoystickPreferences(snapshot = snapshot, foregroundIsGame = appIsGame)
                applyButtonLayout(snapshot = snapshot, foregroundIsGame = appIsGame)
                applyPerformanceProfile(foregroundIsGame = appIsGame)
                scope.launch {
                    tileSyncMutex.withLock { syncTilesToForegroundApp(foregroundIsGame = appIsGame) }
                }
            }
            Prefs.FAN_SELECTION_SOURCE,
            Prefs.FAN_SELECTION_CURVE,
            Prefs.FAN_TILE_ENABLED -> {
                loadFanPreferences()
                FanQuickSettingsTile.requestRefresh(applicationContext)
            }
            Prefs.USB_THERMAL_CONTROL_ENABLED,
            Prefs.USB_THERMAL_FAN_CURVE,
            Prefs.USB_THERMAL_FAN_CURVE_DEFAULT -> loadUsbThermalPreferences()
            Prefs.THERMAL_PROTECTION_DISABLED -> applyKernelThermalPreferences()
            Prefs.BUTTON_LAYOUT_PROFILE_CATALOG -> {
                applyButtonLayout(force = true)
                ButtonLayoutQuickSettingsTile.requestRefresh(applicationContext)
            }
            Prefs.BUTTON_LAYOUT_TILE_PROFILE -> {
                applyButtonLayout(force = true)
                ButtonLayoutQuickSettingsTile.requestRefresh(applicationContext)
            }
            Prefs.PERFORMANCE_PROFILE_CATALOG -> {
                applyPerformanceProfile(force = true)
                PerformanceQuickSettingsTile.requestRefresh(applicationContext)
            }
            Prefs.PERFORMANCE_TILE_PROFILE -> {
                applyPerformanceProfile(force = true)
                PerformanceQuickSettingsTile.requestRefresh(applicationContext)
            }
            Prefs.JOYSTICK_PROFILE_CATALOG -> {
                val catalog = loadJoystickPreferences()
                val summary = catalog.profiles.map { it.id to it.name }
                if (summary != lastJoystickTileSummary) {
                    lastJoystickTileSummary = summary
                    JoystickQuickSettingsTile.requestRefresh(applicationContext)
                }
            }
            Prefs.JOYSTICK_SELECTION_SOURCE,
            Prefs.JOYSTICK_SELECTION_PROFILE,
            Prefs.JOYSTICK_TILE_ENABLED -> {
                loadJoystickPreferences(force = true)
                JoystickQuickSettingsTile.requestRefresh(applicationContext)
            }
            Prefs.AMBILIGHT_TILE_ENABLED,
            Prefs.AMBILIGHT_BRIGHTNESS -> {
                scope.launch {
                    loadJoystickPreferences()
                    AmbilightQuickSettingsTile.requestRefresh(applicationContext)
                }
            }
            Prefs.AMBILIGHT_LEFT_STICK_LAYOUT -> joystickEffects.setAmbilightLeftStickLayout(
                AmbilightPreferences.leftStickLayout(prefs)
            )
            Prefs.SLOW_CHARGING_ENABLED -> applyChargeSpeed(force = true)
            Prefs.USB_THERMAL_SLOW_CHARGE_ENABLED -> loadUsbThermalSlowChargePreference()
            Prefs.OVERLAY_ENABLED -> {
                loadOverlayPreference()
                applyOverlayState()
                OverlayTileService.requestRefresh(applicationContext)
            }
        }
        if (key == Prefs.FAN_MODE) FanQuickSettingsTile.requestRefresh(applicationContext)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        if (
            AmbilightPreferences.isEnabled(prefs) &&
            !MediaProjectionActivity.isCaptureSessionPending()
        ) {
            AmbilightPreferences.setEnabled(prefs, false)
        }
        joystickEffects = JoystickEffectEngine(applicationContext, scope)
        createNotificationChannel()
        loadFanPreferences()
        loadOverlayPreference()
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        isRunning = true
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        screenReceiverRegistered = true
        val initialBattery = BatteryConnectionReader.read(this)
        lastChargingPowerConnected = initialBattery.powerConnected
        lastBatteryCharging = initialBattery.charging
        lastBatteryFull = initialBattery.batteryFull
        ContextCompat.registerReceiver(
            this,
            chargingReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        chargingReceiverRegistered = true
        ContextCompat.registerReceiver(
            this,
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        packageReceiverRegistered = true
        foregroundAppMonitor = ForegroundAppMonitor(
            scope = scope,
            ignoredPackages = setOf(packageName, SYSTEM_UI_PACKAGE),
            onForegroundChanged = ::handleForegroundAppChanged,
        )

        startOrdinaryForeground()
        loadUsbThermalPreferences()
        loadUsbThermalSlowChargePreference()
        lastJoystickTileSummary = loadJoystickPreferences().profiles.map { it.id to it.name }
        applyButtonLayout(force = true)
        applyPerformanceProfile(force = true)
        val interactive = getSystemService(PowerManager::class.java).isInteractive
        if (interactive) {
            foregroundAppMonitor?.startOrResume()
            startFanLoop()
        } else {
            fanSuspendedForScreenOff = true
            screenOffStartedAtMs = android.os.SystemClock.elapsedRealtime()
            joystickEffects.suspendForScreenOff()
            if (lastChargingPowerConnected) startFanLoop()
        }
        applyKernelThermalPreferences()
        applyOverlayState()
        FanQuickSettingsTile.requestRefresh(applicationContext)
        JoystickQuickSettingsTile.requestRefresh(applicationContext)
        AmbilightQuickSettingsTile.requestRefresh(applicationContext)
        PerformanceQuickSettingsTile.requestRefresh(applicationContext)
        ButtonLayoutQuickSettingsTile.requestRefresh(applicationContext)
        OverlayTileService.requestRefresh(applicationContext)
        ChargeSpeedQuickSettingsTile.requestRefresh(applicationContext)
        applyChargeSpeed(force = true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE -> {
                applyKernelThermalPreferences(onlyIfNeeded = true)
                loadFanPreferences()
                loadUsbThermalSlowChargePreference()
                loadJoystickPreferences(force = true)
                applyButtonLayout(force = true)
                applyPerformanceProfile(force = true)
                applyChargeSpeed(force = true)
            }
            ACTION_UPDATE_FAN -> {
                applyKernelThermalPreferences(onlyIfNeeded = true)
                loadFanPreferences()
            }
            ACTION_UPDATE_JOYSTICK -> {
                loadJoystickPreferences(force = false)
            }
            ACTION_SET_PROJECTION_INTENT -> {
                val token = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_INTENT)
                }
                if (token != null && AmbilightPreferences.isEnabled(prefs)) {
                    promoteForMediaProjection()
                    joystickEffects.setMediaProjectionIntent(token)
                    loadJoystickPreferences(force = true)
                } else if (token == null) {
                    AmbilightPreferences.setEnabled(prefs, false)
                }
                MediaProjectionActivity.markProjectionGrantConsumed()
            }
            ACTION_PREVIEW_JOYSTICK_PROFILE -> {
                previewJoystickProfileId = intent.getStringExtra(EXTRA_JOYSTICK_PROFILE_ID)
                loadJoystickPreferences(force = true)
            }
            ACTION_STOP_JOYSTICK_PROFILE_PREVIEW -> {
                previewJoystickProfileId = null
                loadJoystickPreferences(force = true)
            }
            ACTION_PREVIEW_FAN_PROFILE -> {
                previewFanProfileId = intent.getStringExtra(EXTRA_FAN_PROFILE_ID)
                loadFanPreferences()
            }
            ACTION_STOP_FAN_PROFILE_PREVIEW -> {
                previewFanProfileId = null
                loadFanPreferences()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver)
            screenReceiverRegistered = false
        }
        if (chargingReceiverRegistered) {
            unregisterReceiver(chargingReceiver)
            chargingReceiverRegistered = false
        }
        if (packageReceiverRegistered) {
            unregisterReceiver(packageReceiver)
            packageReceiverRegistered = false
        }
        screenOffJob?.cancel()
        releaseScreenOffWakeLock()
        foregroundAppMonitor?.destroy()
        foregroundAppMonitor = null
        fanJob?.cancel()
        performanceJob?.cancel()
        buttonLayoutJob?.cancel()
        profileSwitchToast?.cancel()
        profileSwitchToast = null
        overlay?.hide()
        overlay = null
        joystickEffects.destroy()
        val restoreSlowChargeOnDestroy = usbThermalSlowChargeOverride
        usbThermalSlowChargeOverride = false
        val userSlowCharging = ChargeSpeedPreferences.isSlowChargingEnabled(prefs)
        scope.cancel()
        CoroutineScope(fanDispatcher).launch {
            if (restoreSlowChargeOnDestroy) {
                ChargeSpeedController.setSlowChargingEnabled(userSlowCharging)
                    .onFailure { error -> Log.e(TAG, "Unable to restore charging speed", error) }
            }
            val result = KernelFanThermalController.restore(fanJournal)
            if (result is KernelFanThermalController.ApplyResult.Fault) {
                Log.e(TAG, "Fan handback failed: ${result.code}")
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun configSnapshot(
        policies: List<CpuFrequencyPolicy> = frequencyPolicies,
    ): ControlConfigSnapshot = ControlConfigRepository.shared.snapshot(prefs, policies)

    private fun loadFanPreferences(
        snapshot: ControlConfigSnapshot? = null,
        foregroundIsGame: Boolean? = null,
    ) {
        val currentPackage = foregroundPackageName
        val resolvedSnapshot = snapshot ?: configSnapshot()
        val isGame = foregroundIsGame ?: PackageMetadataCache.shared.isGame(this, currentPackage)
        val resolved = FanSelectionPreferences.resolveEffectiveConfig(
            prefs = prefs,
            snapshot = resolvedSnapshot,
            foregroundPackageName = currentPackage,
            foregroundIsGame = isGame,
        )
        fanConfig = previewFanProfileId
            ?.takeIf { resolved.catalog.profile(it) != null }
            ?.let { resolved.copy(activeProfileId = it) }
            ?: resolved
        applicationFanRevision++
        wakeFanLoop()
        requestControlNotificationUpdate()
    }

    private fun loadUsbThermalPreferences() {
        usbThermalControl = UsbThermalFanCurvePreferences.load(prefs)
        usbFanRevision++
        if (!usbThermalControl.enabled) {
            releaseUsbThermalSlowChargeOverride()
        }
        wakeFanLoop()
    }

    private fun loadUsbThermalSlowChargePreference() {
        usbThermalSlowChargeEnabled = ChargeSpeedPreferences.isUsbThermalSlowChargeEnabled(prefs)
        if (!usbThermalSlowChargeEnabled) {
            releaseUsbThermalSlowChargeOverride()
        }
        wakeFanLoop()
    }

    private fun releaseUsbThermalSlowChargeOverride() {
        if (!usbThermalSlowChargeOverride) return
        usbThermalSlowChargeOverride = false
        applyChargeSpeed()
    }

    private fun loadJoystickPreferences(
        force: Boolean = false,
        snapshot: ControlConfigSnapshot? = null,
        foregroundIsGame: Boolean? = null,
    ): io.github.zhucebuliaomax.retrocontrol.data.JoystickProfileCatalog {
        joystickEffects.setAmbilightLeftStickLayout(
            AmbilightPreferences.leftStickLayout(prefs)
        )
        val currentPackage = foregroundPackageName
        val resolvedSnapshot = snapshot ?: configSnapshot()
        val catalog = resolvedSnapshot.joystickCatalog
        val isGame = foregroundIsGame ?: PackageMetadataCache.shared.isGame(this, currentPackage)
        joystickProfile = AmbilightPreferences.takeIf {
            it.isEnabled(prefs) && joystickEffects.hasMediaProjectionIntent
        }?.profile(prefs)
            ?: previewJoystickProfileId?.let(catalog::profile)
            ?: JoystickProfilePreferences.resolveEffectiveProfile(
                prefs = prefs,
                snapshot = resolvedSnapshot,
                foregroundPackageName = currentPackage,
                foregroundIsGame = isGame,
            )
        joystickEffects.apply(joystickProfile, force = force)
        wakeFanLoop()
        requestControlNotificationUpdate()
        return catalog
    }

    private fun loadOverlayPreference() {
        overlayEnabled = prefs.getBoolean(
            Prefs.OVERLAY_ENABLED,
            BundledDefaultConfig.settingBoolean("overlayEnabled"),
        )
    }

    private fun applyChargeSpeed(force: Boolean = false) {
        val effectiveSlowCharging = FanRuntimePolicy.effectiveSlowChargingEnabled(
            userSlowChargingEnabled = ChargeSpeedPreferences.isSlowChargingEnabled(prefs),
            usbThermalSlowChargeOverride = usbThermalSlowChargeOverride,
        )
        if (!force && lastAppliedSlowChargeState == effectiveSlowCharging) return
        scope.launch {
            ChargeSpeedController.setSlowChargingEnabled(effectiveSlowCharging)
                .onSuccess { applied ->
                    lastAppliedSlowChargeState = applied
                }
                .onFailure { error ->
                    lastAppliedSlowChargeState = null
                    Log.e(TAG, "Unable to apply charging speed", error)
                }
            ChargeSpeedQuickSettingsTile.requestRefresh(applicationContext)
        }
    }

    private fun applyKernelThermalPreferences(onlyIfNeeded: Boolean = false) {
        scope.launch(fanDispatcher) {
            if (waitingForSensor || (onlyIfNeeded && fanControlReady)) return@launch
            if (acquireFan() && fanSuspendedForScreenOff) reconcileScreenOffFanRuntime()
        }
    }

    private fun acquireFan(): Boolean {
        fanControlReady = false
        if (reconcilePreviousOwnership) {
            val restored = KernelFanThermalController.restore(fanJournal)
            if (restored is KernelFanThermalController.ApplyResult.Fault) {
                reportFanControlFault(restored.code)
                return false
            }
            reconcilePreviousOwnership = false
        }
        val result = KernelFanThermalController.apply(
            prefs, fanJournal, prefs.getBoolean(
                Prefs.THERMAL_PROTECTION_DISABLED,
                BundledDefaultConfig.settingBoolean("thermalProtectionDisabled"),
            ),
        )
        if (result is KernelFanThermalController.ApplyResult.Fault) {
            reconcilePreviousOwnership = true
            reportFanControlFault(result.code)
            return false
        }
        fanControlReady = true
        applicationFanRevision++
        usbFanRevision++
        clearFanControlFault()
        wakeFanLoop()
        return true
    }

    private fun applyButtonLayout(
        force: Boolean = false,
        snapshot: ControlConfigSnapshot? = null,
        foregroundIsGame: Boolean? = null,
    ) {
        buttonLayoutJob?.cancel()
        buttonLayoutJob = scope.launch {
            val currentPackage = foregroundPackageName
            val resolvedSnapshot = snapshot ?: configSnapshot()
            val isGame = foregroundIsGame ?: PackageMetadataCache.shared.isGame(
                this@SystemControlService,
                currentPackage,
            )
            val target = ButtonLayoutProfilePreferences.resolveEffectiveProfile(
                prefs = prefs,
                snapshot = resolvedSnapshot,
                foregroundPackageName = currentPackage,
                foregroundIsGame = isGame,
            )
            if (target == null) {
                buttonLayoutRequestInitialized = true
                lastRequestedButtonLayoutProfile = null
                requestControlNotificationUpdate()
                return@launch
            }
            if (
                !force && buttonLayoutRequestInitialized &&
                target == lastRequestedButtonLayoutProfile
            ) {
                return@launch
            }
            GamepadController.applyProfile(target)
                .onSuccess { state ->
                    buttonLayoutRequestInitialized = true
                    lastRequestedButtonLayoutProfile = target
                    requestControlNotificationUpdate()
                    Log.i(TAG, "Applied button layout profile ${target.id}: $state")
                }
                .onFailure { error ->
                    buttonLayoutRequestInitialized = false
                    Log.e(TAG, "Unable to apply button layout profile ${target.id}", error)
                }
        }
    }

    private fun applyPerformanceProfile(
        force: Boolean = false,
        foregroundIsGame: Boolean? = null,
    ) {
        performanceJob?.cancel()
        performanceJob = scope.launch {
            val policies = CpuFrequencyController.detectPolicies()
            frequencyPolicies = policies
            if (policies.isEmpty()) {
                activePerformanceProfile = null
                requestControlNotificationUpdate()
                Log.w(TAG, "CPU frequency policies are unavailable")
                return@launch
            }
            val currentPackage = foregroundPackageName
            val snapshot = configSnapshot(policies)
            val profileConfig = snapshot.performanceConfig
            val presetConfig = snapshot.presetConfig
            val appProfiles = snapshot.appProfiles
            val appIsGame = foregroundIsGame ?: PackageMetadataCache.shared.isGame(
                this@SystemControlService,
                currentPackage,
            )
            val appTargetId = PerformanceProfileResolver.resolveTargetProfileId(
                profileConfig = profileConfig,
                presetConfig = presetConfig,
                appProfile = currentPackage?.let(appProfiles::get),
                appIsGame = appIsGame,
            )
            val targetId = if (currentPackage != null) appTargetId
            else PerformanceTilePreferences.selectedProfileId(prefs, profileConfig) ?: appTargetId
            val previouslyApplied = prefs.getString(
                Prefs.LAST_APPLIED_PERFORMANCE_PROFILE,
                null,
            )
            val target = if (targetId == null) {
                if (previouslyApplied == null) {
                    performanceRequestInitialized = true
                    lastRequestedPerformanceProfileId = null
                    activePerformanceProfile = null
                    requestControlNotificationUpdate()
                    return@launch
                }
                profileConfig.stockProfile
            } else {
                profileConfig.profile(targetId)
            } ?: return@launch

            if (
                !force && performanceRequestInitialized &&
                targetId == lastRequestedPerformanceProfileId
            ) {
                activePerformanceProfile = target
                wakeFanLoop()
                requestControlNotificationUpdate()
                return@launch
            }

            CpuFrequencyController.applyProfile(target, policies)
                .onSuccess { result ->
                    if (!result.verificationPassed) {
                        performanceRequestInitialized = false
                        return@onSuccess
                    }
                    performanceRequestInitialized = true
                    lastRequestedPerformanceProfileId = targetId
                    activePerformanceProfile = target
                    wakeFanLoop()
                    requestControlNotificationUpdate()
                    prefs.edit {
                        if (targetId == null) {
                            remove(Prefs.LAST_APPLIED_PERFORMANCE_PROFILE)
                        } else {
                            putString(Prefs.LAST_APPLIED_PERFORMANCE_PROFILE, targetId)
                        }
                    }
                }
                .onFailure { error ->
                    performanceRequestInitialized = false
                    Log.e(TAG, "Unable to apply performance profile ${target.id}", error)
                }
        }
    }

    private suspend fun handleForegroundAppChanged(foreground: String?) {
        if (fanSuspendedForScreenOff) return
        if (foreground == foregroundPackageName) return
        foregroundPackageName = foreground
        prefs.edit { putString(Prefs.CURRENT_FOREGROUND_APP, foreground) }
        val appIsGame = PackageMetadataCache.shared.isGame(this, foreground)
        val policies = CpuFrequencyController.detectPolicies()
        frequencyPolicies = policies
        val snapshot = configSnapshot(policies)
        if (foreground.isNullOrBlank()) {
            loadFanPreferences(snapshot = snapshot, foregroundIsGame = appIsGame)
        } else {
            syncFanToForegroundApp(
                packageName = foreground,
                snapshot = snapshot,
                foregroundIsGame = appIsGame,
            )
        }
        loadJoystickPreferences(snapshot = snapshot, foregroundIsGame = appIsGame)
        applyButtonLayout(snapshot = snapshot, foregroundIsGame = appIsGame)
        applyPerformanceProfile(foregroundIsGame = appIsGame)
        val syncedTiles = tileSyncMutex.withLock {
            syncTilesToForegroundApp(snapshot = snapshot, foregroundIsGame = appIsGame)
        }
        showProfileSwitchToast(
            packageName = foreground,
            snapshot = snapshot,
            foregroundIsGame = appIsGame,
        )
        Log.i(
            TAG,
            "Foreground changed: package=$foreground, " +
                "mode=${foregroundAppMonitor?.activeMode ?: ForegroundAppMonitor.Mode.IDLE}, " +
                "fan=${fanConfig.activeProfile?.id ?: "off"}, " +
                "joystick=${joystickProfile?.id ?: "off"}, " +
                "buttons=${syncedTiles?.buttonLayoutId ?: "unmanaged"}, " +
                "performance=${syncedTiles?.performanceProfileId ?: "unmanaged"}",
        )
    }

    private fun syncFanToForegroundApp(
        packageName: String,
        snapshot: ControlConfigSnapshot? = null,
        foregroundIsGame: Boolean? = null,
    ) {
        val resolvedSnapshot = snapshot ?: configSnapshot()
        val isGame = foregroundIsGame ?: PackageMetadataCache.shared.isGame(this, packageName)
        val resolved = FanSelectionPreferences.syncToForegroundApp(
            prefs = prefs,
            snapshot = resolvedSnapshot,
            foregroundPackageName = packageName,
            foregroundIsGame = isGame,
            onBeforeWrite = ::recordMirroredPreferenceWrite,
        )
        fanConfig = previewFanProfileId
            ?.takeIf { resolved.catalog.profile(it) != null }
            ?.let { resolved.copy(activeProfileId = it) }
            ?: resolved
        applicationFanRevision++
        wakeFanLoop()
        requestControlNotificationUpdate()
        FanQuickSettingsTile.requestRefresh(applicationContext)
    }

    private fun syncTilesToForegroundApp(
        snapshot: ControlConfigSnapshot? = null,
        foregroundIsGame: Boolean? = null,
    ): SyncedTileTargets? {
        val packageName = foregroundPackageName ?: return null
        val appIsGame = foregroundIsGame ?: PackageMetadataCache.shared.isGame(this, packageName)
        val resolvedSnapshot = snapshot ?: run {
            val policies = CpuFrequencyController.detectPolicies()
            frequencyPolicies = policies
            configSnapshot(policies)
        }
        val joystick = JoystickProfilePreferences.resolveEffectiveProfile(
            prefs = prefs,
            snapshot = resolvedSnapshot,
            foregroundPackageName = packageName,
            foregroundIsGame = appIsGame,
        )
        if (JoystickSelectionPreferences.load(prefs, resolvedSnapshot.joystickCatalog).enabled) {
            joystick?.let { profile ->
                val sourceChanged = recordMirroredPreferenceWrite(
                    Prefs.JOYSTICK_SELECTION_SOURCE,
                    "DIRECT",
                )
                val profileChanged = recordMirroredPreferenceWrite(
                    Prefs.JOYSTICK_SELECTION_PROFILE,
                    profile.id,
                )
                val enabledChanged = recordMirroredPreferenceWrite(
                    Prefs.JOYSTICK_TILE_ENABLED,
                    true,
                )
                if (sourceChanged || profileChanged || enabledChanged) {
                    JoystickSelectionPreferences.selectDirectProfile(prefs, profile.id)
                }
            }
            JoystickQuickSettingsTile.requestRefresh(applicationContext)
        }

        val button = ButtonLayoutProfilePreferences.resolveEffectiveProfile(
            prefs = prefs,
            snapshot = resolvedSnapshot,
            foregroundPackageName = packageName,
            foregroundIsGame = appIsGame,
        )
        if (recordMirroredPreferenceWrite(Prefs.BUTTON_LAYOUT_TILE_PROFILE, button?.id)) {
            if (button == null) ButtonLayoutTilePreferences.clearSelection(prefs)
            else ButtonLayoutTilePreferences.select(prefs, button.id)
        }
        ButtonLayoutQuickSettingsTile.requestRefresh(applicationContext)

        val performanceId = PerformanceProfileResolver.resolveTargetProfileId(
            profileConfig = resolvedSnapshot.performanceConfig,
            presetConfig = resolvedSnapshot.presetConfig,
            appProfile = resolvedSnapshot.appProfiles[packageName],
            appIsGame = appIsGame,
        )
        if (recordMirroredPreferenceWrite(Prefs.PERFORMANCE_TILE_PROFILE, performanceId)) {
            if (performanceId == null) PerformanceTilePreferences.clearSelection(prefs)
            else PerformanceTilePreferences.select(prefs, performanceId)
        }
        PerformanceQuickSettingsTile.requestRefresh(applicationContext)
        return SyncedTileTargets(
            buttonLayoutId = button?.id,
            performanceProfileId = performanceId,
        )
    }

    private fun recordMirroredPreferenceWrite(key: String, newValue: Any?): Boolean =
        tileSyncEchoTracker.recordMirrorWrite(
            key = key,
            previousValue = readMirroredPrefValue(key),
            newValue = newValue,
        )

    private fun readMirroredPrefValue(key: String): Any? {
        if (!prefs.contains(key)) return null
        return when (key) {
            Prefs.FAN_TILE_ENABLED,
            Prefs.JOYSTICK_TILE_ENABLED -> prefs.getBoolean(key, false)
            else -> prefs.getString(key, null)
        }
    }

    private fun isMirroredTilePreferenceKey(key: String): Boolean = when (key) {
        Prefs.FAN_MODE,
        Prefs.FAN_SELECTION_SOURCE,
        Prefs.FAN_SELECTION_CURVE,
        Prefs.FAN_TILE_ENABLED,
        Prefs.BUTTON_LAYOUT_TILE_PROFILE,
        Prefs.PERFORMANCE_TILE_PROFILE,
        Prefs.JOYSTICK_SELECTION_SOURCE,
        Prefs.JOYSTICK_SELECTION_PROFILE,
        Prefs.JOYSTICK_TILE_ENABLED -> true
        else -> false
    }

    private fun promoteForMediaProjection() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        }
    }

    /** Ordinary fan/RGB operation must not claim MediaProjection before consent. */
    private fun startOrdinaryForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        foregroundNotificationStarted = true
        lastPublishedNotificationSignature = notificationSignature()
    }

    private fun wakeFanLoop() {
        fanLoopWakeSignal.trySend(Unit)
    }

    private fun startFanLoop() {
        fanJob?.cancel()
        fanJob = scope.launch(fanDispatcher) {
            val powerManager = getSystemService(PowerManager::class.java)
            val appHealth = FanSensorHealth()
            val usbHealth = FanSensorHealth()
            val appResponse = FanResponseController()
            val usbResponse = FanResponseController.forUsbThermal()
            var appliedAppRevision = Long.MIN_VALUE
            var appliedUsbRevision = Long.MIN_VALUE
            var activeSource = ActiveFanSource.NONE
            var thermal = ThermalSnapshot()
            var lastAppSampleMs = 0L
            var lastAppResponseMs = 0L
            var lastUsbSampleMs = 0L
            var lastUsbResponseMs = 0L
            var lastJoystickThermalSampleMs = 0L
            var lastOwnershipCheckMs = android.os.SystemClock.elapsedRealtime()
            var belowApplicationStart = false
            var belowUsbStart = false
            var appOutputPercent: Double? = null
            var usbOutputPercent: Double? = null
            var fanPercent = 0
            var currentFrequencies = emptyMap<Int, Int>()
            var lastFrequencyReadMs = 0L

            while (isActive) {
                fanLoopWakeSignal.tryReceive()
                val now = android.os.SystemClock.elapsedRealtime()
                if (!fanSuspendedForScreenOff && !powerManager.isInteractive) {
                    val observedAt = screenOffStartedAtMs
                    if (observedAt == null) {
                        beginScreenOffGracePeriod(now)
                    } else if (FanRuntimePolicy.screenOffGraceElapsed(observedAt, now)) {
                        val generation = screenOffGeneration
                        scope.launch(fanDispatcher) { settleScreenOffRuntime(generation) }
                        withTimeoutOrNull(300L) { fanLoopWakeSignal.receive() }
                        continue
                    }
                }
                val presentationSamplingEnabled =
                    FanRuntimePolicy.shouldSamplePresentation(fanSuspendedForScreenOff)
                val overlayVisible = overlay?.isVisible == true
                val frequencySamplingEnabled = FanRuntimePolicy.shouldSampleFrequency(
                    applicationSuspendedForScreenOff = fanSuspendedForScreenOff,
                    overlayVisible = overlayVisible,
                )
                if (!frequencySamplingEnabled) {
                    lastFrequencyReadMs = 0L
                }
                if (frequencySamplingEnabled && now - lastFrequencyReadMs >= 500L) {
                    currentFrequencies = CpuFrequencyController.readCurrentFrequencies(
                        frequencyPolicies.flatMap { it.cpuIds }
                    )
                    lastFrequencyReadMs = now
                }

                if (frequencySamplingEnabled) {
                    val performanceProfile = activePerformanceProfile
                    TelemetryRepository.updateFrequency(
                        policies = frequencyPolicies,
                        currentFrequenciesKhz = currentFrequencies,
                        targetMaxFrequenciesKhz = performanceProfile?.maxFrequencies.orEmpty(),
                        adjustEnabled = performanceProfile != null && frequencyPolicies.isNotEmpty(),
                        activeProfileName = performanceProfile
                            ?.displayName(this@SystemControlService)
                            .orEmpty(),
                    )
                }

                val profile = fanConfig.activeProfile
                val usbControl = usbThermalControl
                val sources = FanRuntimePolicy.resolveActiveSources(
                    applicationCurveEnabled = profile != null,
                    applicationSuspendedForScreenOff = fanSuspendedForScreenOff,
                    usbCurveEnabled = usbControl.enabled,
                    externalPowerConnected = lastChargingPowerConnected,
                )
                val selectedSource = sources.toSource()
                if (waitingForSensor) {
                    val available = when {
                        sources.applicationActive && sources.usbActive -> {
                            val probe = ThermalSensorReader.read()
                            probe.controlTempC > 0 && probe.usb != null
                        }
                        sources.applicationActive -> ThermalSensorReader.read().controlTempC > 0
                        sources.usbActive -> ThermalSensorReader.readUsb().usb != null
                        else -> true
                    }
                    if (!available && reconcilePreviousOwnership) {
                        val restored = KernelFanThermalController.restore(fanJournal)
                        reconcilePreviousOwnership = restored is KernelFanThermalController.ApplyResult.Fault
                        if (restored is KernelFanThermalController.ApplyResult.Fault) reportFanControlFault(restored.code)
                    }
                    if (!available || !acquireFan()) {
                        ThermalSensorReader.invalidateDiscovery()
                        withTimeoutOrNull(FanRuntimePolicy.USB_SAMPLE_INTERVAL_MS) {
                            fanLoopWakeSignal.receive()
                        }
                        continue
                    }
                    waitingForSensor = false
                    appliedAppRevision = Long.MIN_VALUE
                    appliedUsbRevision = Long.MIN_VALUE
                    lastOwnershipCheckMs = now
                }
                if (!fanControlReady) {
                    if (
                        joystickEffects.requiresThermalSampling &&
                        now - lastJoystickThermalSampleMs >= JOYSTICK_THERMAL_SAMPLE_INTERVAL_MS
                    ) {
                        joystickEffects.onThermalSnapshot(ThermalSensorReader.read())
                        lastJoystickThermalSampleMs = now
                    }
                    val notReadySleepMs = if (joystickEffects.requiresThermalSampling) {
                        (lastJoystickThermalSampleMs + JOYSTICK_THERMAL_SAMPLE_INTERVAL_MS -
                            android.os.SystemClock.elapsedRealtime())
                            .coerceIn(MIN_FAN_LOOP_SLEEP_MS, JOYSTICK_THERMAL_SAMPLE_INTERVAL_MS)
                    } else {
                        1_000L
                    }
                    withTimeoutOrNull(notReadySleepMs) { fanLoopWakeSignal.receive() }
                    continue
                }

                if (sources.anyActive && (
                        ownershipVerifyRequested ||
                            now - lastOwnershipCheckMs >= FanRuntimePolicy.OWNERSHIP_VERIFY_INTERVAL_MS
                        )
                ) {
                    ownershipVerifyRequested = false
                    lastOwnershipCheckMs = now
                    val disableProtection = prefs.getBoolean(
                        Prefs.THERMAL_PROTECTION_DISABLED,
                        BundledDefaultConfig.settingBoolean("thermalProtectionDisabled"),
                    )
                    if (!KernelFanThermalController.verifyOwnership(disableProtection)) {
                        Log.w(TAG, "Kernel pwm-fan ownership drifted; re-acquiring")
                        if (!acquireFan()) {
                            withTimeoutOrNull(300L) { fanLoopWakeSignal.receive() }
                            continue
                        }
                    }
                }

                val sourceChanged = selectedSource != activeSource
                if (sourceChanged) Log.i(TAG, "Fan source: $selectedSource")

                var sharedFullThermal: ThermalSnapshot? = null
                var arbiterNeedsWrite = false
                var resetCoolingStateBeforeWrite = sourceChanged
                var handedBack = false

                // 1. Application (CPU/GPU) curve path
                if (!sources.applicationActive) {
                    appHealth.reset()
                    if (appOutputPercent != null || belowApplicationStart) {
                        appOutputPercent = null
                        belowApplicationStart = false
                        appliedAppRevision = Long.MIN_VALUE
                        arbiterNeedsWrite = true
                    }
                } else {
                    val appPoints = profile?.points.orEmpty()
                    val appConfigChanged =
                        applicationFanRevision != appliedAppRevision || appOutputPercent == null
                    val appInterval = FanRuntimePolicy.applicationSampleIntervalMs(
                        overlayVisible = overlayVisible,
                        belowApplicationStart = belowApplicationStart,
                    )
                    val appSampleDue = appConfigChanged || now - lastAppSampleMs >= appInterval
                    if (appSampleDue) {
                        val full = ThermalSensorReader.read()
                        sharedFullThermal = full
                        thermal = full
                        val controlTemp = full.controlTempC
                        val recovered = appHealth.missing
                        if (!appHealth.observe(controlTemp, now)) {
                            lastAppSampleMs = now
                            belowApplicationStart = false
                            ThermalSensorReader.invalidateDiscovery()
                            reportFanControlFault("FC-E13")
                            if (appHealth.shouldHandBack(now)) {
                                handedBack = true
                            }
                        } else {
                            appOutputPercent = if (appConfigChanged || recovered) {
                                resetCoolingStateBeforeWrite = resetCoolingStateBeforeWrite || appConfigChanged
                                appResponse.resetImmediate(
                                    controlTemp,
                                    curvePercent(appPoints, controlTemp),
                                    now,
                                )
                            } else {
                                appResponse.update(controlTemp, now, appPoints)
                            }
                            belowApplicationStart = FanRuntimePolicy.isSafelyBelowStart(
                                controlTemp,
                                appPoints.minByOrNull { it.tempC }?.tempC,
                            )
                            lastAppSampleMs = now
                            lastAppResponseMs = now
                            appliedAppRevision = applicationFanRevision
                            arbiterNeedsWrite = true
                        }
                    } else if (
                        !appHealth.missing &&
                        appResponse.isRamping(now) &&
                        now - lastAppResponseMs >= FanRuntimePolicy.responseIntervalMs(overlayVisible)
                    ) {
                        appOutputPercent = appResponse.currentLevel(now)
                        lastAppResponseMs = now
                        arbiterNeedsWrite = true
                    }
                }

                // 2. USB thermal curve path (runs independently whenever enabled & charging)
                if (!handedBack) {
                    if (!sources.usbActive) {
                        usbHealth.reset()
                        releaseUsbThermalSlowChargeOverride()
                        if (usbOutputPercent != null || belowUsbStart) {
                            usbOutputPercent = null
                            belowUsbStart = false
                            appliedUsbRevision = Long.MIN_VALUE
                            arbiterNeedsWrite = true
                        }
                    } else {
                        val usbPoints = usbControl.profile.points
                        val usbConfigChanged =
                            usbFanRevision != appliedUsbRevision || usbOutputPercent == null
                        val usbInterval = FanRuntimePolicy.usbSampleIntervalMs(
                            screenOffSettled = fanSuspendedForScreenOff,
                            batteryFull = lastBatteryFull,
                            belowUsbStart = belowUsbStart,
                        )
                        val usbSampleDue = usbConfigChanged || now - lastUsbSampleMs >= usbInterval
                        if (usbSampleDue) {
                            val usbSnapshot = sharedFullThermal ?: ThermalSensorReader.readUsb()
                            if (!sources.applicationActive) {
                                thermal = usbSnapshot
                            }
                            val usbTemp = usbSnapshot.usb?.tempC ?: 0.0
                            val recovered = usbHealth.missing
                            if (!usbHealth.observe(usbTemp, now)) {
                                lastUsbSampleMs = now
                                belowUsbStart = false
                                ThermalSensorReader.invalidateDiscovery()
                                reportFanControlFault("FC-E13")
                                if (usbHealth.shouldHandBack(now)) {
                                    handedBack = true
                                }
                            } else {
                                val nextSlowChargeOverride = FanRuntimePolicy.resolveUsbSlowChargeOverride(
                                    featureEnabled = usbControl.enabled && usbThermalSlowChargeEnabled,
                                    externalPowerConnected = lastChargingPowerConnected,
                                    usbTempC = usbTemp,
                                    currentlyOverridden = usbThermalSlowChargeOverride,
                                )
                                if (nextSlowChargeOverride != usbThermalSlowChargeOverride) {
                                    usbThermalSlowChargeOverride = nextSlowChargeOverride
                                    Log.i(
                                        TAG,
                                        "USB thermal slow-charge override: $nextSlowChargeOverride (usb=${"%.1f".format(usbTemp)}°C)",
                                    )
                                    applyChargeSpeed()
                                }
                                usbOutputPercent = if (usbConfigChanged || recovered) {
                                    resetCoolingStateBeforeWrite = resetCoolingStateBeforeWrite || usbConfigChanged
                                    usbResponse.resetImmediate(
                                        usbTemp,
                                        curvePercent(usbPoints, usbTemp),
                                        now,
                                    )
                                } else {
                                    usbResponse.update(usbTemp, now, usbPoints)
                                }
                                belowUsbStart = FanRuntimePolicy.isSafelyBelowStart(
                                    usbTemp,
                                    usbPoints.minByOrNull { it.tempC }?.tempC,
                                )
                                lastUsbSampleMs = now
                                lastUsbResponseMs = now
                                appliedUsbRevision = usbFanRevision
                                arbiterNeedsWrite = true
                            }
                        } else if (
                            !usbHealth.missing &&
                            usbResponse.isRamping(now) &&
                            now - lastUsbResponseMs >= FanRuntimePolicy.responseIntervalMs(overlayVisible)
                        ) {
                            usbOutputPercent = usbResponse.currentLevel(now)
                            lastUsbResponseMs = now
                            arbiterNeedsWrite = true
                        }
                    }
                }

                if (handedBack) {
                    fanControlReady = false
                    waitingForSensor = true
                    reconcilePreviousOwnership = true
                    val restored = KernelFanThermalController.restore(fanJournal)
                    if (restored is KernelFanThermalController.ApplyResult.Fault) {
                        reportFanControlFault(restored.code)
                    }
                    withTimeoutOrNull(FanRuntimePolicy.NORMAL_SAMPLE_INTERVAL_MS) {
                        fanLoopWakeSignal.receive()
                    }
                    continue
                }

                if (joystickEffects.requiresThermalSampling) {
                    val joystickThermal = sharedFullThermal ?: if (
                        now - lastJoystickThermalSampleMs >= JOYSTICK_THERMAL_SAMPLE_INTERVAL_MS
                    ) {
                        ThermalSensorReader.read()
                    } else {
                        null
                    }
                    if (joystickThermal != null) {
                        joystickEffects.onThermalSnapshot(joystickThermal)
                        lastJoystickThermalSampleMs = now
                    }
                }

                // 3. Combined output arbitration: max(application, usb)
                val outputToApply: Double? = if (!sources.anyActive) {
                    if (sourceChanged || arbiterNeedsWrite) {
                        thermal = ThermalSnapshot()
                        0.0
                    } else {
                        null
                    }
                } else if (arbiterNeedsWrite || sourceChanged) {
                    FanRuntimePolicy.combineOutputs(appOutputPercent, usbOutputPercent)
                } else {
                    null
                }

                if (outputToApply != null) {
                    val write = if (resetCoolingStateBeforeWrite) {
                        FanController.switchCurveAndWritePercent(outputToApply).also { switched ->
                            if (!switched.coolingStateReset) {
                                Log.w(TAG, "Unable to reset stale pwm-fan cooling state")
                            }
                        }.writeResult
                    } else {
                        FanController.writePercent(outputToApply)
                    }
                    when (write) {
                        is FanController.WriteResult.Success -> {
                            fanPercent = write.percent
                            if (!appHealth.missing && !usbHealth.missing) {
                                clearFanControlFault()
                            }
                        }
                        is FanController.WriteResult.Fault -> reportFanControlFault(write.code)
                    }
                }

                val profileName = profile?.displayName(this@SystemControlService).orEmpty()
                val profilePoints = profile?.points.orEmpty()
                TelemetryRepository.updateThermal(
                    thermal = thermal,
                    fanPercent = fanPercent,
                    fanAdjustEnabled = sources.applicationActive && thermal.controlTempC > 0.0,
                    activeCurveName = profileName,
                    activeCurvePoints = profilePoints,
                )
                activeSource = selectedSource

                val afterWorkNow = android.os.SystemClock.elapsedRealtime()
                var nextWakeDelayMs = MAX_FAN_LOOP_SLEEP_MS
                val screenOffStart = screenOffStartedAtMs
                if (!fanSuspendedForScreenOff && screenOffStart != null) {
                    val graceRemaining = (
                        screenOffStart + FanRuntimePolicy.SCREEN_OFF_SETTLE_DELAY_MS - afterWorkNow
                        ).coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                    nextWakeDelayMs = minOf(nextWakeDelayMs, minOf(graceRemaining, 300L))
                }
                if (presentationSamplingEnabled && overlayVisible) {
                    val freqRemaining = (lastFrequencyReadMs + 500L - afterWorkNow)
                        .coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                    nextWakeDelayMs = minOf(nextWakeDelayMs, freqRemaining)
                }
                if (sources.applicationActive) {
                    if (applicationFanRevision != appliedAppRevision || appOutputPercent == null) {
                        nextWakeDelayMs = minOf(nextWakeDelayMs, MIN_FAN_LOOP_SLEEP_MS)
                    } else {
                        val appInterval = FanRuntimePolicy.applicationSampleIntervalMs(
                            overlayVisible = overlayVisible,
                            belowApplicationStart = belowApplicationStart,
                        )
                        val appSampleRemaining = (lastAppSampleMs + appInterval - afterWorkNow)
                            .coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                        nextWakeDelayMs = minOf(nextWakeDelayMs, appSampleRemaining)
                        if (!appHealth.missing && appResponse.isRamping(afterWorkNow)) {
                            val responseInterval = FanRuntimePolicy.responseIntervalMs(overlayVisible)
                            val appRampRemaining = (lastAppResponseMs + responseInterval - afterWorkNow)
                                .coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                            nextWakeDelayMs = minOf(nextWakeDelayMs, appRampRemaining)
                        }
                    }
                }
                if (sources.usbActive) {
                    if (usbFanRevision != appliedUsbRevision || usbOutputPercent == null) {
                        nextWakeDelayMs = minOf(nextWakeDelayMs, MIN_FAN_LOOP_SLEEP_MS)
                    } else {
                        val usbInterval = FanRuntimePolicy.usbSampleIntervalMs(
                            screenOffSettled = fanSuspendedForScreenOff,
                            batteryFull = lastBatteryFull,
                            belowUsbStart = belowUsbStart,
                        )
                        val usbSampleRemaining = (lastUsbSampleMs + usbInterval - afterWorkNow)
                            .coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                        nextWakeDelayMs = minOf(nextWakeDelayMs, usbSampleRemaining)
                        if (!usbHealth.missing && usbResponse.isRamping(afterWorkNow)) {
                            val responseInterval = FanRuntimePolicy.responseIntervalMs(overlayVisible)
                            val usbRampRemaining = (lastUsbResponseMs + responseInterval - afterWorkNow)
                                .coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                            nextWakeDelayMs = minOf(nextWakeDelayMs, usbRampRemaining)
                        }
                    }
                }
                if (joystickEffects.requiresThermalSampling) {
                    val joystickRemaining = (
                        lastJoystickThermalSampleMs + JOYSTICK_THERMAL_SAMPLE_INTERVAL_MS - afterWorkNow
                        ).coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                    nextWakeDelayMs = minOf(nextWakeDelayMs, joystickRemaining)
                }
                if (sources.anyActive) {
                    if (ownershipVerifyRequested) {
                        nextWakeDelayMs = minOf(nextWakeDelayMs, MIN_FAN_LOOP_SLEEP_MS)
                    } else {
                        val ownershipRemaining = (
                            lastOwnershipCheckMs + FanRuntimePolicy.OWNERSHIP_VERIFY_INTERVAL_MS - afterWorkNow
                            ).coerceAtLeast(MIN_FAN_LOOP_SLEEP_MS)
                        nextWakeDelayMs = minOf(nextWakeDelayMs, ownershipRemaining)
                    }
                }
                val sleepMs = nextWakeDelayMs.coerceIn(MIN_FAN_LOOP_SLEEP_MS, MAX_FAN_LOOP_SLEEP_MS)
                withTimeoutOrNull(sleepMs) { fanLoopWakeSignal.receive() }
            }
        }
    }

    private fun curvePercent(
        points: List<io.github.zhucebuliaomax.retrocontrol.data.FanCurvePoint>,
        tempC: Double,
    ): Double {
        return FanCurveSerializer.interpolate(tempC, points)
    }

    private fun applyOverlayState() {
        if (!getSystemService(PowerManager::class.java).isInteractive) {
            disableOverlayForScreenOff()
            return
        }
        if (overlayEnabled && android.provider.Settings.canDrawOverlays(this)) {
            if (overlay == null) {
                overlay = TelemetryOverlay(
                    context = applicationContext,
                    onAdjustFan = ::adjustActiveCurve,
                    onAdjustFrequency = ::adjustActiveFrequency,
                )
            }
            overlay?.show()
            wakeFanLoop()
        } else {
            overlay?.hide()
            overlay = null
            wakeFanLoop()
        }
    }

    private fun adjustActiveCurve(deltaPercent: Int) {
        scope.launch {
            overlayAdjustmentMutex.withLock {
                val profile = fanConfig.activeProfile
                val controlTemp = TelemetryRepository.state.value.thermal.controlTempC
                if (profile == null || controlTemp <= 0.0) return@withLock
                runCatching {
                    val appName = foregroundAppName() ?: return@runCatching
                    val targetId = if (profile.customName != appName) {
                        val cloned = FanCurvePreferences.add(
                            prefs = prefs,
                            name = appName,
                            templatePoints = profile.points,
                        )
                        val clonedId = cloned.catalog.profiles.last().id
                        bindFanCurveToForegroundApp(clonedId, cloned)
                        clonedId
                    } else {
                        profile.id
                    }
                    val updated = FanCurvePreferences.adjustAroundTemperature(
                        prefs = prefs,
                        profileId = targetId,
                        tempC = controlTemp,
                        deltaPercent = deltaPercent,
                    )
                    fanConfig = updated.copy(activeProfileId = targetId)
                    applicationFanRevision++
                    wakeFanLoop()
                    requestControlNotificationUpdate()
                }.onFailure { error ->
                    Log.e(TAG, "Unable to adjust the overlay fan curve", error)
                }
            }
        }
    }

    private fun adjustActiveFrequency(policyId: Int, direction: Int) {
        scope.launch {
            overlayAdjustmentMutex.withLock {
                val policies = frequencyPolicies
                val policy = policies.firstOrNull { it.id == policyId } ?: return@withLock
                val steps = policy.supportedFrequencies
                if (steps.size < 2 || direction == 0) return@withLock
                val currentProfile = activePerformanceProfile ?: return@withLock
                runCatching {
                    val appName = foregroundAppName() ?: return@runCatching
                    val target = if (
                        (!currentProfile.isEditable || currentProfile.customName != appName)
                    ) {
                        val (config, id) = PerformanceProfilePreferences.addFromTemplate(
                            prefs = prefs,
                            policies = policies,
                            name = appName,
                            maxFrequencies = currentProfile.maxFrequencies,
                        ) ?: return@runCatching
                        bindPerformanceProfileToForegroundApp(
                            id,
                            config.profiles.map { it.id }.toSet(),
                        )
                        config.profile(id) ?: return@runCatching
                    } else {
                        currentProfile
                    }
                    val currentTarget = target.maxFrequencies[policyId]
                        ?: policy.currentMaxFrequency
                    val index = steps.indices.minByOrNull { stepIndex ->
                        abs(steps[stepIndex].toLong() - currentTarget.toLong())
                    } ?: return@runCatching
                    val nextIndex = (index + direction.sign()).coerceIn(steps.indices)
                    if (nextIndex == index) return@runCatching
                    val updatedConfig = PerformanceProfilePreferences.update(
                        prefs = prefs,
                        policies = policies,
                        profileId = target.id,
                        name = target.customName.orEmpty(),
                        maxFrequencies = target.maxFrequencies + (policyId to steps[nextIndex]),
                    )
                    activePerformanceProfile = updatedConfig.profile(target.id)
                    applyPerformanceProfile(force = true)
                }.onFailure { error ->
                    Log.e(TAG, "Unable to adjust the overlay frequency profile", error)
                }
            }
        }
    }

    private fun bindFanCurveToForegroundApp(
        profileId: String,
        config: FanControlConfig,
    ) {
        val packageName = foregroundPackageName ?: return
        val snapshot = configSnapshot()
        val fanIds = config.catalog.profiles.mapTo(mutableSetOf()) { it.id }
        AppProfilePreferences.setFanCurve(
            prefs = prefs,
            packageName = packageName,
            fanCurveId = profileId,
            availablePresetIds = snapshot.presetIds,
            availableFanCurveIds = fanIds,
            availableJoystickProfileIds = snapshot.joystickIds,
            availablePerformanceProfileIds = snapshot.performanceIds,
            availableButtonLayoutProfileIds = snapshot.buttonLayoutIds,
        )
        FanSelectionPreferences.selectFollowPreset(prefs)
    }

    private fun bindPerformanceProfileToForegroundApp(
        profileId: String,
        performanceIds: Set<String>,
    ) {
        val packageName = foregroundPackageName ?: return
        val snapshot = configSnapshot()
        AppProfilePreferences.setPerformanceProfile(
            prefs = prefs,
            packageName = packageName,
            performanceProfileId = profileId,
            availablePresetIds = snapshot.presetIds,
            availableFanCurveIds = snapshot.fanIds,
            availableJoystickProfileIds = snapshot.joystickIds,
            availablePerformanceProfileIds = performanceIds,
            availableButtonLayoutProfileIds = snapshot.buttonLayoutIds,
        )
        PerformanceTilePreferences.clearSelection(prefs)
    }

    private fun foregroundAppName(): String? {
        val packageName = foregroundPackageName ?: return null
        return PackageMetadataCache.shared.label(this, packageName)
            ?.trim()
            ?.take(40)
            ?.ifBlank { null }
    }

    private fun Int.sign(): Int = if (this < 0) -1 else 1

    private fun beginScreenOffGracePeriod(
        nowMs: Long = android.os.SystemClock.elapsedRealtime(),
    ) {
        screenOffJob?.cancel()
        screenOffStartedAtMs = nowMs
        val generation = ++screenOffGeneration
        acquireScreenOffWakeLock(FanRuntimePolicy.SCREEN_OFF_SETTLE_DELAY_MS + 5_000L)
        screenOffJob = scope.launch(fanDispatcher) {
            delay(FanRuntimePolicy.SCREEN_OFF_SETTLE_DELAY_MS)
            settleScreenOffRuntime(generation)
        }
        wakeFanLoop()
    }

    private fun resumeFanAfterUnlock() {
        val hadPendingScreenOff = screenOffStartedAtMs != null || screenOffJob != null
        screenOffJob?.cancel()
        screenOffJob = null
        screenOffStartedAtMs = null
        screenOffGeneration++
        releaseScreenOffWakeLock()
        scope.launch(fanDispatcher) {
            fanLifecycleMutex.withLock {
                val wasSuspended = fanSuspendedForScreenOff
                if (wasSuspended || hadPendingScreenOff) {
                    ownershipVerifyRequested = true
                }
                fanSuspendedForScreenOff = false
                if (wasSuspended || foregroundAppMonitor?.activeMode == ForegroundAppMonitor.Mode.IDLE) {
                    foregroundAppMonitor?.startOrResume()
                }
                if (fanJob?.isActive != true) startFanLoop() else wakeFanLoop()
            }
        }
    }

    private suspend fun settleScreenOffRuntime(expectedGeneration: Long) {
        try {
            fanLifecycleMutex.withLock {
                if (expectedGeneration != screenOffGeneration || screenOffStartedAtMs == null) {
                    return@withLock
                }
                if (!fanSuspendedForScreenOff) {
                    fanSuspendedForScreenOff = true
                    foregroundAppMonitor?.pause()
                    clearFrequencyTelemetryForScreenOff()
                }
                reconcileScreenOffFanRuntimeLocked()
                wakeFanLoop()
            }
        } finally {
            if (expectedGeneration == screenOffGeneration) {
                releaseScreenOffWakeLock()
            }
        }
    }

    private suspend fun reconcileScreenOffFanRuntime() {
        val holdWakeLock = !lastChargingPowerConnected
        if (holdWakeLock) acquireScreenOffWakeLock(5_000L)
        try {
            fanLifecycleMutex.withLock {
                if (!fanSuspendedForScreenOff) return@withLock
                reconcileScreenOffFanRuntimeLocked()
            }
        } finally {
            if (holdWakeLock && screenOffJob?.isActive != true) {
                releaseScreenOffWakeLock()
            }
        }
    }

    private fun acquireScreenOffWakeLock(timeoutMs: Long) {
        synchronized(screenOffWakeLockGuard) {
            runCatching { screenOffWakeLock.acquire(timeoutMs) }
                .onFailure { error -> Log.w(TAG, "Unable to acquire screen-off wake lock", error) }
        }
    }

    private fun releaseScreenOffWakeLock() {
        synchronized(screenOffWakeLockGuard) {
            runCatching {
                if (screenOffWakeLock.isHeld) screenOffWakeLock.release()
            }.onFailure { error -> Log.w(TAG, "Unable to release screen-off wake lock", error) }
        }
    }

    private suspend fun reconcileScreenOffFanRuntimeLocked() {
        if (FanRuntimePolicy.shouldSuspendAllSampling(
                screenOffSettled = true,
                externalPowerConnected = lastChargingPowerConnected,
            )
        ) {
            fanJob?.cancelAndJoin()
            fanJob = null
            if (!fanControlReady) return
            val stop = FanController.stopAndResetCoolingState()
            if (!stop.physicalOutputStopped) {
                reportFanControlFault("FC-E12")
            }
            if (!stop.coolingStateReset) {
                reportFanControlFault("FC-E07")
            }
            TelemetryRepository.updateThermal(
                thermal = ThermalSnapshot(),
                fanPercent = if (stop.physicalOutputStopped) 0 else TelemetryRepository.state.value.fanPercent,
                fanAdjustEnabled = false,
                activeCurveName = fanConfig.activeProfile
                    ?.displayName(this@SystemControlService)
                    .orEmpty(),
                activeCurvePoints = fanConfig.activeProfile?.points.orEmpty(),
            )
        } else if (fanJob?.isActive != true) {
            startFanLoop()
        }
    }

    private fun clearFrequencyTelemetryForScreenOff() {
        val profile = activePerformanceProfile
        TelemetryRepository.updateFrequency(
            policies = frequencyPolicies,
            currentFrequenciesKhz = emptyMap(),
            targetMaxFrequenciesKhz = profile?.maxFrequencies.orEmpty(),
            adjustEnabled = false,
            activeProfileName = profile?.displayName(this).orEmpty(),
        )
    }

    private fun disableOverlayForScreenOff() {
        overlayEnabled = false
        overlay?.hide()
        overlay = null
        wakeFanLoop()
        if (prefs.getBoolean(Prefs.OVERLAY_ENABLED, false)) {
            prefs.edit { putBoolean(Prefs.OVERLAY_ENABLED, false) }
        }
        OverlayTileService.requestRefresh(applicationContext)
    }

    private fun createNotificationChannel() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
        )
    }

    private fun showProfileSwitchToast(
        packageName: String?,
        snapshot: ControlConfigSnapshot? = null,
        foregroundIsGame: Boolean? = null,
    ) {
        if (packageName.isNullOrBlank()) return
        if (!prefs.getBoolean(
                Prefs.PROFILE_SWITCH_TOASTS_ENABLED,
                BundledDefaultConfig.settingBoolean("profileSwitchToastsEnabled"),
            )
        ) return

        val resolvedSnapshot = snapshot ?: configSnapshot(CpuFrequencyController.detectPolicies())
        val appProfile = resolvedSnapshot.appProfiles[packageName]
        val metadata = PackageMetadataCache.shared.getOrLoad(this, packageName)
        val appIsGame = foregroundIsGame ?: metadata.isGame
        val effectivePreset = AppProfilePreferences.effectivePreset(
            appProfile,
            resolvedSnapshot.presetConfig,
            appIsGame,
        )
        val notificationEnabled = appProfile?.notificationEnabled
            ?: effectivePreset.notificationEnabled
        if (!notificationEnabled) return

        val appName = metadata.label
        scope.launch(Dispatchers.Main) {
            profileSwitchToast?.cancel()
            profileSwitchToast = Toast.makeText(
                applicationContext,
                getString(R.string.profile_switch_toast_message, appName),
                Toast.LENGTH_SHORT,
            ).also(Toast::show)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val faultCode = fanControlFaultCode
        val title: String
        val content: String
        if (faultCode != null) {
            title = getString(R.string.fan_control_fault_title)
            content = faultCode
        } else {
            title = getString(R.string.app_name)
            content = getString(
                R.string.notification_control_summary,
                fanConfig.activeProfile?.displayName(this) ?: getString(R.string.fan_mode_off),
                joystickProfile?.name ?: getString(R.string.profile_control_off),
                lastRequestedButtonLayoutProfile?.name
                    ?: getString(R.string.button_layout_unmanaged),
                activePerformanceProfile?.displayName(this)
                    ?: getString(R.string.performance_unmanaged),
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_fan)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun requestControlNotificationUpdate() {
        if (!foregroundNotificationStarted) return
        val signature = notificationSignature()
        if (signature == lastPublishedNotificationSignature) return
        updateNotification()
        lastPublishedNotificationSignature = signature
    }

    private fun notificationSignature(): String = buildString {
        append(fanControlFaultCode.orEmpty())
        append('\u0000')
        append(fanConfig.activeProfile?.displayName(this@SystemControlService).orEmpty())
        append('\u0000')
        append(joystickProfile?.name.orEmpty())
        append('\u0000')
        append(lastRequestedButtonLayoutProfile?.name.orEmpty())
        append('\u0000')
        append(activePerformanceProfile?.displayName(this@SystemControlService).orEmpty())
    }

    private fun reportFanControlFault(code: String) {
        if (fanControlFaultCode == code) return
        fanControlFaultCode = code
        Log.e(TAG, "Fan control fault: $code")
        requestControlNotificationUpdate()
    }

    private fun clearFanControlFault() {
        if (fanControlFaultCode == null) return
        fanControlFaultCode = null
        requestControlNotificationUpdate()
    }
}

private data class SyncedTileTargets(
    val buttonLayoutId: String?,
    val performanceProfileId: String?,
)

internal fun shouldResumeRuntimeForScreenAction(
    action: String?,
    keyguardLocked: Boolean,
): Boolean = when (action) {
    Intent.ACTION_USER_PRESENT -> true
    Intent.ACTION_SCREEN_ON -> !keyguardLocked
    else -> false
}

/**
 * Suppresses SharedPreferences change-listener self-echoes produced when the service mirrors
 * foreground-app selections into Quick Settings tile preference keys across threads, while
 * allowing real user tile interactions (or concurrent external writes) through immediately.
 */
internal class TileSyncEchoTracker {
    private data class PendingMirror(
        val latestValue: Any?,
        val remainingCallbacks: Int,
    )

    private val lock = Any()
    private val pending = mutableMapOf<String, PendingMirror>()

    /**
     * Records an upcoming mirror write if [previousValue] != [newValue].
     * Returns true when the preference actually needs to be written.
     */
    fun recordMirrorWrite(key: String, previousValue: Any?, newValue: Any?): Boolean {
        if (previousValue == newValue) return false
        synchronized(lock) {
            val existing = pending[key]
            pending[key] = PendingMirror(
                latestValue = newValue,
                remainingCallbacks = (existing?.remainingCallbacks ?: 0) + 1,
            )
        }
        return true
    }

    /**
     * Returns true when a change callback for [key] matches the latest pending mirror write and
     * should be suppressed. If an external writer changed the key to a different value, clears
     * stale mirror state and returns false so the external change is applied.
     */
    fun consumeIfMirrored(key: String, currentValue: Any?): Boolean = synchronized(lock) {
        val entry = pending[key] ?: return false
        if (entry.latestValue != currentValue) {
            pending.remove(key)
            return false
        }
        if (entry.remainingCallbacks <= 1) {
            pending.remove(key)
        } else {
            pending[key] = entry.copy(remainingCallbacks = entry.remainingCallbacks - 1)
        }
        true
    }

    fun clear() {
        synchronized(lock) {
            pending.clear()
        }
    }
}
