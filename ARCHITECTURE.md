# ARCHITECTURE.md — OneClick Location Finder (offline-first)

## Vision & core principle

The **mobile device is the server, database and primary operating
environment**. There is no mandatory remote backend, cloud database, online
authentication or continuously running service. Every essential feature works
locally and offline. Remote hosting is used only to distribute *updates*
(static PWA files and/or a signed APK + version manifest) — it never stores
accounts, coordinates, notes or backups.

```
┌──────────────────────────── Android phone / browser ────────────────────────────┐
│  Capacitor WebView (APK)  │  or  PWA (installed / tab)                          │
│                                                                                 │
│  React UI (pages/components) ──► hooks ──► feature services ──► Dexie/IndexedDB │
│        │                                        │        users · locations      │
│        │ lazy chunks                            │        sessions · audit       │
│        ├─ Google Maps JS (online only)          │        settings               │
│        ├─ jsPDF/AutoTable (on export)           └─► localStorage: session id,   │
│        └─ service worker (PWA shell cache)            theme, recent picks       │
│  Native: Capacitor Geolocation (GPS hardware, works offline)                   │
└─────────────────────────────────────────────────────────────────────────────────┘
        │ only when user opens Map online          │ only to publish updates
        ▼                                          ▼
 Google Maps tiles/Geocoding                 static hosting (PWA files,
 (coordinates sent to Google)                update-manifest.json + APK)
```

## Layers & responsibilities

| Layer | Location | Responsibilities |
|---|---|---|
| Contracts | `shared/auth.ts`, `shared/admin.ts` | Roles, permissions, `PublicUser`/`AdminUser`/`DashboardData` shapes, `effectivePermissions()` (single source of truth) |
| Domain (pure) | `src/lib/*` (format, savedLocations, csvExport, geocoding, geolocation helpers, passwordPolicy…), `src/types/location.ts` | Validation, search/sort/dedup, RFC-4180 CSV, coordinate/date formatting, geocode outcome typing. No I/O. |
| Core | `src/core/database/db.ts`, `src/core/security/*`, `src/core/application/audit.ts` | Dexie schema + singleton, password crypto, `LocalError`, audit appends |
| Services | `src/features/auth|locations|backup/*Service.ts` | All persistence **and authorization**. Reload actor row, check permission, enforce isolation, write audit. |
| State/React | `src/auth/AuthContext.tsx`, `src/hooks/*` | Session state machine (loading/needs-setup/authenticated/unauthenticated, forced-change gate handled in `App.tsx`), idle-lock timers, Maps lazy load, theme |
| UI | `src/pages/*`, `src/components/*` | Presentation only; navigation IA: Home `/home`, Map `/`, Saved `/saved`, Notes `/notes`, Export & Backup `/export`, Profile & Settings `/profile`, + permission-gated Dashboard/Users/Activity |

`src/auth/api.ts` is a deliberate compatibility shim re-exporting the local
error helpers — there is **no HTTP client** anymore.

## Database schema (Dexie v1, `oneclick-location-finder`)

| Table | Key/indexes | Contents |
|---|---|---|
| `users` | `id`, `usernameLower` (unique lookup), `role`, `isActive`, `createdAt` | username/displayName/email(null allowed), role, `assignedPermissions[]`, `passwordHash`, `isActive`, `mustChangePassword`, `failedLoginCount`, `lockedUntil`, timestamps, `lastLoginAt` |
| `locations` | `id`, `userId`, `createdAt`, `updatedAt`, `favorite`, `category` | `SavedLocation` + required `userId`: title, lat/lng (numbers, unrounded), address ('' if unresolved — the offline geocode cache), notes, accuracyMeters?, source?, favorite, category, tags[], created/updated |
| `sessions` | `id`, `userId`, `expiresAt` | remember flag, absolute + idle expiry, lastActivity |
| `audit` | `id`, `userId`, `action`, `createdAt` | append-only security/activity log (no passwords/coords) |
| `settings` | `key` | future key/value settings (theme lives in localStorage for pre-paint) |

Migrations: bump `DB_VERSION`, add `version(n).stores(...).upgrade(tx=>…)` that
transforms rows in place. Never drop user tables in an upgrade. Writes spanning
tables use `db.transaction('rw', …)` (user delete, backup import).

## Authentication flow

1. App boot → `bootstrapLocalAuth()`: request persistent storage; if zero
   users: seed dev admin **only** in dev/test/opt-in builds
   (`VITE_ENABLE_DEV_SEED_ADMIN=true`), else report `needsSetup` →
   `FirstRunSetupPage` (production-safe, no default credential).
2. `login()`: normalize username → lookup by `usernameLower`; locked? → 429 +
   `retryAfterSeconds`. Unknown/inactive/wrong password → generic 401 (unknown
   users still pay a hash to blunt timing). Wrong password increments
   `failedLoginCount`; at 5 → `lockedUntil = now+15min` + audit. Success resets
   counters, stamps `lastLoginAt`, creates session (8h/30min idle, or 7d/24h
   with remember-me), stores only the session ID in localStorage.
3. Restart: `restoreSession()` validates expiry/idle + active user, slides
   idle expiry. `AuthContext` schedules a timer at the idle/absolute deadline
   (auto-lock) and revalidates on tab visibility.
4. `mustChangePassword` users authenticate but `App.tsx` renders only the
   forced change screen until `changeOwnPassword()` succeeds (verifies current
   password → `INVALID_CURRENT_PASSWORD`, policy-checks the new one, revokes
   other sessions).

Password storage: `pbkdf2-sha256$210000$salt$hash` (Web Crypto) with a
dynamically-loaded bcryptjs fallback (`bcrypt$…`) for environments without
`crypto.subtle`.

## Permission model & data isolation

`SUPER_ADMIN` ⇒ all permissions. `ADMIN` ⇒ base (own locations/exports/
profile) + assigned subset of admin-assignable permissions only
(`sanitizeAssignedPermissions` drops anything else, incl. any attempt to grant
protected permissions). `USER` ⇒ base only.

Enforced in services (actor reloaded from DB): user listing needs
`users.view`; create/edit/delete/reset/status need Super Admin **role** (not
just a permission); `scope=all` location reads need `locations.view_all`;
cross-user edit/delete needs `locations.manage_all` else `NOT_FOUND`;
cross-user export needs `exports.all`. Guards: last active Super Admin cannot
be demoted/deactivated/deleted; you cannot deactivate/delete yourself while
signed in. Accounts are per-device — a user created here never appears elsewhere.

## GPS & geocoding flow

- Capture: Capacitor Geolocation plugin on native (runtime permission request,
  works offline), browser Geolocation API on web (secure contexts only).
  Errors map to typed `CurrentLocationError` kinds (`denied`, `unavailable`,
  `timeout`, `insecure-context`, `unsupported`) — UI never crashes.
- Map pick/drag/GPS → instant coordinate display (6 dp) → async reverse
  geocode (Google Geocoding API, stale responses discarded by sequence id).
  Resolved address is saved with the record (offline cache). Offline/no-key →
  address stays `unavailable`/`no-results`, coordinates and saving continue.
- Maps JS loads lazily (`useGoogleMaps`, only on the Map page); no key →
  setup guide (env key or session-only pasted key), never fake tiles/data.
  Opening in Google Maps uses a plain `google.com/maps` URL (online feature).

## Export flows (all local)

- **CSV**: `buildCsv()` — UTF-8 BOM, CRLF, RFC-4180 escaping, formula-
  injection prefixing for text fields (`'=`/`+`/`-`/`@`/tab/CR), columns
  SL, Location Name, Full Address, Latitude, Longitude, Notes, Saved Date,
  Saved Time, **Owner**; 6-decimal coordinates; exports use the current sort
  order and full authorised scope. Exports are audit-logged first.
- **PDF**: dynamically-imported jsPDF+AutoTable; landscape A4, repeating
  header, zebra rows, multi-page, “Page X of Y” footers, long-note wrapping.
  Hind Siliguri TTFs from `public/fonts/` are embedded for Bangla; on font
  failure the export still succeeds with Helvetica and the UI warns.

## Backup & restore flow

`buildBackup()` → `{app, kind, version, exportedAt, encrypted, data|cipher}`.
Optional encryption: AES-GCM-256 with PBKDF2-derived key (210k iterations,
random salt/IV). Includes locations by scope (mine/all) and optionally user
rows **with password hashes** (all-users backup = Super Admin only; UI warns
to prefer encryption). Restore: `parseBackup()` (JSON + app/version/shape
validation, decrypt when password given) → `previewBackup()` (counts,
duplicate IDs/usernames, orphans, warnings) → `importBackup()` merge inside a
transaction: default `skip-duplicates` never overwrites; `regenerate-ids`
imports duplicates as fresh rows; orphan locations are assigned to the
importing user (preview states this); audited.

## Offline behaviour matrix

Works fully offline: login/logout/auto-lock, user management, GPS capture
(hardware permitting), add/edit/delete/search/filter/sort/favourites/tags,
notes & history, copy coordinates, PDF, CSV, backup/restore, themes, settings.
Needs network (degrades gracefully, never crashes): Google map tiles,
reverse-geocode lookup, “Open in Google Maps”. The Map screen shows an offline
pill + unavailable-address states; saved addresses remain visible from cache.

## Update distribution architecture (no runtime server)

- **PWA**: deploy `dist/` to any static host; `public/sw.js` (cache-first
  assets, network-first navigations) serves updates on next visit.
  `skipWaiting`+versioned cache name (`ocl-shell-vN`) — bump per release with
  shell changes.
- **APK**: signed release APK via Gradle (RELEASE_GUIDE.md). Updates are
  *manual/user-approved installs* guided by an optional static
  `update-manifest.json` (`scripts/generate-update-manifest.mjs`): version,
  release notes, APK URL, SHA-256. The manifest host stores **no user data**.
  Same signing key + same `applicationId` ⇒ in-place upgrade preserving
  IndexedDB data. Never auto-install.

## Performance design

- Lazy chunks: Google Maps loader (~150 KB+ when opened), jsPDF/AutoTable
  (export only), bcryptjs fallback (only without Web Crypto).
- Budgets (gzip, initial load excl. lazy chunks): **target ≤ 250 KB JS**,
  ≤ 30 KB CSS; fonts self-hosted TTFs are cached by the SW after first load
  (245–281 KB each, `font-display: swap`). Verify in `npm run build` output.
- Indexed Dexie queries (`where('userId')`), RecordsPage pagination (20 +
  load-more), no chart/animation libraries, reduced-motion respected,
  sessions/history in localStorage kept tiny.

## Known limitations

- IndexedDB can be evicted by the OS/browser under storage pressure despite
  `persist()` requests → backups are the durability guarantee; uninstall /
  clear-data erases the DB.
- Local auth cannot resist a rooted device or an attacker with unlocked
  device access (see SECURITY_PRIVACY.md).
- No cloud accounts/sync by design; moving devices = backup/restore file.
