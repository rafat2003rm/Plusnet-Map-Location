# AGENT.md — Plusnet Map Location: instructions for AI coding agents

> Read this file completely before changing any code. It is the permanent
> contract for this repository: a future agent must be able to understand
> the whole project and operate the release process from this file alone,
> without conversation history. If a change would violate a rule below,
> stop and raise it instead of silently deviating.

## 1. What this application is

**Plusnet Map Location** (package id `com.oneclick.locationfinder`) is an
offline-first native Android app for one-tap customer GPS capture. A field
worker taps **Capture Location**, the GPS coordinate is saved instantly
(draft-first, before any name is typed), the worker adds the customer name,
and at day's end everything exports to professional **PDF/CSV** or an
optional encrypted **backup**. An embedded OpenStreetMap (MapLibre +
OpenFreeMap, no API key) shows permanent markers; navigation uses standard
`geo:` intents into whatever maps app the user has.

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
| `native-app/` | **The product.** Native Kotlin + Jetpack Compose app, v3.2.0 (`versionCode 4`). All feature work belongs here. |
| Root web app (`src/`, `android/` Capacitor, `public/`, `shared/`) | **Legacy v2 reference only** (offline-first PWA/WebView, IndexedDB/Dexie, local multi-user auth). Do not revive the WebView UI as the product surface; do not delete it in passing. Its backup format must stay importable by the native app. |
| `docs/` | Older native-app notes (v3.0 era). Several details are superseded by the root docs — where they conflict, **the root docs and this file win**. |
| `Testing-APK/` | Local debug test-APK notes (`README-TESTING.md`, `SHA256.txt` tracked; the `.apk` binary itself is git-ignored). |
| `backups/` | Local APK backup archives. Git-ignored; never commit. |

Official repository: <https://github.com/rafat2003rm/Plusnet-Map-Location>
(default branch `main`). History timeline: versionCode 1 = v2 web app, 2 = v3.0.0
native, 3 = v3.1.0 native (MapLibre/OSM, debug-signed test APK), 4 = v3.2.0
(this file's release system). `versionCode` only ever increases.

## 2. Technology stack (pinned — do not swap casually)

Native app (`native-app/`): Kotlin 1.9.24, Jetpack Compose (BOM 2024.06.00)
+ Material 3, Room 2.6.1 (KSP), platform `LocationManager` GPS (no Play
Services, no Google dependency), MapLibre Native 11.x rendering OpenStreetMap
vector tiles from OpenFreeMap (no key, no billing), Android `PdfDocument`
PDF, hand-rolled CSV writer, pure-Kotlin `MiniJson` JSON, JUnit 4 JVM tests.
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
    common/                  Validation, Format (pure, unit-tested)
    database/                Room entity/DAO/AppDatabase (schema v1)
    data/                    CustomerRepository (all business rules)
    location/                LocationFix, BestFixSelector (pure), LocationProvider
    permissions/             permission helpers
    preferences/             AppPreferences (language/theme/map camera)
    map/                     MapProviderConfig (OSM/OpenFreeMap, User-Agent)
    address/                 AddressLookup + Nominatim (explicit-tap only, throttled)
    export/                  CsvExporter (pure), PdfExporter (native)
    backup/                  MiniJson, BackupCrypto, BackupSerializer (pure*)
    update/                  UpdateManifest, UpdatePolicy, UpdateRepository,
                             UpdateChecker, ApkDownloader, ApkVerifier,
                             PackageInstaller, UpdateViewModel  (see §7)
  feature/                   home/capture/map/customers/reports/settings/about/update
  ui/                        theme, strings (Bangla-first AppStrings), components, AppRoot
```

- **Pure logic** (`core/common`, `BestFixSelector`, `CsvExporter`, `backup/*`,
  `core/update` policy/manifest/verifier helpers) has no Android imports and
  stays JVM-unit-testable. Android-only code (`PdfExporter`, installer intent,
  PackageManager archive inspection) is isolated and thin.
- **Repository** owns every business rule (draft-first insert, validation,
  duplicate guard, import merge). Screens call ViewModels; UI never touches
  the DAO. The updater likewise goes ViewModel → checker/repository/verifier;
  screens only render `UpdateUiState`.
- **Room is the only store for records.** Schema changes = new
  `@Database(version)` + explicit `Migration`. **Never**
  `fallbackToDestructiveMigration` — it would erase customers.
- **Capture workflow (do not break):** fix accepted ⇒
  `CustomerRepository.createDraft` inserts a Room row (`isDraft=1`) *before*
  the name sheet appears. Dismissing the sheet, a crash or a restart keeps
  the coordinate. Coordinates are never fabricated, never (0,0), and never
  changed by edits. Location is requested only on an explicit Capture tap;
  no background/continuous tracking.

## 4. Offline-first rules (hard constraints)

- GPS capture, saving, search, notes, PDF/CSV, backup/restore, themes,
  settings and the map-area marker list all work with networking disabled.
- Network surfaces are exactly three, all degradable: (1) OpenFreeMap map
  tiles (notice + marker list when unavailable), (2) explicit-tap Nominatim
  reverse geocode (coordinates only, ≤1 req/s, cached into the record),
  (3) the update check/download in §7 (public static files only).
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
  from the top bar. No web-dashboard patterns, no heavy animation.
- **Bangla is the default language**; English is one toggle away. Every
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
  repository boundary (name ≤120, notes ≤10,000, category ≤60, address ≤500).
- Be honest about limits (see `SECURITY_PRIVACY.md`): local data cannot
  resist a rooted/unlocked device; OpenFreeMap has no SLA; **updates are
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
  a newer release replaces it — no age-out).
- `UpdateRepository` / `UpdateChecker`: HTTPS fetch with no-cache headers,
  validated-manifest cache fallback, startup + throttled-foreground checks.
- `ApkDownloader`: HTTPS streaming to `cacheDir/updates/*.part` → atomic
  rename, progress reporting, size sanity cap; retry = call again.
- `ApkVerifier`: before any installer intent — SHA-256 equals manifest,
  package id matches, APK versionCode ≥ manifest latest, and signing-cert
  SHA-256 equals the *installed* app's cert. Any failure deletes/rejects
  the file; an unverified APK is never opened.
- `PackageInstaller`: hands the verified APK to the system installer
  (`application/vnd.android.package-archive` via FileProvider) and guides
  the user to Settings → "Install unknown apps" when
  `canRequestPackageInstalls()` is false. User approval is always required.
- `UpdateViewModel` + `feature/update/UpdateScreens.kt`: while mandatory,
  `AppRoot` renders **only** `MandatoryUpdateScreen` (current/new version,
  release notes, progress, Download/Install/Retry, offline messaging — no
  dismiss button, Back blocked). Optional releases show a skippable dialog
  ("Later" stores that exact versionCode in `update_prefs` and does not nag
  again for it). Settings has a manual "Check for updates" row.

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

## AUTOMATED RELEASE PROTOCOL

The following exact user phrases activate the release workflow:

1. `"নতুন ভার্সন রিলিজ করো"`
2. `"Release new testing version"`

When either phrase is used, interpret it as a request to prepare and publish
the next version following the configured public release protocol
(`.github/workflows/release-apk.yml` + this section). A bare "testing
version" request still means the production-signed public release pipeline
below unless the user explicitly asks only for a local debug APK (see the
distinction at the end of this section).

Required steps, in order:

1. Inspect current Git status (`git status`, uncommitted user work is
   sacred — never silently discard it; ask or commit it with approval).
2. Inspect current `main` branch (local + `origin/main` via fetch/ls-remote;
   never force-push over remote work).
3. Review all changes (diffstat + full diff of anything non-trivial).
4. Determine the appropriate semantic version bump (MAJOR.MINOR.PATCH).
5. Increment Android `versionCode` monotonically (never reuse a code).
6. Update `versionName` in `native-app/app/build.gradle.kts` to match.
7. Update `CHANGELOG.md` with a `## [X.Y.Z]` section for the new version.
8. Update release documentation if necessary (`RELEASE_GUIDE.md`, this
   file, README/ARCHITECTURE/SECURITY/TESTING_QA when behaviour changed).
9. Run tests (`testDebugUnitTest`; plus web tests if legacy code changed).
10. Run lint (`lintRelease`).
11. Run typecheck if applicable (web: `npm run typecheck`).
12. Run a production release build locally when possible (`assembleRelease`;
    unsigned locally is fine — CI produces the signed artifact).
13. Check for committed secrets or sensitive data (staged-file list,
    `.gitignore` coverage, token/keystore/APK scan — redacted reporting).
14. Commit approved changes with a clear message.
15. Push `main` (plain push; reconcile divergence by rebase/merge, never force).
16. Create an annotated Git tag such as `v3.2.0` (strict semver, never reuse
    an existing tag).
17. Push the tag (`git push origin vX.Y.Z`).
18. Monitor the matching GitHub Actions workflow run to completion.
19. Verify signed APK creation (workflow badging + `apksigner` steps pass;
    capture the signing-certificate SHA-256 from the log).
20. Verify GitHub Release publication (title `Plusnet Map Location vX.Y.Z`,
    assets `Plusnet-Map-Location-vX.Y.Z.apk` + `SHA256.txt`).
21. Verify the updated `version.json` on `main` (workflow commits it only
    after the release assets exist; `forceUpdate=true`,
    `minimumSupportedVersionCode` = the new code, real APK URL + SHA-256).
22. Verify the public APK URL downloads and its SHA-256 matches
    `version.json`/`SHA256.txt`; verify the raw `version.json` URL returns
    valid JSON (the workflow's final step does this — confirm it).
23. Report the final release URL and results honestly, including anything
    not verified and any blocker (e.g. missing signing secrets).

Never:

- Reuse an existing release tag or an existing `versionCode`.
- Force-push (any ref, any reason) or rewrite published history.
- Commit signing keys, passwords, tokens, `.env`, APK binaries or customer data.
- Publish when mandatory tests/lint fail, when the tag ≠ `versionName`, or
  when signing secrets are missing (the workflow fails safely instead).
- Claim release success while GitHub Actions is still running or failing,
  or claim a hosted run happened when only local validation ran.
- Silently discard uncommitted user work.

If a security-sensitive signing credential or an essential manual approval
is missing, clearly identify the blocker and stop at the safe point (exact
owner commands are in `RELEASE_GUIDE.md` §One-time signing setup).

### Local debug/testing APK vs signed public production APK vs mandatory update

- **Local debug/testing APK** (`assembleDebug`, `Testing-APK/`): signed with
  the machine's Android Debug certificate, for development/on-phone QA only.
  The v3.1.0 test APK's signer SHA-256 is
  `51:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5`.
  Same-signer test builds upgrade in place; a debug build is **not** a
  production release and must never be attached to a GitHub Release.
- **Signed public production APK** (tag push → `release-apk.yml`): signed
  with the stable production keystore from GitHub secrets, verified
  (signature, package, version, SHA-256), published as a GitHub Release
  asset. The **first** production release cannot install over the
  debug-signed v3.1.0 test build (Android signature-mismatch rule): users
  must export a backup, uninstall the test build, install this APK, then
  import the backup — see `RELEASE_GUIDE.md` §Signing migration. From then
  on, same-signer production upgrades install in place with all data intact.
- **Publishing a mandatory update**: after the production release exists,
  the workflow sets `version.json` `forceUpdate=true` and
  `minimumSupportedVersionCode` = the new `versionCode`. Installed builds
  below that minimum then show the non-dismissable gate (§7) until the user
  installs the verified update through Android's installer. To make an
  *optional* release instead, the workflow would have to be changed — do
  not hand-edit `version.json` to circumvent the pipeline; if a manual
  manifest fix is ever unavoidable, keep every other field valid and say
  so in the commit/PR description.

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
