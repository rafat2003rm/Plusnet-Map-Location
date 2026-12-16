# Plusweb Location v3.2.10 — native Android

Genuine native app (Kotlin + Jetpack Compose + Material 3 + Room) for
one-tap customer GPS capture. No WebView, backend or accounts — everything
lives in the on-device Room database and GPS/export work fully offline.
The default embedded map is OpenStreetMap rendered by MapLibre with
OpenFreeMap Liberty Street, an optional CARTO Positron Raster Street layer,
explicit Dark Street and Esri Satellite Hybrid.
An optional native Google Maps Compose engine can be enabled with a
build-time key supplied outside Git; no key is required for normal builds.

Package id stays `com.oneclick.locationfinder` and the Room database
name is unchanged. Same-signer builds install as in-place upgrades with
every record intact — but note the **signing migration**: v3.1.0 test
builds are debug-signed, while production releases (v3.2.0+) use the stable
release key, so the first production build cannot install over a test
build (export a backup → uninstall → install → import; see
`../RELEASE_GUIDE.md`).

v3.2.4 adds the owner logo (adaptive launcher icons + in-app brand marks),
optional customer phone numbers (Room schema v2 via `MIGRATION_1_2`,
one-tap `ACTION_DIAL` calling, long-press-to-copy on every detail field,
phone in search/PDF/CSV/backup), the free map layer upgrade with native
clustering, a pure-Canvas 7-day activity chart, and Play Protect hardening
(HTTPS-only, `allowBackup=false`, APK Signature Scheme v2+v3). The updater
(`core/update/`, v3.2.3 IO-offload fix retained) checks `../version.json`
over HTTPS; mandatory releases gate normal use until the verified signed
update is installed via Android's official installer. Public releases are
built by `../.github/workflows/release-apk.yml` from semver tags.

v3.2.10 (versionCode 14) is the clean published release of the v3.2.9
optional, in-place stability/clarity feature set: it adds Raster Street (CARTO Positron + label-only tiles) to the Layers
switcher and Satellite Pin-Adjust, a core-only Material Layers vector icon,
a converged GPS averager with bounded median-trimming, and `runCatching`
hardening for external intents/PackageInstaller with bilingual fallback
toasts. It ships with `forceUpdate=false` and
`minimumSupportedVersionCode=12`; updates below 12 stay optional, while a
forced release below the minimum still uses the mandatory gate. Room stays
v2 and the same permanent production signer upgrades v3.2.8 in place.

## Build (this PC)

```powershell
cd native-app
.\build.ps1                    # unit tests + debug APK
.\build.ps1 lintRelease assembleRelease    # release APK (unsigned locally without signing env)
```

Requires the pre-installed JDK 17 / Android SDK 34 under
`D:\android-toolchain` (the script sets `JAVA_HOME`, `ANDROID_HOME` and
`GRADLE_USER_HOME`). No Android Studio, emulator or VM needed.

## Layout

- `app/src/main/java/com/oneclick/locationfinder/`
  - `core/` database, location, export, backup, data, address lookup,
    map provider config, permissions, preferences, **update**
    (manifest/policy/checker/downloader/verifier/installer/ViewModel)
  - `feature/` home, capture, map, customers, reports, settings, about, update
  - `ui/` theme, Bangla/English strings, components, app shell
  - `app/MainViewModel.kt` capture state machine
- Docs: canonical root [`../AGENT.md`](../AGENT.md) + [`../RELEASE_GUIDE.md`](../RELEASE_GUIDE.md);
  mirrors in [`../docs/`](../docs/).

## Highlights

- One-tap capture with **draft-first persistence**: coordinates hit Room
  before the name sheet opens, so nothing is ever lost.
- Permanent Room-driven MapLibre/OSM markers (Street/Dark/Satellite layers,
   native clustering) with © OpenStreetMap / © Esri attribution per

  layer, offline-degraded list fallback, and geo-intent navigation
  (any installed maps app). Optional customer phone numbers with one-tap
  dialer and long-press copy; compact 7-day Canvas activity chart on Home.
- One-tap PDF/CSV export (date ranges, SAF save + share), local
  backup/restore with optional encryption, legacy v2/v3.0 backup import.
- English-default UI with an instant বাংলা toggle; light/dark themes; optional,
  explicit-tap-only Nominatim address lookup (1 req/s, cached).
- Automatic updates with a mandatory gate for forced releases and a
  skippable prompt for optional ones; downloads are SHA-256/signer
  verified and installed only through Android's user-approved installer.
