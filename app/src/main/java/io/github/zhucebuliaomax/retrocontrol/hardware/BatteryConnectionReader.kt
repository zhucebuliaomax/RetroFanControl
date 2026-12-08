package io.github.zhucebuliaomax.retrocontrol.hardware

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

data class BatteryConnectionState(
    val powerConnected: Boolean,
    val charging: Boolean,
    val level: Int,
    val batteryFull: Boolean = false,
)

object BatteryConnectionReader {
    fun read(context: Context): BatteryConnectionState =
        fromIntent(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))

    fun fromIntent(intent: Intent?): BatteryConnectionState {
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = intent?.getIntExtra(
            BatteryManager.EXTRA_STATUS,
            BatteryManager.BATTERY_STATUS_UNKNOWN,
        ) ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return fromExtras(plugged = plugged, status = status, level = level, scale = scale)
    }

    internal fun fromExtras(
        plugged: Int,
        status: Int,
        level: Int,
        scale: Int,
    ): BatteryConnectionState {
        val percentage = if (level >= 0 && scale > 0) {
            ((level.toLong() * 100L) / scale.toLong()).coerceIn(0L, 100L).toInt()
        } else {
            0
        }
        return BatteryConnectionState(
            powerConnected = plugged != 0,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING,
            level = percentage,
            batteryFull = status == BatteryManager.BATTERY_STATUS_FULL ||
                (plugged != 0 && percentage >= 100 && status != BatteryManager.BATTERY_STATUS_CHARGING),
        )
    }
}
