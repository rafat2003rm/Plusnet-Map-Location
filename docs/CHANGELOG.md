# Changelog

> Mirror note: canonical changelog is [`../CHANGELOG.md`](../CHANGELOG.md).
> Current native line: v3.2.4 (versionCode 8) — see the root changelog's
> `## [3.2.4]` section for the new logo, phone numbers + Room v2 migration,
> long-press copy, map layer upgrade with clustering, the 7-day activity
> chart and Play Protect hardening. The 3.2.0/3.1.0/3.0.0
> entries below are kept as history (Google Maps/Fused era, since
> superseded); do not treat them as current behaviour.

## 3.2.0 — 2026-12-16 (release system + in-app updates)

- In-app automatic update system (`core/update/`): strict `version.json`
  validation, mandatory/optional policy, HTTPS download with progress,
  SHA-256/package/version/signer verification, official-installer handoff.
- GitHub Actions signed-release workflow (`.github/workflows/release-apk.yml`)
  + root `version.json` + release tooling scripts; README/root docs
  consolidated. First production release requires the one-time
  debug→production signing migration (backup → uninstall → install →
  import) — see `../RELEASE_GUIDE.md`. Full entry: `../CHANGELOG.md`.

## 3.1.0 — 2026-12-16 (Plusnet rebrand + OSM map)

- Rebranded to Plusnet Map Location (package id + Room DB unchanged, so
  same-signer test builds upgraded in place); Google Maps removed —
  embedded OpenStreetMap via MapLibre/OpenFreeMap (no key), platform
  LocationManager GPS (no Play Services), geo-intent navigation, About/
  licenses screen, optional explicit-tap Nominatim lookup.
  Debug-signed test APK: `../Testing-APK/` (signer SHA-256
  `51:18:0C:11:…:EE:B5`).

## 3.0.0 — 2026-12-16 (native rebuild)

**Complete native Android rewrite** (Kotlin + Jetpack Compose + Material 3,
Room/SQLite). The Capacitor/WebView interface is retired as the product UI;
the legacy web code remains in the repo root as reference and its v1 backup
format is importable by v3.

### Added

- **One-tap GPS capture** — Fused high-accuracy provider with platform
  `LocationManager` fallback (works without Google Play Services, Maps key
  or network). Fast path reuses fresh accurate fixes; 20 s budget; live
  best-accuracy readout; low-accuracy fixes require explicit confirmation.
- **Draft-first durability** — coordinates are written to Room the instant a
  valid fix arrives, before the customer-name sheet opens. Dismissing the
  sheet, crashes and restarts never lose a capture; pending drafts show an
  “Add Customer Name” action.
- Customer management: add/edit (name, notes, category, address), confirmed
  delete, search (name/notes/category/address/coordinates), newest/oldest
  sort, All/Today/7-day/custom date filters, copy coordinates.
- **Permanent map markers** — native Google Maps SDK (when an API key is
  built in) fed directly from Room, surviving restarts; marker tap opens
  details + navigation. Without a key: honest setup notice + marker list.
- Direct navigation: turn-by-turn (`google.navigation:`) and
  “Open in Google Maps” (`geo:`/https fallback) — no manual copying.
- **One-click exports**: native PDF (landscape A4, paginated, wrapped
  Bangla/English text, page numbers) and Excel-ready CSV (UTF-8 BOM,
  formula-injection guard) for All/Today/7-day/custom ranges with count
  preview; SAF save + FileProvider share.
- Local backup/restore (JSON v3, optional PBKDF2/AES-256-GCM encryption)
  with validated preview and duplicate-skipping merge; **legacy v2 backup
  import** for migration.
- Bangla-first UI (English toggle), light/dark/system themes, edge-to-edge
  Material 3 design with bottom navigation.
- JVM unit-test suite (CSV, validation, best-fix selection,
  repository/draft guarantees with fake DAO, backup/MiniJson incl. legacy
  format).

### Removed (vs v2.0.0 web app concepts)

- Super Admin / Admin / User roles, registration, server-style sessions,
  dashboards and multi-user management — each install is single-owner,
  local-first, no backend.

### Migration

Install v3.0.0 over v2.0.0 (same package id + debug signer for test builds;
versionCode 2 > 1). Export a backup from the old app first, then
Settings → Import backup in v3. IndexedDB data itself is not readable by
the native app; the backup file is the supported bridge. See
`docs/DATA_MODEL.md` and `docs/RELEASE_GUIDE.md`.

---

## 2.0.0 (legacy web/Capacitor release, reference)

Offline-first PWA + Capacitor APK (`com.oneclick.locationfinder`,
versionCode 1) with IndexedDB storage, JS Google Maps, local multi-account
auth, PDF/CSV export and encrypted backups. Superseded by the native
rewrite above; kept in-tree for backup-format compatibility.
