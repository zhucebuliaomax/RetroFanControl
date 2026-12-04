package io.github.zhucebuliaomax.retrocontrol.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import io.github.zhucebuliaomax.retrocontrol.RootAccessManager
import io.github.zhucebuliaomax.retrocontrol.data.FanCurvePreferences
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.data.ChargeSpeedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.BundledDefaultConfig
import io.github.zhucebuliaomax.retrocontrol.hardware.ChargeSpeedController
import io.github.zhucebuliaomax.retrocontrol.tile.FanQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.OverlayTileService
import io.github.zhucebuliaomax.retrocontrol.tile.ButtonLayoutQuickSettingsTile
import io.github.zhucebuliaomax.retrocontrol.tile.ChargeSpeedQuickSettingsTile
import com.topjohnwu.superuser.Shell

/**
 * Restores hardware profiles after boot only when the user opted in.
 * The overlay is always left off after a reboot.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)

        // Overlay visibility is intentionally never restored across a reboot.
        prefs.edit { putBoolean(Prefs.OVERLAY_ENABLED, false) }
        OverlayTileService.requestRefresh(appContext)
        ButtonLayoutQuickSettingsTile.requestRefresh(appContext)

        val restoreSlowCharging = ChargeSpeedPreferences.isSlowChargingEnabled(prefs)
        ChargeSpeedQuickSettingsTile.requestRefresh(appContext)

        val autoStartEnabled = prefs.getBoolean(
            Prefs.AUTO_START_ENABLED,
            BundledDefaultConfig.settingBoolean("autoStartEnabled"),
        )

        if (!autoStartEnabled && !restoreSlowCharging) {
            FanCurvePreferences.select(prefs, null)
            FanQuickSettingsTile.requestRefresh(appContext)
            Log.i(TAG, "Boot detected — automatic start is disabled")
            pendingResult.finish()
            return
        }

        Log.i(TAG, "Boot detected — preparing automatic control-service start")
        RootAccessManager.ensureRoot { granted ->
            Shell.EXECUTOR.execute {
                if (granted && restoreSlowCharging) {
                    ChargeSpeedController.setSlowChargingEnabled(true)
                        .onFailure { error ->
                            Log.e(TAG, "Unable to restore slow charging after boot", error)
                        }
                }

                val shouldStartControlService = autoStartEnabled
                val started = !shouldStartControlService || granted && runCatching {
                    SystemControlService.startOrUpdate(appContext)
                }.onFailure { error ->
                    Log.e(TAG, "Unable to start fan control after boot", error)
                }.isSuccess

                if (!started) {
                    FanCurvePreferences.select(prefs, null)
                    if (!granted) Log.w(TAG, "Root access unavailable after boot")
                }
                FanQuickSettingsTile.requestRefresh(appContext)
                OverlayTileService.requestRefresh(appContext)
                ButtonLayoutQuickSettingsTile.requestRefresh(appContext)
                ChargeSpeedQuickSettingsTile.requestRefresh(appContext)
                pendingResult.finish()
            }
        }
    }
}
