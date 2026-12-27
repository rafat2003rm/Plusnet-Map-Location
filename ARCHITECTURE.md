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
│                         location-       optional sheet → cacheDir/        │
│                         finder.db       updates/*.apk → verify →         │
│                                         system PackageInstaller UI       │
│  Fused + platform GPS + C/N0 GNSS (on-device)                            │
│  MapLibre Esri/OSM raster tiles or optional native Google Maps           │
└───────────────────────────────────────────────────────────────────────────┘
        │ only map tiles / explicit address tap / update artefacts
        ▼
  Esri/OSM raster tiles · Nominatim (tap-only) · raw.githubusercontent.com
  (version.json) · github.com Releases (signed APK + SHA256.txt)
```

The legacy v2 web/PWA + Capacitor app in the repo root (`src/`, `android/`,
Dexie/IndexedDB, local multi-user auth) is **reference only** — see the
appendix at the end of this file. It is not the product surface any more.

## Layers & responsibilities (native app)

| Layer | Location | Responsibilities |
|---|---|---|
| Pure logic | `core/common` (Validation/Format/GeoDistance), `BestFixSelector`, `CsvExporter`, `KmlExporter`, `core/backup/*` (MiniJson/Crypto/Serializer), `core/update` manifest+policy+verifier helpers | Validation, formatting, Haversine distance, backup/export formats, update decisions. No Android imports; JVM unit-tested. |
| Data | `core/database` (Room entity/DAO/AppDatabase, schema v3), `core/data/CustomerRepository` | Every business rule: draft-first insert, duplicate guard, search/sort queries, import merge, private-photo lifecycle. UI never sees the DAO. |
| Platform | `core/location` (LocationManager provider), `core/address` (Nominatim, throttled/cached), `core/map` (raster style config), `core/photo/CustomerPhotoStore`, `core/export/PdfExporter`, `core/update` downloader/verifier/installer (Android halves) | GPS, Wi-Fi scan status, tiles config, WebP photo conversion, PDF rendering, HTTPS download, archive signature inspection, installer intent. |
| State | `app/MainViewModel`, `core/update/UpdateViewModel` | Capture state machine; update state machine (checking → decision → downloading → verifying → ready-to-install). |
| UI | `feature/*` screens, `ui/AppRoot.kt`, `ui/strings/AppStrings.kt`, `feature/update/MandatoryUpdateScreen.kt`, `feature/update/OptionalUpdateSheet.kt`, `ui/components/UpdateChangelogCard.kt` | Presentation only. English-default strings with instant Bangla/English parity. AppRoot hoists capture overlays and the mandatory-update gate above the nav graph. |

Room schema v3, table `customers`: id (UUID), name (`""` while draft),
latitude/longitude (validated, never (0,0), immutable after capture),
accuracyMeters, gpsSource, address, notes, category, isDraft,
createdAt/updatedAt, phone, customerCode, floorFlat, boxInfo, and photoPath;
indexes on `createdAt` and `name`. Schema changes need a new
`@Database(version)` + explicit `Migration` — destructive fallback is
prohibited. `MIGRATION_1_2` adds phone; `MIGRATION_2_3` adds the three ISP
identity columns and photoPath with `TEXT NOT NULL DEFAULT ''`, so every
v2 row survives unchanged. See `docs/DATA_MODEL.md` for the full
column/query reference.

## v3.2.8 notes (Hybrid Precision Fused/GNSS, dual map engines, English default)

- **Hybrid precision location** (`core/location/`): the provider uses free
  Google Play Services `FusedLocationProviderClient` with
  `PRIORITY_HIGH_ACCURACY` and a 1000 ms interval when Play Services is
  available, alongside live `GnssStatus.Callback` telemetry. Platform
  `LocationManager.GPS_PROVIDER` remains the automatic fallback when fused
  fixes are unavailable or unusable. No key, billing, connectivity probe, or
  last-known-location capture is used.
- **C/N0 multipath rejection:** only used-in-fix satellites contribute their
  carrier-to-noise density. Each fresh sample is weighted by
  `w_i = max(cn0_i, 15)^2 / max(sigma_i, 1)^2`; samples beyond 12 m from the
  2-D median are trimmed, fixes older than 4 s are rejected, and refined
  accuracy uses weighted RMS with honest 1.5 m/median-sigma clamps. Three
  clean samples at `<=10 m` with at least five used satellites normally lock
  in 2–4 seconds.
- **Capture UX:** the locating dialog is a calm three-step indicator
  (acquiring satellites → stabilizing precision → locked). The early "use
  now" action is unavailable until the 12-second indoor fallback. A weak
  indoor fix is saved only as a draft, with the naming sheet highlighting
  Satellite Pin-Adjust; finalized coordinates remain immutable.
- **Map engines:** the keyless default is MapLibre with OpenFreeMap Liberty
  Street, explicit Dark Street, and Esri Satellite Hybrid. When a non-empty
  `BuildConfig.GOOGLE_MAPS_API_KEY` is supplied outside Git, the same screens
  use genuine Google Maps Compose with Normal/Hybrid/Dark types. Both
  MapLibre views use TextureView mode to prevent Compose transition flashes.
- **Language and lifecycle:** fresh installs now use English; existing saved
  language choices and the instant English/বাংলা toggle are unchanged.
  Foreground pre-warm runs only on Home/Map between ON_RESUME and ON_PAUSE;
  fused, platform-GPS, and GNSS callbacks are always removed on cancellation,
  pause, completion, and ViewModel clear.
- Room remains schema v2 and no data migration is introduced.

## v3.3.0 additions (ISP field power pack, versionCode 15)

- **Keyless raster maps:** `core/map/RasterMapConfig.kt` defines Esri
  World Street Map, Esri World Imagery, Esri World Transportation, Esri
  World Boundaries and Places, Esri Dark Gray Base/Reference, and an
  OpenStreetMap Standard fallback. Every raster source declares `minzoom`
  and `maxzoom`; MapLibre over-scales the final tile through zoom 21–22,
  avoiding z19+ requests, gray tiles, and provider watermarks. The app no
  longer contains any CARTO URL. MapLibre uses an app-identifying
  OpenStreetMap User-Agent, while the custom attribution pill reads
  `© Esri · © OpenStreetMap contributors` without the native attribution or
  logo peeking below it.
- **Indoor precision:** capture checks `WifiManager.isWifiEnabled`; a
  non-blocking inline tip can open Android Wi-Fi/location scanning settings
  (since v3.3.5 it is shown only when Wi-Fi is genuinely switched off — the
  API-30 `isScanThrottleEnabled` flag is deliberately not consulted, because
  it reads `true` on virtually every normal phone even with Wi-Fi scanning
  enabled). When the accepted fix is
  weaker than 8 m or C/N0 is below 20 dB-Hz, the naming sheet opens with a
  prominent rooftop card; its action enters Satellite Hybrid crosshair mode
  without changing the user's persisted map preference.
- **Offline distance:** `core/common/GeoDistance.kt` is a pure Haversine
  implementation. The latest foreground fix drives compact CustomerCard
  distance badges and the Saved screen's `Nearest` sort without any
  network call.
- **ISP identity and lossless Room v3:** customerCode, floorFlat, and
  boxInfo are optional, validated, searchable in SQL and memory, visible
  and long-press-copyable in details, and included in CSV, PDF, KML, and
  backward-compatible backup JSON. `MIGRATION_2_3` uses four explicit
  `ALTER TABLE ... DEFAULT ''` statements and is verified by a JVM SQLite
  migration test that preserves a representative v2 row.
- **Private gate/pole photos:** `core/photo/CustomerPhotoStore.kt` converts
  system-camera or photo-picker output to an app-private 800 px WebP on
  `Dispatchers.IO`; no camera/media permission is required. The details
  sheet provides a rounded thumbnail and full-screen preview, and the
  repository removes replaced or deleted-customer files.
- **KML export:** `core/export/KmlExporter.kt` is pure XML-escaped Kotlin
  with one placemark per filtered customer. Coordinates use KML's
  longitude/latitude/altitude order and include name, phone, PPPoE ID,
  floor/flat, TJ box, accuracy, and address metadata.
- **Release policy:** v3.3.9 remains optional with
  `forceUpdate=false` and `minimumSupportedVersionCode=12`. The release
  workflow embeds the real bulleted changelog for the tagged version in
  `version.json`.

## v3.3.1 additions (PPPoE-first workflow, high-zoom map fix, background update notifications, versionCode 16)

- **PPPoE-first ISP workflow:** `customerCode` (PPPoE / Customer ID) is now the
  primary required field in capture and edit forms; `name` (Customer Name) is
  optional. `Validation.validateName` allows empty string; `validateCustomerCode`
  (now `validateRequiredCustomerCode`) enforces non-empty, trimmed, ≤60 chars.
  `CustomerLocationEntity` gains `primaryLabel`/`secondaryLabel` helpers:
  `primaryLabel` = `customerCode` when present, else `name` (blank for an
  incomplete draft); `secondaryLabel` = `name` only when `customerCode` is
  primary and the optional name is present. Applied across
  `CustomerCard`, `CustomerDetailSheet`, `CustomerFormSheet` (field reorder:
  customerCode first, name second), `CaptureNameSheet`, `MapMarkers` (GeoJSON
  includes `customerCode`), `MapSearchBar` (suggestions use labels), and all
  exporters (`CsvExporter`, `PdfExporter`, `KmlExporter`). Duplicate detection
  (`Validation.findDuplicate`, `CustomerRepository.findDuplicate`) matches
  primarily on `customerCode` (case-insensitive), falls back to `name` for
  legacy records without `customerCode`.
- **High-zoom map fix for Bangladesh:** `RasterMapConfig` new constants:
  `OSM_MAX_ZOOM=19`, `ESRI_STREET_MAX_ZOOM=16`, `ESRI_REFERENCE_MAX_ZOOM=16`,
  `ESRI_SATELLITE_MAX_ZOOM=18`, `ESRI_DARK_MAX_ZOOM=15`. Default **Street**
  layer = OSM Standard (primary, maxzoom 19) + Esri Street (secondary,
  clamped 16). **Satellite Hybrid** = Esri Imagery (18) + roads/labels (16).
  **Dark Street** = Esri Dark Base/Reference (15). MapLibre over-zooms the
  last sharp tile cleanly through z22 without ever requesting Esri z17+ tiles
  that return provider watermark tiles. Tests assert exact
  `maxzoom` ceilings.
- **Background update notifications:** Added `POST_NOTIFICATIONS` permission
  (Android 13+). `UpdateNotificationManager` creates high-importance channel
  `plusweb_updates`, posts notification on optional/mandatory update with
  tap-to-open `MainActivity` (EXTRA_OPEN_UPDATE). `UpdateCheckWorker`
  (WorkManager, 6-hour periodic, `NetworkType.CONNECTED` constraint,
  `ExistingPeriodicWorkPolicy.KEEP`) runs `UpdateRepository.fetchLatest`,
  checks `lastNotifiedVersionCode` in `update_prefs` for deduplication.
  `UpdateViewModel` reads `lastNotifiedVersionCode` on init. Settings shows
  permission status and "Enable update notifications" action row.

## v3.3.2 additions (PPPoE-only integrity and stability audit, versionCode 17)

- **Single source of truth for lifecycle state:** `CustomerDisplayState` derives
  pending state only from `isDraft` (plus the legacy both-identities-blank case).
  A finalized PPPoE-only row has `isPending=false`, `primaryLabel=PNCM001`, and
  no secondary label. `buildCustomerDetailRows(customer, strings)` is a pure
  helper that emits PPPoE / Customer ID exactly once and omits a blank optional
  Customer Name. Cards, details, maps, search, delete prompts, and export
  previews use the same state instead of inferring pending state from a blank name.
- **Draft, backup, and export integrity:** finalization updates only rows with
  `isDraft=1` and fails when no row changed. Backup import preserves the exported
  `isDraft` flag (legacy backups fall back to the old name rule). Duplicate
  detection uses one code-first identity key across live capture, import preview,
  and import. CSV and PDF project raw customer code/name columns; KML preserves
  actual names and supplementary Unicode. Room schema v3 is unchanged.
- **Transactional photos:** edit forms stage WebP paths locally and commit them
  only with a successful Save; Cancel discards staged files without touching Room
  or the previous photo. Failed/cancelled immediate photo updates clean up newly
  created files, file work stays on IO, and camera targets survive configuration
  recreation.
- **Updater and notification hardening:** transient manifest failures return
  `Result.retry()`, deterministic 404/invalid-manifest failures complete cleanly,
  and the unique periodic work remains `ExistingPeriodicWorkPolicy.KEEP`.
  Notification delivery checks permission, global state, and channel importance;
  notification taps use `SINGLE_TOP`, consume `EXTRA_OPEN_UPDATE`, and work from
  cold start as well as foreground/background. Optional and mandatory release
  notification state is tracked separately so mandatory escalation is not lost.
- **Map and location hardening:** direct Android GNSS APIs now report used/visible
  satellites and C/N0 correctly; the satellite gate fails closed when telemetry is
  unknown. Capture uses Android fix measurement time, rejects stale cached fixes,
  stops listeners before teardown, cancels on Activity pause, and pauses prewarm
  outside Home/Map. MapLibre lifecycle events are forwarded once in order,
  destruction is ordered pause → stop → destroy, low-memory callbacks are
  registered separately, cluster expansion avoids mutable-source native calls,
  style generations are guarded, and repeated tile failures expose the offline
  saved-location list.

## v3.2.7 notes (Offline Precision GNSS Engine + Satellite Pin-Adjust; first public production)

v3.2.5 (versionCode 9) and v3.2.6 (versionCode 10) were tagged but never
published — two CI-only root causes, invisible on the Windows dev machine:
(1) `native-app/gradlew` committed as mode 100644 (Linux exit 126), fixed
to 100755; (2) a bare `data/` rule in `.gitignore` matched at any depth and
had silently kept `core/data/CustomerRepository.kt` (+ its test) out of
git since the native rewrite — anchored to `/data/` (root web-app runtime
data only) in v3.2.7, and both files committed. Tags/versionCodes are
never reused or moved, hence 11 = v3.2.7. Features identical across
9/10/11.

- **5-layer precision pipeline** (`core/location/PrecisionFixAverager.kt`,
  pure + JVM-tested; `LocationProvider.capturePrecisionFix` streams into it):
  (1) hardware `GPS_PROVIDER` only for auto-lock — `NETWORK_PROVIDER` is
  tracked solely as a consent-gated fallback (`network_fallback` source,
  explicit “Save approximate location anyway” with the exact radius shown);
  (2) freshness gate rejects fixes >5 s old and `getLastKnownLocation` is
  never a capture coordinate; (3) first 2 hardware fixes after activation
  are discarded (cold-start multipath), skipped only when the foreground
  pre-warm already reports usedInFix ≥6 with a ≤10 m fix; (4) jump filter
  rejects >20 m leaps within 1 s, and the burst trims the farthest 1–2
  samples from the median; (5) inverse-variance weighted averaging
  ($w_i = 1/\max(\sigma_i,1)^2$) over 5–7 samples collected once accuracy
  ≤12 m, with honest refined accuracy ($\sqrt{1/\sum w_i}$, floored at
  1.5 m, never 0). Satellite gate: `GnssStatus.Callback` counts
  used-in-fix/visible; finalizing auto-lock requires ≥6 used when hardware
  reports. Sources: `gps_averaged`, `gps`, `network_fallback`,
  `pin_adjusted` (bilingual `gpsSourceLabel`).
- **Foreground-only pre-warm:** `startPrewarm/stopPrewarm` bound strictly to
  `ON_RESUME`/`ON_PAUSE` (plus `onCleared`), toggle persisted in
  `AppPreferences.fastGpsPrewarm` (default ON, Settings switch). No service,
  no background drain. Capture dialog shows the live precision meter
  (satellite pill, ≤8/≤15/>15 m bands, burst progress) and a “Use current
  fix now” escape at ≤25 m hardware GPS.
- **Satellite Pin-Adjust:** capture-only full-screen picker
  (`feature/capture/PinAdjustMap.kt`, preferred layer + Street/Satellite
  toggle, center crosshair, offline-safe disabled confirm). Confirming runs
  `updateDraftCoordinates` (`WHERE isDraft = 1`, sets `gpsSource =
  'pin_adjusted'`, accuracy metadata untouched) — finalized records'
  coordinates remain immutable; normal edits never move a customer.
- Room schema stays **v2** (`gpsSource` is already a String column).

## v3.2.4 notes (logo, phone + long-press copy, free map upgrade, chart, hardening)

- **Brand logo:** the owner-supplied artwork, enhanced (contrast/sharpen)
  and regenerated as adaptive icons (glyph in the 66dp safe zone of the
  108dp canvas, brand-green `#138047` background, monochrome layer for
  API 33+), lint-clean legacy squircle/circle mipmaps, `brand_logo`
  (TopAppBar/About/update badges) and a green-field splash.
- **Phone numbers:** optional `phone` end-to-end — Room v2 column,
  repository validation (`Validation.validatePhone`, ≤32 chars,
  digits/`+`/`-`/spaces/parens), capture/edit form field
  (`KeyboardType.Phone`, live-sanitised), SQL + in-memory search (display
  form and digits-only), CSV column (formula-neutralised) + PDF column,
  backup JSON (`phone`, backward-compatible: absent → `""`). Dialling is
  `ACTION_DIAL` with a `tel:`-safe digits form — no `CALL_PHONE`
  permission. Every Customer Details metadata row (name, phone,
  coordinates, accuracy, saved-on, source, address, notes) supports
  long-press-to-copy (`combinedClickable`, ≥48dp, haptic + bilingual
  toast); the phone row additionally dials on single tap / Call button.
- **Map upgrade (MapLibre, keyless, zero paid API):** CARTO Voyager Street
  + CARTO Dark Matter (automatic in Dark theme) + Satellite Hybrid (Esri
  World Imagery raster under CARTO labels-only raster), switchable via a
  floating Layers button persisted in `AppPreferences` (`MapLayerMode`),
  with per-layer attribution. Named pins use native GeoJSON clustering
  (56dp radius, cluster bubbles expand on tap); pins are custom teardrops
  with white border + shadow. v3.2.3 device bugs fixed: the MapLibre
  compass puck (the clipped black circle behind the search bar) is
  disabled in favour of our My Location FAB, and the search suggestions
  card now sits directly under the field above the IME (`imePadding`,
  elevated, phone-aware rows).
- **7-day chart:** pure Compose `Canvas` bar chart on Home
  (`core/common/WeeklyActivity` buckets + `feature/home/WeeklyActivityChart`),
  allocation-free during draw, graceful all-zero state. No chart library.
- **Play Protect hardening:** minimal 5-permission manifest (unchanged
  set), `allowBackup=false` + backup/data-extraction rules excluding
  everything, `usesCleartextTraffic=false` + HTTPS-only
  `network_security_config`, explicit `isDebuggable=false`, release
  signing with APK Signature Scheme v2+v3. Signature-mismatch update
  errors keep blocking but now show bilingual debug→production migration
  guidance (export backup → uninstall test build → install production →
  import).

## v3.2.3 notes (auto-updater threading fix, changelog UI, 60fps polish)

- **Updater root-cause fix:** the check path previously ran blocking
  `HttpURLConnection` work on the Main dispatcher (`viewModelScope` is
  Main-bound; `suspend` alone does not switch threads), so Android threw
  `NetworkOnMainThreadException` and the catch-all mapped it to `UNKNOWN`
  ("Something went wrong"). `UpdateRepository` now confines fetch + parse +
  cache I/O to `Dispatchers.IO`, rethrows `CancellationException`, logs every
  mapped failure via `UpdateLog` (`PluswebUpdater`), and carries a short
  non-sensitive `errorDetail` (exception class / HTTP status) to the UI.
  Download/verify file ops, `mkdirs`/`delete`, and the init-time prefs read
  also run off Main; verifier `PackageManager` exceptions map to
  `INVALID_APK`; `PackageInstaller.installApk` returns `Boolean` instead of
  crashing on URI/activity failures.
- **Rich changelog UX:** pure `UpdateChangelog` parser turns `-`/`*`/`•` lines
  into bullets (plain text falls back to paragraphs). Both the mandatory gate
  and the new optional bottom sheet show a `vCurrent → vNew` pill, a shared
  `UpdateChangelogCard`, ≥52dp primary actions, and byte-level progress
  (`62% · 21.4 MB / 35.6 MB`). Settings shows a green up-to-date check,
  last-checked timestamp, spinner, and subtle error detail.
- **Smoothness:** tab transitions trimmed to ~150–180 ms; all lazy lists carry
  `key` + `contentType`; `Format` caches `SimpleDateFormat`s per-thread;
  Home `recent`/GPS flags are `remember`/ViewModel-hoisted; Export selection
  is `rememberSaveable`; MapView lifecycle remains strictly scoped to the Map
  destination.
- **UI defect fixes:** duplicate Home brand header removed (TopAppBar only)
  with a compact hero GPS badge + Capture CTA + polished KPI cards; accuracy
  uses `Format.accuracyUi` (`\u00A0`) so `±14.6\u00A0m` never orphans; `CustomerCard`
  has full (Saved) and compact (Home/Map) layouts with exactly one Navigate
  affordance; Saved separates sort segmented control from date chips; detail
  sheet is a structured metadata card with humanized `gpsSourceLabel` and
  equal-height secondary actions.

## v3.2.2 notes (update errors, theme, design system)

- Update failure taxonomy is explicit end-to-end: transport
  (`NETWORK_OFFLINE`) ≠ HTTP 404/410 (`MANIFEST_NOT_AVAILABLE`) ≠ other
  non-2xx/TLS (`HTTP_ERROR`) ≠ `INVALID_MANIFEST` ≠ `UNKNOWN`.
  `UpdateHttpException` carries the status; there is no
  `ConnectivityManager` pre-check. The initial all-zero-checksum
  placeholder is recognised before the future-dated check and always
  decides UP_TO_DATE (never a download/gate; verifier rejects it too);
  a valid UP_TO_DATE decision clears stale fetch errors.
- Theme: `SYSTEM` is the stored default (fresh installs follow the
  device), Light/Dark are Settings overrides via a Material 3
  single-choice segmented row; bar icon contrast follows the resolved
  theme. All tonal tokens now derive from the existing emerald family
  (core brand colours unchanged) and the full type scale uses
  Bangla-safe line heights.
- Shared `AppCard` (16 dp corners/padding, outline-variant hairline),
  14 dp inputs, ≥48 dp actions; Settings version appears once (About
  card); the mandatory gate consumes its own window insets.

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

## Capture workflow (critical path, v3.3.10)

```
(ON_RESUME on Home/Map + permission)
  ──► Foreground Hot-Lock Engine runs CONTINUOUSLY (owner-approved):
       fused HIGH_ACCURACY 1 s/500 ms FINE + hardware GPS_PROVIDER 1 s +
       GnssStatus(usedInFix) → RollingPinpointBuffer (fresh ≤8 s, max 6,
       >15 m spike rejection, C/N0 + inverse-variance weighted pinpoint).
       Home pill: "Warming GPS… ±14.2 m (4 sats)" → green
       "✓ Pinpoint Ready · ±4.6 m (11 sats)" (fresh ≤6 s, ≤8.5 m).
       ON_PAUSE / route switch off Home/Map / onCleared ⇒ idempotent
       stopHotLockEngine(): fused + GPS + GNSS unregistered together —
       ZERO background GPS, ever, no WorkManager location polling.

Tap CAPTURE ──► permission/location gates (failure prompts ONLY for denied
                  permission / Location OFF, each with a settings action;
                  Play-Services-safe settings check never blocks)
  ──► Path A (instant hot-lock, <0.2 s): buffer holds a fresh pinpoint
       (≤6 s, ≤8.5 m) ⇒ persist weighted coordinate DIRECTLY — zero
       spinner, zero map fly-in (LiveCaptureMapSheet is deleted)
  ──► Path B (bounded tighten, max 5 s): calm NON-ANIMATED locking card
       ("Locking pinpoint location… ±13 m → ±6.2 m") on the same stream;
       locks on ≤8.5 m pinpoint OR two converged fixes (≤5 m spread);
       at 5 s persists the BEST available fix (buffer estimate, else the
       ≤60 s immediate-fix cascade) — never a dead-end while a fix exists;
       a device with ZERO fixes waits calmly to the 15 s hard cap, then
       the honest retry prompt (coordinates are never fabricated)
  ──► Repository.createDraft  ★ Room INSERT happens HERE ★
       (gpsSource=fused_gps + honest refined accuracy; PinAdjustMap moves
        stay pin_adjusted / legacy manual_pin)
  ──► PPPoE Naming & Review Sheet + SILENT tightening from the hot-lock
       buffer while open (accuracy missing or >6 m; bounded 12 s; accept
        only newAccuracy < current − 0.5 m; Room UPDATE ... WHERE isDraft = 1;
        header pill: Refining GPS… start → current, then ✓ Precision locked ·
        current at ≤6 m or 12 s cap; stops on Save/close, manual pin adjust,
        ON_PAUSE, ≤5.5 m; never touches manual_pin/pin_adjusted drafts)
       + prominent accuracy summary + "Review / Adjust Pin on Map" button
       (map opens ONLY for verify/adjust — crisp instant camera, zoom 17.2)
  ──► completeDraft (PPPoE / Customer ID required; coords unchanged)
```

Location is requested on explicit Capture taps (Path B only — Path A reads
the already-warm buffer synchronously) and by the foreground hot-lock engine
(Home/Map `ON_RESUME` → `ON_PAUSE`). There is no background tracking and no
foreground service; every radio stops on pause / tab switch / clear.
Unified accuracy tiers are ≤8 m High precision, 8.1–15 m Fair accuracy, and
>15 m Indoor drift (with the dynamic 1-tap Satellite Roof-Snap highlight,
suppressed for manual pins).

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
        otherwise newer                → OPTIONAL (skippable bottom sheet)
  ──► on failure: last validated cached manifest (mandatory stays gated);
      no cache ever → proceed ungated/offline (local use unaffected).
      Failures stay classified (offline / HTTP / not-published /
      invalid / unknown) — never collapsed into "no internet"; the
      all-zero placeholder manifest decides UP_TO_DATE before the
      future-dated check and can never gate or download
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
(real APK URL/checksum + changelog section + committed `release-policy.json`,
v3.3.9: `forceUpdate=false`, `minimumSupportedVersionCode=12`) to `main`
and verifies the raw URL. The manifest host stores no user data.

## Offline behaviour matrix

Works fully offline: GPS capture, Room CRUD/search/sort/filters, Haversine
distance badges and Nearest sorting, notes, private photo capture/processing,
PDF/CSV/KML export, backup/restore, themes, settings, marker list, update
*decisions* from the cached validated manifest, paste-by-link ADD for direct
coordinates (raw pairs / full Maps URLs / DMS parse with zero network), and
both import paths (backup + CSV) for already-downloaded files.
Needs network (degrades gracefully, never crashes, never fakes data):
OSM map tiles (notice + list), explicit-tap address lookup (fails quietly,
record untouched), update check/download (offline gate messaging; local
records untouched and safe), and v3.3.13 short-Google-Maps-link resolution
(offline → honest retryable error in the Paste sheet; direct parses and all
other features unaffected).

## Performance design

- minSdk 24, single activity, lazy singletons, no SDK init beyond Room at
  startup; MapLibre `MapView` only on the Map tab; PDF generated on demand
  on Dispatchers.IO; lists are indexed DAO queries (search/sort in SQL).
- No analytics/telemetry/chart libraries; Compose *core* icons only.
- Update check is one small HTTPS GET (throttled to 6 h in foreground);
  the ~35 MB APK downloads only on explicit user action.

## v3.3.3 — thermal GPS lifecycle, osmdroid 2D map, adaptive fast-lock

- **Map engine:** MapLibre OpenGL and Google Maps Compose are removed. The map is osmdroid 6.1.20 (`org.osmdroid:osmdroid-android`), a pure 2D Canvas engine with 0% idle GPU heat and a built-in persistent SQLite tile cache configured in `PlusnetApp.onCreate()` (80 MB cap / 60 MB trim, 4 threads, 40 queue). Keyless sources use exact axis handling — OSM `{z}/{x}/{y}` (max 19), Esri Street/Imagery/Boundaries/Dark `{z}/{y}/{x}` (max 16/18/16/15) — via pure `OsmdroidTileSources` (unit-tested) and a pure `MarkerClusterer` (count badges below zoom 15.5, individual pins above). The same osmdroid `MapView` serves satellite roof-snap/pin-adjust with a crosshair. Markers are osmdroid `Marker`s that persist across layer switches; `MapView` composes only on the Map tab and detaches (`onPause`/`onDetach`) on exit, restoring persisted camera with zero flicker.
- **GPS lifecycle:** Home/Saved/Export run zero continuous listeners (one throttled last-known fix on resume ≥60 s for distance badges), plus the v3.3.8 bounded warm burst on Home/Map only (see below). The Map tab runs only a `PRIORITY_BALANCED_POWER_ACCURACY` 5 s / 8 m blue-dot listener with no `GnssStatus.Callback`, stopped on tab switch or pause. High-accuracy GNSS + `GnssStatus` run only inside an active capture. `fastGpsPrewarm` defaults off (Map-only, honest copy).
- **Capture:** adaptive 2-tier fast-lock — Tier-1 locks on 2–3 converged fixes (`<= 7.5 m`, spread `<= 5.0 m`, C/N0-weighted) in ~2–4 s; Tier-2 hard 6 s cap stops radios and finalizes the best fix (`<= 10 m` locks, `> 10 m` opens the naming sheet with a 1-tap Satellite Roof-Snap banner). "Use current fix" escape after 3.5 s when any fix `<= 15 m`. Stale `> 4 s` and `getLastKnownLocation()` rejected. `release-policy.json` remains `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## v3.3.5 — indoor capture unblocked, my-location FAB, osmdroid zoom buttons

- **Indoor capture:** the hardware GNSS radio runs for the whole capture
  (`LocationManager.requestLocationUpdates(GPS_PROVIDER, 500L, 0f, …)`)
  alongside `FusedLocationProviderClient`, and `usedInFix(i)` is read
  directly from the `GnssStatus` object (API 24+ standard method). The
  ≥5-satellite gate in `PrecisionSession` applies **only** to raw
  `GPS_PROVIDER` fixes (`PrecisionFixAverager.isPlatformGpsFix`), never to a
  `FusedLocationProvider` fix, so a valid fused indoor fix is no longer
  blocked at `usedInFix` 0–4. Fused fixes stay eligible up to
  `FUSED_CLEAN_ACCURACY_METERS` (12 m); a falling satellite count cannot
  clear a fused burst; and `canFinalizePartial` lets a fused indoor burst be
  finalized at the historical hard cap (superseded by the v3.3.8 12 s spinner
  cap).
- **Fast-Lock:** Tier-1 fast-lock ceilings are now ≤10 m accuracy and ≤6 m
  pairwise spread (2–3 fresh converged Fused/GPS fixes), so an indoor
  capture locks in 2–5 s. Every radio is shut down the instant a lock or a
  manual escape lands (`teardownRadios()`, idempotent, also run from the
  capture `finally`).
- **Wi-Fi guidance:** `WifiScanStatusRule` is a pure, unit-tested decision
  (manager missing → UNKNOWN, Wi-Fi off → WIFI_DISABLED, otherwise
  AVAILABLE); `WifiScanChecker` only reads `isWifiEnabled`.
- **My-location FAB:** `LocationProvider.singleShotFix()` asks the fused
  provider first — `getCurrentLocation(PRIORITY_HIGH_ACCURACY,
  CancellationTokenSource().token)` → `lastLocation` → `LocationManager`
  caches — because the old raw-GPS-only wait always timed out indoors and
  fell through to the generic error. `MainViewModel.publishCurrentFix()`
  pushes the new fix into the shared blue dot/distance state, and the Map
  status pill reports "GPS ready" only when a real fix exists (otherwise
  "Searching for GPS…").
- **osmdroid chrome:** both `OsmdroidMapView` and `PinAdjustMap` set
  `zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)`,
  so osmdroid's own white −/+ buttons never overlap the
  `© Esri · © OpenStreetMap contributors` pill; pinch and double-tap zoom are
  unchanged.

## v3.3.6 — Google-Maps map polish, zoom-synced clustering, osmdroid teardown

- **Vector pin artwork + bitmap caching:** the hand-coded Canvas teardrop in
  `OsmMapView.kt` (clipped on real devices) is replaced by three Vector
  Drawables — `ic_map_pin.xml` (emerald `#009444`, 36×46dp, white outer
  outline, centered white dot, soft elliptical ground shadow, ~2dp safety
  padding), `ic_map_pin_selected.xml` (dark emerald `#006B3D`, 44×56dp,
  crisp ring + halo) and `ic_map_pin_draft.xml` (amber `#D97706`, incomplete
  drafts). `feature/map/MapMarkers.kt` (`MapPinArt`) rasterizes them to
  `BitmapDrawable`s once per composition and shares them across every
  marker; cluster count badges are cached per count (emerald disc, white
  ring, bold white count, `99+` cap). Markers anchor
  `(ANCHOR_CENTER, ANCHOR_BOTTOM)`; every marker sets `infoWindow = null`
  (the custom Compose detail sheet replaces osmdroid popups).
- **Pure zoom policy (`core/map/MapZoomPolicy.kt`, JVM-tested):**
  `viewMaxZoomFor(nativeMax)` = native + exactly 1 over-zoom level
  (Esri Satellite 18→19, OSM 19→20, Esri Street 16→17, Dark 15→16; the old
  +2 produced blurry satellite blocks, and `PinAdjustMap`'s flat 21.0 is
  gone), and `shouldRecluster(last, candidate)` — the debounced rule behind
  the osmdroid `MapListener`: rebuild markers only on ≥0.4 zoom-level
  changes or when crossing the 15.5 cluster/split threshold, so clusters
  always split/re-merge and stale badges never survive a pinch.
  `MarkerClusterer` reads its threshold from the same policy.
- **Blue dot:** solid `#1A73E8` center + crisp white border + translucent
  `#261A73E8` accuracy halo sized via `projection.metersToPixels(acc)`
  (deprecated `mapView.mapScale`/`zoomLevel` removed in favor of
  `zoomLevelDouble`); drawn beneath customer pins; accuracy flows from the
  ViewModel fix into `OsmdroidMapView`.
- **My-location FAB:** dedicated `ic_my_location.xml` Material crosshair
  (24dp, core icons only). The Map "GPS ready — tap to capture" pill is a
  real ≥48dp capture button running the Home CTA's permission + location
  gates into `viewModel.startCapture()`; the global AppRoot capture
  overlays show the result on any tab.
- **osmdroid lifecycle/leak fix:** osmdroid only auto-releases its tile
  provider, projection and handlers when a `MapView` detaches in destroy
  mode, so `OsmdroidMapView` and `PinAdjustMap` now call the idempotent
  `MapView.onDetach()` explicitly from `DisposableEffect.onDispose`
  (exception-guarded), null-check the projection in the center poll and
  blue-dot draw, and remove the zoom `MapListener` on dispose. Commit
  `6acdb12` (`maybeEscape()` → `teardownRadios()`) ships in this release.

## v3.3.7 — audit fix release (versionCode 22)

Fixes every confirmed v3.3.6 audit finding (H-1..H-3, M-1..M-8, L-1,
L-3..L-8). No schema change, no new dependency, no capture-workflow change.

- **Customer identity normalisation (H-1):** `Validation.normaliseCustomerCode`
  (trim → lowercase → strip `[\s\-_]`) feeds both `customerIdentityKey`
  (duplicate detection in capture, import preview and import merge) and
  `matchesCustomerQuery` (map/home search), so `"PNCM 059"`, `"PNCM-059"`,
  `"pncm_059"` and `"PNCM059"` are one customer for matching while Room
  keeps the user's trimmed display text — zero migration.
- **Backup honesty (H-2):** backups stay JSON-only by design; a bilingual
  `backupPhotoNote` now states in the Backup section, export confirmation
  and import preview that gate/pole photos stay on the device.
- **Pin-Adjust race (H-3):** the `PinAdjustMap` center poll skips
  pre-layout ticks (`!isLayoutOccurred || width/height <= 0`) and null
  projections with `continue`, so confirming without panning can never
  write a top-left-corner coordinate into the draft.
- **Map selection (M-1) + cluster zoom (L-7):** single pins are indexed by
  customer id so a tap re-icons the old/new selection in place (no camera
  move, no rebuild); cluster taps compute the target zoom from
  `zoomLevelDouble` and animate once via `animateTo(point, zoom, duration)`.
- **Capture interruption (M-2):** `ON_PAUSE` cancelling a `Locating`
  capture keeps the immediate radio teardown and now emits
  `MessageKey.CAPTURE_INTERRUPTED` (bilingual snackbar) instead of a
  silent revert to Idle.
- **Updater cleanup (M-3):** `cancelDownload()` resets `verifiedApk` and
  deletes the destination APK on IO; `verifyApkWithCleanup` (pure,
  unit-tested) deletes the unverified APK under `NonCancellable` when
  verification is cancelled, then rethrows.
- **Startup hygiene (M-4/M-5):** `CustomerPhotoSweep` (pure, unit-tested)
  deletes unreferenced `.webp` photos (keep-set from the new lightweight
  `CustomerLocationDao.getAllPhotoPaths` query) and wipes
  `cacheDir/camera_capture`; everything except the osmdroid
  `Configuration` — prefs read, notification channel, WorkManager
  schedule and the sweep — runs in an application-scoped `Dispatchers.IO`
  coroutine in `PlusnetApp.onCreate()`.
- **Optional-update dismissal (M-8):** swipe/outside-tap closes the sheet
  via an in-memory `dismissedOptionalVersionCode` (never persisted, keyed
  to the exact version); only the "Later" button writes
  `KEY_SKIPPED_OPTIONAL_VERSION_CODE`. A newer release is never blocked by
  an old dismissal.
- **Small hardening:** WorkManager `ListenableWorker` constructor keep
  rule (M-6, minify stays off); PPPoE-first search hints (M-7); LRU-capped
  (32) cluster-badge cache with a `99+` label (L-1); DST-safe `Format.endOfDay`
  (+1 calendar day at midnight − 1 ms) (L-3); duplicate validation loop
  removed (L-4); `rememberSaveable`-persisted pending export kind+range
  (L-5); `cacheDir/exports` wiped before each shared export (L-6); strict
  literal delimiters in `MiniJson` (`"truex"` rejected) (L-8).

## v3.3.8 — warm burst, fast capture, live refinement, unified tiers (versionCode 23)

Responsiveness and precision pass; no schema change (Room v3 untouched), no
new dependency, finalized coordinates remain immutable.

- **Warm burst (`LocationProvider.startWarmBurst`, `WarmBurstPolicy`):**
  `MainViewModel` launches one bounded 10 s fused `PRIORITY_HIGH_ACCURACY`
  request (1 s, `GRANULARITY_FINE`, no wait-for-accurate, no `GnssStatus`,
  no polling) on `ON_RESUME` only when Home or Map is active, throttled to
  once per 45 s via `WarmBurstPolicy.canStart`. It auto-stops on the first
  fresh fix ≤8 m, caches a fresh `WarmFixCache` with a monotonic timestamp
  (newer/better fix wins), hard-stops at 10 s, and cancels immediately on
  `ON_PAUSE` or switching to Saved/Export. `startCapture()` can read the
  cache synchronously (`warmFixCache()`).
- **Instant + fast capture (`FastCapturePolicy`, `capturePrecisionFix`):**
  a cached fresh fix aged ≤15 s and ≤12 m opens the draft PPPoE form without
  the spinner and starts live refinement immediately. Otherwise capture
  streams fused `PRIORITY_HIGH_ACCURACY` 500 ms + hardware `GPS_PROVIDER` +
  `GnssStatus` and accepts immediately on one fresh fix ≤10 m or two
  converged fresh fixes ≤12 m (pair spread ≤6 m, weighted average); at 5 s
  any fresh fix ≤25 m opens the form; zero usable fix by the 12 s spinner
  cap returns `PrecisionOutcome(null, null)` → `Failed(NO_FIX)` with Retry.
  The `LowAccuracy` capture state, modal, and post-timeout "Save anyway?"
  prompt are removed.
- **Live draft refinement (`DraftRefinementPolicy`, `MainViewModel`,
  `CustomerLocationDao.updateDraftRefinement`, `CustomerRepository.refineDraftCoordinates`):**
  while the naming form is open, a bounded 15 s background stream (fused 1 s
  + hardware GPS 500 ms, no `GnssStatus`) feeds a conflated channel; only
  fixes with `newAccuracy < currentAccuracy − 0.5 m` are accepted and
  persisted with `WHERE id = :id AND isDraft = 1`, so finalized rows can
  never be mutated. `DraftRefinementUi` renders a subtle header pill
  (`Refining GPS… start → current`, `✓ Precision locked · current` at ≤6 m
  or 15 s cap). Refinement stops immediately on Save (also signalled before
  duplicate checks), sheet close/dismiss, opening Adjust Pin / Roof-Snap
  (`draftPinManuallyAdjusted` + per-draft manual set, including drafts
  already marked `gpsSource = pin_adjusted`), `ON_PAUSE`, accuracy ≤5.5 m,
  or the 15 s cap.
- **Unified tiers (`AccuracyTierPolicy`, `AppStrings.accuracyTierLabel`):**
  ≤8.0 m green "High precision"; 8.1–15.0 m amber "Fair accuracy — refining
  / check map"; >15.0 m amber/red "Indoor drift — pinpoint on Satellite
  Map". The capture dialog, draft header tier pill, and dynamic Roof-Snap /
  Adjust-Pin highlight all read the same helper; manually pinned drafts
  ignore the roof-snap highlight.
- **Location settings (`LocationProvider.locationSettingsResolution`,
  `MainViewModel.locationSettingsResolutionRequests`, `AppRoot`):** Capture
  calls `SettingsClient.checkLocationSettings` with a one-shot
  `LocationSettingsRequest`; on `ResolvableApiException` the `IntentSender`
  is collected and launched through `StartIntentSenderForResult`. Missing
  Play Services, check failures, and user decline never block capture.
- **Tests:** `LocationCapturePolicyTest` pins every pure rule (warm throttle,
  freshness/early-stop/instant thresholds, fast single/pair/5 s/12 s rules,
  refinement acceptance/stop/lock rules, tier boundaries); `CustomerRepositoryTest`
  verifies refinement updates only unnamed drafts and never finalized rows;
  `PrecisionFixAveragerTest` asserts the 12 s spinner timeout.

## v3.3.9 — instant live map capture, no GPS-fix dead-end (versionCode 24)

Fixes the v3.3.8 real-device defect where Home showed a live GPS fix yet
Capture failed with "No GPS fix found — No good signal arrived in time"
because the strict gates (4 s age, ≤12 m warm cache, ≤25 m at 5 s, 12 s hard
failure) rejected valid indoor Fused fixes. No schema change (Room v3
untouched), no new dependency, finalized coordinates immutable.

- **Immediate-fix cascade (`LocationProvider.getImmediateBestFix`,
  `ImmediateFixCascade`):** memory fix ≤60 s (any accuracy) → fused
  `lastLocation` → fused current location (`CurrentLocationRequest`,
  HIGH_ACCURACY/FINE, maxUpdateAge 30 s, duration 3 s) → platform
  last-known (GPS → NETWORK). Mock fixes are filtered at the Android
  boundary (`LocationFix.isMock`).
- **Live stream (`observeCaptureLocationStream`):** fused HIGH_ACCURACY
  500 ms, FINE granularity, never wait-for-accurate; platform fallback only
  without Play Services. Every valid non-mock fix is delivered — no age,
  accuracy, or satellite rejection. The blocking spinner capture
  (`capturePrecisionFix`, `CaptureProgressDialog`, `Locating` state) is
  deleted; `SettingsClient.checkLocationSettings` stays non-blocking.
- **LiveCaptureMapSheet (`feature/capture/LiveCaptureMapSheet.kt`):**
  full-screen osmdroid map, Satellite Hybrid default with Street/Satellite
  toggle, zoom 18.5, fixed centre teardrop (centre polled behind the v3.3.7
  H-3 layout/projection guard), pulsing blue dot + halo overlay, live pill
  (✓ High precision ≤8 m / Refining GPS 8.1–15 m / Indoor GPS >15 m /
  Locating…), recenter FAB, coordinate readout, 1-tap Confirm. Works fully
  offline on cached tiles; the button needs no network.
- **Auto-follow vs thumb override (`LiveCaptureState` pure reducer):**
  fresher fixes recentre while `userPanned=false`; any drag sets it true and
  fixes then move only the blue dot. Confirm persists the polled centre as
  `manual_pin` (null accuracy, refinement-proof) or the live fix as
  `fused_gps`; auto-follow confirms >8 m keep the bounded 15 s draft
  refinement. Radios stop on Confirm/Cancel/`ON_PAUSE`; warm burst and its
  45 s throttle are unchanged, keeping Home/Saved/Export cool and the
  "GPS ready" badge honest.
- **Tests:** `LiveCapturePolicyTest` pins indoor 18–35 m acceptance at any
  age, cascade priority/window/mock rules, auto-follow→pan-freeze→recenter,
  manual_pin vs fused_gps, and stale-arrival rejection.

## v3.3.10 — foreground hot-lock pinpoint GPS, direct capture, crisp map (versionCode 25)

Owner-approved responsiveness + precision pass. No schema change (Room v3
untouched, zero migration, zero data loss), no new dependency, finalized
coordinates remain immutable, PPPoE-first workflow and bilingual UI preserved.

- **Foreground Hot-Lock GPS Engine (`LocationProvider.startHotLockEngine` /
  `stopHotLockEngine`, `MainViewModel.syncHotLockEngine`):** while the app is
  resumed on Home or Map with location permission, a CONTINUOUS foreground
  engine keeps the GNSS chip locked onto pinpoint accuracy before Capture is
  ever tapped: fused `PRIORITY_HIGH_ACCURACY` (1 s interval, 500 ms min
  update interval, `GRANULARITY_FINE`, `setWaitForAccurateLocation(false)`) +
  hardware `LocationManager.GPS_PROVIDER` (1 s) + `GnssStatus.Callback`
  (`usedInFix` read directly, median C/N0 associated with every fix). The
  v3.3.8 warm burst (`WarmBurstPolicy`/`WarmFixCache`), the v3.3.9 capture
  stream (`observeCaptureLocationStream`) and the dead `GnssSnapshot` are
  deleted. **Hard safety rule:** `ON_PAUSE`, switching to Saved/Export or
  `onCleared()` calls the idempotent `stopHotLockEngine()`
  (`AtomicBoolean`-guarded) which unregisters fused + GPS + GNSS together —
  100% of GPS/GNSS listeners shut down immediately, ZERO background GPS ever,
  no service, no WorkManager location polling.
- **`RollingPinpointBuffer` (pure, `core/location/RollingPinpointBuffer.kt`,
  JVM-tested):** rolling window of the latest fresh (age ≤ 8 s) valid non-mock
  fixes (max 6 samples); spike outliers (> 15 m from the rolling 2-D median
  once ≥ 3 samples exist) are rejected; the pinpoint coordinate is the C/N0 +
  inverse-variance weighted average (`w = max(cn0, 15)² / max(accuracy, 1)²`,
  neutral C/N0 when unknown) with an honest weighted-RMS accuracy clamped to
  `[1.5 m, median σ]` plus the latest used-satellite count.
  `isPinpointReady` = fresh (≤ 6 s) converged estimate at ≤ 8.5 m;
  `hasConvergedPair` = two distinct fresh samples within ≤ 5 m. The Home
  status pill stays honest while warming: `Warming GPS… ±14.2 m (4 sats)` →
  green `✓ Pinpoint Ready · ±4.6 m (11 sats)` (satellite count omitted until
  GNSS telemetry arrives).
- **Direct 1-tap capture (`MainViewModel.startCapture`, `DirectCapturePolicy`,
  `feature/capture/PinpointLockingCard.kt`):** the full-screen
  `LiveCaptureMapSheet` fly-in and the `LiveCaptureState`/`LiveCaptureConfirmation`
  reducer are DELETED. Capture tap → permission/Location-ON gates (the only
  failure prompts, each with a settings action) + non-blocking
  `SettingsClient.checkLocationSettings` → **Path A:** a fresh pinpoint in the
  buffer (≤ 6 s, ≤ 8.5 m) is persisted synchronously (`gpsSource =
  "fused_gps"`, weighted coordinate, honest refined accuracy) and the PPPoE
  Naming & Review Sheet opens with ZERO spinner and ZERO map animation
  (< 0.2 s). **Path B:** a compact, calm, NON-ANIMATED locking card
  (`Locking pinpoint location… ±13 m → ±6.2 m`) rides the already-running
  hot-lock stream (250 ms buffer polls, no extra radios) and locks the instant
  accuracy ≤ 8.5 m or two fresh fixes converge ≤ 5 m; at the 5 s cap the BEST
  available fix is persisted (buffer estimate, else the ≤60 s
  `getImmediateBestFix()` cascade, 4 s bounded) — there is NO "No GPS fix
  found" dead-end while any valid fix exists. A device that produced ZERO
  fixes keeps the calm card until the 15 s hard cap, then shows the honest
  retry prompt (coordinates are never fabricated, never (0,0)).
- **Silent tightening inside the open Review Sheet (`DraftRefinementPolicy`,
  `MainViewModel.startDraftRefinement`):** while the freshly captured draft
  sheet is open and `draftPinManuallyAdjusted == false`, accuracy missing or
  > 6.0 m keeps tightening silently from the active hot-lock buffer for up to
  12 s (was 15 s), persisting via `refineDraftCoordinates`
  (`WHERE isDraft = 1`) whenever `newAccuracy < currentAccuracy − 0.5 m`, and
  stopping immediately on Save / Close / Adjust Pin / `ON_PAUSE` / ≤ 5.5 m /
  the 12 s cap. `manual_pin`/`pin_adjusted` drafts are never touched. The
  sheet shows the prominent accuracy tier + refinement pills and the
  always-available **Review / Adjust Pin on Map** button (label updated in
  both languages) so the technician opens the map only to verify or fine-tune
  roof placement. Drafts re-opened from Saved/Export (engine not running)
  still get the bounded 12 s refinement stream, whose fixes are offered to
  the same buffer.
- **Crisp zero-animation map + Esri Clarity satellite
  (`OsmdroidTileSources`, `MapZoomPolicy`, `OsmMapView`, `MapScreen`,
  `PinAdjustMap`):** every multi-frame `animateTo` fly-in (recenter FAB,
  search-result select, Show-on-map, cluster tap, Pin-Adjust open) is
  replaced with crisp instant camera snaps — `setZoom(target)` →
  `setCenter(GeoPoint)` → `invalidate()` (`applyInstantCameraSnap`); the
  `MapCameraCommand.animate` flag is gone. Satellite Hybrid base upgrades to
  Esri's official free **World Imagery Clarity**
  (`https://clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}`,
  minZoom 0 / maxZoom 18, `{z}/{y}/{x}`), keeping
  `Reference/World_Boundaries_and_Places` (maxZoom 16) as the label overlay
  and classic World Imagery as the documented fallback.
  `MapZoomPolicy.viewMaxZoomFor` now clamps STRICTLY to native sharp zoom
  (Satellite/Clarity 18.0, Esri Street 16.0, Dark 15.0, OSM Street 19.0 —
  `ZOOM_OVERSCAN` deleted; the +1 level still stretched raster into soft
  blocks), and recenter / Show-on-map / Pin-Adjust default to the crisp
  `DEFAULT_DETAIL_ZOOM = 17.2` (was 18.5). `PinAdjustMap` keeps its v3.3.7
  H-3 pre-layout geometry guard (`isLayoutOccurred && width > 0 && height > 0`).
- **Tests:** new `RollingPinpointBufferTest` (rolling C/N0 + inverse-variance
  weighting, spike rejection, 8 s window / 6-sample cap, `isPinpointReady`
  boundaries ≤ 8.5 m & ≤ 6 s, converged-pair rule, empty/stale/mock handling,
  full `DirectCapturePolicy` matrix incl. the 5 s best-available fallback
  without any "no fix" outcome); `MapZoomPolicyTest`/`OsmdroidTileSourcesTest`
  pin the Clarity `{z}/{y}/{x}` URL + strict native ceilings + 17.2 default;
  `LocationCapturePolicyTest`/`LiveCapturePolicyTest`/`MapCameraCommandTest`
  updated for the 12 s cap, the > 6 m start rule and the removed fly-in flag.
  Device/CI verification is reported honestly per release (local vs hosted).

## v3.3.11 — zero-block fast map cache, premium pins, sensor-fused GPS (versionCode 26)

Responsiveness + precision release. No schema change (Room v3 untouched),
no new dependency, finalized coordinates immutable, direct-capture Path
A/B and silent draft tightening unchanged.

- **Fast tile cache (`PlusnetApp`, `OsmMapView`, `PinAdjustMap`,
  `OsmdroidTileSources`):** `cacheMapTileCount = 96` (was 18 — one FHD+
  screen needs ~15–20 tiles, so 18 evicted tiles on every pinch/pan),
  `tileDownloadThreads = 8`, queue 120, disk cache 120 MB / 90 MB trim,
  `expirationOverrideDuration` 14 days. Loading tiles paint a neutral
  surface (`#E9EEF2` / `#1C252C`, `loadingLineColor` transparent) at scale
  factor 1.0 with DPI scaling and no map repetition; every tile cache
  calls `ensureCapacity(96)`. The Map tab keeps ONE application-scoped
  `MapView` in `SharedMapTileMemory` (`setDestroyMode(false)`, never
  `onDetach()`-wiped — osmdroid's provider detach cleared the RAM cache),
  so Home ↔ Map switches render instantly from warm RAM/SQLite. Satellite
  Hybrid defaults to the fast `server.arcgisonline.com` World Imagery
  CDN (maxZoom 18); Clarity remains the documented alternate base.
- **Premium pins (`res/drawable/ic_map_pin*.xml`, `feature/map/MapMarkers.kt`):**
  layered teardrops — `#047857` border → `#059669` body → gloss → white
  badge with signal dot → elliptical ground shadow (2dp padding);
  selected 46×58dp with white double-ring + emerald halo; amber drafts
  `#D97706`/`#F59E0B`. At zoom ≥ 16.5 (`MapZoomPolicy.MICRO_LABEL_MIN_ZOOM`,
  debounced threshold crossing) each single pin carries a compact white
  PPPoE pill (slate text, emerald border, ≤12 chars, bounded LRU 48 in
  `MapPinArt`). Cluster badges layer a translucent halo → solid core →
  white ring → count. The blue dot adds a `#381A73E8` compass cone from
  the fused heading (`LocationOverlay`, 90° beam, canvas-angle mapped).
- **Sensor-fused GPS (`core/location/MotionSensorMonitor.kt`,
  `MotionClassifier.kt`, `SensorFusedKalmanFilter.kt`, `LocationProvider.kt`):**
  `SENSOR_DELAY_UI` linear-acceleration (accelerometer high-pass fallback)
  + gyroscope feed the pure rolling RMS classifier (1.2 s window;
  STATIONARY = accel RMS < 0.35 m/s² AND gyro RMS < 0.25 rad/s for ≥ 1.0 s);
  `TYPE_ROTATION_VECTOR` feeds the circularly-smoothed heading. The pure
  2D Kalman filter (tangent-plane, isotropic variance) uses `Q = 0.08`
  stationary / `Q = 4.5 m²/s` moving and rejects stationary multipath
  bounces (> 8 m jump, > 2.5 m/s implied speed, locked ≤ 12 m). `GnssStatus`
  counts used L5-band satellites (1164–1189 MHz, API 26+ guarded) for a
  1.35× weight at ≥ 2. `RollingPinpointBuffer` consumes the Kalman
  coordinate only when a real motion state is supplied; `UNKNOWN` keeps
  the exact v3.3.10 weighted pinpoint. Sensors start/stop with the
  hot-lock/refinement engines — `stopHotLockEngine()` unregisters sensors
  first, so zero background GPS/sensors survive `ON_PAUSE`.
- **UI polish:** `CustomerCard` splits timestamp and accuracy/category
  onto balanced rows/chips (no more mid-word truncation), consistent
  16dp corners; floating map search/layer cards carry hairline borders;
  Home + `PinpointLockingCard` breathing room increased.

## v3.3.12 — v3.3.11 audit fix release (versionCode 27)

Robustness + security hardening only. No schema change (Room v3 untouched),
no new dependency, finalized coordinates immutable, PPPoE-first workflow,
English default with Bangla toggle and emerald palette preserved.

- **STB-1 — MiniJson depth guard (`core/backup/MiniJson.kt`):** backup files
  are untrusted input; the hand-rolled parser now enforces a strict
  `MAX_NESTING_DEPTH = 128` ceiling (enter/exit counters around the
  object/array parsers) so deeply nested hostile JSON throws a clean
  `MiniJson.ParseException` — which `BackupSerializer.parse` maps to its
  normal `BackupParseException` dialog — instead of recursing into an
  uncatchable `StackOverflowError`. Real backups nest ~4 levels; the
  ceiling is unit-tested at the exact boundary (1k/5k/10k payloads).
- **STB-2 — bounded backup import (`core/backup/BackupImportLimits.kt`,
  `feature/settings/SettingsScreen.kt`):** import no longer slurps the whole
  file into a UTF-16 String unchecked. It first rejects an oversized file
  when the SAF provider advertises `OpenableColumns.SIZE` above the 50 MB
  cap, then streams the bytes through `readBoundedUtf8`, counting against
  the cap on every chunk before any String allocation — a lying/absent
  declared size cannot OOM a 2–3 GB phone. Oversized files surface a clean
  `BackupParseException` message.
- **SEC-1 — backup password strength (`core/backup/BackupCrypto.kt`,
  `feature/settings/SettingsScreen.kt`, `ui/strings/AppStrings.kt`):**
  `MIN_PASSWORD_LENGTH = 8` is enforced by `encrypt` (new encryption only);
  the export dialog's hint states the minimum bilingually and its confirm
  button stays disabled until met. `decrypt` deliberately keeps NO minimum —
  existing backups encrypted with older 4–7-character passwords remain
  importable (backward compatibility is a hard contract).
- **STB-3 — form state survival (`feature/customers/CustomerFormSheet.kt`):**
  the nine input states use `rememberSaveable` with the same initial-value
  keys (reset-on-record-change behavior unchanged), so rotation/process
  recreation no longer wipes typing. Photo staging flags stay plain
  `remember` (instance-scoped file staging).
- **STB-5 — startup update-cache sweep (`core/update/UpdateCacheSweep.kt`,
  `PlusnetApp.kt`):** `cacheDir/updates` is swept in the existing
  application-scoped `Dispatchers.IO` startup coroutine: every stale APK /
  `.part` file is deleted except the artifact named by the last validated
  cached manifest (a verified APK is session-scoped — `UpdateViewModel`
  re-downloads on demand). Pure keep-set logic is unit-tested.
- **SEC-3 / STB-6 — safe geo labels, bounded preview (`core/common/GeoUri.kt`,
  `ui/components/Intents.kt`, `feature/reports/ExportScreen.kt`,
  `core/database/CustomerLocationDao.kt`, `core/data/CustomerRepository.kt`,
  `app/MainViewModel.kt`):** the pure `GeoUri` builder percent-encodes
  `geo:` query labels outside the RFC 3986 unreserved set (Android's
  `Uri.encode` leaves `(`/`)` literal, which some maps apps mis-parse;
  Bangla/emoji are UTF-8 encoded with surrogate-pair handling). The Export
  preview uses a new bounded `LIMIT` DAO query (`getInRangeLimited`, same
  chronological order as `getInRange`) instead of loading the full range.

## v3.3.13 — Google Maps link 1-click add, share sheet, zero-server team sync (versionCode 28)

Feature release on the audit-hardened v3.3.12 base. No schema change (Room v3
untouched, zero migration, zero data loss), no new dependency, finalized
coordinates immutable, PPPoE-first workflow, English default with Bangla
toggle, emerald palette, `isMinifyEnabled = false`, `targetSdk = 34` and
`release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`
all preserved. `AppStrings` stays at **245 constructor parameters** (JVM
`copy$default` ceiling 255): every new string is an `AppStrings` extension in
`ui/strings/ExtraStrings.kt` keyed by `isBangla`/`AppLanguage`.

- **Smart location input (`core/location/LocationInputParser.kt`, pure,
  JVM-tested):** `parse(rawText)` extracts a pinpoint from ANY pasteable text
  in strict priority order — (1) exact Maps pin `!3d<lat>!4d<lng>`,
  (2) `q=`/`query=`/`ll=`/`destination=`/`center=` params (`%2C`-decoded),
  (3) `/@lat,lng` viewport, (4) DMS (`23°28'01.3"N 91°09'56.7"E`, N/S+E/W
  hemispheres), (5) raw decimal pair (comma/semicolon/space; both sides must
  carry a decimal point so message numbers like "Room 12, Flat 3" never
  match). Every candidate passes `Validation.isValidCoordinate` (NaN,
  Infinity, (0,0), out-of-range rejected; an invalid match falls through to
  the next priority). Short `maps.app.goo.gl` / `goo.gl` links (http or
  https) return `NeedsResolution(url)` only when no direct coordinate exists
  — direct text always wins (offline, higher precision).
- **SSRF-hardened resolver (`core/location/GoogleMapsLinkResolver.kt`):**
  the pure `GoogleMapsLinkPolicy` allowlist (EXACTLY `maps.app.goo.gl`,
  `goo.gl`, `google.com`, `www.google.com`, `maps.google.com`,
  `m.google.com`; HTTPS-only; no userinfo; port -1/443 only; no trailing-dot
  or lookalike hosts) is enforced on the initial URL AND every redirect
  `Location` header (resolved against the current URL) BEFORE connecting.
  The IO-only resolver follows redirects manually
  (`instanceFollowRedirects = false`, ≤5 hops, 5 s connect/read timeouts);
  a redirect URL carrying parseable coordinates short-circuits the resolve
  WITHOUT downloading the body; a final coordinate-less page is read at most
  64 KB (canonical/meta/embed/pin patterns) before an honest localized
  failure (`INSECURE_OR_DISALLOWED` / `NETWORK` / `LINK_NOT_FOUND` /
  `TOO_MANY_REDIRECTS` / `NO_COORDINATES` / `HTTP_ERROR`). Only the
  user-pasted link is ever sent — no customer data, generic User-Agent.
- **1-click UI + share sheet (`feature/home/PasteLocationSheet.kt`,
  `HomeHero.kt`, `HomeScreen.kt`, `MainActivity.kt`, `AndroidManifest.xml`,
  `ui/AppRoot.kt`):** Home gains a compact "Paste Link / Coords" action
  below Capture Location; the bottom sheet offers a 1-tap clipboard paste,
  a live validation preview (green check + coordinate pair for direct
  parses; debounced 600 ms "Resolving Google Maps link…" spinner + Retry for
  short links; honest no-coordinate hint for junk) and a **Continue to Save**
  CTA → `MainViewModel.savePastedLocation` persists a draft
  (`gpsSource = pasted_link`/`pasted_coords`, `accuracyMeters = null`) and
  opens the existing PPPoE Naming & Review Sheet (Review/Adjust Pin on Map
  included). `MainActivity` is now `singleTop` with an `ACTION_SEND` +
  `text/plain` intent-filter; shared text is consumed (`removeExtra`) in both
  `onCreate` and `onNewIntent`, handed to `MainViewModel.pendingSharedText`
  and opened pre-filled + auto-parsed exactly once by AppRoot.
- **Manual-placement safety (`core/location/ManualPlacementPolicy.kt`, pure,
  JVM-tested):** one rule for `manual_pin`, `pin_adjusted`, `pasted_link`,
  `pasted_coords`, `csv_import` — human-placed coordinates are never
  overwritten by live GPS refinement (`startDraftRefinement`, re-opened
  drafts), never nagged to roof-snap (`persistDraft`, `openDraftForNaming`,
  AppRoot highlight), and CSV-imported spreadsheet coordinates stay
  authoritative until the technician adjusts the pin.
- **Zero-server team sync — smart merge (`core/data/CustomerMergePolicy.kt`,
  pure, JVM-tested; `CustomerRepository.kt`, `CustomerLocationDao.kt`,
  `feature/settings/SettingsScreen.kt`):** identity = normalized PPPoE code
  (`Validation.normaliseCustomerCode`) with an `id` fallback when no code;
  matching IDs NEVER create duplicate rows (including two rows inside one
  import file). Field-level non-destructive fill for name/phone/address/
  notes/category/floorFlat/boxInfo: blank incoming never overwrites a
  populated existing value; both-populated conflicts prefer the newer
  `updatedAt`. Local `photoPath` is always kept; finalized coordinates stay
  immutable (only a still-draft existing row adopts incoming coordinates +
  accuracy + source; `isDraft` finalizes when either side is finalized).
  `planMerge` also regenerates colliding insert ids (ABORT-proof). The plan
  applies through `@Transaction applyMergePlan` (inserts + `@Update`
  full-row updates) in ONE Room transaction. Settings' backup preview gained
  a mode selector — **Smart Merge (Recommended for Team Sync)** default vs
  legacy Add-only (skip duplicates) — with the live summary
  `X new · Y merged/updated · Z unchanged`.
- **Bulk CSV (Excel) import (`core/backup/CsvImporter.kt`, pure, JVM-tested;
  `feature/settings/SettingsScreen.kt`):** Team Sync card → SAF picker
  (`.csv`/text types) → the same 50 MB hardening as backups (declared
  `OpenableColumns.SIZE` + streamed byte cap via `BackupImportLimits`) →
  RFC 4180 tokenizer (quoted fields, `""` escapes, embedded commas/newlines,
  CRLF/LF, BOM) → case-insensitive header aliases matching `CsvExporter`
  output + common ISP sheets (`PPPoE ID`/`Customer Code`/`ID`, `Name`,
  `Phone`/`Mobile`, `Latitude`/`Lat`, `Longitude`/`Lng`/`Lon`, `Address`,
  `Floor`/`Flat`, `Box`/`TJ Box`/`Splitter`, `Notes`/`Remarks`, `Category`;
  longer canonical header wins a field collision) → coordinate validation
  with honest invalid-row skip counts → `CustomerMergePolicy` in the same
  single transaction. Rows carry `gpsSource = csv_import`, null accuracy,
  `createdAt/updatedAt = now` (the spreadsheet is the newer data), and
  `isDraft` only when both code and name are blank.

## Known limitations

- ARM APKs only (`arm64-v8a`/`armeabi-v7a`) for minimum APK size; osmdroid itself is pure Java with no native library, so an x86 variant is feasible if ever needed.
- Esri/OSM raster tiles need internet and carry no SLA; there are no offline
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
