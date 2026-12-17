# Architecture — Plusnet Map Location (native, v3.2 line)

> Mirror note: canonical architecture is [`../ARCHITECTURE.md`](../ARCHITECTURE.md).
> This file keeps the native-app detail; v3.0-era Google Maps/Fused
> references have been updated to the v3.1+ MapLibre/platform-location stack.

## Overview

A single-activity, offline-first native Android app. The phone stores
everything locally in Room/SQLite; there is no server, account system or
sync. Jetpack Compose (Material 3) renders all screens; one
`MainViewModel` owns the capture state machine and exposes Room flows.

```
┌──────────────────────────── UI (Compose, Material 3) ───────────────────────────┐
│ TopAppBar (app name / settings)                                                  │
│ Bottom nav: Home │ Map │ Saved │ Export          (+ Settings route)              │
│ Home: capture button, stats, GPS pill, drafts, recents                           │
│ Map: native MapView + markers  │ Saved: search/sort/filter, cards                 │
│ Export: range picker, PDF/CSV save+share │ Settings: language/theme/backup/about│
└──────────────▲──────────────────────────────────────────────┬────────────────────┘
               │ Room Flows (StateFlow)                       │ suspend calls
┌──────────────┴──────────────────────────────────────────────▼────────────────────┐
│ MainViewModel — capture state machine, language/theme, export/backup actions     │
└──────────────▲──────────────────────────────────────────────┬────────────────────┘
               │                                             │
┌──────────────┴───────────┐   ┌─────────────────────────────▼──────────────────────┐
│ CustomerRepository       │   │ LocationProvider (platform LocationManager)        │
│ draft-first insert,      │   │ fast path, best-fix selection, 20 s budget         │
│ validation, dup guard,   │   └────────────────────────────────────────────────────┘
│ import merge             │
└──────────────▲───────────┘
               │
┌──────────────┴───────────┐   ┌────────────────────────────────────────────────────┐
│ Room (SQLite)            │   │ Export/Backup                                       │
│ customers table (v1)     │   │ CsvExporter (pure) · PdfExporter (PdfDocument)      │
│ source of truth          │   │ BackupSerializer + MiniJson + BackupCrypto (pure)   │
└──────────────────────────┘   └────────────────────────────────────────────────────┘
```

## Capture sequence (the critical path)

```
User taps CAPTURE LOCATION
  → permission gate (fine/coarse; approximate-only → warning dialog)
  → location-services gate (off → dialog to system settings)
  → state = Locating(bestAccuracy?)         [dialog shows live best accuracy]
  → LocationProvider.currentFix(20s):
        fresh+accurate cache → return        (fast path, usually <1s warm)
        fused HIGH_ACCURACY    → ≤50m accept · ≤100m accept
        LocationManager GPS+NET → keep improving best until ≤50m or budget end
        best >100m/none → LowAccuracy warning (Save anyway / Retry / Cancel)
  → repository.createDraft(fix)  ★ Room INSERT happens HERE ★
  → state = AwaitingName(draftId) → bottom sheet (name required, notes/category optional)
        Save → completeDraft (isDraft=0) · Dismiss → draft remains pending
  → haptic + lists/markers refresh from Room flows
```

## Layer rules

- `core/common`, `BestFixSelector`, `CsvExporter`, `backup/*`, and the pure
  halves of `core/update` (manifest parser, policy, hash helpers): pure
  Kotlin, no Android imports, JVM unit-tested.
- `CustomerRepository`: all business rules; UI never sees the DAO. The
  updater follows the same shape: `UpdateViewModel` → checker/repository/
  verifier; screens only render `UpdateUiState`.
- `PdfExporter`: Android graphics only (PdfDocument/StaticLayout).
- Screens (`feature/*`) collect flows via `collectAsState[WithLifecycle]`
  and emit intents; they hold no business data of their own.

## Offline guarantees

GPS capture (platform LocationManager, on-device), Room CRUD, search, PDF,
CSV, backup/restore and settings all work with networking fully disabled.
Network is used only by OpenFreeMap/OSM tiles (MapLibre, no key), the
explicit-tap Nominatim address lookup, the external maps app on navigation,
and the update channel (`version.json` + GitHub Release APK, public static
files carrying no user data). Reverse-geocoded address, when present, is
cached on the record and never blocks saving. No core path depends on the
network: a failed/absent update check leaves local use ungated, while a
previously validated *mandatory* manifest keeps its gate from cache.

## Performance (low-end phones)

- minSdk 24; no background service; location requested only on tap.
- Map loads its `MapView` only on the Map tab; PDF generation is native and
  on-demand; Compose extended icons and heavy chart/PDF libraries avoided.
- Lists are DAO queries with indexes; export reads are range-bounded.
- Startup path: single activity, lazy singletons, no SDK init beyond Room.

## Navigation

Single activity, Navigation-Compose graph: `home` (start), `map`, `saved`,
`export`, `settings` (top-bar action; bottom bar hidden there). Capture
overlays (locating/low-accuracy dialogs, naming sheet) are hoisted in
`AppRoot` so they appear regardless of tab. Customer detail and edit are
bottom sheets, matching native mobile patterns. Above the whole graph,
`AppRoot` renders the mandatory-update gate (`feature/update/`) instead of
the scaffold whenever the validated manifest requires it — no navigation
chrome exists in that state, and Back is blocked.

## Automatic updates

`core/update/`: `UpdateManifestParser` (strict validation incl. the exact
trusted GitHub APK URL) → `UpdatePolicy` (mandatory iff `forceUpdate &&
installed < minimumSupportedVersionCode`; never downgrade) →
`UpdateRepository`/`UpdateChecker` (HTTPS, fresh fetch on startup,
6 h foreground throttle, validated-cache fallback) → `ApkDownloader`
(`cacheDir/updates`, `.part` + atomic rename, progress) → `ApkVerifier`
(SHA-256, package id, versionCode, signer-vs-installed match) →
`PackageInstaller` (system installer UI, user-approved). The live
`forceUpdate`/`minimumSupportedVersionCode` come from the repo-root
  `release-policy.json` (v3.3.2: optional, `false` / `12`), and the workflow
fails if the generated `version.json` does not match that policy.
Publishing side: `.github/workflows/release-apk.yml` (see
`../RELEASE_GUIDE.md`).

## v3.2.10 additions (clean retry of v3.2.9 features)

- `core/map/RasterMapConfig.kt` holds the pure OpenStreetMap/Esri raster Street,
  Satellite Hybrid, Dark, and OSM-only Street JSON; `MapLayerMode.RASTER_STREET`
  is selectable in the Layers switcher and Pin-Adjust, with attribution and
  JVM tests (`RasterMapConfigTest`).
- `res/drawable/ic_layers.xml` is a core-only 24dp Material Layers vector;
  the switcher/attribution use `painterResource(R.drawable.ic_layers)`
  instead of `material-icons-extended`.
- `PrecisionFixAverager.convergedAverage` uses a bounded `while` median-trim
  loop and is used by capture/partial averaging; `PrecisionFixAveragerTest`
  covers convergence, `maxIterations=0` and null edge cases.
- `Intents` and `PackageInstaller` wrap external activities, clipboard,
  FileProvider and installer intents in `runCatching` and emit
  `ERROR_INTENT_FAILED` with bilingual fallback messages; MapLibre and
  Pin-Adjust map views guard post-dispose callbacks and call
  `onLowMemory()`/`onDestroy()` in order.
- `generate-version-json.mjs` supports `--policy`, `--use-changelog`,
  `--notes-file` and `--dry-run`; the release workflow validates the policy
  and a real bulleted changelog section before building.

## Why not `maps-compose`?

The embedded map uses a directly-managed `MapView` (AndroidView) instead of
the Compose wrapper: fewer dependencies, explicit lifecycle control, and a
clean missing-key fallback. Markers are rebuilt from the Room flow on each
emission (correct for personal-scale datasets); clustering is a later,
optional addition if field data ever shows marker overlap pain.
