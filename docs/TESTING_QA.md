# Testing & QA — Plusnet Map Location (native)

> Mirror note: canonical QA matrix is [`../TESTING_QA.md`](../TESTING_QA.md)
> (incl. the updater scenario table). Native suites below are kept in sync.

## Automated (runs on the dev PC, no emulator)

```powershell
cd native-app
.\build.ps1 testDebugUnitTest      # JVM unit tests
.\build.ps1                        # tests + assembleDebug
```

| Suite | Covers |
|---|---|
| `CsvExporterTest` | Spec column order; BOM bytes; CRLF; 6-decimal coords; RFC 4180 quoting; formula neutralisation (`= + - @`, leading space) without touching negative numbers; Bangla round-trip; empty-list header-only output |
| `ValidationTest` | Coordinate ranges incl. (0,0) rejection and NaN/∞; name trim/collapse/≤120; duplicate rule (coords+name, case-insensitive, self-exclusion); formatting helpers |
| `BestFixSelectorTest` | Good/acceptable thresholds (50 m/100 m); accuracy-vs-recency replacement rules; monotonic age calculation |
| `CustomerRepositoryTest` (fake DAO) | **Draft persisted immediately with empty name**; blank name cannot complete a draft and coordinates survive; naming/editing preserve coordinates; (0,0) never saved; delete targets one row; import skips id- and coordinate+name duplicates (and `regenerateIds` path) without overwriting |
| `BackupSerializerTest` | v3 plain round-trip incl. Bangla/quotes; v3 encrypted round-trip; wrong/missing password rejected; **legacy v1 web backup** (`title`/`lat`/`lng`, users ignored); invalid-coordinate rows skipped+counted; foreign/damaged files rejected; Base64 vectors |
| `MiniJsonTest` | Nesting, numbers incl. exponents, `\uXXXX` escapes (Bengali), malformed-input rejection, writer escaping |
| `UpdateManifestTest` | Valid manifest parses; wrong applicationId, malformed JSON, bad schemaVersion, tag/version mismatch, min>latest, bad checksum, HTTP/untrusted APK URLs, malformed `publishedAt` rejected |
| `UpdatePolicyTest` | Mandatory iff forced + below minimum; optional/uptodate/downgrade cases; future-dated rejection; per-version skip |
| `UpdateCheckerTest` | Offline no-cache (ungated) vs offline cached-mandatory (gate kept); invalid manifests never gate; fetches cached |
| `ApkVerifierTest` | SHA-256 vectors, checksum mismatch, certificate-fingerprint normalisation/mismatch |

Static build verification: `.\build.ps1 lintRelease` (the release gate —
also runs in the release workflow before signing).

## Verified at build time for this release

- `assembleDebug`/`assembleRelease` succeed and the APK is inspected with
  `aapt` (package `com.oneclick.locationfinder`, versionCode 4,
  versionName 3.2.0 planned, minSdk 24, targetSdk 34) and
  `apksigner verify --print-certs` (test builds: Android Debug
  certificate `51:18:0C:11:…:EE:B5`, so test builds upgrade in place;
  production releases: the stable release key, fingerprint logged by CI).
- APK size and SHA-256 are recorded in `Testing-APK/SHA256.txt`
  (test builds) or the GitHub Release `SHA256.txt` (production).

## NOT verified without a physical device (honest gaps)

No emulator or device was used for v3.0.0 development on this PC, so the
following require the on-phone checklist in `Testing-APK/README-TESTING.md`
before production reliance. Do not claim they passed until ticked there:

1. Real GPS acquisition speed/accuracy outdoors & indoors (fast path,
   platform LocationManager streaming) and permission-denial flows.
2. Embedded OSM/MapLibre rendering with internet (tiles + attribution +
   markers), and the offline notice + marker-list fallback in airplane mode.
3. Bangla PDF rendering on device fonts (Noto Bengali fallback) — open the
   generated PDF and check glyphs, wrapping and page breaks.
4. Restart persistence on the actual device (kill app, reboot, markers
   and drafts still present) — logic is Room-backed and unit-covered, but
   confirm on hardware.
5. Legacy v2 → v3 migration with a real backup file from the old app.

## Manual QA matrix (physical device)

| # | Scenario | Expected |
|---|---|---|
| 1 | Fresh install, airplane mode, grant location, CAPTURE outdoors | Fix accepted quickly; draft saved; haptic; name sheet opens |
| 2 | Dismiss name sheet, kill app, reopen | Draft visible on Home/Saved with “Add Customer Name”; coords intact |
| 3 | Name the draft, restart app | Named record everywhere; map marker present |
| 4 | Edit name/notes/category/address | Marker + lists update; coordinates unchanged |
| 5 | Delete (confirm) | Record + marker gone; others untouched |
| 6 | Delete dialog dismissed | Record retained |
| 7 | Navigate button | The user's maps app (Google Maps/OSM/…) opens at the exact saved coordinates via `geo:` |

Updater rows (device): optional dialog + per-version skip; mandatory gate
(Back blocked, no dismiss); download progress/interruption + retry;
install-permission denial guidance via Settings; declined installer prompt
keeps the gate; completed update keeps all records; tampered APK rejected
by checksum; debug→production signer refusal + backup-migration path.
Full matrix: `../TESTING_QA.md`.
| 8 | Location permission denied / GPS off | Clear dialogs with Settings shortcuts; no crash, no fake fix |
| 9 | Weak-signal/indoor capture | Low-accuracy warning before save; Retry offers another attempt |
| 10 | Search, sort, Today/7-day filters | Correct subsets, newest/oldest order honoured |
| 11 | Export PDF (custom range) | Count preview matches; PDF has every selected row, wrapped notes, page numbers |
| 12 | Export CSV | Opens in Excel/Sheets; Bangla intact; negative/longitude values correct |
| 13 | Backup export (plain + password) → reinstall/clear → import | Preview counts exact; duplicates skipped; records restored |
| 14 | Import a v2 backup file | Legacy records appear with names/coords/notes |
| 15 | Language toggle BN↔EN, theme light/dark/system | UI fully switches incl. export headers; choice persists |
| 16 | 200+ records scroll/search/export | No freezes; exports complete |
