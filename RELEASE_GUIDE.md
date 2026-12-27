# RELEASE_GUIDE.md — Plusweb Location releases, signing, updates

This is the canonical release-engineering guide for the native app in
`native-app/`. Repository:
<https://github.com/rafat2003rm/Plusnet-Map-Location> · default branch
`main` · package `com.oneclick.locationfinder` · min Android 7.0 (API 24).

## Three things that must not be confused

| | Local debug/testing APK | Signed public production APK | Mandatory update |
|---|---|---|---|
| Built by | You, `assembleDebug` | GitHub Actions from a semver tag | The production release + `version.json` |
| Signed with | Android **Debug** cert | Stable **production release key** (GitHub secrets) | Same production key |
| Distributed via | `Testing-APK/` folder, sideload | GitHub Release asset | In-app gate → system installer |
| Upgrades test builds? | Yes (same debug signer) | **No — see Signing migration** | n/a (same-signer production→production only) |
| `version.json` touched? | Never | Yes, after publish (policy-driven; v3.3.2: `forceUpdate=false`, min 12) | This *is* the forcing mechanism |

A request for a "new version" (see `AGENT.md` §Two-Stage Approval-Gated
Release Protocol) means **Stage 1 only** until the owner approves. Never
attach a debug APK to a GitHub Release.

## Two-stage process (mandatory)

```powershell
# Stage 1 — local testing candidate (never publishes/tags/touches version.json)
.\scripts\prepare-release.ps1                 # patch bump + tests/lint + Testing-APK\Plusweb-Location-vX.Y.Z-debug.apk + report
.\scripts\prepare-release.ps1 -NewVersion 3.2.1   # explicit target (idempotent if already set)
# → owner installs + tests the APK on a real device, then replies exactly:
#   "Approve and publish version X.Y.Z"
# Stage 2 — approved publication (refuses without the exact phrase + matching SHA-256)
.\scripts\publish-approved-release.ps1 -Version X.Y.Z -ApprovalPhrase "Approve and publish version X.Y.Z" -ApprovedSha256 <sha256 from Stage 1 report>
```

Stage 2 re-verifies the candidate hash, re-runs tests/lint, builds/verifies
the signed production APK, commits, plain-pushes `main`, tags `vX.Y.Z`,
monitors GitHub Actions, and verifies the public release + `version.json`
(updated by the workflow only after the asset exists). Both scripts refuse
duplicate tags and `versionCode` reuse, never force-push, and never embed,
request, or print tokens (owner git/gh auth locally; `GITHUB_TOKEN` in CI;
signing secrets only in GitHub repository secrets).

## Versioning rules

- `versionName` (semver `MAJOR.MINOR.PATCH`) lives in
  `native-app/app/build.gradle.kts` and must equal the Git tag minus `v`.
- `versionCode` is a monotonically increasing integer, **never reused**:
  1 = v2 web app, 2 = v3.0.0, 3 = v3.1.0, 4 = v3.2.0, 5 = v3.2.1, 6 = v3.2.2, 7 = v3.2.3, 8 = v3.2.4, 9 = v3.2.5, 10 = v3.2.6, 11 = v3.2.7, 12 = v3.2.8, 13 = v3.2.9 (feature candidate; tag pushed, CI failed on workflow YAML), 14 = v3.2.10 (clean workflow fix, same features), 15 = v3.3.0, 16 = v3.3.1, 17 = v3.3.2, 18 = v3.3.3, 19 = v3.3.4, 20 = v3.3.5, 21 = v3.3.6, 22 = v3.3.7 (audit fix release), 23 = v3.3.8 (warm burst + fast capture + live draft refinement), 24 = v3.3.9 (instant live map capture), 25 = v3.3.10 (foreground hot-lock pinpoint GPS + direct capture to the PPPoE review sheet, crisp zero-animation Esri Clarity map), 26 = v3.3.11 (zero-block fast map cache, premium pins/PPPoE micro-labels/compass beam, sensor-fused Kalman GPS engine), 27 = v3.3.12 (v3.3.11 audit fix release: MiniJson depth guard, 50 MB backup import size cap, 8-char minimum new-backup password, rememberSaveable forms, startup update-cache sweep, geo: label encoding, bounded export preview), 28 = v3.3.13 (Google Maps link / coord 1-click add + share sheet, zero-server PPPoE smart merge + bulk CSV import, manual-placement GPS-refinement guard).
- Tags are strict `vMAJOR.MINOR.PATCH` (`v3.2.0`, `v3.2.1`, `v4.0.0`).
  The workflow rejects anything else (leading zeros, suffixes, `v3.2`…).
- The workflow also rejects a tag whose `versionCode` does not exceed the
  previous release (previous tag's gradle file and the published
  `version.json`, ignoring the all-zero placeholder described below).

## Optional vs mandatory releases (`release-policy.json`)

The live update policy is a small JSON file at the repository root:

```json
{
  "forceUpdate": false,
  "minimumSupportedVersionCode": 12
}
```

- `forceUpdate: false`: releases below the minimum are optional skippable
  updates; the mandatory gate never blocks the app.
- `forceUpdate: true`: any installed build below
  `minimumSupportedVersionCode` gets the non-dismissable mandatory gate;
  builds at/above the minimum still see an optional update.
- v3.3.13 is the current optional release (`false` / `12`), so v3.2.8
  devices keep using the app while newer releases are offered normally. The
  v3.2.9 tag was pushed but its CI failed before publishing on an invalid
  workflow YAML; it is not live and was never reused. A future mandatory
  release changes this policy deliberately and commits it with the release.
- If a pushed tag's CI fails before publishing, do not move/delete/reuse
  that tag. Fix the cause on `main`, bump to the next patch (e.g. v3.2.10)
  and run Stage 1/2 again with the new approval phrase/SHA.
- The release workflow reads this file when writing `version.json` and runs
  `generate-version-json.mjs --check version.json --policy
  release-policy.json`; a policy/manifest mismatch fails the run.

## GitHub setup (one time, already the repo shape)

```bash
git branch -M main                       # preserve history; never force-push
git remote remove origin 2>/dev/null; git remote add origin \
  https://github.com/rafat2003rm/Plusnet-Map-Location.git
git ls-remote origin                     # inspect before first push
```
The remote was created empty, so the first push only needs auth:

- **Never** put a token in the remote URL, a file, or a log.
- Authenticate interactively yourself, e.g. install GitHub CLI
  (`winget install --id GitHub.cli` on Windows) and run `gh auth login`
  (browser flow), or use Git Credential Manager. Then
  `git push -u origin main`.
- Workflow operations during releases use the built-in `GITHUB_TOKEN`
  (`contents: write`) only — no long-lived PAT anywhere.

`.gitignore` (root + `native-app/`) covers `.env`, `.env.*` (except
tracked `.env.example`), `**/local.properties`, `*.jks`, `*.keystore`,
`keystore.properties`, `*.p12`, `*.pem`, `*.key`, `.gradle/`, `**/build/`,
`*.apk` and `backups/`. APKs ship via GitHub Releases, never Git.

## One-time signing setup (owner only — do this before the first tag)

Generate the production keystore **once**, on a machine you control. It is
never generated by CI and never regenerated per release.

```bash
# JDK 17+ keytool (example; use a long, unique password, store it in a
# password manager + offline backup together with the .keystore file):
keytool -genkeypair -v -keystore plusnet-release.keystore \
  -alias plusnet -keyalg RSA -keysize 2048 -validity 10000
# Note the certificate fingerprint for later comparison:
keytool -list -v -keystore plusnet-release.keystore -alias plusnet
```

Base64-encode it and store the four repository secrets in GitHub
(**Settings → Secrets and variables → Actions**, or `gh secret set`):

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64 of `plusnet-release.keystore` (single line) |
| `ANDROID_KEY_ALIAS` | e.g. `plusnet` |
| `ANDROID_KEYSTORE_PASSWORD` | keystore password |
| `ANDROID_KEY_PASSWORD` | key password |

PowerShell encoding:
`[Convert]::ToBase64String([IO.File]::ReadAllBytes('plusnet-release.keystore')) | clip`
— paste into the secret field; do not save the base64 or passwords into
the repo, chat logs, or tickets. The workflow decodes the keystore into
`$RUNNER_TEMP`, builds with the variables set as env vars, verifies the
APK signature, and deletes the temp keystore when the job finishes
(`if: always()`). **Losing this keystore/passwords permanently ends
in-place upgrades** (users must uninstall and lose local data unless they
backed up) — back them up offline, twice.

## Signing migration: debug test builds → first production release

v3.1.0 test APKs are debug-signed (signer SHA-256
`51:18:0C:11:57:2C:AA:B1:3D:48:70:81:F7:3A:CC:09:A6:6E:62:1B:E1:BA:2B:40:15:1E:2D:1B:32:BA:EE:B5`,
verifiable with `apksigner verify --print-certs`). The production key is a
different identity, and Android forbids installing a differently-signed
APK over an existing app. The in-app verifier enforces the same rule, so
the forced-update gate deliberately cannot migrate a debug build by
itself. One-time user migration, to be announced with the release:

1. In the old (test) app: **Settings → Export backup** (password optional,
   recommended). Keep the file somewhere safe.
2. Uninstall the test build.
3. Download `Plusnet-Map-Location-vX.Y.Z.apk` from the GitHub Release,
   verify `SHA256.txt` if unsure, and install it.
4. In the new app: **Settings → Import backup** → pick the file → review
   the preview → confirm. Records are merged, duplicates skipped,
   nothing existing is overwritten.

Never silently remove any customer's data as part of this. After this
step, every future production update installs in place (same signer),
which is what makes the mandatory gate work.

## The release workflow (`.github/workflows/release-apk.yml`)

Triggered by pushing a `v*` tag; serialized by a concurrency group; runs
on `ubuntu-latest` with JDK 17, Node 22 (tooling), Android SDK 34 +
build-tools 34.0.0, Gradle wrapper caching, and actions pinned to
immutable SHAs. Steps, in order:

1. Validate tag = strict `vMAJOR.MINOR.PATCH`, equals `versionName`,
   and `versionCode` increased (see Versioning rules). Also validate
   `release-policy.json` and a real, non-empty bulleted `## [X.Y.Z]`
   changelog section.
2. Fail clearly if any of the four signing secrets is missing.
3. Decode the keystore to `$RUNNER_TEMP/release.keystore` (chmod 600).
4. `:app:testDebugUnitTest`, then `:app:lintRelease` (failures stop here).
5. `:app:assembleRelease` with signing env vars (`ANDROID_KEYSTORE_PATH`,
   `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`).
6. Verify: `aapt dump badging` (package id + versionCode + versionName),
   `apksigner verify --print-certs` (fingerprint logged). Unsigned or
   mismatched APKs abort the release. Stage
   `Plusnet-Map-Location-<tag>.apk` + `SHA256.txt`; remove temp keystore.
7. Compose release notes (`scripts/generate-release-notes.mjs` +
   `scripts/extract-changelog-section.mjs`): version name/code, date,
   changes, security, install instructions, minimum Android, limitations.
8. Publish the GitHub Release via `gh` + `GITHUB_TOKEN`
   (title `Plusweb Location <tag>`; re-runs upload `--clobber`).
9. **Only now** update `version.json` on `main`
   (`scripts/generate-version-json.mjs` reads `release-policy.json`:
   `forceUpdate` and `minimumSupportedVersionCode` come from that policy,
   with a real changelog section as `releaseNotes`; the manifest refuses
   downgrades and versionCode reuse), commit and plain-push it.
10. Verify the raw `version.json` URL serves the new checksum (retries
    for CDN propagation; failure fails the run loudly).

Failure at any step before 8 publishes nothing; failure at 9/10 leaves a
valid release with a stale manifest (safe: installed apps simply see the
previous manifest; re-running/repairing is an explicit human decision).

## `version.json` schema

Served from `main` at
`https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json`:

```json
{
  "schemaVersion": 1,
  "applicationId": "com.oneclick.locationfinder",
  "latestVersionName": "3.2.0",
  "latestVersionCode": 4,
  "minimumSupportedVersionCode": 4,
  "forceUpdate": true,
  "releaseTag": "v3.2.0",
  "releaseNotes": "…",
  "apkUrl": "https://github.com/rafat2003rm/Plusnet-Map-Location/releases/download/v3.2.0/Plusnet-Map-Location-v3.2.0.apk",
  "sha256": "<64 lowercase hex>",
  "publishedAt": "2026-12-16T00:00:00Z"
}
```

Validate locally any time:
`node scripts/generate-version-json.mjs --check version.json`
(same rules the Kotlin parser enforces: app id, tag↔version, trusted URL,
checksum shape, ordering, timestamp format).

**Initial committed `version.json`:** before the first production release
exists, the repo carries a no-op placeholder for the updater-bearing
build (latest = current code, `forceUpdate=false`, all-zero `sha256`).
No updater-bearing install can be gated by it, and the workflow replaces
the checksum/URL only after the real asset is published. Never hand-edit
`version.json` to point at an unpublished asset.

Expiry policy: a manifest never "ages out" (it stays the latest until a
newer release replaces it); only malformed or >48h future-dated
`publishedAt` values are rejected by the app.

## Local builds

```powershell
cd native-app
.\build.ps1                                   # tests + debug APK (JDK17/SDK under D:\android-toolchain)
.\build.ps1 lintRelease assembleRelease       # unsigned locally without signing env
```
Local signing for a personal release build: set all four env vars with
`ANDROID_KEYSTORE_PATH` pointing at your keystore file (same names as CI).
Without them `assembleRelease` stays unsigned — by design, never silently
debug-signed.

`GOOGLE_MAPS_API_KEY` is optional. Set it in the local environment or
`native-app/local.properties` only when a native Google Maps build is
wanted; it is never read from Git and the default empty value uses the
keyless MapLibre/OpenStreetMap engine. Do not print, document or commit
the key.

## Release checklist

- [ ] `CHANGELOG.md` has the new `## [X.Y.Z]` section; version bumped.
- [ ] Tests + lint green locally; `assembleRelease` builds.
- [ ] `git status` clean of secrets/APKs/keystores; staged list reviewed.
- [ ] Committed and pushed to `main` (plain push only).
- [ ] Annotated tag `vX.Y.Z` pushed; workflow run monitored to green.
- [ ] Release page shows the APK + `SHA256.txt`; cert fingerprint noted.
- [ ] `version.json` on `main` updated; raw URL + APK SHA-256 verified.
- [ ] Signing-migration note included when the signer identity changes.

## Rollback & recovery limits

- Android cannot downgrade in place (versionCode must increase, signer
  must match). There is no true rollback for installed users.
- Recovery is **roll-forward**: fix, bump versionCode/name, tag again.
  Older manifests never force anything (the app ignores
  `latest <= installed`), and the generator refuses to overwrite a newer
  manifest with an older code.
- A bad `version.json` commit can be corrected by a newer commit (never
  force-push); apps re-fetch on startup/foreground (6 h foreground
  throttle, fresh fetch on startup, CDN propagation aside).
- If the production keystore/passwords are lost, no same-signer release
  is possible ever again: users must do the backup/uninstall/reinstall
  migration to a new-signer build. Treat key backup as disaster recovery.

## Legacy web/PWA releases (reference only)

The v2 web app releases via `npm run build` (PWA `dist/`) and its old
static manifest helper `scripts/generate-update-manifest.mjs`. It is not
part of the tag workflow above and must not be confused with native
releases (different `version.json`, different signing).
