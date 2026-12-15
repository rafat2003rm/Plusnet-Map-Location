# ARCHITECTURE.md — Plusweb Location (native Android, offline-first)

## Vision & core principle

The **mobile device is the server, database and primary operating
environment**. There is no mandatory remote backend, cloud database,
account system or continuously running service. Every essential feature
works locally and offline. Remote hosting is used only to (a) render map
tiles when online, (b) look up an address on explicit tap, and (c)
distribute *updates* (static `version.json` + signed APK on GitHub) — it
never stores customer names, coordinates, notes or backups.

```
┌────────────────────────────── Android phone ──────────────────────────────┐
│  Native Compose UI (no WebView)                                           │
│    MainActivity ──► AppRoot (nav + capture overlays + update gate)        │
│      MainViewModel (capture state machine)                                │
│      UpdateViewModel (update state machine, core/update)                  │
│        │ Room Flows                      │ manifest/download/verify       │
│        ▼                                 ▼                                │
│  CustomerRepository ──► Room/SQLite    HttpURLConnection (HTTPS only)     │
│  (all business rules)   oneclick-      version.json → policy → gate/      │
│                         location-       optional dialog → cacheDir/      │
│                         finder.db       updates/*.apk → verify →         │
│                                         system PackageInstaller UI       │
│  LocationManager GPS (on-device)                                          │
│  MapLibre/OSM tiles (online only, degrades to marker list)                │
└───────────────────────────────────────────────────────────────────────────┘
        │ only map tiles / explicit address tap / update artefacts
        ▼
  OpenFreeMap (OSM) · Nominatim (tap-only) · raw.githubusercontent.com
  (version.json) · github.com Releases (signed APK + SHA256.txt)
```

The legacy v2 web/PWA + Capacitor app in the repo root (`src/`, `android/`,
Dexie/IndexedDB, local multi-user auth) is **reference only** — see the
appendix at the end of this file. It is not the product surface any more.

## Layers & responsibilities (native app)

| Layer | Location | Responsibilities |
|---|---|---|
| Pure logic | `core/common` (Validation/Format), `BestFixSelector`, `CsvExporter`, `core/backup/*` (MiniJson/Crypto/Serializer), `core/update` manifest+policy+verifier helpers | Validation, formatting, backup formats, update decisions. No Android imports; JVM unit-tested. |
| Data | `core/database` (Room entity/DAO/AppDatabase, schema v1), `core/data/CustomerRepository` | Every business rule: draft-first insert, duplicate guard, search/sort queries, import merge. UI never sees the DAO. |
| Platform | `core/location` (LocationManager provider), `core/address` (Nominatim, throttled/cached), `core/map` (MapProviderConfig), `core/export/PdfExporter`, `core/update` downloader/verifier/installer (Android halves) | GPS, tiles config, PDF rendering, HTTPS download, archive signature inspection, installer intent. |
| State | `app/MainViewModel`, `core/update/UpdateViewModel` | Capture state machine; update state machine (checking → decision → downloading → verifying → ready-to-install). |
| UI | `feature/*` screens, `ui/AppRoot.kt`, `ui/strings/AppStrings.kt`, `feature/update/UpdateScreens.kt` | Presentation only. Bangla-default strings (both languages in one file). AppRoot hoists capture overlays and the mandatory-update gate above the nav graph. |

Room schema v1, table `customers`: id (UUID), name (`""` while draft),
latitude/longitude (validated, never (0,0), immutable after capture),
accuracyMeters, gpsSource, address, notes, category, isDraft,
createdAt/updatedAt; indexes on `createdAt` and `name`. Schema changes need
a new `@Database(version)` + explicit `Migration` — destructive fallback is
prohibited. See `docs/DATA_MODEL.md` for the full column/query reference.

## v3.2.1 UI notes (Plusweb Location)

- Navigation: fade + short slide (deeper slide only for Settings/About/
  Licenses detail pushes), reversed on pop; transitions collapse to none
  when the system animator duration scale is 0 (reduced motion).
- Home/Map search are Room-only (offline): Home uses the DAO
  `LIKE … ESCAPE '\'` search flow; the Map bar filters the Room-backed
  list with the pure `Validation.matchesCustomerQuery` predicate (name +
  saved address). No remote geocoding is used for customer search.
- Map: floating search + GPS pill, selected-marker highlight layer,
  modal-bottom-sheet marker details, density-aware (56 dp) tap threshold,
  camera persisted on pause.
- Scaffold padding is consumed once per destination (double-padding
  clipping fix); `CustomerCard` actions live in a full-width row for
  narrow screens / large font scales. Display identity is
  **Plusweb Location** (Plusweb Solution Ltd., Founder Rafat); package,
  DB, repo, release-asset filename and backup id are unchanged contracts.

## Capture workflow (critical path)

```
Tap CAPTURE ──► permission/location gates ──► Locating dialog (live best accuracy)
  ──► accepted fix ──► Repository.createDraft  ★ Room INSERT happens HERE ★
  ──► AwaitingName sheet (dismiss keeps the draft forever until named/deleted)
  ──► completeDraft (name required ≤120; coords unchanged)
Low-accuracy fix ──► explicit Save-anyway / Cancel / Retry (never auto-saved)
No fix ──► Failed dialog with Retry
```

Location is requested only on explicit taps; updates are unregistered on
completion/cancel. There is no background tracking and no foreground service.

## Automatic update architecture

Sequence on startup (and throttled on foreground return):

```
GET version.json (HTTPS, no-cache headers; sends no personal data)
  ──► UpdateManifestParser: strict validation (schema, applicationId,
      semver, tag↔version, SHA-256 shape, trusted exact GitHub APK URL,
      UTC publishedAt) — any failure rejects the whole manifest
  ──► UpdatePolicy.decide(installed BuildConfig.VERSION_CODE, manifest):
        latest <= installed            → UP_TO_DATE (never downgrade)
        force && installed < minimum   → MANDATORY (AppRoot gate only)
        otherwise newer                → OPTIONAL (skippable dialog)
  ──► on failure: last validated cached manifest (mandatory stays gated);
      no cache ever → proceed ungated/offline (local use unaffected)
Download (user taps): HTTPS stream → cacheDir/updates/<tag>.apk.part
  (progress; atomic rename; .part deleted on failure/cancel)
Verify (all must pass): SHA-256 == manifest · packageId == app id ·
  APK versionCode >= manifest.latest · APK signer SHA-256 == installed
  app's signer SHA-256. Failure → file deleted, error shown, Retry offered.
Install: system PackageInstaller UI via FileProvider
  (application/vnd.android.package-archive). Android 8+ may first require
  Settings → "Install unknown apps" for this app; the user always confirms.
```

Release side (see `RELEASE_GUIDE.md`): a semver tag triggers
`.github/workflows/release-apk.yml`, which tests/lints/verifies versions,
builds the production-signed APK, publishes the GitHub Release
(APK + `SHA256.txt`), **then** commits the regenerated `version.json`
(`forceUpdate=true`, `minimumSupportedVersionCode` = new code) to `main`
and verifies the raw URL. The manifest host stores no user data.

## Offline behaviour matrix

Works fully offline: GPS capture, Room CRUD/search/sort/filters, notes,
PDF/CSV export, backup/restore, themes, settings, marker list, and update
*decisions* from the cached validated manifest.
Needs network (degrades gracefully, never crashes, never fakes data):
OSM map tiles (notice + list), explicit-tap address lookup (fails quietly,
record untouched), update check/download (offline gate messaging; local
records untouched and safe).

## Performance design

- minSdk 24, single activity, lazy singletons, no SDK init beyond Room at
  startup; MapLibre `MapView` only on the Map tab; PDF generated on demand
  on Dispatchers.IO; lists are indexed DAO queries (search/sort in SQL).
- No analytics/telemetry/chart libraries; Compose *core* icons only.
- Update check is one small HTTPS GET (throttled to 6 h in foreground);
  the ~35 MB APK downloads only on explicit user action.

## Known limitations

- ARM APKs only (`arm64-v8a`/`armeabi-v7a`, due to the MapLibre native lib).
- OpenFreeMap tiles need internet and carry no SLA; there are no offline
  tile downloads. Tiles failing never affects records/capture/exports.
- Room data can be lost by uninstall/clear-data — backups are the
  durability story. Local storage cannot resist a rooted device (see
  SECURITY_PRIVACY.md).
- Downgrade installs are not supported (Android rule + monotonic
  versionCodes); recovery is always roll-forward to a newer release.
- The first production-signed release cannot upgrade the debug-signed
  v3.1.0 test build in place (signing-identity change) — one-time
  backup/uninstall/reinstall/import migration, RELEASE_GUIDE.md §Signing migration.

## Appendix: legacy v2 web/PWA architecture (reference only)

React 19 + TypeScript + Vite PWA with a Capacitor 6 Android shell;
Dexie/IndexedDB (`users`, `locations`, `sessions`, `audit`, `settings`)
is the store; PBKDF2 password hashing, per-device Super Admin/Admin/User
roles enforced in `src/features/**` services; lazy Google Maps JS and jsPDF
chunks; hand-written `public/sw.js` service worker. Its static update
manifest generator (`scripts/generate-update-manifest.mjs`) predates the
native GitHub release pipeline and is retained for that legacy surface
only. Do not build new product features here.
