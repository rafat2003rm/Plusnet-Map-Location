# Plusweb Location v3.2.10 — Test APK (current candidate)

**File:** `Plusweb-Location-v3.2.10-debug.apk`
**Package:** `com.oneclick.locationfinder` · **versionCode 14** · **versionName 3.2.10**
**SHA-256:** `fbcf99e972b6cb31bf2c18a5baa44275bdfd0a88a65a95292ef4f0dd354e1b4d`
(see also `SHA256.txt` and `TESTING-REPORT-v3.2.10.md`)
**Size:** 34,850,425 bytes (33.24 MiB)
**Built:** 2026-12-17 01:30:04 (Stage 1, debug-signed)
**Signed with:** the Android Debug certificate (same signer as v3.2.7),
so it installs in place over previous debug test builds keeping every saved
record (Room schema stays v2). It is a **Stage-1 testing build only** and is
not attached to a GitHub Release. It cannot install over the production-signed
v3.2.8 (different signer); on a device that already has production v3.2.8,
use the production v3.2.10 APK from the GitHub Release after Stage 2, or
follow the backup/uninstall/reinstall/import migration documented in
`RELEASE_GUIDE.md`.

What's new in v3.2.10 (clean retry of the v3.2.9 feature set): optional
Raster Street basemap (CARTO Positron raster + label-only tiles) selectable
in the Layers switcher and Satellite Pin-Adjust; a lightweight core-only
Material Layers vector icon (no `material-icons-extended`); a converged GPS
averager with bounded median-trimming `while` loop; the optional dual update
policy (`forceUpdate: false`, `minimumSupportedVersionCode: 12`);
`runCatching` hardening for geo/dial/URL/clipboard/FileProvider/
PackageInstaller with bilingual fallback toasts; post-dispose MapView guards
and correct `onLowMemory()`/`onDestroy()` ordering; new
raster/averager/policy unit tests. The release-workflow YAML indentation
error that failed the v3.2.9 CI run is fixed. Full details:
`CHANGELOG.md` [3.2.10] and `Testing-APK/TESTING-REPORT-v3.2.10.md`.

The v3.2.9 feature candidate was built locally (debug APK
`Plusweb-Location-v3.2.9-debug.apk`, SHA-256
`fddea06481ec1672957803d55987dab2e2f1e90613756d158bc3cb7f5e263848`,
34,850,417 bytes), but its tag was pushed and CI failed before publishing
because of the workflow YAML indentation error. v3.2.9 is not live and its
tag is never reused; v3.2.10 uses the fixed workflow and a new tag.

Suggested device checks for this build: open Map → Layers → Raster Street
(roads/labels/attribution), switch back to Street/Satellite/Dark and confirm
persistence; open Satellite Pin-Adjust and select Raster Street, confirm the
pin still adjusts and finalize keeps coordinates; capture outdoors and
compare the precision indicator/convergence behavior; Settings → App update
with a test manifest (expect the optional skippable sheet for v3.2.10, not a
mandatory gate); test an external intent fallback (e.g. no maps app) and
confirm the bilingual toast; background/resume the Map/Pin-Adjust screens to
confirm no crashes or stale callbacks. Install over v3.2.7 test build and
confirm records intact; if production v3.2.8 is installed, use the production
v3.2.10 release path or the documented migration.

---

# Plusweb Location v3.2.8 — Test APK (previous candidate)

**File:** `Plusweb-Location-v3.2.8-debug.apk` (see `SHA256.txt` and
`TESTING-REPORT-v3.2.8.md` for size/hash)
**Package:** `com.oneclick.locationfinder` · **versionCode 12** · **versionName 3.2.8**
**SHA-256:** see `SHA256.txt` and `TESTING-REPORT-v3.2.8.md` in this folder.

---

# Plusweb Location v3.2.7 — Test APK (previous candidate)

**File:** `Plusweb-Location-v3.2.7-debug.apk` (34,019,473 bytes)
**Package:** `com.oneclick.locationfinder` · **versionCode 11** · **versionName 3.2.7**
**SHA-256:** `00d2b0d99e2a1f7dc4b542af852e93b324e571e41a6f3ec655048766f1ce7f6d`
(see also `SHA256.txt` and `TESTING-REPORT-v3.2.7.md` in this folder)
**Signed with:** the Android Debug certificate (same signer as v3.2.4/v3.2.3 test
APKs), so it installs in place over them keeping every saved record
(Room schema stays v2; `gpsSource` string values are new labels only).
v3.2.4 (`versionCode 8`) stopped safely in CI at the signing-secrets
check and was never published; v3.2.5 (`versionCode 9`) then passed the
secrets check but its CI stopped at `./gradlew` exit 126 (committed
without the executable bit); v3.2.6 (`versionCode 10`) fixed that but its
CI exposed a `.gitignore` rule that had kept `core/data/` sources out of
git — all never published. v3.2.7 (this build) carries both root-cause
fixes (verified on a fresh-checkout simulation) and is the first public
production release once its workflow completes.

What's new in v3.2.5: Offline Precision GNSS Engine — hardware-GPS-only
auto-lock averaging 5–7 fresh fixes (inverse-variance weighted) after
cold-start/stale/jump filtering with a ≥6-satellite gate, foreground-only
Fast GPS Pre-warm (Settings toggle, default ON), live precision meter in
the capture dialog (satellite pill, accuracy bands, refining progress,
"Use current fix now" escape), network locations only as an explicit
approximate fallback, and Satellite Pin-Adjust on the naming sheet
(full-screen Satellite Hybrid picker; drafts only — finalized records'
coordinates stay immutable). Carries all v3.2.4 upgrades: new logo +
adaptive icons, phone numbers + one-tap dialer + long-press copy,
CARTO/Esri map layers + clustering, 7-day Canvas chart, Play Protect
hardening. Full details: `CHANGELOG.md` [3.2.5] and
`Testing-APK/TESTING-REPORT-v3.2.5.md`.

Suggested device checks for this build: outdoor capture (watch the
precision meter reach Excellent/Good, satellites ≥6 used, refining bar
fills, ending source "GPS (precision averaged)"); indoor capture (weak
band → step outside, or Use current fix now / approximate fallback with
its exact radius shown); Pin-Adjust onto the exact roof/gate in Satellite
view, cancel leaves coordinates untouched, finalized customer edit never
moves the pin; pre-warm toggle off/on + app background/foreground;
install-over-v3.2.4-test-build records intact; phone dial/copy, map
layers/clustering/search, 7-day chart, PDF/CSV/backup spot checks.

---

# Plusweb Location v3.2.2 — Test APK (previous candidate)

**File:** `Plusweb-Location-v3.2.2-debug.apk` (33,635,839 bytes, ~32.1 MiB)
**Package:** `com.oneclick.locationfinder` · **versionCode 6** · **versionName 3.2.2**
**SHA-256:** `e5fc5c44c6d03e6c3f461323db4462038f3a270ea1aff7b8f1ca746bfb784738`
(see also `SHA256.txt` and `TESTING-REPORT-v3.2.2.md` in this folder)
**Signed with:** the Android Debug certificate (same signer as v3.2.1 test
APK), so it installs in place over v3.2.1 keeping every saved record.
This is a **Stage-1 testing build only** — nothing has been published,
tagged, or pushed, and `version.json` was not modified.
Install, test on a real device, then reply exactly:
`Approve and publish version 3.2.2` to authorize the production release.

What's new in v3.2.2: fix for the misleading auto-update "no internet
connection" error (offline / server-unavailable / not-yet-published /
invalid-manifest are now distinct states; the initial placeholder
manifest cleanly reports up-to-date and can never download or gate —
real update security checks unchanged); System-default theme with a
Material 3 segmented System/Light/Dark selector in Settings and matching
status/navigation-bar contrast; and a full UI alignment/polish pass
within the existing emerald palette (grouped Settings cards without the
duplicate version line, shared card surfaces, Bangla-safe typography,
form-sheet/mandatory-gate/map-sheet inset fixes). Full details:
`CHANGELOG.md` [3.2.2] and `Testing-APK/TESTING-REPORT-v3.2.2.md`.

Suggested device checks for this build: Settings → App update on Wi-Fi
(expect up-to-date, not a network error) and in airplane mode (expect
the genuine offline message); theme System/Light/Dark; one normal
capture → name → map → export → backup pass; narrow-screen / large-font
spot checks on Home, Saved, Settings, and the capture/edit sheets.

---

# Plusweb Location v3.2.1 — Test APK

**File:** `Plusweb-Location-v3.2.1-debug.apk` (33,627,651 bytes, ~32.1 MiB)
**Package:** `com.oneclick.locationfinder` · **versionCode 5** · **versionName 3.2.1**
**SHA-256:** see `SHA256.txt` in this folder and `TESTING-REPORT-v3.2.1.md`.
**Signed with:** the Android Debug certificate (same signer as v3.1.0 test
APK), so it installs in place over v3.1.0 keeping every saved record.
This is a **Stage-1 testing build only** — nothing has been published.
Install, test on a real device, then reply exactly:
`Approve and publish version 3.2.1` to authorize the production release.

What's new in v3.2.1: Plusweb Location rebrand (Plusweb Solution Ltd.,
Founder Rafat), Home + Map offline customer search, redesigned map
(floating search, GPS pill, highlighted selected pin, bottom-sheet
details), navigation transitions with reduced-motion support, Saved-screen
clipping fixes for narrow screens, redesigned Export (totals, preview,
progress), professional English About page, LIKE-escaping and
form-state bug fixes. Full details: `CHANGELOG.md` [3.2.1] and
`Testing-APK/TESTING-REPORT-v3.2.1.md`.

---

# Plusnet Map Location v3.1.0 — Test APK

**File:** `Plusnet-Map-Location-v3.1.0-debug.apk` (33,521,020 bytes, ~32.0 MiB)
**Package:** `com.oneclick.locationfinder` · **versionCode 3** · **versionName 3.1.0**
**minSdk 24 (Android 7.0+)** · targetSdk 34 · native ABIs: `arm64-v8a`, `armeabi-v7a`
**SHA-256:** see `SHA256.txt` in this folder.
**Signed with:** the same Android Debug certificate as the v3.0.0 test APK
(signer SHA-256 `51:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5`),
so it installs as an in-place upgrade over v3.0.0 keeping every saved record.
Verify any copy with:
`apksigner verify --print-certs Plusnet-Map-Location-v3.1.0-debug.apk`

> This is a **debug-signed test build**, not a Play Store release build.
> Do not distribute it as a production release.

## What's new in v3.1.0

- **Rebranded** from OneClick Location Finder to **Plusnet Map Location**
  (new launcher icon from the Plusnet "p" mark, splash, About screen,
  PDF/CSV/backup filenames and headers). Package id and database are
  unchanged — upgrade in place, nothing is lost.
- **Google Maps is gone.** No SDK, no API key, no billing, no Google
  dependency of any kind.
- **Embedded map is now OpenStreetMap** rendered natively by
  **MapLibre Native** with **OpenFreeMap** vector tiles
  (`https://tiles.openfreemap.org/styles/liberty`). No key needed;
  works with any internet connection. The map shows
  "© OpenStreetMap contributors" at all times.
- **GPS capture is unchanged**: tap Capture Location → coordinates are
  saved to Room immediately as a draft → add the customer name → the
  marker appears on the map permanently. Capture works fully offline
  (platform LocationManager only — no Play Services required).
- **Navigation** opens your installed maps app via standard `geo:`
  intents (Google Maps, OSM apps or any other navigator — your choice).
- **About screen** (Settings → About): developer **Rafat**, Mishi
  Company, plus **Open Source Licenses** with MapLibre/OSM/OpenFreeMap
  attribution.
- Optional **Find address** button in customer details (OpenStreetMap
  Nominatim, only when you tap it, coordinates only, max 1 req/sec).
  Saving never waits for an address.

## Important — map service honesty

OpenFreeMap is a free public service **without an SLA**. Tiles need
internet. If the service is unreachable the Map tab shows a clear
"Map tiles unavailable" notice with **Retry**, and falls back to your
full marker list — **all saved locations, GPS capture and exports keep
working and no record is ever lost**. Do not promise uninterrupted map
availability based on this build.

## Upgrading from v3.0.0 (recommended)

Just install this APK over the existing app (`adb install -r` or tap the
file). Same package + same signer = in-place upgrade; all customers,
drafts and settings carry over. If Android reports a signature mismatch
you are installing over a differently-signed build — export a backup
from the old app first, uninstall, install this, then import.

## Known limitations of this test build

- Debug signing (fine for testing/upgrades from the previous test APK).
- ARM devices only (`arm64-v8a` / `armeabi-v7a`); x86 emulators need a
  different build. The MapLibre native library is why this APK is
  ~32 MB instead of v3.0.0's ~10 MB.
- Map tiles require internet and depend on the free OpenFreeMap service
  (no SLA). Offline map-area downloads are **not** included.
- This APK was built and unit-tested on a PC; it has **not** been
  run through a full on-phone test pass by the builder — please run
  the checklist below on a real device.

## On-phone test checklist (please run through this)

1. **First launch:** Bangla UI by default, new Plusnet "p" icon in the
   launcher. Grant precise location permission; turn phone Location on.
2. **One-tap capture:** outdoors with sky view → tap the big CAPTURE
   LOCATION button. The fix dialog shows live accuracy; a good fix
   vibrates and opens the name sheet immediately.
3. **Dismiss-loss test:** close the name sheet. The capture must still
   appear under "Waiting for a name". Kill the app, reopen — still there.
4. **Name it:** enter a customer name (+ notes/category) → Save.
   Counters and Saved list update.
5. **Restart persistence:** fully close the app (ideally reboot the
   phone), reopen — records, drafts, counts intact.
6. **Map markers (online):** open the Map tab. OpenStreetMap tiles load
   (allow a few seconds on slow data); every saved customer is a green
   pin (amber for unnamed drafts). Tap a pin → details + Navigate /
   Open in Maps. The "© OpenStreetMap contributors" notice is visible
   bottom-left and opens the OSM copyright page.
7. **Map offline degrade:** enable airplane mode, open the Map tab →
   after a short wait you should see the unavailable notice + Retry +
   your full marker list. Capture a new location offline — it must
   still save.
8. **Navigation:** tap Navigate on a record → your maps app opens at
   the exact coordinates (Google Maps turn-by-turn if installed,
   otherwise the system chooser / OSM apps).
9. **Edit/delete:** edit name/notes/category/address; delete via the
   confirmation dialog (dismissing keeps the record). Deleted markers
   disappear from the map; edited ones stay.
10. **Find address:** open a customer with no address → tap
    "Find address (OpenStreetMap)" with data on → the address fills in
    (coordinates only are sent). With data off it fails gracefully and
    the record is untouched.
11. **PDF export:** Export tab → range → Save PDF. Header reads
    "Plusnet Map Location — Customer Location Report", footer
    "Plusnet Map Location · v3.1.0". Bangla names/notes render.
12. **CSV export:** filename `plusnet-map-location-*.csv`; columns
    SL, Customer Name, Latitude, Longitude, GPS Accuracy, Address,
    Notes, Date, Time; opens cleanly in Excel/Sheets.
13. **Backup:** Settings → Export backup (filename
    `plusnet-map-location-backup-*.json`, try with/without password).
    Backups from v3.0.0 (`oneclick-location-finder`) and the old v2 web
    app still import. Import → preview → records restored, duplicates
    skipped.
14. **Search/filters:** Saved tab search by name fragment, sort
    newest/oldest, Today / 7-day filters.
15. **Language/theme:** Settings → English; theme Dark. Choices persist
    after restart. Check the map in dark mode too.
16. **About/licenses:** Settings → About (Rafat / Mishi Company story),
    then Open Source Licenses — OSM ODbL, MapLibre, OpenFreeMap entries
    open their pages.
17. **Negative cases:** deny location permission (dialog + Settings
    shortcut); turn Location off (dialog + shortcut); indoors capture
    may show the low-accuracy warning — Save anyway only if the spot
    is right.

## Reporting issues

Note phone model + Android version, steps taken, expected vs actual,
and attach the generated PDF/CSV/backup if relevant. A screenshot of
the capture dialog showing the live accuracy value is especially
useful for GPS issues. Never attach a backup containing real customer
data unless you intend to share it.
