#!/usr/bin/env node
/**
 * Compose GitHub Release notes with every section the release protocol
 * requires: version name/code, release date, changes (from CHANGELOG),
 * security, installation instructions, minimum Android version and
 * known limitations.
 *
 *   node scripts/generate-release-notes.mjs \
 *     --tag v3.2.0 --version-code 4 --date 2026-12-16 \
 *     [--changelog-section file] [--cert-sha256 HEX] --out RELEASE_NOTES.md
 */
import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';

const args = process.argv.slice(2);
function flag(name) {
  const i = args.indexOf(name);
  return i >= 0 && i + 1 < args.length ? args[i + 1] : undefined;
}

const tag = flag('--tag');
const versionCode = flag('--version-code');
const date = flag('--date') ?? new Date().toISOString().slice(0, 10);
const out = flag('--out');
if (!tag || !versionCode || !out) {
  console.error(
    'Usage: node scripts/generate-release-notes.mjs --tag vX.Y.Z --version-code N [--date YYYY-MM-DD] [--changelog-section file] [--cert-sha256 HEX] --out FILE',
  );
  process.exit(2);
}
if (!/^v\d+\.\d+\.\d+$/.test(tag)) {
  console.error(`error: --tag must be vMAJOR.MINOR.PATCH (got ${tag})`);
  process.exit(1);
}

let changes = '';
const sectionFile = flag('--changelog-section');
if (sectionFile) {
  try {
    changes = readFileSync(resolve(sectionFile), 'utf8').trim();
  } catch {
    changes = '';
  }
}
const certLine = flag('--cert-sha256')
  ? `\nSigning certificate SHA-256: \`${flag('--cert-sha256')}\`\n`
  : '';

const fallbackChanges = [
  '### New features',
  '- See the linked changelog/commit history for this release.',
  '',
  '### Bug fixes',
  '- Stability and reliability fixes included in this release.',
  '',
].join('\n');

const notes = `# Plusnet Map Location ${tag}

- **Version name:** ${tag.slice(1)}
- **Version code:** ${versionCode}
- **Release date:** ${date}
- **Minimum Android version:** Android 7.0 (API 24) or newer
- **Package:** \`com.oneclick.locationfinder\`
${certLine}
## Changes in this release

${changes || fallbackChanges}

## Security improvements

- The APK in this release is signed with the stable Plusnet production
  release key and its SHA-256 checksum is published in \`SHA256.txt\`
  next to the APK and in \`version.json\` on \`main\`.
- The in-app updater verifies the download SHA-256, package id,
  versionCode and signing certificate before the official Android
  installer is offered. Updates are never installed silently.
- No customer data, keys, passwords or credentials are included in
  this release or sent anywhere by the update check.

## Installation instructions

1. Download \`Plusnet-Map-Location-${tag}.apk\` below (and optionally
   verify it against \`SHA256.txt\`).
2. Export a backup from the installed app first
   (Settings → Export backup) if you have records you cannot lose.
3. Open the APK and confirm the install in Android's system installer.
   On Android 8+, allow installs from this app when Android asks.
4. If this is the first production-signed release and your phone has
   the older **debug-signed test build** (v3.1.0 or earlier), Android
   will refuse an in-place upgrade: export a backup, uninstall the
   test build, install this APK, then import the backup.
   See \`RELEASE_GUIDE.md\` (“Signing migration”) before switching.

## Known limitations

- ARM devices only (\`arm64-v8a\` / \`armeabi-v7a\`); x86 emulators need
  a different build.
- The embedded OpenStreetMap tiles (OpenFreeMap) need internet and
  have no SLA; GPS capture, saved records and exports keep working
  offline without them.
- Rollback to an older versionCode is not supported by Android
  upgrades; fixes are published as newer releases.
`;

writeFileSync(resolve(out), notes, 'utf8');
console.log(`Wrote ${resolve(out)}`);
