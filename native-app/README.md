# Plusnet Map Location v3.1.0 — native Android

Genuine native app (Kotlin + Jetpack Compose + Material 3 + Room) for
one-tap customer GPS capture. No WebView, no backend, no accounts, no
Google Maps API key — everything lives in the on-device Room database
and GPS/export work fully offline. The embedded map is OpenStreetMap
rendered natively by MapLibre from OpenFreeMap vector tiles
(`https://tiles.openfreemap.org/styles/liberty`, no key, no billing).

Package id stays `com.oneclick.locationfinder` and the Room database
name is unchanged, so v3.1.0 installs as an in-place upgrade over
v3.0.0 with every record intact.

## Build (this PC)

```powershell
cd native-app
.\build.ps1                    # unit tests + debug APK
.\build.ps1 assembleRelease    # release APK (unsigned without a keystore)
```

Requires the pre-installed JDK 17 / Android SDK 34 under
`D:\android-toolchain` (the script sets `JAVA_HOME`, `ANDROID_HOME` and
`GRADLE_USER_HOME`). No Android Studio, emulator or VM needed.

## Layout

- `app/src/main/java/com/oneclick/locationfinder/`
  - `core/` database, location, export, backup, data, address lookup,
    map provider config, permissions, preferences
  - `feature/` home, capture, map, customers, reports, settings, about
  - `ui/` theme, Bangla/English strings, components, app shell
  - `app/MainViewModel.kt` capture state machine
- Docs: [`../docs/`](../docs/) — start with `AGENT.md`, then
  `ARCHITECTURE.md`, `DATA_MODEL.md`, `TESTING_QA.md`, `RELEASE_GUIDE.md`.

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
