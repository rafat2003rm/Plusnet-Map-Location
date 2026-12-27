# TESTING_QA.md — automated tests, updater scenarios, manual QA

## Native app (primary product)

```powershell
cd native-app
.\build.ps1 testDebugUnitTest        # JVM unit tests (no emulator needed)
.\build.ps1 lintRelease              # Android lint, release variant
.\build.ps1 assembleRelease          # release build (unsigned without signing env)
.\build.ps1                          # tests + debug APK
```

| Suite | Covers |
|---|---|
| `ValidationTest`, `CsvExporterTest`, `KmlExporterTest`, `GeoDistanceTest`, `IndoorPrecisionTest`, `BestFixSelectorTest`, `CustomerRepositoryTest` (fake DAO), `BackupSerializerTest`, `MiniJsonTest`, `NominatimTest`, `OsmdroidTileSourcesTest`, `MarkerClustererTest` | Native guarantees: draft-first persistence, coordinate validation, CSV/KML contracts, Haversine distance, indoor rooftop policy, best-fix rules, identity/photo persistence, backup round-trips incl. legacy formats, osmdroid tile URL/axis/zoom ceilings, and viewport/zoom clustering. |
| `UpdateManifestTest` | Valid manifest parses; wrong applicationId, malformed JSON, unsupported schemaVersion, non-semver name, tag mismatch, min>latest, bad checksum, HTTP/untrusted/wrong-tag APK URLs and malformed `publishedAt` all rejected; trusted URL + manifest URL constants pinned. v3.2.3: verbatim live placeholder `version.json` parses and decides `UP_TO_DATE` for versionCode 7 (and 6) without throwing. |
| `UpdateRepositoryTest` (v3.2.3) | Dispatcher offload: fetch + cache never run on the caller thread when Main-bound; `CancellationException` propagates instead of becoming `UNKNOWN`; corrupted cached manifests are ignored; `errorDetail` is populated (`HTTP 503`, `IllegalStateException`, `IOException`) and `diagnosticText` is class-name-only. |
| `UpdateChangelogTest` (v3.2.3) | `-`/`*`/`•` lines become bullets, plain lines become paragraphs, mixed order preserved, blank/lone markers dropped, Bangla survives, CRLF == LF, null/blank notes yield an empty list. |
| `UpdatePolicyTest` | Mandatory gate iff `forceUpdate && installed < minimum`; no gate at/above minimum; optional when above minimum but behind latest; `forceUpdate=false` stays optional; older/equal manifests never force (no downgrade); >48h future-dated manifests rejected; per-version optional skip. |
| `UpdateCheckerTest` (fakes, no network) | Newer mandatory release gates an old install; already-updated install ungated; invalid/wrong-appId manifests fall back to no-gate; offline with **no cache** allows local use (`NETWORK_OFFLINE`, ungated); offline with a previously validated mandatory manifest **keeps the gate from cache**; successful fetches are cached. v3.2.2: HTTP 404 → `MANIFEST_NOT_AVAILABLE` and 503 → `HTTP_ERROR` (both distinct from offline); unexpected exceptions → `UNKNOWN`; the all-zero placeholder (installed-newer, newer+forced, and far-future `publishedAt` shapes) is cleanly UP_TO_DATE with no error and never gates, while a real future-dated manifest stays `INVALID_MANIFEST`. `UpdateManifestTest`/`UpdatePolicyTest` cover placeholder recognition and the never-gate policy. |
| `ApkVerifierTest` | SHA-256 known vector (`"abc"`) and file hashing; checksum case-insensitivity/mismatch; signing-fingerprint normalisation (colons/case) and mismatch detection (incl. the v3.1.0 debug-cert fingerprint as a fixture). |
| `SearchQueryTest` (v3.2.1) | `escapeForLike` escapes `%`/`_`/`\` so typed wildcards match literally; the offline map/home predicate `matchesCustomerQuery` is partial + case-insensitive over name and saved address (also notes/category), rejects blank queries. |
| `CustomerRepositoryTest` (extended v3.2.1) | Partial case-insensitive Room search by name fragment (Home search), newest-first ordering; pre-existing draft-first persistence, coordinate validation and import-merge guarantees unchanged. |
| `AppDatabaseMigrationTest` (v3.3.0) | Room schema v3 is pinned and destructive fallback is prohibited. A JVM SQLite test creates a v2 table with a representative customer, executes the exact four `MIGRATION_2_3` `ALTER TABLE` statements, and verifies every old phone/coordinate/accuracy/source/address/notes/category/timestamp value is preserved while customerCode/floorFlat/boxInfo/photoPath default to empty strings. `PRAGMA integrity_check` must return `ok`. |
| `ValidationTest` phone cases (v3.2.4) | Optional blank phone; BD/international display formats accepted; junk/misplaced `+`/too-short/too-long rejected; `sanitizePhone` keeps only phone characters; `dialablePhone` yields `tel:`-safe form; search matches phone by display form and digits-only. |
| `CsvExporterTest` phone cases (v3.2.4) | `Phone Number` column after Customer Name; values exported, `+`-leading numbers formula-neutralised (`'+880…`), missing phone renders an empty field. |
| `BackupSerializerTest` phone cases (v3.2.4) | `phone` round-trips in plain + encrypted backups; verbatim pre-v3.2.4 backup (no `phone` key) imports with `phone = ""`. |
| `WeeklyActivityTest` (v3.2.4) | 7 local day-starts ending today; counts bucket today/yesterday/window-edge correctly, ignore out-of-window/future records; empty input yields seven zeros. |
| `OsmdroidTileSourcesTest` (v3.3.3, updated v3.3.11) | Pure JVM: OSM Street URL uses exact `{z}/{x}/{y}` and maxZoom 19; Esri Street/Imagery/**World Imagery Clarity**/Boundaries/Dark use exact `{z}/{y}/{x}` with maxZoom 16/18/**18**/16/15 and minZoom 0; layer resolution maps Street/RasterStreet→OSM, Satellite→**fast `server.arcgisonline.com` World Imagery** base (v3.3.11 default, pinned URL) + Boundaries overlay (Clarity kept as the documented alternate), Dark→Dark Gray Base. Micro-label zoom threshold (16.5) cases live in `MapZoomPolicyTest`. |
| `MarkerClustererTest` (v3.3.3) | Pure JVM: zoom >= 15.5 yields individual `Single` pins; zoom < 15.5 clusters dense points into `Cluster` count badges with sorted ids and centroids near members; every point represented exactly once; empty input returns empty. |
| `MapZoomPolicyTest` (v3.3.6, updated v3.3.10) | Pure JVM: view max zoom clamps STRICTLY to every tile source's native sharp max (OSM 19→19, Esri Imagery/Clarity 18→18, Esri Street/Boundaries 16→16, Dark 15→15) with the 21.0 hard ceiling and min-zoom clamp — the v3.3.5 +2 and v3.3.6 +1 blurry-satellite overscan regressions can never come back; `DEFAULT_DETAIL_ZOOM` is pinned at the crisp 17.2 (≤ the satellite native ceiling); the debounced re-cluster rule fires on ≥0.4 zoom-level deltas or any crossing of the 15.5 cluster/split threshold (both directions), ignores sub-0.4 pinch jitter and non-finite zoom; the clusterer threshold stays in sync with the policy (15.5 → singles, 15.49 → dense points cluster). |
| `ValidationTest` customer-code cases (v3.3.7 H-1) | `normaliseCustomerCode` trims/lowercases/strips whitespace-hyphens-underscores (`"PNCM 059"` = `"PNCM-059"` = `"pncm_059"` = `"PNCM059"`); `findDuplicate` collides across all separator variants at the same coordinates and never collides a genuinely different code; `matchesCustomerQuery` matches `"PNCM059"` ↔ `"PNCM-059"` both ways, keeps partial fragments, and a separator-only query never matches everything. |
| `CustomerRepositoryTest` separator variants (v3.3.7 H-1) | Repository duplicate detection and import merge both treat `"PNCM059"`/`"PNCM-059"`/`"pncm 059"`/`"pncm_059"` as the same customer while Room keeps the user's trimmed display text unchanged. |
| `ApkVerifyCleanupTest` (v3.3.7 M-3) | `verifyApkWithCleanup`: a `CancellationException` mid-verification deletes the unverified APK (under `NonCancellable`) and rethrows; `Ok`/`Failed` results and unexpected exceptions pass through untouched for the caller's existing mapping/cleanup. |
| `CustomerPhotoSweepTest` (v3.3.7 M-4) | `deleteOrphans` removes only unreferenced `.webp` files directly inside the photo directory (referenced/trimmed paths survive, non-webp files and subdirectories untouched, missing directory is a no-op); `clearDirectory` wipes camera-temp files but keeps the directory. |
| `UpdateUiStateTest` (v3.3.7 M-8) | The optional sheet hides after a transient dismiss (`dismissedOptionalVersionCode`) for that exact version only; a newer release is still offered; the permanent skip (`skippedOptionalVersionCode`) keeps hiding; mandatory decisions and placeholder manifests never show the optional sheet. |
| `FormatTest` (v3.3.7 L-3) | `endOfDay` is DST-safe in America/New_York: a normal 24-h day ends at 23:59:59.999 local; the 2026-03-08 spring-forward day spans exactly 23 h (the old fixed +86 400 000 leaked into the next day); the 2026-11-01 fall-back day spans exactly 25 h (the old code cut off the last real hour). |
| `MiniJsonTest` literal cases (v3.3.7 L-8) | `true`/`false`/`null` must end at EOF or a valid JSON delimiter (whitespace, `,`, `]`, `}`); `"truex"`, `"nullx"`, `"falsey"`, `[truex]`, `{"a":nullx}` and `[1, truese]` are all rejected, while valid literals in bare/array/object/whitespace positions still parse. |
| `LocationCapturePolicyTest` (v3.3.8, updated v3.3.10) | Pure JVM: unified tier boundaries ≤8.0 / 8.1–15.0 / >15.0 m + roof-snap highlight; silent refinement accepts only `new < current − 0.5 m`, rejects invalid accuracy, stops on manual adjust/save/close/pause/≤5.5 m/**12 s** (v3.3.10 cap), locks pill at ≤6 m or cap, and **starts only for missing accuracy or >6.0 m** (the v3.3.8 warm-burst/fast-spinner policy rows were removed with the machinery in v3.3.10 — their replacements live in `RollingPinpointBufferTest`). |
| `LiveCapturePolicyTest` (v3.3.9, updated v3.3.10) | Pure JVM: usability accepts indoor 18–40 m fixes at any age (no 4 s/12 m/25 m rejection, never a "no fix" outcome), rejects only mock/invalid/bogus-accuracy fixes; `ImmediateFixCascade` priority order (memory → fused last → fused current → GPS → NETWORK), 60 s window boundary, mock/stale fall-through — the cascade is v3.3.10's 5 s best-available capture fallback; persisted-source contract (`fused_gps` / legacy `manual_pin`) pinned. (The `LiveCaptureState` fly-in reducer was deleted with `LiveCaptureMapSheet`.) |
| `RollingPinpointBufferTest` (v3.3.10) | Pure JVM: rolling window keeps ≤6 fresh (≤8 s) valid non-mock samples with oldest-first pruning; C/N0 + inverse-variance weighting (`max(cn0,15)²/max(σ,1)²`, neutral floor, 25 m default σ) pulls the pinpoint toward the sharper/stronger-signal fix; spike outliers >15 m from the rolling median are rejected once ≥3 samples exist (small legitimate steps still accepted, <3 samples never frozen); `isPinpointReady` boundaries — ≤8.5 m (8.5 yes / 8.51 no) and fresh ≤6 s (6000 ms yes / 6001 ms no), weighted-RMS estimate between sample sigmas; converged pair ≤5 m (identical timestamps and single samples are not pairs); satellite count rides the estimate; `DirectCapturePolicy` — Path A instant hot-lock thresholds, Path B lock rules (ready / converged pair / 5 s cap, no estimate never "locks"), and the best-available fallback (buffer wins, cascade next, null when no fix anywhere — never fabricated). |
| `MotionClassifierTest` (v3.3.11) | Pure JVM: quiet device is MOVING until 1.0 s of stillness then STATIONARY (linear RMS < 0.35 m/s², gyro RMS < 0.25 rad/s over 1.2 s); one loud shake breaks stationarity immediately; gyro-only and accelerometer-only quiet readings both classify (cheap phones without a gyro degrade cleanly); walking-level gyro never stationary; reset returns UNKNOWN; RMS helper; heading smoothing wraps 359°↔1° through north, never south. |
| `SensorFusedKalmanFilterTest` (v3.3.11) | Pure JVM: first fix initializes; mock/invalid rejected; stationary 12 m spike in 1 s rejected as multipath (state/accuracy untouched) while the same jump while MOVING is accepted and small <8 m jitter still fuses; stationary variance converges below the 6 m raw sigma onto the standing point; moving filter tracks a 1.5 m/s walking path with <2 m lag; L5 band edges (1164/1189 MHz inclusive, L1 excluded), 1.35× boost at ≥2 L5 satellites (neutral at 0/1/null), buffer `weightFor` multiplier and faster L5 accuracy tightening; `RollingPinpointBuffer` integration (stationary spike never enters the window, moving estimate + `l5UsedCount`/`motionState` ride the estimate, UNKNOWN keeps the classic weighted pinpoint). |
| `MapCameraCommandTest` (updated v3.3.10) | Unique `requestId` per command so every camera snap re-triggers; the `animate` fly-in flag is gone (all camera moves are crisp instant snaps). |
| `MiniJsonTest` depth cases (v3.3.12 STB-1) | Nesting beyond `MAX_NESTING_DEPTH` (128) throws `MiniJson.ParseException` (1k/5k/10k array/object payloads, mixed containers) instead of `StackOverflowError`; exactly-128-level payloads still parse and the innermost value survives; `BackupSerializerTest` maps a 5 000-level backup payload to a clean `BackupParseException`. |
| `BackupImportLimitsTest` (v3.3.12 STB-2) | `readBoundedUtf8` decodes small UTF-8 payloads (incl. Bangla), accepts exactly the cap and rejects one byte beyond with the "too large" message, and rejects a huge stream while streaming (before any String allocation); `declaredSizeAllowed` permits null/negative/≤50 MB declared sizes and rejects above. |
| `BackupCryptoTest` (v3.3.12 SEC-1) | `encrypt` rejects 7-character passwords (and `buildBackupJson` end to end), accepts the 8-character minimum with a round-trip; `decrypt` stays backward-compatible — a hand-built legacy 4-character-password GCM cipher still decrypts. |
| `UpdateCacheSweepTest` (v3.3.12 STB-5) | Missing `cacheDir/updates` is a no-op; an empty keep-set sweeps every stale APK/`.part` file; the named current-release artifact survives while older APKs and stranded `.part` files are deleted; already-removed files are tolerated. |
| `GeoUriTest` (v3.3.12 SEC-3) | Parentheses and other reserved/sub-delims are percent-encoded, RFC 3986 unreserved characters stay literal, Bangla labels UTF-8-encode byte-exact, astral-plane emoji encode as one surrogate-pair-aware sequence, and `viewUri` keeps exactly the two label delimiters literal. |
| `CustomerRepositoryTest` preview slice (v3.3.12 STB-6) | `getInRangeLimited` returns the first N rows chronologically (out-of-range rows excluded), matches the full `getInRange` order when the limit exceeds the range, and a zero limit returns nothing. |
| `LocationInputParserTest` (v3.3.13) | All five priorities in order (pin `!3d/!4d` beats the viewport in the same URL; `q=`/`query=`/`ll=`/`destination=`/`center=` with plain and `%2C`-encoded commas and trailing place ids; `/@lat,lng`; full DMS incl. decimal degrees and S/W hemispheres; raw comma/semicolon/space pairs); coordinates inside Bangla WhatsApp messages extract; direct text beats a short link in the same message; `maps.app.goo.gl`/`goo.gl` detection (incl. embedded links and http variants); (0,0)/out-of-range/NaN rejected with fall-through; integer-only pairs ("Room 12, Flat 3") never match; blank/junk → `NotFound`. |
| `GoogleMapsLinkResolverHostTest` (v3.3.13) | HTTPS-only + exact host allowlist: all six allowed hosts pass (case-normalised); `http://` rejected; lookalikes (`maps.app.goo.gl.evil.com`, `goo.gl.evil.tld`), `www.goo.gl`, loopback/private/metadata hosts rejected; userinfo tricks and non-443 ports rejected; trailing-dot/malformed/empty/`javascript:`/scheme-relative inputs rejected; 5-hop / 5 s / 64 KB safety budgets pinned. |
| `ManualPlacementPolicyTest` (v3.3.13) | `manual_pin`, `pin_adjusted`, `pasted_link`, `pasted_coords`, `csv_import` are manual (trim + case-insensitive); GPS/backup sources and null/blank are not; the persisted source strings are pinned so a rename cannot silently re-enable GPS refinement over human-placed drafts. |
| `CustomerMergePolicyTest` (v3.3.13) | `PNCM059` vs `pncm-059` vs `pncm 059` merge into the existing row (zero duplicates, existing display text kept); all-blank incoming is an honest no-op; blank incoming never wipes populated name/phone/box/floor/address/notes; blank existing fields fill; newer `updatedAt` wins conflicts, older incoming never overrides; identical re-import = unchanged; local `photoPath` preserved; finalized coordinates immutable while drafts adopt incoming coordinates and finalize; different codes never merge; id-collision inserts get a fresh id; same-file duplicate codes merge into one insert. |
| `CsvImporterTest` (v3.3.13) | Our own `CsvExporter` output round-trips; ISP aliases (`PPPoE ID`/`Name`/`Mobile`/`Lat`/`Lon`/`TJ Box`/`Remarks`/`Cat`) map case-insensitively; a bare `ID` row-number column loses to `Customer Code`; RFC 4180 embedded commas/quotes/CRLF-newlines honoured; BOM + bare LF handled; invalid rows (missing/non-numeric/out-of-range/(0,0)) skipped with honest counts while empty lines are not data; identity-less rows become drafts; missing lat/lng columns and empty files fail cleanly; length caps enforced; merge integration — re-importing an updated spreadsheet never duplicates (`pncm-059` merges into `PNCM059`, blank name never wipes, newer phone wins, photo + finalized coords safe); formula-looking cells stored verbatim and re-neutralised on export. |
| `CustomerRepositoryTest` smart merge (v3.3.13) | `previewSmartMerge`/`smartMerge` through the fake DAO: separator-variant PPPoE IDs merge without duplicates (original row id kept, blank name never wipes, newer phone wins, blank box fills, local photo + finalized coordinates safe), unmatched rows insert, identical rows stay untouched (unchanged count), and (0,0) coordinates are rejected at the repository boundary. |
| `CustomerRepositoryTest` live refinement (v3.3.8) | `refineDraftCoordinates` updates latitude, longitude, accuracy and updatedAt for an unnamed draft; after `completeDraft` a late better fix returns false and leaves finalized coordinates/accuracy unchanged. |
| `PrecisionFixAveragerTest` (v3.2.10, extended v3.3.3/v3.3.5/v3.3.8) | Plus the existing v3.2.8 convergence cases and the Tier-1 fast-lock cases: 2–3 fixes with `<= 10.0 m` accuracy and pairwise spread `<= 6.0 m` fast-lock (returns a fix, 10 m/9.5 m boundary accepted), spread `> 6 m` or accuracy `> 10 m` returns null, `< 2` samples and network-only fixes return null. v3.3.5 adds the indoor-fused matrix: a fused fix (`accuracy = 8.5f`, `usedInFix = 0`, 42 visible) is accepted and fast-locks cleanly; a raw `gps` fix stays `RejectedSatellites` at `usedInFix = 3`; fused fixes are eligible to 12 m while a GPS fix at 11.5 m is `RejectedAccuracy`; a falling satellite count never clears a fused burst; `canFinalizePartial` allows a fused burst at the hard cap with the satellite gate never passed; `isFusedFix`/`isPlatformGpsFix` classify the two sources. v3.3.8 pins the capture spinner timeout at 12 000 ms. |
| `WifiScanStatusRuleTest` (v3.3.5) | Pure rule: Wi-Fi OFF is the only state that raises the tip, Wi-Fi enabled never reports throttling, a missing WifiManager stays UNKNOWN. |
| `UpdatePolicyTest` (v3.3.0 release policy) | The optional release remains `forceUpdate=false` with `minimumSupportedVersionCode=12`; the generated v3.3.0 manifest has latest versionCode 15 and does not force an installed v3.2.8+ user. |
| `PrecisionFixAveragerTest` (v3.2.8) | Accuracy+C/N0 weighting favours clean strong signals; missing C/N0 uses neutral weighting; refined accuracy remains realistic (never 0 and never better than the median raw sigma); >12 m median-distance outliers are trimmed; fixes older than 4 s are rejected; the used-satellite gate requires at least 5; three clean samples are required for stabilization; fused and platform GPS candidates are distinguished while network-only fixes never auto-lock. |
| `AppPreferencesTest` (v3.2.8) | Null/empty/unknown language codes resolve to English; saved `bn` and `en` values remain supported. |
| `CustomerRepositoryTest` pin-adjust (v3.2.5) | Draft pin moves + `gpsSource = pin_adjusted` with accuracy metadata unchanged; finalized (named) record refuses pin moves — coordinates immutable. |
| `CustomerRepositoryTest` ISP/photo (v3.3.0) | customerCode/floorFlat/boxInfo survive completion and normal edits; replacing a photo deletes only the old private file; deleting a customer deletes its attached file. |
| `GeoDistanceTest` (v3.3.0) | Haversine zero distance, one-degree latitude, Dhaka–Kolkata, antimeridian, symmetry, and non-finite input behavior. |
| `IndoorPrecisionTest` (v3.3.0) | Accuracy exactly 8 m does not trigger; >8 m does; weak C/N0 triggers independently; threshold/null/NaN/infinity cases are explicit. |
| `KmlExporterTest` (v3.3.0) | KML 2.2 namespace and XML well-formedness, placemark count, longitude/latitude/altitude order, required ISP/accuracy/address fields, XML escaping, Bangla, blank names, and UTF-8 bytes without BOM. |
| `ValidationTest` (v3.3.1) | Name validation allows empty/blank; `validateCustomerCode` (now `validateRequiredCustomerCode`) enforces non-empty ≤60 chars; `findDuplicate` matches on `customerCode` (case-insensitive) when present, falls back to `name` for legacy records. |
| `CustomerRepositoryTest` (v3.3.1) | PPPoE-only save (blank name + valid customerCode) succeeds; duplicate detection on customerCode case-insensitive; legacy name-only record compatibility; updateDetails requires customerCode; blank customerCode rejected. |
| `MapProviderConfigTest` (v3.3.1) | Street style uses OSM maxzoom 19 + Esri Street maxzoom 16 (OSM first); Satellite: imagery maxzoom 18, roads/labels maxzoom 16; Dark: both maxzoom 15; Raster Street: OSM only maxzoom 19; no Esri source exceeds declared ceiling. |
| `UpdateNotificationManagerTest` (v3.3.1) | Pure notification deduplication policy: the first release notifies, the same versionCode does not, a newer versionCode notifies, and an older versionCode never notifies. |
| `UpdateCheckWorkerTest` (v3.3.1) | WorkManager worker constants are stable (`periodic_update_check`, 6-hour interval). |
| `CustomerDisplayStateTest` (v3.3.2) | A finalized PPPoE-only row (`customerCode=PNCM001`, blank name) is not pending, uses the code as its primary label, and has no secondary label; true drafts and legacy both-blank rows remain pending. |
| `CustomerDetailRowsTest` (v3.3.2) | The pure detail-row builder emits PPPoE / Customer ID exactly once, omits a blank optional Customer Name, and never produces an "Unnamed location" value. |
| `PppoeOnlyExportTest` (v3.3.2) | CSV, PDF projection, and KML preserve `PNCM001` for a finalized PPPoE-only row and contain no unnamed-location placeholder. |
| `BackupSerializerTest` (v3.3.2) | Plain and encrypted backups preserve finalized PPPoE-only state, explicit draft state survives even with a name, and legacy backups without `isDraft` use the compatibility fallback. |
| `CustomerRepositoryTest` (v3.3.2) | Finalization cannot overwrite a finalized row, code-first import duplicate detection is case-insensitive, and import/preview use the same identity rule. |
| `UpdateCheckWorkerTest` / `UpdateNotificationManagerTest` (v3.3.2) | Transient network/TLS/HTTP failures request retry, deterministic manifest failures do not, skipped optional releases stay skipped, and a mandatory escalation can still notify. |

The release workflow runs `testDebugUnitTest` + `lintRelease` before it
will sign or publish anything. A local green run is **not** a hosted-run
proof — reports must say which ran.

### Updater scenario coverage (task matrix → evidence)

| Scenario | Automated | Manual/device still needed |
|---|---|---|
| Newer optional release | Policy + checker tests | Bottom sheet appears with version pill + changelog card, "Later" skips exactly that version |
| Newer mandatory release | Policy + checker tests | Gate replaces UI, Back blocked, no dismiss |
| Already-updated install | Policy + checker tests | — |
| Invalid JSON manifest | Parser + checker tests | — |
| Wrong applicationId | Parser + checker tests | — |
| Checksum mismatch | Verifier hash tests | Download a tampered APK locally; must be rejected + deleted |
| Invalid APK (not an APK / wrong package / old versionCode) | Verifier logic (hash/package/version branches are code-reviewed; archive parsing needs Android) | Feed a wrong-package APK through a debug harness |
| Incorrect signing certificate | Fingerprint unit tests | First production release over a debug-signed v3.1.0 install must be refused by Android + verifier; follow the migration in RELEASE_GUIDE.md |
| No internet | Checker offline tests (no-cache and cached-mandatory) | Airplane-mode launch both ways on device |
| Download failure | Downloader deletes `.part` on error (code path) | Kill network mid-download; Retry must work |
| Installer permission denial | — (system behaviour) | Decline "install unknown apps" / deny the installer prompt; gate must persist with guidance, records intact |

### Manual device checklist (physical phone, release candidate)

1. Fresh install of the candidate launches in English; switching to বাংলা is instant and persists across restart. Airplane mode: capture, save, search, distance badges/Nearest sort, PDF/CSV/KML, photo processing, backup all work; no update modal appears.
2. On a physical phone beside a multi-storey concrete building, confirm the capture flow is instant/fast: with a fresh Home/Map warm fix (≤15 s and ≤12 m) tapping Capture opens the PPPoE form without the spinner; otherwise the locating dialog accepts one fresh fix immediately at ≤10 m (or two converged fresh fixes at ≤12 m, spread ≤6 m), opens the draft form at 5 s with any fresh fix ≤25 m, and never offers "Use current fix now" before 8 seconds. Indoors, confirm the capture no longer sticks on "Satellites: 0 / 42" and a fused indoor fix (GPS + Wi-Fi + cell + sensors, `usedInFix` 0–4) follows the same rules, then refines silently while typing (strictly better fixes only, ≤15 s). Confirm a fix >15 m opens the naming sheet with the prominent rooftop card (the button starts Satellite Hybrid with the crosshair already visible) and that no blocking low-accuracy "Save anyway?" modal appears; zero usable fix by the 12 s spinner cap shows the retryable Failed dialog.
3. With Google Play Services present, confirm fused fixes are used and platform GPS still works after Play Services is disabled; confirm the Play Store's location permission remains optional for the keyless map path. **Wi-Fi tip (v3.3.5):** with Wi-Fi enabled (the normal Android 10+ state where `isScanThrottleEnabled` reports `true`), the "Wi-Fi scanning is limited" card must NOT appear anywhere in the capture flow; only after actually switching Wi-Fi OFF does the tip appear and its action opens Android scan settings.
4. **My-location FAB (v3.3.5):** on the Map tab with permission + location ON, tap the green FAB. With a blue dot present it must animate to zoom 18.0 immediately; indoors with no prior fix it must still resolve (fused → `lastLocation` → `LocationManager` cache) and centre the map instead of showing "Something went wrong. Please try again.". Only a denied permission or a disabled location service shows its own specific message. Also confirm the Map "GPS ready" pill reads "GPS ready" only once a real fix exists and "Searching for GPS…" before that.
5. **osmdroid chrome (v3.3.5):** the white `-` `+` zoom buttons must never overlap the `© Esri · © OpenStreetMap contributors` pill or the my-location FAB, on the Map tab and in Satellite Pin-Adjust; pinch and double-tap zoom still work.
6. Compare keyless Street/Dark/Satellite layers and native Google Maps (when a valid build-time key is available) for labels, 3-D buildings, marker selection, layer switching, camera centring, and "Verify in Google Maps". Zoom Street and Satellite to levels 18–22: no gray tiles, no provider watermark, no clipped native logo/attribution beneath the custom pill.
4. Compare keyless Street/Dark/Satellite layers and native Google Maps (when a valid build-time key is available) for labels, 3-D buildings, marker selection, layer switching, camera centring, and "Verify in Google Maps". Zoom Street and Satellite to levels 18–22: no gray tiles, no provider watermark, no clipped native logo/attribution beneath the custom pill.
 5. Switch rapidly between Home and Map and confirm no translucent layer flash appears; repeat with the screen off/on and background/foreground to check for stale callbacks or leaked listeners.
 6. **PPPoE-first workflow**: In capture and edit sheets, PPPoE / Customer ID field appears first and is required (blank shows error); Customer Name field is explicitly optional. Complete a draft with only `PNCM001` (no name) — it saves as finalized. Open Details: the sheet header and one top metadata row show `PNCM001`; PPPoE / Customer ID appears exactly once; no Customer Name row, "Name pending" badge, or "Unnamed location" appears. The same row remains code-first on Home, Saved, map search, markers, delete confirmation, CSV, PDF, and KML. Edit an existing record and clear the name but keep customerCode — succeeds. Duplicate check: enter same customerCode (different case) at same coords → duplicate detected. Legacy record without customerCode but same name+coords → duplicate detected when no customerCode provided.
 7. **High-zoom map fix**: Zoom Street layer (default) to levels 17–22 in Bangladesh (e.g., Cumilla) — no gray provider-watermark tiles; OSM tiles render sharply to z19 then over-zoom cleanly. Satellite Hybrid: zoom to 19–21 — imagery sharp to z18, roads/labels scale from z16 without watermarks. Dark Street: zoom to 16–21 — clean over-zoom from z15.
 8. **Background update notifications**: Grant notification permission on Android 13+ — Settings → App Update shows "Update notifications enabled". Deny permission — Settings shows "Enable update notifications" action row; tapping it requests permission. Simulate a new version (test manifest): notification appears in system tray with the current version title or "Mandatory Update Required"; body shows the first release-note line. Tap once from a cold start, foreground, and background — the update sheet/gate opens each time without recreating a running Activity. Verify no duplicate notification for the same optional or mandatory versionCode.
 9. Online launch: update check completes silently when current.
7. Publish/point at a test manifest: optional version → bottom sheet with
   version pill + structured changelog bullets; "Later" dismisses and stays
   dismissed for that version; Settings → Check for updates re-offers manually
   and shows last-checked time / subtle diagnostic on failure.
8. Mandatory version → gate appears at launch with version pill + changelog
   card; Back does nothing; no other UI reachable.
9. Download with progress; interrupt network → error + Retry; reconnect →
   download completes, verification succeeds, Install button appears.
10. With installs disallowed: guidance opens Settings; return → Install
   works after allowing. Decline the system installer prompt → gate
   remains, records intact, retry/install still offered.
11. Complete install → app reopens on the new version ungated; every
   record, draft and setting survived the upgrade.
12. Debug→production first release: confirm Android/verifier refuse the
   in-place install over v3.1.0 test build; run the documented
   backup/uninstall/reinstall/import migration; records restored.
13. Corrupt-file check: tamper one byte of a downloaded APK → checksum
   error, file never reaches the installer.
14. **Map pin polish (v3.3.6):** every pin renders as a crisp teardrop — no
   flat clipped top, no distorted white `V` notch; the bottom tip points at
   the customer coordinate. Incomplete drafts are amber, the tapped/selected
   pin is larger and darker with a selection ring, and clusters show emerald
   count badges (tap expands +2 zoom levels). Pinch slowly across zoom 15.5:
   clusters must split into individual clickable pins and re-merge when
   zooming out — never stale badges. Deep-zoom Satellite stays sharp to z19
   and stops there (no blurry block zoom); Street stops at z20; Pin-Adjust
   respects the same per-source ceilings.
15. **My-location FAB + capture pill (v3.3.6):** the FAB shows the GPS
   crosshair icon (distinct from the Map nav pin) and still centers with the
   accuracy-halo blue dot (`#1A73E8` center, white border, translucent
   halo). Tapping the "GPS ready — tap to capture" pill starts a capture
   with the Home flow: denied permission opens the system prompt, location
   off shows the clear toast, otherwise the locating dialog appears and the
   finished draft lands on the map instantly. Tapping any pin opens the
   custom Compose detail sheet — osmdroid's own popup/info window must never
   appear.
16. **v3.3.7 audit fixes — map & capture:** tapping a customer pin instantly
   highlights it (darker, larger) and un-highlights the previously tapped
   pin without any camera move. In Pin-Adjust, open the map and confirm
   WITHOUT panning — the saved coordinate must be the original draft
   coordinate, never a top-left-corner (0,0)-pixel value. Start a capture
   and lock an incoming call / press power mid-capture: radios stop and a
   snackbar says "Location capture interrupted — tap Capture to retry."
   (Bangla: "লোকেশন নেওয়া বন্ধ হয়েছে — আবার চেষ্টা করুন।").
17. **v3.3.7 audit fixes — search & updates:** Home/Map search hints lead
   with PPPoE ID in both languages; searching `PNCM059` finds a record
   saved as `PNCM-059` (and capturing `PNCM-059` at the same coordinates
   as `PNCM059` raises the duplicate prompt). With an optional update
   sheet open: swipe it away — it closes WITHOUT being permanently skipped
   (no `skipped_optional_version_code` is written, and after an app
   restart the release can still be offered); only the "Later" button
   records the skip. Cancel a download — the partial/verified file is
   deleted from `cacheDir/updates`.
18. **v3.3.7 audit fixes — backup honesty & export durability:** the Backup
   section, export confirmation and import preview all state that gate/pole
   photos stay on the device and are not in backup files. Start a Save-file
   export, kill the app from recent apps while the system picker is open,
   relaunch, pick a destination — the export still completes with the exact
   range chosen. Sharing an export twice in a row leaves only the newest
   file in `cacheDir/exports`.
19. **v3.3.8 warm burst, instant/fast capture, refinement & tiers:**
   - On Home/Map resume with location permission, observe one bounded 10 s
     warm request (no `GnssStatus`/polling); switching to Saved/Export or
     backgrounding (`ON_PAUSE`) cancels it immediately, and a second resume
     within 45 s does not relaunch. After a fresh warm fix ≤12 m, tap
     Capture within 15 s: the PPPoE form must open immediately (<300 ms)
     without the locating spinner.
   - Without a warm fix, check the locating dialog: entry on ≤10 m fix or
     two converged ≤12 m fixes, 5 s fallback at ≤25 m, hard 12 s failure with
     Retry — never a low-accuracy confirmation popup.
   - While the form is open with a coarse draft, watch the header pill
     refine (`Refining GPS… start → current`), update only on strictly
     better fixes (>0.5 m improvement), and lock at ≤6 m or 15 s. Moving the
     pin via Adjust Pin / Roof-Snap, Save, Cancel, or `ON_PAUSE` must stop
     refinement instantly; after Save, a finalized record must never move
     or change accuracy. Verify green/amber/amber-red tier labels at ≤8 m,
     8.1–15 m, >15 m and that the Satellite Roof-Snap highlight appears only
     for >15 m drafts (not manually pinned ones).
   - On a device with location disabled and Play Services present, tap
     Capture: the system location settings resolution dialog appears without
     blocking capture; declining it still allows capture to proceed/fail
     normally. Without Play Services, Capture skips the check gracefully.

20. **v3.3.9 instant live map capture (the "No GPS fix found" fix):**
    - Indoors beside a multi-storey concrete building (the original defect):
      Home may show "GPS ready" + a live distance — tap Capture. The
      Satellite live map must open in <0.5 s centred on the blue dot (zoom
      18.5) with NO spinner and NO failure; the pill reads Indoor GPS /
      Refining with the real ±m value, and tighter fixes auto-centre within
      1–3 s. There must be no path to "No GPS fix found" while permission +
      Location are ON (mock/disabled Play Services fall back to platform GPS).
    - Drag the map onto the exact roof/gate: GPS updates must never yank the
      pin again (blue dot keeps moving); tap the recenter FAB to snap back.
      Confirm Location (1 tap) opens the PPPoE form at once; the saved
      record shows `manual_pin` (no GPS accuracy) after a drag, `fused_gps`
      with accuracy otherwise, and a manual pin must never be moved later by
      refinement. Auto-follow confirms >8 m refine silently while typing
      (≤15 s, draft-only); finalized records never move.
    - Airplane mode with cached tiles: map, blue dot, pill, readout and
      Confirm all work offline. Cancel/Confirm/`ON_PAUSE` (call, screen off)
      stop the stream instantly (no warm phone); Home/Saved/Export run no
      continuous GPS. Denied permission / Location OFF show only their own
      prompts with 1-tap settings actions.

21. **v3.3.10 foreground hot-lock + direct capture + crisp map:**
    - Open the app on Home: the status pill must warm honestly
      (`Warming GPS… ±x m (n sats)`) and turn green
      (`✓ Pinpoint Ready · ±x m (n sats)`) once the buffer converges
      (≤8.5 m, ≤6 s fresh). With Android's location indicators visible
      (or `adb shell dumpsys location`), confirm the fused/GPS/GNSS
      listeners exist ONLY between `ON_RESUME` and `ON_PAUSE` on Home/Map:
      pressing home, recents-swipe, screen-off, or switching to Saved/Export
      must unregister 100% of GPS/GNSS listeners immediately (zero background
      GPS, no WorkManager location polling), and returning to Home/Map
      resumes the warm-up.
    - Tap Capture while the pill is green: the PPPoE Naming & Review Sheet
      must open instantly (<0.2 s) with the weighted pinpoint — NO map, NO
      fly-in animation, NO spinner. Tap Capture right after a cold launch
      (pill still warming): the calm non-animated locking card appears
      (`Locking pinpoint location… ±13 m → ±6.2 m`) and locks within ~5 s
      (or instantly on ≤8.5 m / two converged ≤5 m fixes) into the same
      sheet. There must be no "No GPS fix found" path while any valid fix
      exists; only denied permission / Location OFF (or a device that truly
      produced zero fixes for the whole window) shows a prompt.
    - In the open sheet: a draft worse than ±6 m tightens silently
      (`Refining GPS… start → current`, locking at ≤6 m or 12 s) and the
      prominent **Review / Adjust Pin on Map** button opens the pin map only
      on demand; moving the pin stops refinement forever for that draft.
      Save/Close/`ON_PAUSE` stop the tightening instantly; finalized records
      never move.
    - Map crispness: recenter FAB, search select, Show-on-map, cluster tap
      and Pin-Adjust open must all SNAP instantly (no animated flying raster
      blocks) at the 17.2 default detail zoom; satellite imagery must stop
      exactly at native z18 (Clarity base — sharper than the old Imagery),
      labels at z16, Street at z19, Dark at z15, with no blurry stretched
      tiles anywhere. Pin-Adjust still opens with the crosshair and its
      confirm-without-pan guard (no (0,0) overwrite).

22. **v3.3.12 audit fixes — backup hardening & forms:**
    - Settings → Export backup → enable password: the hint states the
      minimum ("min 8 characters" / "কমপক্ষে ৮ অক্ষর") and the confirm
      button stays disabled until ≥8 characters are typed. Exporting with a
      valid 8+ character password produces an encrypted backup that imports
      back correctly.
    - Import a pre-v3.3.12 encrypted backup whose password is shorter than
      8 characters: it must still import (backward compatibility).
    - Import a file larger than 50 MB (or a deeply nested/corrupt JSON):
      a clean error dialog appears ("This backup file is too large…" /
      "not a valid backup") — the app must not crash, freeze or be killed.
    - Rotate the phone (or trigger a dark-theme change) mid-way through the
      customer form: typed PPPoE ID/name/notes/etc. must survive; opening
      the form for a DIFFERENT record must still start from that record's
      values.
    - After a previous update download, restart the app: stale files in
      `cacheDir/updates` are removed at startup (logcat `PluswebApp`:
      "Startup update-cache sweep"), and the update flow still downloads +
      verifies + installs normally afterwards.
    - Open a customer whose label contains parentheses (e.g. "Rahim
      (shop)") in any maps app via Show-on-map/Directions: the place must
      open correctly (no mis-parsed label).

23. **v3.3.13 paste-by-link, share sheet & team sync:**
    - Home → "Paste Link / Coords": paste `23.467039, 91.165739` → green
      check + the pair appears instantly; **Continue to Save** → the PPPoE
      sheet opens; after saving, the record's source shows "Pasted
      coordinates" and its coordinate is NEVER moved by GPS refinement
      (re-open the draft — no "Refining GPS…" pill, no roof-snap nag).
    - Paste a whole WhatsApp message containing a coordinate → the same
      preview; paste junk ("hello") → the honest "no valid coordinate" hint
      and Continue stays disabled.
    - Paste `https://maps.app.goo.gl/…` (online) → "Resolving Google Maps
      link…" spinner → resolved coordinate preview → Continue saves with
      source "Google Maps link". Offline → a retryable error (no crash);
      Retry works after reconnecting. Paste an `http://` or non-Google link
      → the honest "only secure https:// Google Maps links" error.
    - From WhatsApp/Google Maps: "Share" a location text → chooser lists
      Plusweb Location → the sheet opens pre-filled and auto-parsed; rotate
      the phone → the sheet must NOT re-open/re-trigger; Back keeps the
      saved draft.
    - Settings → Import backup: the preview shows the **Smart Merge**
      segment selected by default with `X new · Y merged/updated · Z
      unchanged`; switch to Add-only → the legacy counts appear; importing
      the same backup twice must not duplicate any PPPoE ID and must not
      wipe populated fields or local photos.
    - Settings → Team Sync → "Import CSV (Excel)": pick an ISP `.csv`
      (mixed valid/invalid rows) → preview shows row count, invalid-row skip
      count and the merge summary; after confirm, re-importing the same file
      changes nothing (zero duplicates). A >50 MB file → the localized
      "too large" dialog; a non-CSV file → a clean parse error.
    - A CSV-imported draft keeps its spreadsheet coordinate (source "CSV
      import") — GPS refinement must never move it.

## Legacy web app (reference only; run when `src/` is touched)

```bash
npm test            # Vitest + fake-indexeddb local services
npm run typecheck   # strict TS (app + tests)
npm run build       # production PWA build
```
Covered there: local auth/lockout/RBAC, Dexie isolation, backup
round-trips, CSV/PDF logic, component flows. Manual browser QA (offline
reload via service worker, first-run setup on a fresh profile, small
screen) is described in the appendix of the previous revision of this
file in git history (`git show HEAD~1:TESTING_QA.md` once this change is
committed) — the native checklist above is the release gate now.

## What automated tests cannot prove (report honestly)

- Real GPS hardware behaviour, MapLibre tile rendering, the system
  installer UI and permission prompts — physical-device checks above.
- Hosted GitHub Actions execution from a local-only environment —
  distinguish "workflow YAML validated + same Gradle tasks green locally"
  from "the tagged run succeeded"; only the latter proves secrets,
  SDK setup and publishing.
- Storage eviction under OS pressure — mitigated by backups; cannot be
  forced in tests.
