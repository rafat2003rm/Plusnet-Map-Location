#!/usr/bin/env node
/**
 * Generate or validate the public update manifest (`version.json`) that
 * installed Plusnet Map Location builds poll at:
 *   https://raw.githubusercontent.com/rafat2003rm/Plusnet-Map-Location/main/version.json
 *
 * Generate (used by .github/workflows/release-apk.yml AFTER the signed APK
 * has been published and its SHA-256 verified):
 *   node scripts/generate-version-json.mjs \
 *     --tag v3.2.0 --version-code 4 --sha256 <64-hex> \
 *     --published-at 2026-12-16T00:00:00Z \
 *     [--notes "..."] [--minimum-supported 4] [--no-force] [--out version.json]
 *
 * Validate an existing manifest (same rules the Kotlin parser enforces):
 *   node scripts/generate-version-json.mjs --check version.json
 *
 * Safety rules:
 * - The tag must be strict semver `vMAJOR.MINOR.PATCH`.
 * - Refuses to overwrite a manifest with a HIGHER versionCode (an older
 *   tag can never clobber a newer manifest).
 * - Refuses to reuse a versionCode with a different checksum/URL
 *   (same code + identical content is an idempotent no-op rewrite).
 * - `forceUpdate` defaults to true and `minimumSupportedVersionCode`
 *   defaults to the new versionCode (mandatory-update policy).
 *
 * Legacy note: `scripts/generate-update-manifest.mjs` remains for the old
 * Capacitor/web (v2) distribution; this script owns the native release flow.
 */
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const APPLICATION_ID = 'com.oneclick.locationfinder';
export const REPOSITORY = 'rafat2003rm/Plusnet-Map-Location';
const TAG_RE = /^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/;
const SHA256_RE = /^[0-9a-f]{64}$/;
const PUBLISHED_AT_RE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/;

export function apkUrlForTag(tag) {
  return `https://github.com/${REPOSITORY}/releases/download/${tag}/Plusnet-Map-Location-${tag}.apk`;
}

export function validateManifest(manifest) {
  const errors = [];
  if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) {
    return ['manifest root must be a JSON object'];
  }
  if (manifest.schemaVersion !== 1) errors.push('schemaVersion must be 1');
  if (manifest.applicationId !== APPLICATION_ID) {
    errors.push(`applicationId must be ${APPLICATION_ID}`);
  }
  if (!/^\d+\.\d+\.\d+$/.test(manifest.latestVersionName ?? '')) {
    errors.push('latestVersionName must be MAJOR.MINOR.PATCH');
  }
  if (!Number.isInteger(manifest.latestVersionCode) || manifest.latestVersionCode < 1) {
    errors.push('latestVersionCode must be an integer >= 1');
  }
  if (
    !Number.isInteger(manifest.minimumSupportedVersionCode) ||
    manifest.minimumSupportedVersionCode < 1 ||
    manifest.minimumSupportedVersionCode > manifest.latestVersionCode
  ) {
    errors.push('minimumSupportedVersionCode must be between 1 and latestVersionCode');
  }
  if (typeof manifest.forceUpdate !== 'boolean') errors.push('forceUpdate must be a boolean');
  if (manifest.releaseTag !== `v${manifest.latestVersionName}`) {
    errors.push('releaseTag must equal "v" + latestVersionName');
  }
  if (!TAG_RE.test(manifest.releaseTag ?? '')) errors.push('releaseTag must be vMAJOR.MINOR.PATCH');
  if (typeof manifest.releaseNotes !== 'string') errors.push('releaseNotes must be a string');
  if (manifest.apkUrl !== apkUrlForTag(manifest.releaseTag)) {
    errors.push('apkUrl must be the trusted GitHub Releases URL for releaseTag');
  }
  if (!SHA256_RE.test(manifest.sha256 ?? '')) errors.push('sha256 must be 64 lowercase hex characters');
  if (!PUBLISHED_AT_RE.test(manifest.publishedAt ?? '')) {
    errors.push('publishedAt must be ISO-8601 UTC (yyyy-MM-ddTHH:mm:ssZ)');
  }
  return errors;
}

function flag(args, name) {
  const i = args.indexOf(name);
  return i >= 0 && i + 1 < args.length ? args[i + 1] : undefined;
}

function fail(message) {
  console.error(`error: ${message}`);
  process.exit(1);
}

function readJson(path, label) {
  try {
    return JSON.parse(readFileSync(path, 'utf8'));
  } catch (e) {
    fail(`cannot read ${label} ${path}: ${e.message}`);
  }
}

function readText(path, label) {
  try {
    return readFileSync(path, 'utf8');
  } catch (e) {
    fail(`cannot read ${label} ${path}: ${e.message}`);
  }
}

function currentVersionFromGradle(root) {
  const gradlePath = resolve(root, 'native-app/app/build.gradle.kts');
  const match = readText(gradlePath, 'Android version file').match(/versionName\s*=\s*"([^"]+)"/);
  if (!match) fail(`could not read versionName from ${gradlePath}`);
  return match[1];
}

function loadPolicy(policyPath) {
  const policy = readJson(policyPath, 'release policy');
  if (typeof policy.forceUpdate !== 'boolean') {
    fail('release policy must contain a boolean "forceUpdate"');
  }
  if (
    !Number.isInteger(policy.minimumSupportedVersionCode) ||
    policy.minimumSupportedVersionCode < 1
  ) {
    fail('release policy must contain an integer "minimumSupportedVersionCode" >= 1');
  }
  return policy;
}

function extractChangelogSection(version, changelogPath) {
  let text;
  try {
    text = readFileSync(changelogPath, 'utf8');
  } catch (e) {
    fail(`cannot read CHANGELOG ${changelogPath}: ${e.message}`);
  }
  const escaped = version.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const match = new RegExp(`^## \\[${escaped}\\][^\\n]*\\n`, 'm').exec(text);
  if (!match) return '';
  const rest = text.slice(match.index + match[0].length);
  const next = rest.search(/^## \[/m);
  return (next >= 0 ? rest.slice(0, next) : rest).trim();
}

function main() {
  const args = process.argv.slice(2);
  const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

  if (args.includes('--check-policy')) {
    const policyPath = resolve(flag(args, '--policy') ?? resolve(root, 'release-policy.json'));
    const policy = loadPolicy(policyPath);
    const version = flag(args, '--version') ?? currentVersionFromGradle(root);
    const changelogPath = resolve(flag(args, '--changelog') ?? resolve(root, 'CHANGELOG.md'));
    const section = extractChangelogSection(version, changelogPath);
    if (!section) fail(`CHANGELOG.md has no "## [${version}]" section`);
    if (!/^- /m.test(section)) fail(`CHANGELOG.md section for ${version} has no bulleted release notes`);
    console.log(
      `release policy OK: forceUpdate=${policy.forceUpdate}, ` +
      `minimumSupportedVersionCode=${policy.minimumSupportedVersionCode}; ` +
      `CHANGELOG.md ${version} has bulleted release notes`,
    );
    return;
  }

  if (args.includes('--check')) {
    const checkPath = resolve(flag(args, '--check') ?? resolve(root, 'version.json'));
    const manifest = JSON.parse(readFileSync(checkPath, 'utf8'));
    const errors = validateManifest(manifest);
    const policyPath = flag(args, '--policy');
    const policy = policyPath ? loadPolicy(resolve(policyPath)) : null;
    if (policy) {
      if (manifest.forceUpdate !== policy.forceUpdate) {
        errors.push(
          `forceUpdate must be ${policy.forceUpdate} per ${policyPath}`,
        );
      }
      if (manifest.minimumSupportedVersionCode !== policy.minimumSupportedVersionCode) {
        errors.push(
          `minimumSupportedVersionCode must be ${policy.minimumSupportedVersionCode} per ${policyPath}`,
        );
      }
    }
    if (errors.length > 0) fail(`invalid manifest:\n - ${errors.join('\n - ')}`);
    console.log(`version.json OK: ${manifest.releaseTag} (code ${manifest.latestVersionCode})`);
    return;
  }

  const tag = flag(args, '--tag');
  const versionCodeRaw = flag(args, '--version-code');
  const sha256 = (flag(args, '--sha256') ?? '').toLowerCase();
  const publishedAt = flag(args, '--published-at') ?? new Date().toISOString().replace(/\.\d{3}Z$/, 'Z');
  const outPath = resolve(flag(args, '--out') ?? resolve(root, 'version.json'));
  const policyPath = flag(args, '--policy');
  const policy = policyPath ? loadPolicy(resolve(policyPath)) : null;

  if (!tag || !TAG_RE.test(tag)) fail(`--tag must be strict semver like v3.2.0 (got: ${tag})`);
  const versionCode = Number(versionCodeRaw);
  if (!Number.isInteger(versionCode) || versionCode < 1) fail('--version-code must be an integer >= 1');
  if (!SHA256_RE.test(sha256)) fail('--sha256 must be 64 hex characters');
  if (!PUBLISHED_AT_RE.test(publishedAt)) fail('--published-at must be ISO-8601 UTC (...Z)');

  const minimumSupported = flag(args, '--minimum-supported')
    ? Number(flag(args, '--minimum-supported'))
    : policy
      ? policy.minimumSupportedVersionCode
      : versionCode;
  if (!Number.isInteger(minimumSupported) || minimumSupported < 1 || minimumSupported > versionCode) {
    fail('--minimum-supported must be between 1 and --version-code');
  }

  let notes = flag(args, '--notes');
  const notesFile = flag(args, '--notes-file');
  if (notesFile) {
    notes = readFileSync(resolve(notesFile), 'utf8');
  } else if (args.includes('--use-changelog')) {
    notes = extractChangelogSection(
      tag.slice(1),
      resolve(flag(args, '--changelog') ?? resolve(root, 'CHANGELOG.md')),
    );
    if (!notes) {
      fail(`--use-changelog found no "## [${tag.slice(1)}]" section in CHANGELOG.md`);
    }
  }
  if (!notes) {
    notes = 'Bug fixes, security improvements and performance enhancements.';
  }

  const manifest = {
    schemaVersion: 1,
    applicationId: APPLICATION_ID,
    latestVersionName: tag.slice(1),
    latestVersionCode: versionCode,
    minimumSupportedVersionCode: minimumSupported,
    forceUpdate: policy ? policy.forceUpdate : !args.includes('--no-force'),
    releaseTag: tag,
    releaseNotes: notes,
    apkUrl: apkUrlForTag(tag),
    sha256,
    publishedAt,
  };

  const errors = validateManifest(manifest);
  if (errors.length > 0) fail(`generated manifest is invalid:\n - ${errors.join('\n - ')}`);

  if (args.includes('--dry-run')) {
    console.log(JSON.stringify(manifest, null, 2));
    return;
  }

  if (existsSync(outPath)) {
    let existing = null;
    try {
      existing = JSON.parse(readFileSync(outPath, 'utf8'));
    } catch {
      existing = null; // unparseable existing file is replaced by a valid one
    }
    if (existing && Number.isInteger(existing.latestVersionCode)) {
      if (existing.latestVersionCode > versionCode) {
        fail(
          `refusing to overwrite newer manifest (code ${existing.latestVersionCode}) ` +
            `with older release ${tag} (code ${versionCode})`,
        );
      }
      if (
        existing.latestVersionCode === versionCode &&
        (existing.sha256 !== sha256 || existing.apkUrl !== manifest.apkUrl)
      ) {
        fail(
          `versionCode ${versionCode} already published with a different checksum/URL; ` +
            'versionCodes must never be reused',
        );
      }
    }
  }

  writeFileSync(outPath, `${JSON.stringify(manifest, null, 2)}\n`, 'utf8');
  console.log(`Wrote ${outPath}`);
  console.log(`  ${tag} (code ${versionCode}, min ${minimumSupported}, forceUpdate=${manifest.forceUpdate})`);
  console.log(`  sha256 ${sha256}`);
  console.log(`  apk    ${manifest.apkUrl}`);
}

const isMain = process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) main();
