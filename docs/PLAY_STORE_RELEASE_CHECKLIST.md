# NullRoute Android — Google Play Release Checklist

**Version:** `1.1.0` (`versionCode = 2`) | **Package:** `io.github.keshavgehlot.nullroute` | **Target SDK:** `36` | **Min SDK:** `26`

## 1. Signed Release Bundle (`.aab`)
1. Generate an upload keystore outside Git (`E:\keys\nullroute-upload.jks`).
2. Copy `android/keystore.properties.example` → `android/keystore.properties` (git-ignored).
3. Build (optionally pass `-PlistsSigningPubKeyPem=...` to enforce detached `report.json.sig` verification):
   ```powershell
   cd android
   .\gradlew.bat :core:test :app:bundleRelease :app:assembleRelease
   ```

## 2. Signed Blocklist Updates (`report.json.sig`)
1. Generate a CI signing keypair: `python compiler/sign_report.py keygen --out-dir E:\keys\nullroute-lists`
2. Store `lists_signing_private.pem` in GitHub secret `LISTS_SIGNING_PRIVATE_KEY_PEM` (`.github/workflows/lists.yml` signs automatically).
3. Pass `lists_signing_public.pem` contents via `-PlistsSigningPubKeyPem` on Android release builds.

## 3. Manual Store / Legal Items
- [ ] Host public HTTPS Privacy Policy URL; fill legal entity & Grievance/DPO contact in `compliance/ComplianceConfig.kt`.
- [ ] Rotate the previously exposed Google OAuth web client secret; register package + SHA-1s.
- [ ] Declare `VpnService` + `FOREGROUND_SERVICE_SPECIAL_USE` justification in Play Console.
- [ ] Store listing assets, Data Safety, IARC rating, Target Audience, 12-tester closed test (if new personal account).
- [ ] Physical-device QA: VPN DNS blocking, WebView `youtube-shield.js` origin scoping, SSL error block interstitial, HTTPS-pinned sync with `browser/src/lib/sync.js`.
