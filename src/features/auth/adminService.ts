/**
 * Local administration service: user management, dashboard aggregates and
 * the audit log. Every function re-loads the acting user from the database
 * and enforces permissions here (service layer), never trusting the UI:
 *  - listing users requires `users.view`;
 *  - creating/editing/deleting/resetting accounts requires SUPER_ADMIN;
 *  - an ADMIN can never promote anyone (including themselves) to
 *    SUPER_ADMIN, and only Super Admins can be assigned protected
 *    permissions (sanitised again by sanitizeAssignedPermissions).
 */
import {
  PERMISSIONS,
  hasPermission,
  sanitizeAssignedPermissions,
  type Permission,
  type Role,
} from '../../../shared/auth';
import type { AuditEntry, AdminUser, DashboardData, SecurityAlert } from '../../../shared/admin';
import { logAudit } from '../../core/application/audit';
import { getDb, type StoredAuditEntry, type StoredUser } from '../../core/database/db';
import { LocalError, conflict, forbidden, notFound, validationError } from '../../core/security/errors';
import { hashPassword } from '../../core/security/passwordCrypto';
import {
  createUserRow,
  revokeUserSessions,
  toPublicUser,
  validateDisplayName,
  validateEmail,
  validatePasswordPolicy,
  validateUsername,
} from './authService';

const APP_STARTED_AT = Date.now();

async function loadActor(actorId: string): Promise<StoredUser> {
  const row = await getDb().users.get(actorId);
  if (!row || !row.isActive) {
    throw new LocalError('Your session has expired. Please sign in again.', { status: 401, code: 'UNAUTHENTICATED' });
  }
  return row;
}

function requirePermission(actor: StoredUser, permission: Permission): void {
  if (!hasPermission(toPublicUser(actor), permission)) throw forbidden();
}

function requireSuperAdmin(actor: StoredUser): void {
  if (actor.role !== 'SUPER_ADMIN') throw forbidden('Only a Super Admin can manage users, roles and passwords.');
}

async function getUserRowOr404(id: string): Promise<StoredUser> {
  const row = await getDb().users.get(id);
  if (!row) throw notFound('That user no longer exists.');
  return row;
}

async function assertUsernameAvailable(username: string, excludeId?: string): Promise<void> {
  const existing = await getDb().users.where('usernameLower').equals(username.toLowerCase()).first();
  if (existing && existing.id !== excludeId) throw conflict('That username is already taken on this device.');
}

async function toAdminUser(row: StoredUser): Promise<AdminUser> {
  const locationCount = await getDb().locations.where('userId').equals(row.id).count();
  return { ...toPublicUser(row), locationCount };
}

export interface AdminUserFilters { search?: string; role?: string; status?: string }

export async function listAdminUsers(actorId: string, filters: AdminUserFilters = {}): Promise<AdminUser[]> {
  const actor = await loadActor(actorId);
  requirePermission(actor, PERMISSIONS.USERS_VIEW);
  let rows = await getDb().users.toArray();
  if (filters.role) rows = rows.filter((r) => r.role === filters.role);
  if (filters.status === 'active') rows = rows.filter((r) => r.isActive);
  if (filters.status === 'disabled') rows = rows.filter((r) => !r.isActive);
  const needle = (filters.search ?? '').trim().toLowerCase();
  if (needle) {
    rows = rows.filter((r) => [r.username, r.displayName, r.email ?? ''].some((v) => v.toLowerCase().includes(needle)));
  }
  rows.sort((a, b) => a.createdAt - b.createdAt);
  return Promise.all(rows.map(toAdminUser));
}

export interface CreateUserInput {
  username: string;
  displayName: string;
  email?: string;
  role: Role;
  password: string;
  permissions?: readonly string[];
}

export async function createLocalUser(actorId: string, input: CreateUserInput): Promise<AdminUser> {
  const actor = await loadActor(actorId);
  requireSuperAdmin(actor);
  const username = validateUsername(input.username);
  const displayName = validateDisplayName(input.displayName);
  const email = validateEmail(input.email);
  validatePasswordPolicy(input.password, username);
  await assertUsernameAvailable(username);
  const passwordHash = await hashPassword(input.password);
  const row = await createUserRow({
    username, displayName, email,
    role: input.role,
    assignedPermissions: input.role === 'ADMIN' ? [...(input.permissions ?? [])] : [],
    passwordHash,
    mustChangePassword: true,
  });
  await logAudit({ userId: actor.id, username: actor.username, action: 'admin.user_created', targetType: 'user', targetId: row.id, detail: `Created @${row.username} (${row.role}).` });
  return toAdminUser(row);
}

export interface UpdateUserInput {
  username: string;
  displayName: string;
  email?: string;
  role: Role;
  permissions?: readonly string[];
}

export async function updateLocalUser(actorId: string, targetId: string, input: UpdateUserInput): Promise<AdminUser> {
  const actor = await loadActor(actorId);
  requireSuperAdmin(actor);
  const target = await getUserRowOr404(targetId);
  const username = validateUsername(input.username);
  const displayName = validateDisplayName(input.displayName);
  const email = validateEmail(input.email);
  await assertUsernameAvailable(username, target.id);

  // Last-Super-Admin guard: the device must never be left without one.
  if (target.role === 'SUPER_ADMIN' && input.role !== 'SUPER_ADMIN') {
    const superAdmins = await getDb().users.where('role').equals('SUPER_ADMIN').filter((u) => u.isActive).count();
    if (superAdmins <= 1) throw validationError('This is the only active Super Admin account. Create another Super Admin before changing this role.');
  }
  const now = Date.now();
  await getDb().users.update(target.id, {
    username, usernameLower: username.toLowerCase(), displayName, email,
    role: input.role,
    assignedPermissions: sanitizeAssignedPermissions(input.role, input.permissions ?? []),
    updatedAt: now,
  });
  await logAudit({ userId: actor.id, username: actor.username, action: 'admin.user_updated', targetType: 'user', targetId: target.id, detail: `Updated @${target.username} (role ${input.role}).` });
  return toAdminUser((await getUserRowOr404(target.id)));
}

export async function setLocalUserActive(actorId: string, targetId: string, isActive: boolean): Promise<AdminUser> {
  const actor = await loadActor(actorId);
  requireSuperAdmin(actor);
  const target = await getUserRowOr404(targetId);
  if (target.id === actor.id && !isActive) throw validationError('You cannot deactivate your own account while signed in.');
  if (!isActive && target.role === 'SUPER_ADMIN') {
    const superAdmins = await getDb().users.where('role').equals('SUPER_ADMIN').filter((u) => u.isActive).count();
    if (superAdmins <= 1) throw validationError('This is the only active Super Admin account and cannot be deactivated.');
  }
  await getDb().users.update(target.id, { isActive, updatedAt: Date.now() });
  if (!isActive) await revokeUserSessions(target.id);
  await logAudit({ userId: actor.id, username: actor.username, action: isActive ? 'admin.user_activated' : 'admin.user_deactivated', targetType: 'user', targetId: target.id, detail: `${isActive ? 'Activated' : 'Deactivated'} @${target.username}.` });
  return toAdminUser(await getUserRowOr404(target.id));
}

export async function deleteLocalUser(actorId: string, targetId: string): Promise<void> {
  const actor = await loadActor(actorId);
  requireSuperAdmin(actor);
  const target = await getUserRowOr404(targetId);
  if (target.id === actor.id) throw validationError('You cannot delete your own account while signed in.');
  if (target.role === 'SUPER_ADMIN') {
    const superAdmins = await getDb().users.where('role').equals('SUPER_ADMIN').filter((u) => u.isActive).count();
    if (superAdmins <= 1) throw validationError('This is the only active Super Admin account and cannot be deleted.');
  }
  await getDb().transaction('rw', getDb().users, getDb().locations, getDb().sessions, async () => {
    await getDb().locations.where('userId').equals(target.id).delete();
    await getDb().sessions.where('userId').equals(target.id).delete();
    await getDb().users.delete(target.id);
  });
  await logAudit({ userId: actor.id, username: actor.username, action: 'admin.user_deleted', targetType: 'user', targetId: target.id, detail: `Deleted @${target.username} and their saved locations.` });
}

export async function resetLocalUserPassword(actorId: string, targetId: string, newPassword: string): Promise<void> {
  const actor = await loadActor(actorId);
  requireSuperAdmin(actor);
  const target = await getUserRowOr404(targetId);
  validatePasswordPolicy(newPassword, target.username);
  const passwordHash = await hashPassword(newPassword);
  await getDb().users.update(target.id, { passwordHash, mustChangePassword: true, passwordChangedAt: null, failedLoginCount: 0, lockedUntil: null, updatedAt: Date.now() });
  await revokeUserSessions(target.id);
  await logAudit({ userId: actor.id, username: actor.username, action: 'admin.password_reset', targetType: 'user', targetId: target.id, detail: `Password reset for @${target.username}.` });
}

function toAuditEntry(row: StoredAuditEntry): AuditEntry {
  return {
    id: row.id, userId: row.userId, username: row.username, action: row.action,
    targetType: row.targetType, targetId: row.targetId, detail: row.detail, ip: null, createdAt: row.createdAt,
  };
}

export async function listActivity(actorId: string, filters: { action?: string; search?: string; limit?: number } = {}): Promise<AuditEntry[]> {
  const actor = await loadActor(actorId);
  requirePermission(actor, PERMISSIONS.AUDIT_VIEW);
  let rows = await getDb().audit.orderBy('createdAt').reverse().toArray();
  if (filters.action) rows = rows.filter((r) => r.action.startsWith(filters.action!));
  const needle = (filters.search ?? '').trim().toLowerCase();
  if (needle) {
    rows = rows.filter((r) => [r.username ?? '', r.action, r.detail ?? ''].some((v) => v.toLowerCase().includes(needle)));
  }
  const limit = Math.min(Math.max(filters.limit ?? 100, 1), 500);
  return rows.slice(0, limit).map(toAuditEntry);
}

export async function getDashboardData(actorId: string): Promise<DashboardData> {
  const actor = await loadActor(actorId);
  requirePermission(actor, PERMISSIONS.DASHBOARD_VIEW);
  const db = getDb();
  const users = await db.users.toArray();
  const now = Date.now();
  const recentAudit = await db.audit.orderBy('createdAt').reverse().limit(50).toArray();
  const failedRecent = recentAudit.filter((r) => r.action === 'auth.login_failed' && now - r.createdAt < 24 * 3_600_000).length;
  const locked = users.filter((u) => u.lockedUntil && u.lockedUntil > now);
  const pending = users.filter((u) => u.mustChangePassword);
  const sessions = await db.sessions.toArray();
  const alerts: SecurityAlert[] = [];
  if (failedRecent > 0) alerts.push({ id: 'failed-logins', severity: 'warning', title: `${failedRecent} failed sign-in attempt${failedRecent === 1 ? '' : 's'}`, detail: 'Failed sign-ins were recorded in the last 24 hours on this device.', at: Math.max(...recentAudit.filter((r) => r.action === 'auth.login_failed').map((r) => r.createdAt), now) });
  for (const u of locked) alerts.push({ id: `locked-${u.id}`, severity: 'critical', title: `Account locked: @${u.username}`, detail: 'Too many failed sign-in attempts. The lock expires automatically.', at: u.updatedAt });
  if (pending.length > 0) alerts.push({ id: 'pending-password-changes', severity: 'info', title: `${pending.length} account${pending.length === 1 ? '' : 's'} awaiting password change`, detail: pending.map((u) => `@${u.username}`).join(', '), at: now });

  const memoryMb = (() => {
    const mem = (performance as unknown as { memory?: { usedJSHeapSize: number } }).memory;
    return mem ? Math.round(mem.usedJSHeapSize / (1024 * 1024)) : 0;
  })();

  return {
    generatedAt: now,
    stats: {
      totalUsers: users.length,
      activeUsers: users.filter((u) => u.isActive).length,
      disabledUsers: users.filter((u) => !u.isActive).length,
      totalSavedLocations: await db.locations.count(),
      superAdmins: users.filter((u) => u.role === 'SUPER_ADMIN').length,
      admins: users.filter((u) => u.role === 'ADMIN').length,
      regularUsers: users.filter((u) => u.role === 'USER').length,
      pendingPasswordChanges: pending.length,
      activeSessions: sessions.filter((s) => s.expiresAt > now).length,
    },
    recentActivity: recentAudit.slice(0, 10).map(toAuditEntry),
    loginActivity: recentAudit.filter((r) => r.action.startsWith('auth.login')).slice(0, 10).map(toAuditEntry),
    securityAlerts: alerts,
    systemHealth: {
      status: 'healthy',
      database: 'IndexedDB (this device)',
      checkedAt: now,
      uptimeSeconds: Math.round((now - APP_STARTED_AT) / 1000),
      nodeVersion: 'offline app — no server',
      environment: 'On-device',
      memoryUsageMb: memoryMb,
    },
  };
}
