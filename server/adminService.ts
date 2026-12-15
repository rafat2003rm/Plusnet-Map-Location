import { randomUUID } from 'node:crypto';
import {
  DEFAULT_ADMIN_PERMISSIONS,
  PERMISSIONS,
  hasPermission,
  sanitizeAssignedPermissions,
  type Permission,
  type Role,
} from '../shared/auth.js';
import type { AuditEntry, DashboardData, DashboardStats, SecurityAlert } from '../shared/admin.js';
import type { AuthenticatedContext } from './authService.js';
import type { AppDatabase } from './database.js';
import { HttpError, badRequest, conflict, forbidden, notFound } from './errors.js';
import {
  countActiveSuperAdmins,
  countActiveSessions,
  countAuditActionsSince,
  countLocations,
  countUsers,
  deleteSessionsForUser,
  deleteUserRow,
  findAdminUserViewById,
  findUserById,
  findUserByUsername,
  getUserStats,
  insertAuditRow,
  insertUser,
  listAuditRows,
  listLockedAccounts,
  listLoginActivity,
  listUsers,
  toPublicUser,
  updateUserPasswordRow,
  updateUserRow,
  type AdminUserView,
  type UserListFilters,
} from './repositories.js';
import {
  asRecord,
  assertPasswordPolicy,
  validateBoolean,
  validateDisplayName,
  validateEmail,
  validateLimit,
  validatePermissions,
  validateRole,
  validateSearch,
  validateUsername,
  validateRoleFilter,
  validateStatusFilter,
} from './validation.js';
import type { ActorMeta } from './locationService.js';

const DAY_MS = 24 * 60 * 60 * 1000;
const ROLE_VALUES = new Set(['SUPER_ADMIN', 'ADMIN', 'USER']);

function hasOwn(record: Record<string, unknown>, key: string): boolean {
  return Object.prototype.hasOwnProperty.call(record, key);
}

export interface CreateUserInput {
  username: string;
  displayName: string;
  email: string | null;
  role: Role;
  permissions: Permission[];
  password: string;
}

export class AdminService {
  private readonly appDb: AppDatabase;

  constructor(appDb: AppDatabase) {
    this.appDb = appDb;
  }

  private get db() {
    return this.appDb.db;
  }

  private assertSuperAdmin(context: AuthenticatedContext): void {
    if (context.user.role !== 'SUPER_ADMIN') {
      throw forbidden('Only a Super Admin can perform this action.');
    }
  }

  listUsers(context: AuthenticatedContext, query: Record<string, unknown>): AdminUserView[] {
    if (!hasPermission(context.user, PERMISSIONS.USERS_VIEW)) {
      throw forbidden('You are not authorized to view users.');
    }
    const filters: UserListFilters = {
      search: validateSearch(query.search),
      role: validateRoleFilter(query.role),
      status: validateStatusFilter(query.status),
    };
    return listUsers(this.db, filters);
  }

  async createUser(
    context: AuthenticatedContext,
    body: unknown,
    meta: ActorMeta,
  ): Promise<AdminUserView> {
    this.assertSuperAdmin(context);
    const record = asRecord(body);
    const username = validateUsername(record.username);
    const displayName = validateDisplayName(record.displayName);
    const email = validateEmail(record.email);
    const role = record.role === undefined ? 'USER' : validateRole(record.role);
    let permissions: Permission[];
    if (role === 'ADMIN') {
      permissions =
        record.permissions === undefined
          ? [...DEFAULT_ADMIN_PERMISSIONS]
          : validatePermissions(record.permissions);
    } else {
      if (record.permissions !== undefined) {
        if (!Array.isArray(record.permissions) || record.permissions.length > 0) {
          throw badRequest('Permissions can only be assigned to the ADMIN role.');
        }
      }
      permissions = [];
    }
    if (findUserByUsername(this.db, username)) {
      throw conflict('That username is already taken.');
    }
    const password = assertPasswordPolicy(record.password, { username });
    const authServiceHash = await this.hashWithConfiguredCost(password);
    const now = Date.now();
    const id = randomUUID();

    try {
      this.appDb.transaction(() => {
        insertUser(this.db, {
          id,
          username,
          displayName,
          email,
          role,
          permissions: sanitizeAssignedPermissions(role, permissions),
          passwordHash: authServiceHash,
          isActive: true,
          mustChangePassword: true,
          now,
        });
        insertAuditRow(this.db, {
          userId: context.user.id,
          username: context.user.username,
          action: 'admin.user_created',
          targetType: 'user',
          targetId: id,
          detail: `Created ${role} account @${username}; password change required at first sign-in.`,
          ip: meta.ip,
          userAgent: meta.userAgent,
          createdAt: now,
        });
      });
    } catch (error) {
      if (error instanceof Error && /UNIQUE constraint failed/i.test(error.message)) {
        throw conflict('That username is already taken.');
      }
      throw error;
    }
    const view = findAdminUserViewById(this.db, id);
    if (!view) throw new HttpError(500, 'INTERNAL_ERROR', 'User could not be loaded after creation.');
    return view;
  }

  private async hashWithConfiguredCost(password: string): Promise<string> {
    const bcrypt = (await import('bcryptjs')).default;
    return bcrypt.hash(password, this.appDb.config.bcryptRounds);
  }

  updateUser(
    context: AuthenticatedContext,
    targetId: string,
    body: unknown,
    meta: ActorMeta,
  ): AdminUserView {
    this.assertSuperAdmin(context);
    const target = findUserById(this.db, targetId);
    if (!target) throw notFound('User not found.');
    const existing = toPublicUser(target);
    const record = asRecord(body);
    const changed: string[] = [];

    let username = existing.username;
    if (hasOwn(record, 'username')) {
      const nextUsername = validateUsername(record.username);
      if (nextUsername !== existing.username) {
        const clash = findUserByUsername(this.db, nextUsername);
        if (clash && clash.id !== targetId) throw conflict('That username is already taken.');
        username = nextUsername;
        changed.push('username');
      }
    }

    let displayName = existing.displayName;
    if (hasOwn(record, 'displayName')) {
      const nextName = validateDisplayName(record.displayName);
      if (nextName !== existing.displayName) {
        displayName = nextName;
        changed.push('displayName');
      }
    }

    let email = existing.email;
    if (hasOwn(record, 'email')) {
      const nextEmail = validateEmail(record.email);
      if (nextEmail !== existing.email) {
        email = nextEmail;
        changed.push('email');
      }
    }

    let role = existing.role;
    if (hasOwn(record, 'role')) {
      const nextRole = validateRole(record.role);
      if (nextRole !== existing.role) {
        role = nextRole;
        changed.push('role');
      }
    }

    let isActive = existing.isActive;
    if (hasOwn(record, 'isActive')) {
      const nextActive = validateBoolean(record.isActive, 'isActive');
      if (nextActive !== existing.isActive) {
        isActive = nextActive;
        changed.push('isActive');
      }
    }

    let permissions = [...existing.assignedPermissions];
    if (hasOwn(record, 'permissions')) {
      if (role !== 'ADMIN') {
        if (!Array.isArray(record.permissions) || record.permissions.length > 0) {
          throw badRequest('Permissions can only be assigned to the ADMIN role.');
        }
        permissions = [];
      } else {
        permissions = validatePermissions(record.permissions);
      }
      if (JSON.stringify(permissions) !== JSON.stringify(existing.assignedPermissions)) {
        changed.push('permissions');
      }
    } else if (role !== existing.role) {
      permissions = role === 'ADMIN' ? [...DEFAULT_ADMIN_PERMISSIONS] : [];
      changed.push('permissions');
    }
    permissions = sanitizeAssignedPermissions(role, permissions);

    if (targetId === context.user.id) {
      if (role !== existing.role) throw badRequest('You cannot change your own role.');
      if (!isActive) throw badRequest('You cannot deactivate your own account.');
    }

    const removesActiveSuperAdmin =
      existing.role === 'SUPER_ADMIN' &&
      existing.isActive &&
      (role !== 'SUPER_ADMIN' || !isActive);
    if (removesActiveSuperAdmin && countActiveSuperAdmins(this.db, targetId) === 0) {
      throw conflict('At least one active Super Admin must remain.');
    }

    if (changed.length === 0) {
      return findAdminUserViewById(this.db, targetId) ?? { ...existing, locationCount: 0 };
    }

    const now = Date.now();
    this.appDb.transaction(() => {
      updateUserRow(this.db, targetId, {
        username,
        displayName,
        email,
        role,
        permissions,
        isActive,
        mustChangePassword: existing.mustChangePassword,
        updatedAt: now,
      });
      if (!isActive && existing.isActive) {
        deleteSessionsForUser(this.db, targetId);
      }
      insertAuditRow(this.db, {
        userId: context.user.id,
        username: context.user.username,
        action: 'admin.user_updated',
        targetType: 'user',
        targetId,
        detail: `Updated @${username} (fields: ${changed.join(', ')}).`,
        ip: meta.ip,
        userAgent: meta.userAgent,
        createdAt: now,
      });
    });
    const view = findAdminUserViewById(this.db, targetId);
    if (!view) throw notFound('User not found.');
    return view;
  }

  async resetPassword(
    context: AuthenticatedContext,
    targetId: string,
    body: unknown,
    meta: ActorMeta,
  ): Promise<void> {
    this.assertSuperAdmin(context);
    if (targetId === context.user.id) {
      throw badRequest('Use your profile page to change your own password.');
    }
    const target = findUserById(this.db, targetId);
    if (!target) throw notFound('User not found.');
    const record = asRecord(body);
    const newPassword = assertPasswordPolicy(record.newPassword, { username: target.username });
    const hash = await this.hashWithConfiguredCost(newPassword);
    const now = Date.now();
    this.appDb.transaction(() => {
      updateUserPasswordRow(this.db, targetId, hash, true, now);
      deleteSessionsForUser(this.db, targetId);
      insertAuditRow(this.db, {
        userId: context.user.id,
        username: context.user.username,
        action: 'admin.password_reset',
        targetType: 'user',
        targetId,
        detail: `Password reset for @${target.username}; the user must choose a new password at next sign-in.`,
        ip: meta.ip,
        userAgent: meta.userAgent,
        createdAt: now,
      });
    });
  }

  setUserStatus(
    context: AuthenticatedContext,
    targetId: string,
    body: unknown,
    meta: ActorMeta,
  ): AdminUserView {
    this.assertSuperAdmin(context);
    const target = findUserById(this.db, targetId);
    if (!target) throw notFound('User not found.');
    const record = asRecord(body);
    const nextActive = validateBoolean(record.isActive, 'isActive');
    if (targetId === context.user.id && !nextActive) {
      throw badRequest('You cannot deactivate your own account.');
    }
    if (
      !nextActive &&
      target.role === 'SUPER_ADMIN' &&
      target.is_active === 1 &&
      countActiveSuperAdmins(this.db, targetId) === 0
    ) {
      throw conflict('At least one active Super Admin must remain.');
    }
    const now = Date.now();
    this.appDb.transaction(() => {
      updateUserRow(this.db, targetId, {
        username: target.username,
        displayName: target.display_name,
        email: target.email,
        role: target.role as Role,
        permissions: sanitizeAssignedPermissions(
          target.role as Role,
          JSON.parse(target.permissions || '[]') as string[],
        ),
        isActive: nextActive,
        mustChangePassword: target.must_change_password === 1,
        updatedAt: now,
      });
      if (!nextActive) deleteSessionsForUser(this.db, targetId);
      insertAuditRow(this.db, {
        userId: context.user.id,
        username: context.user.username,
        action: nextActive ? 'admin.user_activated' : 'admin.user_deactivated',
        targetType: 'user',
        targetId,
        detail: `${nextActive ? 'Activated' : 'Deactivated'} @${target.username}${nextActive ? '' : ' and revoked all sessions'}.`,
        ip: meta.ip,
        userAgent: meta.userAgent,
        createdAt: now,
      });
    });
    const view = findAdminUserViewById(this.db, targetId);
    if (!view) throw notFound('User not found.');
    return view;
  }

  deleteUser(context: AuthenticatedContext, targetId: string, meta: ActorMeta): void {
    this.assertSuperAdmin(context);
    const target = findUserById(this.db, targetId);
    if (!target) throw notFound('User not found.');
    if (targetId === context.user.id) {
      throw badRequest('You cannot delete your own account.');
    }
    if (
      target.role === 'SUPER_ADMIN' &&
      target.is_active === 1 &&
      countActiveSuperAdmins(this.db, targetId) === 0
    ) {
      throw conflict('At least one active Super Admin must remain.');
    }
    const now = Date.now();
    this.appDb.transaction(() => {
      deleteUserRow(this.db, targetId);
      insertAuditRow(this.db, {
        userId: context.user.id,
        username: context.user.username,
        action: 'admin.user_deleted',
        targetType: 'user',
        targetId,
        detail: `Deleted @${target.username} (${target.role}); their saved locations were removed.`,
        ip: meta.ip,
        userAgent: meta.userAgent,
        createdAt: now,
      });
    });
  }

  listActivity(context: AuthenticatedContext, query: Record<string, unknown>): AuditEntry[] {
    if (!hasPermission(context.user, PERMISSIONS.AUDIT_VIEW)) {
      throw forbidden('You are not authorized to view the audit log.');
    }
    const limit = validateLimit(query.limit, 100, 500);
    const search = validateSearch(query.search);
    let action: string | undefined;
    if (query.action !== undefined && query.action !== null && query.action !== '') {
      if (typeof query.action !== 'string' || !ROLE_VALUES.has(query.action.toUpperCase())) {
        if (typeof query.action !== 'string' || !/^[a-z0-9_.]{1,64}$/i.test(query.action)) {
          throw badRequest('Action filter is invalid.');
        }
      }
      action = query.action;
    }
    return listAuditRows(this.db, { limit, search, action });
  }

  getDashboard(context: AuthenticatedContext): DashboardData {
    if (!hasPermission(context.user, PERMISSIONS.DASHBOARD_VIEW)) {
      throw forbidden('You are not authorized to view the dashboard.');
    }
    const now = Date.now();
    const since = now - DAY_MS;
    const userStats = getUserStats(this.db);
    const stats: DashboardStats = {
      totalUsers: userStats.total,
      activeUsers: userStats.active,
      disabledUsers: userStats.disabled,
      totalSavedLocations: countLocations(this.db),
      superAdmins: userStats.superAdmins,
      admins: userStats.admins,
      regularUsers: userStats.users,
      pendingPasswordChanges: userStats.pendingPasswordChange,
      activeSessions: countActiveSessions(this.db, now),
    };

    const securityAlerts: SecurityAlert[] = [];
    const failedLogins = countAuditActionsSince(this.db, 'auth.login.failed', since);
    if (failedLogins > 0) {
      securityAlerts.push({
        id: 'failed-logins',
        severity: failedLogins >= 10 ? 'critical' : 'warning',
        title: `${failedLogins} failed login attempt${failedLogins === 1 ? '' : 's'} in the last 24 hours`,
        detail:
          failedLogins >= 10
            ? 'Unusual volume of failed sign-ins. Review login activity and consider locking affected accounts.'
            : 'Review the login activity below to confirm these attempts were expected.',
        at: now,
      });
    }
    const locked = listLockedAccounts(this.db, now);
    if (locked.length > 0) {
      const usernames = Array.from(
        new Set(locked.map((row) => row.key.slice(row.key.indexOf('|') + 1))),
      ).slice(0, 5);
      securityAlerts.push({
        id: 'locked-accounts',
        severity: 'warning',
        title: `${locked.length} login lockout${locked.length === 1 ? '' : 's'} currently active`,
        detail: `Temporarily locked: ${usernames.join(', ')}${locked.length > usernames.length ? '…' : ''}.`,
        at: Math.max(...locked.map((row) => row.locked_until ?? now)),
      });
    }
    if (stats.pendingPasswordChanges > 0) {
      securityAlerts.push({
        id: 'pending-password-change',
        severity: 'info',
        title: `${stats.pendingPasswordChanges} account${stats.pendingPasswordChanges === 1 ? '' : 's'} must change password`,
        detail: 'These accounts cannot use the application until they set a new password.',
        at: now,
      });
    }
    if (stats.disabledUsers > 0) {
      securityAlerts.push({
        id: 'disabled-users',
        severity: 'info',
        title: `${stats.disabledUsers} disabled account${stats.disabledUsers === 1 ? '' : 's'}`,
        detail: 'Disabled accounts cannot sign in and all their sessions were revoked.',
        at: now,
      });
    }

    let databaseStatus = 'ok';
    try {
      const check = this.db.prepare('PRAGMA quick_check').get() as unknown as Record<string, string>;
      const value = check.quick_check ?? Object.values(check)[0] ?? 'unknown';
      databaseStatus = String(value);
    } catch {
      databaseStatus = 'error';
    }
    const healthy = databaseStatus === 'ok';
    const memory = process.memoryUsage();

    return {
      generatedAt: now,
      stats,
      recentActivity: listAuditRows(this.db, { limit: 12 }),
      loginActivity: listLoginActivity(this.db, 12),
      securityAlerts,
      systemHealth: {
        status: healthy ? 'healthy' : 'degraded',
        database: databaseStatus,
        checkedAt: now,
        uptimeSeconds: Math.round(process.uptime()),
        nodeVersion: process.version,
        environment: this.appDb.config.nodeEnv,
        memoryUsageMb: Math.round(memory.rss / (1024 * 1024)),
      },
    };
  }
}

export function adminUserCount(db: AppDatabase): number {
  return countUsers(db.db);
}
