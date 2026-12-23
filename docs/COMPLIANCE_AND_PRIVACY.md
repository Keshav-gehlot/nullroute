# NullRoute Android — Privacy, Compliance, Build & Release Notes

> **Status notice:** Pre-production technical implementation (`policyVersion = 2026-12-23.1`, `termsVersion = 2026-12-23.1`). Having in-app consent screens and draft policies **does not constitute legal certification or full regulatory compliance**. Review the *Outstanding Release Blockers* section with legal counsel and complete physical-device QA before public distribution.

## 1. Brand Identity & Design System — Graphite Signal
- **Dark theme:** `#111A20` background, `#1D2B32` surface, `#283840` elevated, `#D1A34A` amber primary (selective), `#719A91` sage-slate secondary, `#E8E6DE` main text, `#A5B0B0` secondary text, `#35444A` border.
- **Light theme:** Separate warm limestone palette (`#F2F1EC` / `#FAF9F6` / `#E8E7E0`, `#8A6316` deep amber primary, `#162026` ink).
- Centralized semantic tokens: `LocalNullRouteTokens` in `android/app/src/main/kotlin/io/github/keshavgehlot/nullroute/ui/Theme.kt` (WCAG AA checked).

## 2. Implemented Privacy & Background Collection Architecture
- **Encrypted local vault (`ComplianceStore`):** Android Keystore `AES/GCM/NoPadding` (256-bit key alias `nullroute_compliance_aes_gcm_v1`, randomized IV per write).
- **5-Screen Onboarding (`ComplianceOnboardingFlow`):** Welcome → Terms & Conditions → Privacy Policy → Individual Permissions (`POST_NOTIFICATIONS` on API 33+ with rationale) → Unbundled Consent Preferences (all optional consents default `OFF`; declining all optional consents still opens the full app).
- **Versioned Consent Audit Log:** Stores anonymous local UUID (no IMEI / Android ID), purpose, status, policy version, notice version, timestamp, withdrawal timestamp, and metadata. Material policy version bumps re-trigger onboarding automatically.
- **Background Worker (`ComplianceWorker`):** `WorkManager` (`androidx.work:work-runtime-ktx:2.12.0`), 12h periodic interval, `requiresBatteryNotLow`, exponential backoff (15 min base), unique work `KEEP`, cancelled immediately when optional background consent is withdrawn.
- **Deduplicated Diagnostics:** Event queue capped at 250 entries, 5-minute `dedupeKey` window, strictly gated behind opt-in `DIAGNOSTICS`/`ANALYTICS` consent.
- **Privacy Dashboard & Collection Status:** Consent toggles with audit log, data categories/legal bases/retention, live runtime permission status + jump to Android App Settings, JSON data export via system share sheet, correction-request log, full withdrawal & erasure, inline Terms/Policy viewer, foreground-service disclosure, and one-tap **Stop optional**.

## 3. Data Collection & Retention Matrix
| Category | Purpose | Legal Basis (GDPR / DPDP) | Storage | Retention | Third Parties |
| --- | --- | --- | --- | --- | --- |
| DNS & Browser Filtering State | On-device ad/tracker/threat blocking | Core service requested by user | RAM (lookup log) & private SharedPreferences | RAM cleared on restart; rules until deleted | Optional chosen DNS upstream |
| LAN Sync Snapshot (optional) | Rules, bookmarks, shield settings synced to user's Desktop | Explicit user action / consent | Local phone & PC (HMAC-SHA256) | Until deleted or uninstalled | None |
| Operational Diagnostics (opt-in) | Troubleshooting service/update events | Consent (GDPR Art. 6(1)(a) / DPDP s.6) | Keystore AES-256-GCM vault | 30 days rolling or erased on withdrawal | None |
| Google Account (optional) | Credential Manager display name/email | Consent | Private SharedPreferences | Until Sign out | Google Identity (only if tapped) |

*Consent audit log retention:* 90 days rolling or until user erasure.

## 4. Permission Inventory (`android/app/src/main/AndroidManifest.xml`)
- `INTERNET`, `ACCESS_NETWORK_STATE`: DNS upstream forwarding, list updates, browser, LAN sync.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`: Local DNS/SNI VPN service (`VpnService`) with persistent notification.
- `POST_NOTIFICATIONS`: Runtime permission on Android 13+ for persistent VPN status notification.
- `RECEIVE_BOOT_COMPLETED`: Optional restart after reboot when Always-on / VPN wanted is enabled.
- *No access to contacts, SMS, call logs, camera, microphone, location, or unrelated files.*

## 5. API & Backend Integration Notes
- No mandatory remote backend or telemetry server exists in this build.
- Optional LAN Sync server (`browser/src/lib/sync.js`) runs on the user's own Desktop PC using `nullroute-sync/1` schema, HMAC-SHA256 (`X-NullRoute-Timestamp` + `X-NullRoute-Signature`), and 60s replay window.
- Optional filter-list update worker fetches compiled lists from the configured `LISTS_BRANCH_URL` and verifies SHA-256.

## 6. Build, Signing & Installation Instructions
```powershell
$env:JAVA_HOME = "E:\Android\jbr"
$env:ANDROID_HOME = "C:\Users\kesha\AppData\Local\Android\Sdk"
Set-Location "android"
.\gradlew.bat :core:test :app:assembleDebug :app:assembleRelease --no-daemon
```
To produce a **signed release APK** for distribution, create `android/keystore.properties` (never commit it):
```properties
storeFile=path/to/release.jks
storePassword=<secret>
keyAlias=<alias>
keyPassword=<secret>
```
Install on a physical device via `adb install -r android/app/build/outputs/apk/debug/app-debug.apk`.

## 7. Release Notes (Current Build)
- Graphite Signal custom dark & light design system (`LocalNullRouteTokens`).
- Multi-tab in-app browser with shared `youtube-shield.js`, `farble.js`, HTTPS-Only mode, tracking-param stripping, Find-in-page, synced bookmarks, and LAN sync.
- Keystore-encrypted compliance vault, 5-screen onboarding, WorkManager retention worker, Privacy Dashboard & Collection Status monitor.

## 8. Testing Report & Outstanding Compliance Blockers
- **Automated unit tests & compilation:** Desktop browser (`54/54`), extension scriptlets/shields (`13/13`), Android `:core:test` (`61/61` prior run) and Gradle builds verified locally.
- **Not run in this environment (no physical device / emulator attached):** Fresh install, interactive onboarding/consent withdrawal walkthrough, live VPN/notification persistence, offline restart recovery, battery/Doze profiling, and live YouTube playback.
- **Outstanding legal & operational blockers before public launch:**
  1. Final legal review of Terms & Privacy Policy (entity name, jurisdiction, liability, termination).
  2. Appoint & publish DPO / Grievance Officer contact (GDPR Art. 37 / India DPDP Act 2023).
  3. Confirm current DPDP Rules commencement dates & age-gating / verifiable parental consent requirements.
  4. Generate and securely back up a production release signing keystore (Google Play App Signing recommended).
  5. Complete third-party security/penetration review, dependency SBOM/license check, and physical-device QA matrix across supported Android APIs (26–36).
