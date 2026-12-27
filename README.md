# Plusweb Location

By **Plusweb Solution Ltd.** · Founder: **Rafat**.

A lightweight, privacy-first **customer location manager** for Android.
One tap captures the phone's real GPS position, the coordinate is saved
instantly, you add the required PPPoE / Customer ID (the customer name is
optional), and at day's end everything exports to a polished **PDF/CSV/KML**
report or an optional encrypted **backup**.
The default embedded map uses keyless OpenStreetMap Street plus Esri
Street/Satellite/Dark layers via a native 2D osmdroid Canvas engine — no API key
or billing, no GPU/OpenGL heat, with a persistent on-device tile cache.

> **The phone is the server.** There is no backend, cloud database,
> account system or telemetry. Users' records, notes and settings live in
> the on-device Room database and every essential feature works
> **offline**: GPS capture, saving, search, distance sorting, PDF/CSV/KML and
> backup/restore.
> Map tiles need the internet (via free Esri/OSM services) and
> degrade gracefully without it — coordinates are never faked.

- **Repository:** <https://github.com/rafat2003rm/Plusnet-Map-Location> (`main`)
- **Releases:** <https://github.com/rafat2003rm/Plusnet-Map-Location/releases>
- **Package:** `com.oneclick.locationfinder` · min Android 7.0 (API 24) · ARM (`arm64-v8a`, `armeabi-v7a`)

## Features

- **One-tap GPS capture with foreground hot-lock pinpoint (v3.3.10)** —
  while the app is open on Home/Map, a continuous **foreground** GPS engine
  (fused high-accuracy + hardware GPS + live satellite telemetry) keeps a
  rolling pinpoint buffer locked onto ±3–6 m accuracy *before* you tap
  Capture — and **100% of GPS/GNSS listeners shut down the instant the app
  is backgrounded, minimized or closed**: zero background GPS, ever. Tapping
  **Capture Location** persists the weighted pinpoint coordinate directly
  (<0.2 s when already locked — no map, no animation) or, while still
  warming, shows a calm non-animated locking card (`±13 m → ±6.2 m`) that
  locks within ~5 s on the best available fix — there is no "No GPS fix
  found" dead-end while any valid fix exists (only denied permission /
  Location OFF show a prompt). The coordinate is written to the local
  database *before* the PPPoE Naming & Review Sheet opens (draft-first,
  `fused_gps`), so dismissing the sheet, a crash or a restart can never lose
  a capture. Inside the sheet the draft keeps tightening silently for up to
  12 s (strictly better fixes only; stops on Save, close, manual pin
  adjust, pause, ≤5.5 m, or the cap) with unified tiers — ≤8 m High
  precision, 8.1–15 m Fair accuracy, >15 m Indoor drift with a dynamic
  Satellite Roof-Snap highlight — and a prominent **Review / Adjust Pin on
  Map** button so you open the map only to verify or fine-tune the pin.
  Saved/Export and background run zero continuous GPS/GNSS listeners (only
  a throttled last-known fix on resume) plus a gentle Map-only low-power
  blue-dot listener. The optional Pre-warm switch (default off) is Map-only.
- **Saved customers & ISP field details** — required PPPoE / Customer ID with
  an optional customer name, optional phone (tap to dial, long-press to
  copy), Floor/Flat/Landmark, TJ
  Box/Splitter/Pole, notes (Bangla + English), category, address, GPS
  accuracy, and optional private gate/pole photo. Search covers every text
  field; newest/oldest/nearest sort, date filters, duplicate guard, and
  immutable coordinates remain intact. Offline Haversine badges show the
  distance from the latest foreground fix.
- **Indoor precision** — a non-blocking Wi-Fi hint links to Android scan
  settings and appears only when Wi-Fi is genuinely switched off (Android's
  scan-throttle flag is deliberately ignored, because it reads "limited" on
  virtually every normal phone), while weak accuracy/C/N0 automatically
  offers a one-tap Satellite Roof View crosshair for approximately 1–2 m
  placement.
- **Permanent embedded map — crisp, zero-animation (v3.3.10)** — every
  saved customer is a marker from the same database, with a high-contrast
  Street / Raster Street / Dark Street / **Satellite Hybrid (Esri World
  Imagery Clarity — the sharper official Esri endpoint)** layer switcher,
  native clustering for hundreds of pins, "© Esri · © OpenStreetMap
  contributors" attribution, camera moves that snap instantly (no blurry
  flying-raster fly-ins) clamped strictly to each source's native sharp
  zoom (no stretched satellite blocks), a crisp 17.2 default detail zoom,
  offline-degraded list fallback, the green my-location FAB (fused-first
  single-shot lookup that works indoors), hidden osmdroid zoom buttons so
  nothing overlaps the attribution pill, and one-tap navigation into any installed
  maps app (`geo:` intents). Optional explicit-tap address lookup
  (Nominatim, coordinates only). Home also shows a compact last-7-days
  capture activity chart.
- **Exports** — landscape PDF (embedded Bengali font, page numbers,
  multi-page), Excel-ready CSV (UTF-8 BOM, formula-injection guard), and
  Google Earth KML with ISP identity and coordinates, generated entirely
  on-device and saved/shared from the phone.
- **Backup & restore** — plain or password-encrypted (PBKDF2/AES-GCM)
  backup files with validated preview and non-destructive merge import,
  including legacy v2 web-app backups.
- **Add by Google Maps link or coordinates (v3.3.13)** — paste any Google
  Maps link (`maps.app.goo.gl`, `goo.gl`, full `google.com/maps` URLs), a raw
  `23.4670, 91.1657` pair, or a whole WhatsApp message into **Paste Link /
  Coords** and get an instant validated preview; short links resolve safely
  (HTTPS-only, Google-host allowlist) and **Continue to Save** drops the
  pinpoint straight into the PPPoE sheet. **Share a location from WhatsApp or
  Google Maps** to open the same sheet pre-filled. Manually placed points are
  never moved by GPS refinement.
- **Zero-server team sync (v3.3.13)** — import a teammate's backup or an ISP
  `.csv` spreadsheet (Settings → Team Sync). The pure **Smart Merge** matches
  on the normalized PPPoE ID (so `PNCM059` and `pncm-059` are one customer,
  never duplicated), fills only blank fields, prefers newer records on
  conflicts, and protects local photos + finalized coordinates — all in one
  transaction, entirely on-device.
- **Automatic updates** — the app checks `version.json` on GitHub and, for
  mandatory releases, blocks normal use until the verified signed update
  is installed through Android's official installer (see below). A
  battery-safe 6-hour WorkManager check posts one Android system
  notification per new release when notification permission is granted.
- **Mobile UI** — Home · Map · Saved · Export (+ Settings/About),
  English-default on fresh installs with an instant বাংলা/English toggle,
  System-default theme (follows the
  device Light/Dark setting; Light/Dark manual overrides in Settings),
  self-hosted fonts, reduced-motion aware. The legacy v2 web/PWA app remains in the
  repo root (`src/`, Capacitor `android/`) as reference only.

## Automatic updates & releases

Releases follow a **two-stage, approval-gated process** (see AGENT.md):
Stage 1 prepares a local Testing APK in `Testing-APK/`; nothing is published.
Only after the owner tests it and replies `Approve and publish version X.Y.Z`
does Stage 2 publish — via `scripts/publish-approved-release.ps1`, a semver
tag, and GitHub Actions (tests + lint first, APK signed with the stable
production key, and only after the GitHub Release asset exists does the
workflow update [`version.json`](version.json) on `main` using
[`release-policy.json`](release-policy.json) (v3.3.8 is optional:
  `forceUpdate: false`, `minimumSupportedVersionCode: 12`; future mandatory
releases change that policy deliberately).

The in-app updater:

1. Fetches and strictly validates `version.json` (application id, versions,
   trusted GitHub download URL, SHA-256) over HTTPS — no personal data is
   ever sent.
2. **Mandatory** (`forceUpdate` and installed below the minimum): the
   normal UI is replaced by a non-dismissable update gate (new/current
   version, release notes, download progress, retry, offline messaging).
3. Downloads with progress, then verifies SHA-256, package id, versionCode
   and signing certificate. Only a fully verified APK reaches Android's
   installer — and the user always confirms there. Nothing installs
   silently (stock Android does not allow that, by design).
4. **Optional** updates appear as a skippable bottom sheet and can be skipped
   for exactly that version. Both surfaces render a structured bullet
   changelog, a `vCurrent → vNew` pill, byte-level download progress, and a
   subtle non-sensitive diagnostic (exception class / HTTP status) on failure.
5. Failure states are kept distinct (no internet vs update server
   unavailable vs update info not yet published vs invalid update info),
   and the initial placeholder manifest simply reports "up to date" —
   a connected phone no longer sees a misleading "no internet" error.

> ⚠️ **First production release / signing migration:** test builds up to
> v3.1.0 were signed with the Android *Debug* certificate. The first
> production-signed release (v3.2.0) therefore **cannot** install over a
> v3.1.0 test build. Export a backup in the old app first
> (Settings → Export backup), uninstall the test build, install the new
> APK, then import the backup (Settings → Import backup). After that
> one-time migration, all future production updates install in place with
> every record intact. Details: [RELEASE_GUIDE.md](RELEASE_GUIDE.md).

## Build locally

Prereqs: JDK 17 + Android SDK 34 (this PC keeps them under
`D:\android-toolchain`, see `native-app/build.ps1`).

```powershell
cd native-app
.\build.ps1                      # unit tests + debug APK
.\build.ps1 testDebugUnitTest    # JVM unit tests
.\build.ps1 lintRelease assembleRelease
```

Outputs: `native-app/app/build/outputs/apk/debug/app-debug.apk` and
`.../release/app-release.apk` (signed only when the release signing
environment variables are set; unsigned locally otherwise). CI produces
the signed public APK from a tag push — see
[RELEASE_GUIDE.md](RELEASE_GUIDE.md). An optional `GOOGLE_MAPS_API_KEY`
may be supplied through the environment or ignored `local.properties`;
without it the keyless MapLibre engine is used.

Legacy web app (reference only): `npm install && npm run dev` (Node 22).

## Documentation

- [AGENT.md](AGENT.md) — agent/developer contract incl. the **Two-Stage
  Approval-Gated Release Protocol** (the phrases that trigger each stage)
- [RELEASE_GUIDE.md](RELEASE_GUIDE.md) — signing, secrets, tags, workflow,
  `version.json`, rollback limits, signing migration
- [ARCHITECTURE.md](ARCHITECTURE.md) · [SECURITY_PRIVACY.md](SECURITY_PRIVACY.md)
  · [TESTING_QA.md](TESTING_QA.md) · [CHANGELOG.md](CHANGELOG.md)

## Data & privacy in one paragraph

Everything stays on the device: customer records, notes, drafts, private
gate/pole photos, and settings in app-private storage. No analytics, no sync, no cloud
login; the update check sends nothing personal (it only reads a public
JSON file and, when updating, downloads the public APK). Uninstalling the
app or clearing its data removes the local database — use
**Settings → Export backup** to keep an (optionally encrypted) copy.
Local storage cannot resist a rooted/compromised device; see
SECURITY_PRIVACY.md before trusting it with secrets.

## License

No license file is included yet. Add one before distributing the app or assets.
