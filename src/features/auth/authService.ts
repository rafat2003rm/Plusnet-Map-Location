/**
 * Local authentication service — the device is the identity provider.
 *
 * Everything runs against Dexie/IndexedDB: no server, no cookies, no CSRF
 * tokens (there is no cross-origin request surface anymore). Sessions are
 * random IDs stored in IndexedDB; only the current session ID is kept in
 * localStorage so a restart can restore it. Passwords are PBKDF2-hashed
 * (see passwordCrypto), login attempts are rate-limited with lockout, and
 * idle sessions auto-lock (30 min, or 24 h when "remember me" is used).
 *
 * SECURITY LIMIT (see SECURITY_PRIVACY.md): accounts exist only on this
 * device. Anyone who fully controls a rooted/compromised device can read
 * the local database; local auth protects casual access, not a hostile
 * device owner.
 */
import {
  DISPLAY_NAME_MAX_LENGTH,
  EMAIL_MAX_LENGTH,
  USERNAME_MAX_LENGTH,
  USERNAME_MIN_LENGTH,
  effectivePermissions,
  sanitizeAssignedPermissions,
  type Permission,
  type PublicUser,
  type Role,
  type SessionInfo,
} from '../../../shared/auth';
import { logAudit } from '../../core/application/audit';
import { getDb, requestPersistentStorage, type StoredUser } from '../../core/database/db';
import { LocalError, validationError } from '../../core/security/errors';
import { hashPassword, randomId, verifyPassword } from '../../core/security/passwordCrypto';
import { getPasswordChecks, isPasswordLocallyValid } from '../../lib/passwordPolicy';

export const SESSION_STORAGE_KEY = 'ocl-session-id';
const MAX_FAILED_LOGINS = 5;
const LOCK_MINUTES = 15;
const SESSION_ABSOLUTE_MINUTES = 8 * 60;
const SESSION_IDLE_MINUTES = 30;
const REMEMBER_ABSOLUTE_DAYS = 7;
const REMEMBER_IDLE_HOURS = 24;

const USERNAME_PATTERN = /^[A-Za-z0-9._-]+$/;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export interface AuthServiceResult {
  user: PublicUser;
  session: SessionInfo;
}

/** Map a stored user row to the public (hash-free) shape used by the UI. */
export function toPublicUser(row: StoredUser): PublicUser {
  return {
    id: row.id,
    username: row.username,
    displayName: row.displayName,
    email: row.email,
    role: row.role,
    permissions: effectivePermissions(row.role, row.assignedPermissions),
    assignedPermissions: [...row.assignedPermissions] as Permission[],
    isActive: row.isActive,
    mustChangePassword: row.mustChangePassword,
    createdAt: row.createdAt,
    updatedAt: row.updatedAt,
    lastLoginAt: row.lastLoginAt,
    lastLoginIp: null,
    passwordChangedAt: row.passwordChangedAt,
  };
}

export function normalizeUsername(value: string): string {
  return value.trim();
}

export function validateUsername(value: string): string {
  const username = normalizeUsername(value);
  if (username.length < USERNAME_MIN_LENGTH || username.length > USERNAME_MAX_LENGTH) {
    throw validationError(`Username must be between ${USERNAME_MIN_LENGTH} and ${USERNAME_MAX_LENGTH} characters.`);
  }
  if (!USERNAME_PATTERN.test(username)) {
    throw validationError('Username may only contain letters, numbers, dots, underscores and hyphens.');
  }
  return username;
}

export function validateDisplayName(value: string): string {
  const displayName = value.trim().replace(/\s+/g, ' ');
  if (!displayName) throw validationError('Please enter a display name.');
  if (displayName.length > DISPLAY_NAME_MAX_LENGTH) {
    throw validationError(`Display name must be ${DISPLAY_NAME_MAX_LENGTH} characters or fewer.`);
  }
  return displayName;
}

export function validateEmail(value: string | null | undefined): string | null {
  const email = (value ?? '').trim();
  if (!email) return null;
  if (email.length > EMAIL_MAX_LENGTH || !EMAIL_PATTERN.test(email)) {
    throw validationError('Please enter a valid email address, or leave it blank.');
  }
  return email;
}

export function validatePasswordPolicy(password: string, username: string): void {
  if (!isPasswordLocallyValid(getPasswordChecks(password, username))) {
    throw validationError('Your password does not meet the requirements: at least 10 characters, at least one letter and one number, and different from your username.');
  }
}

function sessionInfo(row: { remember: boolean; expiresAt: number; idleExpiresAt: number }): SessionInfo {
  return { remember: row.remember, expiresAt: row.expiresAt, idleExpiresAt: row.idleExpiresAt, csrfToken: '' };
}

function storeCurrentSessionId(id: string | null): void {
  try {
    if (id) window.localStorage.setItem(SESSION_STORAGE_KEY, id);
    else window.localStorage.removeItem(SESSION_STORAGE_KEY);
  } catch {
    /* storage unavailable — session simply will not survive a restart */
  }
}

function readCurrentSessionId(): string | null {
  try {
    return window.localStorage.getItem(SESSION_STORAGE_KEY);
  } catch {
    return null;
  }
}

/**
 * Dev/test-only seed: when the database is empty AND we are running a dev
 * build (Vite DEV / MODE=test) or the operator explicitly opted in with
 * VITE_ENABLE_DEV_SEED_ADMIN=true, create admin/admin123 with a forced
 * password change. Production builds never take this path — they show the
 * first-run Super Admin setup screen instead (no universal backdoor).
 */
export function shouldSeedDevAdmin(): boolean {
  const env = (import.meta as { env?: Record<string, unknown> }).env ?? {};
  return env.DEV === true || env.MODE === 'test' || env.VITE_ENABLE_DEV_SEED_ADMIN === 'true';
}

export const DEV_SEED_USERNAME = 'admin';
export const DEV_SEED_PASSWORD = 'admin123'; // development/QA only — forced change at first login

async function createUserRow(input: {
  username: string;
  displayName: string;
  email: string | null;
  role: Role;
  assignedPermissions: string[];
  passwordHash: string;
  mustChangePassword: boolean;
}): Promise<StoredUser> {
  const now = Date.now();
  const row: StoredUser = {
    id: randomId(),
    username: input.username,
    usernameLower: input.username.toLowerCase(),
    displayName: input.displayName,
    email: input.email,
    role: input.role,
    assignedPermissions: sanitizeAssignedPermissions(input.role, input.assignedPermissions),
    passwordHash: input.passwordHash,
    isActive: true,
    mustChangePassword: input.mustChangePassword,
    failedLoginCount: 0,
    lockedUntil: null,
    createdAt: now,
    updatedAt: now,
    lastLoginAt: null,
    passwordChangedAt: null,
  };
  await getDb().users.add(row);
  return row;
}

/**
 * Initialise local storage: request persistence, then seed the dev admin
 * when appropriate. Returns true when a first-run Super Admin setup is
 * still required (no users exist and no dev seed applies).
 */
export async function bootstrapLocalAuth(): Promise<{ needsSetup: boolean }> {
  void requestPersistentStorage();
  const count = await getDb().users.count();
  if (count > 0) return { needsSetup: false };
  if (shouldSeedDevAdmin()) {
    const passwordHash = await hashPassword(DEV_SEED_PASSWORD);
    const row = await createUserRow({
      username: DEV_SEED_USERNAME,
      displayName: 'Administrator',
      email: null,
      role: 'SUPER_ADMIN',
      assignedPermissions: [],
      passwordHash,
      mustChangePassword: true,
    });
    await logAudit({ userId: row.id, username: row.username, action: 'system.seeded_dev_admin', targetType: 'user', targetId: row.id, detail: 'Development admin seeded (forced password change).' });
    return { needsSetup: false };
  }
  return { needsSetup: true };
}

/** Create the first Super Admin during first-run setup (only when no users exist). */
export async function createFirstSuperAdmin(input: {
  username: string;
  displayName: string;
  email?: string;
  password: string;
}): Promise<AuthServiceResult> {
  const count = await getDb().users.count();
  if (count > 0) throw new LocalError('Setup has already been completed on this device.', { status: 403, code: 'FORBIDDEN' });
  const username = validateUsername(input.username);
  const displayName = validateDisplayName(input.displayName);
  const email = validateEmail(input.email);
  validatePasswordPolicy(input.password, username);
  const passwordHash = await hashPassword(input.password);
  const row = await createUserRow({ username, displayName, email, role: 'SUPER_ADMIN', assignedPermissions: [], passwordHash, mustChangePassword: false });
  row.passwordChangedAt = Date.now();
  await getDb().users.update(row.id, { passwordChangedAt: row.passwordChangedAt });
  await logAudit({ userId: row.id, username: row.username, action: 'system.first_super_admin_created', targetType: 'user', targetId: row.id, detail: 'First Super Admin created during first-run setup.' });
  return startSession(row, false);
}

async function startSession(row: StoredUser, remember: boolean): Promise<AuthServiceResult> {
  const now = Date.now();
  const expiresAt = now + (remember ? REMEMBER_ABSOLUTE_DAYS * 86_400_000 : SESSION_ABSOLUTE_MINUTES * 60_000);
  const idleExpiresAt = now + (remember ? REMEMBER_IDLE_HOURS * 3_600_000 : SESSION_IDLE_MINUTES * 60_000);
  const sessionId = randomId();
  await getDb().sessions.add({ id: sessionId, userId: row.id, remember, createdAt: now, expiresAt, idleExpiresAt, lastActivityAt: now });
  storeCurrentSessionId(sessionId);
  return { user: toPublicUser(row), session: sessionInfo({ remember, expiresAt, idleExpiresAt }) };
}

/** Local login with attempt limiting + temporary lockout. */
export async function login(input: { username: string; password: string; remember: boolean }): Promise<AuthServiceResult> {
  const username = normalizeUsername(input.username ?? '');
  if (!username || !input.password) throw validationError('Enter your username and password.');
  const row = await getDb().users.where('usernameLower').equals(username.toLowerCase()).first();
  const now = Date.now();

  if (row?.lockedUntil && row.lockedUntil > now) {
    const retryAfterSeconds = Math.ceil((row.lockedUntil - now) / 1000);
    throw new LocalError('Too many failed sign-in attempts. This account is temporarily locked.', {
      status: 429, code: 'ACCOUNT_LOCKED', retryAfterSeconds,
    });
  }

  // Unknown user, inactive account and wrong password share one generic
  // message so the app does not reveal which accounts exist.
  const invalid = () => new LocalError('Invalid username or password.', { status: 401, code: 'INVALID_CREDENTIALS' });

  if (!row) {
    // Spend a little time hashing anyway to avoid an obvious timing oracle.
    await hashPassword(input.password).catch(() => undefined);
    throw invalid();
  }
  if (!row.isActive) throw invalid();

  const matches = await verifyPassword(input.password, row.passwordHash);
  if (!matches) {
    const failed = (row.failedLoginCount ?? 0) + 1;
    const lockedUntil = failed >= MAX_FAILED_LOGINS ? now + LOCK_MINUTES * 60_000 : null;
    await getDb().users.update(row.id, { failedLoginCount: failed, lockedUntil, updatedAt: now });
    await logAudit({ userId: row.id, username: row.username, action: 'auth.login_failed', targetType: 'user', targetId: row.id, detail: lockedUntil ? 'Account locked after repeated failed sign-ins.' : 'Failed sign-in.' });
    if (lockedUntil) {
      throw new LocalError('Too many failed sign-in attempts. This account is temporarily locked.', {
        status: 429, code: 'ACCOUNT_LOCKED', retryAfterSeconds: LOCK_MINUTES * 60,
      });
    }
    throw invalid();
  }

  await getDb().users.update(row.id, { failedLoginCount: 0, lockedUntil: null, lastLoginAt: now, updatedAt: now });
  const fresh = { ...row, failedLoginCount: 0, lockedUntil: null, lastLoginAt: now };
  await logAudit({ userId: row.id, username: row.username, action: 'auth.login', targetType: 'user', targetId: row.id, detail: 'Successful sign-in.' });
  return startSession(fresh, input.remember);
}

/** Restore the persisted session (if any) on app start; refreshes idle expiry. */
export async function restoreSession(): Promise<AuthServiceResult | null> {
  const sessionId = readCurrentSessionId();
  if (!sessionId) return null;
  const session = await getDb().sessions.get(sessionId);
  if (!session) { storeCurrentSessionId(null); return null; }
  const now = Date.now();
  if (session.expiresAt <= now || session.idleExpiresAt <= now) {
    await getDb().sessions.delete(sessionId);
    storeCurrentSessionId(null);
    return null;
  }
  const user = await getDb().users.get(session.userId);
  if (!user || !user.isActive) {
    await getDb().sessions.delete(sessionId);
    storeCurrentSessionId(null);
    return null;
  }
  const idleMs = session.remember ? REMEMBER_IDLE_HOURS * 3_600_000 : SESSION_IDLE_MINUTES * 60_000;
  const idleExpiresAt = Math.min(session.expiresAt, now + idleMs);
  await getDb().sessions.update(sessionId, { lastActivityAt: now, idleExpiresAt });
  return { user: toPublicUser(user), session: sessionInfo({ remember: session.remember, expiresAt: session.expiresAt, idleExpiresAt }) };
}

/** End the current session (logout / lock). */
export async function logoutCurrentSession(): Promise<void> {
  const sessionId = readCurrentSessionId();
  storeCurrentSessionId(null);
  if (!sessionId) return;
  const session = await getDb().sessions.get(sessionId);
  await getDb().sessions.delete(sessionId);
  if (session) {
    const user = await getDb().users.get(session.userId);
    await logAudit({ userId: session.userId, username: user?.username ?? null, action: 'auth.logout', targetType: 'user', targetId: session.userId, detail: 'Signed out.' });
  }
}

/** Change the signed-in user's password; revokes their other sessions. */
export async function changeOwnPassword(userId: string, currentPassword: string, newPassword: string): Promise<AuthServiceResult> {
  const row = await getDb().users.get(userId);
  if (!row) throw new LocalError('Your session has expired. Please sign in again.', { status: 401, code: 'UNAUTHENTICATED' });
  const matches = await verifyPassword(currentPassword, row.passwordHash);
  if (!matches) throw new LocalError('Your current password is incorrect.', { status: 401, code: 'INVALID_CURRENT_PASSWORD' });
  validatePasswordPolicy(newPassword, row.username);
  const passwordHash = await hashPassword(newPassword);
  const now = Date.now();
  await getDb().users.update(row.id, { passwordHash, mustChangePassword: false, passwordChangedAt: now, updatedAt: now });
  // Keep the current session, revoke all others for this account.
  const currentId = readCurrentSessionId();
  const others = await getDb().sessions.where('userId').equals(row.id).filter((s) => s.id !== currentId).toArray();
  if (others.length) await getDb().sessions.bulkDelete(others.map((s) => s.id));
  await logAudit({ userId: row.id, username: row.username, action: 'auth.password_changed', targetType: 'user', targetId: row.id, detail: 'Password changed.' });
  const fresh = await getDb().users.get(row.id);
  const session = currentId ? await getDb().sessions.get(currentId) : undefined;
  return {
    user: toPublicUser(fresh ?? row),
    session: session ? sessionInfo(session) : sessionInfo({ remember: false, expiresAt: now + SESSION_ABSOLUTE_MINUTES * 60_000, idleExpiresAt: now + SESSION_IDLE_MINUTES * 60_000 }),
  };
}

/** Revoke every session for a user (password reset / deactivation). */
export async function revokeUserSessions(userId: string): Promise<void> {
  const sessions = await getDb().sessions.where('userId').equals(userId).toArray();
  if (sessions.length) await getDb().sessions.bulkDelete(sessions.map((s) => s.id));
  if (sessions.some((s) => s.id === readCurrentSessionId())) storeCurrentSessionId(null);
}

export { createUserRow };
