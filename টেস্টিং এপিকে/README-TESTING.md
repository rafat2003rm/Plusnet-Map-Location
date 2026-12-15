# OneClick Location Finder — Testing APK

Physical-device testing build (debug-signed). This is **not** the final
production release APK: it is signed with the standard Android debug
certificate. A later production release must be re-signed with the release
keystore (see `RELEASE_GUIDE.md`), and Android will refuse to install it
over this testing build in-place (different signing certificate — uninstall
first, data permitting below).

| Item | Value |
|---|---|
| Application name | OneClick Location Finder |
| Package ID | `com.oneclick.locationfinder` |
| Version | 2.0.0 (versionCode 1) |
| Build type | Debug (Gradle `assembleDebug`), production web bundle |
| Build date | 2026-12-15 |
| APK filename | `OneClick-Location-Finder-Testing.apk` |
| APK size | 5,045,805 bytes (≈4.8 MB) |
| SHA-256 | `91f2e7aa756f2ef2ef01b54085c138629e2310c9ec51ed51ff27f947ff8e4a87` (also in `SHA256.txt`) |
| Architectures | Universal — no native `.so` libraries (pure Java + WebView); runs on ARM/ARM64/x86 devices |
| Minimum Android | Android 5.0 (API 22) — `minSdkVersion 22` |
| Target / compile SDK | Android 14 (API 34) |

## Install

1. Copy `OneClick-Location-Finder-Testing.apk` to the phone.
2. Allow installs from Files/browser (“Install unknown apps”) for the app
   you open it with, then tap the APK and choose **Install**.
3. If a differently-signed build of the same app is already installed,
   Android will block the update (“App not installed”). Uninstall the old
   build first — note that uninstalling deletes the app’s local database
   unless you exported a backup first.

## First login (important)

This testing APK contains the **production** web bundle
(`VITE_ENABLE_DEV_SEED_ADMIN` not set), so there is **no default account
and no `admin/admin123` login**:

1. Open the app → you land on **First-run setup**.
2. Create the first **Super Admin**: username, display name, and a password
   (policy: ≥10 characters, letter + number, ≠ username).
3. That account is the only administrator until you create more users from
   **Users** (Super Admin only): Admin/User roles, assigned permissions,
   temporary passwords (forced change at first login), deactivate/reactivate,
   password reset.

Dev builds (`npm run dev`) still seed `admin`/`admin123` with a forced
password change; production/testing APK builds do not.

## Required permissions

Declared in `AndroidManifest.xml`:

- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` — requested at runtime
  when you tap “Use my location” (GPS capture). Denying it does not block
  the app; map picking and manual coordinates still work.
- `INTERNET` / `ACCESS_NETWORK_STATE` — Google Maps tiles and reverse
  geocoding only. All accounts, saved locations, notes, PDF/CSV and
  backups work fully offline.

No backend server is required or contacted.

## How to test GPS

1. Go outdoors (or near a window) with Location services ON.
2. Open the Map screen → tap **Use my location** → allow precise location.
3. Check that latitude/longitude appear (≈6 decimal places) with accuracy.
4. Save it with a title/notes/category, then open **Saved** and confirm the
   record, search, favourite and edit still work.
5. Deny the permission and retry: the app must show a friendly message and
   not crash.

## How to test offline functionality

1. Enable **Airplane mode** (Wi-Fi + mobile data off), then force-stop and
   reopen the app.
2. Log in, create/edit a location manually (type coordinates) and a note,
   then restart the app — data must persist (IndexedDB/WebView storage).
3. Export **CSV** and **PDF** (Export & Backup) — both are generated
   on-device.
4. Create a **plain backup**, and an **encrypted backup** (remember the
   password), then restore each into a fresh install (uninstall/reinstall)
   and confirm preview counts and login with restored users.
5. Map tiles will be unavailable offline (expected); saved records,
   search/filter/sort, exports and login must keep working.

## Checklist to run on the phone

- [ ] Fresh install → first-run Super Admin setup (no default login shown)
- [ ] Login / wrong password (generic) / 5 failures → 15-min lockout
- [ ] Super Admin creates USER + ADMIN; temp-password user forced to change
- [ ] User sees only own records; Admin menus follow assigned permissions
- [ ] GPS capture with permission granted/denied (see above)
- [ ] Location save/edit/delete/favourite; notes; search + filters
- [ ] CSV (9 columns incl. Owner, Bangla intact) and PDF exports open OK
- [ ] Plain + encrypted backup/restore round-trip
- [ ] Airplane-mode cold start + offline save/export
- [ ] Upgrade: install a newer same-signature build over this one later,
      confirm data survives (requires the *same* signing key)

## Known limitations

- **Debug signature** — not the production release key; do not distribute
  beyond test devices, and do not expect Play Store / in-place upgrade to a
  release-signed build.
- Google Maps needs network + a Maps API key configured at web-build time
  (`VITE_GOOGLE_MAPS_API_KEY`). Without a key the app shows the Maps setup
  guidance instead of a fake map; GPS + saved data still work.
- Local-only storage: uninstalling the app (without a backup) permanently
  deletes accounts and locations on that device. Take a backup before
  uninstalling/upgrading across signing keys.
- `npm audit` currently reports 5 transitive advisories in the
  Capacitor 6 **CLI** dev-dependency tree (`glob`/`tar`/`minimatch` via
  `@capacitor/cli`). None of these run inside the installed app; fixing
  them requires the Capacitor 8 upgrade (Node ≥24, higher minSdk) and is
  tracked as a follow-up, not part of this testing build.

## Verification done before delivery (this machine, 2026-12-15)

- `npm test` — 119/119 passed (17 files)
- `npm run typecheck` — passed (strict, app + tests)
- `npm run build` — passed; initial JS gzip 165.6 KB (budget ≤250 KB)
- `cap sync android` — passed (plugins: `@capacitor/app`, `@capacitor/geolocation`)
- Gradle `assembleDebug` — **BUILD SUCCESSFUL** (134 tasks; JDK 17 +
  Android SDK + `GRADLE_USER_HOME` all under `D:\android-toolchain\`).
  WSL/drvfs attempts fail on this machine (AGP asset-copy `sendfile`
  ENOMEM on 9p), and Windows App Control blocks AGP’s downloadable
  `aapt2.exe`, so the successful Windows build passes
  `-Pandroid.aapt2FromMavenOverride=<SDK>\build-tools\34.0.0\aapt2.exe`.
- APK inspected with `aapt2 dump badging` (package
  `com.oneclick.locationfinder`, minSdk 22, targetSdk 34, label
  “OneClick Location Finder”, INTERNET + fine/coarse location) and
  `apksigner verify` (**Verifies**: v1 + v2, signer `CN=Android Debug`);
  ZIP integrity checked (555 entries, no corruption); SHA-256 above
  matches both the Gradle output and this folder’s copy byte-for-byte.
- No physical device or emulator was used in this session — on-device
  GPS/WebView behaviour in the checklist above still needs your phone.
