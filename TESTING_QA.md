# TESTING_QA.md — automated tests, updater scenarios, manual QA

## Native app (primary product)

```powershell
cd native-app
.\build.ps1 testDebugUnitTest        # JVM unit tests (no emulator needed)
.\build.ps1 lintRelease              # Android lint, release variant
.\build.ps1 assembleRelease          # release build (unsigned without signing env)
.\build.ps1                          # tests + debug APK
```

| Suite | Covers |
|---|---|
| `ValidationTest`, `CsvExporterTest`, `BestFixSelectorTest`, `CustomerRepositoryTest` (fake DAO), `BackupSerializerTest`, `MiniJsonTest`, `NominatimTest`, `MapProviderConfigTest` | Pre-existing native guarantees: draft-first persistence, coordinate validation, CSV spec/formula guard, best-fix rules, backup round-trips incl. legacy formats. |
| `UpdateManifestTest` | Valid manifest parses; wrong applicationId, malformed JSON, unsupported schemaVersion, non-semver name, tag mismatch, min>latest, bad checksum, HTTP/untrusted/wrong-tag APK URLs and malformed `publishedAt` all rejected; trusted URL + manifest URL constants pinned. |
| `UpdatePolicyTest` | Mandatory gate iff `forceUpdate && installed < minimum`; no gate at/above minimum; optional when above minimum but behind latest; `forceUpdate=false` stays optional; older/equal manifests never force (no downgrade); >48h future-dated manifests rejected; per-version optional skip. |
| `UpdateCheckerTest` (fakes, no network) | Newer mandatory release gates an old install; already-updated install ungated; invalid/wrong-appId manifests fall back to no-gate; offline with **no cache** allows local use (`NETWORK_OFFLINE`, ungated); offline with a previously validated mandatory manifest **keeps the gate from cache**; successful fetches are cached. |
| `ApkVerifierTest` | SHA-256 known vector (`"abc"`) and file hashing; checksum case-insensitivity/mismatch; signing-fingerprint normalisation (colons/case) and mismatch detection (incl. the v3.1.0 debug-cert fingerprint as a fixture). |
| `SearchQueryTest` (v3.2.1) | `escapeForLike` escapes `%`/`_`/`\` so typed wildcards match literally; the offline map/home predicate `matchesCustomerQuery` is partial + case-insensitive over name and saved address (also notes/category), rejects blank queries. |
| `CustomerRepositoryTest` (extended v3.2.1) | Partial case-insensitive Room search by name fragment (Home search), newest-first ordering; pre-existing draft-first persistence, coordinate validation and import-merge guarantees unchanged. |

The release workflow runs `testDebugUnitTest` + `lintRelease` before it
will sign or publish anything. A local green run is **not** a hosted-run
proof — reports must say which ran.

### Updater scenario coverage (task matrix → evidence)

| Scenario | Automated | Manual/device still needed |
|---|---|---|
| Newer optional release | Policy + checker tests | Dialog appears, "Later" skips exactly that version |
| Newer mandatory release | Policy + checker tests | Gate replaces UI, Back blocked, no dismiss |
| Already-updated install | Policy + checker tests | — |
| Invalid JSON manifest | Parser + checker tests | — |
| Wrong applicationId | Parser + checker tests | — |
| Checksum mismatch | Verifier hash tests | Download a tampered APK locally; must be rejected + deleted |
| Invalid APK (not an APK / wrong package / old versionCode) | Verifier logic (hash/package/version branches are code-reviewed; archive parsing needs Android) | Feed a wrong-package APK through a debug harness |
| Incorrect signing certificate | Fingerprint unit tests | First production release over a debug-signed v3.1.0 install must be refused by Android + verifier; follow the migration in RELEASE_GUIDE.md |
| No internet | Checker offline tests (no-cache and cached-mandatory) | Airplane-mode launch both ways on device |
| Download failure | Downloader deletes `.part` on error (code path) | Kill network mid-download; Retry must work |
| Installer permission denial | — (system behaviour) | Decline "install unknown apps" / deny the installer prompt; gate must persist with guidance, records intact |

### Manual device checklist (physical phone, release candidate)

1. Fresh install of the candidate; airplane mode: capture, save, search,
   PDF/CSV, backup all work; no update modal appears.
2. Online launch: update check completes silently when current.
3. Publish/point at a test manifest: optional version → dialog with
   release notes; "Later" dismisses and stays dismissed for that version;
   Settings → Check for updates re-offers manually.
4. Mandatory version → gate appears at launch with current/new version +
   notes; Back does nothing; no other UI reachable.
5. Download with progress; interrupt network → error + Retry; reconnect →
   download completes, verification succeeds, Install button appears.
6. With installs disallowed: guidance opens Settings; return → Install
   works after allowing. Decline the system installer prompt → gate
   remains, records intact, retry/install still offered.
7. Complete install → app reopens on the new version ungated; every
   record, draft and setting survived the upgrade.
8. Debug→production first release: confirm Android/verifier refuse the
   in-place install over v3.1.0 test build; run the documented
   backup/uninstall/reinstall/import migration; records restored.
9. Corrupt-file check: tamper one byte of a downloaded APK → checksum
   error, file never reaches the installer.

## Legacy web app (reference only; run when `src/` is touched)

```bash
npm test            # Vitest + fake-indexeddb local services
npm run typecheck   # strict TS (app + tests)
npm run build       # production PWA build
```
Covered there: local auth/lockout/RBAC, Dexie isolation, backup
round-trips, CSV/PDF logic, component flows. Manual browser QA (offline
reload via service worker, first-run setup on a fresh profile, small
screen) is described in the appendix of the previous revision of this
file in git history (`git show HEAD~1:TESTING_QA.md` once this change is
committed) — the native checklist above is the release gate now.

## What automated tests cannot prove (report honestly)

- Real GPS hardware behaviour, MapLibre tile rendering, the system
  installer UI and permission prompts — physical-device checks above.
- Hosted GitHub Actions execution from a local-only environment —
  distinguish "workflow YAML validated + same Gradle tasks green locally"
  from "the tagged run succeeded"; only the latter proves secrets,
  SDK setup and publishing.
- Storage eviction under OS pressure — mitigated by backups; cannot be
  forced in tests.
