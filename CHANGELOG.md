# Changelog

All notable changes to OneClick Location Finder are recorded here.
Format follows [Keep a Changelog](https://keepachangelog.com/); versions use
the `package.json` version (Android `versionCode`s increase monotonically).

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
