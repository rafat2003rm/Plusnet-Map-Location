# RELEASE_GUIDE.md — PWA & Android APK releases, signing, updates

## Principle

There is **no runtime server**. Releases are static artefacts:

- **PWA**: the `dist/` bundle (+ `sw.js`) on any static host / your domain.
- **APK**: a properly signed Android APK (`applicationId`
  `com.oneclick.locationfinder`) distributed directly or via an update page.
- **Update manifest** (optional, static JSON): tells installed apps/users that
  a newer version exists. It contains **no user data** — only version info,
  release notes, APK URL and SHA-256. Updates are **never silently installed**;
  the user explicitly downloads and installs. A same-key, same-applicationId
  APK upgrade preserves IndexedDB data.

## Prerequisites

- Node ≥ 22 (`node -v`), npm.
- For APK builds only: JDK 17+ (`java -version`) and Android SDK with
  platform 34 + build-tools (`ANDROID_HOME` / `ANDROID_SDK_ROOT` set). No
  Android Studio or emulator is required — Gradle CLI only. If the SDK is
  missing, ship the PWA and report the APK blocker honestly (do not fake it).
- Windows/WSL build-machine quirks (verified 2026-12-15 on this machine):
  keep the toolchain **off drvfs** — AGP's asset copy uses `sendfile`,
  which fails with ENOMEM (`Cannot allocate memory`) when the project is
  under `/mnt/d` in WSL (loop-mounts are unavailable in the stock WSL
  kernel). Build on native NTFS (`gradlew.bat`), or on a native Linux
  filesystem. If Windows App Control blocks AGP's *downloaded*
  `aapt2.exe` ("Daemon startup failed" — the UCRT hint is a red herring),
  point AGP at the SDK binary instead:
  `gradlew.bat assembleDebug -Pandroid.aapt2FromMavenOverride=<sdk>\build-tools\34.0.0\aapt2.exe`.
  The working toolchain for this machine lives in
  `D:\android-toolchain\` (JDK 17, SDK win+WSL, `GRADLE_USER_HOME` on D:);
  env vars are exported in the WSL `~/.bashrc`/`~/.profile`.

## Versioning

- App version lives in `package.json` (`version`) and is mirrored to Android
  via Capacitor/gradle sync settings in `android.variables.gradle` /
  `android/app/build.gradle` (`versionCode` integer, `versionName` string).
  Bump both for every release; `versionCode` must strictly increase.
- Bump `CACHE_VERSION` in `public/sw.js` whenever the app shell changes so
  PWA clients drop the old cache cleanly.
- Record the release in `CHANGELOG.md` before building.

## PWA release

```bash
npm ci
npm test && npm run typecheck
npm run build            # → dist/ (strict TS + Vite)
# deploy dist/ to static hosting (domain root; SPA fallback to index.html
# is REQUIRED for history-router deep links, or restrict to path '/')
```

Notes:

- The Google Maps key is baked at build time from `VITE_GOOGLE_MAPS_API_KEY`.
  Use a referrer-restricted key for your production origin(s). Without a key
  the PWA still works fully offline/local; only map tiles/geocoding need it.
- **Never** set `VITE_ENABLE_DEV_SEED_ADMIN=true` for a production build —
  production shows first-run Super Admin setup instead of any default login.
- Verify after deploy: cold load, login (first-run setup on fresh profile),
  reload with network disabled (service worker serves the shell), SW cache
  picks up the new version.

## Android APK release

### One-time signing setup (keep secret!)

```bash
keytool -genkeypair -v -keystore release.keystore -alias oneclick \
  -keyalg RSA -keysize 2048 -validity 10000
```

- Store `release.keystore` + passwords **outside** source control
  (password manager / offline backup). `*.keystore`, `*.jks` and
  `keystore.properties` are git-ignored — keep it that way. **Losing this
  keystore means no in-place updates ever again** (users must uninstall,
  losing local data unless they backed up). Back it up like a crown jewel.
- Create `android/keystore.properties` (git-ignored) or pass env vars:

```properties
storeFile=../release.keystore
storePassword=***
keyAlias=oneclick
keyPassword=***
```

`android/app/build.gradle` conditionally reads
`android/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) and applies it as the release signing config when present.
Without that file, `assembleRelease` yields an unsigned APK.

### Build

```bash
npm run build:android    # tsc + vite build + cap sync android
cd android
./gradlew assembleRelease   # or bundleRelease for Play (AAB)
# → android/app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
```

Smoke-check the APK: it's a zip — `dist/` assets are under
`app/src/main/assets/public` after sync; manifest declares INTERNET +
fine/coarse location (runtime-requested). Install on a real phone to verify
GPS permission prompt, offline save, and data persistence across an upgrade.

## Static update manifest

```bash
node scripts/generate-update-manifest.mjs \
  --apk path/to/app-release.apk \
  --url https://your-host.example/oneclick-location-finder.apk \
  --notes "What changed in this release"
# writes public/update-manifest.json (copy it into dist/ deploy or host it statically)
```

Manifest shape:

```json
{
  "app": "oneclick-location-finder",
  "latestVersion": "2.1.0",
  "latestVersionCode": 3,
  "apkUrl": "https://…/app-release.apk",
  "sha256": "…",
  "releaseNotes": "…",
  "publishedAt": "2026-…"
}
```

Hosting the manifest + APK on static storage is the *only* server role. The
app itself does not phone home: users (or a future in-app “check for updates”
button the user taps) compare versions explicitly. Never auto-download or
auto-install an APK.

## Release checklist

- [ ] `CHANGELOG.md` updated; versions bumped (package.json + Android);
      SW `CACHE_VERSION` bumped if shell changed.
- [ ] `npm test`, `npm run typecheck`, `npm run build`, `npm audit` clean.
- [ ] Production build has **no** dev-seed flag; fresh-profile boot shows
      first-run setup, not `admin/admin123`.
- [ ] Maps key restricted (referrers + 2 APIs) if included.
- [ ] APK signed with the *same* release key as the previous release;
      `versionCode` increased; APK SHA-256 recorded in the manifest.
- [ ] Upgrade test: install previous → save data → install new over it →
      data intact, login intact.
- [ ] Offline test: airplane mode → login, GPS save, notes, PDF/CSV, backup.
- [ ] Keystore + passwords backed up offline; nothing secret committed
      (`git status` clean of `.env`, `*.keystore`, `keystore.properties`).

## Rollback

- PWA: redeploy the previous `dist/` (and bump `CACHE_VERSION` again so
  clients refresh); IndexedDB schema is forward-migrated only — a downgrade
  build must tolerate newer DB versions (Dexie will error if opened with a
  lower version number; test before promising rollback).
- APK: users can reinstall the previous signed APK only if its
  `versionCode` is higher than installed — normally **not** possible; plan
  roll-forward fixes instead. Communicate via the update manifest.
