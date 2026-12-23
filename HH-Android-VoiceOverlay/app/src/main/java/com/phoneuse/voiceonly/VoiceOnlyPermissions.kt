package com.phoneuse.voiceonly

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.phone.PhoneUseNotificationListener

/** Android runtime permissions in the user's declared first-run contract. */
object VoiceOnlyPermissions {
    fun runtimePermissions(context: Context, store: VoiceOnlyStore): List<String> = buildList {
        if (store.wantsMicrophone() && !store.runtimePermissionAttempted && !granted(context, Manifest.permission.RECORD_AUDIO)) {
            add(Manifest.permission.RECORD_AUDIO)
        }
        if (store.wantsNotifications() && Build.VERSION.SDK_INT >= 33 &&
            !store.notificationPermissionAttempted && !granted(context, Manifest.permission.POST_NOTIFICATIONS)) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (store.wantsCalendar() && !store.calendarPermissionAttempted) {
            if (!granted(context, Manifest.permission.READ_CALENDAR)) add(Manifest.permission.READ_CALENDAR)
            if (!granted(context, Manifest.permission.WRITE_CALENDAR)) add(Manifest.permission.WRITE_CALENDAR)
        }
    }

    /**
     * Persist the one-time decision for every runtime permission declared by the contract,
     * including permissions already granted when onboarding begins.
     */
    fun markRuntimeAttempts(store: VoiceOnlyStore) {
        if (store.wantsMicrophone()) store.markRuntimePermissionAttempted()
        if (store.wantsNotifications() && Build.VERSION.SDK_INT >= 33) store.markNotificationPermissionAttempted()
        if (store.wantsCalendar()) store.markCalendarPermissionAttempted()
    }

    fun granted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun overlayGranted(context: Context): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)

    fun notificationAccessGranted(context: Context): Boolean = PhoneUseNotificationListener.enabled(context)

    fun accessibilityGranted(context: Context): Boolean {
        if (PhoneUseAccessibilityService.connected.value) return true
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val component = ComponentName(context, PhoneUseAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
    }
}
