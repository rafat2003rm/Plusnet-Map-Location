# SECURITY_PRIVACY.md — threat model, update security, data handling

## What protects what (honest summary)

- **Records live only on the device** (app-private Room/SQLite database in
  the native app). Customer names, coordinates, notes, drafts and settings
  never leave the phone except through user-initiated export, share or
  backup actions. There is no account system in the native app.
- **Backups** are the only bulk export of record data. Plain backups are
  just JSON — treat them as sensitive. Password-protected backups use
  PBKDF2-HMAC-SHA256 (210,000 iterations, random salt) + AES-256-GCM;
  prefer them, use a long unique password, and remember losing it means
  losing that backup. Since v3.3.12 NEW encrypted backups require at least
  an 8-character password (the export dialog enforces it); decryption and
  import remain backward-compatible with older backups encrypted with
  shorter passwords. Import is also bounded (v3.3.12): files above a 50 MB
  ceiling are rejected before allocation, and the JSON parser enforces a
  strict nesting-depth limit, so hostile backup files fail cleanly instead
  of exhausting memory or the stack. Legacy v1 web backups may contain old
  password *hashes*; the native import ignores the users section entirely.
  **Backups carry records, PPPoE IDs, coordinates and notes only — local
  gate/pole photos stay in app-private storage and are never embedded in
  backup files** (v3.3.7: the app states this in the Backup section, the
  export confirmation and the import preview).
- **Exports** are generated locally. CSV keeps formula-injection
  neutralisation for text fields; files leave the device only via the
  user's chosen SAF location or share target (FileProvider, per-intent
  URI grants).
- **Input validation** happens at the repository boundary (coordinate
  ranges, (0,0) rejection, name/notes/category/address length caps) on
  every write path including backup import; invalid rows are skipped and
  counted, never silently stored.

## Automatic-update security (the remote surface)

The updater is the only feature that trusts anything off-device, and it is
built to distrust it:

1. **Source pinning.** The manifest is fetched only from
   `https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json`
   over HTTPS with no-cache headers. The APK is downloaded only from the
   *exact* expected URL
   `https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/<tag>/Plusnet-Map-Location-<tag>.apk`
   — the parser rejects any other URL (host, repo, tag or filename drift
   included) before any download starts.
2. **Strict manifest validation.** JSON shape, `schemaVersion == 1`,
   applicationId must equal `com.oneclick.locationfinder`, semver
   versionName, `releaseTag == "v" + latestVersionName`, 64-hex SHA-256,
   sane versionCode ordering, parseable UTC `publishedAt`, and rejection
   of future-dated (>48 h) manifests. Malformed or mismatched manifests
   are rejected whole and never gate or download anything.
3. **Full APK verification before install.** SHA-256 must equal the
   manifest checksum; the archive's package id must match this app; its
   versionCode must be at least the manifest's latest; and its signing
   certificate SHA-256 must equal the *installed* app's certificate.
   Unverified files are deleted and never opened.
4. **User-approved installation only.** The verified APK is handed to
   Android's official system installer. On Android 8+ the user must also
   have allowed installs from this app (`REQUEST_INSTALL_PACKAGES` +
   Settings → "Install unknown apps" guidance). A normal third-party app
   cannot silently install updates on stock Android — "forced" here means
   *normal use stays gated until the user completes the official
   install*, never a bypass of Android installation security.
5. **Nothing personal is sent.** The update check is a single HTTPS GET of
   a public JSON file (generic User-Agent, no body, no cookies, no
   identifiers); the download is a single HTTPS GET of a public APK.
   Standard server logs (IP, User-Agent, requested file) are the only
   trace — the same as any static-file hosting. Customer names,
   coordinates, notes and backup files are never transmitted.
6. **Release pipeline integrity.** The workflow uses only the built-in
   `GITHUB_TOKEN` with `contents: write`, pins third-party actions to
   immutable commit SHAs, runs tests + lint before signing, verifies the
   APK signature/badging/checksum before publishing, deletes the decoded
   keystore from the runner when finished, and updates `version.json`
   only *after* the release asset exists (with a downgrade guard, no
   force-push, and run serialization). Signing secrets are never printed
   or committed; the keystore itself lives only in GitHub secrets and the
   owner's offline backup.

### Signing identity change (debug test builds → production)

Test builds up to v3.1.0 are debug-signed (signer SHA-256
`51:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5`).
The first production release uses a different, stable release key, so
Android refuses an in-place upgrade over the test build — this is an
Android security rule, not an app bug, and the updater's signer check
will (correctly) reject a mismatched-signer APK. The safe one-time
migration is: **export a backup in the old app → uninstall the test
build → install the production APK → import the backup**
(Settings → Import backup, preview first, duplicates skipped). Never
silently delete customer data to "make the upgrade work"; never claim
the two signers are compatible. From the first production release on,
same-signer upgrades install in place with all records intact. Losing
the production keystore permanently ends in-place upgrades — back it up
like a crown jewel (RELEASE_GUIDE.md).

## Data handling & privacy (native app)

- **On-device only:** customers, drafts, notes, addresses, settings and
  the (non-personal) update-manifest cache live on the phone. No
  analytics, telemetry, remote logging, sync or cloud backup by the app.
- **What leaves the device, only when you use the feature online:**
  Esri raster map-tile requests, OpenStreetMap fallback tile requests, and
  OpenFreeMap-hosted font-glyph requests when viewing the keyless map (or
  Google Maps requests only in a build explicitly configured with a Google
  Maps key); Nominatim reverse-geocode requests (coordinates only, ≤1 req/s)
  when you explicitly tap "Find address"; the public manifest/APK GETs
  described above; and — v3.3.13 — a single HTTPS GET of the Google Maps
  short link YOU explicitly paste or share (see below). Fused location uses
  the device's installed Google Play Services provider and does not upload
  customer records through this app.
- **Google Maps link resolution (v3.3.13) sends only the pasted link:** when
  you paste/share a `maps.app.goo.gl` or `goo.gl` link and tap Continue, the
  app resolves it to coordinates over HTTPS with a strict host allowlist
  (exactly `maps.app.goo.gl`, `goo.gl`, `google.com`, `www.google.com`,
  `maps.google.com`, `m.google.com`), enforced on the initial URL and every
  redirect hop before connecting (SSRF hardening: no other host, scheme,
  userinfo, port, lookalike or trailing-dot domain is ever contacted). Max
  5 hops, 5 s timeouts, a generic User-Agent, and at most a 64 KB body read.
  No customer name, coordinate, note, backup or device identifier is ever
  transmitted — the only payload is the link text you chose to share, and
  only Google's own servers receive it. Direct coordinate parses (raw
  `lat, lng`, full Maps URLs, DMS) and every other feature work with the
  network completely disabled.
- **Team-sync imports (v3.3.13) stay on-device:** backup and CSV imports are
  read locally through the system file picker (SAF, 50 MB capped) and merged
  into the local Room database by `CustomerMergePolicy` — importing a
  teammate's spreadsheet never uploads anything and never sends your records
  anywhere; sharing data between phones remains a manual, user-initiated
  file transfer (the phone is still the server).
- **Core features never require those requests:** GPS capture (device
  hardware), saving/searching, distance sorting, photo processing,
  PDF/CSV/KML and backup/restore are fully local.
  When tiles/geocoding are unavailable the app says so and keeps working —
  no fake map or address data is ever shown or stored.
- **Foreground-only location:** fine/coarse location is requested for
  capture/recenter. Optional pre-warm runs only on Home/Map while resumed;
  there is no background location permission, foreground service, or
  background tracking.
- **Permissions (least privilege):** fine/coarse location (foreground,
  requested at capture time only; no background location, no foreground
  service), INTERNET/ACCESS_NETWORK_STATE/ACCESS_WIFI_STATE (tiles,
  Wi-Fi scan-status checks + updates), and `REQUEST_INSTALL_PACKAGES`
  (verified updates via the system installer, user-approved; see above).
  Storage permissions are not used — saves use the system file picker (SAF)
  and cache shares use FileProvider.
- **Retention:** records persist across restarts and same-signer signed
  updates. Uninstall/clear-data deletes the local database — export a
  backup if that matters to you.

## Hard limits (read this)

1. Anyone who controls the device (unlocked phone, rooted device,
   forensic storage image, shared-device access) can read the local
   database. The Room database is not encrypted at rest beyond Android's
   per-app sandbox and device encryption (where enabled); the encrypted
   *backup file* is the protected transport/storage option.
2. There is no password recovery from the vendor for backup passwords,
   and no cloud account to recover records from — by design.
3. Esri, OpenStreetMap, and the font-glyph service are free public services
   without an SLA. Tiles may be slow or unavailable; the app's offline
   features and records do not depend on them.
4. Update security depends on the release key staying secret and backed
   up, and on `version.json` being served from the official repository.
   A compromised GitHub account or leaked keystore would undermine the
   channel — which is why secrets never enter Git, logs or URLs, and why
   the workflow token is short-lived and minimally scoped.

## Legacy web app note

The v2 PWA/WebView app (repo root `src/`) keeps its own model: IndexedDB
storage, PBKDF2-hashed local accounts, role enforcement in services, and
no runtime server. Its limits (local auth vs. a hostile device, backup
files containing password hashes) are unchanged; the native app is the
product surface and the stricter reference above applies to it. Do not
mix the two trust models.

## Reporting

Found a security issue? Do not post exploits publicly against installed
copies with real customer data. Preserve the affected version, and report
privately to the project maintainer with reproduction steps, affected
version/build, and whether user data was exposed. Documented limitations
above (e.g. "rooted device can read the DB") are not bugs.
