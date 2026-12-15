import fs from 'node:fs';
import path from 'node:path';

/**
 * Load key=value pairs from a local .env file without adding a dependency.
 * Existing process environment variables always win. Values are never logged.
 */
export function loadEnvFile(filename = '.env'): void {
  if (process.env.NODE_ENV === 'test') return;
  const file = path.resolve(process.cwd(), filename);
  if (!fs.existsSync(file)) return;
  let content: string;
  try {
    content = fs.readFileSync(file, 'utf8');
  } catch {
    return;
  }
  for (const rawLine of content.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;
    const match = /^(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$/.exec(line);
    if (!match) continue;
    const key = match[1];
    let value = match[2].trim();
    if (
      (value.startsWith('"') && value.endsWith('"') && value.length >= 2) ||
      (value.startsWith("'") && value.endsWith("'") && value.length >= 2)
    ) {
      value = value.slice(1, -1);
    }
    if (process.env[key] === undefined) process.env[key] = value;
  }
}
