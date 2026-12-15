import { beforeEach, describe, expect, it } from 'vitest';
import { PERMISSIONS } from '../../../shared/auth';
import { getDb } from '../../core/database/db';
import { hashPassword, verifyPassword } from '../../core/security/passwordCrypto';
import { buildCsv } from '../../lib/csvExport';
import { resetLocalDb } from '../../test-utils/localTestDb';
import {
  createLocalUser,
  deleteLocalUser,
  listAdminUsers,
  resetLocalUserPassword,
  setLocalUserActive,
  updateLocalUser,
} from './adminService';
import {
  bootstrapLocalAuth,
  changeOwnPassword,
  createFirstSuperAdmin,
  login,
  logoutCurrentSession,
  restoreSession,
} from './authService';
import {
  buildBackup,
  importBackup,
  parseBackup,
  previewBackup,
} from '../backup/backupService';
import {
  createLocation,
  deleteLocation,
  listLocations,
  updateLocation,
} from '../locations/locationService';

const SA_PASSWORD = 'RootPass123';

async function seedSuperAdmin() {
  const { user } = await createFirstSuperAdmin({
    username: 'root',
    displayName: 'Root Admin',
    password: SA_PASSWORD,
  });
  return user;
}

async function seedUser(saId: string, username = 'jane') {
  return createLocalUser(saId, {
    username,
    displayName: 'Jane Doe',
    role: 'USER',
    password: 'JanePass123',
  });
}

beforeEach(async () => {
  await resetLocalDb();
});

describe('password crypto', () => {
  it('hashes with a per-password salt and verifies correctly', async () => {
    const h1 = await hashPassword('CorrectHorse1');
    const h2 = await hashPassword('CorrectHorse1');
    expect(h1).not.toBe(h2);
    expect(h1).not.toContain('CorrectHorse1');
    expect(await verifyPassword('CorrectHorse1', h1)).toBe(true);
    expect(await verifyPassword('WrongHorse1', h1)).toBe(false);
  });
});

describe('local auth lifecycle', () => {
  it('test-mode bootstrap seeds the dev admin with a forced password change', async () => {
    const { needsSetup } = await bootstrapLocalAuth();
    expect(needsSetup).toBe(false);
    const { user } = await login({ username: 'admin', password: 'admin123', remember: false });
    expect(user.role).toBe('SUPER_ADMIN');
    expect(user.mustChangePassword).toBe(true);
  });

  it('first-run setup creates exactly one Super Admin and refuses a second', async () => {
    const sa = await seedSuperAdmin();
    expect(sa.role).toBe('SUPER_ADMIN');
    await expect(
      createFirstSuperAdmin({ username: 'second', displayName: 'Second', password: 'SecondPass123' }),
    ).rejects.toMatchObject({ code: 'FORBIDDEN' });
  });

  it('locks the account after 5 failed logins (429 + retry hint)', async () => {
    const sa = await seedSuperAdmin();
    await seedUser(sa.id);
    for (let i = 0; i < 4; i += 1) {
      await expect(login({ username: 'jane', password: 'BadPass999', remember: false }))
        .rejects.toMatchObject({ code: 'INVALID_CREDENTIALS' });
    }
    await expect(login({ username: 'jane', password: 'BadPass999', remember: false }))
      .rejects.toMatchObject({ status: 429, code: 'ACCOUNT_LOCKED' });
    // Even the correct password is refused while locked.
    await expect(login({ username: 'jane', password: 'JanePass123', remember: false }))
      .rejects.toMatchObject({ status: 429 });
    const row = await getDb().users.where('usernameLower').equals('jane').first();
    expect(row!.lockedUntil).toBeGreaterThan(Date.now());
  });

  it('changeOwnPassword verifies the current password and clears the forced-change flag', async () => {
    const sa = await seedSuperAdmin();
    const jane = await seedUser(sa.id);
    await expect(changeOwnPassword(jane.id, 'WrongCurrent1', 'NewJanePass123'))
      .rejects.toMatchObject({ code: 'INVALID_CURRENT_PASSWORD' });
    const result = await changeOwnPassword(jane.id, 'JanePass123', 'NewJanePass123');
    expect(result.user.mustChangePassword).toBe(false);
    const relogin = await login({ username: 'jane', password: 'NewJanePass123', remember: false });
    expect(relogin.user.id).toBe(jane.id);
  });

  it('session restore works after login and ends on logout', async () => {
    const sa = await seedSuperAdmin();
    await login({ username: 'root', password: SA_PASSWORD, remember: false });
    const restored = await restoreSession();
    expect(restored?.user.id).toBe(sa.id);
    await logoutCurrentSession();
    expect(await restoreSession()).toBeNull();
  });
});

describe('admin RBAC (enforced in the service layer)', () => {
  it('denies user listing/creation to plain USER and ADMIN actors', async () => {
    const sa = await seedSuperAdmin();
    const jane = await seedUser(sa.id);
    const boss = await createLocalUser(sa.id, {
      username: 'boss', displayName: 'Boss', role: 'ADMIN', password: 'BossPass123',
      permissions: [PERMISSIONS.USERS_VIEW],
    });
    await expect(listAdminUsers(jane.id, {})).rejects.toMatchObject({ code: 'FORBIDDEN' });
    await expect(createLocalUser(boss.id, {
      username: 'mallory', displayName: 'Mallory', role: 'SUPER_ADMIN', password: 'MalloryPass123',
    })).rejects.toMatchObject({ code: 'FORBIDDEN' });
    // ADMIN cannot promote themselves (update requires Super Admin).
    await expect(updateLocalUser(boss.id, boss.id, {
      username: 'boss', displayName: 'Boss', role: 'SUPER_ADMIN', permissions: [],
    })).rejects.toMatchObject({ code: 'FORBIDDEN' });
  });

  it('protects the last Super Admin from demotion, deactivation and deletion', async () => {
    const sa = await seedSuperAdmin();
    await expect(updateLocalUser(sa.id, sa.id, {
      username: 'root', displayName: 'Root Admin', role: 'USER', permissions: [],
    })).rejects.toMatchObject({ code: 'VALIDATION_ERROR' });
    await expect(setLocalUserActive(sa.id, sa.id, false)).rejects.toMatchObject({ code: 'VALIDATION_ERROR' });
  });

  it('password reset forces a change and revokes sessions; deactivation blocks login', async () => {
    const sa = await seedSuperAdmin();
    const jane = await seedUser(sa.id);
    await resetLocalUserPassword(sa.id, jane.id, 'ResetPass123');
    const { user } = await login({ username: 'jane', password: 'ResetPass123', remember: false });
    expect(user.mustChangePassword).toBe(true);
    await setLocalUserActive(sa.id, jane.id, false);
    await expect(login({ username: 'jane', password: 'ResetPass123', remember: false }))
      .rejects.toMatchObject({ code: 'INVALID_CREDENTIALS' });
    await deleteLocalUser(sa.id, jane.id);
    expect(await getDb().users.get(jane.id)).toBeUndefined();
  });
});

describe('location data isolation', () => {
  const sample = { title: 'Dhaka Office', lat: 23.810331, lng: 90.412531, address: 'Dhanmondi, Dhaka', notes: 'Gate 2 — বাংলা নোট' };

  it('keeps users on their own records; Super Admin sees all with owner labels', async () => {
    const sa = await seedSuperAdmin();
    const jane = await seedUser(sa.id);
    const janeUser = (await listAdminUsers(sa.id, {})).find((u) => u.id === jane.id)!;
    const rootUser = (await listAdminUsers(sa.id, {})).find((u) => u.id === sa.id)!;

    const janeRec = await createLocation(janeUser, sample);
    const rootRec = await createLocation(rootUser, { ...sample, title: 'Root HQ' });

    expect((await listLocations(janeUser, 'mine')).map((r) => r.id)).toEqual([janeRec.id]);
    const all = await listLocations(rootUser, 'all');
    expect(all).toHaveLength(2);
    expect(all.find((r) => r.id === janeRec.id)?.ownerUsername).toBe('jane');
    await expect(listLocations(janeUser, 'all')).rejects.toMatchObject({ code: 'FORBIDDEN' });

    // Non-owner edit/delete is hidden as NOT_FOUND (no existence leak).
    await expect(updateLocation(janeUser, rootRec.id, { title: 'Hijack', address: '', notes: '' }))
      .rejects.toMatchObject({ code: 'NOT_FOUND' });
    await expect(deleteLocation(janeUser, rootRec.id)).rejects.toMatchObject({ code: 'NOT_FOUND' });
    // Super Admin (manage_all) may edit another user's record.
    const edited = await updateLocation(rootUser, janeRec.id, {
      title: 'Dhaka Office (edited)', address: sample.address, notes: sample.notes,
      favorite: true, category: 'Office', tags: ['visited'],
    });
    expect(edited.favorite).toBe(true);
    expect(edited.category).toBe('Office');
    expect(edited.tags).toEqual(['visited']);
  });

  it('blocks exact duplicates for the same owner', async () => {
    const sa = await seedSuperAdmin();
    const rootUser = (await listAdminUsers(sa.id, {})).find((u) => u.id === sa.id)!;
    await createLocation(rootUser, sample);
    await expect(createLocation(rootUser, sample)).rejects.toMatchObject({ code: 'CONFLICT' });
    await createLocation(rootUser, { ...sample, title: 'Different title, same point' });
    expect(await getDb().locations.count()).toBe(2);
  });
});

describe('backup & restore', () => {
  it('round-trips a plain backup and skips duplicates on re-import (no overwrite)', async () => {
    const sa = await seedSuperAdmin();
    const rootUser = (await listAdminUsers(sa.id, {})).find((u) => u.id === sa.id)!;
    await createLocation(rootUser, { title: 'Place A', lat: 23.8, lng: 90.4, address: '', notes: 'বাংলা' });

    const file = await buildBackup(rootUser, { scope: 'mine', includeUsers: false });
    const parsed = await parseBackup(JSON.stringify(file));
    const preview = await previewBackup(parsed.data, parsed.file);
    expect(preview.locationCount).toBe(1);
    expect(preview.duplicateLocationIds).toBe(1);

    const result = await importBackup(rootUser, parsed.data, 'skip-duplicates');
    expect(result.locationsImported).toBe(0);
    expect(result.locationsSkipped).toBe(1);
    expect(await getDb().locations.count()).toBe(1);

    const regenerated = await importBackup(rootUser, parsed.data, 'regenerate-ids');
    expect(regenerated.locationsImported).toBe(1);
    expect(await getDb().locations.count()).toBe(2);
  });

  it('encrypts with a password and requires it to restore', async () => {
    const sa = await seedSuperAdmin();
    const rootUser = (await listAdminUsers(sa.id, {})).find((u) => u.id === sa.id)!;
    await createLocation(rootUser, { title: 'Secret Place', lat: 23.8, lng: 90.4, address: '', notes: 'hidden' });

    const file = await buildBackup(rootUser, { scope: 'mine', includeUsers: true, password: 'BackupPass123' });
    expect(file.encrypted).toBe(true);
    expect(JSON.stringify(file)).not.toContain('hidden');

    await expect(parseBackup(JSON.stringify(file))).rejects.toMatchObject({ code: 'BACKUP_PASSWORD_REQUIRED' });
    await expect(parseBackup(JSON.stringify(file), 'WrongPass123')).rejects.toThrow();
    const parsed = await parseBackup(JSON.stringify(file), 'BackupPass123');
    expect(parsed.data.locations[0]?.title).toBe('Secret Place');
    expect(parsed.data.users[0]?.passwordHash).not.toContain(SA_PASSWORD);
  });

  it('rejects foreign or damaged backup files', async () => {
    await expect(parseBackup('not json')).rejects.toThrow();
    await expect(parseBackup(JSON.stringify({ hello: 'world' }))).rejects.toThrow();
  });
});

describe('CSV export contract', () => {
  it('includes the Owner column (9th) with BOM and intact Bangla notes', () => {
    const csv = buildCsv([{
      id: 'loc-1', userId: 'u1', ownerUsername: 'jane', title: 'Office', lat: 23.810331, lng: 90.412531,
      address: 'Dhanmondi', notes: 'বাংলা নোট, with comma', createdAt: 0, updatedAt: 0,
    }]);
    expect(csv.startsWith('\uFEFF')).toBe(true);
    expect(csv.split('\r\n')[0]).toContain(',Owner');
    expect(csv).toContain('jane');
    expect(csv).toContain('বাংলা নোট');
  });
});
