# AGENT.md — Plusweb Location: instructions for AI coding agents

> Read this file completely before changing any code. It is the permanent
> contract for this repository: a future agent must be able to understand
> the whole project and operate the release process from this file alone,
> without conversation history. If a change would violate a rule below,
> stop and raise it instead of silently deviating.

## 1. What this application is

**Plusweb Location** (package id `com.oneclick.locationfinder`) by
**Plusweb Solution Ltd.** (Founder: **Rafat**) is an
offline-first native Android app for one-tap customer GPS capture. A field
worker taps **Capture Location**, the GPS coordinate is saved instantly
(draft-first, before identity details are typed), the worker adds the required
**PPPoE / Customer ID** and an optional customer name,
and at day's end everything exports to professional **PDF/CSV/KML** or an
optional encrypted **backup**. The default embedded map uses keyless Esri
raster tiles with an OpenStreetMap fallback (osmdroid 2D Canvas, no API key); an
optional native Google Maps engine
can be enabled at build time with a non-committed key. Navigation uses
standard `geo:` intents into whatever maps app the user has.

**Core principle — THE PHONE IS THE SERVER, DATABASE AND PRIMARY
ENVIRONMENT.** There is no runtime backend, no cloud database, no accounts,
no telemetry and no sync. All essential features work with the network
completely disabled. The only remote host serves *update artefacts*
(`version.json` on GitHub `main` + signed APKs on GitHub Releases); it must
never store customer names, coordinates, notes or backups.

Target devices: low-end Android phones, limited RAM/storage, older Android
versions (minSdk 24 / Android 7.0), slow CPUs, unstable networks.

### Repository layout — what is the product?

| Path | Role |
|---|---|
| `native-app/` | **The product.** Native Kotlin + Jetpack Compose app, v3.3.13 (`versionCode 28`). All feature work belongs here. |
| Root web app (`src/`, `android/` Capacitor, `public/`, `shared/`) | **Legacy v2 reference only** (offline-first PWA/WebView, IndexedDB/Dexie, local multi-user auth). Do not revive the WebView UI as the product surface; do not delete it in passing. Its backup format must stay importable by the native app. |
| `docs/` | Older native-app notes (v3.0 era). Several details are superseded by the root docs — where they conflict, **the root docs and this file win**. |
| `Testing-APK/` | Local debug test-APK notes (`README-TESTING.md`, `SHA256.txt` tracked; the `.apk` binary itself is git-ignored). |
| `backups/` | Local APK backup archives. Git-ignored; never commit. |

Official repository: <https://github.com/rafat2003rm/Plusnet-Map-Location>
(default branch `main`). History timeline: versionCode 1 = v2 web app, 2 = v3.0.0
native, 3 = v3.1.0 native (MapLibre/OSM, debug-signed test APK), 4 = v3.2.0
(this file's release system), 5 = v3.2.1 (Plusweb Location rebrand + UI/UX),
6 = v3.2.2 (update error-state fix, System-default theme, UI polish pass),
7 = v3.2.3 (permanent auto-updater Main-thread fix + structured changelog UI,
60fps smoothness pass, surgical UI defect fixes, clean file organization),
8 = v3.2.4 (new logo/adaptive icons, phone numbers + Room v2
`MIGRATION_1_2`, long-press copy, CARTO/Esri map layers + clustering,
7-day Canvas chart, Play Protect hardening),
9 = v3.2.5 (Offline Precision GNSS Engine: hardware-GPS-only burst
averaging + foreground pre-warm, Satellite Pin-Adjust for drafts),
10 = v3.2.6 (same features; CI then exposed a `.gitignore` `data/` rule
swallowing `core/data/` sources since the native rewrite),
11 = v3.2.7 (both CI root causes fixed — first public production release),
12 = v3.2.8 (hybrid Fused + C/N0 GNSS precision, high-contrast/optional
Google map engines, English default, TextureView transition hardening),
13 = v3.2.9 (optional Raster Street basemap, Material Layers icon, converged
GPS averager, runCatching intent/PackageInstaller hardening with bilingual
fallbacks, optional dual update policy forceUpdate=false/min=12, raster/
averager/policy unit tests),
14 = v3.2.10 (clean retry of the same v3.2.9 feature set with the workflow
YAML indentation fixed; v3.2.9 tag was pushed but CI failed before
publishing and is never reused),
15 = v3.3.0 (keyless Esri raster maps, indoor Wi-Fi/roof-snap precision,
offline distance/Nearest sort, ISP identity fields + Room v3, private
WebP gate/pole photos, and one-tap KML export),
16 = v3.3.1 (PPPoE-first workflow, high-zoom map fix, background update notifications),
17 = v3.3.2 (PPPoE-only display fix, backup/export integrity, updater/photo/map/location stability audit),
18 = v3.3.3 (thermal GPS lifecycle fix, osmdroid 2D map migration replacing MapLibre, cross-tab pin isolation, adaptive 2-tier fast-lock GPS),
19 = v3.3.4 (blue-dot guard fix, my-location FAB restore, tile/pinch-zoom hardening, cold-start capture),
20 = v3.3.5 (indoor capture unblocked with fused-first precision + always-on hardware GNSS, false Wi-Fi-throttle warning removed, fused-first my-location FAB, osmdroid zoom buttons hidden),
21 = v3.3.6 (Google-Maps-quality vector map pins with cached marker bitmaps + count-badge clusters, GPS target FAB icon, clickable "GPS ready — tap to capture" pill, zoom-synced debounced clustering, sharp +1 over-zoom ceiling, explicit osmdroid onDetach leak fix, cleaner lintRelease),
 22 = v3.3.7 (v3.3.6 audit fix release: separator-insensitive PPPoE/Customer-ID duplicate detection + search, honest backup photo-exclusion notice, PinAdjustMap pre-layout (0,0) overwrite race fixed, tap-to-select pin highlight in place, ON_PAUSE capture-interruption message, update-cancel APK cleanup, startup orphan-photo/camera-temp sweep off the main thread, WorkManager keep rule, PPPoE-first search hints, no permanent skip on optional-update swipe, bounded cluster-badge LRU, DST-safe endOfDay, process-death-safe export, shared-export cache cleanup, smooth cluster tap zoom, strict MiniJson literals),
 23 = v3.3.8 (bounded 10 s Home/Map warm burst throttled 45 s + instant draft entry from fresh warm cache, fast 5 s indoor entry + 12 s spinner cap, silent 15 s live draft refinement with header pill + manual-adjust/save/pause/accuracy stop rules, unified 8 m/15 m accuracy tiers + Satellite Roof-Snap highlight, Play-Services-safe location settings resolution, blocking low-accuracy dialog removed, pure JVM policy tests),
 24 = v3.3.9 (instant live map capture killing the "No GPS fix found" dead-end: immediate-fix cascade ≤60 s any accuracy + 500 ms Fused stream with no 4 s/12 m/25 m gates, Satellite-Hybrid LiveCaptureMapSheet with auto-follow vs manual thumb override, 1-tap Confirm as fused_gps/manual_pin, pure LiveCaptureState/cascade JVM tests),
  25 = v3.3.10 (owner-approved foreground hot-lock pinpoint GPS — continuous ON_RESUME..ON_PAUSE fused+GPS+GnssStatus engine feeding the pure RollingPinpointBuffer, 100% radio teardown on pause/route-change/clear, zero background GPS — + direct 1-tap capture into the PPPoE Review Sheet: instant <0.2 s hot-lock path or a calm non-animated ≤5 s tighten card with best-available fallback (no dead-end while a fix exists), LiveCaptureMapSheet/LiveCaptureState/warm-burst machinery deleted, silent ≤12 s draft tightening from the buffer (>6 m start), crisp zero-animation Esri World Imagery Clarity satellite base with STRICT native zoom ceilings and 17.2 default detail zoom),
  26 = v3.3.11 (zero-block fast map cache — 96-tile RAM cache, 120 MB/14-day SQLite disk cache, shared MapView surviving tab switches, fast server.arcgisonline.com satellite CDN — + premium layered-emerald pins with zoomed-in PPPoE micro-labels and blue-dot compass beam, CustomerCard truncation polish, and the sensor-fused GPS engine: foreground-only accel/gyro/rotation-vector motion monitor + pure motion-adaptive 2D Kalman filter with stationary multipath rejection and L5 GNSS weighting, 100% sensor teardown in stopHotLockEngine()),
  27 = v3.3.12 (v3.3.11 audit fix release — strict MiniJson nesting-depth guard
  (128 levels, ParseException instead of StackOverflowError), bounded 50 MB backup
  import size cap (OpenableColumns.SIZE + streamed byte counting before any UTF-16
  allocation), 8-char minimum password for NEW backup encryption (decrypt/import stay
  backward-compatible with older backups), rememberSaveable customer-form inputs,
  startup sweep of stale cacheDir/updates APKs off the main thread (keep only the
  cached-manifest artifact), RFC 5870-safe geo: label encoding (percent-encoded
  parentheses via pure GeoUri), bounded LIMIT SQL slice for the 4-row export preview),
  28 = v3.3.13 (Google Maps link / coord 1-click add — pure LocationInputParser
  (pin/param/viewport/DMS/raw-pair priorities, strict coordinate validation) +
  SSRF-hardened GoogleMapsLinkResolver (HTTPS-only, exact host allowlist, manual
  ≤5-hop redirect following, coordinates-from-redirect-URL short-circuit, ≤64 KB
  body cap); PasteLocationSheet bottom sheet + ACTION_SEND text/plain share sheet
  (singleTop, EXTRA_TEXT consumed once); ManualPlacementPolicy guarantees pasted /
  CSV-imported coordinates are never GPS-refined; zero-server team sync — pure
  CustomerMergePolicy (normalised-PPPoE-ID zero-duplicate matching, field-level
  non-destructive fill, newer-updatedAt conflicts, protected photos + finalized
  coordinates, single Room transaction) with a Smart Merge default import mode,
  and a bounded 50 MB bulk CSV (Excel) importer with RFC 4180 parsing + header
  aliases. All new strings live in ui/strings/ExtraStrings.kt as AppStrings
  extensions — AppStrings stays at 245 constructor params (JVM ceiling 255)).
`versionCode` only ever increases. The display name changed from
Plusnet Map Location to Plusweb Location in v3.2.1; identity-critical
internals (package id, DB name, repo, asset filename, backup id) did not.

## 2. Technology stack (pinned — do not swap casually)

Native app (`native-app/`): Kotlin 1.9.24, Jetpack Compose (BOM 2024.06.00)
+ Material 3, Room 2.6.1 (KSP), optional Google Play Services fused location
with platform `LocationManager` GPS fallback, osmdroid 2D Canvas rendering
keyless Esri raster Street/Satellite/Dark sources plus an OpenStreetMap Street
fallback (no key, no billing), optional Google Maps Compose behind a
non-committed build-time key, Android `PdfDocument` PDF, hand-rolled CSV
writer, pure-Kotlin KML/MiniJson serializers, and JUnit 4 JVM tests.
WorkManager (`androidx.work:work-runtime-ktx:2.9.0`) for background update checks.
Toolchain: JDK 17, Android SDK 34, Gradle 8.2.1 wrapper, AGP 8.2.1.
No new dependency without justification (bundle size on low-end phones is a
feature); the update system deliberately adds **none** (HttpURLConnection +
`MiniJson` + coroutines already present).

Legacy web app: React 19 + TypeScript + Vite, Capacitor 6, Dexie/IndexedDB.
See `ARCHITECTURE.md` appendix if you must touch it; its tests
(`npm test`, `npm run typecheck`) must stay green if it is touched.

## 3. Native architecture & layer rules

```
native-app/app/src/main/java/com/oneclick/locationfinder/
  MainActivity.kt            single activity; hosts MainViewModel + UpdateViewModel
  PlusnetApp.kt              Application singletons (Room repo, location, prefs)
  app/MainViewModel.kt       capture state machine + screen state
  core/
    common/                  Validation, Format, GeoDistance, GeoUri (pure, unit-tested)
    database/                Room entity/DAO/AppDatabase (schema v3)
    data/                    CustomerRepository (all business rules)
                             + CustomerMergePolicy (pure, v3.3.13 smart merge)
    location/                LocationFix, BestFixSelector, RollingPinpointBuffer
                             + DirectCapturePolicy, MotionClassifier (pure),
                             SensorFusedKalmanFilter (pure, v3.3.11),
                             MotionSensorMonitor (foreground-only sensors),
                             LocationProvider (foreground hot-lock engine),
                             LocationInputParser + ManualPlacementPolicy (pure,
                             v3.3.13), GoogleMapsLinkResolver (IO-only, v3.3.13)
    permissions/             permission helpers
    preferences/             AppPreferences (language/theme/map camera)
    map/                     Esri/OSM raster config + MapProviderConfig
    address/                 AddressLookup + Nominatim (explicit-tap only, throttled)
    photo/                   CustomerPhotoStore (private WebP conversion)
    export/                  CsvExporter + KmlExporter (pure), PdfExporter (native)
    backup/                  MiniJson, BackupCrypto, BackupSerializer (pure*),
                             CsvImporter (pure, v3.3.13 bulk CSV import)
    update/                  UpdateManifest, UpdatePolicy, UpdateRepository,
                             UpdateChecker, UpdateChangelog, UpdateLog,
                             ApkDownloader, ApkVerifier, PackageInstaller,
                             UpdateViewModel  (see §7)
  feature/                   home/capture/map/customers/reports/settings/about/update
                             (home includes PasteLocationSheet — v3.3.13 link/coord
                             1-click add + share-sheet target)
  ui/                        theme, strings (AppStrings + ExtraStrings.kt extensions),
                             components, AppRoot
```

- **Pure logic** (`core/common`, `BestFixSelector`, `CsvExporter`, `KmlExporter`, `backup/*`
  incl. `CsvImporter`, `core/data/CustomerMergePolicy`, `core/location/LocationInputParser`
  + `ManualPlacementPolicy` + `GoogleMapsLinkPolicy`,
  `core/update` policy/manifest/verifier helpers) has no Android imports and
  stays JVM-unit-testable. Android-only code (`PdfExporter`, installer intent,
  `GoogleMapsLinkResolver`'s HTTP half, PackageManager archive inspection) is
  isolated and thin.
- **AppStrings JVM guard (permanent):** `AppStrings` carries 245 constructor
  parameters and the JVM `copy$default` ceiling is 255 — NEVER add a constructor
  parameter. New user-visible strings go into `ui/strings/ExtraStrings.kt` as
  `AppStrings` extension properties/functions keyed by `isBangla` (derived from
  `AppLanguage`), or into computed properties at the end of the class. Both
  languages must stay in parity.
- **Repository** owns every business rule (draft-first insert, validation,
  duplicate guard, import merge). Screens call ViewModels; UI never touches
  the DAO. The updater likewise goes ViewModel → checker/repository/verifier;
  screens only render `UpdateUiState`.
- **Room is the only store for records.** Schema changes = new
  `@Database(version)` + explicit `Migration`. **Never**
  `fallbackToDestructiveMigration` — it would erase customers.
- **v3.3.0 safety contracts:** schema v3 must retain explicit `MIGRATION_2_3`
  and empty-string defaults; finalized coordinates remain immutable; gate/pole
  photos stay in app-private storage and are not exposed by backup JSON; the
  indoor rooftop card may adjust only a draft; every osmdroid raster source
  declares an explicit `maxzoom`, and CARTO URLs are forbidden.
- **Capture workflow (do not break; v3.3.10 direct hot-lock capture):**
  Capture tap ⇒ permission/Location-ON gates (failure prompts ONLY for
  denied permission / Location OFF, each with a settings action;
  Play-Services-safe settings check never blocks) ⇒ **Path A:** if the
  foreground hot-lock buffer already holds a fresh pinpoint (age ≤6 s,
  accuracy ≤8.5 m), the weighted coordinate is persisted instantly and the
  PPPoE Naming & Review Sheet opens directly (<0.2 s — ZERO spinner, ZERO
  map fly-in; `LiveCaptureMapSheet` is deleted). **Path B:** while still
  warming, a compact non-animated locking card rides the hot-lock stream and
  locks on ≤8.5 m pinpoint or two converged fixes (≤5 m spread); at the 5 s
  cap the BEST available fix (buffer estimate, else the ≤60 s
  immediate-fix cascade) is persisted — there is NO "No GPS fix found"
  dead-end while any valid fix exists (the honest retry prompt only covers
  a device that produced ZERO fixes for the whole bounded window;
  coordinates are never fabricated, never (0,0), and never changed by
  edits). `CustomerRepository.createDraft` inserts the Room row
  (`isDraft=1`, `gpsSource = fused_gps` with the honest refined accuracy;
  PinAdjustMap moves stay `pin_adjusted`/`manual_pin`) *before* the PPPoE
  sheet appears. Dismissing the sheet, a crash or a restart keeps the
  coordinate. A capture request begins only on an explicit Capture tap.
  **Foreground hot-lock engine (owner-approved, v3.3.10):** continuous fused
  HIGH_ACCURACY (1 s/500 ms, FINE, never wait-for-accurate) + hardware
  GPS_PROVIDER (1 s) + `GnssStatus` may run ONLY on Home/Map between
  ON_RESUME and ON_PAUSE; the idempotent `stopHotLockEngine()` must tear
  down 100% of GPS/GNSS listeners the instant the app pauses, leaves
  Home/Map, or the ViewModel clears — zero background GPS, never a service,
  no WorkManager location polling. The Home pill stays honest
  (`Warming GPS… ±x m (n sats)` → `✓ Pinpoint Ready · ±x m (n sats)`).
  **Sensor-fused precision (v3.3.11):** the same engine lifecycle also owns
  the foreground-only `MotionSensorMonitor` (`SENSOR_DELAY_UI` linear
  acceleration/accelerometer-fallback + gyroscope + rotation vector);
  `stopHotLockEngine()` unregisters every sensor in the same teardown
  instant — zero background GPS *or sensors* after `ON_PAUSE`. The pure
  `MotionClassifier` + `SensorFusedKalmanFilter` feed stationary multipath
  rejection and motion-adaptive process noise into `RollingPinpointBuffer`;
  dual-frequency `GnssStatus` counts used L5 satellites (1164–1189 MHz,
  API 26+ guarded) for the 1.35× weight at ≥2. `UNKNOWN` motion (no sensors)
  keeps the exact v3.3.10 weighted pinpoint.
  Live draft refinement (v3.3.10) runs only while the unnamed-draft sheet is
  open with accuracy missing or >6 m, is bounded to 12 s, consumes the
  hot-lock buffer (a bounded extra stream serves drafts re-opened from
  Saved/Export), accepts only strictly better fixes
  (`newAccuracy < current − 0.5 m`), updates only `isDraft = 1` rows, never
  touches `manual_pin`/`pin_adjusted` drafts, and stops on Save/close,
  manual pin adjust, pause, or `<= 5.5 m`; finalized coordinates stay
  immutable.
  **Paste-by-link input path (v3.3.13):** a technician can also add a
  pinpoint WITHOUT GPS — Home's "Paste Link / Coords" action or the Android
  share sheet (`ACTION_SEND` text/plain from WhatsApp / Google Maps) opens
  `PasteLocationSheet`, which parses any pasted text (Maps pin/param/
  viewport/DMS/raw pair via the pure `LocationInputParser`) or safely
  resolves a short Maps link (`GoogleMapsLinkResolver`, IO-only, HTTPS-only
  + host allowlist). **Continue to Save** persists a draft with
  `gpsSource = pasted_link` / `pasted_coords`, `accuracyMeters = null` and
  opens the same PPPoE Naming & Review Sheet. `ManualPlacementPolicy`
  (`manual_pin`, `pin_adjusted`, `pasted_link`, `pasted_coords`,
  `csv_import`) is the single rule that keeps human-placed coordinates out
  of GPS refinement and roof-snap nagging everywhere. Team sync imports
  (Settings) merge through the pure `CustomerMergePolicy` in ONE Room
  transaction: normalized-PPPoE-ID zero-duplicate matching, field-level
  non-destructive fill, newer-`updatedAt` conflict resolution, protected
  local photos and finalized coordinates.

## Project Structure, File Organization & Code Hygiene Rules (Mandatory for All Future AI Agents)

This section is permanent. It applies to every future change in `native-app/`
unless a later, explicitly approved architecture decision replaces it.

### Folder / package placement

- `native-app/app/src/main/java/com/oneclick/locationfinder/`
  - `MainActivity.kt`, `PlusnetApp.kt` — process/activity bootstrap only.
  - `app/` — Activity-scoped ViewModel/state machines only
    (`MainViewModel`); no screens or reusable UI components here.
  - `core/common/` — pure validation/formatting helpers (no Android imports;
    JVM-tested). Formatters must be cached/reused, never allocated per item.
  - `core/database/` — Room entity/DAO/database only.
  - `core/data/` — `CustomerRepository` business rules only.
  - `core/location/`, `core/permissions/`, `core/preferences/`, `core/map/`,
    `core/address/` — platform services behind thin wrappers.
  - `core/export/` — PDF/CSV/KML generation (pure logic separate from Android PDF).
  - `core/photo/` — app-private customer photo conversion and cleanup.
  - `core/backup/` — `MiniJson`, crypto and backup serializer (pure/testable).
  - `core/update/` — updater policy/parser/checker/repository/downloader/
    verifier/installer/ViewModel and diagnostics. Android-only halves stay
    thin; decisions stay pure and unit-tested.
  - `feature/<screen>/` — one folder per user destination. Split large screen
    files into focused files — e.g. `MapScreen.kt` (lifecycle/state),
    `MapSearchBar.kt` (search UI), `MapSheets.kt` (sheets/attribution),
    `MapMarkers.kt` (style/GeoJSON/pins); `home/HomeScreen.kt` +
    `home/HomeHero.kt`; `feature/update/MandatoryUpdateScreen.kt`,
    `OptionalUpdateSheet.kt`, `UpdateUi.kt` (shared pill/error helpers).
  - `ui/theme/` — pure design tokens only (`Color.kt`, `Theme.kt`, `Type.kt`/
    shapes if added). No unrelated colors outside this package.
  - `ui/components/` — reusable design-system components shared by ≥2 features
    (`AppCard`, `StatCard`, `SectionTitle`, `CustomerCard`,
    `UpdateChangelogCard`, intents helpers).
  - `ui/strings/AppStrings.kt` — every user-visible string in **both** Bangla
    and English. No hardcoded UI text in screens/components.
  - `ui/AppRoot.kt` — shell/navigation/overlays only; destination UI lives in
    `feature/<screen>/`.
- Tests mirror production packages under
  `native-app/app/src/test/java/com/oneclick/locationfinder/...` and use
  hand-written fakes (no new test framework without justification).

### Prohibitions

- Do **not** dump unrelated composables into one mega-file, append new screens
  to existing monoliths, or leave dead/temp/experimental files behind. Split
  by responsibility and remove/obsolete code in the same change.
- Do **not** hardcode colors outside `ui/theme/`, strings outside
  `ui/strings/AppStrings.kt`, or duplicate shared components that belong in
  `ui/components/`.
- Do **not** perform blocking network/file/SharedPreferences/Room I/O on the
  Main thread — including inside `viewModelScope` (Main-bound) without an
  explicit `withContext(Dispatchers.IO)`/repository-internal IO hop. A
  `suspend` modifier alone never changes threads (v3.2.3 root-cause rule).
- Do **not** swallow exceptions silently in platform/updater code: map them to
  a precise state, persist a non-sensitive diagnostic where useful, and log
  via the module's logger (never log secrets or customer data).
- Do **not** move/rename contract paths used by tooling:
  `native-app/app/build.gradle.kts`, repo-root `version.json`,
  `Testing-APK/Plusweb-Location-vX.Y.Z-debug.apk`, `scripts/*.ps1`,
  `.github/workflows/release-apk.yml` expectations. Verify before any move.

### Mandatory UI quality checklist

- No duplicate screen titles, brand headers, version lines, or duplicate
  primary actions (e.g. one Navigate affordance per card).
- No orphan unit wraps: accuracy/coordinate labels use non-breaking units
  (`Format.accuracyUi`, `\u00A0`) and single-line ellipsis where required.
- Paired buttons have equal height (`IntrinsicSize.Min` + `heightIn(min=48.dp)`
  or stronger), concise labels, `maxLines=1`, `softWrap=false` where needed.
- Every `LazyColumn`/`LazyRow` uses stable `key = { it.id }` (or an equally
  stable id) **and** `contentType`; filtering/sorting/formatting is hoisted to
  ViewModel/`remember`, formatters are cached.
- Bottom navigation uses singleTop + save/restore state, transitions stay
  snappy (≤~200 ms for tabs) and respect reduced-motion.
- Verify Light **and** Dark (System/Light/Dark) contrast using theme tokens;
  keep the emerald brand tone unchanged.
- Bangla + English parity for every new/changed string; Bangla-safe line
  heights; data digits remain Latin where exports require it.
- Run `:app:testDebugUnitTest` and `:app:lintRelease`; report honestly what
  was/was not verified (local vs device vs CI) and stop at Stage 1 unless the
  exact Stage-2 approval phrase is given.

## 4. Offline-first rules (hard constraints)

- GPS capture, saving, search, notes, distance badges/Nearest sort, private
  photo processing, PDF/CSV/KML, backup/restore, themes, settings and the
  map-area marker list all work with networking disabled.
- Network surfaces are limited to degradable map/address/update/link requests:
  (1) Esri raster map tiles with an OpenStreetMap Street fallback and
  OpenFreeMap-hosted font glyphs for cluster counts, (2) explicit-tap
  Nominatim reverse geocode (coordinates only, ≤1 req/s, cached into the
  record), (3) the update check/download in §7 (public static files only),
  and (4) v3.3.13 Google Maps short-link resolution — ONLY when the user
  explicitly pastes/shares a `maps.app.goo.gl` / `goo.gl` link and taps
  Continue: strict HTTPS-only + exact host allowlist enforced on every hop,
  manual ≤5-hop redirect following, ≤64 KB body read, generic User-Agent.
  The only thing ever sent is the user-pasted link itself — never customer
  names, coordinates, notes or backups. Offline the sheet degrades honestly
  (resolved-link error + retry; direct coordinate parses keep working with
  zero network). A build with a Google Maps key may additionally contact
  Google for its optional native map engine.
- The update check must never send customer names, coordinates, notes,
  backup files or any personal record anywhere. It is one HTTPS GET of
  `version.json`, and later one HTTPS GET of the release APK, with a generic
  User-Agent and no body/cookies/identifiers.
- Offline update behaviour: check on startup; recheck on foreground with
  6-hour throttling; always request fresh manifest content (no-cache
  headers); cache the last *validated* manifest; no manifest ever fetched +
  offline ⇒ local use proceeds ungated; a previously validated *mandatory*
  manifest keeps the gate until the update is installed.

## 5. UI / i18n rules

- Material 3, edge-to-edge, bottom nav (Home/Map/Saved/Export), Settings
  from the top bar. The floating map layer switcher exposes Street, Dark
  Street and Satellite Hybrid explicitly. No web-dashboard patterns, no heavy animation.
- **English is the default language** on fresh installs; Bangla is one toggle away. Every
  user-visible string lives in `ui/strings/AppStrings.kt` and **must be
  added to both the Bangla and English instances**. Data digits stay Latin.
- Touch targets ≥48dp; haptics only where the existing code does (capture
  success). Keep new screens scrollable and usable one-handed.

## 6. Security rules (non-negotiable)

- **Never commit secrets:** no tokens (GitHub or otherwise), API keys,
  keystores (`*.jks`, `*.keystore`, `*.p12`, `*.pem`, `*.key`,
  `keystore.properties`), passwords, `.env` files, `local.properties`, APK
  binaries, or customer data. Root `.gitignore` enforces this; `.env.example`
  is the only tracked env-style file. If a real credential ever appears in
  the tree or history, stop, do not reproduce it, and report it redacted.
- Passwords for backups: PBKDF2-HMAC-SHA256 (210k) → AES-256-GCM; never log
  passwords, coordinates payloads beyond titles, or session data.
- CSV keeps its formula-injection neutralisation; validation happens at the
  repository boundary (name ≤120, notes ≤10,000, category ≤60, address ≤500,
  customer code ≤64, floor/flat ≤120, box/splitter ≤200).
- Be honest about limits (see `SECURITY_PRIVACY.md`): local data cannot
  resist a rooted/unlocked device; Esri, OpenStreetMap, and the font service
  have no SLA; **updates are
  never silently installed** — a third-party app cannot do that on stock
  Android, and this app must not pretend otherwise.
- Production release signing secrets exist only as GitHub Actions repository
  secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`,
  `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`) plus the owner's
  offline keystore backup. The keystore is generated **once** by the
  owner — never regenerate per release, never commit it, never print it.
  Full procedure: `RELEASE_GUIDE.md`.

## 7. In-app automatic update system (`core/update/`)

Manifest URL (the only trusted source):
`https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json`
(schema in `RELEASE_GUIDE.md` / `version.json`).

- `UpdateManifestParser` (pure): strict validation — `schemaVersion == 1`,
  applicationId must equal `com.oneclick.locationfinder`, semver versionName,
  `releaseTag == "v"+latestVersionName`, 64-hex SHA-256, parseable UTC
  `publishedAt`, and the APK URL must be *exactly* the trusted GitHub
  Releases URL for this repo+tag
  (`https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/<tag>/Plusnet-Map-Location-<tag>.apk`).
  Anything else is rejected whole.
- `UpdatePolicy` (pure): **mandatory iff** `forceUpdate == true` **and**
  `installedVersionCode < minimumSupportedVersionCode`. Never force an
  older/equal version. Expiry policy: a manifest is rejected only if
  malformed or future-dated by >48 h (it otherwise remains the latest until
  a newer release replaces it — no age-out). The initial all-zero-checksum
  placeholder manifest is recognised before the future-dated check and
  always decides UP_TO_DATE (never a download/gate; the verifier rejects
  it too). Failure kinds stay distinct — transport `NETWORK_OFFLINE`,
  HTTP 404/410 `MANIFEST_NOT_AVAILABLE`, other non-2xx/TLS `HTTP_ERROR`,
  `INVALID_MANIFEST`, `UNKNOWN` — never collapse non-network failures
  into "no internet", and never add a `ConnectivityManager` pre-check.
- `UpdateRepository` / `UpdateChecker`: HTTPS fetch with no-cache headers,
  validated-manifest cache fallback, startup + throttled-foreground checks.
  **Threading contract (v3.2.3 fix):** `viewModelScope` is Main-bound, so the
  repository confines every blocking step (network fetch, JSON parse/cache
  I/O) to `Dispatchers.IO` internally; never call the blocking HTTPS helper
  from a Main-bound caller without that hop. `CancellationException` is always
  rethrown. Every mapped failure is logged via `UpdateLog` (`PluswebUpdater`)
  and carries a short non-sensitive `errorDetail` (exception class / HTTP
  status) for the UI — never swallow exceptions silently.
- `ApkDownloader`: HTTPS streaming to `cacheDir/updates/*.part` → atomic
  rename, byte-level progress (`UpdateDownloadProgress` fraction + bytes), size
  sanity cap; retry = call again.
- `ApkVerifier`: before any installer intent — SHA-256 equals manifest,
  package id matches, APK versionCode ≥ manifest latest, and signing-cert
  SHA-256 equals the *installed* app's cert. Any failure deletes/rejects
  the file; an unverified APK is never opened. PackageManager calls are
  wrapped by the ViewModel so unexpected runtime exceptions map to
  `INVALID_APK` instead of escaping the coroutine.
- `PackageInstaller`: hands the verified APK to the system installer
  (`application/vnd.android.package-archive` via FileProvider) and guides
  the user to Settings → "Install unknown apps" when
  `canRequestPackageInstalls()` is false. User approval is always required.
- `UpdateViewModel` + `feature/update/` (`MandatoryUpdateScreen.kt`,
  `OptionalUpdateSheet.kt`, `UpdateUi.kt`): while mandatory, `AppRoot` renders
  **only** `MandatoryUpdateScreen` (version pill, structured changelog card,
  byte-level progress, Download/Install/Retry, offline messaging — no dismiss
  button, Back blocked). Optional releases show a skippable Material 3 bottom
  sheet ("Later" stores that exact versionCode in `update_prefs` and does not
  nag again for it). Settings has a manual "Check for updates" card with
  up-to-date icon/status, last-checked timestamp and subtle error detail.

## 8. Build, test, run commands

```powershell
cd native-app
.\build.ps1                                   # unit tests + debug APK (this PC: JDK17/SDK under D:\android-toolchain)
.\build.ps1 testDebugUnitTest                 # JVM unit tests only
.\build.ps1 lintRelease assembleRelease       # lint + release APK (unsigned locally without signing env)
```
CI equivalents: `:app:testDebugUnitTest`, `:app:lintRelease`,
`:app:assembleRelease` (signed when the four env vars in §6 are present;
see `app/build.gradle.kts`). Legacy web (only when touching it):
`npm test`, `npm run typecheck`, `npm run build` (Node 22).

Testing rules: new pure logic ⇒ JVM tests in `app/src/test/...` (see
`core/update/*Test.kt` for the pattern: manifest rejection matrix, policy
gate matrix, checker offline/cache behaviour with fakes, SHA-256 vectors).
Never weaken/delete tests to go green. Never claim device/emulator/GitHub
Actions verification you did not actually perform — distinguish local runs
from hosted runs in every report.

## TWO-STAGE APPROVAL-GATED RELEASE PROTOCOL (v3.2.1+, mandatory)

**Product identity (exact, everywhere):** Plusweb Location · Plusweb Solution Ltd. · Founder: Rafat.
Package `com.oneclick.locationfinder`, Room DB name, GitHub repo
`rafat2003rm/Plusnet-Map-Location`, the release-asset filename
`Plusnet-Map-Location-<tag>.apk`, and the backup-format id
`plusnet-map-location` are internal compatibility contracts and do **not**
change with the display rebrand — changing them would break updates,
backups, or the updater URL validation.

**Critical rule: never publish, deploy, tag as a production release, or
distribute an unapproved production build.** Preparing a testing build is
never permission to publish.

### Trigger phrases

| Owner says | Means |
|---|---|
| `"নতুন ভার্সন রিলিজ করো"` / `"Release new testing version"` | **Stage 1 only** — prepare a local Testing APK. Do not tag, push, publish, or touch `version.json`. |
| `"Approve and publish version X.Y.Z"` | **Stage 2** — publish exactly that approved candidate (after re-verification). The version in the phrase must match the candidate. |

### Stage 1 — Prepare a testing release (`scripts/prepare-release.ps1`)

1. Inspect Git status and uncommitted changes (never silently discard work).
2. Choose the version bump; update `versionName` + monotonically increased
   `versionCode` in `native-app/app/build.gradle.kts` (never reuse a code).
3. Add the `CHANGELOG.md` `## [X.Y.Z]` section; sync docs.
4. Run unit tests + `lintRelease` (failures stop the stage).
5. Build the local testing APK (`assembleDebug`).
6. Verify package id + version via `aapt dump badging`; verify signature via
   `apksigner verify --print-certs`; compute SHA-256.
7. Save as `Testing-APK/Plusweb-Location-vX.Y.Z-debug.apk` (previous testing
   APKs are preserved, never overwritten), update `Testing-APK/SHA256.txt`,
   and write `Testing-APK/TESTING-REPORT-vX.Y.Z.md`.
8. Report version + changes + checksum and **stop**. Do not create/push a tag.
   Do not modify the public `version.json` or its minimum supported version.

### Stage 2 — Explicit owner approval → publish (`scripts/publish-approved-release.ps1`)

Only after the owner tests the Stage-1 APK on their device and replies
exactly `Approve and publish version X.Y.Z`:

1. Verify the approved APK in `Testing-APK/` still hashes to the approved
   SHA-256; verify repo state, branch `main`, `versionName`/`versionCode`,
   and that tag `vX.Y.Z` does not already exist locally or on `origin`.
2. Re-run mandatory tests + lint.
3. Build the signed production APK (local signing env, or GitHub Actions
   repository secrets after the tag push — workflow fails safely if secrets
   are missing). Verify production signing, package, version, SHA-256.
4. Commit approved changes, push `main` (plain push only), create + push the
   annotated tag `vX.Y.Z`.
5. Monitor the GitHub Actions `Release APK` run to green; verify the signed
   public APK asset + `SHA256.txt` on the GitHub Release.
6. The workflow then updates `version.json` on `main` using
   `release-policy.json` (v3.3.1: `forceUpdate=false`,
   `minimumSupportedVersionCode=12`; future mandatory releases change that
   policy deliberately), with the real APK URL + SHA-256 and the real
   changelog section, and verifies the raw manifest URL. Verify it again
   outside the workflow.
7. Report the final public release URL. If any step fails, stop and report.

### If a pushed tag's CI fails before publishing

Never move, delete or reuse a tag that points at an unreleased/failed
commit. Fix the cause on `main`, then bump cleanly to the next patch
(e.g. v3.2.9 failed CI -> v3.2.10/versionCode 14) and run Stage 1/2 again
with the new approval phrase and SHA. The failed tag may remain as a
historical marker, but it must not become live or be overwritten.

### Never

- Publish/tag/deploy/push a release without the exact approval phrase for
  that version; never publish a different APK than the approved candidate.
- Reuse a release tag or `versionCode`; force-push any ref; rewrite history.
- Commit keystores, passwords, tokens (incl. in remote URLs), `.env`, APK
  binaries (except the git-ignored `Testing-APK/*.apk` local copies), or
  customer data. Scripts never embed/request/print tokens; CI uses the
  built-in `GITHUB_TOKEN`; signing secrets live only in GitHub secrets.
- Hand-edit `version.json` to point at an unpublished asset, or lower the
  public minimum at Stage 1.
- Generate a replacement production signing key for an existing production
  app — the same permanent keystore signs every production release.
- Claim device/CI verification that was not actually performed.

If signing secrets or an essential approval are missing, identify the
blocker and stop at the safe point (`RELEASE_GUIDE.md` §One-time signing setup).

### Local debug/testing APK vs signed public production APK vs mandatory update

- **Local debug/testing APK** (`assembleDebug`, `Testing-APK/`): Android Debug
  certificate, on-phone QA only. The v3.1.0 test signer SHA-256 is
  `51:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5`.
  Same-signer test builds upgrade in place; never attach one to a GitHub Release.
- **Signed public production APK** (approved tag push → `release-apk.yml`):
  stable production key from GitHub secrets, verified, published as a GitHub
  Release asset (`Plusnet-Map-Location-<tag>.apk` + `SHA256.txt` — filename
  kept for updater compatibility). The first production release could not
  install over debug-signed test builds (backup/uninstall/reinstall/import
  migration, `RELEASE_GUIDE.md` §Signing migration); thereafter same-signer
  upgrades install in place, records intact.
- **Update policy**: `release-policy.json` is the single source for the
   live manifest (`forceUpdate` + `minimumSupportedVersionCode`). v3.3.9 is
  optional (`false` / `12`), so updates below 12 are skippable; a forced
  release below the minimum still uses the mandatory gate. The workflow
  derives `version.json` from the committed `release-policy.json` and the
  tagged release's bulleted changelog. The v3.2.9 tag was pushed but its CI
  failed before publishing, so it was never reused; v3.2.10 is that clean
  retry.

  The workflow fails if the generated `version.json` does not match the policy.
- **Mandatory update**: when the committed policy is `forceUpdate=true`
  and an installed build is below `minimumSupportedVersionCode`, the
  non-dismissable gate replaces normal use. The app verifies
  SHA-256/package/version/signer and Android's installer still requires
  user approval — nothing installs silently, and local customer-location
  features never depend on the server.


### Documentation sync rule

Every behaviour/architecture change updates the affected docs in the same
change: `ARCHITECTURE.md`, `SECURITY_PRIVACY.md`, `TESTING_QA.md`,
`RELEASE_GUIDE.md`, `CHANGELOG.md`, this file when rules change, `README.md`
when user-visible behaviour changes, and the matching `docs/` mirror when
it would otherwise contradict them.

### Concise task checklist for agents

1. Inspect the touched area + its tests first; preserve unrelated behaviour.
2. Implement in the right layer (pure → repository → ViewModel → UI),
   validate at the boundary, mirror every string in Bangla + English.
3. Add/extend tests, run unit tests + lint (+ typecheck/build if web touched).
4. Verify builds honestly (local vs device vs hosted CI — say which).
5. Sync docs + CHANGELOG. Report what was tested, what was not, and blockers.
