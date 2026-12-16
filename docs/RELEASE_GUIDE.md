# Release Guide — Plusnet Map Location

> **Canonical guide: [`../RELEASE_GUIDE.md`](../RELEASE_GUIDE.md).** This
> mirror is a summary only; where they conflict, the root guide wins. An
> older version of this file described manual keystore.properties signing
> for v3.0.0 — that procedure is superseded by the GitHub Actions release
> pipeline below and must not be used for public releases.

## Release at a glance

- Push an annotated strict semver tag (`v3.2.0`) → GitHub Actions
  (`.github/workflows/release-apk.yml`) validates the tag against
  `versionName`, runs unit tests + `lintRelease`, checks that
  `versionCode` increased, builds the **production-signed** APK from the
  four repository secrets (`ANDROID_KEYSTORE_BASE64`,
  `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`,
  `ANDROID_KEY_PASSWORD`), verifies signature/package/SHA-256, publishes
  the GitHub Release (`Plusnet-Map-Location-<tag>.apk` + `SHA256.txt`),
  and only then updates `version.json` on `main` using
  `release-policy.json` (v3.2.10 is optional: `forceUpdate=false`,
  `minimumSupportedVersionCode=12`; the workflow fails if the manifest does
  not match the policy).
- Local debug/testing APKs (`native-app/build.ps1`, `../Testing-APK/`) are
  debug-signed development artefacts — never GitHub Release assets.
- **Signing migration:** v3.1.0 test builds are debug-signed, so the first
  production release cannot install over them. Users must export a backup,
  uninstall the test build, install the production APK, then import the
  backup. Full owner keystore-generation/secrets procedure, `version.json`
  schema, rollback limits and checklist: [`../RELEASE_GUIDE.md`](../RELEASE_GUIDE.md).
