# Security & Privacy — Plusnet Map Location (native)

> Mirror note: canonical policy is [`../SECURITY_PRIVACY.md`](../SECURITY_PRIVACY.md)
> (incl. the full automatic-update threat model). Key native facts below are
> kept in sync; the v3.0-era Google Maps API-key section was removed in
> v3.1+ (MapLibre/OSM, no key).

## Privacy model (by design, not by policy)

- **Local-first, single-owner.** There is no account, registration, login,
  role system or server. Each installation's data belongs to the device
  owner and never leaves the phone except through user-initiated export,
  share, backup or “Open in Google Maps” actions.
- **No network uploads.** The app contains no analytics/telemetry SDKs and
  no app-backend calls. Network use is exactly: OpenFreeMap/OSM tiles
  (MapLibre, no key) when viewing the map, the explicit-tap Nominatim
  lookup (coordinates only), the external maps app on navigation, and the
  update channel (public `version.json` + signed APK GETs — no personal
  data is ever sent). GPS capture, database CRUD, PDF/CSV and backup work
  fully offline.
- **No tracking.** Location is requested when the user taps Capture
  Location or Locate-me. Foreground pre-warm may run only on Home/Map while
  the activity is resumed. There is no background location permission, no
  foreground service, and no continuous background tracking. All updates are
  unregistered on pause, completion or cancellation.

## Permissions

| Permission | Why | Notes |
|---|---|---|
| `ACCESS_FINE_LOCATION` | High-accuracy GPS capture | Foreground only, requested at capture time |
| `ACCESS_COARSE_LOCATION` | Android 12+ approximate fallback | Warning shown; accuracy may be low |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Map tiles, address lookup, updates | Not needed for capture/exports |
| `REQUEST_INSTALL_PACKAGES` | Verified updates via the system installer | User must also allow installs from this app (Android 8+); never silent |

Denied permission → explanatory dialog with a shortcut to system Settings.
GPS off → dialog shortcut to Location Settings. Nothing is fabricated.

## Data protection

- Records live in the app-private Room database (sandboxed per-app
  storage; included in Android Auto Backup when `allowBackup=true`).
- **Backups:** plain JSON by default — treat backup files as sensitive
  (they contain customer names, notes and coordinates). Password-protected
  backups use PBKDF2-HMAC-SHA256 (210 000 iterations, per-file random salt)
  with AES-256-GCM authenticated encryption; a wrong password fails loudly.
  Legacy v1 backups may contain password hashes of old accounts — v3
  ignores the `users` section on import and stores none of it.
- **Exports:** PDF/CSV are generated locally and leave the device only via
  the user's chosen save location (SAF) or share target. CSV export keeps
  formula-injection neutralisation for text fields.
- **Sharing:** export files are shared from `cacheDir/exports` through a
  FileProvider with per-intent URI grants; no world-readable paths.

## Updates & release signing

- The default map needs no Maps API key: tiles are OpenStreetMap via
  OpenFreeMap/MapLibre (no key, no billing). An optional native Google Maps
  key may be supplied outside Git and is never committed; Google Cloud key
  restrictions remain the operator's responsibility.
- Test builds are signed with the standard Android Debug certificate
  (v3.1.0 signer SHA-256 `51:18:0C:11:…:EE:B5` — full value in
  `../RELEASE_GUIDE.md`), so same-signer test upgrades verify.
- Public releases are signed in CI with the stable production keystore
  held only as GitHub Actions secrets (+ owner offline backup); the
  keystore/passwords are never committed or logged. The in-app updater
  verifies checksum, package, versionCode and signer before offering
  Android's installer. Changing signing identity breaks in-place
  upgrades — the debug→production migration (backup → uninstall →
  install → import) is documented in `../RELEASE_GUIDE.md`. Never
  silently delete customer data to force an upgrade.

## Honest limits

- Local storage cannot resist a rooted device, physical access to an
  unlocked phone, or malware with storage access. An optional future
  biometric/PIN lock would be a convenience privacy feature only.
- The Room database itself is not encrypted at rest beyond Android's
  per-app sandbox + device encryption (where enabled). Password-protected
  *backup files* are the encrypted transport/storage option.
- OpenFreeMap/OSM tiles are **not** available offline and the app never
  claims otherwise; embedded-map absence degrades to a notice + list.
  OpenFreeMap has no SLA.
- There is no cloud sync: records exist on one phone unless the user
  exports/shares a backup. That is the product requirement, not a bug.
