# Releasing NullRoute for Android

Current: `1.2.0` (`versionCode 3`), package `io.github.keshavgehlot.nullroute`, Android 8 (API 26) and newer, targets API 36.

## Where it can be published

| Channel | Fits? |
|---|---|
| GitHub Releases, F-Droid | Yes, the whole app |
| Google Play | Not as it is. Play doesn't allow a VPN that blocks ads in other apps ([policy](https://support.google.com/googleplay/android-developer/answer/9888170)). A Play build would have to leave out **Protect other apps** and keep the browser |

## 1. Signing key

Android only installs an update signed with the same key as the version on the phone, so this key can never be lost or changed.

1. Create it outside the repository and back it up in two places:
   ```powershell
   keytool -genkeypair -v -keystore E:\keys\nullroute-release.jks -alias nullroute -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Copy `android/keystore.properties.example` to `android/keystore.properties` (ignored by git) and fill it in.
3. For releases built on GitHub, add the secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`
   and `ANDROID_KEY_PASSWORD`. `.github/workflows/release.yml` uses them for every `v*` tag.

Without a key, release builds are signed with the building computer's debug key: fine for your own phone, not for publishing.

## 2. Signed list updates (optional)

Lists are always checked against the SHA-256 values in `report.json`. A signature on that file also protects against a
hijacked repository.

1. `python compiler/sign_report.py keygen --out-dir E:\keys\nullroute-lists`
2. Put `lists_signing_private.pem` into the GitHub secret `LISTS_SIGNING_PRIVATE_KEY_PEM`; `lists.yml` then signs every update.
3. Build the app with `-PlistsSigningPubKeyPem="<contents of lists_signing_public.pem>"`. From then on it refuses unsigned lists.

## 3. Build

```powershell
make lists                       # or: python -m nullroute_compiler --out ../dist   (in compiler/)
cd android
.\gradlew.bat :core:test :app:lintDebug :app:assembleRelease     # add :app:bundleRelease for a store that wants an .aab
```

Raise `versionCode` and `versionName` in `android/app/build.gradle.kts` first. Tag `vX.Y.Z` to publish on GitHub.

## 4. Before publishing

- [ ] CI and the emulator suite are green on the commit being released.
- [ ] On a real phone: sites load and scroll, a video plays full screen, downloads arrive, **Protect other apps** survives a restart.
- [ ] The legal items in [COMPLIANCE_AND_PRIVACY.md](COMPLIANCE_AND_PRIVACY.md#before-a-public-release) are done.
- [ ] For a store: screenshots, content rating, data-safety form (nothing collected, nothing shared), and the reason for
      `VpnService` and `FOREGROUND_SERVICE_SPECIAL_USE`.
