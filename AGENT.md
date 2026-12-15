# AGENT.md — Instructions for AI Coding Agents

> Read this file completely before changing any code. It is the contract for
> this repository. If a change would violate a rule below, stop and raise it
> instead of silently deviating.

## 1. What this application is

**OneClick Location Finder** is an offline-first, Android-first *location
management* app (PWA + Capacitor APK). A user clicks anywhere on Google Maps
(or captures a GPS fix) to get exact latitude/longitude/address, then saves
the point with a title, notes, category/tags and favourite flag, searches and
manages saved records, and exports professional **PDF/CSV** or an encrypted
**backup**. Multiple local user accounts exist on each device with role-based
permissions (Super Admin / Admin / User) and per-user data isolation.

**Core principle — THE MOBILE DEVICE IS THE SERVER, DATABASE AND PRIMARY
ENVIRONMENT.** There is no runtime backend, no cloud database, no online
auth, no telemetry, no sync. All essential features work with the network
completely disabled. A remote host may only serve *update artefacts*
(version manifest + signed APK); it must never store user accounts,
coordinates or notes.

Target devices: low-end Android phones, limited RAM/storage, older Android
versions (minSdk 22 via Capacitor 6), slow CPUs, unstable networks. Keep the
app small and fast; performance is a feature.

## 2. Technology stack (do not swap casually)

| Concern | Choice |
|---|---|
| UI | React 19 + TypeScript (strict) + Vite 6 + Tailwind CSS 3 |
| Mobile shell | Capacitor 6 (`@capacitor/android`, `@capacitor/app`, `@capacitor/geolocation`) — see §10 for the Node-version note |
| Local DB | Dexie (IndexedDB) — `src/core/database/db.ts` |
| Password hashing | PBKDF2-HMAC-SHA256 via Web Crypto (210k iterations, 128-bit salt); bcryptjs fallback loaded dynamically only where `crypto.subtle` is unavailable |
| Backup encryption | AES-GCM-256, PBKDF2-derived key (Web Crypto) |
| Maps | Google Maps JS API via `@googlemaps/js-api-loader`, lazy-loaded; Geocoding API for reverse geocoding; browser/Capacitor Geolocation for GPS |
| PDF | jsPDF + jspdf-autotable, dynamic `import()` (lazy chunk), embedded Hind Siliguri TTF for Bangla |
| CSV | Hand-rolled RFC 4180 writer, UTF-8 BOM, formula-injection guard (`src/lib/csvExport.ts`) |
| PWA | Hand-written service worker (`public/sw.js`) + `public/manifest.webmanifest`; no workbox dependency |
| Tests | Vitest 4 (threads pool) + Testing Library + jsdom + `fake-indexeddb` |

Node ≥ 22 for web/test tooling. Capacitor 7's CLI requires Node ≥ 24; this
project pins Capacitor **6** so Node 22 works and `minSdkVersion` stays 22.

## 3. Project architecture

```
index.html                  PWA/Capacitor entry, theme-init external script
public/                     manifest.webmanifest, sw.js, icons/, fonts/ (Hind Siliguri TTF)
capacitor.config.ts         appId com.oneclick.locationfinder, webDir dist
android/                    generated Capacitor Android project (Gradle CLI builds)
shared/                     auth.ts (roles/permissions/PublicUser), admin.ts (AdminUser/DashboardData/AuditEntry) — pure contracts, no I/O
src/
  main.tsx                  React root + service-worker registration (production http(s) only)
  App.tsx                   routing, auth gate, first-run gate, forced-password-change gate
  router.tsx                tiny history router (pushState; deep-linking needs SPA fallback on static hosts)
  index.css                 Tailwind + self-hosted @font-face (offline fonts)
  core/
    database/db.ts          Dexie schema v1: users, locations, sessions, audit, settings; getDb()/setDbForTests()
    security/passwordCrypto.ts  PBKDF2/bcrypt hashing, verify, randomId()
    security/errors.ts      LocalError (= ApiError alias), describeError, isApiError, factories
    application/audit.ts    logAudit() (best-effort append-only audit)
  features/
    auth/authService.ts     bootstrap/seed, first Super Admin, login+lockout, sessions, change password
    auth/adminService.ts    user CRUD, dashboard aggregates, activity list — permission-enforcing
    locations/locationService.ts  list/create/update/delete/favorite, scope+ownership enforcement
    backup/backupService.ts build/parse/preview/import backups, AES-GCM encryption
  auth/
    AuthContext.tsx         React context over authService (status incl. 'needs-setup', auto-lock timers)
    api.ts                  COMPAT SHIM ONLY — re-exports error helpers; NOT an HTTP client anymore
  hooks/
    useLocalSavedLocations.ts  local hook used by pages (records CRUD over locationService)
    useGoogleMaps.ts        lazy Maps JS load (env key or session key), useTheme.ts
  lib/                      pure logic: format, geocoding, geolocation (Capacitor+native fallback), clipboard,
                            savedLocations (validation/dup/search/sort), csvExport, pdfExport (lazy jsPDF), download, passwordPolicy, adminFormat
  types/location.ts         SelectedLocation, SavedLocation (+favorite/category/tags), MapFocusRequest
  components/               MapView, LocationPanel, SaveLocationForm, SavedLocationsPanel, EditLocationModal,
                            Header, AppShell, navigation, pages' modals (UserFormModal, ResetPasswordModal…), icons, Toasts…
  pages/                    LoginPage, FirstRunSetupPage, ChangePasswordPage, LocationPage (Map '/'),
                            HomePage '/home', RecordsPage '/saved' + '/notes', ExportBackupPage '/export',
                            DashboardPage, UsersPage, ActivityPage, ProfilePage, StatePages
  test-utils/               fixtures.ts (factories), localTestDb.ts (fake-indexeddb harness — always reset per test)
scripts/generate-update-manifest.mjs   static update-manifest generator (see RELEASE_GUIDE.md)
docs in repo root: ARCHITECTURE.md, SECURITY_PRIVACY.md, TESTING_QA.md, RELEASE_GUIDE.md, CHANGELOG.md
```

Layer rules:

- **Domain/pure logic** (`shared/`, `src/lib/*` pure modules, `types/`) — no
  I/O, no Dexie, no React. Exhaustively unit-testable.
- **Services** (`src/features/**`, `src/core/**`) — own all persistence and
  *all authorization decisions*. Pages/components must go through services;
  services re-load the acting user from the DB and re-check permissions.
  Never trust a `PublicUser` object handed in by the UI for role decisions
  beyond identity (`id`); reload the stored row.
- **UI** (`pages/`, `components/`, `hooks/`) — rendering + local state only.
  Hooks may translate service errors to toasts, never invent permissions.
- No file should exceed ~600 lines; split by responsibility instead of
  growing mega-files.

## 4. Database rules (Dexie / IndexedDB)

- DB name `oneclick-location-finder`, version declared in `db.ts`
  (`DB_VERSION`, currently 1). Every schema change = new Dexie `.version(n)`
  block with an **upgrade function** that migrates existing rows. Never
  drop/recreate tables to "fix" a migration; never silently delete user data.
- All writes that span tables run inside `db.transaction('rw', …)`.
- Every location row carries `userId` (owner) — required in storage.
- Indexes: `locations: id, userId, createdAt, updatedAt, favorite, category`;
  `users: id, usernameLower, role, isActive, createdAt`. Use indexed queries
  (`where('userId').equals(...)`) instead of loading whole tables where a
  scope allows it; `toArray()` on `locations` is acceptable only for the
  explicitly-admin `scope=all` path and backup.
- IDs: `crypto.randomUUID()` via `randomId()`; fallbacks must stay unique.
- Coordinates are stored as numbers as picked; format to 6 decimals only at
  display/export (`formatCoordinate`). Never round stored values.
- `requestPersistentStorage()` is called at bootstrap; persistence is
  best-effort — the *backup feature* is the real durability story.
- Tests: swap DBs with `setDbForTests(new LocationFinderDB(uniqueName))` via
  `resetLocalDb()` from `src/test-utils/localTestDb.ts` (fake-indexeddb).
  Never share one DB across tests.

## 5. Authentication rules

- Passwords: **never plaintext, never logged**. Hash = `pbkdf2-sha256$iter$saltB64$hashB64`
  (210,000 iterations) or fallback `bcrypt$…`. Verify with constant-time-ish
  comparison (`timingSafeEqual` for PBKDF2 path).
- Password policy (enforced in `authService.validatePasswordPolicy` via
  `lib/passwordPolicy.getPasswordChecks`): ≥10 chars, ≥1 letter + ≥1 digit,
  ≤72 UTF-8 bytes, ≠ username. Temporary/reset passwords must satisfy it too.
- Login: unknown user / wrong password / inactive account → identical generic
  `Invalid username or password.` (401). After **5** failures → account lock
  15 min (`429 ACCOUNT_LOCKED` + `retryAfterSeconds`); successful login resets
  counters. Failed attempts are audited.
- Sessions: random ID in IndexedDB `sessions` table; only the ID is kept in
  `localStorage` (`ocl-session-id`) for restart restore. Standard: 8 h absolute
  / 30 min idle. Remember-me: 7 d / 24 h idle. Idle expiry = auto-lock.
  Deactivation, password reset and password change revoke other sessions.
- `mustChangePassword` accounts can authenticate but the UI gates them to the
  change-password screen (`App.tsx`); services still treat them as the same
  user — do not weaken the gate.
- **Dev seed:** `admin/admin123` is created **only** when the DB is empty AND
  (`import.meta.env.DEV` OR `MODE==='test'` OR `VITE_ENABLE_DEV_SEED_ADMIN=true`).
  It forces a password change. Production builds must show
  `FirstRunSetupPage` instead. **Never add a production backdoor/default
  credential, never print the seed password in the UI.**
- First Super Admin (`createFirstSuperAdmin`) is allowed only while zero
  users exist. Thereafter creation requires Super Admin (adminService).

## 6. Role & permission rules

Roles/permissions live in `shared/auth.ts`: `SUPER_ADMIN` (all permissions),
`ADMIN` (base own-data + explicitly assigned subset of
`ADMIN_ASSIGNABLE_PERMISSIONS`), `USER` (base only: own locations/exports/
profile). `effectivePermissions()`/`sanitizeAssignedPermissions()` are the
single source of truth — reuse them, don't re-derive.

Enforcement checklist for any new feature:

1. Check in the **service** by reloading the actor row from Dexie.
2. Data isolation: `listLocations(user,'mine')` filters by `userId` in the
   query; `scope=all` requires `locations.view_all`; cross-user edit/delete
   requires `locations.manage_all` (Super Admin) else return `NOT_FOUND`
   (do not leak existence — see `loadManageable`).
3. Exports of others' data require `exports.all`; backup of all accounts
   (password hashes) requires Super Admin.
4. Guards: cannot demote/deactivate/delete the **last active Super Admin**;
   cannot deactivate/delete yourself while signed in (adminService).
5. UI hiding is cosmetic only — services must still throw
   `LocalError{status:403,code:'FORBIDDEN'}`.

Audit every security-relevant action with `logAudit`
(`auth.login`, `auth.login_failed`, `auth.password_changed`,
`admin.user_created/updated/activated/deactivated/deleted`, `admin.password_reset`,
`location.created/updated/deleted`, `locations.exported`, `backup.created/restored`,
`system.*`). Never log passwords, hashes, coordinates payloads beyond titles,
or session IDs.

## 7. Offline-first rules (hard constraints)

- No `fetch()` to app backends anywhere. The only network surfaces are
  Google Maps tiles / Geocoding API / font-free self-hosted assets. Search the
  codebase for `/api/` — only comments/docs may mention it.
- GPS capture, saving, search/filter/sort, notes CRUD, PDF, CSV, backup/
  restore, themes, settings, login/logout must all work with the network off.
- Google Maps loads **lazily** (`useGoogleMaps` only when the Map page
  renders / needs it) so startup for notes-only users stays fast. PDF/jsPDF
  likewise via dynamic import. Do not statically import `jspdf`,
  `@googlemaps/js-api-loader` into the main chunk path used by non-map pages.
- Offline ≠ fake data: when Maps/geocoding are unavailable show the setup /
  offline notice and keep coordinates + saved records fully usable. Never
  fabricate coordinates, addresses or records.
- Reverse-geocoding results that are resolved get cached on the saved record
  (`address` field) — that's the offline address cache.
- The service worker must never intercept cross-origin requests.

## 8. Performance constraints (low-end devices)

- Budgets (see ARCHITECTURE.md §Performance): initial JS (gzip) target < 250 KB
  excluding lazy chunks; PDF chunk and Maps loader are separate lazy chunks.
  Check with `npm run build` output; justify any breach.
- Paginate long lists (RecordsPage loads 20 + "load more"); prefer indexed
  Dexie queries; avoid `toArray()` on locations for normal user scopes.
- Avoid heavy blur/shadows/animations on mobile paths; respect
  `prefers-reduced-motion` (already in `index.css`).
- Release listeners/timers (all hooks clean up; AuthContext timers by deps).
- No chart/analytics/telemetry libraries. No new dependency without asking:
  bundle impact must be justified (prefer hand-rolled tiny helpers like the
  existing CSV writer / SW).

## 9. Coding conventions

- TypeScript **strict** (`noUnusedLocals/Parameters` on). `npm run typecheck`
  must pass; fix types, don't sprinkle `any`/`@ts-ignore`.
- ESM with extensionless relative imports (bundler resolution); `verbatimModuleSyntax`:
  use `import type` for type-only imports.
- Pure logic in `src/lib` (no React), services in `features/`, storage in
  `core/database`. Components presentational; hooks adapt services to React.
- Errors: throw `LocalError` (factories in `core/security/errors.ts`) with
  stable `code`s (`VALIDATION_ERROR`, `FORBIDDEN`, `NOT_FOUND`, `CONFLICT`,
  `INVALID_CREDENTIALS`, `ACCOUNT_LOCKED`, `INVALID_CURRENT_PASSWORD`,
  `UNAUTHENTICATED`, `BACKUP_PASSWORD_REQUIRED`). UI maps codes to copy via
  `describeError()` / `isApiError()` — keep codes stable, tests depend on them.
- User-facing copy: clear English UI; Bangla text must round-trip everywhere
  (search is case-insensitive Unicode; CSV UTF-8 BOM; PDF embedded font).
  Hind Siliguri is self-hosted — never re-add Google Fonts `<link>`s.
- Accessibility: labels on inputs, `role="alert"/"status"` for async feedback,
  focus-visible rings, aria-pressed on toggles (existing patterns in components).
- Comments: explain *why* (constraints, threat model, format guarantees),
  keep them concise. Update docs in the same change (see §13).

## 10. Build / test / run commands

```bash
npm install
npm run dev            # Vite dev server (http://localhost:5173) — dev-seeds admin/admin123, forced change
npm run build          # strict tsc + production PWA build → dist/
npm run preview        # serve dist/ locally (production preview incl. first-run setup)
npm test               # Vitest (threads pool; jsdom per-file pragmas)
npm run typecheck      # app + test tsconfigs, strict
npm run build:android  # build + cap sync android
npm audit              # must stay clean
```

Android (CLI only, no emulator/Studio required):
```bash
npm run build:android  # needs JDK 17+ and Android SDK for Gradle (see RELEASE_GUIDE.md)
cd android && ./gradlew assembleDebug   # or assembleRelease with signing config
```
Windows/WSL note: in WSL use `node` from the WSL environment; `npx cap …`
needs Node ≥ 18 for Capacitor 6 (this repo pins Capacitor 6, see §2).

## 11. Security requirements (non-negotiable)

- No secrets in source: Maps key only via `VITE_GOOGLE_MAPS_API_KEY` env or
  the session-only setup field (`sessionStorage`). Never commit `.env`,
  keystores (`*.jks/*.keystore`, `keystore.properties` — git-ignored), or
  signing passwords. The release docs own the signing workflow.
- localStorage holds only the random session ID + theme + recent-picks history
  (per-user key). Passwords/hashes live only in IndexedDB rows.
- Backup files may contain password hashes ⇒ warn in UI (done), prefer
  encrypted backups, validate imports server-style in `parseBackup`
  (app/version/shape checks) before `previewBackup`/`importBackup`.
- CSV: keep formula-injection neutralization for all text fields; numeric
  fields untouched. PDF/CSV are generated only from records the actor may see.
- Input validation at service boundary (username pattern/lengths from
  `shared/auth.ts` constants, title ≤120, address ≤500, notes ≤10,000 chars —
  `src/lib/savedLocations.ts`).
- Be honest in docs/UI about limits: local auth cannot resist a rooted/
  fully-controlled device (SECURITY_PRIVACY.md). Never claim offline Google
  Maps, cloud sync, or device attestation that doesn't exist.

## 12. Testing instructions

- New service logic ⇒ tests in `src/features/**/*.test.ts` using
  `resetLocalDb()`; new pure logic ⇒ `src/lib/*.test.ts`; new hooks/components
  ⇒ `*.test.tsx` with `// @vitest-environment jsdom`.
- Always reset the DB in `beforeEach` (`await resetLocalDb()`), never reuse a
  singleton across tests. PBKDF2 makes auth tests slower — keep hashing calls
  per test modest.
- Never delete/weaken tests to make the suite pass. When behaviour changes by
  design (e.g. CSV gained the Owner column), update the expectation *and* say
  why in the commit/PR description.
- Manual QA matrix: TESTING_QA.md (offline with network disabled, throttled
  CPU/network, small screen, forced-change flow, export round-trips).
  Browser-test the production build (`npm run preview`) in a real browser;
  record honestly what was / wasn't verified (no API key ⇒ setup screen, no GPS).

## 13. Documentation sync rule

Every behaviour/architecture change updates the affected docs in the same
change: `ARCHITECTURE.md` (design/flow/schema), `SECURITY_PRIVACY.md`
(threats/limits), `TESTING_QA.md` (coverage/manual steps), `RELEASE_GUIDE.md`
(build/signing/update manifest), `CHANGELOG.md` (Unreleased entry), this file
when rules change, and `README.md` when user-visible behaviour changes.

## 14. Prohibited architectural changes

Do **not** without explicit user approval + doc updates:

1. Reintroducing any runtime backend, remote DB, cloud auth, sync, telemetry,
   or analytics (update hosting may only serve versioned static artefacts).
2. Replacing Dexie/IndexedDB, React, or the permission model in `shared/auth.ts`.
3. Shipping a default/fallback credential in production builds, or storing
   plaintext passwords / session secrets in localStorage.
4. Eagerly bundling Google Maps or jsPDF into the startup chunk; adding heavy
   UI/chart/animation dependencies.
5. Claiming features that don't exist (offline map tiles, cross-device
   accounts, encrypted-at-rest DB beyond backup encryption).
6. Silently installing APK updates, or an update flow that stores user data
   remotely / wipes local data on upgrade.
7. Committing `.env`, keystores, or real API keys.

## 15. Concise task checklist for agents

1. Inspect the touched area + its tests first; preserve unrelated behaviour.
2. Implement in the right layer (pure → service → hook → UI), enforce
   permissions in the service, validate at the boundary.
3. Add/extend tests (service or pure-logic first), run `npm test` +
   `npm run typecheck` + `npm run build`.
4. Browser-verify PWA flow when UI changed (incl. offline reload).
5. Sync docs + CHANGELOG. Report honestly: what was tested, what couldn't be
   (no Maps key / no Android SDK / no physical device), and any blockers.
