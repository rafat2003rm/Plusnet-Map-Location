# TESTING_QA.md — automated tests, manual QA, offline verification

## Automated suite

```bash
npm test            # Vitest (threads pool; jsdom opt-in per file via pragma)
npm run typecheck   # strict TS for app + tests
npm run build       # strict TS + production PWA build
npm audit           # dependency audit must stay clean
```

Test harness notes:

- `src/test-utils/setupIndexedDb.ts` (Vitest `setupFiles`) installs
  **fake-indexeddb** on both `globalThis` and `window` *before* Dexie loads —
  without it, Dexie throws `MissingAPIError` in jsdom/Node. Do not remove it.
- `src/test-utils/localTestDb.ts` `resetLocalDb()` swaps in a uniquely-named
  Dexie DB per test via `setDbForTests()`; call it in `beforeEach` for every
  DB-touching test. Never share the singleton across tests.
- Service tests live in `src/features/auth/localServices.test.ts` (auth
  lifecycle + lockout, admin RBAC + last-Super-Admin guard, location data
  isolation + duplicate guard, backup round-trip/encryption, CSV Owner column)
  and `src/hooks/useLocalSavedLocations.test.tsx`.
- Component tests (`App.test.tsx`, `UsersPage.test.tsx`, Header/Map/panel/dialog
  tests) run the real local services against fake-indexeddb — there is no fetch
  mock anymore; seed via `bootstrapLocalAuth()` (test mode seeds dev admin) or
  `createFirstSuperAdmin()` + `login()` from the services.
- Pure-logic tests cover formatting, CSV escaping/BOM/formula guard, PDF row/font
  fallback, geocoding outcomes, geolocation error mapping, saved-location
  validation/duplicate/search/sort, password policy.
- PBKDF2 (210k) makes auth-heavy tests slower; keep expensive hashes per test
  modest and prefer service-level seeding.

## Manual QA checklist (real browser, production build)

Build & serve production: `npm run build && npm run preview` (or any static
server). For the dev-seed login path use `npm run dev` (seeds `admin` /
`admin123`, forces change). Production preview shows **first-run setup** when
the browser profile is fresh — test that too.

Auth:

- [ ] Fresh profile → first-run setup creates Super Admin (policy checklist
      enforces ≥10 chars, letter+number, ≠ username); no default credentials shown.
- [ ] Wrong password / unknown user → identical generic error.
- [ ] 5 failures → lockout message with countdown; correct password refused
      until expiry (15 min) — shorten by waiting or use a fresh profile.
- [ ] Dev seed login → forced password change gate; new password required.
- [ ] `mustChangePassword` created user → same gate.
- [ ] Idle ≈ session deadline → returns to login with expiry notice; Lock now
      in Profile ends session.
- [ ] Logout → login page; Back/history does not resurrect session.

Users & permissions (Super Admin):

- [ ] Create USER/ADMIN (temp password), edit username/role/permissions,
      reset password (old sessions revoked), deactivate (login blocked,
      sessions revoked), reactivate, delete with confirmation.
- [ ] ADMIN with `users.view` only: read-only directory, no create/edit/delete
      controls; service calls still reject (403) if attempted programmatically.
- [ ] USER: only own records visible; `scope=all` unavailable/rejected;
      other user's record edit attempt hidden/not-found.
- [ ] Last Super Admin cannot be demoted/deactivated/deleted; self
      deactivate/delete refused while signed in.

Locations / GPS / Map:

- [ ] With a restricted Maps key + network: tiles load, click picks point,
      marker drags, coordinates show 6 dp, address resolves, GPS button works,
      accuracy shown, copy coords, Open in Google Maps.
- [ ] Without key: setup guide shown (no fake map/data); saved records still
      list/search/export.
- [ ] GPS permission denied / unavailable / timeout → friendly errors, no crash.
- [ ] Offline (devtools/network off or airplane mode): offline pill, GPS
      capture + save still work, notes/exports/backups work, login works,
      app restarts from service-worker cache (PWA) with data intact.
- [ ] Persistence: save record → reload/restart app → record present; search
      (title/address/notes/tags), favourites-only, category, date-range,
      newest/oldest sort, load-more pagination.

Export & backup:

- [ ] CSV: BOM bytes `EF BB BF`, 9 columns incl. Owner, Bangla intact in
      Excel/LibreOffice, commas/quotes/newlines round-trip, formula-title
      record prefixed with `'`.
- [ ] PDF: valid file, embedded Bangla font (or warning fallback), multi-page
      with long notes, page numbers, landscape tables unclipped.
- [ ] Backup plain + encrypted download; restore preview shows counts/dupes/
      warnings; wrong password rejected; merge never overwrites existing rows;
      `regenerate-ids` imports duplicates as new rows; restore into a fresh
      profile recreates users+locations (login with restored password works
      only if users were included).

Platform/UI:

- [ ] PWA install prompt / manifest on Chromium; offline cold start.
- [ ] Small-screen (360px) layout: bottom nav usable one-handed, no horizontal
      overflow in tables/cards; dark/light toggle persists across reload.
- [ ] Accessibility spot-check: labels, focus rings, `alert/status` announcements.

## What automated tests cannot prove (report honestly)

- Real Google Maps tiles/geocoding/GPS hardware (needs API key + device/browser
  GPS) — covered by manual checks above when available.
- Android APK behaviour (Gradle build needs JDK 17+ & Android SDK; WebView
  IndexedDB/GPS permission on a physical phone). See RELEASE_GUIDE.md. Never
  claim emulator/physical-device verification that did not happen.
- Storage eviction under OS pressure — mitigated by persistent-storage request
  + backups; cannot be forced in tests.

## Performance spot-checks

- `npm run build` chunk report: initial JS gzip target ≤ 250 KB (Maps/PDF are
  lazy chunks — confirm they are not in the entry chunk).
- Devtools Performance/Lighthouse on throttled CPU (4×) + Slow 4G: first
  interactive login/Home should be usable; Map only loads its chunk on open.
- Large-history sanity (seed ~1,000 records via backup import): Records page
  stays responsive with pagination; search remains instant.
