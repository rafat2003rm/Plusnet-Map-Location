/**
 * Shared authentication/authorization contracts used by both the browser app
 * and the Node API. This module is dependency-free so it can be imported by
 * the Vite bundle and the server without pulling Node-only code into the UI.
 */

export const ROLES = ['SUPER_ADMIN', 'ADMIN', 'USER'] as const;
export type Role = (typeof ROLES)[number];

export const ROLE_LABELS: Record<Role, string> = {
  SUPER_ADMIN: 'Super Admin',
  ADMIN: 'Admin',
  USER: 'User',
};

export const PERMISSIONS = {
  LOCATIONS_OWN: 'locations.own',
  EXPORTS_OWN: 'exports.own',
  PROFILE_MANAGE: 'profile.manage',
  DASHBOARD_VIEW: 'dashboard.view',
  USERS_VIEW: 'users.view',
  LOCATIONS_VIEW_ALL: 'locations.view_all',
  LOCATIONS_MANAGE_ALL: 'locations.manage_all',
  EXPORTS_ALL: 'exports.all',
  AUDIT_VIEW: 'audit.view',
  USERS_MANAGE: 'users.manage',
  ROLES_MANAGE: 'roles.manage',
  SYSTEM_MANAGE: 'system.manage',
} as const;

export type Permission = (typeof PERMISSIONS)[keyof typeof PERMISSIONS];

export interface PermissionDefinition {
  key: Permission;
  label: string;
  description: string;
  /** Only a Super Admin can be granted this permission. */
  superAdminOnly: boolean;
  /** Can be assigned to an ADMIN account by a Super Admin. */
  assignableToAdmin: boolean;
}

export const PERMISSION_DEFINITIONS: readonly PermissionDefinition[] = [
  {
    key: PERMISSIONS.LOCATIONS_OWN,
    label: 'Own locations',
    description: 'Create, edit, delete and view their own saved locations and notes.',
    superAdminOnly: false,
    assignableToAdmin: false,
  },
  {
    key: PERMISSIONS.EXPORTS_OWN,
    label: 'Export own data',
    description: 'Export their own authorized location records to PDF and CSV.',
    superAdminOnly: false,
    assignableToAdmin: false,
  },
  {
    key: PERMISSIONS.PROFILE_MANAGE,
    label: 'Manage own profile',
    description: 'Change their own password and review their account.',
    superAdminOnly: false,
    assignableToAdmin: false,
  },
  {
    key: PERMISSIONS.DASHBOARD_VIEW,
    label: 'View dashboard',
    description: 'View aggregate user, location, activity and system-health metrics.',
    superAdminOnly: false,
    assignableToAdmin: true,
  },
  {
    key: PERMISSIONS.USERS_VIEW,
    label: 'View user directory',
    description: 'Read the user list, roles, status, creation dates and last-login information.',
    superAdminOnly: false,
    assignableToAdmin: true,
  },
  {
    key: PERMISSIONS.LOCATIONS_VIEW_ALL,
    label: 'View all locations',
    description: "View every user's saved locations. Explicitly authorizes cross-user read access.",
    superAdminOnly: false,
    assignableToAdmin: true,
  },
  {
    key: PERMISSIONS.EXPORTS_ALL,
    label: 'Export all locations',
    description: 'Export all authorized location records, including other users’ records.',
    superAdminOnly: false,
    assignableToAdmin: true,
  },
  {
    key: PERMISSIONS.AUDIT_VIEW,
    label: 'View audit log',
    description: 'View account activity, login activity and security events.',
    superAdminOnly: false,
    assignableToAdmin: true,
  },
  {
    key: PERMISSIONS.LOCATIONS_MANAGE_ALL,
    label: 'Manage all locations',
    description: "Edit or delete any user's saved locations. Reserved for Super Admin.",
    superAdminOnly: true,
    assignableToAdmin: false,
  },
  {
    key: PERMISSIONS.USERS_MANAGE,
    label: 'Manage users',
    description: 'Create, edit, deactivate and delete users and reset passwords.',
    superAdminOnly: true,
    assignableToAdmin: false,
  },
  {
    key: PERMISSIONS.ROLES_MANAGE,
    label: 'Manage roles & permissions',
    description: 'Assign roles and account permissions.',
    superAdminOnly: true,
    assignableToAdmin: false,
  },
  {
    key: PERMISSIONS.SYSTEM_MANAGE,
    label: 'System configuration',
    description: 'Access reserved system configuration functions.',
    superAdminOnly: true,
    assignableToAdmin: false,
  },
] as const;

export const ALL_PERMISSIONS: readonly Permission[] = PERMISSION_DEFINITIONS.map(
  (definition) => definition.key,
);

/** Permissions that every authenticated account implicitly holds. */
export const BASE_PERMISSIONS: readonly Permission[] = [
  PERMISSIONS.LOCATIONS_OWN,
  PERMISSIONS.EXPORTS_OWN,
  PERMISSIONS.PROFILE_MANAGE,
];

/** Permissions a Super Admin may grant to an ADMIN account. */
export const ADMIN_ASSIGNABLE_PERMISSIONS: readonly Permission[] = PERMISSION_DEFINITIONS.filter(
  (definition) => definition.assignableToAdmin,
).map((definition) => definition.key);

/** Sensible starting point for a newly created ADMIN account. */
export const DEFAULT_ADMIN_PERMISSIONS: readonly Permission[] = [
  PERMISSIONS.DASHBOARD_VIEW,
  PERMISSIONS.USERS_VIEW,
];

export const PASSWORD_MIN_LENGTH = 10;
/** bcrypt only considers the first 72 bytes; reject longer secrets. */
export const PASSWORD_MAX_BYTES = 72;
export const USERNAME_MIN_LENGTH = 3;
export const USERNAME_MAX_LENGTH = 32;
export const DISPLAY_NAME_MAX_LENGTH = 80;
export const EMAIL_MAX_LENGTH = 254;

export interface PublicUser {
  id: string;
  username: string;
  displayName: string;
  email: string | null;
  role: Role;
  /** Effective permissions, including implicit own-data access. */
  permissions: Permission[];
  /** Extra permissions stored for this account (used by the admin editor). */
  assignedPermissions: Permission[];
  isActive: boolean;
  mustChangePassword: boolean;
  createdAt: number;
  updatedAt: number;
  lastLoginAt: number | null;
  lastLoginIp: string | null;
  passwordChangedAt: number | null;
}

export interface SessionInfo {
  remember: boolean;
  expiresAt: number;
  idleExpiresAt: number;
  csrfToken: string;
}

export interface AuthResponse {
  user: PublicUser;
  session: SessionInfo;
}

export interface UserListResponse {
  users: PublicUser[];
}

export interface ApiErrorBody {
  error: {
    code: string;
    message: string;
    details?: unknown;
  };
}

export function isRole(value: unknown): value is Role {
  return typeof value === 'string' && (ROLES as readonly string[]).includes(value);
}

function uniquePermissions(values: readonly string[]): Permission[] {
  const allowed = new Set<string>(ALL_PERMISSIONS);
  const seen = new Set<Permission>();
  const result: Permission[] = [];
  for (const value of values) {
    if (allowed.has(value) && !seen.has(value as Permission)) {
      seen.add(value as Permission);
      result.push(value as Permission);
    }
  }
  return result;
}

/**
 * Effective permissions for a role. A SUPER_ADMIN implicitly holds every
 * permission; an ADMIN holds the explicitly assigned subset of admin-grantable
 * permissions plus base own-data permissions; a USER holds only base rights.
 */
export function effectivePermissions(
  role: Role,
  assigned: readonly string[],
): Permission[] {
  if (role === 'SUPER_ADMIN') return [...ALL_PERMISSIONS];
  if (role === 'ADMIN') {
    const allowed = new Set<string>(ADMIN_ASSIGNABLE_PERMISSIONS);
    const assignedSafe = uniquePermissions(assigned).filter((permission) =>
      allowed.has(permission),
    );
    return uniquePermissions([...BASE_PERMISSIONS, ...assignedSafe]);
  }
  return [...BASE_PERMISSIONS];
}

/** Sanitize permissions before storing them for a given role. */
export function sanitizeAssignedPermissions(
  role: Role,
  input: readonly string[] | undefined,
): Permission[] {
  if (role === 'SUPER_ADMIN') return [];
  if (role === 'USER') return [];
  const allowed = new Set<string>(ADMIN_ASSIGNABLE_PERMISSIONS);
  return uniquePermissions(input ?? []).filter((permission) => allowed.has(permission));
}

export function hasPermission(
  user: Pick<PublicUser, 'role' | 'permissions'> | null | undefined,
  permission: Permission,
): boolean {
  if (!user) return false;
  if (user.role === 'SUPER_ADMIN') return true;
  return user.permissions.includes(permission);
}

export function canViewAllLocations(user: Pick<PublicUser, 'role' | 'permissions'> | null): boolean {
  return hasPermission(user, PERMISSIONS.LOCATIONS_VIEW_ALL);
}

export function canExportAll(user: Pick<PublicUser, 'role' | 'permissions'> | null): boolean {
  return hasPermission(user, PERMISSIONS.EXPORTS_ALL);
}

export function canManageAllLocations(
  user: Pick<PublicUser, 'role' | 'permissions'> | null,
): boolean {
  return hasPermission(user, PERMISSIONS.LOCATIONS_MANAGE_ALL);
}
