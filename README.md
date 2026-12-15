# OneClick Location Finder — offline-first mobile edition

A lightweight, privacy-first **location manager** for Android (APK + PWA).
Click anywhere on Google Maps — or capture a GPS fix — to get exact
coordinates and a full address, then save the place with notes, search and
manage your records, and export polished **PDF/CSV** reports or an
**encrypted backup**.

> **The phone is the server.** There is no backend, cloud database or online
> account. Users, locations, notes and settings live in IndexedDB on the
> device and every essential feature works **offline**: login, GPS capture,
> saving, search, PDF/CSV and backup/restore. Map tiles and live address
> lookup need the internet (and a Maps API key) and degrade gracefully
> without it — coordinates are never faked.

![Stack](https://img.shields.io/badge/React-19-blue) ![Stack](https://img.shields.io/badge/TypeScript-5.9-blue) ![Stack](https://img.shields.io/badge/Capacitor-6-green) ![Stack](https://img.shields.io/badge/Storage-IndexedDB/Dexie-orange) ![Stack](https://img.shields.io/badge/Offline-first-brightgreen)

## Features

- **Map & GPS** — full-screen Google Map (lazy-loaded), click-to-select,
  draggable marker, 6-decimal coordinates, GPS accuracy, reverse geocoding
  with offline/unavailable states, copy coords, recent-picks history.
  Native Android GPS via the Capacitor Geolocation plugin also works offline.
- **Saved locations & notes** — title, address, multi-line notes (Bangla +
  English), favourite star, category + tags, creation/update dates; search
  across everything, date-range & category filters, newest/oldest sort,
  paginated lists, duplicate guard, per-user isolation.
- **Local accounts** — Super Admin / Admin / User roles enforced in the
  service layer; PBKDF2 password hashing, lockout after 5 failures, idle
  auto-lock sessions, forced change of temporary passwords. Production
  builds use a secure first-run Super Admin setup (no default credential);
  dev builds seed `admin` / `admin123` for QA only.
- **Exports** — professional landscape PDF (embedded Bengali font, page
  numbers, multi-page) and Excel-ready CSV (UTF-8 BOM, Owner column,
  formula-injection guard), generated entirely on-device.
- **Backup & restore** — plain or password-encrypted (AES-GCM) backup files
  with validated preview and non-destructive merge import.
- **Mobile UI** — Home · Map · Saved · Notes · Export & Backup ·
  Profile & Settings (+ Dashboard/Users/Activity for permitted roles),
  light/dark themes, self-hosted Hind Siliguri type, reduced-motion aware.

## Quick start

```bash
npm install
cp .env.example .env     # optional: add VITE_GOOGLE_MAPS_API_KEY for live maps
npm run dev              # http://localhost:5173 (seeds admin/admin123 → forced change)
```

Production PWA + Android:

```bash
npm run build            # strict TS + PWA bundle → dist/
npm run build:android    # + cap sync android/   (APK: cd android && ./gradlew assembleRelease — needs JDK 17+ & Android SDK)
npm test                 # Vitest (local DB via fake-indexeddb)
npm run typecheck
```

See [RELEASE_GUIDE.md](RELEASE_GUIDE.md) for signing/versioning/update
manifests, [ARCHITECTURE.md](ARCHITECTURE.md) for design, and
[SECURITY_PRIVACY.md](SECURITY_PRIVACY.md) for the honest limits of local auth.

## Google Maps (optional)

Without `VITE_GOOGLE_MAPS_API_KEY` the Map screen shows a setup guide while
everything else works. To enable live tiles + reverse geocoding, create a key
restricted to **Maps JavaScript API + Geocoding API** and your HTTP referrers
(see `.env.example`). Keys are browser keys — restriction is the control.
Using the map/geocoder sends those requests to Google; core local features
never do.

## Project layout

```
src/core/        Dexie DB, password crypto, local errors, audit
src/features/    auth (local login + admin), locations, backup services — permission-enforcing
src/pages/       Home, Map, Saved, Notes, Export & Backup, Dashboard, Users, Activity, Profile
src/components/  Map/panels/dialogs/navigation/icons
src/lib/         pure logic: format, geocoding, geolocation, csvExport, pdfExport, savedLocations…
shared/          role/permission contracts (single source of truth)
android/         generated Capacitor project (Gradle CLI)
docs             AGENT.md (AI-agent contract) · ARCHITECTURE.md · SECURITY_PRIVACY.md
                 TESTING_QA.md · RELEASE_GUIDE.md · CHANGELOG.md
```

## Data & privacy in one paragraph

Everything stays on the device: accounts (PBKDF2 hashes only), locations,
notes, audit log. No analytics, no sync, no cloud login. Uninstalling the app
or clearing its data removes the local database — use **Export & Backup** to
keep an encrypted copy. Local accounts cannot resist a rooted/compromised
device; see SECURITY_PRIVACY.md before trusting it with secrets.

## License

No license file is included yet. Add one before distributing the app or assets.
