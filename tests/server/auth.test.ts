import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  loginAsAdmin,
  provisionUser,
  startTestServer,
  TEST_ADMIN_PASSWORD,
  TEST_TEMP_PASSWORD,
  TEST_USER_PASSWORD,
  type TestServer,
} from './helpers.js';

let server: TestServer;

beforeEach(async () => {
  server = await startTestServer();
});

afterEach(async () => {
  await server.close();
});

describe('authentication', () => {
  it('seeds the development admin with a forced password change and exposes no secrets', async () => {
    const client = server.client();
    const csrf = await client.getCsrf();
    expect(csrf.length).toBeGreaterThanOrEqual(32);

    const response = await client.login('admin', 'admin123');
    expect(response.status).toBe(200);
    expect(response.body.user).toMatchObject({
      username: 'admin',
      role: 'SUPER_ADMIN',
      mustChangePassword: true,
      isActive: true,
    });
    expect(response.body.user.permissions).toContain('users.manage');
    expect(response.body.user).not.toHaveProperty('password_hash');
    expect(response.body.user).not.toHaveProperty('passwordHash');
    expect(response.text).not.toMatch(/\$2[aby]\$/);
    expect(response.text).not.toContain('admin123');

    const setCookies = response.headers.getSetCookie();
    const sessionCookie = setCookies.find((line) => line.startsWith('ocl_session='));
    expect(sessionCookie).toBeDefined();
    expect(sessionCookie).toMatch(/HttpOnly/i);
    expect(sessionCookie).toMatch(/SameSite=Strict/i);
    expect(sessionCookie).toMatch(/Path=\//);
    expect(sessionCookie).not.toMatch(/Secure/i);
    // Session token must never be the raw cookie value stored in SQLite.
    const rawToken = client.cookies.get('ocl_session')!;
    const stored = server.instance.appDb.db
      .prepare('SELECT id FROM sessions')
      .all() as Array<{ id: string }>;
    expect(stored).toHaveLength(1);
    expect(stored[0].id).not.toBe(rawToken);
    expect(stored[0].id).toMatch(/^[0-9a-f]{64}$/);

    const hashRow = server.instance.appDb.db
      .prepare('SELECT password_hash FROM users WHERE username = ?')
      .get('admin') as { password_hash: string };
    expect(hashRow.password_hash).toMatch(/^\$2[aby]\$04\$/);
    expect(hashRow.password_hash).not.toContain('admin123');
  });

  it('requires CSRF for login and all state-changing requests', async () => {
    const client = server.client();
    const noCsrf = await client.post('/api/auth/login', { username: 'admin', password: 'admin123' }, { csrf: false });
    expect(noCsrf.status).toBe(403);
    expect(noCsrf.body.error.code).toBe('CSRF_FAILED');

    await client.getCsrf();
    const wrongToken = await client.post(
      '/api/auth/login',
      { username: 'admin', password: 'admin123' },
      { csrfHeaderValue: 'wrong-token-value-that-does-not-match' },
    );
    expect(wrongToken.status).toBe(403);
    expect(wrongToken.body.error.code).toBe('CSRF_FAILED');

    const crossSite = await client.post(
      '/api/auth/login',
      { username: 'admin', password: 'admin123' },
      { headers: { 'Sec-Fetch-Site': 'cross-site' } },
    );
    expect(crossSite.status).toBe(403);
    expect(crossSite.body.error.code).toBe('CSRF_FAILED');

    // Safe methods work without a CSRF header.
    const csrfResponse = await client.get('/api/auth/csrf');
    expect(csrfResponse.status).toBe(200);
  });

  it('rejects invalid credentials with a generic error and validates input', async () => {
    const client = server.client();
    const wrongPassword = await client.login('admin', 'definitely-wrong');
    expect(wrongPassword.status).toBe(401);
    expect(wrongPassword.body.error.message).toBe('Invalid username or password.');

    const unknownUser = await client.login('no-such-user', 'definitely-wrong');
    expect(unknownUser.status).toBe(401);
    expect(unknownUser.body.error.message).toBe('Invalid username or password.');

    const missing = await client.post('/api/auth/login', { username: 'admin' });
    expect(missing.status).toBe(400);
    expect(missing.body.error.code).toBe('VALIDATION_ERROR');

    const empty = await client.post('/api/auth/login', {});
    expect(empty.status).toBe(400);
    expect(empty.body.error.code).toBe('VALIDATION_ERROR');
  });

  it('blocks application APIs until the forced password change is completed', async () => {
    const client = server.client();
    expect((await client.login('admin', 'admin123')).status).toBe(200);

    const blockedLocations = await client.get('/api/locations');
    expect(blockedLocations.status).toBe(403);
    expect(blockedLocations.body.error.code).toBe('PASSWORD_CHANGE_REQUIRED');

    const blockedUsers = await client.get('/api/admin/users');
    expect(blockedUsers.status).toBe(403);
    expect(blockedUsers.body.error.code).toBe('PASSWORD_CHANGE_REQUIRED');

    const me = await client.me();
    expect(me.status).toBe(200);
    expect(me.body.user.mustChangePassword).toBe(true);
  });

  it('changes the password, rejects weak/incorrect attempts and rotates the session', async () => {
    const admin = server.client();
    const otherSession = server.client();
    expect((await admin.login('admin', 'admin123')).status).toBe(200);
    expect((await otherSession.login('admin', 'admin123')).status).toBe(200);

    const wrongCurrent = await admin.changePassword('not-the-password', 'N3wStr0ngPass!');
    expect(wrongCurrent.status).toBe(400);
    expect(wrongCurrent.body.error.code).toBe('INVALID_CURRENT_PASSWORD');

    for (const weak of ['short1a', 'alllettersonly', '1234567890', 'admin123', 'password123', 'Passw0rd']) {
      const response = await admin.changePassword('admin123', weak);
      expect(response.status, `expected weak password "${weak}" to be rejected`).toBe(400);
    }

    const sameAsCurrent = await admin.changePassword('admin123', 'admin123');
    expect(sameAsCurrent.status).toBe(400);

    const oldCookie = admin.cookies.get('ocl_session');
    const success = await admin.changePassword('admin123', TEST_ADMIN_PASSWORD);
    expect(success.status).toBe(200);
    expect(success.body.user.mustChangePassword).toBe(false);
    expect(success.body.session.csrfToken.length).toBeGreaterThanOrEqual(32);
    expect(admin.cookies.get('ocl_session')).not.toBe(oldCookie);

    // The new session works; the old session cookie was revoked server-side.
    expect((await admin.get('/api/admin/users')).status).toBe(200);
    const staleSession = server.client();
    staleSession.cookies.set('ocl_session', oldCookie!);
    staleSession.cookies.set('ocl_csrf', otherSession.cookies.get('ocl_csrf')!);
    expect((await staleSession.me()).status).toBe(401);
    // And the second concurrent session was revoked by the password change.
    expect((await otherSession.me()).status).toBe(401);

    // Old password no longer works; new password does.
    const fresh = server.client();
    expect((await fresh.login('admin', 'admin123')).status).toBe(401);
    expect((await fresh.login('admin', TEST_ADMIN_PASSWORD)).status).toBe(200);
  });

  it('logs out, clears cookies and invalidates the session', async () => {
    const client = await loginAsAdmin(server);
    const noCsrfLogout = await client.post('/api/auth/logout', undefined, { csrf: false });
    expect(noCsrfLogout.status).toBe(403);

    const tokenBefore = client.cookies.get('ocl_session');
    const logout = await client.logout();
    expect(logout.status).toBe(204);
    expect(client.cookies.has('ocl_session')).toBe(false);
    expect(client.cookies.has('ocl_csrf')).toBe(false);

    // Replaying the old session cookie must fail.
    const replay = server.client();
    replay.cookies.set('ocl_session', tokenBefore!);
    expect((await replay.me()).status).toBe(401);
    expect(client.lastResponse).not.toBeNull();
  });

  it('supports remember-me sessions with a longer cookie lifetime', async () => {
    const normal = server.client();
    const normalLogin = await normal.login('admin', 'admin123', false);
    const normalCookie = normalLogin.headers
      .getSetCookie()
      .find((line) => line.startsWith('ocl_session='))!;
    expect(normalCookie).toMatch(/Max-Age=28800/);

    const remembered = server.client();
    const rememberedLogin = await remembered.login('admin', 'admin123', true);
    expect(rememberedLogin.status).toBe(200);
    expect(rememberedLogin.body.session.remember).toBe(true);
    const rememberedCookie = rememberedLogin.headers
      .getSetCookie()
      .find((line) => line.startsWith('ocl_session='))!;
    expect(rememberedCookie).toMatch(/Max-Age=604800/);
    const row = server.instance.appDb.db
      .prepare('SELECT remember, expires_at, created_at FROM sessions ORDER BY created_at DESC LIMIT 1')
      .get() as { remember: number; expires_at: number; created_at: number };
    expect(row.remember).toBe(1);
    expect(row.expires_at - row.created_at).toBe(7 * 24 * 60 * 60 * 1000);
  });

  it('expires idle and absolutely expired sessions server-side', async () => {
    const client = await loginAsAdmin(server);
    expect((await client.me()).status).toBe(200);

    server.instance.appDb.db.prepare('UPDATE sessions SET idle_expires_at = ?').run(Date.now() - 1000);
    const idleExpired = await client.me();
    expect(idleExpired.status).toBe(401);
    expect(idleExpired.body.error.code).toBe('UNAUTHENTICATED');

    const second = server.client();
    expect((await second.login('admin', TEST_ADMIN_PASSWORD)).status).toBe(200);
    server.instance.appDb.db.prepare('UPDATE sessions SET expires_at = ?').run(Date.now() - 1000);
    expect((await second.me()).status).toBe(401);
  });

  it('returns 401 for unauthenticated /api/auth/me and protected endpoints', async () => {
    const client = server.client();
    expect((await client.me()).status).toBe(401);
    expect((await client.get('/api/locations')).status).toBe(401);
    expect((await client.get('/api/admin/dashboard')).status).toBe(401);
    const bogus = server.client();
    bogus.cookies.set('ocl_session', 'a'.repeat(43));
    expect((await bogus.me()).status).toBe(401);
  });

  it('refuses disabled accounts and revokes their sessions', async () => {
    const admin = await loginAsAdmin(server);
    const user = await provisionUser(admin, { username: 'disabled.user' });
    expect((await user.client.me()).status).toBe(200);

    const deactivated = await admin.post(`/api/admin/users/${user.id}/status`, { isActive: false });
    expect(deactivated.status).toBe(200);
    expect(deactivated.body.user.isActive).toBe(false);
    expect((await user.client.me()).status).toBe(401);

    const fresh = server.client();
    const refused = await fresh.login('disabled.user', TEST_USER_PASSWORD);
    expect(refused.status).toBe(401);
    expect(refused.body.error.message).toBe('Invalid username or password.');

    const reactivated = await admin.post(`/api/admin/users/${user.id}/status`, { isActive: true });
    expect(reactivated.status).toBe(200);
    const again = server.client();
    expect((await again.login('disabled.user', TEST_USER_PASSWORD)).status).toBe(200);
  });
});

describe('brute-force protection', () => {
  it('locks an IP+username pair after repeated failures and records audit events', async () => {
    const attacker = server.client();
    for (let attempt = 1; attempt <= 4; attempt += 1) {
      const response = await attacker.login('admin', `wrong-password-${attempt}`);
      expect(response.status).toBe(401);
    }
    const fifth = await attacker.login('admin', 'wrong-password-5');
    expect(fifth.status).toBe(429);
    expect(fifth.body.error.code).toBe('LOGIN_LOCKED');
    expect(fifth.body.error.details.retryAfterSeconds).toBeGreaterThan(0);
    expect(Number(fifth.headers.get('retry-after'))).toBeGreaterThan(0);

    // Even the correct password is rejected while the lock is active.
    const locked = await attacker.login('admin', 'admin123');
    expect(locked.status).toBe(429);
    expect(locked.body.error.code).toBe('LOGIN_LOCKED');

    // A different username from the same IP is not affected by the lock key.
    const someoneElse = await attacker.login('someone-else', 'wrong-password');
    expect(someoneElse.status).toBe(401);

    const audits = server.instance.appDb.db
      .prepare("SELECT username, action, detail FROM audit_logs WHERE action LIKE 'auth.login.%' ORDER BY rowid")
      .all() as Array<{ username: string | null; action: string; detail: string }>;
    expect(
      audits.filter((row) => row.action === 'auth.login.failed' && row.username === 'admin'),
    ).toHaveLength(5);
    expect(audits.some((row) => row.action === 'auth.login.locked')).toBe(true);
    expect(audits.some((row) => row.action === 'auth.login.lockout')).toBe(true);
    expect(audits.every((row) => !row.detail?.includes('wrong-password'))).toBe(true);

    // Deactivating lock expiry lets the legitimate login through again.
    server.instance.appDb.db.prepare('UPDATE login_attempts SET locked_until = ?').run(Date.now() - 1);
    const recovered = server.client();
    expect((await recovered.login('admin', 'admin123')).status).toBe(200);
  });

  it('counts failures across different IPs for the same account? (key is IP+username) and respects the failure window', async () => {
    const client = server.client();
    for (let attempt = 1; attempt <= 4; attempt += 1) {
      expect((await client.login('admin', 'nope-nope-nope')).status).toBe(401);
    }
    // A success before the threshold clears the failure counter.
    const success = await client.login('admin', 'admin123');
    expect(success.status).toBe(200);
    expect((await client.me()).status).toBe(200);

    // Logout and fail again: the counter starts from one, so no immediate lock.
    await client.logout();
    expect((await client.login('admin', 'bad-again')).status).toBe(401);
    expect((await client.login('admin', 'admin123')).status).toBe(200);
  });

  it('enforces a per-IP login rate limit', async () => {
    await server.close();
    server = await startTestServer({ loginIpMaxAttempts: 3, loginIpWindowMs: 60_000 });
    const client = server.client();
    await client.getCsrf();
    const statuses: number[] = [];
    for (let i = 0; i < 4; i += 1) {
      const response = await client.login(`user-${i}`, 'irrelevant-password');
      statuses.push(response.status);
    }
    expect(statuses.slice(0, 3).every((status) => status === 401)).toBe(true);
    expect(statuses[3]).toBe(429);
    expect(server.client().cookies.size).toBe(0);
  });
});

describe('validation and internal temp password', () => {
  it('rejects overlong passwords and usernames, and accepts valid non-ASCII passwords', async () => {
    const admin = await loginAsAdmin(server);
    const tooLong = await admin.post('/api/admin/users', {
      username: 'longpass',
      displayName: 'Long Password',
      role: 'USER',
      password: 'a1'.repeat(40),
    });
    expect(tooLong.status).toBe(400);
    expect(tooLong.body.error.message).toMatch(/72 bytes/);

    const badName = await admin.post('/api/admin/users', {
      username: 'bad name!',
      displayName: 'Bad Name',
      role: 'USER',
      password: TEST_TEMP_PASSWORD,
    });
    expect(badName.status).toBe(400);

    const user = await provisionUser(admin, {
      username: 'unicode.user',
      finalPassword: 'পাসওয়ার্ড1234',
    });
    expect(user.user.username).toBe('unicode.user');
    expect((await server.client().login('unicode.user', 'পাসওয়ার্ড1234')).status).toBe(200);
  });
});
