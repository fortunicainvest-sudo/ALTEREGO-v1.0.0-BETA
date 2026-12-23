package com.phoneuse.voiceonly

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Small local store for onboarding state. API keys are deliberately excluded and live in SettingsStore/Keystore. */
class VoiceOnlyStore(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    val isConfigured: Boolean get() = prefs.getBoolean(KEY_CONFIGURED, false)
    val permissionsComplete: Boolean get() = prefs.getBoolean(KEY_PERMISSIONS_COMPLETE, false)
    val assistantName: String get() = prefs.getString(KEY_ASSISTANT_NAME, "").orEmpty()
    val preferredName: String get() = prefs.getString(KEY_PREFERRED_NAME, "").orEmpty()
    val privacyProfile: String get() = prefs.getString(KEY_PRIVACY_PROFILE, "balanced").orEmpty()
    val screenCapturePolicy: String get() = prefs.getString(KEY_SCREEN_CAPTURE, "on_active_task_only").orEmpty()
    val redactSecrets: Boolean get() = prefs.getBoolean(KEY_REDACT_SECRETS, true)
    val allowTelemetry: Boolean get() = prefs.getBoolean(KEY_TELEMETRY, false)
    val wakeWordEngine: String get() = prefs.getString(KEY_WAKE_ENGINE, "hybrid_g2p_enroll").orEmpty()
    val wakeWordSamples: Int get() = prefs.getInt(KEY_WAKE_SAMPLES, 3)
    val wakeWordConfidence: Float get() = prefs.getFloat(KEY_WAKE_CONFIDENCE, 0.75f)
    val wakeWordCooldownMs: Long get() = prefs.getLong(KEY_WAKE_COOLDOWN, 1500L)
    val strictNameOnly: Boolean get() = prefs.getBoolean(KEY_STRICT_NAME_ONLY, true)
    val wakeWordFollowUpMs: Long get() = prefs.getLong(KEY_WAKE_FOLLOW_UP, 0L)
    val confirmationMode: String get() = prefs.getString(KEY_CONFIRM_MODE, "voice_first").orEmpty()
    val requireForHighRisk: Boolean get() = prefs.getBoolean(KEY_CONFIRM_HIGH_RISK, true)
    val confirmationTimeoutSec: Int get() = prefs.getInt(KEY_CONFIRM_TIMEOUT, 15)
    val defaultOnTimeout: String get() = prefs.getString(KEY_CONFIRM_TIMEOUT_DEFAULT, "cancel").orEmpty()
    val runtimePermissionAttempted: Boolean get() = prefs.getBoolean(KEY_RUNTIME_ATTEMPTED, false)
    val overlayPermissionAttempted: Boolean get() = prefs.getBoolean(KEY_OVERLAY_ATTEMPTED, false)
    val accessibilityPermissionAttempted: Boolean get() = prefs.getBoolean(KEY_ACCESSIBILITY_ATTEMPTED, false)
    val notificationPermissionAttempted: Boolean get() = prefs.getBoolean(KEY_NOTIFICATION_ATTEMPTED, false)
    val notificationAccessPermissionAttempted: Boolean get() = prefs.getBoolean(KEY_NOTIFICATION_ACCESS_ATTEMPTED, false)
    val calendarPermissionAttempted: Boolean get() = prefs.getBoolean(KEY_CALENDAR_ATTEMPTED, false)

    /** Saves only non-secret configuration. The API key is stored separately through SettingsStore. */
    fun saveContract(contract: VoiceOnlyContract) {
        prefs.edit()
            .putBoolean(KEY_CONFIGURED, true)
            .putString(KEY_ASSISTANT_NAME, contract.assistantName)
            .putString(KEY_PREFERRED_NAME, contract.preferredName)
            .putString(KEY_PRIVACY_PROFILE, contract.privacyProfile)
            .putString(KEY_SCREEN_CAPTURE, contract.screenCaptureForLlm)
            .putBoolean(KEY_REDACT_SECRETS, contract.redactSecrets)
            .putBoolean(KEY_TELEMETRY, contract.allowTelemetry)
            .putString(KEY_WAKE_ENGINE, contract.wakeWordEngine)
            .putInt(KEY_WAKE_SAMPLES, contract.enrollmentSamples)
            .putFloat(KEY_WAKE_CONFIDENCE, contract.minConfidence.toFloat())
            .putLong(KEY_WAKE_COOLDOWN, contract.cooldownMs)
            .putBoolean(KEY_STRICT_NAME_ONLY, contract.strictNameOnly)
            .putLong(KEY_WAKE_FOLLOW_UP, contract.followUpWindowMs)
            .putString(KEY_CONFIRM_MODE, contract.confirmationMode)
            .putBoolean(KEY_CONFIRM_HIGH_RISK, contract.requireForHighRisk)
            .putInt(KEY_CONFIRM_TIMEOUT, contract.confirmationTimeoutSec)
            .putString(KEY_CONFIRM_TIMEOUT_DEFAULT, contract.defaultOnTimeout)
            .putBoolean(KEY_WANTS_MICROPHONE, contract.microphone)
            .putBoolean(KEY_WANTS_OVERLAY, contract.overlay)
            .putBoolean(KEY_WANTS_ACCESSIBILITY, contract.accessibility)
            .putBoolean(KEY_WANTS_NOTIFICATIONS, contract.notifications)
            .putBoolean(KEY_WANTS_CONTACTS, contract.contacts)
            .putBoolean(KEY_WANTS_CALENDAR, contract.calendar)
            .putBoolean(KEY_WANTS_SMS, contract.sms)
            .commit()
    }

    fun wantsMicrophone() = prefs.getBoolean(KEY_WANTS_MICROPHONE, true)
    fun wantsOverlay() = prefs.getBoolean(KEY_WANTS_OVERLAY, true)
    fun wantsAccessibility() = prefs.getBoolean(KEY_WANTS_ACCESSIBILITY, true)
    fun wantsNotifications() = prefs.getBoolean(KEY_WANTS_NOTIFICATIONS, false)
    fun wantsCalendar() = prefs.getBoolean(KEY_WANTS_CALENDAR, false)
    fun wantsContacts() = prefs.getBoolean(KEY_WANTS_CONTACTS, false)
    fun wantsSms() = prefs.getBoolean(KEY_WANTS_SMS, false)

    fun markRuntimePermissionAttempted() { prefs.edit().putBoolean(KEY_RUNTIME_ATTEMPTED, true).commit() }
    fun markOverlayPermissionAttempted() { prefs.edit().putBoolean(KEY_OVERLAY_ATTEMPTED, true).commit() }
    fun markAccessibilityPermissionAttempted() { prefs.edit().putBoolean(KEY_ACCESSIBILITY_ATTEMPTED, true).commit() }
    fun markNotificationPermissionAttempted() { prefs.edit().putBoolean(KEY_NOTIFICATION_ATTEMPTED, true).commit() }
    fun markNotificationAccessPermissionAttempted() { prefs.edit().putBoolean(KEY_NOTIFICATION_ACCESS_ATTEMPTED, true).commit() }
    fun markCalendarPermissionAttempted() { prefs.edit().putBoolean(KEY_CALENDAR_ATTEMPTED, true).commit() }
    fun markPermissionsComplete() { prefs.edit().putBoolean(KEY_PERMISSIONS_COMPLETE, true).commit() }

    fun saveIdentity(assistantName: String, preferredName: String) {
        require(assistantName.isNotBlank() && preferredName.isNotBlank())
        prefs.edit()
            .putString(KEY_ASSISTANT_NAME, assistantName.trim().take(40))
            .putString(KEY_PREFERRED_NAME, preferredName.trim().take(40))
            .commit()
    }

    fun contractSummary(): JsonObject = buildJsonObject {
        put("version", 1)
        put("profile", privacyProfile)
        put("assistant_name", assistantName)
        put("preferred_name", preferredName)
        put("screen_capture_for_llm", screenCapturePolicy)
        put("redact_secrets", redactSecrets)
        put("allow_telemetry", allowTelemetry)
        put("wake_word_engine", wakeWordEngine)
        put("wake_word_samples", wakeWordSamples)
        put("wake_word_confidence", wakeWordConfidence)
        put("wake_word_cooldown_ms", wakeWordCooldownMs)
        put("wake_word_strict_name_only", strictNameOnly)
        put("wake_word_follow_up_window_ms", wakeWordFollowUpMs)
        put("confirmation_mode", confirmationMode)
        put("require_for_high_risk", requireForHighRisk)
        put("confirmation_timeout_sec", confirmationTimeoutSec)
        put("default_on_timeout", defaultOnTimeout)
    }

    companion object {
        private const val FILE = "voice_only_onboarding"
        private const val KEY_CONFIGURED = "configured"
        private const val KEY_PERMISSIONS_COMPLETE = "permissions_complete"
        private const val KEY_ASSISTANT_NAME = "assistant_name"
        private const val KEY_PREFERRED_NAME = "preferred_name"
        private const val KEY_PRIVACY_PROFILE = "privacy_profile"
        private const val KEY_SCREEN_CAPTURE = "screen_capture"
        private const val KEY_REDACT_SECRETS = "redact_secrets"
        private const val KEY_TELEMETRY = "allow_telemetry"
        private const val KEY_WAKE_ENGINE = "wake_word_engine"
        private const val KEY_WAKE_SAMPLES = "wake_word_samples"
        private const val KEY_WAKE_CONFIDENCE = "wake_word_confidence"
        private const val KEY_WAKE_COOLDOWN = "wake_word_cooldown_ms"
        private const val KEY_STRICT_NAME_ONLY = "wake_word_strict_name_only"
        private const val KEY_WAKE_FOLLOW_UP = "wake_word_follow_up_window_ms"
        private const val KEY_CONFIRM_MODE = "confirmation_mode"
        private const val KEY_CONFIRM_HIGH_RISK = "require_for_high_risk"
        private const val KEY_CONFIRM_TIMEOUT = "confirmation_timeout_sec"
        private const val KEY_CONFIRM_TIMEOUT_DEFAULT = "default_on_timeout"
        private const val KEY_RUNTIME_ATTEMPTED = "runtime_permission_attempted"
        private const val KEY_OVERLAY_ATTEMPTED = "overlay_permission_attempted"
        private const val KEY_ACCESSIBILITY_ATTEMPTED = "accessibility_permission_attempted"
        private const val KEY_NOTIFICATION_ATTEMPTED = "notification_permission_attempted"
        private const val KEY_NOTIFICATION_ACCESS_ATTEMPTED = "notification_access_permission_attempted"
        private const val KEY_CALENDAR_ATTEMPTED = "calendar_permission_attempted"
        private const val KEY_WANTS_MICROPHONE = "wants_microphone"
        private const val KEY_WANTS_OVERLAY = "wants_overlay"
        private const val KEY_WANTS_ACCESSIBILITY = "wants_accessibility"
        private const val KEY_WANTS_NOTIFICATIONS = "wants_notifications"
        private const val KEY_WANTS_CONTACTS = "wants_contacts"
        private const val KEY_WANTS_CALENDAR = "wants_calendar"
        private const val KEY_WANTS_SMS = "wants_sms"
    }
}
