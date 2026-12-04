package io.github.zhucebuliaomax.retrocontrol.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.zhucebuliaomax.retrocontrol.RootAccessManager
import io.github.zhucebuliaomax.retrocontrol.data.ChargeSpeedPreferences
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.hardware.ChargeSpeedController
import io.github.zhucebuliaomax.retrocontrol.tile.ChargeSpeedQuickSettingsTile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Restores the selected charging speed when external power is connected. */
class ChargingPowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_POWER_CONNECTED &&
            intent.action != Intent.ACTION_POWER_DISCONNECTED
        ) return

        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        val connected = intent.action == Intent.ACTION_POWER_CONNECTED
        ChargeSpeedQuickSettingsTile.requestRefresh(appContext)

        val pendingResult = goAsync()
        RootAccessManager.ensureRoot { granted ->
            if (!granted) {
                Log.w(TAG, "Root unavailable while handling power connection change")
                pendingResult.finish()
                return@ensureRoot
            }
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                if (connected) {
                    ChargeSpeedController.setSlowChargingEnabled(
                        ChargeSpeedPreferences.isSlowChargingEnabled(prefs),
                    ).onFailure { Log.e(TAG, "Unable to restore charging speed", it) }
                }
                ChargeSpeedQuickSettingsTile.requestRefresh(appContext)
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ChargingPowerReceiver"
    }
}
