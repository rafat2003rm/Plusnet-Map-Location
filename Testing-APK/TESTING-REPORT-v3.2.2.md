# Plusweb Location v3.2.2 — Testing Report (Stage 1)

- Version: 3.2.2 (versionCode 6)
- APK: Plusweb-Location-v3.2.2-debug.apk (33635839 bytes)
- SHA-256: e5fc5c44c6d03e6c3f461323db4462038f3a270ea1aff7b8f1ca746bfb784738
- Package: com.oneclick.locationfinder
- Badging: package: name='com.oneclick.locationfinder' versionCode='6' versionName='3.2.2' platformBuildVersionName='14' platformBuildVersionCode='34' compileSdkVersion='34' compileSdkVersionCodename='14'
- Built: 2026-12-16 03:20:58 (via scripts/prepare-release.ps1 -NewVersion 3.2.2)
- Tests/lint: ran locally via build.ps1 (testDebugUnitTest + lintRelease) — both BUILD SUCCESSFUL. Lint: 0 errors, 32 pre-existing warnings (launcher icons, dependency freshness, ABI/inlined-API notes); none introduced by this change.
- apksigner output (verified by the Stage 1 script):
```
Signer #1 certificate DN: C=US, O=Android, CN=Android Debug
Signer #1 certificate SHA-256 digest: 51180c11572caab13d487081f73acc09a66e621be1ba2b40151e2d1b32baeeb5
Signer #1 certificate SHA-1 digest: d8a31671b852613b27fa27043f749ef6af1191a2
Signer #1 certificate MD5 digest: cf43eb9abb72b0b2d4599bfb830308ae
```
This is the known Android Debug signer (`51:18:0C:11:…:EE:B5`), so the
testing APK installs in place over the v3.2.1 test build with all records
intact. It is **not** a production-signed release.

## What changed in v3.2.2

1. **Auto-update error-state fix** — Settings → App update no longer shows
   "no internet connection" for non-network failures. HTTP errors, the
   all-zero placeholder manifest, invalid/future-dated real manifests,
   genuine offline failures, and unknown exceptions are now distinct
   states; the placeholder (latest 3.2.0/code 4, `forceUpdate=false`,
   all-zero SHA-256) cleanly reports up-to-date on v3.2.1/v3.2.2 installs
   and can never download or gate. Real-manifest security checks
   (SHA-256, package id, versionCode, signer, trusted URL) are unchanged.
2. **Theme** — System (Auto) is the default and follows the device
   Light/Dark setting; Light/Dark manual overrides are a Material 3
   segmented row in Settings (language uses the same pattern). Bar icon
   contrast follows the resolved theme.
3. **UI polish within the existing emerald palette** — completed tonal
   tokens, Bangla-safe typography, shared AppCard surfaces, grouped
   Settings cards (duplicate version line removed), form-sheet spacer
   fix, mandatory-gate window insets, map search/sheet fixes, single
   Export progress indicator, 48dp+ actions. No business logic, Room
   schema, GPS/draft flow, exports, or backup code changed.

Full details: `CHANGELOG.md` [3.2.2].

## Verification performed (local, this PC — not device, not CI)

- `testDebugUnitTest` — passed (includes new update tests: HTTP 404/503
  vs offline vs unknown, placeholder up-to-date incl. far-future
  `publishedAt`, real future-dated manifest still invalid).
- `lintRelease` — passed, 0 errors / 32 pre-existing warnings.
- `assembleDebug` via `scripts/prepare-release.ps1` — badging and
  `apksigner verify --print-certs` passed; SHA-256 re-verified
  independently with Get-FileHash after the build.
- The live manifest URL was fetched from this PC and returned HTTP 200
  with the placeholder contents described above.
- **Not performed:** on-device install/UI testing, emulator testing, and
  GitHub Actions runs. Please test on a real device, especially:
  Settings → App update on Wi-Fi (expect "Your app is up to date", not a
  network error), airplane-mode update check (expect the genuine offline
  message), theme System/Light/Dark switching, and a normal capture →
  name → map → export pass.

## Approval

Install this exact APK (verify SHA-256 above), test on a real device, then
reply exactly: "Approve and publish version 3.2.2".
Nothing has been tagged, pushed, or published by this script, and
version.json was not modified.
