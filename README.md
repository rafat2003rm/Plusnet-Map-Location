# OneClick Location Finder

A professional, responsive location workspace built on **Google Maps**: click
anywhere (or use live GPS) to get exact coordinates and a full address, then
save the place with your own notes, search and manage everything, and export
polished **PDF** or **CSV** reports.

The app is built with React 19, strict TypeScript, Tailwind CSS, and a
Node/Express + SQLite backend (`node:sqlite`) with HttpOnly-cookie sessions,
bcrypt password hashing, CSRF protection and server-side RBAC. Each signed-in
user only sees their own saved locations unless explicitly granted cross-user
permissions. (An older IndexedDB hook remains in the codebase and is covered
by tests, but the authenticated app uses the API-backed store.)

> **Live map status:** this repository does **not** include a Google Maps API
> key. Configure `VITE_GOOGLE_MAPS_API_KEY` (see
> [Google Cloud setup](#google-cloud-setup)) to use the live map, GPS and
> reverse geocoding. Without a key the app deliberately shows a setup guide —
> it never fabricates coordinates or saved records.

![Stack](https://img.shields.io/badge/React-19-blue) ![Stack](https://img.shields.io/badge/TypeScript-5.8-blue) ![Stack](https://img.shields.io/badge/Tailwind_CSS-3.4-teal) ![Stack](https://img.shields.io/badge/Google_Maps-JavaScript_API-green) ![Stack](https://img.shields.io/badge/Storage-IndexedDB-orange)

---

## Features

### Map, GPS & coordinates

- **Full-screen interactive Google Map** with instant click-to-coordinates.
- **Exact coordinates at 6 decimal places** (≈ 11 cm precision) in the panel,
  clipboard, saved records and exports.
- **Draggable marker** — drag the pin and coordinates/address update live.
- **Automatic live GPS** once the map is ready, plus a **Refresh My Location**
  button. Shows GPS status in the header (`locating`, `ready`,
  `unavailable`) and the device's accuracy (e.g. `±18 m`).
- **GPS accuracy circle** on the map for geolocation picks.
- **Reverse geocoding** via the Google Geocoding API, with explicit states for
  loading, no address found (water/unmapped), denied requests and quota errors.
- **Copy coordinates**, **Open in Google Maps**, and a lightweight **Recent
  locations** history (last 6 picks, deduplicated by coordinate).

### Saved location notes

- Save the current point with a **title**, **full address** and free-form
  **notes** (multi-line and Bangla/Unicode supported).
- **Server-side, per-user storage**: locations are stored in SQLite through
  the authenticated API (`/api/locations`), scoped to the owning user.
  Cross-user reads require the `locations.view_all` permission; cross-user
  edits/deletes require Super-Admin `locations.manage_all` and non-owners
  otherwise receive 404s (no existence leaks).
- **Full CRUD**: create, edit title/address/notes, and delete with a
  confirmation dialog that shows the exact record and coordinates.
- **Search** across title, address, notes and coordinates (case-insensitive,
  Bangla text works), and **sort** newest/oldest with a live record count.
- **Reopen on map** centres and re-selects the saved point; on mobile the
  sidebar closes automatically so the map is visible.
- **Duplicate guard**: saving the same coordinates under the same normalised
  title (case/whitespace-insensitive) is blocked; a genuinely different title
  is allowed.
- Validation limits: title 120 characters, address 500, notes 10,000.
  Records preserve GPS accuracy and the original selection source when known.

### PDF export

- **Landscape A4** report with a branded cover/header block, generation time
  and total count on page 1.
- Structured table: **SL · Location Name · Full Address · Latitude ·
  Longitude · Notes · Saved Date & Time**.
- Repeating table header, zebra rows, automatic **multi-page flow**, running
  header on pages 2+, and **“Page X of Y”** footers on every page.
- **Bangla-safe**: embeds **Hind Siliguri** (Regular + Bold) from
  `public/fonts/` so Bengali and English render in the same PDF.
  If the font cannot be loaded, the export still succeeds with Helvetica and
  the UI warns that Bengali glyphs may not display.
- Rows are kept intact across page breaks where possible
  (`rowPageBreak: 'avoid'`); a single row taller than a page is still split so
  no notes are lost.
- jsPDF and AutoTable are **lazy-loaded** only when you export, keeping the
  main bundle lean.

### CSV export

- UTF-8 with **BOM** so Excel opens Bangla text correctly.
- **CRLF** line endings and RFC 4180 escaping (quotes, commas and embedded
  newlines survive a round trip).
- Columns: **SL · Location Name · Full Address · Latitude · Longitude ·
  Notes · Saved Date · Saved Time** — date and time are separate, Excel-safe
  `YYYY-MM-DD` / `HH:MM:SS` values.
- Exports always include **every saved record**, in the sidebar's current
  sort order (search only filters the on-screen list).

### Interface & reliability

- **Responsive layout**: floating map card + saved-notes sidebar on desktop;
  bottom sheet + full-height saved sheet on mobile.
- **Light and dark themes** with persisted preference and no flash of the
  wrong theme; the Google basemap restyles to match.
- **Inter + Hind Siliguri** typography for Latin and Bangla in the UI.
- Toast notifications, ARIA labels/live regions, keyboard focus styles,
  loading skeletons, disabled/busy export states and clear error messages.
- **No dummy records or fake coordinates anywhere.** Empty states show `—`
  and instructions; the map's initial camera position is not a selected
  location.

---

## Tech stack

| Layer | Technology |
|---|---|
| UI | React 19 + TypeScript (strict), Tailwind CSS 3 |
| Build | Vite 6 |
| Maps | Google Maps JavaScript API (`@googlemaps/js-api-loader`) |
| Addresses | Google Geocoding API (reverse geocoding) |
| Device position | Browser Geolocation API |
| API server | Express 5 + Node built-in `node:sqlite`, `bcryptjs`, `helmet`, HttpOnly SameSite=Strict sessions, CSRF double-submit, rate limiting |
| Notes storage | SQLite via authenticated API (per-user isolation); legacy IndexedDB hook retained + tested |
| PDF | jsPDF 4.2 + jspdf-autotable 5.0 + embedded Hind Siliguri TTF |
| CSV | Custom RFC 4180 writer with UTF-8 BOM and formula-injection guard |
| Tests | Vitest 4 + Testing Library + jsdom; server integration tests over real HTTP |

---

## Quick start

### Prerequisites

- **Node.js 22 LTS** (the backend uses the built-in `node:sqlite` module) and npm.
- A **Google Maps API key** with billing enabled — see
  [Google Cloud setup](#google-cloud-setup).

### 1. Install

```bash
npm install
```

### 2. Configure the API key

```bash
cp .env.example .env        # Windows: copy .env.example .env
```

```dotenv
VITE_GOOGLE_MAPS_API_KEY=AIza…your-real-key…
```

The key is read at dev-server/build time; restart `npm run dev` after changing
`.env`. `.env` is git-ignored. With no env key, the setup screen also allows
pasting a key for the current browser session only (`sessionStorage`), which is
useful for a quick local check.

### 3. Sign in (development seed)

On first start the API seeds one Super Admin and forces a password change at
first sign-in. **Development only:** username `admin`, password `admin123`.
In production set `NODE_ENV=production` and a strong `DEFAULT_ADMIN_PASSWORD`
(startup refuses the insecure default). See `.env.example` for all backend
variables (database path, session lifetimes, rate limits, cookie settings).

### 3. Run

```bash
npm run dev        # API on http://127.0.0.1:8787 + Vite on http://localhost:5173 (Vite proxies /api)
```

### 4. Build & run in production

```bash
npm run build      # strict type-check + production client build (dist/) + server build (dist-server/)
npm start          # serves dist/ and the API on http://127.0.0.1:8787 (PORT/HOST overridable)
```

Set `NODE_ENV=production`, a strong `DEFAULT_ADMIN_PASSWORD`, and terminate
TLS at your reverse proxy (`TRUST_PROXY=true` behind one) so `Secure` cookies
and HSTS apply. Do **not** serve only the static `dist/` output — the
authenticated app requires the API server for sign-in and per-user data.

### Other scripts

```bash
npm test           # Vitest: frontend unit/component tests + server integration tests (real HTTP + temp SQLite)
npm run typecheck  # strict TypeScript for client, server and tests
npm run test:watch # watch mode
```

---

## Google Cloud setup

The app uses exactly **two APIs**. Restrict the key to those only.

1. In [Google Cloud Console](https://console.cloud.google.com/) create/select a
   project and **enable billing** (required by Google Maps Platform).
2. **APIs & Services → Library**: enable
   - **Maps JavaScript API**
   - **Geocoding API**
3. **APIs & Services → Credentials → Create credentials → API key.**
4. Restrict the key:
   - **Application restrictions → Websites (HTTP referrers)**, e.g.
     ```
     localhost:5173/*
     127.0.0.1:5173/*
     your-domain.com/*
     *.your-domain.com/*
     ```
   - **API restrictions → Restrict key**, select only **Maps JavaScript API**
     and **Geocoding API**.
5. Put the key in `.env` as `VITE_GOOGLE_MAPS_API_KEY` and restart the server.

### Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| Setup screen instead of the map | No `VITE_GOOGLE_MAPS_API_KEY` | Create `.env`, restart dev server, or paste a session key |
| “The map could not be loaded” / `REQUEST_DENIED` | Invalid key, API not enabled, or referrer restriction mismatch | Check the steps above; the setup card shows the error detail |
| Map loads but address says lookup unavailable | Geocoding API not enabled/restricted or quota | Enable Geocoding API for this key; check quotas/billing |
| GPS says unavailable | Permission denied, no fix, or insecure origin | Allow location for the site; serve HTTPS or use localhost |
| Bengali text missing in PDF | Font fetch failed (e.g. blocked asset) | Ensure `/fonts/HindSiliguri-*.ttf` is deployed; CSV always preserves text |
| Notes missing after refresh | Private mode / storage cleared / quota | Allow site storage; the app falls back to localStorage when it can |

---

## How notes & storage work

```
Click map / drag marker / GPS fix
            │
            ▼
  coordinates shown instantly (6 dp)
            │
            ├─ reverse geocode → address (async, stale responses ignored)
            │
            ▼
  “Save location” form → validate → duplicate check
            │
            ▼
  SQLite via /api/locations (per-user, server-side)
            │
            ▼
  Sidebar search / sort / reopen / edit / delete / export
```

- **SQLite**: tables `users`, `sessions`, `locations`, `login_attempts`,
  `audit_logs`; prepared statements everywhere, WAL mode, foreign keys with
  cascade delete. Session tokens are stored only as SHA-256 hashes.
- **Legacy IndexedDB hook**: the original `useSavedLocations` hook
  (`ocl-location-notes`) is retained and unit-tested, but the authenticated
  app uses the API-backed hook so accounts stay isolated server-side.
- **Record IDs**: server-generated UUIDs; the panel also validates and
  defensively parses API rows, ignoring malformed entries rather than crashing.
- **Server-side & per-user**: after creating/editing/deleting, the API is the
  source of truth and the UI re-reads or applies its responses. A forced
  password-change session cannot use location/admin endpoints, expired
  sessions return to the login page, and every export is audit-logged
  (`POST /api/locations/exports`) before the download.
- **Exports**: both PDF and CSV use **all** records in the current sort order,
  regardless of the search box. Filenames are timestamped, e.g.
  `location-notes-20261215-143005.pdf`.

### PDF structure

Page 1 starts with the report title, “Saved Location Notes”, generation time,
total count and a rule. The table follows; headers repeat on every page, and
pages 2+ carry a small running header. Every page has a footer with the app
name, record count and “Page X of Y”. The layout is landscape A4, 14 mm margins.

---

## Quality & verification

The repository is checked in three ways:

```bash
npm test           # frontend + server integration tests — pass
npm run typecheck  # strict TypeScript (client + server + tests) — clean
npm run build      # production build (dist/ + dist-server/) — succeeds
npm audit          # 0 vulnerabilities
```

**Automated coverage** includes credential/session/CSRF/rate-limit behavior,
Super-Admin user management, role/permission enforcement, cross-user
isolation (IDOR), audit logging and dashboard data (server integration tests
over real HTTP against a temporary SQLite database), plus frontend tests for
coordinate/date formatting, API-key resolution, geolocation error mapping,
reverse-geocoding outcomes, saved-note validation, duplicate detection,
search/sort, IndexedDB + localStorage repositories, CSV escaping/BOM/
formula-injection guard, PDF row construction and font-fallback behavior,
the auth API client (CSRF caching/retry, 401 handling), route guards and
forced password change, the API locations hook, the Users page (Super Admin
CRUD vs read-only Admin), header/panel/dialog states and the legacy
`useSavedLocations` hook.

**Browser QA performed** (in-app Chromium against the production build +
API server on `http://127.0.0.1:8787`, fresh seeded database):

- Unauthenticated visit redirects to `/login`; wrong password shows
  “Invalid username or password.” and stays put; correct dev credentials
  (`admin`/`admin123`) land on the forced password-change gate, after which
  the app opens normally. UI sign-out returns to `/login`, and navigating to
  `/dashboard` while signed out redirects to `/login` again.
- Dashboard shows live stats, a security alert for the deliberate failed
  login, system health and audit-informed activity feeds.
- Super Admin created a USER and an ADMIN (view-dashboard + view-directory
  only) from the UI with generated temporary passwords; both were forced to
  change password at first sign-in. Password reset, deactivate and reactivate
  were exercised from the Users page (the row-action buttons needed keyboard/
  JS activation at the narrow 426 px pane width — hit-testing limitation of
  the harness, not an app error; the same actions work via keyboard).
- RBAC in the browser: the USER saw only Map/Profile nav, was denied
  `/users` and `/dashboard`, `scope=all` returned 403 and only their own
  record listed; the restricted ADMIN got a read-only directory (no
  create/edit/delete controls), `POST /api/admin/users` returned 403,
  `scope=all` returned 403, while the granted dashboard loaded (200).
- Locations: created records for two owners; the Super Admin “All users”
  scope listed all records with owner identity, edited the other user's
  Bangla notes in the UI modal and the change persisted across reload;
  delete required the confirmation dialog and removed the record.
- Exports: CSV (all scope) downloaded with UTF-8 BOM (`EF BB BF`), Bangla
  text intact and the formula-titled record neutralized to
  `'=SUM(A1:A2) Formula Test`; PDF downloaded (valid `%PDF-1.3`, embedded
  font) and both exports appear in the audit log (“LOCATIONS EXPORTED”).
- Light/dark toggle flips the theme, persists to `localStorage`, and is
  restored on reload by the external pre-paint script; console showed no
  JS/CSP errors after the fix below (only the expected 401 from the
  unauthenticated session probe).

### What could not be verified here

This environment has **no Google Maps API key**, so live basemap tiles, map
click/drag, real GPS fixes and reverse-geocoding responses were **not**
exercised — the no-key setup screen was verified instead. The in-app browser
pane is also fixed at a narrow mobile width (426 px), so desktop-width
layouts were not screenshot-verified here (responsive behaviour is covered
by component tests). Add a restricted key and test those flows on your
machine/network. No coordinates, addresses or saved records are mocked to
hide this limitation.

### Bug found & fixed during browser QA

The strict `script-src 'self'` CSP blocked the previous inline theme script
in `index.html` (console CSP error, theme flash risk). It now lives in
`public/theme-init.js` and is loaded as an external same-origin script; the
console is clean afterwards (aside from the expected unauthenticated 401
probe).

---

## Project structure

```
.
├── index.html                  # Entry HTML, fonts, no-flash theme script
├── public/
│   ├── favicon.svg
│   ├── theme-init.js           # Pre-paint theme script (external, CSP-friendly)
│   └── fonts/                  # Hind Siliguri TTF (PDF embedding, Bengali)
├── scripts/
│   ├── dev.mjs                 # Runs API server + Vite together
│   └── dev-server.mjs          # Builds then runs the API server
├── server/                     # Express 5 API (auth, locations, admin, security)
├── shared/                     # Role/permission contracts shared by client + server
├── tests/server/               # Server integration tests (real HTTP, temp SQLite)
├── package.json
├── vite.config.ts
├── vitest.config.ts
├── tailwind.config.js
├── postcss.config.js
├── tsconfig*.json              # Strict TypeScript configs
├── .env.example                # Template for Maps + backend variables (sessions, rate limits, admin seed)
└── src/
    ├── main.tsx                # React root
    ├── App.tsx                 # Map/notes orchestration, GPS, exports, dialogs
    ├── index.css               # Tailwind + base styles
    ├── types/location.ts       # Selected/saved location, GPS and focus types
    ├── lib/
    │   ├── format.ts           # Coordinates, accuracy, dates, Maps URLs, API key
    │   ├── geocoding.ts        # Reverse geocoding with typed outcomes
    │   ├── geolocation.ts      # Geolocation promise wrapper + error mapping
    │   ├── clipboard.ts        # Clipboard API + legacy fallback
    │   ├── savedLocations.ts   # Validation, duplicate guard, search, sort
    │   ├── noteStorage.ts      # IndexedDB repository + localStorage fallback
    │   ├── csvExport.ts        # BOM CSV writer + RFC 4180 escaping
    │   ├── pdfExport.ts        # jsPDF/AutoTable report + font embedding
    │   ├── download.ts         # Blob downloads + timestamped filenames
    │   └── *.test.ts           # Unit tests
    ├── auth/                   # API client (CSRF, 401 handling) + AuthProvider
    ├── pages/                  # Login, forced password change, map, dashboard, users, activity, profile
    ├── router.tsx              # Lightweight history router
    ├── hooks/
    │   ├── useGoogleMaps.ts    # One-time Maps JS API load (env/session key)
    │   ├── useSavedLocations.ts# Legacy IndexedDB notes hook (retained, tested)
    │   ├── useApiSavedLocations.ts # API-backed per-user locations hook (used by the app)
    │   ├── useTheme.ts         # Light/dark theme + persistence
    │   └── *.test.tsx          # Hook tests
    └── components/
        ├── MapView.tsx         # Map, click/drag, marker, GPS accuracy circle
        ├── LocationPanel.tsx   # Coordinates, address, actions, history
        ├── SaveLocationForm.tsx# Title + notes form for the selected point
        ├── SavedLocationsPanel.tsx # Search/sort/count + per-record actions
        ├── EditLocationModal.tsx   # Edit title/address/notes
        ├── ConfirmDialog.tsx   # Accessible delete confirmation
        ├── Header.tsx          # Brand, map/GPS status, saved count, exports
        ├── SetupNotice.tsx     # No-key / load-error guidance + session key
        ├── Toasts.tsx          # Success/error notifications
        ├── icons.tsx           # Inline SVG icon set
        └── *.test.tsx          # Component tests
```

---

## Security & privacy

- The Maps key is a **browser key by design**. Safety comes from restrictions:
  HTTP-referrer restriction to your origins and API restriction to Maps
  JavaScript API + Geocoding API only. Never commit `.env`.
- A key pasted into the setup card is kept in `sessionStorage` for that tab
  only; prefer the env var for deployments.
- Notes are stored **server-side per user** in SQLite and are only returned
  to their owner, or to accounts a Super Admin explicitly granted
  `locations.view_all` (read) / `exports.all` (cross-user export) /
  `locations.manage_all` (Super Admin only, edit/delete). Passwords are
  bcrypt-hashed; sessions use hashed tokens in HttpOnly SameSite=Strict
  cookies with absolute + idle expiry; state-changing requests require the
  CSRF token; login is rate-limited per account and per IP with lockout.
- PDF/CSV files are generated client-side from authorized records only, and
  every export is audit-logged server-side first. CSV text fields are
  neutralized against spreadsheet formula injection.
- The admin API never returns password hashes, session tokens or secrets.

## Browser requirements

- Modern Chrome, Edge, Firefox or Safari (ES2022, IndexedDB, Clipboard,
  Geolocation).
- Geolocation requires a **secure context**: HTTPS or `http://localhost`.
- Internet access is required for Google Maps tiles and reverse geocoding.
- PDF export downloads jsPDF/AutoTable and loads the local font files on first
  use; CSV export has no extra network dependency.

## License

No license file is included in this repository. Add one before distributing
the app or its assets.
