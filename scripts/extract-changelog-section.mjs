#!/usr/bin/env node
/**
 * Extract the `## [X.Y.Z]` section (or, failing that, the newest
 * `## [Unreleased]` content) from CHANGELOG.md for release notes.
 *
 *   node scripts/extract-changelog-section.mjs --version 3.2.0 [--out file]
 *
 * Exit code 0 with empty output when no section exists (the caller then
 * uses its fallback text); exit 2 on usage/file errors.
 */
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const args = process.argv.slice(2);
function flag(name) {
  const i = args.indexOf(name);
  return i >= 0 && i + 1 < args.length ? args[i + 1] : undefined;
}

const version = flag('--version');
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const changelogPath = resolve(flag('--file') ?? resolve(root, 'CHANGELOG.md'));

if (!version) {
  console.error('Usage: node scripts/extract-changelog-section.mjs --version X.Y.Z [--out file] [--file CHANGELOG.md]');
  process.exit(2);
}

let text;
try {
  text = readFileSync(changelogPath, 'utf8');
} catch (e) {
  console.error(`Cannot read ${changelogPath}: ${e.message}`);
  process.exit(2);
}

function extractSection(headingRe) {
  const match = headingRe.exec(text);
  if (!match) return null;
  const start = match.index + match[0].length;
  const rest = text.slice(start);
  const next = rest.search(/^## \[/m);
  return (next >= 0 ? rest.slice(0, next) : rest).trim();
}

const escaped = version.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const section =
  extractSection(new RegExp(`^## \\[${escaped}\\][^\\n]*\\n`, 'm')) ??
  extractSection(/^## \[Unreleased\][^\n]*\n/m) ??
  '';

const out = flag('--out');
if (out) {
  writeFileSync(resolve(out), section ? `${section}\n` : '', 'utf8');
} else {
  process.stdout.write(section ? `${section}\n` : '');
}
