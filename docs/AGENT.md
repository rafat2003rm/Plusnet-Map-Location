# AGENT.md — Plusnet Map Location (native Android) — mirror note

> **Canonical agent contract: [`../AGENT.md`](../AGENT.md).** Read that
> file completely before changing code. This `docs/` mirror summarises the
> native-app rules; where anything here conflicts with `../AGENT.md` or the
> other root docs (`ARCHITECTURE.md`, `RELEASE_GUIDE.md`,
> `SECURITY_PRIVACY.md`, `TESTING_QA.md`, `CHANGELOG.md`), the root docs win.
> This mirror previously described v3.0.0. The v3.2.10 release restores
> optional fused location and native Google Maps only behind non-committed
> build-time configuration; the keyless MapLibre path remains canonical.
> v3.2.10 adds an optional Raster Street basemap, a core-only Material Layers
> vector icon, a converged GPS averager, and `runCatching` hardening for
> external intents/PackageInstaller with bilingual fallback messages.

## Product in one paragraph

Plusweb Location (`com.oneclick.locationfinder`, current native line
v3.2.10 / versionCode 14) is a single-owner, offline-first native Android app
(Kotlin + Jetpack Compose + Material 3, Room/SQLite). One tap captures the
real GPS position; the coordinate is written to Room **before** the name
sheet opens (draft-first — dismissing/crashing never loses a capture);
marking permanent OpenStreetMap markers via MapLibre/OpenFreeMap by default
(no API key), with an optional native Google Maps engine; optional fused
location with platform `LocationManager` GPS fallback; native PDF + hand-rolled
CSV export; JSON backup (optional PBKDF2/AES-GCM encryption) with validated,
duplicate-skipping import incl. legacy v2 web backups. English-default UI,
Bangla toggle.
No backend, accounts, telemetry or sync — ever. The update channel
(`../version.json` + GitHub Releases, `core/update/`) is the only remote
surface besides map tiles and explicit-tap address lookup, and it carries
no user data.

## Non-negotiable rules (summary; full text in ../AGENT.md)

1. Coordinates are never fabricated, never (0,0), never changed by edits.
   Saving never waits for a name or an address.
2. Room is the only record store; schema changes need an explicit
   `Migration` — never destructive fallback, never silent deletion.
3. Pure logic stays Android-free and JVM-tested; repositories own business
   rules; UI never touches the DAO. Every string is added in Bangla **and**
   English (`ui/strings/AppStrings.kt`).
4. Never commit secrets, keystores, passwords, `.env`, `local.properties`,
   APK binaries or customer data (`.gitignore` enforces; production signing
   exists only as GitHub Actions secrets + the owner's offline backup).
5. Updates: strict manifest validation, mandatory iff
   `forceUpdate && installed < minimumSupportedVersionCode`, SHA-256 +
   package + versionCode + signer verification, then the official Android
   installer with user approval. Never silent-install, never bypass the gate.

## AUTOMATED RELEASE PROTOCOL

This mirror summarises the canonical two-stage protocol in [`../AGENT.md`](../AGENT.md).
Never publish/tag/push a release without the owner's exact Stage-2 phrase:

1. `"নতুন ভার্সন রিলিজ করো"` / `"Release new testing version"` → **Stage 1 only**:
   bump version, sync docs, run tests + lint, build a local Testing APK in
   `../Testing-APK/`, write its SHA-256 + testing report, then **stop**. Do
   not tag, push, publish, or touch `../version.json`.
2. `"Approve and publish version X.Y.Z"` → **Stage 2**: re-verify the approved
   candidate hash/version, re-run tests + lint, build/sign, commit + plain-push
   `main`, push the annotated tag, monitor the workflow, and verify the public
   release + updated `version.json`.

Never reuse a tag/versionCode, never force-push, never publish on red
tests, never commit signing material. Full numbered protocol, step list
and the debug-vs-production-vs-mandatory distinction:
[`../AGENT.md`](../AGENT.md) §Two-Stage Approval-Gated Release Protocol and
[`../RELEASE_GUIDE.md`](../RELEASE_GUIDE.md).

## Build & test

```powershell
cd native-app
.\build.ps1                       # unit tests + debug APK
.\build.ps1 testDebugUnitTest     # JVM tests (incl. core/update suites)
.\build.ps1 lintRelease assembleRelease
```
Physical-device QA checklist: `../TESTING_QA.md`. Never claim device or
hosted-CI verification you did not perform.
