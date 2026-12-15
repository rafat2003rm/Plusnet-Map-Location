# SECURITY_PRIVACY.md — threat model, local-security limits, data handling

## What protects what (honest summary)

- **Accounts & passwords live only on the device** (IndexedDB). Passwords are
  stored as PBKDF2-HMAC-SHA256 hashes (210,000 iterations, unique 128-bit salt;
  bcryptjs fallback where Web Crypto is unavailable). Plaintext passwords,
  password hashes and session secrets are never logged.
- **Sessions** are random IDs in IndexedDB; only the current session ID is in
  `localStorage`. Idle sessions auto-lock (30 min standard, 24 h remembered);
  absolute caps 8 h / 7 d. Password changes/resets and deactivation revoke
  other sessions.
- **Brute force**: per-account lockout after 5 failures for 15 minutes;
  generic `Invalid username or password.` for unknown users, wrong passwords
  and disabled accounts alike.
- **Backups** are the only export of account material. A backup containing
  users includes password *hashes* (never plaintext) — the UI warns about this
  and encrypted backups (AES-GCM-256 + PBKDF2) are recommended. Treat backup
  files like password vaults: anyone holding the file + password can restore
  the accounts on any device.
- **Permissions are enforced in services**, not just hidden in the UI
  (`src/features/**` reloads the actor from the DB). Cross-user reads need
  `locations.view_all`; cross-user edits need Super Admin; exports are
  audit-logged locally.

## Hard limits of local authentication (read this)

Accounts exist **only on that device**. There is no server looking after them,
and that has consequences:

1. Anyone who controls the device (unlocked phone, rooted device, forensic
   image of storage, shared-device access) can read the local database —
   including hashes to crack offline and all saved locations/notes. Local
   auth protects against *casual* access by others using the same install,
   not against a hostile device owner or malware with storage access.
2. There is no password recovery from the vendor: forget the Super Admin
   password and (without a backup containing that account) the device's
   accounts cannot be recovered — by design, since there is no cloud.
3. `mustChangePassword` gating, lockouts and role checks run in client code +
   local DB; a modified app binary could bypass UI gates. Services still
   enforce the model for the *unmodified* app, which is the supported
   configuration.
4. Backup encryption uses a user-chosen password with PBKDF2 (210k) +
   AES-GCM. A weak backup password can be brute-forced offline from a stolen
   backup file. Use a long, unique password. Losing it = losing the backup.
5. IndexedDB is *not* encrypted at rest by this app. Android file-based
   encryption / device lock screen encryption remain your protection there.

## Data handling & privacy

- **On-device only**: users, sessions, locations (coordinates, addresses,
  notes), audit entries and settings stay in IndexedDB on the phone. No
  analytics, no telemetry, no remote logging, no sync, no cloud backup by the
  app. Audit entries contain actions/titles, never passwords or hashes.
- **What leaves the device, only when you use the feature online**:
  - Google Maps tiles and the Geocoding API receive map/coordinate requests
    from your device (Google's privacy policy applies to those requests).
  - Downloading app updates / PWA assets from the static host you installed
    from (standard web-server logs: IP, user agent, requested files).
- **Core features never require those requests**: login, GPS capture (device
  hardware), saving/searching notes, PDF/CSV generation and backup/restore
  are fully local. The offline pill on the Map screen states when tiles are
  unavailable; no fake map/address data is ever shown.
- **Google Maps API key**: supplied via `VITE_GOOGLE_MAPS_API_KEY` at build
  time (or pasted per-session into the setup card → `sessionStorage` only).
  Restrict it (HTTP referrers + Maps JS & Geocoding APIs only). A browser/
  WebView key is public by nature — restriction, not secrecy, is the control.
  Never commit real keys or signing keystores (git-ignored).
- **CSV safety**: all user text fields are neutralised against spreadsheet
  formula injection (`'=`/`+`/`-`/`@` prefixes after optional whitespace);
  coordinates/dates remain numeric. UTF-8 BOM keeps Bangla correct in Excel.
- **Imports**: backup files are validated (app marker, version ≤ supported,
  row shapes) and previewed before merge; restore never deletes existing
  rows by default. Malformed files are rejected with an explanation.
- **Retention**: data persists across restarts and signed APK updates (same
  `applicationId` + signing key). Uninstalling the app or clearing its data
  deletes the local database — export a backup if that matters to you.

## Roles & sensitive actions

`SUPER_ADMIN` holds every permission locally, including user management and
reading all device-local records. `ADMIN` gets only explicitly assigned,
non-protected permissions and can never promote themselves. `USER` sees only
their own records. The last active Super Admin cannot be demoted, deactivated
or deleted. All security-relevant actions are written to the local audit log
(viewable by `audit.view` holders) — the log itself is device-local.

## Reporting

Found a security issue? Do not post exploits publicly against installed
copies with real user data. Preserve a copy of the affected version, and
report privately to the project maintainer with reproduction steps, affected
version/build, and whether user data was exposed. Local-only issues (e.g.
"rooted device can read DB") are documented limitations above, not bugs.
