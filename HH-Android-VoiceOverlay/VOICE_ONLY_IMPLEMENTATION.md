# HH Android — Voice & Overlay Only implementation

This branch of the HH Android source is a first implementation pass based on the supplied
`OpenPhoneUse v0.0.10-vo, revision 2` specification. The Windows project and the separate
GGUF model package are not changed.

## Implemented in this pass

- Android launcher now enters a Voice & Overlay setup/operation flow rather than the classic chat/navigation UI.
- Strict YAML/JSON contract parser for the fields defined in the specification. It rejects unknown fields, duplicate YAML keys,
  unsupported YAML constructs, invalid values and attempts to disable secret redaction.
- Model/provider configuration is validated against the selected provider's model list before it is saved.
- API credentials are passed to the existing `SettingsStore` secret-storage path (Android Keystore-backed); they are not written
  to the new onboarding preferences or contract summary.
- Initial permission flow is filtered by the contract: microphone, notifications, calendar, overlay, accessibility and optional
  notification-listener access. Attempts are persisted **before** launching Android permission/settings screens. If the user
  declines or skips, HH will not automatically prompt again. The user can still re-enable a permission manually in Android Settings.
- Contacts and SMS remain on HH's existing app-interaction approach; this build does not add direct contacts/SMS Android permissions.
- Assistant name and user's preferred name are collected; the selected assistant name is injected into the agent prompt.
- Classic chat/navigation is no longer the launch surface. Home-screen widget receivers and their process-wide updater are disabled.
- Routine/proactive/notification-understanding background schedulers are not started automatically in this profile.
- Voice-only home supports tap-to-speak, spoken responses and voice-first confirmation for high-risk cards routed through
  `ChatUserGate`, with tactile confirmation as fallback. Unknown voice confirmation is treated as denial; timeout cancels.
- HH's existing `OverlayManager` remains the task-time accessibility overlay. A separate always-visible idle orb/standby overlay,
  and TTS announcement for confirmation cards routed directly through that overlay, are not yet implemented.
- Notification tools are offered only when `permissions.notifications` is enabled and notification access is actually granted.
- Calendar tools are enabled only when `permissions.calendar` is true and both calendar permissions are granted. Location, photo-library and reminder/routine tools are disabled because their permissions/modules are not part of this contract.
- External connectors, recurrent routines, proactive scanning, notification-understanding scans and widgets do not start by default in this profile.

## Not yet implemented / not verified

- **Local Wake Word engine and acoustic enrollment are not implemented.** The chosen name is stored and injected into the prompt,
  but no local VAD/G2P/KWS model is running in standby, and no continuous microphone service is started. The home screen explicitly
  indicates that the user must tap to speak in this pass. Do not describe this build as wake-word-ready.
- The persistent standby orb/overlay described by the specification is not implemented yet; HH reuses its original overlay when an
  agent task engages Android Accessibility.
- Voice command transcription uses the existing Android `SpeechRecognizer` service; availability and offline behavior depend on the
  device's installed recognition provider.
- The voice confirmation path is implemented for `ChatCard.Confirm`. Other user-gate card types still depend on their existing
  overlay/notification paths and may need a dedicated voice interaction treatment.
- `privacy_profile` and `allow_telemetry` are persisted, but HH currently has no telemetry subsystem or complete profile-to-policy
  mapping. Secret redaction remains mandatory. `screen_capture_for_llm=never` maps to text-only; the other values use HH's existing
  screen-content mode, which captures for active agent/tool work rather than continuously recording the screen in the background.
- Android contacts/SMS permissions are not added to the manifest. Setting those flags does not grant direct access; interaction through
  the corresponding Android apps remains subject to Accessibility and the apps' own behavior.
- The provider/model setup currently requires successful model-list connectivity and a non-empty API key, as specified. Local GGUF
  inference is not integrated by this change.
- No APK is supplied by this source change. Build and device validation are still required.

## Permission re-prompt policy

Each permission category has a persistent attempt flag. A flag is committed before opening a runtime permission dialog or a system
settings page. Returning from that page never automatically launches the same page again. If a permission is revoked later, HH reports
that the capability is unavailable and points the user to Android Settings; it does not silently re-request it.

## Build validation

The source archive was statically inspected and the Android manifest is XML-parseable. A Gradle build/test run could not be completed in
the current environment because the Gradle wrapper distribution was not cached and the environment could not resolve the Gradle download
host; no Android SDK was configured. Validate with `./gradlew :app:testDebugUnitTest :app:assembleDebug` on a machine with network access,
Gradle 9.9.3 and Android SDK platforms/build-tools required by this project.
