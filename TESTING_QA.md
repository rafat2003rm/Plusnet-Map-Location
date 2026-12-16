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
| `ValidationTest`, `CsvExporterTest`, `BestFixSelectorTest`, `CustomerRepositoryTest` (fake DAO), `BackupSerializerTest`, `MiniJsonTest`, `NominatimTest`, `MapProviderConfigTest` | Pre-existing native guarantees: draft-first persistence, coordinate validation, CSV spec/formula guard, best-fix rules, backup round-trips incl. legacy formats. |
| `UpdateManifestTest` | Valid manifest parses; wrong applicationId, malformed JSON, unsupported schemaVersion, non-semver name, tag mismatch, min>latest, bad checksum, HTTP/untrusted/wrong-tag APK URLs and malformed `publishedAt` all rejected; trusted URL + manifest URL constants pinned. v3.2.3: verbatim live placeholder `version.json` parses and decides `UP_TO_DATE` for versionCode 7 (and 6) without throwing. |
| `UpdateRepositoryTest` (v3.2.3) | Dispatcher offload: fetch + cache never run on the caller thread when Main-bound; `CancellationException` propagates instead of becoming `UNKNOWN`; corrupted cached manifests are ignored; `errorDetail` is populated (`HTTP 503`, `IllegalStateException`, `IOException`) and `diagnosticText` is class-name-only. |
| `UpdateChangelogTest` (v3.2.3) | `-`/`*`/`•` lines become bullets, plain lines become paragraphs, mixed order preserved, blank/lone markers dropped, Bangla survives, CRLF == LF, null/blank notes yield an empty list. |
| `UpdatePolicyTest` | Mandatory gate iff `forceUpdate && installed < minimum`; no gate at/above minimum; optional when above minimum but behind latest; `forceUpdate=false` stays optional; older/equal manifests never force (no downgrade); >48h future-dated manifests rejected; per-version optional skip. |
| `UpdateCheckerTest` (fakes, no network) | Newer mandatory release gates an old install; already-updated install ungated; invalid/wrong-appId manifests fall back to no-gate; offline with **no cache** allows local use (`NETWORK_OFFLINE`, ungated); offline with a previously validated mandatory manifest **keeps the gate from cache**; successful fetches are cached. v3.2.2: HTTP 404 → `MANIFEST_NOT_AVAILABLE` and 503 → `HTTP_ERROR` (both distinct from offline); unexpected exceptions → `UNKNOWN`; the all-zero placeholder (installed-newer, newer+forced, and far-future `publishedAt` shapes) is cleanly UP_TO_DATE with no error and never gates, while a real future-dated manifest stays `INVALID_MANIFEST`. `UpdateManifestTest`/`UpdatePolicyTest` cover placeholder recognition and the never-gate policy. |
| `ApkVerifierTest` | SHA-256 known vector (`"abc"`) and file hashing; checksum case-insensitivity/mismatch; signing-fingerprint normalisation (colons/case) and mismatch detection (incl. the v3.1.0 debug-cert fingerprint as a fixture). |
| `SearchQueryTest` (v3.2.1) | `escapeForLike` escapes `%`/`_`/`\` so typed wildcards match literally; the offline map/home predicate `matchesCustomerQuery` is partial + case-insensitive over name and saved address (also notes/category), rejects blank queries. |
| `CustomerRepositoryTest` (extended v3.2.1) | Partial case-insensitive Room search by name fragment (Home search), newest-first ordering; pre-existing draft-first persistence, coordinate validation and import-merge guarantees unchanged. |
| `AppDatabaseMigrationTest` (v3.2.4) | Room schema v2 contract: `@Database(version = 2)` pinned in source, `MIGRATION_1_2` start/end versions (1→2), exact `ALTER TABLE … ADD COLUMN phone TEXT NOT NULL DEFAULT ''` SQL (no DROP/CREATE — rows survive), entity `phone` defaults to `""`. JVM-level contract test; a real on-device SQLite upgrade still needs a device/emulator run. |
| `ValidationTest` phone cases (v3.2.4) | Optional blank phone; BD/international display formats accepted; junk/misplaced `+`/too-short/too-long rejected; `sanitizePhone` keeps only phone characters; `dialablePhone` yields `tel:`-safe form; search matches phone by display form and digits-only. |
| `CsvExporterTest` phone cases (v3.2.4) | `Phone Number` column after Customer Name; values exported, `+`-leading numbers formula-neutralised (`'+880…`), missing phone renders an empty field. |
| `BackupSerializerTest` phone cases (v3.2.4) | `phone` round-trips in plain + encrypted backups; verbatim pre-v3.2.4 backup (no `phone` key) imports with `phone = ""`. |
| `WeeklyActivityTest` (v3.2.4) | 7 local day-starts ending today; counts bucket today/yesterday/window-edge correctly, ignore out-of-window/future records; empty input yields seven zeros. |
| `MapProviderConfigTest` (v3.2.8) | OpenFreeMap Liberty Street + Dark Matter URLs pinned; satellite style JSON layers Esri imagery below labels, attribution mentions Esri/OSM, no embedded Google API key. |
| `RasterMapConfigTest` (v3.2.10) | Satellite and Raster Street JSON contain the exact Esri/CARTO and CARTO Positron tile URLs, raster layers with Positron/base below labels, `tileSize` 256, correct attribution, and no Google API key/billing URLs; `MapProviderConfig` delegates identical JSON. |
| `PrecisionFixAveragerTest` (v3.2.10, extended) | Plus the existing v3.2.8 convergence cases: `convergedAverage` trims a spike until the clean cluster is stable, `maxIterations=0` returns the untrimmed average, and empty/network-only sets return null. |
| `UpdatePolicyTest` (v3.2.10, extended) | The 3.2.10 optional release (latest 14 / min 12 / `forceUpdate=false`) is optional at installed 11 and 12 and up-to-date at 14, with no mandatory gate; the same manifest forced below the minimum (11) is mandatory while installed 12 stays optional. The v3.2.9 tag was the same feature candidate but its CI failed on workflow YAML before publishing; the test suite is identical and v3.2.9 is never reused. |
| `PrecisionFixAveragerTest` (v3.2.8) | Accuracy+C/N0 weighting favours clean strong signals; missing C/N0 uses neutral weighting; refined accuracy remains realistic (never 0 and never better than the median raw sigma); >12 m median-distance outliers are trimmed; fixes older than 4 s are rejected; the used-satellite gate requires at least 5; three clean samples are required for stabilization; fused and platform GPS candidates are distinguished while network-only fixes never auto-lock. |
| `AppPreferencesTest` (v3.2.8) | Null/empty/unknown language codes resolve to English; saved `bn` and `en` values remain supported. |
| `CustomerRepositoryTest` pin-adjust (v3.2.5) | Draft pin moves + `gpsSource = pin_adjusted` with accuracy metadata unchanged; finalized (named) record refuses pin moves — coordinates immutable. |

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

1. Fresh install of the candidate launches in English; switching to বাংলা is instant and persists across restart. Airplane mode: capture, save, search, PDF/CSV, backup all work; no update modal appears.
2. On a physical phone beside a multi-storey concrete building, confirm the 3-step capture auto-locks a clean outdoor fix in about 2–4 seconds and never offers "Use current fix now" before 12 seconds. Indoors, confirm the draft naming sheet highlights Satellite Pin-Adjust.
3. With Google Play Services present, confirm fused fixes are used and platform GPS still works after Play Services is disabled; confirm the Play Store's location permission remains optional for the keyless map path.
4. Compare keyless Street/Dark/Satellite layers and native Google Maps (when a valid build-time key is available) for labels, 3-D buildings, marker selection, layer switching, camera centring, and "Verify in Google Maps".
5. Switch rapidly between Home and Map and confirm no translucent layer flash appears; repeat with the screen off/on and background/foreground to check for stale callbacks or leaked listeners.
6. Online launch: update check completes silently when current.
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
