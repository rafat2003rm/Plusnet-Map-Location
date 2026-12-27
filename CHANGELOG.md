# Changelog

All notable changes to Plusweb Location are recorded here.
Format follows [Keep a Changelog](https://keepachangelog.com/); versions use
the Android `versionName` in `native-app/app/build.gradle.kts`
(`versionCode`s increase monotonically: 1 = v2 web app, 2 = v3.0.0,
3 = v3.1.0, 4 = v3.2.0, 5 = v3.2.1, 6 = v3.2.2, 7 = v3.2.3, 8 = v3.2.4, 9 = v3.2.5, 10 = v3.2.6, 11 = v3.2.7, 12 = v3.2.8, 13 = v3.2.9 (feature candidate; tag pushed, CI failed on workflow YAML), 14 = v3.2.10 (clean workflow fix, same features), 15 = v3.3.0 (ISP field power pack), 16 = v3.3.1 (PPPoE-first workflow, high-zoom map fix, background update notifications), 17 = v3.3.2 (PPPoE-only display fix and stability audit), 18 = v3.3.3 (thermal GPS lifecycle fix, osmdroid 2D map migration, cross-tab pin isolation, adaptive fast-lock), 19 = v3.3.4 (blue-dot guard fix, my-location FAB restore, tile/pinch-zoom hardening), 20 = v3.3.5 (indoor capture unblocked with fused-first precision + hardware GNSS, Wi-Fi warning fix, hidden osmdroid zoom buttons), 21 = v3.3.6 (Google-Maps-quality map pins, count-badge clusters, GPS FAB icon, clickable capture pill, zoom-synced clustering, sharp +1 over-zoom ceiling, osmdroid onDetach fix), 22 = v3.3.7 (v3.3.6 audit fix release), 23 = v3.3.8 (warm burst + instant/fast capture, live draft refinement, unified accuracy tiers, location-settings resolution, no blocking low-accuracy dialog), 24 = v3.3.9 (instant live map capture: immediate-fix cascade + 500 ms Fused stream, no GPS-fix dead-end, auto-follow/manual pin confirm), 25 = v3.3.10 (foreground hot-lock pinpoint GPS + direct capture to PPPoE review sheet, no map fly-in, crisp Esri Clarity map), 26 = v3.3.11 (zero-block fast map cache, premium pins/PPPoE micro-labels/compass beam, sensor-fused Kalman GPS engine), 27 = v3.3.12 (v3.3.11 audit fix release: MiniJson depth guard, backup import size cap, 8-char minimum backup password, rememberSaveable forms, startup update-cache sweep, geo: label encoding, bounded export preview), 28 = v3.3.13 (Google Maps link / coord 1-click add, Android share sheet, zero-server PPPoE smart merge + bulk CSV import)). The native app in `native-app/` is the product;
the root web app below is the legacy v2 reference line.

## [3.3.13]

Google Maps link / coord 1-click add, Android share sheet, and zero-server team sync (PPPoE smart merge + bulk CSV import) — all on top of the v3.3.12 audit-hardened base. No Room schema change (schema v3 untouched, zero migration, zero data loss), no new dependency, finalized coordinates remain immutable, PPPoE-first workflow, English default with Bangla toggle, emerald palette, `isMinifyEnabled = false`, `targetSdk = 34`, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }` are all preserved. `AppStrings` stays at 245 constructor parameters (JVM `copy$default` ceiling 255) — every new string lives in `ui/strings/ExtraStrings.kt` as an `AppStrings` extension keyed by the language flag.

- **Smart location input parser (`core/location/LocationInputParser.kt`, pure + JVM-tested):** technicians can add a pinpoint from ANY pasteable text — a raw `23.467039, 91.165739` pair (comma / semicolon / space separated), a whole WhatsApp message containing one, a full Google Maps URL, or a DMS string like `23°28'01.3"N 91°09'56.7"E`. Strict priority order: exact Maps pin (`!3d…!4d…`) → coordinate query params (`q=`/`query=`/`ll=`/`destination=`/`center=`, `%2C`-decoded) → `/@lat,lng` viewport → DMS → raw decimal pair. Every candidate passes `Validation.isValidCoordinate` (NaN/Infinity/(0,0)/out-of-range rejected, invalid matches fall through); integer-only pairs never match, so ordinary message numbers are safe.
- **SSRF-hardened short-link resolver (`core/location/GoogleMapsLinkResolver.kt`):** `maps.app.goo.gl` / `goo.gl` links are detected as `NeedsResolution` and resolved ONLY on `Dispatchers.IO` with strict HTTPS-only + an exact host allowlist (`maps.app.goo.gl`, `goo.gl`, `google.com`, `www.google.com`, `maps.google.com`, `m.google.com`) enforced on the initial URL AND every redirect `Location` header before connecting (userinfo tricks, lookalike domains, non-443 ports, trailing-dot hosts all rejected). Redirects are followed manually (`instanceFollowRedirects = false`, max 5 hops, 5 s connect/read timeouts); the moment a redirect URL carries parseable coordinates the resolver stops WITHOUT downloading the page body, and a final coordinate-less page is read at most 64 KB (canonical/meta/embed/pin patterns) before an honest localized error.
- **1-click "Paste Link / Coords" + Android share sheet (`feature/home/PasteLocationSheet.kt`, `HomeHero.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `AppRoot.kt`):** a compact action below Capture Location opens a bottom sheet with a paste button, instant live validation preview (green check + `23.467039, 91.165739` for direct parses, "Resolving Google Maps link…" spinner for short links, honest no-coordinate hint for junk), and a **Continue to Save** CTA that persists a draft (`gpsSource = pasted_link` / `pasted_coords`, `accuracyMeters = null`) and opens the existing PPPoE Naming & Review Sheet (Review/Adjust Pin on Map included). A new `ACTION_SEND` + `text/plain` intent-filter (with `singleTop`) lets WhatsApp / Google Maps "Share location" open the same sheet pre-filled and auto-parsed — `EXTRA_TEXT` is consumed in both `onCreate` and `onNewIntent` so rotation never re-triggers it.
- **Manual-placement safety (`core/location/ManualPlacementPolicy.kt`, pure + JVM-tested):** one rule — `manual_pin`, `pin_adjusted`, `pasted_link`, `pasted_coords` and `csv_import` coordinates were placed by a human, so live GPS refinement NEVER overwrites them, no roof-snap nag appears for the technician's own placement, and draft refinement skips them everywhere (capture path, re-opened drafts, AppRoot highlight).
- **Zero-server PPPoE smart merge (`core/data/CustomerMergePolicy.kt`, pure + JVM-tested; `CustomerRepository.kt`, `CustomerLocationDao.kt`, `SettingsScreen.kt`):** backup import gains a mode selector — **Smart Merge (Recommended for Team Sync)** is the default alongside the legacy Add-only (skip duplicates) mode, with a live preview summary `X new · Y merged/updated · Z unchanged`. Matching uses `Validation.normaliseCustomerCode` (`PNCM059` == `pncm-059` == `pncm 059`; id fallback when no code), so a matching PPPoE ID NEVER creates a duplicate row (not even between two rows of the same file). Field-level non-destructive fill: blank incoming never overwrites a populated existing value (name, phone, address, notes, category, floorFlat, boxInfo); conflicting values prefer the newer `updatedAt`. Local `photoPath` is always kept; finalized coordinates stay immutable (only a still-draft existing row may adopt incoming coordinates). The whole plan applies inside ONE Room transaction (`@Transaction applyMergePlan`), so an import can never half-apply.
- **Bulk CSV (Excel) import (`core/backup/CsvImporter.kt`, pure + JVM-tested; `SettingsScreen.kt`):** a new Team Sync card imports ISP spreadsheets via the SAF picker (`.csv` / text types) with the same 50 MB hardening as backups (declared `OpenableColumns.SIZE` + streamed byte cap before any UTF-16 allocation). RFC 4180 quoting (embedded commas/quotes/newlines, CRLF/LF, BOM), case-insensitive header aliases matching our own `CsvExporter` output plus common ISP sheets (`PPPoE ID`/`Customer Code`/`ID`, `Name`, `Phone`/`Mobile`, `Latitude`/`Lat`, `Longitude`/`Lng`/`Lon`, `Address`, `Floor`/`Flat`, `Box`/`TJ Box`/`Splitter`, `Notes`/`Remarks`, `Category`; the more specific header wins when several alias one field). Invalid coordinate rows are skipped with an honest count, survivors merge through `CustomerMergePolicy` in the same single transaction — re-importing an updated spreadsheet never duplicates existing subscribers.
- **Tests:** new pure JVM suites — `LocationInputParserTest` (all five priorities, `%2C` params, DMS hemispheres, WhatsApp-message extraction, short-link detection, (0,0)/out-of-range rejection, integer-pair safety), `GoogleMapsLinkResolverHostTest` (HTTPS-only, exact allowlist, SSRF/userinfo/port/trailing-dot/malformed rejection, pinned 5-hop/5 s/64 KB budgets), `ManualPlacementPolicyTest`, `CustomerMergePolicyTest` (separator-variant zero-duplicate merge, blank-never-wipes, newer-`updatedAt` conflicts, photo + finalized-coordinate protection, id-collision guard), `CsvImporterTest` (RFC 4180, aliases, specificity, BOM/LF, invalid-row counting, exporter round-trip, merge integration) and repository-level `smartMerge`/`previewSmartMerge` cases on the fake DAO. The v3.3.12 audit suites (STB-1 depth guard incl. the 5 000-token payload, SEC-1 8-char/legacy-4-char, SEC-3 `geo:` parentheses) remain green.
- **JVM guard honoured:** zero new `AppStrings` constructor parameters (still 245 ≤ 255); all v3.3.13 strings live in `ui/strings/ExtraStrings.kt` as bilingual extension properties/functions, and `AppStrings.gpsSourceLabel` only gained two `when` branches referencing them.

## [3.3.12]

v3.3.11 audit fix release — robustness and security hardening only. No Room schema change (schema v3 untouched, zero migration, zero data loss), no new dependency, finalized coordinates stay immutable, PPPoE-first workflow, English default with Bangla toggle, emerald palette, `isMinifyEnabled = false`, `targetSdk = 34`, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }` are all preserved.

- **STB-1 — strict MiniJson nesting-depth guard (`MiniJson.kt`, `BackupSerializer.kt`):** backup files are untrusted input, and a hostile/corrupted file with tens of thousands of nested containers used to recurse the hand-rolled parser until `StackOverflowError` — an uncatchable, process-killing `Error` on Android. The parser now enforces a strict ceiling of **128 nesting levels** (real backups nest ~4) and rejects anything beyond it as a clean `MiniJson.ParseException`, which the backup import maps to its normal "not a valid backup" `BackupParseException` dialog. Unit-tested with 1k/5k/10k-level array and object payloads plus the exact ceiling boundary.
- **STB-2 — bounded backup import size cap (`BackupImportLimits.kt`, `SettingsScreen.kt`):** import used to slurp the entire selected file into a UTF-16 String before any size check — a huge or hostile "backup" could OOM a 2–3 GB low-end phone. Import now rejects early when the SAF provider honestly advertises an oversized `OpenableColumns.SIZE`, and otherwise **counts bytes while streaming** against a **50 MB** ceiling before any String allocation; oversized files surface a clean "This backup file is too large — the limit is 50 MB." message. Pure JVM size-cap logic is unit-tested (exact-cap boundary, lying/absent declared sizes, Bangla payloads).
- **SEC-1 — 8-character minimum password for NEW backup encryption (`BackupCrypto.kt`, `SettingsScreen.kt`, `AppStrings.kt`):** `BackupCrypto.encrypt` now requires ≥ 8 characters (`MIN_PASSWORD_LENGTH`), the export dialog's field hint states the minimum in both languages, and the export confirm button is disabled until the minimum is met. **Decryption and import are deliberately unchanged** — backups encrypted with older 4–7-character passwords remain fully importable (unit-tested with a hand-built legacy short-password GCM cipher).
- **STB-3 — process-surviving customer form (`CustomerFormSheet.kt`):** all nine form input states (PPPoE ID, name, phone, floor/flat, box, notes, category, address, photo path) migrate from `remember` to `rememberSaveable` with the **same reset keys**, so a rotation or process recreation no longer wipes in-progress typing, while reusing the sheet for a different record still resets the fields. Photo staging flags intentionally stay instance-scoped (they track files staged on disk for this sheet instance).
- **STB-5 — startup sweep of stale update APKs (`UpdateCacheSweep.kt`, `PlusnetApp.kt`):** `cacheDir/updates` accumulated ~35 MB APKs and stranded `.part` streams across releases and interrupted downloads. Startup hygiene (application-scoped `Dispatchers.IO`, never Main) now deletes everything there except the artifact of the last validated cached manifest — a verified APK is session-scoped by design, since `UpdateViewModel` re-downloads on demand. Pure keep-set/delete logic is unit-tested.
- **SEC-3 / STB-6 — safe `geo:` labels + bounded export preview (`GeoUri.kt`, `Intents.kt`, `ExportScreen.kt`, `CustomerLocationDao.kt`, `CustomerRepository.kt`, `MainViewModel.kt`):** Android's `Uri.encode` leaves `(` / `)` literal, so customer labels like "Rahim (shop)" embedded raw parentheses in the `geo:` query label that some maps apps mis-parse — a new pure `GeoUri` builder percent-encodes everything outside the RFC 3986 unreserved set (UTF-8 for Bangla and emoji, surrogate pairs handled), unit-tested with exact vectors. The Export screen's 4-row preview no longer loads the whole date range: a new bounded `LIMIT` DAO query (`getInRangeLimited`, same chronological order as the export list) fetches exactly the preview rows.

## [3.3.11]

Zero-block fast map cache, premium pin/UI redesign and a sensor-fused GPS precision engine. No Room schema change (schema v3 untouched, zero migration, zero data loss), no new dependency, finalized coordinates stay immutable, PPPoE-first workflow, English default with Bangla toggle, emerald palette, `isMinifyEnabled = false`, and `targetSdk = 34` are all preserved.

- **Fast map cache — broken blocks during zoom/tab switches fixed (`PlusnetApp.kt`, `OsmMapView.kt`, `PinAdjustMap.kt`):** the osmdroid in-memory tile cache grows from 18 to **96 tiles** (18 tiles could not hold one FHD+ screen, so every pinch zoom/pan evicted tiles mid-frame), with 8 download threads, a 120-slot download queue, a 120 MB SQLite disk cache (90 MB trim) and a **14-day** disk freshness override so previously viewed areas load instantly. Loading tiles now paint a clean neutral surface (`#E9EEF2` Street / `#1C252C` Satellite+Dark, no gridlines) instead of transparent holes; tiles scale at factor 1.0 with DPI scaling and no horizontal/vertical world repetition. The Map tab now reuses one application-scoped shared `MapView` (`SharedMapTileMemory`, `setDestroyMode(false)`) and is never `onDetach()`-wiped on tab exit, so tile RAM survives every Home ↔ Map switch. Satellite Hybrid defaults to the fast `server.arcgisonline.com` World Imagery base (max zoom 18); Clarity stays available as the documented alternate.
- **Premium map pins + PPPoE micro-labels + compass beam (`res/drawable/ic_map_pin*.xml`, `MapMarkers.kt`, `OsmMapView.kt`):** sleek layered teardrops (`#047857` border → `#059669` body → gloss highlight → white badge with signal dot → soft ground shadow, 2dp safety padding), an elevated 46×58dp selected pin with white double-ring and emerald halo, refined amber (`#D97706`/`#F59E0B`) drafts, and a layered cluster badge (translucent halo → solid core → white ring → count). At zoom ≥ 16.5 each pin grows a compact white PPPoE pill (dark slate text, thin emerald border, max 12 chars, LRU-capped at 48). The blue dot draws a translucent `#381A73E8` heading cone from the fused compass heading.
- **UI polish (`CustomerCard.kt`, `MapSearchBar.kt`, `HomeScreen.kt`, `PinpointLockingCard.kt`):** the saved-card metadata no longer truncates mid-word — timestamp and accuracy/category now sit on balanced rows/chips; cards use a consistent 16dp corner radius; the floating map search bar and layer button gain clean hairline borders over their elevation; Home and the pinpoint locking card get proper vertical breathing room.
- **Sensor-fused GPS engine (`core/location/MotionSensorMonitor.kt`, `MotionClassifier.kt`, `SensorFusedKalmanFilter.kt`, `LocationProvider.kt`, `RollingPinpointBuffer.kt`):** a foreground-only monitor fuses linear acceleration (accelerometer high-pass fallback) + gyroscope into a rolling `STATIONARY`/`MOVING` classification (RMS < 0.35 m/s² and < 0.25 rad/s for ≥ 1.0 s) and the rotation-vector heading for the compass beam — Android's own sensor fusion, never naive gyro double-integration. A pure motion-adaptive 2D Kalman filter tightens with `Q ≈ 0.08 m²/s` while stationary and tracks with `Q ≈ 4.5 m²/s` while moving; while standing still with a locked filter (≤ 12 m), an > 8 m jump at > 2.5 m/s implied speed is rejected as a building multipath bounce. Dual-frequency GNSS counts used L5-band satellites (1164–1189 MHz) and weights fixes with ≥ 2 L5 satellites by 1.35×. Sensors start only with the hot-lock/refinement engines and **unregister 100% in `stopHotLockEngine()`** on `ON_PAUSE`, tab exit or `onCleared()` — zero background GPS/sensors, ever. Direct capture keeps instant Path A (< 0.2 s), calm Path B (≤ 5 s) and silent draft tightening, now backed by the jitter-free Kalman coordinate when a motion state is known (sensor-less devices keep the exact v3.3.10 weighted pinpoint).
- **Tests:** new pure JVM `SensorFusedKalmanFilterTest` (12 m stationary spike rejection, stationary variance convergence below raw samples, moving zero-lag tracking, L5 band/boost/degradation, buffer integration) and `MotionClassifierTest` (quiet/loud classification, missing-sensor degradation, heading wrap-around smoothing), plus `MapZoomPolicyTest` micro-label threshold cases and the updated `OsmdroidTileSourcesTest` Esri CDN satellite pins.

## [3.3.10]

Owner-approved foreground hot-lock pinpoint GPS + direct 1-tap capture straight into the PPPoE Naming & Review Sheet — the full-screen `LiveCaptureMapSheet` fly-in is deleted, and the map goes crisp/zero-animation on sharper Esri World Imagery Clarity satellite tiles. No Room schema change (schema v3 untouched, zero data loss), no new dependency, finalized coordinates stay immutable, PPPoE-first workflow and bilingual UI preserved.

- **Foreground Hot-Lock GPS Engine (`core/location/RollingPinpointBuffer.kt`, `LocationProvider.kt`, `MainViewModel.kt`):** while the app is open (`ON_RESUME`) on Home or Map with location permission, a continuous foreground engine keeps the GNSS chip and a pure rolling buffer locked onto pinpoint accuracy BEFORE Capture is ever tapped: fused `PRIORITY_HIGH_ACCURACY` (1 s interval, 500 ms min update interval, `GRANULARITY_FINE`, never wait-for-accurate) + hardware `LocationManager.GPS_PROVIDER` (1 s) + `GnssStatus.Callback` (`usedInFix` read directly). **HARD SAFETY RULE:** the instant the app is backgrounded, minimized or closed (`ON_PAUSE` / route switch away from Home/Map / `onCleared`), the idempotent `stopHotLockEngine()` unregisters fused, GPS and GNSS together — 100% of GPS/GNSS listeners shut down immediately, ZERO background GPS ever, no WorkManager location polling.
- **`RollingPinpointBuffer` (pure, JVM-tested):** rolling window of the latest fresh (age ≤ 8 s) valid non-mock fixes (max 6 samples); rejects spike outliers (> 15 m from the rolling median once ≥ 3 samples exist); computes the C/N0 + inverse-variance weighted pinpoint coordinate (`w = max(cn0, 15)² / max(accuracy, 1)²`, weighted-RMS accuracy honestly clamped to `[1.5 m, median σ]`) plus the honest current accuracy and used-satellite count. `isPinpointReady` = fresh (≤ 6 s) converged estimate at ≤ 8.5 m. The Home status pill stays honest while warming: `Warming GPS… ±14.2 m (4 sats)` → green `✓ Pinpoint Ready · ±4.6 m (11 sats)`.
- **Direct 1-tap pinpoint capture → PPPoE Review Sheet (`MainViewModel.kt`, `AppRoot.kt`, `feature/capture/PinpointLockingCard.kt`):** tapping Capture (after the permission / Location-ON gates and the non-blocking `SettingsClient.checkLocationSettings`) **Path A** — if the buffer already holds a fresh pinpoint (≤ 6 s, ≤ 8.5 m), the weighted coordinate is persisted instantly (`gpsSource = "fused_gps"`) and the PPPoE Naming & Review Sheet opens directly: ZERO spinner, ZERO map fly animation (< 0.2 s). **Path B** — while still warming, a compact, calm, NON-ANIMATED locking card (`Locking pinpoint location… ±13 m → ±6.2 m`) rides the already-running hot-lock stream: it locks the instant accuracy reaches ≤ 8.5 m OR two fresh fixes converge within ≤ 5 m, and at the 5.0 s cap it persists the BEST available fix (buffer estimate, else the `getImmediateBestFix()` cascade) instead of ever failing — `"No GPS fix found"` only appears for denied permission / Location OFF, or the honest last resort when a device produced ZERO fixes for the whole bounded window (coordinates are never fabricated).
- **Silent tightening inside the open PPPoE Review Sheet (`MainViewModel.kt`, `DraftRefinementPolicy`):** while the freshly captured draft sheet is open and the pin has not been manually adjusted, accuracy > 6.0 m keeps tightening silently from the active hot-lock buffer for up to 12 s (was 15 s), updating the draft via `WHERE isDraft = 1` whenever `newAccuracy < currentAccuracy − 0.5 m`, and stopping immediately on Save / Close / Adjust Pin / `ON_PAUSE` / ≤ 5.5 m. The sheet shows the prominent accuracy tier + refinement pills and the always-available **Review / Adjust Pin on Map** button, so the technician opens the map only to verify or fine-tune roof placement.
- **Crisp zero-animation map + sharper satellite (`OsmdroidTileSources.kt`, `MapZoomPolicy.kt`, `OsmMapView.kt`, `MapScreen.kt`, `PinAdjustMap.kt`):** every `animateTo` fly-in (recenter FAB, search select, Show-on-map, cluster tap, Pin-Adjust open) is replaced with crisp instant camera snaps (`setZoom` → `setCenter` → `invalidate`) — zero blurry flying raster blocks. Satellite Hybrid now uses Esri's official free **World Imagery Clarity** endpoint (`https://clarity.maptiles.arcgis.com/arcgis/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}`, z0–18) with `Reference/World_Boundaries_and_Places` (z16) labels and classic World Imagery kept as fallback. `MapZoomPolicy.viewMaxZoomFor` clamps STRICTLY to native sharp zoom (Satellite 18.0, Esri Street 16.0, Dark 15.0, OSM Street 19.0 — the +1 over-zoom stretching is gone), and recenter / Show-on-map / Pin-Adjust default to the crisp 17.2 detail zoom (was 18.5). `PinAdjustMap`'s v3.3.7 H-3 pre-layout geometry guard is preserved.
- **Dead code removed:** `LiveCaptureMapSheet.kt`, the `LiveCaptureState`/`LiveCaptureConfirmation` reducer, the v3.3.8 warm-burst/`WarmFixCache`/`FastCapturePolicy` spinner machinery and the unused `GnssSnapshot` are deleted; the bounded refinement stream now only serves drafts re-opened from Saved/Export (where the hot-lock engine is not running) and feeds the same pinpoint buffer.
- **Tests:** new pure JVM `RollingPinpointBufferTest` — rolling C/N0 + inverse-variance weighting, spike outlier rejection (> 15 m), 8 s window pruning / 6-sample cap, `isPinpointReady` boundaries (≤ 8.5 m, ≤ 6 s fresh), converged-pair rule, empty/stale/mock handling and the full `DirectCapturePolicy` (Path A instant, Path B lock rules, 5 s best-available fallback without any "no fix" outcome). `MapZoomPolicyTest` / `OsmdroidTileSourcesTest` pin the Esri Clarity `{z}/{y}/{x}` URL and the strict native max-zoom ceilings; `LocationCapturePolicyTest` / `LiveCapturePolicyTest` / `MapCameraCommandTest` updated for the 12 s refinement cap, the > 6 m start rule and the removed fly-in flag.
- Kept Room schema v3 untouched, draft-first persistence, finalized-coordinate immutability, PPPoE-first workflow, English default with Bangla toggle, emerald palette, `isMinifyEnabled = false`, `targetSdk = 34`, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.9]

Senior-architect fix for the v3.3.8 real-device defect (Home showed "✓ GPS ready" + live distances, yet Capture stalled and failed with "No GPS fix found"): the strict custom capture gates are removed from the capture path and replaced with an Uber/WhatsApp-style instant live map. No Room schema change (schema v3 untouched, zero data loss), no new dependency, finalized coordinates stay immutable, PPPoE-first workflow and bilingual UI preserved.

- **Immediate-fix cascade (`LocationProvider.getImmediateBestFix`, `ImmediateFixCascade`):** on Capture tap the app trusts FusedLocationProvider directly — in-memory current/warm fix aged ≤60 s (ANY valid accuracy, indoor 15–40 m welcome) → `fusedClient.lastLocation` → `getCurrentLocation(CurrentLocationRequest HIGH_ACCURACY/FINE, maxUpdateAge 30 s, duration 3 s)` → platform `LocationManager.getLastKnownLocation` (GPS → NETWORK). Mock fixes are rejected at the Android boundary (`isMock`/`isFromMockProvider`).
- **Live capture stream (`observeCaptureLocationStream` / `stopCaptureLocationStream`):** fused `PRIORITY_HIGH_ACCURACY` every 500 ms (`GRANULARITY_FINE`, `setWaitForAccurateLocation(false)`) with platform fallback only when Play Services is unavailable. Every valid non-mock fix is delivered live — the 4 s age filter, ≤12 m warm-cache gate, ≤25 m 5 s gate and 12 s hard failure that caused the defect are gone from the capture path (the old blocking spinner capture and `CaptureProgressDialog` are deleted). `SettingsClient.checkLocationSettings` stays non-blocking.
- **Instant Live Map Capture (`feature/capture/LiveCaptureMapSheet.kt`):** opens in <0.5 s in Satellite Hybrid (1-tap Street/Satellite toggle) at zoom 18.5 with a fixed centre teardrop pin (coordinate polled with the v3.3.7 H-3 `isLayoutOccurred`/width/height/projection guard), a live pulsing blue dot + accuracy halo, a live accuracy pill (✓ High precision ≤8 m / Refining GPS 8.1–15 m / Indoor GPS >15 m / Locating… before the first fix), a recenter FAB, a coordinate readout, and a primary **Confirm Location** CTA. Fully offline-safe: cached tiles, blue dot, readout and Confirm need no network.
- **Auto-follow vs manual thumb override (`LiveCaptureState` pure reducer):** while `userPanned == false` fresher fixes auto-centre the map; the instant the technician drags (`ACTION_MOVE`), fixes update only the blue dot and never yank the pin. Confirm stops the stream immediately and persists `gpsSource = "fused_gps"` with live accuracy, or `"manual_pin"` with null accuracy when dragged (no refinement can overwrite a manual pin). Auto-follow confirms with accuracy >8 m keep the bounded 15 s silent draft refinement while typing.
- **No dead-end:** with permission granted and Location ON, Capture can never show "No GPS fix found" — the sheet opens instantly and snaps to the first streamed fix (typically <1–3 s), or the technician pans and confirms manually. Failure prompts appear only for denied permission / Location OFF, each with a 1-tap settings action. Radios stop instantly on Confirm/Cancel/`ON_PAUSE`; Home/Saved/Export stay cool (bounded 10 s warm burst unchanged), so the "GPS ready — tap to capture" badge can no longer contradict Capture.
- **Tests:** new pure JVM `LiveCapturePolicyTest` — indoor 18–35 m fixes accepted at any age with no "no fix" outcome, cascade priority/60 s window/mock rejection, auto-follow tracking, pan-freeze + recenter, manual_pin vs fused_gps confirmation, stale-arrival guard. Existing repository/validation/map/backup/updater/exporter suites unchanged.
- Kept Room schema v3 untouched, draft-first persistence, finalized-coordinate immutability, PPPoE-first workflow, zero continuous GPS on Home/Saved/Export tabs, English default with Bangla toggle, emerald palette, `isMinifyEnabled = false`, `targetSdk = 34`, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.8]

Capture responsiveness and precision polish — no Room schema change (schema v3 untouched, zero data loss), no new dependency, finalized coordinates stay immutable, PPPoE-first workflow and bilingual UI preserved.

- **Bounded warm burst on Home/Map (`LocationProvider.kt`, `MainViewModel.kt`, `LocationCapturePolicy.kt`):** on `ON_RESUME` on Home or Map, throttled to at most once per 45 s, launches a 10 s fused `PRIORITY_HIGH_ACCURACY` request (1 s interval, `GRANULARITY_FINE`, no wait-for-accurate, no `GnssStatus` callback, no polling). It auto-stops on the first fresh fix `<= 8.0 m`, caches the newest/best fresh fix as `WarmFixCache` with a monotonic timestamp, hard-stops at 10 s, and cancels immediately on `ON_PAUSE` or switching to Saved/Export.
- **Instant capture from warm cache (`MainViewModel.kt`, `WarmBurstPolicy`):** tapping Capture with a cached fresh fix aged `<= 15 s` and `<= 12.0 m` skips the spinner and opens the PPPoE form immediately (`<300 ms`) with that coordinate, then starts live refinement in place.
- **Fast 5 s indoor entry + 12 s cap (`LocationProvider.kt`, `FastCapturePolicy`):** without a warm fix, capture streams fused high-accuracy fixes at 500 ms alongside hardware `GPS_PROVIDER` + `GnssStatus`. The form opens immediately on one fresh fix `<= 10.0 m` or two converged fresh fixes `<= 12.0 m` (pair spread `<= 6 m`, C/N0-weighted average), or at 5.0 s with any fresh fix `<= 25.0 m`; the spinner is capped at 12 s, after which zero usable fix becomes the retryable `Failed(NO_FIX)` dialog. The blocking "Low accuracy — Save anyway?" modal/state is removed.
- **Silent live draft refinement (`MainViewModel.kt`, `CustomerLocationDao.kt`, `CustomerRepository.kt`, `CustomerFormSheet.kt`):** while the PPPoE form is open, a bounded 15 s background stream (fused 1 s + hardware GNSS 500 ms, no `GnssStatus`) updates only still-unnamed drafts via `updateDraftRefinement ... WHERE id = :id AND isDraft = 1`, accepting strictly better fixes (`newAccuracy < current - 0.5 m`). A subtle header status pill shows `Refining GPS… ±12.1 m → ±5.4 m` and locks to `✓ Precision locked · ±4.8 m` at `<= 6.0 m` or the 15 s cap. Refinement stops immediately on Save, sheet close/cancel, opening Adjust Pin on Satellite Map (`draftPinManuallyAdjusted`), `ON_PAUSE`, `accuracy <= 5.5 m`, or 15 s; finalized rows (`isDraft = 0`) can never be mutated (DAO guard + repository test).
- **Unified accuracy tiers (`LocationCapturePolicy.kt`, `AppStrings.kt`, `CaptureProgressDialog.kt`, `CustomerFormSheet.kt`, `AppRoot.kt`):** everywhere uses `<= 8.0 m` green "High precision", `8.1..15.0 m` amber "Fair accuracy — refining / check map", and `> 15.0 m` amber/red "Indoor drift — pinpoint on Satellite Map", with the Satellite Roof-Snap/Adjust-Pin highlight derived dynamically from `AccuracyTierPolicy.shouldHighlightRoofSnap` (ignoring manually pinned drafts).
- **Play-Services-safe location settings check (`LocationProvider.kt`, `MainViewModel.kt`, `AppRoot.kt`):** Capture runs `SettingsClient.checkLocationSettings(LocationSettingsRequest)`; a `ResolvableApiException` emits its `IntentSender` to an activity-result launcher to show the system resolution dialog, and missing Play Services/failures/declines never block or cancel capture.
- **Tests:** new pure JVM `LocationCapturePolicyTest` covers warm-burst 45 s throttle, early stop `<= 8 m`, cache freshness `<= 15 s` / `<= 12 m`, fast single/pair/5 s-fallback acceptance and 12 s cap, refinement acceptance (`< current - 0.5 m`), stop triggers (manual adjust, Save/close, pause, `<= 5.5 m`, 15 s) and locked display, plus tier thresholds; new `CustomerRepositoryTest` case verifies refinement updates only unnamed drafts and never finalized rows; `PrecisionFixAveragerTest` pins the 12 s capture timeout.
- Kept Room schema v3 untouched, draft-first persistence, finalized-coordinate immutability, PPPoE-first workflow, English default with Bangla toggle, emerald palette, `isMinifyEnabled = false`, `targetSdk = 34`, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.7]

Fix release for every confirmed finding of the v3.3.6 audit (H-1..H-3, M-1..M-8, L-1, L-3..L-8). No schema change, no new dependency, no behavior regression to the capture workflow.

- **PPPoE / Customer ID normalisation (`Validation.kt`, `CustomerRepository.kt`):** new pure helper `Validation.normaliseCustomerCode` trims, lowercases and strips whitespace/hyphens/underscores (`"PNCM 059"`, `"PNCM-059"`, `"pncm_059"`, `"PNCM059"` all collide as `"pncm059"`). It is used by both `customerIdentityKey` (duplicate detection across live capture, import preview and import) and `matchesCustomerQuery` (map/home search), so searching `"PNCM059"` finds `"PNCM-059"` and vice versa. Room keeps storing the user's trimmed display text — zero migration, zero display change.
- **Honest backup photo-exclusion notice (`AppStrings.kt`, `SettingsScreen.kt`):** backups stay lightweight JSON-only (embedding Base64 photos would OOM 2–3 GB devices), and the app now says so: a clear bilingual note in the Backup section, the export confirmation dialog and the import preview states that customer records, PPPoE IDs, coordinates and notes are backed up while local gate/pole photos stay on the device.
- **PinAdjustMap pre-layout race fixed (`PinAdjustMap.kt`):** the center-poll loop now skips any tick where the MapView has not laid out yet (`!isLayoutOccurred || width <= 0 || height <= 0`) and null projections, using `continue` — never `return@LaunchedEffect` on transient states. Opening Pin-Adjust and confirming without panning can no longer overwrite the draft coordinate with the top-left corner `(0, 0)` pixel.
- **Tap-to-select pin highlight (`OsmMapView.kt`):** tapping a customer pin immediately switches that pin to the selected artwork and restores the previously selected pin in place (markers are indexed by customer id), without requiring a camera move, zoom change or marker rebuild.
- **Capture interruption is surfaced (`MainViewModel.kt`, `AppStrings.kt`):** when `ON_PAUSE` (incoming call, screen off) cancels an active `Locating` capture, radios still tear down immediately via the capture `finally`, but the app now also shows a bilingual snackbar — "Location capture interrupted — tap Capture to retry." / "লোকেশন নেওয়া বন্ধ হয়েছে — আবার চেষ্টা করুন।" — instead of silently reverting to Idle.
- **Update cancellation cleanup (`UpdateViewModel.kt`):** `cancelDownload()` now also resets `verifiedApk` and deletes the destination APK on `Dispatchers.IO`; verification is wrapped in `verifyApkWithCleanup`, so a `CancellationException` mid-verify deletes the unverified APK under `NonCancellable` before rethrowing. An unverified file is never stranded on disk.
- **Startup photo hygiene (`CustomerPhotoStore.kt`, `CustomerPhotoSweep.kt`, `CustomerLocationDao.kt`, `PlusnetApp.kt`):** `sweepOrphans(referencedPaths)` deletes `.webp` files in `filesDir/customer_photos` that Room no longer references (new lightweight DAO query `getAllPhotoPaths`), and `clearCameraTempCache()` wipes `cacheDir/camera_capture`. Both run once at startup off the main thread.
- **Startup off the main thread (`PlusnetApp.kt`):** only the osmdroid `Configuration` stays synchronous in `onCreate()`; the `preferences.language` read, notification-channel setup, `UpdateRepository.schedulePeriodicUpdateCheck` and the orphan-photo sweep now run in an application-scoped `Dispatchers.IO` coroutine (Room itself is built lazily inside it).
- **WorkManager keep rule (`proguard-rules.pro`):** added the standard `-keep class * extends androidx.work.ListenableWorker { public <init>(Context, WorkerParameters); }` rule so future minification cannot break background update notifications (`isMinifyEnabled` stays `false`).
- **PPPoE-first search hints (`AppStrings.kt`):** Home and Map search placeholders now lead with PPPoE ID in both languages (EN: "Search PPPoE ID, name, phone or notes…" / "Search PPPoE ID, name or address…"; BN: "PPPoE আইডি, নাম, ফোন বা নোট খুঁজুন…" / "PPPoE আইডি, নাম বা ঠিকানা খুঁজুন…").
- **Optional update swipe is no longer a permanent skip (`UpdateViewModel.kt`, `OptionalUpdateSheet.kt`, `AppRoot.kt`):** swiping down or tapping outside closes the sheet (cancelling an active download first) via a new in-memory `dismissedOptionalVersionCode`, keyed to the exact version and never written to `update_prefs`. Only the explicit "Later" button records `KEY_SKIPPED_OPTIONAL_VERSION_CODE`; a newer release is never blocked by an old dismissal.
- **Bounded cluster badge cache (`MapMarkers.kt`):** `clusterBadges` is now an access-ordered LRU capped at 32 entries, and every count `>= 100` renders the same `"99+"` badge.
- **DST-safe day bounds (`Format.kt`):** `endOfDay` advances the `Calendar` by `+1 DAY` at midnight and subtracts `1 ms` instead of adding a fixed `86_400_000L` — on DST spring-forward/fall-back days "today" filters previously leaked into the next day or cut off the last real hour.
- **Import loop duplicate removed (`CustomerRepository.kt`):** the doubled `sanitized.forEach { Validation.requireValidCoordinate(...) }` line is gone.
- **Process-death-safe export (`ExportScreen.kt`):** the pending SAF export (kind + exact range) is persisted via `rememberSaveable` primitives, so a process kill during the system file picker no longer silently drops the export.
- **Shared-export cache cleanup (`Intents.kt`):** `shareFile` clears previous files in `cacheDir/exports` before writing, so multi-MB PDFs no longer accumulate.
- **Smooth cluster tap zoom (`OsmMapView.kt`):** cluster taps compute the target zoom from the live `zoomLevelDouble` and call `animateTo(GeoPoint, zoom, duration)` once — no more `animateTo` followed by an abrupt `setZoom` jump.
- **Strict MiniJson literals (`MiniJson.kt`):** after `true`/`false`/`null` the parser verifies the next character is EOF or a valid JSON delimiter (whitespace, `,`, `]`, `}`) — `"truex"`-style inputs are rejected instead of silently parsing the prefix.
- **Tests:** new JVM tests for every logic fix — H-1 normalisation/collision/search (`ValidationTest`, `CustomerRepositoryTest`), M-3 verify-with-cleanup (`ApkVerifyCleanupTest`), M-4 orphan sweep (`CustomerPhotoSweepTest`), M-8 dismissal state (`UpdateUiStateTest`), L-3 DST day bounds (`FormatTest`), L-8 strict literals (`MiniJsonTest`).
- Kept Room schema v3 untouched (no schema bump, zero data loss), draft-first capture, finalized-coordinate immutability, PPPoE-first workflow, zero continuous GPS on Home/Saved/Export, English default language with the instant Bangla toggle, the emerald brand tone, `isMinifyEnabled = false`, `targetSdk = 34` (L-9 skipped), and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.6]

- **Google-Maps-quality map pins (`OsmMapView.kt` + `res/drawable/`):** the broken hand-coded Canvas teardrop (clipped flat top, distorted white `V` notch on real devices) is replaced by three crisp Vector Drawables — `ic_map_pin.xml` (emerald `#009444`, 36×46dp, white outer outline, centered white dot, soft elliptical ground shadow, ~2dp transparent safety padding so strokes/shadows never clip), `ic_map_pin_selected.xml` (darker emerald `#006B3D`, 44×56dp, crisp selection ring + halo) and `ic_map_pin_draft.xml` (amber `#D97706` for incomplete drafts). Marker anchor is `(ANCHOR_CENTER, ANCHOR_BOTTOM)` so the exact bottom tip points at the customer coordinate.
- **Marker bitmap caching (hidden memory-leak fix):** pin/badge `BitmapDrawable`s are rasterized once per composition in `MapPinArt` (`feature/map/MapMarkers.kt`) and shared by every marker — panning, zooming and recomposition never allocate new bitmaps anymore. Cluster markers are now proper emerald **count badges** (cached per count, `99+` cap) instead of anonymous dark pins.
- **Proper GPS target icon on the My-Location FAB (`MapScreen.kt`):** new 24dp `ic_my_location.xml` Material crosshair vector (core icons only — no `material-icons-extended`) replaces the generic `Place` pin, so the FAB is unmistakably distinct from the Map nav icon.
- **Clean blue dot & accuracy halo (`OsmMapView.kt`):** deprecated `mapView.mapScale`/`zoomLevel` replaced with `projection.metersToPixels(acc)` and `mapView.zoomLevelDouble`; the live dot is now a Google-Maps-style `#1A73E8` solid center with a crisp white border and a soft translucent `#261A73E8` accuracy halo (density-scaled), drawn beneath customer pins so it stays clean when a pin sits near it. The blue-dot accuracy now flows from the ViewModel fix into the halo.
- **osmdroid zoom-to-cluster sync (`OsmMapView.kt`):** a clean `MapListener` (`onZoom`) drives a debounced `currentZoom` state via the pure `MapZoomPolicy.shouldRecluster` helper — markers rebuild only on ≥0.4 zoom-level changes or when crossing the 15.5 cluster/split threshold, so pinching in/out ALWAYS splits clusters into individual clickable pins and re-clusters smoothly; stale cluster badges can never survive a zoom. Cluster taps expand +2 zoom levels clamped to the source's sharp ceiling.
- **Satellite over-zoom blockiness fixed (`OsmMapView.kt` + `PinAdjustMap.kt`):** `maxZoomLevel` is now clamped to `activeMaxZoom + 1.0` (Esri Satellite z18 → 19.0, OSM z19 → 20.0, Esri Street z16 → 17.0, Dark z15 → 16.0) via the pure, unit-tested `MapZoomPolicy.viewMaxZoomFor` instead of the old `+ 2.0` (and PinAdjustMap's flat 21.0), keeping deep zoom sharp instead of blurry Lego-block pixels. The ceiling also follows layer switches.
- **"GPS ready — tap to capture" pill finally works (`MapScreen.kt` + `MapSearchBar.kt`):** the status chip is now a real ≥48dp capture button running the exact same permission + location gates as the Home capture CTA (permission request when denied, clear toast when location is off, `viewModel.startCapture()` otherwise); the global AppRoot capture overlays make the draft appear on the map instantly.
- **Post-tag commit `6acdb12` shipped + zero radio/lifecycle leaks:** the `maybeEscape()` → `teardownRadios()` fix (radios off the instant a manual escape lands) is included in this release. `MapScreen`/`PinAdjustMap` now call the explicit idempotent `MapView.onDetach()` teardown (osmdroid only auto-releases its tile provider/projection/handlers in destroy mode), removing tile-loader resources on every Map-tab and pin-adjust exit; `onDetach()`/`onPause()` are exception-guarded, the center-poll and blue-dot overlays null-check the projection after teardown, and every marker sets `infoWindow = null` (the custom Compose detail sheet replaces osmdroid popups — no stale info windows on tap).
- **Tests:** new `MapZoomPolicyTest` pins the per-source +1 zoom ceilings (the v3.3.5 two-level overscan regression can never come back), the ≥0.4/threshold-cross re-cluster rule, and clusterer/policy threshold parity.
- **Lint:** all four v3.3.5 `lintRelease` app-code warnings fixed — the two `PdfExporter` `InlinedApi` warnings (`LineBreaker.BREAK_STRATEGY_HIGH_QUALITY` is a compile-time constant that is inlined at build time, so the API-29 field reference never exists at runtime; a targeted, documented `@SuppressLint("InlinedApi")` is the canonical resolution) and the two Compose `ModifierParameter` warnings (`MapSearchBar`, `OsmMapView` signatures reordered so `modifier` is the first optional parameter). The remaining two `ObsoleteLintCustomCheck` notices come from dependency lint jars (Compose runtime / lifecycle-livedata) built against a newer lint API than AGP 8.2.1 — not fixable in app code without bumping the pinned dependency versions. The deprecated `mapView.mapScale`/`zoomLevel` calls and the hardcoded English cluster-title string are gone as part of the blue-dot/zoom refactor and the info-window redesign.
- Kept Room schema v3 untouched, draft-first capture, finalized-coordinate immutability, PPPoE-first workflow, English default language with the Bangla toggle, the emerald brand tone, zero continuous GPS on Home/Saved/Export, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.5]

- **Indoor capture unblocked (`Satellites: 0 / 42` stuck at step 2):** the hardware GNSS radio now runs for the whole capture — `LocationManager.requestLocationUpdates(GPS_PROVIDER, 500L, 0f, …)` alongside `FusedLocationProviderClient` — and `usedInFix(i)` is read directly from the `GnssStatus` object (API 24+ standard method, no broken reflection). The `usedInFix >= 5` satellite gate now applies **only** to raw platform-only `GPS_PROVIDER` fixes, so a valid `FusedLocationProvider` fix (GPS + Wi-Fi + cell + sensors) is never blocked indoors. Fused fixes stay eligible up to **12 m**, a falling satellite count no longer wipes a fused burst, and the fused indoor burst can still be finalized at the 18 s hard cap.
- **Fast-Lock in 2–5 s:** `FAST_LOCK_MAX_ACCURACY_METERS` 8 m → **10 m** and `FAST_LOCK_MAX_SPREAD_METERS` 5 m → **6 m**, so 2–3 fresh converged Fused/GPS fixes lock immediately and every radio is shut down the moment the lock lands (`teardownRadios()` is idempotent and also runs from the capture `finally`).
- **Removed the false "Wi-Fi scanning is limited" warning:** `WifiManager.isScanThrottleEnabled` is gone (on Android 10+ it is `true` on every normal phone even when Wi-Fi and Wi-Fi scanning are ON). The tip is now driven by the pure, unit-tested `WifiScanStatusRule` and appears **only** when `wifiManager.isWifiEnabled == false`; the copy asks the user to turn Wi-Fi on.
- **Green my-location FAB fixed:** root cause was `getCurrentLocation()` waiting on the raw `GPS_PROVIDER` alone, so indoors it always timed out and fell through to `MessageKey.ERROR_GENERIC` ("Something went wrong. Please try again."). It now goes `FusedLocationProviderClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)` → `lastLocation` → `LocationManager.getLastKnownLocation`, animates to an existing `currentFix`/blue dot at zoom `18.0f` with a new `requestId`, publishes the new fix to the ViewModel, and reports a specific "No GPS fix found" message instead of the generic error. Permission-denied and location-off still show their own clear prompts.
- **Map "GPS ready" chip is honest:** the pill only reads "GPS ready" when a real fix is available; otherwise it shows "Searching for GPS…".
- **osmdroid zoom buttons hidden:** `mapView.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)` on both `OsmdroidMapView.kt` and `PinAdjustMap.kt`, so the white `-` `+` buttons never overlap the `© Esri · © OpenStreetMap contributors` pill (pinch + double-tap zoom are unchanged).
- Kept Room schema v3 untouched, draft-first capture, finalized-coordinate immutability, PPPoE-first workflow, English default language with the Bangla toggle, the emerald brand tone, zero continuous GPS on Home/Saved/Export, and `release-policy.json` at `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.4]

- **Fixed blue-dot guard bug:** Fixed the `maybeStartMapDot()` method that incorrectly required `fastGpsPrewarm == true` (default OFF), preventing the live low-power blue dot from appearing on the Map tab by default. The blue dot now runs whenever `mapTabActive && appResumed && hasLocationPermission`, independent of `fastGpsPrewarm`, and stops immediately on tab exit, `ON_PAUSE`, or active capture. Home, Saved, and Export tabs remain at ZERO continuous GPS listeners.
- **Green My Location FAB restored:** Tapping the green My Location FAB now immediately animates to zoom 18.0f if a fresh fix exists within the 60s cache; if null, fetches a single fresh fix (`PRIORITY_HIGH_ACCURACY` / platform GPS fallback), updates the blue dot, and centers the map; if permission or GPS is off, displays a clear bilingual toast instead of failing silently. Repeated taps with the same coordinate re-trigger the camera animation via unique `requestId: Long = System.nanoTime()` in `MapCameraCommand`.
- **Fixed smooth pinch zoom & tile caching:** Confirmed `AndroidView(update = ...)` never resets `setTileSource(...)` or rebuilds `TilesOverlay` on unrelated recompositions — only when `layerMode` actually changes. `MapView` sets `setUseDataConnection(true)`, `isTilesScaledToDpi = true`, `setMultiTouchControls(true)`, transparent loading background/grid (`Color.TRANSPARENT`), and clamps `mapView.maxZoomLevel` cleanly to `activeMaxZoom + 2.0` for smooth over-zoom. `PlusnetApp.kt` configures `tileDownloadThreads = 6`, `tileDownloadMaxQueueSize = 80`, and `cacheMapTileCount = 18` with the 80 MB app-private SQLite cache.
- **Fixed 1-try precision GPS capture:** 18s cold-start cap, 2–4s fast-lock ≤8m, 12s/15m coarse-fix gate, 8s/20m manual escape, >10m roof-snap. Zero continuous GPS on Home/Saved/Export tabs.
- Kept Room schema v3 untouched, draft-first capture, finalized-coordinate immutability, PPPoE-first workflow, English default language with Bangla toggle, emerald brand tone, and mandatory production signing. `release-policy.json` remains `{ "forceUpdate": false, "minimumSupportedVersionCode": 12 }`.

## [3.3.3] — 2026-12-17

## [3.3.2] — 2026-12-17

- Removed the duplicate **PPPoE / Customer ID** row from customer details and made **Customer Name** explicitly optional in every locale and form.
- Corrected PPPoE-only finalized records so they never appear as pending, unnamed, or draft across cards, maps, search, exports, and backups.
- Preserved finalized draft state and PPPoE / Customer ID through plain and encrypted backup import, with consistent code-first duplicate detection.
- Prevented finalized records from being overwritten by draft finalization and protected finalized coordinates from accidental pin adjustment.
- Made update checks retry transient network, TLS, and server failures; hardened notification permission, channel, mandatory-update, cold-start, and foreground navigation handling.
- Made customer photo edits transactional so Cancel cannot replace or delete a photo, hardened capture-file cleanup, and moved file work off the main thread.
- Corrected GNSS satellite telemetry, stale-location acceptance, capture cleanup races, foreground prewarm scope, MapLibre lifecycle forwarding, cluster expansion, and tile-failure handling.
- Kept production signing mandatory and unchanged; Room schema v3 and all customer data remain untouched.

## [3.3.1] — 2026-12-17

- Made **PPPoE / Customer ID** the primary required field in capture and edit forms; **Customer Name** is now optional. Added `primaryLabel`/`secondaryLabel` display hierarchy across CustomerCard, CustomerDetailSheet, MapScreen markers/search, and all exporters (CSV, PDF, KML) — PPPoE ID shown prominently at top, name as secondary. Duplicate detection now matches primarily on `customerCode` (case-insensitive), falling back to name for legacy records.
- **Fixed high-zoom provider-watermark gray tiles in Bangladesh**: Default Street layer now uses OpenStreetMap Standard (`maxzoom: 19`) with Esri Street as secondary clamped to `maxzoom: 16`. Satellite Hybrid: Esri Imagery `maxzoom: 18`, roads/labels `maxzoom: 16`. Dark Street: both sources `maxzoom: 15`. MapLibre over-zooms cleanly without fetching Esri watermark tiles.
- Added **background update notifications** via WorkManager (6-hour periodic check, network-constrained) with `POST_NOTIFICATIONS` permission (Android 13+). Creates high-importance channel `plusweb_updates`, requests notification permission once on first launch, posts one notification per optional/mandatory release with tap-to-open update sheet, and deduplicates via `lastNotifiedVersionCode` in prefs. Settings shows permission status and an enable action.

## [3.3.0] — 2026-12-17

- Replaced all CARTO map tiles with keyless Esri raster sources and an OpenStreetMap Street fallback. Every raster source declares an explicit `maxzoom`, so high zoom levels over-scale the last sharp tile without gray tiles or watermarks; the attribution pill now reads `© Esri · © OpenStreetMap contributors`.
- Added an indoor Wi-Fi scanning availability hint with a one-tap Android scan-settings action, plus automatic rooftop drift detection that opens a prominent Satellite Roof View pin-adjustment card for weak accuracy or C/N0 fixes.
- Added fully offline Haversine distance badges and a `Nearest` Saved-screen sort using the latest foreground location fix.
- Added ISP field identity fields for Customer / PPPoE ID, Floor / Flat / Landmark, and TJ Box / Splitter / Pole across capture, edit, details, search, CSV, PDF, and backup/restore flows.
- Upgraded Room losslessly from schema v2 to v3 with explicit `MIGRATION_2_3`, preserving every existing customer row and adding the four new fields with empty-string defaults.
- Added optional private gate/pole photos captured through the system camera or photo picker, resized to 800 px and compressed to WebP on the IO dispatcher, with rounded thumbnails, full-screen preview, and file cleanup on replacement or deletion.
- Added one-tap KML export for Google Earth Pro and fiber planning, including coordinates, accuracy, address, phone, PPPoE ID, floor/flat, and TJ box details.

## [3.2.10] — 2026-12-17

Clean retry of the v3.2.9 feature set (`versionCode 14`). The v3.2.9 tag
was pushed, but its GitHub Actions run failed before publishing because
the workflow YAML had an indentation error in the release-policy step.
This release fixes that YAML and publishes the same app features under a
new tag; v3.2.9 is never reused or moved. v3.2.10 is optional:
`forceUpdate: false` and `minimumSupportedVersionCode: 12`. Room schema
v2, records, drafts and backups remain compatible, and the same permanent
production signer supports an in-place upgrade from v3.2.8.

### Fixed — Release workflow and republish

- Corrected the `Validate release policy and changelog` step indentation
  in `.github/workflows/release-apk.yml` so the policy and real bulleted
  changelog validation run inside the step (the v3.2.9 run failed with
  "not enough info to determine what you meant" / invalid workflow file).
- The release workflow writes `version.json` from `release-policy.json`
  and the real changelog section, then verifies the raw manifest after
  the release asset exists.
- Re-ran Stage 1/2 with the fixed workflow; CI is green and the GitHub
  Release contains `Plusnet-Map-Location-v3.2.10.apk` + `SHA256.txt`
  signed with the permanent production key.

### Added/Improved — v3.2.9 feature set (unchanged behavior)

- Optional Raster Street basemap (CARTO Positron + label-only tiles) in
  the Layers switcher and Satellite Pin-Adjust, with pure
  `RasterMapConfig` tests.
- Core-only 24dp Material Layers vector icon used by the switcher and
  attribution surfaces (no `material-icons-extended`).
- Converged GPS averager with bounded median-trimming `while` loop and
  `maxIterations` guard.
- `runCatching` hardening for geo/dial/URL/clipboard/FileProvider/
  PackageInstaller with bilingual fallback toasts; MapView post-dispose
  guards and correct `onLowMemory()`/`onDestroy()` ordering.
- Optional dual update policy (`forceUpdate: false`, min 12); tests cover
  optional vs forced-below-minimum paths.

## [3.2.9] — 2026-12-17

Feature candidate for the clean v3.2.10 release (`versionCode 13`).
The v3.2.9 tag was pushed, but its CI run failed before publishing because
of the workflow YAML indentation error described above; v3.2.9 is not
live and its tag is never reused. Its feature content is what shipped as
v3.2.10.

Optional, in-place stability and clarity feature candidate
(`versionCode 13`; shipped as v3.2.10).
This candidate is optional: `forceUpdate` is false and the minimum supported
version code remains 12, so v3.2.8 devices can keep using the app while
v3.2.9 is offered normally (shipped as v3.2.10). Records, drafts, backups and Room schema v2
remain compatible; the same permanent production signer supports an
in-place upgrade from v3.2.8.

### Added — Raster Street basemap

- A new Raster Street layer uses CARTO Positron raster tiles plus label-only
  tiles, with explicit attribution. It is selectable alongside Street,
  Satellite Hybrid and Dark Street in the Layers switcher and in Satellite
  Pin-Adjust.
- Raster basemap tile URLs, layer order and attribution now live in a pure
  `RasterMapConfig` and are covered by unit tests without a device or map
  engine.

### Added — Layers icon and UI polish

- Added a lightweight 24dp Material `ic_layers` vector drawable (core icons
  only, no `material-icons-extended`) and used it for the Layers button and
  attribution surfaces.
- Added a converged GPS averager helper that median-trims outliers in a
  bounded `while` loop until the sample set is stable, with a maximum
  iteration guard.

### Improved — Update policy and robustness

- v3.2.9/v3.2.10 use the dual optional/mandatory policy:
  `forceUpdate: false` and `minimumSupportedVersionCode: 12`. Updates below
  the minimum stay optional when forceUpdate is false; forcing a release
  below the minimum still requires the mandatory gate. Unit tests cover
  both paths.
- External intents (geo:, ACTION_DIAL, Google Maps verification, URLs,
  clipboard and FileProvider sharing) and PackageInstaller are wrapped in
  `runCatching` with localized bilingual fallback messages instead of
  silent failures.
- MapLibre and Pin-Adjust MapViews now guard callbacks after dispose, call
  `onLowMemory`/`onDestroy` in the correct order, and ignore stale camera/
  style updates.

### Fixed — Test and release hygiene

- Added tests for the raster config, the converged averager and the 3.2.9
  optional policy path.
- Verified `release-policy.json`, the release workflow policy check, the real
  bulleted changelog section, `gradlew` mode 100755 and fresh-checkout
  build/test.

## [3.2.8] — 2026-12-16

Precision, map clarity, language and transition-stability release
(`versionCode 12`). Existing customer records, drafts and encrypted backups
remain fully compatible; Room schema stays v2 and the same permanent
production signer supports an in-place upgrade from v3.2.7.

### Added — Hybrid Fused + C/N0 precision

- Free Google Play Services fused location is used at high accuracy with a
  1000 ms interval when available, with automatic platform GPS fallback.
  The engine never captures `getLastKnownLocation()` and remains usable
  without Play Services.
- Used-in-fix satellite C/N0 now contributes to each sample's weight
  (`accuracy²` plus `signal²` confidence), so low-strength reflected signals
  inside concrete buildings are strongly down-weighted.
- Samples beyond 12 m from the median are trimmed, fixes older than 4 s are
  rejected, and three clean samples at `<=10 m` with at least five used
  satellites normally auto-lock in 2–4 seconds.

### Improved — Calm, safe capture flow

- The locating dialog now shows three clear stages: Acquiring satellites →
  Stabilizing precision → Locked.
- The early "Use current fix now" action is unavailable until the 12-second
  indoor fallback. Weak indoor captures are stored only as drafts and the
  naming sheet prominently highlights Satellite Pin-Adjust.
- Foreground pre-warm is limited to Home and Map and always stops on pause;
  no service or background tracking is introduced.

### Improved — High-contrast maps with optional Google engine

- The default keyless Street map now uses OpenFreeMap Liberty with crisp
  cream roads, amber main roads, green parks, blue water, bilingual labels
  and visible 3-D buildings. Explicit Dark Street and Esri Satellite Hybrid
  layers remain available with correct attribution.
- Native Google Maps Compose can be enabled with a non-committed
  `GOOGLE_MAPS_API_KEY`; without a key the app uses MapLibre/OpenStreetMap
  and never requires Google Play Services or billing.
- Marker details and Satellite Pin-Adjust include one-tap verification in
  Google Maps.

### Fixed — English default and page-transition stability

- Fresh installations now launch in English while preserving the saved
  language choice and instant English/বাংলা Settings toggle.
- MapLibre views use TextureView mode, removing the translucent layer flash
  seen while switching pages. Bottom-tab changes are hard cuts with no
  overlapping heavy-screen crossfade or slide.
- Location, GNSS and map callbacks are lifecycle-scoped and removed on
  cancellation, pause, completion and ViewModel clear to prevent leaks and
  stale window-token access.

## [3.2.7] — 2026-12-16

The first public production release (`versionCode 11`). Identical features
to the v3.2.5/v3.2.6 builds below — their tags were consumed by two CI-only
failures before anything was published (the `gradlew` executable bit, then
a `.gitignore` rule that had silently kept `core/data/` sources out of git
since the native rewrite), so per the never-reuse rule the release
re-shipped as v3.2.7 with both root causes fixed. All existing customer
records are preserved exactly.

## [3.2.6] — 2026-12-16

Superseded before publication by v3.2.7 (see above): its CI run exposed
the `.gitignore` `data/` rule swallowing `core/data/CustomerRepository.kt`
(and its test) — the file existed on the Windows dev machine but was never
committed, so Linux CI could not resolve `core.data`. Nothing was released
at 3.2.6. The feature summary below is preserved as the v3.2.7 record.

### What's new — Offline Precision GNSS Engine

- Survey-grade accuracy offline: captures now average 5–7 fresh satellite
  fixes with inverse-variance weighting after throwing away cold-start drift
  fixes, stale fixes and sudden-jump spikes — typically ~3–6 m outdoors,
  with no internet, no paid API and no Play Services.
- Network (cell/Wi-Fi) locations are never accepted silently any more: they
  are offered only as an explicit, clearly-labelled approximate fallback.
- Live precision meter while capturing: satellite count (used/visible),
  colour-coded accuracy (Excellent ≤8 m, Good ≤15 m, Weak above), and a
  "Refining precision" progress bar — plus a "Use current fix now" button
  (from 25 m) so difficult spots never trap you.
- Optional Fast GPS Pre-warm (Settings, on by default): keeps the satellite
  lock warm only while the app is open on screen, so captures lock in a few
  seconds. Nothing runs in the background.
- Satellite Pin-Adjust: after a capture, optionally drag the map pin onto
  the exact roof or gate (Satellite Hybrid view included) — perfect inside
  concrete buildings. Already-saved customers can never be moved by edits.

### Carried over from v3.2.4

- New Plusweb logo: sharper launcher icon on every Android shape, plus a
  crisp brand mark in the top bar, About screen and update screens.
- Customer phone numbers: optional phone field when capturing or editing;
  tap to open the dialer, or use the Call button.
- Long-press any item in customer details to copy it instantly.
- Map layers button: rich Street, automatic Dark Street, and
  high-resolution Satellite view with roads and labels — still completely
  free with no API key. Hundreds of pins cluster smoothly as you zoom.
- Compact last-7-days capture activity chart on Home.
- Safer installs: HTTPS-only networking, no automatic backups, strongest
  APK signing — and guided help if you switch from a test build.

## [3.2.5] — 2026-12-16

Superseded before publication by v3.2.6 (see above): its tag was consumed
by the CI `gradlew` permission failure; nothing was released at 3.2.5.
The feature summary below is preserved as the v3.2.6 feature record.

### What's new — Offline Precision GNSS Engine

- Survey-grade accuracy offline: captures now average 5–7 fresh satellite
  fixes with inverse-variance weighting after throwing away cold-start drift
  fixes, stale fixes and sudden-jump spikes — typically ~3–6 m outdoors,
  with no internet, no paid API and no Play Services.
- Network (cell/Wi-Fi) locations are never accepted silently any more: they
  are offered only as an explicit, clearly-labelled approximate fallback.
- Live precision meter while capturing: satellite count (used/visible),
  colour-coded accuracy (Excellent ≤8 m, Good ≤15 m, Weak above), and a
  "Refining precision" progress bar — plus a "Use current fix now" button
  (from 25 m) so difficult spots never trap you.
- Optional Fast GPS Pre-warm (Settings, on by default): keeps the satellite
  lock warm only while the app is open on screen, so captures lock in a few
  seconds. Nothing runs in the background.
- Satellite Pin-Adjust: after a capture, optionally drag the map pin onto
  the exact roof or gate (Satellite Hybrid view included) — perfect inside
  concrete buildings. Already-saved customers can never be moved by edits.

### Carried over from v3.2.4

- New Plusweb logo: sharper launcher icon on every Android shape, plus a
  crisp brand mark in the top bar, About screen and update screens.
- Customer phone numbers: optional phone field when capturing or editing;
  tap to open the dialer, or use the Call button.
- Long-press any item in customer details to copy it instantly.
- Map layers button: rich Street, automatic Dark Street, and
  high-resolution Satellite view with roads and labels — still completely
  free with no API key. Hundreds of pins cluster smoothly as you zoom.
- Compact last-7-days capture activity chart on Home.
- Safer installs: HTTPS-only networking, no automatic backups, strongest
  APK signing — and guided help if you switch from a test build.

## [3.2.4] — 2026-12-16

New brand logo, customer phone numbers with one-tap calling, long-press copy
everywhere, a Google-Maps-grade free map upgrade, a 7-day activity chart and
installation-security hardening (`versionCode 8`). All existing customer
records are preserved exactly as they are.

### What's new

- New Plusweb logo: sharper launcher icon on every Android shape (circle,
  squircle, rounded square), plus a crisp brand mark in the top bar, About
  screen and update screens.
- Customer phone numbers: optional phone field when capturing or editing a
  customer. Tap the phone number to open the dialer, or use the Call button.
- Long-press any item in customer details (name, phone, coordinates, accuracy,
  saved time, source, address, notes) to copy it instantly.
- Map layers button: switch between a rich Street map, automatic Dark Street,
  and high-resolution Satellite view with roads and labels — still completely
  free with no API key.
- Hundreds of saved locations now cluster smoothly into count bubbles that
  expand as you zoom in, staying fast on low-end phones.
- Map search suggestions now appear right below the search bar with matching
  customers (by name or phone), and the stray dark circle behind the search
  bar is fixed.
- Home screen gains a compact last-7-days capture activity chart in brand
  green.
- Phone numbers are included in search, PDF/CSV export and backups — older
  backups without phone numbers still import perfectly.

### Improved & hardened

- Safer installs: automatic backups are off, network traffic is HTTPS-only,
  and release builds use the strongest APK signing schemes.
- If you are switching from a test build to this production release, the
  updater now explains the one-time backup → uninstall → install → import
  steps instead of showing a confusing error.

## [3.2.3] — 2026-12-16

Permanent auto-updater fix, rich changelog UI and a surgical smoothness/UI
pass (`versionCode 7`), prepared as a **local Testing APK only** under the
two-stage, approval-gated process (see `AGENT.md`). Nothing public was
published for this version; the public `version.json` was not touched.
Publication requires the owner's explicit
`Approve and publish version 3.2.3` approval.

### Fixed — auto-updater `UNKNOWN` ("Something went wrong") on device

- Root cause: `UpdateRepository.fetchManifestJsonOverHttps()` performed
  blocking `HttpURLConnection` work on the caller's dispatcher. The update
  check launched in `viewModelScope` (`Dispatchers.Main.immediate`) with no
  IO hop anywhere in `UpdateChecker`/`UpdateRepository`, so Android threw
  `NetworkOnMainThreadException` (a `RuntimeException`) which the catch-all
  mapped to `UpdateError.UNKNOWN`. The fetch lambda injection in JVM tests
  hid it because tests never ran real HTTP on a real Android main thread.
- Permanent fix: the whole check path (fetch + parse/validate + cache) is now
  confined to `Dispatchers.IO` inside `UpdateRepository` (injectable
  `ioDispatcher` for tests), `CancellationException` is rethrown instead of
  swallowed, corrupted cached manifests are ignored rather than fatal, and
  download/verify file work (`mkdirs`, `delete`, prefs init read) runs off
  Main. Verifier `PackageManager` runtime exceptions now map to
  `INVALID_APK`; `PackageInstaller.installApk` returns `Boolean` on failure.
- Diagnostics: new `UpdateLog` (`PluswebUpdater`) logs every mapped catch with
  stack traces (no user data); `UpdateUiState.errorDetail` carries a short
  non-sensitive reason (exception class / `HTTP <status>`) shown subtly on the
  mandatory gate, optional sheet, and Settings card.
- New JVM tests prove the fetch/cache never run on the caller thread,
  cancellation propagates, corrupted cache is ignored, the verbatim live
  placeholder `version.json` decides `UP_TO_DATE` for versionCode 7, and the
  `-`/`*`/`•` changelog parser handles bullets, paragraphs and Bangla text.

### Added — structured changelog & force-update UX (emerald tone unchanged)

- Pure `UpdateChangelog` parser + shared `UpdateChangelogCard`: bullet lines
  render as crisp emerald-bullet items, other lines as paragraphs, with a
  plain-text fallback.
- Mandatory gate restyle: brand badge, centered title/body, `vCurrent → vNew`
  pill, scrollable changelog card, ≥52dp primary action, byte-level progress
  (`62% · 21.4 MB / 35.6 MB`), install-permission guidance, retry/offline and
  subtle diagnostic states. Back remains blocked.
- Optional update is now a Material 3 bottom sheet with the same pill,
  changelog card, progress and full-width actions ("Later" still skips only
  that exact version).
- Settings → App update now shows a green-check "You're on the latest version
  (v3.2.3)" state, a neutral pre-check prompt, last-checked timestamp, and an
  in-button spinner while checking.

### Changed — 60fps smoothness (business logic unchanged)

- Bottom-nav state handling verified (`launchSingleTop` + `saveState` +
  `restoreState`); tab transitions trimmed to ~150–180 ms (reduced-motion
  still collapses to none). All lazy lists now use stable keys **and**
  `contentType`; `Format` caches `SimpleDateFormat`s per-thread (minSdk-24
  safe `ThreadLocal` subclass); Home avoids per-recomposition permission
  queries and unremembered filtering; `MainViewModel` exposes `asStateFlow`
  state plus hoisted GPS/`todayCount` refresh; Export selection is
  `rememberSaveable`. MapView lifecycle was verified strictly scoped.

### Changed — surgical UI defect fixes per screen

- **Home:** removed the duplicated "Plusweb Location" header (TopAppBar only);
  compact `HomeHero` capture card with inline GPS badge, prominent Capture
  CTA and polished 3-up KPI cards.
- **Accuracy wrap:** `Format.accuracyUi` binds the unit with non-breaking
  spaces (`±14.6\u00A0m`); metadata lines are single-line ellipsized.
- **Saved + CustomerCard:** moved to `ui/components` with full/compact
  layouts — exactly one Navigate affordance (tonal pill bar on Saved, circular
  tonal button on Home/Map), hairline divider, no floating top-right arrow.
  Sort is now a segmented Newest/Oldest control, separately from All/Today/
  7-day filter chips.
- **Detail sheet:** structured Material 3 sheet with avatar header, draft/
  category pills, icon metadata card, humanized GPS source labels
  (`network` → Network / Wi-Fi, `gps` → GPS Satellite, …), equal-height
  Open in Maps / Copy coords row, and a balanced Edit/Delete bottom bar.
- **Map/Export/Settings/About:** spacing/rhythm and equal-height action
  polish, consistent 16dp content rhythm, theme-token-only surfaces for
  Light/Dark crispness. Core Room schema, draft-first capture, MapLibre/OSM
  degradation, PDF/CSV and backup logic are unchanged; brand emerald kept.

### Changed — project organization (P4)

- Split monoliths behavior-preservingly: `MapScreen` (990 lines) into
  `MapScreen` + `MapSearchBar` + `MapSheets` + `MapMarkers`; `UpdateScreens`
  into `MandatoryUpdateScreen` + `OptionalUpdateSheet` + `UpdateUi`; Home hero
  into `HomeHero`; `CustomerCard` into `ui/components` (full/compact).
  Removed leftover unused imports; no dead/experimental files.
- `AGENT.md` gains the permanent **Project Structure, File Organization & Code
  Hygiene Rules** section (placement rules, prohibitions on mega-files,
  hardcoded colors/strings and Main-thread I/O, and the mandatory UI quality
  checklist). Native README / docs mirrors refreshed; contract paths
  (`build.gradle.kts`, root `version.json`, `Testing-APK/`, scripts, workflow)
  untouched.

## [3.2.2] — 2026-12-16

Update-check fix, theme-mode polish and a full UI alignment pass
(`versionCode 6`), prepared as a **local Testing APK only** under the
two-stage, approval-gated process (see `AGENT.md`). Nothing public was
published for this version; the public `version.json` was not touched.
Publication requires the owner's explicit
`Approve and publish version 3.2.2` approval.

### Fixed — auto-update "no internet" error

- Settings → App update no longer reports "An internet connection is
  needed…" for non-network failures. Root causes: every non-2xx HTTP
  response was thrown as a plain `IOException` and mapped to
  `NETWORK_OFFLINE`; every unexpected exception was also mapped offline;
  the initial all-zero-checksum placeholder manifest could be rejected
  as future-dated (device clock >48 h behind its `publishedAt`) instead
  of reading as up-to-date; and a stale fetch error could override a
  valid cached UP_TO_DATE decision in Settings.
- Failure states are now distinct end-to-end (repository → checker →
  ViewModel → UI): genuine transport failure → `NETWORK_OFFLINE`;
  HTTP 404/410 → new `MANIFEST_NOT_AVAILABLE`; other non-2xx/TLS →
  new `HTTP_ERROR`; malformed/untrusted/future-dated real manifest →
  `INVALID_MANIFEST`; anything else → `UNKNOWN`. New `UpdateHttpException`
  carries the status code; no `ConnectivityManager` pre-check was added
  (the attempt is the honest connectivity signal; `INTERNET` permission
  was already declared).
- The initial placeholder (`sha256` all-zero) is recognised in
  `UpdateManifestParser`/`UpdatePolicy` **before** the future-dated
  check and always decides UP_TO_DATE — it can never prompt, download,
  or gate, and `ApkVerifier`/`UpdateViewModel` reject it defensively.
  A valid manifest deciding UP_TO_DATE (incl. `latest <= installed`)
  now clears stale errors in the checker and Settings. Parser, trusted
  URL, SHA-256, package and signer verification for real updates are
  unchanged and not weakened.
- New JVM tests cover HTTP 404/503 vs offline vs unknown, placeholder
  up-to-date (incl. far-future `publishedAt` and newer+forced shape),
  and real future-dated manifests staying invalid.

### Changed — theme mode

- System (Auto) remains the stored default, so a fresh install follows
  the device Light/Dark setting; Light/Dark stay as manual overrides in
  Settings, now presented as a Material 3 single-choice segmented row
  (System / Light / Dark) inside a grouped card, with a bilingual hint.
  Language uses the same segmented pattern. Status/navigation bar icon
  contrast now follows the *resolved* theme on every override change
  (edge-to-edge).

### Changed — UI/UX polish (brand emerald tone unchanged)

- Design-system completion within the existing palette: all Material 3
  tonal tokens now derive from the emerald family (previously
  unspecified tokens fell back to baseline purple/pink, e.g. draft-card
  containers), full typography scale with Bangla-safe line heights,
  shared `AppCard` (16 dp corners, hairline outline, 16 dp padding),
  14 dp search/input corners, ≥48 dp primary buttons, and ≥56 dp search
  fields.
- Fixed a zero-size `Spacer(Modifier.padding(...))` in the customer
  form sheet so Cancel/Save no longer touch; the mandatory update gate
  now consumes status/navigation insets (it replaces the Scaffold);
  the map marker sheet gained navigation-bar padding; the floating map
  search no longer draws a nested double outline; Export shows a single
  progress indicator with icon-container PDF/CSV cards.
- Settings cards are grouped (Theme, Language, Backup, App Update,
  About) and the duplicate adjacent `Version: X.Y.Z (N)` lines were
  removed — version now appears once in Settings (About card), while
  the App Update card shows status only. Home brand text, About rows,
  top-bar titles and chip rows were hardened for 360 dp widths and
  1.3× font scales. No business logic, schema, or strings behaviour
  changed beyond the two new bilingual update-error strings and the
  theme hint.

## [3.2.1] — 2026-12-16

UI/UX refinement, bug-fix and rebrand release candidate (`versionCode 5`),
prepared as a **local Testing APK only** under the two-stage,
approval-gated process (see `AGENT.md`). Nothing public was published for
this version; publication requires the owner's explicit
`Approve and publish version 3.2.1` approval.

### Changed — product identity

- Final app name is **Plusweb Location**; company **Plusweb Solution Ltd.**;
  Founder **Rafat**. Display name, About page, PDF report title/footer,
  export/backup filenames and docs now use these exact names. Package id
  (`com.oneclick.locationfinder`), Room database name, GitHub repository,
  release-asset filename contract and backup-format id are unchanged so
  records and update compatibility are preserved.

### Added

- **Home customer search**: Room-backed, partial, case-insensitive field on
  Home with clear button and helpful empty state; results show saved
  coordinates and open customer details. Works fully offline.
- **Map search**: modern floating search bar (customer name + saved
  address, offline Room records only, no remote geocoding), suggestion
  list with clear button; selecting a result animates the camera, shows a
  larger highlighted pin, and opens the marker bottom sheet. The offline
  fallback list is searchable too.
- **Map redesign**: floating rounded search + GPS-status pill, bottom-sheet
  marker details, relocated loading/empty notices, persistent OSM
  attribution, and a clear current-location FAB.
- **Navigation transitions**: subtle fade + short slide (detail screens
  slide further), consistent enter/exit/pop motion, disabled when the
  system animator duration scale is 0 (reduced motion).
- **Export redesign**: total + today's-count stat cards, export preview
  (count + first records), progress indicator while generating, and
  icon-led PDF/CSV cards. PDF/CSV contents and Bangla/English support are
  unchanged.
- **Professional About page** (entirely in English): full product
  description, Developer **Rafat**, Organization **Plusweb Solution Ltd.**,
  and the credit "Created by Rafat — Founder".

### Fixed

- Saved/Home/Map (and other screens) side clipping/dead gaps: the Scaffold
  padding was applied twice (NavHost modifier + each screen). Padding is
  now consumed once per screen; `CustomerCard` actions moved to a
  full-width row so long names/coordinates and large font scales wrap
  inside the card on narrow screens.
- Saved-screen state (query/sort/filter) now survives rotation/process
  recreation; search fields gained clear buttons.
- SQL `LIKE` wildcards (`%`, `_`, `\`) typed into search now match
  literally via `ESCAPE '\'` pattern escaping in the repository.
- Map camera is persisted on pause (not only on dispose), and the marker
  tap threshold is density-aware (56 dp) instead of a fixed 160 px.
- Customer edit form resets when opened for a different record (stale
  field values bug).
- PDF footer no longer hard-codes an old version string.

### Release process

- Two-stage approval-gated workflow (`scripts/prepare-release.ps1`,
  `scripts/publish-approved-release.ps1`): Stage 1 builds/verifies a local
  Testing APK in `Testing-APK/`; Stage 2 publishes only after the exact
  owner approval phrase. No public tag, push, or `version.json` change
  happens at Stage 1.

## [3.2.0] — 2026-12-16

First production-release-system version of the native app
(`versionCode 4`). Prepared for the first signed public release via the
GitHub Actions tag workflow; see `RELEASE_GUIDE.md` for the one-time
signing setup and the debug→production signing migration.

### Added

- **In-app automatic updates** (`core/update/`): strict `version.json`
  manifest parsing/validation (application id, semver/tag consistency,
  trusted GitHub Releases APK URL, SHA-256 shape, UTC timestamp),
  startup + throttled foreground checks over HTTPS with a
  validated-manifest offline cache, and a pure mandatory/optional
  policy (`forceUpdate && installed < minimumSupportedVersionCode`).
- **Mandatory update gate**: a non-dismissable full-screen gate (current/
  new version, release notes, download progress, install-permission
  guidance, retry, offline messaging) replaces the normal UI until the
  verified update is installed; optional updates use a skippable dialog
  with a per-version "skip" record. Settings gained a manual
  "Check for updates" row. No customer data is ever sent by these checks.
- **Verified downloads**: HTTPS streaming downloader (`.part` file +
  atomic rename, progress, size cap) and a verifier that requires
  SHA-256, package id, minimum versionCode **and** signing-certificate
  match with the installed app before Android's official installer is
  offered. Installs are always user-approved via the system installer
  (`REQUEST_INSTALL_PACKAGES` + Settings guidance on Android 8+); nothing
  installs silently. New Bangla + English strings throughout.
- **Automated public releases**: `.github/workflows/release-apk.yml`
  (strict tag validation, version-match + monotonic-versionCode checks,
  unit tests, lint, production-signed build from GitHub secrets,
  signature/package/SHA-256 verification, GitHub Release with APK +
  `SHA256.txt`, then a guarded `version.json` update on `main` and raw
  URL verification), plus `version.json` at the repo root and the
  `scripts/generate-version-json.mjs`,
  `scripts/extract-changelog-section.mjs` and
  `scripts/generate-release-notes.mjs` tooling.
- Unit tests for the updater: manifest rejection matrix, policy gate
  matrix, checker offline/cache behaviour, SHA-256/fingerprint helpers.

### Changed

- Production signing is wired in `native-app/app/build.gradle.kts` from
  environment variables only (`ANDROID_KEYSTORE_PATH` + the
  `ANDROID_KEY_*` secrets in CI); local release builds remain unsigned
  without them and never fall back to the debug key.
- Documentation consolidated: root `AGENT.md` (incl. the Automated
  Release Protocol), `README.md`, `ARCHITECTURE.md`,
  `SECURITY_PRIVACY.md`, `RELEASE_GUIDE.md` and `TESTING_QA.md` now
  describe the native app and its release/update system; `.gitignore`
  hardened against secrets, keystores and APK binaries.

### Security

- The update channel trusts only the exact official manifest URL and
  the exact per-tag GitHub Releases APK URL, verifies checksums and
  signer identity end-to-end, and rejects malformed/future-dated
  manifests and downgrade manifests.
- Release workflow uses only the built-in `GITHUB_TOKEN`
  (`contents: write`), pinned action SHAs, serialized `version.json`
  updates, no force-push, and deletes the decoded keystore from the
  runner after the build.

### Known limitations / migration

- v3.1.0 test APKs are debug-signed; the first production release
  cannot install over them. Users must export a backup, uninstall the
  test build, install the production APK, then import the backup
  (see `RELEASE_GUIDE.md` §Signing migration). Same-signer production
  upgrades after that keep every record in place.
- ARM devices only (`arm64-v8a`/`armeabi-v7a`); OpenFreeMap tiles need
  internet and have no SLA (records/capture/exports keep working offline).

## [Unreleased]

### Fixed — Web Crypto cross-realm salts (2026-12-15 cleanup pass)

- `hashPassword`/`verifyPassword` and encrypted-backup AES-GCM now pass
  typed-array views to Web Crypto instead of `.buffer` ArrayBuffers. In
  multi-realm test hosts (jsdom on Windows) a foreign-realm ArrayBuffer
  fails Node Web Crypto's internal check ("salt is not instance of
  ArrayBuffer…"), which failed 8 component/hook tests; browsers were
  unaffected (single realm) and the byte-level formats are unchanged.
  Suite: 119/119 tests, strict typecheck, and production build pass.
- Project cleanup: removed stray `node_modules_old/` (single leftover
  `esbuild.exe`) and regenerated `dist/`; fixed the Capacitor-template
  Android tests to the real package `com.oneclick.locationfinder`
  (instrumented test previously asserted `com.getcapacitor.app`).
  Pre-cleanup git checkpoint tagged `pre-cleanup-checkpoint-2026-12-15`.

### Changed — offline-first architecture (v2.0.0 line)

- **Removed the Node/Express server, SQLite backend, HTTP sessions and CSRF**
  (`server/`, `scripts/dev*.mjs`, API-backed hooks). The phone is now the
  server: all persistence is Dexie/IndexedDB on-device
  (`src/core/database/db.ts`, `src/features/**`). The original server-backed
  project was checkpointed to git and a tarball backup outside the repo
  before the rewrite.
- Local multi-user auth: PBKDF2-hashed passwords (Web Crypto, bcryptjs
  fallback), 5-attempt lockout, idle auto-lock sessions, forced password
  change for temporary/dev-seeded passwords, secure **first-run Super Admin
  setup** in production builds (no universal `admin/admin123` backdoor;
  dev/test builds still seed it with a forced change).
- Role/permission enforcement moved into local services (actor reloaded from
  DB): Super Admin user management, Admin read-only subsets, per-user data
  isolation with `NOT_FOUND` (no existence leak) for non-owners.
- Native-style mobile IA: Home, Map, Saved Locations, Notes, Export &
  Backup, Profile & Settings (+ permission-gated Dashboard/Users/Activity).
  Records pages gained favourites-only, category, date-range filters and
  pagination; favourite/category/tags are now editable per record.
- CSV gained the 9th **Owner** column (spec order); exports are audit-logged
  locally. Self-hosted Hind Siliguri fonts (no Google Fonts requests) so the
  UI is identical offline.
- GPS now prefers the Capacitor Geolocation plugin on native (runtime
  permissions, works offline) with browser Geolocation fallback on web.
- PWA: hand-written service worker + web manifest + generated icons;
  Capacitor 6 Android project scaffolded (`android/`, minSdk 22) with
  location permissions declared.

### Added

- Backup & restore: plain or AES-GCM-encrypted (password) JSON backups with
  validated preview; merge import never silently overwrites existing data.
- Docs: `AGENT.md`, `ARCHITECTURE.md`, `SECURITY_PRIVACY.md`, `TESTING_QA.md`,
  `RELEASE_GUIDE.md`; static update-manifest generator
  (`scripts/generate-update-manifest.mjs`).
- Offline indicator on the Map screen; storage usage on Home.

### Removed (superseded by the local stack)

- Express/SQLite server + server integration tests; API client with CSRF
  token handling (`src/auth/api.ts` is now an error-helper shim); legacy
  `noteStorage`/`useSavedLocations` IndexedDB hook (replaced by Dexie
  services), each covered by new local-service/hook tests.

## [1.0.0] — previous server-backed release

- React 19 + Google Maps click-to-coordinates, GPS, reverse geocoding,
  saved location notes, PDF (embedded Hind Siliguri) and CSV exports,
  server-side auth/RBAC with SQLite. Superseded by the offline-first v2
  line above; preserved in git history (`checkpoint` commit) and in the
  pre-rewrite tarball backup.
