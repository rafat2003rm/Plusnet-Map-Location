import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { loadConfig } from '../../server/config.js';
import { initializeDatabase } from '../../server/database.js';
import {
  loginAsAdmin,
  startTestServer,
  testConfig,
  type TestServer,
} from './helpers.js';

let server: TestServer | null = null;

afterEach(async () => {
  if (server) {
    await server.close();
    server = null;
  }
});

describe('HTTP security hardening', () => {
  it('sets strict security headers and hides server fingerprints', async () => {
    server = await startTestServer();
    const client = server.client();
    const health = await client.get('/api/health');
    expect(health.status).toBe(200);
    expect(health.body.status).toBe('ok');

    const csp = health.headers.get('content-security-policy') ?? '';
    expect(csp).toContain("default-src 'self'");
    expect(csp).toContain("script-src 'self' https://maps.googleapis.com https://maps.gstatic.com");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(csp).toContain("object-src 'none'");
    expect(csp).toContain("base-uri 'self'");
    expect(csp).toContain("form-action 'self'");
    expect(csp).not.toContain('unsafe-eval');
    expect(csp).not.toContain("script-src 'self' 'unsafe-inline'");

    expect(health.headers.get('x-content-type-options')).toBe('nosniff');
    expect(health.headers.get('x-frame-options')).toBe('DENY');
    expect(health.headers.get('referrer-policy')).toBe('strict-origin-when-cross-origin');
    expect(health.headers.get('permissions-policy')).toContain('geolocation=(self)');
    expect(health.headers.get('permissions-policy')).toContain('camera=()');
    expect(health.headers.get('cross-origin-opener-policy')).toBe('same-origin');
    expect(health.headers.get('cache-control')).toBe('no-store');
    expect(health.headers.get('x-powered-by')).toBeNull();
    expect(health.headers.get('strict-transport-security')).toBeNull();

    const unknown = await client.get('/api/does-not-exist');
    expect(unknown.status).toBe(404);
    expect(unknown.body.error.code).toBe('NOT_FOUND');
    expect(unknown.headers.get('content-type')).toMatch(/^application\/json/);
    expect(unknown.headers.get('cache-control')).toBe('no-store');

    // Text/HTML fallbacks must never be served for unknown API paths.
    const htmlAttempt = await client.get('/api/../../index.html');
    expect([404, 400]).toContain(htmlAttempt.status);
    expect(htmlAttempt.text).not.toContain('<div id="root"');
  });

  it('sends HSTS when enabled and marks cookies Secure in production mode', async () => {
    server = await startTestServer({
      nodeEnv: 'production',
      isProduction: true,
      secureCookies: true,
      enableHsts: true,
    });
    const client = server.client();
    const health = await client.get('/api/health');
    expect(health.headers.get('strict-transport-security')).toMatch(/max-age=31536000/);
    const csp = health.headers.get('content-security-policy') ?? '';
    expect(csp).toContain('upgrade-insecure-requests');

    const login = await client.login('admin', 'admin123');
    expect(login.status).toBe(200);
    const setCookies = login.headers.getSetCookie();
    const sessionCookie = setCookies.find((line) => line.startsWith('ocl_session='))!;
    const csrfCookie = setCookies.find((line) => line.startsWith('ocl_csrf='))!;
    expect(sessionCookie).toMatch(/HttpOnly/);
    expect(sessionCookie).toMatch(/Secure/);
    expect(sessionCookie).toMatch(/SameSite=Strict/);
    expect(csrfCookie).toMatch(/Secure/);
    expect(csrfCookie).toMatch(/SameSite=Strict/);
    expect(csrfCookie).not.toMatch(/HttpOnly/);
  });

  it('returns safe JSON for malformed JSON and oversized bodies', async () => {
    server = await startTestServer({ maxJsonBody: '300b' });
    const client = server.client();
    await client.getCsrf();

    const malformed = await client.post(
      '/api/auth/login',
      '{"username": "admin", "password": ',
      { headers: { 'Content-Type': 'application/json' } },
    );
    expect(malformed.status).toBe(400);
    expect(malformed.body.error.code).toBe('VALIDATION_ERROR');
    expect(malformed.text).not.toMatch(/SyntaxError|at JSON\.parse|node_modules/);

    const notJson = await client.post('/api/auth/login', '<xml>nope</xml>', {
      headers: { 'Content-Type': 'application/json' },
    });
    expect(notJson.status).toBe(400);
    expect(notJson.body.error.code).toBe('VALIDATION_ERROR');

    const arrayBody = await client.post('/api/auth/login', [1, 2, 3]);
    expect(arrayBody.status).toBe(400);
    expect(arrayBody.body.error.code).toBe('VALIDATION_ERROR');

    const oversized = await client.post('/api/auth/login', {
      username: 'admin',
      password: 'x'.repeat(600),
    });
    expect(oversized.status).toBe(413);
    expect(oversized.body.error.code).toBe('PAYLOAD_TOO_LARGE');
    expect(oversized.text).not.toMatch(/node_modules|PayloadTooLargeError/);
  });

  it('enforces the configured origin allow-list for state-changing requests', async () => {
    server = await startTestServer({ allowedOrigins: ['https://app.example.com'] });
    const client = server.client();
    await client.getCsrf();
    const body = { username: 'admin', password: 'admin123' };

    const blocked = await client.post('/api/auth/login', body, {
      headers: { Origin: 'https://evil.example' },
    });
    expect(blocked.status).toBe(403);
    expect(blocked.body.error.code).toBe('ORIGIN_NOT_ALLOWED');

    const allowed = await client.post('/api/auth/login', body, {
      headers: { Origin: 'https://app.example.com' },
    });
    expect(allowed.status).toBe(200);

    // Safe requests are not origin-blocked (and CORS headers are not granted).
    const health = await client.get('/api/health', { headers: { Origin: 'https://evil.example' } });
    expect(health.status).toBe(200);
    expect(health.headers.get('access-control-allow-origin')).toBeNull();
  });

  it('rate-limits flooded API clients with 429 and Retry-After', async () => {
    server = await startTestServer({ apiRateLimitMax: 3, apiRateLimitWindowMs: 60_000 });
    const client = server.client();
    for (let i = 0; i < 3; i += 1) {
      const response = await client.get('/api/health');
      expect(response.status).toBe(200);
      expect(response.headers.get('ratelimit-limit')).toBe('3');
    }
    const limited = await client.get('/api/health');
    expect(limited.status).toBe(429);
    expect(limited.body.error.code).toBe('TOO_MANY_REQUESTS');
    expect(Number(limited.headers.get('retry-after'))).toBeGreaterThan(0);
    expect(limited.headers.get('ratelimit-remaining')).toBe('0');

    // Limits are per client IP, so a fresh client from the same test IP is also limited.
    expect((await server.client().get('/api/health')).status).toBe(429);
  });

  it('never issues a session cookie for failed logins or exposes secrets in errors', async () => {
    server = await startTestServer();
    const client = server.client();
    expect((await client.login('admin', 'nope-nope-nope')).status).toBe(401);
    expect(client.cookies.has('ocl_session')).toBe(false);
    expect(client.lastResponse!.text).not.toContain('nope-nope-nope');
    expect(client.lastResponse!.text).not.toMatch(/\$2[aby]\$/);
  });
});

describe('production configuration safeguards', () => {
  const managedKeys = [
    'NODE_ENV',
    'DEFAULT_ADMIN_PASSWORD',
    'ALLOW_INSECURE_DEFAULT_ADMIN',
    'PORT',
    'BCRYPT_ROUNDS',
  ] as const;

  function withEnv(values: Partial<Record<(typeof managedKeys)[number], string | undefined>>, fn: () => void) {
    const backup: Record<string, string | undefined> = {};
    for (const key of managedKeys) backup[key] = process.env[key];
    try {
      for (const key of managedKeys) {
        const value = values[key];
        if (value === undefined) delete process.env[key];
        else process.env[key] = value;
      }
      fn();
    } finally {
      for (const key of managedKeys) {
        if (backup[key] === undefined) delete process.env[key];
        else process.env[key] = backup[key];
      }
    }
  }

  it('requires an explicit, non-default admin password in production', () => {
    withEnv({ NODE_ENV: 'production', DEFAULT_ADMIN_PASSWORD: undefined, ALLOW_INSECURE_DEFAULT_ADMIN: undefined }, () => {
      expect(() => loadConfig()).toThrow(/DEFAULT_ADMIN_PASSWORD must be set/);
    });
    withEnv({ NODE_ENV: 'production', DEFAULT_ADMIN_PASSWORD: 'admin123', ALLOW_INSECURE_DEFAULT_ADMIN: undefined }, () => {
      expect(() => loadConfig()).toThrow(/Refusing to seed/);
    });
    withEnv({ NODE_ENV: 'production', DEFAULT_ADMIN_PASSWORD: 'Pr0d-Str0ng-Password!', ALLOW_INSECURE_DEFAULT_ADMIN: undefined }, () => {
      const production = loadConfig();
      expect(production.isProduction).toBe(true);
      expect(production.secureCookies).toBe(true);
      expect(production.enableHsts).toBe(true);
      expect(production.databasePath).not.toBe(':memory:');
    });
  });

  it('keeps development defaults local and rejects malformed numeric env vars', () => {
    withEnv({ NODE_ENV: 'development', DEFAULT_ADMIN_PASSWORD: undefined, ALLOW_INSECURE_DEFAULT_ADMIN: undefined }, () => {
      const development = loadConfig();
      expect(development.isProduction).toBe(false);
      expect(development.secureCookies).toBe(false);
      expect(development.defaultAdminPassword).toBe('admin123');
    });
    withEnv({ NODE_ENV: 'development', PORT: 'not-a-port' }, () => {
      expect(() => loadConfig()).toThrow(/PORT must be an integer/);
    });
    withEnv({ NODE_ENV: 'development', PORT: '99999' }, () => {
      expect(() => loadConfig()).toThrow(/PORT must be between/);
    });
    withEnv({ NODE_ENV: 'development', BCRYPT_ROUNDS: '2' }, () => {
      expect(() => loadConfig()).toThrow(/BCRYPT_ROUNDS must be between/);
    });
    withEnv({ NODE_ENV: 'staging' }, () => {
      expect(() => loadConfig()).toThrow(/NODE_ENV must be/);
    });
  });

  it('refuses to boot production against a database whose Super Admin still uses the dev default', async () => {
    const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'ocl-db-check-'));
    const databasePath = path.join(directory, 'app.sqlite');
    try {
      const devConfig = testConfig({
        nodeEnv: 'development',
        isProduction: false,
        databasePath,
        staticDir: directory,
      });
      const developmentDb = await initializeDatabase(devConfig);
      expect(developmentDb.seed.seeded).toBe(true);
      developmentDb.close();

      const productionConfig = testConfig({
        nodeEnv: 'production',
        isProduction: true,
        secureCookies: true,
        enableHsts: true,
        databasePath,
        staticDir: directory,
        defaultAdminPassword: 'Pr0d-Str0ng-Password!',
      });
      await expect(initializeDatabase(productionConfig)).rejects.toThrow(
        /still uses the development default password/,
      );

      // A fresh production database seeds the explicitly configured strong password only.
      const freshPath = path.join(directory, 'fresh.sqlite');
      const fresh = await initializeDatabase({ ...productionConfig, databasePath: freshPath });
      expect(fresh.seed.seeded).toBe(true);
      const row = fresh.db
        .prepare("SELECT role, must_change_password, password_hash FROM users WHERE username = 'admin'")
        .get() as { role: string; must_change_password: number; password_hash: string };
      expect(row.role).toBe('SUPER_ADMIN');
      expect(row.must_change_password).toBe(1);
      expect(row.password_hash).toMatch(/^\$2[aby]\$04\$/);
      fresh.close();
    } finally {
      fs.rmSync(directory, { recursive: true, force: true });
    }
  });
});

describe('server-side session integrity', () => {
  it('invalidates a session automatically when the account is deleted directly in storage', async () => {
    server = await startTestServer();
    const admin = await loginAsAdmin(server);
    expect((await admin.get('/api/locations')).status).toBe(200);
    server.instance.appDb.db.prepare('DELETE FROM users WHERE username = ?').run('admin');
    expect((await admin.get('/api/locations')).status).toBe(401);
    expect((await admin.me()).status).toBe(401);
  });
});
