#!/usr/bin/env node
/**
 * Generate the static update manifest for the offline-first app.
 *
 * The manifest is the ONLY thing a hosting service serves besides the PWA
 * bundle / APK files themselves. It contains no user data — just version
 * info, an APK URL and its SHA-256 — so installed apps (or users) can check
 * for a newer signed release. Updates are never auto-installed.
 *
 * Usage:
 *   node scripts/generate-update-manifest.mjs \
 *     --apk path/to/app-release.apk \
 *     --url https://your-host.example/oneclick-location-finder.apk \
 *     --notes "What changed" \
 *     [--out public/update-manifest.json] [--version 2.1.0] [--version-code 3]
 *
 * Version defaults come from package.json; versionCode defaults to a
 * timestamp-derived integer only if not supplied — prefer setting it
 * explicitly in android/app/build.gradle and passing --version-code.
 */
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const args = process.argv.slice(2);
function flag(name) {
  const i = args.indexOf(name);
  return i >= 0 && i + 1 < args.length ? args[i + 1] : undefined;
}

const apkPath = flag('--apk');
const apkUrl = flag('--url');
if (!apkPath || !apkUrl) {
  console.error('Usage: node scripts/generate-update-manifest.mjs --apk <path> --url <https-url> [--notes "..."] [--out <path>]');
  process.exit(2);
}

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const pkg = JSON.parse(readFileSync(resolve(root, 'package.json'), 'utf8'));

const apkBytes = readFileSync(resolve(apkPath));
const sha256 = createHash('sha256').update(apkBytes).digest('hex');

const manifest = {
  app: 'oneclick-location-finder',
  latestVersion: flag('--version') ?? pkg.version,
  latestVersionCode: Number(flag('--version-code') ?? 0) || Math.floor(Date.now() / 1000),
  apkUrl,
  sha256,
  releaseNotes: flag('--notes') ?? '',
  publishedAt: new Date().toISOString(),
};

const outPath = resolve(flag('--out') ?? resolve(root, 'public/update-manifest.json'));
writeFileSync(outPath, `${JSON.stringify(manifest, null, 2)}\n`, 'utf8');
console.log(`Wrote ${outPath}`);
console.log(`  version ${manifest.latestVersion} (code ${manifest.latestVersionCode})`);
console.log(`  sha256  ${manifest.sha256}`);
console.log(`  apk     ${apkUrl}`);
