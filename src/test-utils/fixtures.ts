import {
  effectivePermissions,
  type Permission,
  type PublicUser,
  type Role,
  type SessionInfo,
} from '../../shared/auth';
import type { AdminUser, DashboardData } from '../../shared/admin';
import type { SavedLocation } from '../types/location';

export const FIXED_NOW = new Date(2026, 11, 15, 12, 0, 0).getTime();

export function makeUser(overrides: Partial<PublicUser> = {}): PublicUser {
  const role: Role = overrides.role ?? 'USER';
  const assignedPermissions: Permission[] =
    overrides.assignedPermissions ?? overrides.permissions ?? [];
  const permissions = overrides.permissions ?? effectivePermissions(role, assignedPermissions);
  return {
    id: 'user-1',
    username: 'jane',
    displayName: 'Jane Doe',
    email: 'jane@example.com',
    role,
    permissions,
    assignedPermissions,
    isActive: true,
    mustChangePassword: false,
    createdAt: FIXED_NOW - 86_400_000,
    updatedAt: FIXED_NOW - 86_400_000,
    lastLoginAt: null,
    lastLoginIp: null,
    passwordChangedAt: null,
    ...overrides,
  };
}

export function makeAdminUser(overrides: Partial<AdminUser> = {}): AdminUser {
  return { ...makeUser(overrides), locationCount: overrides.locationCount ?? 0 };
}

export function makeSession(overrides: Partial<SessionInfo> = {}): SessionInfo {
  return {
    remember: false,
    expiresAt: Date.now() + 8 * 60 * 60 * 1000,
    idleExpiresAt: Date.now() + 30 * 60 * 1000,
    csrfToken: 'csrf-session-token-1234567890',
    ...overrides,
  };
}

export function makeLocation(overrides: Partial<SavedLocation> = {}): SavedLocation {
  return {
    id: 'loc-1',
    userId: 'user-1',
    title: 'Dhaka Office',
    lat: 23.810331,
    lng: 90.412531,
    address: 'Road 5, Dhanmondi, Dhaka',
    notes: 'Meet reception at gate 2',
    createdAt: FIXED_NOW,
    updatedAt: FIXED_NOW,
    ...overrides,
  };
}

export function makeDashboardData(overrides: Partial<DashboardData> = {}): DashboardData {
  return {
    generatedAt: FIXED_NOW,
    stats: {
      totalUsers: 4,
      activeUsers: 3,
      disabledUsers: 1,
      totalSavedLocations: 12,
      superAdmins: 1,
      admins: 1,
      regularUsers: 2,
      pendingPasswordChanges: 1,
      activeSessions: 2,
    },
    recentActivity: [],
    loginActivity: [],
    securityAlerts: [],
    systemHealth: {
      status: 'healthy',
      database: 'ok',
      checkedAt: FIXED_NOW,
      uptimeSeconds: 3725,
      nodeVersion: '22.0.0',
      environment: 'test',
      memoryUsageMb: 64,
    },
    ...overrides,
  };
}
