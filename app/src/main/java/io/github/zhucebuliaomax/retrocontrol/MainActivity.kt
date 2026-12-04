package io.github.zhucebuliaomax.retrocontrol

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.zhucebuliaomax.retrocontrol.data.Prefs
import io.github.zhucebuliaomax.retrocontrol.service.SystemControlService
import io.github.zhucebuliaomax.retrocontrol.theme.RetroControlTheme
import io.github.zhucebuliaomax.retrocontrol.ui.DashboardScreen
import io.github.zhucebuliaomax.retrocontrol.ui.markNotificationPermissionRequested

class MainActivity : ComponentActivity() {
    private var notificationPermissionResultCount by mutableIntStateOf(0)

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        notificationPermissionResultCount++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val prefs = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        if (!prefs.contains(Prefs.PROFILE_SWITCH_TOASTS_ENABLED)) {
            prefs.edit { putBoolean(Prefs.PROFILE_SWITCH_TOASTS_ENABLED, false) }
        }
        val startOnAccess = !prefs.getBoolean(Prefs.FIRST_LAUNCH_ACCESS_SHOWN, false)
        if (startOnAccess) {
            prefs.edit { putBoolean(Prefs.FIRST_LAUNCH_ACCESS_SHOWN, true) }
        }
        var showRootNotice by mutableStateOf(
            !prefs.getBoolean(Prefs.ROOT_NOTICE_ACKNOWLEDGED, false)
        )
        setContent {
            RetroControlTheme {
                DashboardScreen(
                    startOnAccess = startOnAccess,
                    notificationPermissionResultCount = notificationPermissionResultCount,
                    onProfileSwitchToastsEnabled = ::onProfileSwitchToastsEnabled,
                    onRefreshRoot = { requestRoot(forceRefresh = true) },
                )
                if (showRootNotice) {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.root_permission)) },
                        text = { Text(stringResource(R.string.root_notice_message)) },
                        confirmButton = {
                            Button(
                                onClick = {
                                    prefs.edit {
                                        putBoolean(Prefs.ROOT_NOTICE_ACKNOWLEDGED, true)
                                    }
                                    showRootNotice = false
                                    requestRoot(forceRefresh = true)
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(stringResource(R.string.confirm))
                            }
                        },
                    )
                }
            }
        }
        if (!showRootNotice) {
            requestRoot(forceRefresh = false)
        }
    }

    private fun requestRoot(forceRefresh: Boolean) {
        RootAccessManager.ensureRoot(forceRefresh = forceRefresh) { granted ->
            if (granted) SystemControlService.startOrUpdate(applicationContext)
        }
    }

    private fun onProfileSwitchToastsEnabled(enabled: Boolean) {
        if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return

        markNotificationPermissionRequested()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
