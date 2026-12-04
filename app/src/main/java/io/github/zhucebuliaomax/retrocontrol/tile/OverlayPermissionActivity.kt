package io.github.zhucebuliaomax.retrocontrol.tile

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.service.SystemControlService

/**
 * Visible launch trampoline for overlay permission. TileService cannot safely
 * launch the old settings Intent directly on Android 14 and newer.
 */
class OverlayPermissionActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        finishPermissionFlow()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Settings.canDrawOverlays(this)) {
            enableOverlayAndFinish()
            return
        }
        permissionLauncher.launch(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:$packageName".toUri(),
            )
        )
    }

    private fun finishPermissionFlow() {
        if (Settings.canDrawOverlays(this)) {
            enableOverlayAndFinish()
        } else {
            getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE).edit {
                putBoolean(Prefs.OVERLAY_ENABLED, false)
            }
            OverlayTileService.requestRefresh(this)
            finish()
        }
    }

    private fun enableOverlayAndFinish() {
        getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE).edit {
            putBoolean(Prefs.OVERLAY_ENABLED, true)
        }
        SystemControlService.startOrUpdate(this)
        OverlayTileService.requestRefresh(this)
        finish()
    }
}
