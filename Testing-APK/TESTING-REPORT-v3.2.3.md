# Plusweb Location v3.2.3 — Testing Report (Stage 1)

- Version: 3.2.3 (versionCode 7)
- APK: Plusweb-Location-v3.2.3-debug.apk (33,725,788 bytes)
- SHA-256: f79ad1319e85f529376b4cad3352713a28f9e20cafc3077992548df4d3b5819c
- Package: com.oneclick.locationfinder
- Badging: package: name='com.oneclick.locationfinder' versionCode='7' versionName='3.2.3' platformBuildVersionName='14' platformBuildVersionCode='34' compileSdkVersion='34' compileSdkVersionCodename='14'
- Built: 2026-12-16 (local PC, via scripts/prepare-release.ps1 -NewVersion 3.2.3)
- Tests/lint: ran locally via build.ps1 (testDebugUnitTest + lintRelease); lint = 0 errors, 32 warnings (unchanged pre-existing baseline)
- apksigner output:
```
Signer #1 certificate DN: C=US, O=Android, CN=Android Debug
Signer #1 certificate SHA-256 digest: 51180c11572caab13d487081f73acc09a66e621be1ba2b40151e2d1b32baeeb5
Signer #1 certificate SHA-1 digest: d8a31671b852613b27fa27043f749ef6af1191a2
Signer #1 certificate MD5 digest: cf43eb9abb72b0b2d4599bfb830308ae
```

## 1. Exact Root Cause of the v3.2.2 UNKNOWN Updater Bug

- Exception: `android.os.NetworkOnMainThreadException` (a `RuntimeException`, not an `IOException`).
- Trigger chain in v3.2.2: `UpdateViewModel.runCheck` launched in `viewModelScope`
  (`core/update/UpdateViewModel.kt:99` in v3.2.2, no dispatcher argument → `Dispatchers.Main.immediate`) →
  `UpdateChecker` (no `withContext` anywhere) → `UpdateRepository.fetchLatest()` →
  `fetchManifestJsonOverHttps()` executed blocking `HttpURLConnection` calls on the Main thread:
  `connection.responseCode` (`core/update/UpdateRepository.kt:187` in v3.2.2) and
  `connection.inputStream...readText()` (`UpdateRepository.kt:189`).
- Swallow point: the catch-all `catch (e: Exception) { UpdateError.UNKNOWN }`
  (`UpdateRepository.kt:124-125` in v3.2.2) collapsed the runtime exception into
  `UNKNOWN` → UI string `errorGeneric` ("Something went wrong. Please try again.").
  There was zero `Log.e` anywhere in `core/update`, so nothing appeared in logcat.
- Why JVM tests missed it: `UpdateCheckerTest` injects fetch lambdas under `runBlocking`
  — no Android main thread and no real `HttpURLConnection`.

## 2. Updater & Changelog UX Summary

- Permanent threading fix: `UpdateRepository` now confines fetch + parse/validate + cache
  reads/writes to an injectable `ioDispatcher` (`Dispatchers.IO` in production) via a single
  `withContext` hop; `cachedManifest()`/`lastFetchedAtMs()` are suspend + IO-wrapped;
  `fetchManifestJsonOverHttps()` itself also hops to IO (defence in depth).
  `CancellationException` is rethrown (previously swallowed by the catch-all).
- Diagnostics: new `UpdateLog` (`PluswebUpdater`) logs every mapped catch with stack trace
  (exception metadata + HTTP status only — never customer data). Every failure mapping now
  carries a short non-sensitive `errorDetail` (e.g. `NetworkOnMainThreadException`, `HTTP 503`)
  through `ManifestFetchOutcome` → `UpdateCheckResult` → `UpdateUiState`, rendered subtly on
  error states (mandatory gate, optional sheet, Settings card).
- Download/verify hardening: byte-level progress (`UpdateDownloadProgress` fraction + bytes);
  `mkdirs()`/`delete()` moved to `Dispatchers.IO`; init-time SharedPreferences read moved off
  Main; `ApkVerifier` PackageManager exceptions are caught → `INVALID_APK` with detail instead
  of escaping the coroutine; `PackageInstaller.installApk` returns `Boolean` and logs on failure.
- Rich changelog: pure `UpdateChangelog` parser turns `-`/`*`/`•` lines into bullets and other
  lines into paragraphs (Bangla-safe, plain-text fallback). Shared `UpdateChangelogCard` +
  `vCurrent → vNew` pill are used by both surfaces. Mandatory gate: brand badge, centered
  title/body, pill, scrollable changelog card, ≥52dp primary button, determinate progress with
  % + MB/MB caption, verifying state, install-permission guidance, Retry/offline states, subtle
  diagnostic. Optional update is now a Material 3 bottom sheet with the same pill/changelog/
  progress and full-width actions ("Later" still skips only that exact versionCode).
- Settings → App update: green check + "You're on the latest version (v3.2.3)" when up to date,
  neutral pre-check prompt (fixes the old `else -> upToDate` mislabel), last-checked timestamp,
  spinner inside the Check button, classified error + diagnostic.

## 3. Performance/Smoothness Optimizations Applied

- Bottom navigation already used `launchSingleTop + saveState + restoreState`; kept and tuned
  transitions to ~150–180ms fade/minimal slide for tabs (detail pushes keep a slightly deeper
  slide), still collapsing to none under reduced-motion.
- All lazy lists now supply stable `key = { it.id }` **and** `contentType` (Home ×3, Saved, Map ×2,
  Licenses, suggestions, offline list).
- `Format` caches `SimpleDateFormat`s per-thread via a minSdk-24-safe `ThreadLocal` subclass
  (the API-26 `withInitial` factory is intentionally not used).
- Home: `recent` is `remember(customers)`; GPS permission/location flags moved to
  `MainViewModel` StateFlows refreshed on ON_RESUME (no per-recomposition system queries).
- `MainViewModel`: `language`/`themeMode` exposed via `asStateFlow()`; `todayCount` rebases when
  the day rolls over; Export selection (range/from/to) is `rememberSaveable`.
- MapView lifecycle verified: strictly scoped to the Map destination with
  create/start/resume/pause(camera save)/stop/low-memory/destroy handling; leaving the tab
  destroys and releases it cleanly.

## 4. UI Fixes per Screen (mapped to screenshot defects)

- **Home:** removed the duplicated "Plusweb Location" banner (TopAppBar now carries the `P`
  brand mark + name once, Settings gear on the right). New compact `HomeHero`: sleek inline GPS
  status badge (green check pill / warning pill), prominent Capture Location CTA, polished 3-up
  KPI cards (Total saved / Today / Name pending).
- **Accuracy wrap:** `Format.accuracyUi` uses non-breaking spaces (`±14.6\u00A0m`) at all UI call
  sites; meta lines are `maxLines=1` + ellipsis. CSV/PDF keep regular ASCII spaces.
- **Saved + CustomerCard:** `CustomerCard` moved to `ui/components` with full/compact modes —
  exactly one Navigate affordance (Saved: tonal Navigate pill bar with hairline divider +
  grouped Edit/Delete icons, no floating top-right arrow; Home/Map: single circular tonal
  Navigate button). Sort (segmented Newest/Oldest) is now visually separate from date filter
  chips (All/Today/7 days) with 16dp rhythm and 8dp gaps.
- **Customer details sheet:** structured Material 3 sheet — avatar-initial header with bold
  name, draft/category pills, grouped metadata card with leading icons, humanized source labels
  via `AppStrings.gpsSourceLabel()` (`network` → Network / Wi-Fi, `gps` → GPS Satellite,
  `passive` → Device (Passive), `fused` → Fused GPS, `backup` → Backup import), strictly
  equal-height Open in Maps / Copy coords row, prominent Navigate CTA, balanced Edit/Delete
  bottom bar with `navigationBarsPadding()`.
- **Map:** floating search/GPS pill retained over the split components; marker sheet now shows
  a structured meta card with non-breaking accuracy + humanized source and equal-height actions;
  offline fallback uses compact cards; hoisted GPS flags (no per-composition queries).
- **Export:** `rememberSaveable` range state, equal-height From/To and Save/Share rows,
  single progress indicator, tonal preview/count cards.
- **Settings/About/Licenses:** grouped cards with separators, equal-height actions, 16dp
  rhythm; About is a clean centered brand header with divided info rows; Licenses use shared
  `AppCard` rows with `contentType`. Light + Dark verified by token-only surfaces (brand
  emerald unchanged; no hardcoded colors in new UI).

## 5. File Organization & AGENT.md Updates

- `MapScreen.kt` (990 lines) split behavior-preservingly into `MapScreen.kt` (lifecycle/state),
  `MapSearchBar.kt` (floating search + GPS pill + suggestions), `MapSheets.kt` (attribution +
  marker sheet), `MapMarkers.kt` (style layers/GeoJSON/pin bitmaps/tap hit-test).
- `UpdateScreens.kt` deleted → `MandatoryUpdateScreen.kt`, `OptionalUpdateSheet.kt`,
  `UpdateUi.kt` (shared pill/error-detail/progress helpers) + `ui/components/UpdateChangelogCard.kt`.
- Home hero extracted to `feature/home/HomeHero.kt`; `CustomerCard.kt` moved from
  `feature/customers/` to `ui/components/` as the shared design-system component.
  Removed stale references (`OptionalUpdateDialog`, `VersionLine`, dead version-label strings,
  unused imports in touched files). No dead/experimental files remain.
- `AGENT.md` gains the permanent section **"Project Structure, File Organization & Code Hygiene
  Rules (Mandatory for All Future AI Agents)"**: exact folder/package placement, prohibitions
  (mega-files, dead code, hardcoded colors/strings, Main-thread blocking I/O), and the mandatory
  UI quality checklist (no duplicate titles/actions, no orphan unit wraps, equal-height paired
  buttons, keyed + contentType lazy lists, status save/restore, Light+Dark check, Bangla+English
  parity). Repo-layout/version tables updated to v3.2.3 / versionCode 7.
- Contract paths untouched: `native-app/app/build.gradle.kts` location, repo-root `version.json`
  path/URL, `Testing-APK/` naming, `scripts/*.ps1`, `.github/workflows/release-apk.yml`.
  `native-app/README.md` title refreshed to Plusweb Location v3.2.3; stale `docs/` mirrors
  refreshed (current-line + two-stage protocol note). Legacy v2 files untouched.

## 6. Local Test, Lint & Stage 1 APK Verification

- Unit tests: `:app:testDebugUnitTest` — **109 tests, 0 failures** (92 pre-existing + 17 new:
  `UpdateRepositoryTest` dispatcher-offload/cancellation/cache/detail, `UpdateChangelogTest`
  matrix, live `version.json` up-to-date-for-code-7, `accuracyUi` NBSP assertions).
- Lint: `:app:lintRelease` — **0 errors, 32 warnings** (identical to the v3.2.2 pre-existing
  baseline; the two new `LogNotTimber` findings are suppressed on the intentional `UpdateLog`
  sink, and the API-26 `ThreadLocal.withInitial` error was replaced with a minSdk-24-safe
  override). No new warnings.
- APK: `Testing-APK/Plusweb-Location-v3.2.3-debug.apk` (33,725,788 bytes), produced by
  `scripts/prepare-release.ps1 -NewVersion 3.2.3` (idempotent; gradle already at 3.2.3/7).
  Badging verified: `com.oneclick.locationfinder`, versionCode 7, versionName 3.2.3.
  `apksigner verify --print-certs` OK — Android Debug certificate
  `51180c11...baeeb5` (same-signer test builds install in place).
  SHA-256: `f79ad1319e85f529376b4cad3352713a28f9e20cafc3077992548df4d3b5819c`
  (also in `Testing-APK/SHA256.txt`). Older testing APKs preserved.
- Honesty: all verification above is **local on this PC only** — no physical-device run, no
  emulator, no GitHub Actions run. No tag created, nothing pushed or published, and the public
  `version.json` was not modified (`git status` clean for that path). Nothing was committed;
  commit/publish happens only at Stage 2 after approval, per protocol.

## Approval

Install this exact APK (verify SHA-256 above), test on a real device, then
reply exactly: "Approve and publish version 3.2.3".
Nothing has been tagged, pushed, or published by this script, and
version.json was not modified.
