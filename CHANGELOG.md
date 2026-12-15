# Changelog

All notable changes to Plusnet Map Location are recorded here.
Format follows [Keep a Changelog](https://keepachangelog.com/); versions use
the Android `versionName` in `native-app/app/build.gradle.kts`
(`versionCode`s increase monotonically: 1 = v2 web app, 2 = v3.0.0,
3 = v3.1.0, 4 = v3.2.0). The native app in `native-app/` is the product;
the root web app below is the legacy v2 reference line.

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
