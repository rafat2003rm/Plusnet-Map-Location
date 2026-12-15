import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  loginAsAdmin,
  provisionUser,
  startTestServer,
  TEST_TEMP_PASSWORD,
  type TestClient,
  type TestServer,
} from './helpers.js';

let server: TestServer;
let admin: TestClient;

const DHAKA = { lat: 23.810331, lng: 90.412531 };

function userPayload(overrides: Record<string, unknown> = {}) {
  return {
    username: 'charlie',
    displayName: 'Charlie Example',
    email: 'Charlie@Example.com',
    role: 'USER',
    password: TEST_TEMP_PASSWORD,
    ...overrides,
  };
}

beforeEach(async () => {
  server = await startTestServer();
  admin = await loginAsAdmin(server);
});

afterEach(async () => {
  await server.close();
});

describe('Super Admin user management', () => {
  it('creates users with validation, lists metadata, and never returns password hashes', async () => {
    const created = await admin.post('/api/admin/users', userPayload());
    expect(created.status).toBe(201);
    const user = created.body.user;
    expect(user).toMatchObject({
      username: 'charlie',
      displayName: 'Charlie Example',
      email: 'charlie@example.com',
      role: 'USER',
      isActive: true,
      mustChangePassword: true,
      locationCount: 0,
      lastLoginAt: null,
    });
    expect(user.permissions).toEqual(
      expect.arrayContaining(['locations.own', 'exports.own', 'profile.manage']),
    );
    expect(user.permissions).not.toContain('users.view');
    expect(created.text).not.toMatch(/\$2[aby]\$/);
    expect(created.text).not.toMatch(/password_hash|passwordHash/);
    expect(created.text).not.toContain(TEST_TEMP_PASSWORD);

    const duplicate = await admin.post('/api/admin/users', userPayload({ username: 'CHARLIE' }));
    expect(duplicate.status).toBe(409);

    for (const [overrides, label] of [
      [{ email: 'not-an-email' }, 'bad email'],
      [{ password: 'short1a' }, 'short password'],
      [{ password: 'password123' }, 'common weak password'],
      [{ role: 'ROOT' }, 'invalid role'],
      [{ role: 'USER', permissions: ['dashboard.view'] }, 'permissions on USER'],
      [{ displayName: '   ' }, 'blank display name'],
      [{ username: 'ab' }, 'short username'],
      [{ username: 'bad name' }, 'invalid username characters'],
    ] as Array<[Record<string, unknown>, string]>) {
      const response = await admin.post(
        '/api/admin/users',
        userPayload({ username: `valid_${Math.random().toString(36).slice(2, 8)}`, ...overrides }),
      );
      expect(response.status, label).toBe(400);
    }

    // User signs in with the temporary password; login metadata is recorded.
    const charlie = server.client();
    const login = await charlie.login('charlie', TEST_TEMP_PASSWORD);
    expect(login.status).toBe(200);
    expect(login.body.user.mustChangePassword).toBe(true);
    const me = await charlie.me();
    expect(me.body.user.lastLoginAt).toEqual(expect.any(Number));
    expect(me.body.user.lastLoginIp).toBeTruthy();

    const search = await admin.get('/api/admin/users?search=charli');
    expect(search.status).toBe(200);
    expect(search.body.users).toHaveLength(1);
    expect(search.body.users[0].id).toBe(user.id);
    expect(search.body.users[0].lastLoginAt).toEqual(expect.any(Number));
    expect(search.text).not.toMatch(/\$2[aby]\$/);

    const noMatch = await admin.get('/api/admin/users?search=nobody-here');
    expect(noMatch.body.users).toEqual([]);

    // Filter by role and status.
    expect((await admin.get('/api/admin/users?role=SUPER_ADMIN')).body.users).toHaveLength(1);
    expect((await admin.get('/api/admin/users?role=USER')).body.users).toHaveLength(1);
    expect((await admin.get('/api/admin/users?status=disabled')).body.users).toHaveLength(0);
    expect((await admin.get('/api/admin/users?status=active')).body.users).toHaveLength(2);
    expect((await admin.get('/api/admin/users?status=nope')).status).toBe(400);
    expect((await admin.get('/api/admin/users?role=WIZARD')).status).toBe(400);
  });

  it('edits username/profile/role, resets passwords, and deletes users with cascading cleanup', async () => {
    const created = await admin.post('/api/admin/users', userPayload());
    const charlieId = created.body.user.id as string;
    const charlie = server.client();
    expect((await charlie.login('charlie', TEST_TEMP_PASSWORD)).status).toBe(200);
    const pk = await charlie.changePassword(TEST_TEMP_PASSWORD, 'Charl1eStr0ngPass!');
    expect(pk.status).toBe(200);
    expect(
      (
        await charlie.post('/api/locations', {
          title: 'Charlie Site',
          ...DHAKA,
          address: '',
          notes: 'private note',
        })
      ).status,
    ).toBe(201);

    // Admin-only location listing counts Charlie's record.
    const beforeEdit = await admin.get('/api/admin/users?search=charlie');
    expect(beforeEdit.body.users[0].locationCount).toBe(1);

    // Update username + profile; duplicate usernames are rejected.
    const updated = await admin.patch(`/api/admin/users/${charlieId}`, {
      username: 'charles',
      displayName: 'Charles Updated',
      email: '',
      role: 'ADMIN',
      permissions: ['dashboard.view', 'audit.view'],
    });
    expect(updated.status).toBe(200);
    expect(updated.body.user).toMatchObject({
      id: charlieId,
      username: 'charles',
      displayName: 'Charles Updated',
      email: null,
      role: 'ADMIN',
      locationCount: 1,
    });
    expect(updated.body.user.permissions).toEqual(
      expect.arrayContaining(['locations.own', 'dashboard.view', 'audit.view']),
    );
    expect(updated.body.user.permissions).not.toContain('users.view');
    expect(updated.body.user.assignedPermissions).toEqual(['dashboard.view', 'audit.view']);

    // Existing session reflects the new identity/role immediately.
    expect((await charlie.me()).body.user.username).toBe('charles');
    expect((await charlie.get('/api/admin/dashboard')).status).toBe(200);
    expect((await charlie.get('/api/admin/users')).status).toBe(403);

    const clash = await admin.post('/api/admin/users', userPayload({ username: 'taken_name' }));
    expect(clash.status).toBe(201);
    const conflict = await admin.patch(`/api/admin/users/${charlieId}`, { username: 'TAKEN_NAME' });
    expect(conflict.status).toBe(409);

    // No-op PATCH succeeds without changing anything.
    const noop = await admin.patch(`/api/admin/users/${charlieId}`, { displayName: 'Charles Updated' });
    expect(noop.status).toBe(200);

    expect((await admin.patch('/api/admin/users/missing-id', { displayName: 'X' })).status).toBe(404);
    expect((await admin.patch(`/api/admin/users/${charlieId}`, { isActive: 'yes' })).status).toBe(400);
    expect((await admin.patch(`/api/admin/users/${charlieId}`, { role: 'BOGUS' })).status).toBe(400);

    // Password reset revokes sessions, forces a change, and rejects weak passwords.
    expect(
      (await admin.post(`/api/admin/users/${charlieId}/reset-password`, { newPassword: 'short' })).status,
    ).toBe(400);
    const reset = await admin.post(`/api/admin/users/${charlieId}/reset-password`, {
      newPassword: 'Res3tTempPass!',
    });
    expect(reset.status).toBe(204);
    expect((await charlie.me()).status).toBe(401);

    const oldPassword = server.client();
    expect((await oldPassword.login('charles', 'Charl1eStr0ngPass!')).status).toBe(401);
    const tempLogin = server.client();
    const afterReset = await tempLogin.login('charles', 'Res3tTempPass!');
    expect(afterReset.status).toBe(200);
    expect(afterReset.body.user.mustChangePassword).toBe(true);
    expect((await tempLogin.get('/api/locations')).status).toBe(403);

    // Deleting a user removes locations and sessions but preserves audit history.
    const deleteResponse = await admin.delete(`/api/admin/users/${charlieId}`);
    expect(deleteResponse.status).toBe(204);
    expect((await admin.get('/api/admin/users?search=charles')).body.users).toHaveLength(0);
    expect((await tempLogin.me()).status).toBe(401);
    const remainingLocations = server.instance.appDb.db
      .prepare('SELECT COUNT(*) AS count FROM locations WHERE user_id = ?')
      .get(charlieId) as { count: number };
    expect(Number(remainingLocations.count)).toBe(0);
    const remainingSessions = server.instance.appDb.db
      .prepare('SELECT COUNT(*) AS count FROM sessions WHERE user_id = ?')
      .get(charlieId) as { count: number };
    expect(Number(remainingSessions.count)).toBe(0);
    const auditAfterDelete = await admin.get('/api/admin/activity?search=charles');
    expect(auditAfterDelete.body.entries.some((entry: any) => entry.action === 'admin.user_deleted')).toBe(
      true,
    );
    expect((await admin.delete(`/api/admin/users/${charlieId}`)).status).toBe(404);
  });

  it('protects the signed-in Super Admin from self-lockout and role/status changes', async () => {
    const me = await admin.me();
    const adminId = me.body.user.id as string;
    expect((await admin.patch(`/api/admin/users/${adminId}`, { role: 'USER' })).status).toBe(400);
    expect((await admin.patch(`/api/admin/users/${adminId}`, { isActive: false })).status).toBe(400);
    expect((await admin.post(`/api/admin/users/${adminId}/status`, { isActive: false })).status).toBe(400);
    expect((await admin.delete(`/api/admin/users/${adminId}`)).status).toBe(400);
    expect(
      (await admin.post(`/api/admin/users/${adminId}/reset-password`, { newPassword: 'Res3tTempPass!' }))
        .status,
    ).toBe(400);

    // Editing own profile text is still allowed.
    const renamed = await admin.patch(`/api/admin/users/${adminId}`, { displayName: 'Head Administrator' });
    expect(renamed.status).toBe(200);
    expect(renamed.body.user.displayName).toBe('Head Administrator');
    expect(renamed.body.user.role).toBe('SUPER_ADMIN');

    expect((await admin.post(`/api/admin/users/${adminId}/status`, { isActive: 'false' })).status).toBe(400);
    const activeSupers = server.instance.appDb.db
      .prepare("SELECT COUNT(*) AS count FROM users WHERE role = 'SUPER_ADMIN' AND is_active = 1")
      .get() as { count: number };
    expect(Number(activeSupers.count)).toBe(1);
  });

  it('applies role changes immediately and keeps at least one active Super Admin', async () => {
    const created = await admin.post(
      '/api/admin/users',
      userPayload({ username: 'root2', role: 'SUPER_ADMIN', password: TEST_TEMP_PASSWORD }),
    );
    expect(created.status).toBe(201);
    const root2Id = created.body.user.id as string;
    expect(created.body.user.permissions).toContain('system.manage');
    expect(created.body.user.assignedPermissions).toEqual([]);

    const root2 = await provisionUser(admin, {
      username: 'second.root',
      role: 'SUPER_ADMIN',
      finalPassword: 'Sec0ndRootPass!',
    });
    expect((await root2.client.get('/api/admin/users')).status).toBe(200);

    // The second Super Admin cannot demote/deactivate/delete themselves.
    expect((await root2.client.patch(`/api/admin/users/${root2.id}`, { role: 'ADMIN' })).status).toBe(400);
    expect((await root2.client.delete(`/api/admin/users/${root2.id}`)).status).toBe(400);

    // The first Super Admin can demote the second; privileges drop immediately.
    const demoted = await admin.patch(`/api/admin/users/${root2.id}`, { role: 'ADMIN' });
    expect(demoted.status).toBe(200);
    expect(demoted.body.user.role).toBe('ADMIN');
    expect(demoted.body.user.assignedPermissions).toEqual([
      'dashboard.view',
      'users.view',
    ]);
    expect((await root2.client.me()).body.user.role).toBe('ADMIN');
    expect((await root2.client.get('/api/admin/users')).status).toBe(200); // users.view by default
    expect((await root2.client.post('/api/admin/users', userPayload({ username: 'nope' }))).status).toBe(403);

    // A further demotion to USER removes dashboard/user-directory access.
    const asUser = await admin.patch(`/api/admin/users/${root2.id}`, { role: 'USER' });
    expect(asUser.status).toBe(200);
    expect(asUser.body.user.permissions).toEqual(['locations.own', 'exports.own', 'profile.manage']);
    expect((await root2.client.get('/api/admin/users')).status).toBe(403);
    expect((await root2.client.get('/api/admin/dashboard')).status).toBe(403);

    // Reserved Super Admin-only permissions cannot be granted to an ADMIN account.
    for (const permission of ['users.manage', 'roles.manage', 'locations.manage_all', 'system.manage']) {
      const attempt = await admin.post(
        '/api/admin/users',
        userPayload({
          username: `esc_${permission.replace(/\W/g, '_')}`,
          role: 'ADMIN',
          permissions: [permission],
        }),
      );
      expect(attempt.status, permission).toBe(400);
    }
    const root2AsAdmin = await admin.patch(`/api/admin/users/${root2.id}`, { role: 'ADMIN' });
    expect(root2AsAdmin.body.user.assignedPermissions).toEqual(['dashboard.view', 'users.view']);

    // Promote the unused root2 account and verify the remaining guard still holds.
    const unusedRoot = await admin.patch(`/api/admin/users/${root2Id}`, { role: 'SUPER_ADMIN' });
    expect(unusedRoot.status).toBe(200);
    expect(unusedRoot.body.user.permissions).toContain('users.manage');
  });
});

describe('RBAC for admins and regular users', () => {
  it('gives ADMIN only the explicitly assigned admin permissions and blocks all user management', async () => {
    const noPerms = await provisionUser(admin, {
      username: 'admin.none',
      role: 'ADMIN',
      permissions: [],
      finalPassword: 'Adm1nNonePass!',
    });
    expect(noPerms.user.permissions).toEqual(['locations.own', 'exports.own', 'profile.manage']);
    expect(noPerms.user.assignedPermissions).toEqual([]);
    expect((await noPerms.client.get('/api/admin/dashboard')).status).toBe(403);
    expect((await noPerms.client.get('/api/admin/users')).status).toBe(403);
    expect((await noPerms.client.get('/api/admin/activity')).status).toBe(403);
    // Base own-data permissions remain.
    expect(
      (
        await noPerms.client.post('/api/locations', {
          title: 'Admin own point',
          ...DHAKA,
          address: '',
          notes: '',
        })
      ).status,
    ).toBe(201);

    const defaultAdmin = await provisionUser(admin, {
      username: 'admin.default',
      role: 'ADMIN',
      finalPassword: 'Adm1nDefPass!',
    });
    expect(defaultAdmin.user.assignedPermissions).toEqual(['dashboard.view', 'users.view']);
    expect((await defaultAdmin.client.get('/api/admin/dashboard')).status).toBe(200);
    expect((await defaultAdmin.client.get('/api/admin/users')).status).toBe(200);
    expect((await defaultAdmin.client.get('/api/admin/activity')).status).toBe(403);
    expect((await defaultAdmin.client.get('/api/locations?scope=all')).status).toBe(403);

    // Admin mutation endpoints are all Super Admin-only.
    const targetId = noPerms.id;
    expect(
      (
        await defaultAdmin.client.post(
          '/api/admin/users',
          userPayload({ username: 'made.by.admin' }),
        )
      ).status,
    ).toBe(403);
    expect((await defaultAdmin.client.patch(`/api/admin/users/${targetId}`, { displayName: 'X' })).status).toBe(403);
    expect(
      (
        await defaultAdmin.client.post(`/api/admin/users/${targetId}/reset-password`, {
          newPassword: 'Hij4ckTempPass!',
        })
      ).status,
    ).toBe(403);
    expect(
      (await defaultAdmin.client.post(`/api/admin/users/${targetId}/status`, { isActive: false })).status,
    ).toBe(403);
    expect((await defaultAdmin.client.delete(`/api/admin/users/${targetId}`)).status).toBe(403);

    // Granting more permissions takes effect immediately; revoking does too.
    const granted = await admin.patch(`/api/admin/users/${defaultAdmin.id}`, {
      permissions: ['audit.view', 'locations.view_all', 'exports.all'],
    });
    expect(granted.status).toBe(200);
    expect((await defaultAdmin.client.get('/api/admin/activity')).status).toBe(200);
    expect((await defaultAdmin.client.get('/api/admin/dashboard')).status).toBe(403);
    expect((await defaultAdmin.client.get('/api/admin/users')).status).toBe(403);
    expect((await defaultAdmin.client.get('/api/locations?scope=all')).status).toBe(200);
    expect(
      (
        await defaultAdmin.client.post('/api/locations/exports', {
          format: 'csv',
          count: 0,
          scope: 'all',
        })
      ).status,
    ).toBe(204);

    const revoked = await admin.patch(`/api/admin/users/${defaultAdmin.id}`, { permissions: [] });
    expect(revoked.status).toBe(200);
    expect((await defaultAdmin.client.get('/api/admin/activity')).status).toBe(403);
    expect((await defaultAdmin.client.get('/api/locations?scope=all')).status).toBe(403);
  });

  it('denies every admin endpoint to USER accounts and blocks permission escalation attempts', async () => {
    const user = await provisionUser(admin, { username: 'regular.joe' });
    expect(user.user.role).toBe('USER');
    expect(user.user.permissions).toEqual(['locations.own', 'exports.own', 'profile.manage']);

    for (const path of [
      '/api/admin/dashboard',
      '/api/admin/users',
      '/api/admin/activity',
      '/api/locations?scope=all',
    ]) {
      const response = await user.client.get(path);
      expect(response.status, path).toBe(403);
    }
    expect(
      (await user.client.post('/api/admin/users', userPayload({ username: 'selfmade' }))).status,
    ).toBe(403);
    expect((await user.client.patch(`/api/admin/users/${user.id}`, { role: 'SUPER_ADMIN' })).status).toBe(403);
    expect((await user.client.patch(`/api/admin/users/${user.id}`, { permissions: ['users.manage'] })).status).toBe(403);
    expect((await user.client.delete(`/api/admin/users/${user.id}`)).status).toBe(403);
    expect(
      (
        await user.client.post('/api/admin/users', {
          ...userPayload({ username: 'sneaky.admin', role: 'ADMIN' }),
          permissions: ['users.manage'],
        })
      ).status,
    ).toBe(403);

    // SUPER_ADMIN cannot create a USER/SUPER_ADMIN with admin-grant permissions.
    expect(
      (await admin.post('/api/admin/users', userPayload({ username: 'bad.user', permissions: ['dashboard.view'] })))
        .status,
    ).toBe(400);
    expect(
      (
        await admin.post(
          '/api/admin/users',
          userPayload({ username: 'bad.super', role: 'SUPER_ADMIN', permissions: ['dashboard.view'] }),
        )
      ).status,
    ).toBe(400);

    // Role upgrades clear or apply permissions appropriately.
    const promoted = await admin.patch(`/api/admin/users/${user.id}`, { role: 'ADMIN' });
    expect(promoted.status).toBe(200);
    expect(promoted.body.user.assignedPermissions).toEqual(['dashboard.view', 'users.view']);
    expect(promoted.body.user.permissions).toContain('dashboard.view');
    expect((await user.client.get('/api/admin/dashboard')).status).toBe(200);
    const demoted = await admin.patch(`/api/admin/users/${user.id}`, { role: 'USER' });
    expect(demoted.body.user.permissions).toEqual(['locations.own', 'exports.own', 'profile.manage']);
    expect((await user.client.get('/api/admin/dashboard')).status).toBe(403);
  });
});

describe('admin dashboard, activity and system health', () => {
  it('aggregates accurate stats, login activity, security alerts and health without secrets', async () => {
    const alice = await provisionUser(admin, {
      username: 'alice',
      finalPassword: 'Al1ceStr0ngPass!',
    });
    await provisionUser(admin, {
      username: 'admin.auditor',
      role: 'ADMIN',
      permissions: ['audit.view'],
      finalPassword: 'Aud1torPass!',
    });
    // Pending accounts (mustChangePassword still true) and a disabled account.
    const pending = await admin.post('/api/admin/users', userPayload({ username: 'pending.user' }));
    expect(pending.status).toBe(201);
    const doomed = await admin.post('/api/admin/users', userPayload({ username: 'disabled.user' }));
    expect(
      (await admin.post(`/api/admin/users/${doomed.body.user.id}/status`, { isActive: false })).status,
    ).toBe(200);

    expect(
      (
        await alice.client.post('/api/locations', {
          title: 'Alice Warehouse',
          ...DHAKA,
          address: 'Dhaka',
          notes: 'Stock count Friday',
        })
      ).status,
    ).toBe(201);
    expect(
      (
        await admin.post('/api/locations', {
          title: 'HQ',
          lat: 23.78,
          lng: 90.4,
          address: 'Gulshan',
          notes: '',
        })
      ).status,
    ).toBe(201);

    // One failed login produces a security alert; successful logins produce login activity.
    const failed = await server.client().login('alice', 'wrong-password');
    expect(failed.status).toBe(401);

    const dashboard = await admin.get('/api/admin/dashboard');
    expect(dashboard.status).toBe(200);
    expect(dashboard.headers.get('cache-control')).toBe('no-store');
    const data = dashboard.body;

    expect(data.stats).toMatchObject({
      totalUsers: 5,
      activeUsers: 4,
      disabledUsers: 1,
      totalSavedLocations: 2,
      superAdmins: 1,
      admins: 1,
      regularUsers: 3,
      pendingPasswordChanges: 2, // pending.user + disabled.user
    });
    expect(data.stats.activeSessions).toBeGreaterThanOrEqual(2); // admin + alice
    expect(data.recentActivity.length).toBeGreaterThan(3);
    expect(data.loginActivity.some((entry: any) => entry.action === 'auth.login.success')).toBe(true);
    expect(data.loginActivity.some((entry: any) => entry.action === 'auth.login.failed')).toBe(true);
    expect(data.loginActivity.some((entry: any) => entry.username === 'alice')).toBe(true);
    expect(data.loginActivity.some((entry: any) => entry.detail?.includes('wrong-password'))).toBe(false);
    expect(data.securityAlerts.some((alert: any) => alert.id === 'failed-logins')).toBe(true);
    expect(data.securityAlerts.some((alert: any) => alert.id === 'pending-password-change')).toBe(true);
    expect(data.securityAlerts.some((alert: any) => alert.id === 'disabled-users')).toBe(true);
    expect(data.systemHealth).toMatchObject({
      status: 'healthy',
      database: 'ok',
      environment: 'test',
    });
    expect(data.systemHealth.uptimeSeconds).toEqual(expect.any(Number));
    expect(dashboard.text).not.toMatch(/\$2[aby]\$/);
    expect(dashboard.text).not.toMatch(/password_hash|passwordHash/);
    expect(dashboard.text).not.toMatch(/ocl_session|ocl_csrf/);

    // Audit log querying and filters.
    const limited = await admin.get('/api/admin/activity?limit=3');
    expect(limited.status).toBe(200);
    expect(limited.body.entries).toHaveLength(3);
    const logins = await admin.get('/api/admin/activity?action=auth.login');
    expect(logins.status).toBe(200);
    expect(logins.body.entries.length).toBeGreaterThanOrEqual(3);
    expect(logins.body.entries.every((entry: any) => entry.action.startsWith('auth.login'))).toBe(true);
    const search = await admin.get('/api/admin/activity?search=alice');
    expect(search.status).toBe(200);
    expect(search.body.entries.length).toBeGreaterThanOrEqual(2);
    expect(search.body.entries.some((entry: any) => entry.action === 'location.created')).toBe(true);
    expect(
      search.body.entries.every((entry: any) =>
        `${entry.username ?? ''} ${entry.detail ?? ''} ${entry.action}`.toLowerCase().includes('alice'),
      ),
    ).toBe(true);
    const injectionSearch = await admin.get(
      `/api/admin/activity?search=${encodeURIComponent("' OR 1=1 --")}`,
    );
    expect(injectionSearch.status).toBe(200);
    expect(injectionSearch.body.entries).toEqual([]);
    expect((await admin.get('/api/admin/activity?limit=0')).status).toBe(400);
    expect((await admin.get('/api/admin/activity?limit=501')).status).toBe(400);
    expect((await admin.get('/api/admin/activity?action=bad%20action!')).status).toBe(400);

    // Activity is audit.view only; dashboard is dashboard.view only.
    const auditorLogin = await server.client().login('admin.auditor', 'Aud1torPass!');
    expect(auditorLogin.status).toBe(200);
    const auditorClient = server.client();
    await auditorClient.login('admin.auditor', 'Aud1torPass!');
    expect((await auditorClient.get('/api/admin/activity')).status).toBe(200);
    expect((await auditorClient.get('/api/admin/dashboard')).status).toBe(403);
    expect((await auditorClient.get('/api/admin/users')).status).toBe(403);
    expect((await alice.client.get('/api/admin/dashboard')).status).toBe(403);
    expect((await alice.client.get('/api/admin/activity')).status).toBe(403);
  });
});
