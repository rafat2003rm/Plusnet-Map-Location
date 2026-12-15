# Plusweb Location v3.2.1 â€” Testing Report (Stage 1)

- Version: 3.2.1 (versionCode 5)
- APK: Plusweb-Location-v3.2.1-debug.apk (33627651 bytes)
- SHA-256: e8ad83f94eaaf56db94bdd9154d09fec8c5d35a1577a909e15f8341cea8a5a7c
- Package: com.oneclick.locationfinder
- Badging: package: name='com.oneclick.locationfinder' versionCode='5' versionName='3.2.1' platformBuildVersionName='14' platformBuildVersionCode='34' compileSdkVersion='34' compileSdkVersionCodename='14'
- Built: 2026-12-16 02:29:59
- Tests/lint: ran via build.ps1 (testDebugUnitTest + lintRelease)
- apksigner output (verified 2026-12-16 with JAVA_HOME set; the first
  automated run lacked JAVA_HOME in the script shell — script fixed and
  verification re-run manually, exit 0):
```
Signer #1 certificate DN: C=US, O=Android, CN=Android Debug
Signer #1 certificate SHA-256 digest: 51180c11572caab13d487081f73acc09a66e621be1ba2b40151e2d1b32baeeb5
Signer #1 certificate SHA-1 digest: d8a31671b852613b27fa27043f749ef6af1191a2
Signer #1 certificate MD5 digest: cf43eb9abb72b0b2d4599bfb830308ae
```
This is the known Android Debug signer (`51:18:0C:11:…:EE:B5`), so the
testing APK installs in place over the v3.1.0 test build with all records
intact. It is **not** a production-signed release.

## Approval
Install this exact APK (verify SHA-256 above), test on a real device, then
reply exactly: "Approve and publish version 3.2.1".
Nothing has been tagged, pushed, or published by this script, and
version.json was not modified.
