# Plusnet Map Location v3.2.0 — native Android

Genuine native app (Kotlin + Jetpack Compose + Material 3 + Room) for
one-tap customer GPS capture. No WebView, no backend, no accounts, no
Google Maps API key — everything lives in the on-device Room database
and GPS/export work fully offline. The embedded map is OpenStreetMap
rendered natively by MapLibre from OpenFreeMap vector tiles
(`https://tiles.openfreemap.org/styles/liberty`, no key, no billing).

Package id stays `com.oneclick.locationfinder` and the Room database
name is unchanged. Same-signer builds install as in-place upgrades with
every record intact — but note the **signing migration**: v3.1.0 test
builds are debug-signed, while v3.2.0 production releases use the stable
release key, so the first production build cannot install over a test
build (export a backup → uninstall → install → import; see
`../RELEASE_GUIDE.md`).

v3.2.0 adds the in-app automatic update system (`core/update/`): it
checks `../version.json` over HTTPS, and mandatory releases gate normal
use until the verified signed update is installed via Android's official
installer. Public releases are built by
`../.github/workflows/release-apk.yml` from semver tags.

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
- Permanent Room-driven MapLibre/OSM markers with © OpenStreetMap
  attribution, offline-degraded list fallback, and geo-intent navigation
  (any installed maps app).
- One-tap PDF/CSV export (date ranges, SAF save + share), local
  backup/restore with optional encryption, legacy v2/v3.0 backup import.
- Bangla-default UI with English toggle; light/dark themes; optional,
  explicit-tap-only Nominatim address lookup (1 req/s, cached).
- Automatic updates with a mandatory gate for forced releases and a
  skippable prompt for optional ones; downloads are SHA-256/signer
  verified and installed only through Android's user-approved installer.
