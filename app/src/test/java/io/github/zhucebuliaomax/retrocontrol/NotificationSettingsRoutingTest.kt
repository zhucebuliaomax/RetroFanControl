package io.github.zhucebuliaomax.retrocontrol

import io.github.zhucebuliaomax.retrocontrol.ui.NotificationPermissionAction
import io.github.zhucebuliaomax.retrocontrol.ui.resolveNotificationSettingsAction
import io.github.zhucebuliaomax.retrocontrol.ui.resolveNotificationTapAction
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationSettingsRoutingTest {
    @Test
    fun api33Plus_notGranted_firstTap_requestsRuntimePermission() {
        for (sdkInt in listOf(33, 37)) {
            assertEquals(
                NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = false,
                    shouldShowRationale = false,
                    appNotificationsEnabled = false,
                    canResolveChannelSettings = true,
                ),
            )
        }
    }

    @Test
    fun api33Plus_notGranted_previouslyRequestedWithRationale_requestsRuntimePermission() {
        for (sdkInt in listOf(33, 37)) {
            assertEquals(
                NotificationPermissionAction.REQUEST_RUNTIME_PERMISSION,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = true,
                    shouldShowRationale = true,
                    appNotificationsEnabled = false,
                    canResolveChannelSettings = true,
                ),
            )
        }
    }

    @Test
    fun api33Plus_notGranted_permanentlyDenied_opensAppSettings() {
        for (sdkInt in listOf(33, 37)) {
            assertEquals(
                NotificationPermissionAction.OPEN_APP_SETTINGS,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = true,
                    shouldShowRationale = false,
                    appNotificationsEnabled = false,
                    canResolveChannelSettings = true,
                ),
            )
            assertEquals(
                NotificationPermissionAction.OPEN_APP_SETTINGS,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = true,
                    shouldShowRationale = false,
                    appNotificationsEnabled = true,
                    canResolveChannelSettings = true,
                ),
            )
        }
    }

    @Test
    fun appLevelNotificationsDisabled_alwaysOpensAppSettingsNeverChannelSettings() {
        assertEquals(
            NotificationPermissionAction.OPEN_APP_SETTINGS,
            resolveNotificationSettingsAction(
                appNotificationsEnabled = false,
                canResolveChannelSettings = true,
            ),
        )
        assertEquals(
            NotificationPermissionAction.OPEN_APP_SETTINGS,
            resolveNotificationSettingsAction(
                appNotificationsEnabled = false,
                canResolveChannelSettings = false,
            ),
        )
        assertEquals(
            NotificationPermissionAction.OPEN_APP_SETTINGS,
            resolveNotificationTapAction(
                sdkInt = 37,
                runtimePermissionGranted = true,
                permissionPreviouslyRequested = true,
                shouldShowRationale = false,
                appNotificationsEnabled = false,
                canResolveChannelSettings = true,
            ),
        )
    }

    @Test
    fun appLevelNotificationsEnabled_channelResolvable_opensChannelSettings() {
        assertEquals(
            NotificationPermissionAction.OPEN_CHANNEL_SETTINGS,
            resolveNotificationSettingsAction(
                appNotificationsEnabled = true,
                canResolveChannelSettings = true,
            ),
        )
        assertEquals(
            NotificationPermissionAction.OPEN_CHANNEL_SETTINGS,
            resolveNotificationTapAction(
                sdkInt = 37,
                runtimePermissionGranted = true,
                permissionPreviouslyRequested = true,
                shouldShowRationale = false,
                appNotificationsEnabled = true,
                canResolveChannelSettings = true,
            ),
        )
    }

    @Test
    fun appLevelNotificationsEnabled_channelNotResolvable_fallsBackToAppSettings() {
        assertEquals(
            NotificationPermissionAction.OPEN_APP_SETTINGS,
            resolveNotificationSettingsAction(
                appNotificationsEnabled = true,
                canResolveChannelSettings = false,
            ),
        )
        assertEquals(
            NotificationPermissionAction.OPEN_APP_SETTINGS,
            resolveNotificationTapAction(
                sdkInt = 37,
                runtimePermissionGranted = true,
                permissionPreviouslyRequested = true,
                shouldShowRationale = false,
                appNotificationsEnabled = true,
                canResolveChannelSettings = false,
            ),
        )
    }

    @Test
    fun apiBelow33_neverRequestsRuntimePermission_routesByAppLevelState() {
        for (sdkInt in listOf(26, 32)) {
            assertEquals(
                NotificationPermissionAction.OPEN_APP_SETTINGS,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = false,
                    shouldShowRationale = true,
                    appNotificationsEnabled = false,
                    canResolveChannelSettings = true,
                ),
            )
            assertEquals(
                NotificationPermissionAction.OPEN_CHANNEL_SETTINGS,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = false,
                    shouldShowRationale = true,
                    appNotificationsEnabled = true,
                    canResolveChannelSettings = true,
                ),
            )
            assertEquals(
                NotificationPermissionAction.OPEN_APP_SETTINGS,
                resolveNotificationTapAction(
                    sdkInt = sdkInt,
                    runtimePermissionGranted = false,
                    permissionPreviouslyRequested = false,
                    shouldShowRationale = true,
                    appNotificationsEnabled = true,
                    canResolveChannelSettings = false,
                ),
            )
        }
    }
}
