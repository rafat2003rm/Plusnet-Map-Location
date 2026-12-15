import { randomUUID } from 'node:crypto';
import type { DatabaseSync } from 'node:sqlite';
import {
  effectivePermissions,
  sanitizeAssignedPermissions,
  type Permission,
  type PublicUser,
  type Role,
} from '../shared/auth.js';

export interface UserRow {
  id: string;
  username: string;
  display_name: string;
  email: string | null;
  role: string;
  permissions: string;
  password_hash: string;
  is_active: number;
  must_change_password: number;
  created_at: number;
  updated_at: number;
  last_login_at: number | null;
  last_login_ip: string | null;
  password_changed_at: number | null;
}

export interface AdminUserView extends PublicUser {
  locationCount: number;
}

export interface SessionRow {
  id: string;
  user_id: string;
  created_at: number;
  last_seen_at: number;
  expires_at: number;
  idle_expires_at: number;
  remember: number;
  ip: string | null;
  user_agent: string | null;
}

export interface LoginAttemptRow {
  key: string;
  attempts: number;
  window_started_at: number;
  locked_until: number | null;
  updated_at: number;
}

export interface LocationDto {
  id: string;
  userId: string;
  title: string;
  lat: number;
  lng: number;
  address: string;
  notes: string;
  accuracyMeters?: number;
  source?: string;
  createdAt: number;
  updatedAt: number;
  ownerUsername?: string;
  ownerDisplayName?: string;
}

export interface LocationRow {
  id: string;
  user_id: string;
  title: string;
  title_key: string;
  lat: number;
  lng: number;
  lat_key: number;
  lng_key: number;
  address: string;
  notes: string;
  accuracy_meters: number | null;
  source: string | null;
  created_at: number;
  updated_at: number;
  owner_username?: string;
  owner_display_name?: string;
}

export interface AuditRow {
  id: string;
  user_id: string | null;
  username: string | null;
  action: string;
  target_type: string | null;
  target_id: string | null;
  detail: string | null;
  ip: string | null;
  user_agent: string | null;
  created_at: number;
}

export interface AuditDto {
  id: string;
  userId: string | null;
  username: string | null;
  action: string;
  targetType: string | null;
  targetId: string | null;
  detail: string | null;
  ip: string | null;
  createdAt: number;
}

// ── Mappers ─────────────────────────────────────────────────────────────────

function parseStoredPermissions(raw: string): string[] {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter((value): value is string => typeof value === 'string');
  } catch {
    return [];
  }
}

export function toPublicUser(row: UserRow): PublicUser {
  const role = row.role as Role;
  const assigned = sanitizeAssignedPermissions(role, parseStoredPermissions(row.permissions));
  return {
    id: row.id,
    username: row.username,
    displayName: row.display_name,
    email: row.email,
    role,
    permissions: effectivePermissions(role, assigned),
    assignedPermissions: assigned,
    isActive: row.is_active === 1,
    mustChangePassword: row.must_change_password === 1,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    lastLoginAt: row.last_login_at,
    lastLoginIp: row.last_login_ip,
    passwordChangedAt: row.password_changed_at,
  };
}

export function toAdminUserView(row: UserRow & { location_count?: number | null }): AdminUserView {
  return {
    ...toPublicUser(row),
    locationCount: Number(row.location_count ?? 0),
  };
}

export function toLocationDto(row: LocationRow, includeOwner = false): LocationDto {
  return {
    id: row.id,
    userId: row.user_id,
    title: row.title,
    lat: row.lat,
    lng: row.lng,
    address: row.address,
    notes: row.notes,
    ...(row.accuracy_meters !== null && row.accuracy_meters !== undefined
      ? { accuracyMeters: row.accuracy_meters }
      : {}),
    ...(row.source ? { source: row.source } : {}),
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    ...(includeOwner
      ? { ownerUsername: row.owner_username ?? undefined, ownerDisplayName: row.owner_display_name ?? undefined }
      : {}),
  };
}

export function toAuditDto(row: AuditRow): AuditDto {
  return {
    id: row.id,
    userId: row.user_id,
    username: row.username,
    action: row.action,
    targetType: row.target_type,
    targetId: row.target_id,
    detail: row.detail,
    ip: row.ip,
    createdAt: row.created_at,
  };
}

/** Integer representation of a coordinate at the app's 6-decimal display precision. */
export function coordinateKeyInt(value: number): number {
  const rounded = Number(value.toFixed(6));
  return Math.round(rounded * 1_000_000) + 0;
}

// ── Users ───────────────────────────────────────────────────────────────────

export function findUserById(db: DatabaseSync, id: string): UserRow | undefined {
  return db.prepare('SELECT * FROM users WHERE id = ?').get(id) as unknown as UserRow | undefined;
}

export function findUserByUsername(db: DatabaseSync, username: string): UserRow | undefined {
  return db
    .prepare('SELECT * FROM users WHERE username = ? COLLATE NOCASE')
    .get(username) as unknown as UserRow | undefined;
}

export function findAdminUserViewById(db: DatabaseSync, id: string): AdminUserView | undefined {
  const row = db
    .prepare(
      `SELECT u.*, (SELECT COUNT(*) FROM locations l WHERE l.user_id = u.id) AS location_count
       FROM users u WHERE u.id = ?`,
    )
    .get(id) as unknown as (UserRow & { location_count: number }) | undefined;
  return row ? toAdminUserView(row) : undefined;
}

export function countUsers(db: DatabaseSync): number {
  const row = db.prepare('SELECT COUNT(*) AS count FROM users').get() as unknown as { count: number };
  return Number(row.count);
}

export function countActiveSuperAdmins(db: DatabaseSync, excludeUserId?: string): number {
  const row = excludeUserId
    ? (db
        .prepare(
          "SELECT COUNT(*) AS count FROM users WHERE role = 'SUPER_ADMIN' AND is_active = 1 AND id <> ?",
        )
        .get(excludeUserId) as unknown as { count: number })
    : (db
        .prepare("SELECT COUNT(*) AS count FROM users WHERE role = 'SUPER_ADMIN' AND is_active = 1")
        .get() as unknown as { count: number });
  return Number(row.count);
}

export interface UserListFilters {
  search?: string;
  role?: Role;
  status?: 'active' | 'disabled';
}

export function listUsers(db: DatabaseSync, filters: UserListFilters = {}): AdminUserView[] {
  const where: string[] = [];
  const params: Array<string | number> = [];
  const search = filters.search?.trim();
  if (search) {
    where.push(
      "(instr(lower(u.username), lower(?)) > 0 OR instr(lower(u.display_name), lower(?)) > 0 OR instr(lower(COALESCE(u.email, '')), lower(?)) > 0)",
    );
    params.push(search, search, search);
  }
  if (filters.role) {
    where.push('u.role = ?');
    params.push(filters.role);
  }
  if (filters.status === 'active') where.push('u.is_active = 1');
  if (filters.status === 'disabled') where.push('u.is_active = 0');
  const clause = where.length > 0 ? `WHERE ${where.join(' AND ')}` : '';
  const sql = `
    SELECT u.*, (SELECT COUNT(*) FROM locations l WHERE l.user_id = u.id) AS location_count
    FROM users u
    ${clause}
    ORDER BY u.created_at DESC, u.username ASC
  `;
  const rows = db.prepare(sql).all(...params) as unknown as Array<UserRow & { location_count: number }>;
  return rows.map(toAdminUserView);
}

export interface InsertUserInput {
  id: string;
  username: string;
  displayName: string;
  email: string | null;
  role: Role;
  permissions: Permission[];
  passwordHash: string;
  isActive: boolean;
  mustChangePassword: boolean;
  now: number;
}

export function insertUser(db: DatabaseSync, input: InsertUserInput): void {
  db.prepare(
    `INSERT INTO users
      (id, username, display_name, email, role, permissions, password_hash, is_active, must_change_password, created_at, updated_at, last_login_at, last_login_ip, password_changed_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, NULL)`,
  ).run(
    input.id,
    input.username,
    input.displayName,
    input.email,
    input.role,
    JSON.stringify(sanitizeAssignedPermissions(input.role, input.permissions)),
    input.passwordHash,
    input.isActive ? 1 : 0,
    input.mustChangePassword ? 1 : 0,
    input.now,
    input.now,
  );
}

export interface UpdateUserFields {
  username: string;
  displayName: string;
  email: string | null;
  role: Role;
  permissions: Permission[];
  isActive: boolean;
  mustChangePassword: boolean;
  updatedAt: number;
}

export function updateUserRow(db: DatabaseSync, id: string, fields: UpdateUserFields): void {
  db.prepare(
    `UPDATE users
     SET username = ?, display_name = ?, email = ?, role = ?, permissions = ?, is_active = ?, must_change_password = ?, updated_at = ?
     WHERE id = ?`,
  ).run(
    fields.username,
    fields.displayName,
    fields.email,
    fields.role,
    JSON.stringify(sanitizeAssignedPermissions(fields.role, fields.permissions)),
    fields.isActive ? 1 : 0,
    fields.mustChangePassword ? 1 : 0,
    fields.updatedAt,
    id,
  );
}

export function updateUserPasswordRow(
  db: DatabaseSync,
  id: string,
  passwordHash: string,
  mustChangePassword: boolean,
  now: number,
): void {
  db.prepare(
    `UPDATE users
     SET password_hash = ?, must_change_password = ?, password_changed_at = ?, updated_at = ?
     WHERE id = ?`,
  ).run(passwordHash, mustChangePassword ? 1 : 0, now, now, id);
}

export function touchLastLogin(db: DatabaseSync, id: string, ip: string, now: number): void {
  db.prepare('UPDATE users SET last_login_at = ?, last_login_ip = ?, updated_at = ? WHERE id = ?').run(
    now,
    ip,
    now,
    id,
  );
}

export function deleteUserRow(db: DatabaseSync, id: string): void {
  db.prepare('DELETE FROM users WHERE id = ?').run(id);
}

// ── Sessions ────────────────────────────────────────────────────────────────

export interface InsertSessionInput {
  id: string;
  userId: string;
  createdAt: number;
  lastSeenAt: number;
  expiresAt: number;
  idleExpiresAt: number;
  remember: boolean;
  ip: string | null;
  userAgent: string | null;
}

export function insertSession(db: DatabaseSync, input: InsertSessionInput): void {
  db.prepare(
    `INSERT INTO sessions (id, user_id, created_at, last_seen_at, expires_at, idle_expires_at, remember, ip, user_agent)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    input.id,
    input.userId,
    input.createdAt,
    input.lastSeenAt,
    input.expiresAt,
    input.idleExpiresAt,
    input.remember ? 1 : 0,
    input.ip,
    input.userAgent,
  );
}

export function findSessionById(db: DatabaseSync, id: string): SessionRow | undefined {
  return db.prepare('SELECT * FROM sessions WHERE id = ?').get(id) as unknown as SessionRow | undefined;
}

export function touchSessionRow(
  db: DatabaseSync,
  id: string,
  lastSeenAt: number,
  idleExpiresAt: number,
): void {
  db.prepare('UPDATE sessions SET last_seen_at = ?, idle_expires_at = ? WHERE id = ?').run(
    lastSeenAt,
    idleExpiresAt,
    id,
  );
}

export function deleteSessionRow(db: DatabaseSync, id: string): void {
  db.prepare('DELETE FROM sessions WHERE id = ?').run(id);
}

export function deleteSessionsForUser(db: DatabaseSync, userId: string, exceptSessionId?: string): void {
  if (exceptSessionId) {
    db.prepare('DELETE FROM sessions WHERE user_id = ? AND id <> ?').run(userId, exceptSessionId);
  } else {
    db.prepare('DELETE FROM sessions WHERE user_id = ?').run(userId);
  }
}

export function deleteExpiredSessions(db: DatabaseSync, now: number): void {
  db.prepare('DELETE FROM sessions WHERE expires_at <= ? OR idle_expires_at <= ?').run(now, now);
}

export function countActiveSessions(db: DatabaseSync, now: number): number {
  const row = db
    .prepare('SELECT COUNT(*) AS count FROM sessions WHERE expires_at > ? AND idle_expires_at > ?')
    .get(now, now) as unknown as { count: number };
  return Number(row.count);
}

// ── Login attempts (persisted brute-force lockout) ──────────────────────────

export function getLoginAttempt(db: DatabaseSync, key: string): LoginAttemptRow | undefined {
  return db.prepare('SELECT * FROM login_attempts WHERE key = ?').get(key) as unknown as
    | LoginAttemptRow
    | undefined;
}

export function saveLoginAttempt(db: DatabaseSync, row: LoginAttemptRow): void {
  db.prepare(
    `INSERT INTO login_attempts (key, attempts, window_started_at, locked_until, updated_at)
     VALUES (?, ?, ?, ?, ?)
     ON CONFLICT(key) DO UPDATE SET
       attempts = excluded.attempts,
       window_started_at = excluded.window_started_at,
       locked_until = excluded.locked_until,
       updated_at = excluded.updated_at`,
  ).run(row.key, row.attempts, row.window_started_at, row.locked_until, row.updated_at);
}

export function clearLoginAttempt(db: DatabaseSync, key: string): void {
  db.prepare('DELETE FROM login_attempts WHERE key = ?').run(key);
}

export function listLockedAccounts(db: DatabaseSync, now: number): LoginAttemptRow[] {
  return db
    .prepare('SELECT * FROM login_attempts WHERE locked_until IS NOT NULL AND locked_until > ? ORDER BY locked_until DESC LIMIT 20')
    .all(now) as unknown as LoginAttemptRow[];
}

export function cleanupLoginAttempts(db: DatabaseSync, staleBefore: number): void {
  db.prepare('DELETE FROM login_attempts WHERE updated_at < ? AND (locked_until IS NULL OR locked_until <= ?)').run(
    staleBefore,
    staleBefore,
  );
}

// ── Locations ───────────────────────────────────────────────────────────────

const LOCATION_SELECT = `
  SELECT l.*, u.username AS owner_username, u.display_name AS owner_display_name
  FROM locations l
  JOIN users u ON u.id = l.user_id
`;

export function listLocationsForUser(db: DatabaseSync, userId: string): LocationDto[] {
  const rows = db
    .prepare(`${LOCATION_SELECT} WHERE l.user_id = ? ORDER BY l.created_at DESC, l.rowid DESC`)
    .all(userId) as unknown as LocationRow[];
  return rows.map((row) => toLocationDto(row, true));
}

export function listAllLocations(db: DatabaseSync, limit = 10_000): LocationDto[] {
  const rows = db
    .prepare(`${LOCATION_SELECT} ORDER BY l.created_at DESC, l.rowid DESC LIMIT ?`)
    .all(limit) as unknown as LocationRow[];
  return rows.map((row) => toLocationDto(row, true));
}

export function findLocationById(db: DatabaseSync, id: string): LocationRow | undefined {
  return db.prepare(`${LOCATION_SELECT} WHERE l.id = ?`).get(id) as unknown as LocationRow | undefined;
}

export interface DuplicateCheckInput {
  userId: string;
  titleKey: string;
  lat: number;
  lng: number;
  excludeId?: string;
}

export function findDuplicateLocationRow(db: DatabaseSync, input: DuplicateCheckInput): LocationRow | undefined {
  const latKey = coordinateKeyInt(input.lat);
  const lngKey = coordinateKeyInt(input.lng);
  if (input.excludeId) {
    return db
      .prepare(
        `${LOCATION_SELECT} WHERE l.user_id = ? AND l.title_key = ? AND l.lat_key = ? AND l.lng_key = ? AND l.id <> ? LIMIT 1`,
      )
      .get(input.userId, input.titleKey, latKey, lngKey, input.excludeId) as unknown as
      | LocationRow
      | undefined;
  }
  return db
    .prepare(
      `${LOCATION_SELECT} WHERE l.user_id = ? AND l.title_key = ? AND l.lat_key = ? AND l.lng_key = ? LIMIT 1`,
    )
    .get(input.userId, input.titleKey, latKey, lngKey) as unknown as LocationRow | undefined;
}

export interface InsertLocationInput {
  id: string;
  userId: string;
  title: string;
  titleKey: string;
  lat: number;
  lng: number;
  address: string;
  notes: string;
  accuracyMeters?: number;
  source?: string;
  now: number;
}

export function insertLocationRow(db: DatabaseSync, input: InsertLocationInput): void {
  db.prepare(
    `INSERT INTO locations
      (id, user_id, title, title_key, lat, lng, lat_key, lng_key, address, notes, accuracy_meters, source, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    input.id,
    input.userId,
    input.title,
    input.titleKey,
    input.lat,
    input.lng,
    coordinateKeyInt(input.lat),
    coordinateKeyInt(input.lng),
    input.address,
    input.notes,
    input.accuracyMeters ?? null,
    input.source ?? null,
    input.now,
    input.now,
  );
}

export function updateLocationRow(
  db: DatabaseSync,
  id: string,
  fields: { title: string; titleKey: string; address: string; notes: string; updatedAt: number },
): void {
  db.prepare(
    'UPDATE locations SET title = ?, title_key = ?, address = ?, notes = ?, updated_at = ? WHERE id = ?',
  ).run(fields.title, fields.titleKey, fields.address, fields.notes, fields.updatedAt, id);
}

export function deleteLocationRow(db: DatabaseSync, id: string): void {
  db.prepare('DELETE FROM locations WHERE id = ?').run(id);
}

export function countLocations(db: DatabaseSync): number {
  const row = db.prepare('SELECT COUNT(*) AS count FROM locations').get() as unknown as { count: number };
  return Number(row.count);
}

export function countLocationsForUser(db: DatabaseSync, userId: string): number {
  const row = db
    .prepare('SELECT COUNT(*) AS count FROM locations WHERE user_id = ?')
    .get(userId) as unknown as { count: number };
  return Number(row.count);
}

export function listRecentLocations(db: DatabaseSync, limit = 8): Array<LocationDto & { ownerUsername: string }> {
  const rows = db
    .prepare(`${LOCATION_SELECT} ORDER BY l.created_at DESC, l.rowid DESC LIMIT ?`)
    .all(limit) as unknown as LocationRow[];
  return rows.map((row) => ({
    ...toLocationDto(row, true),
    ownerUsername: row.owner_username ?? 'unknown',
  }));
}

// ── Audit log ───────────────────────────────────────────────────────────────

export interface InsertAuditInput {
  userId?: string | null;
  username?: string | null;
  action: string;
  targetType?: string | null;
  targetId?: string | null;
  detail?: string | null;
  ip?: string | null;
  userAgent?: string | null;
  createdAt?: number;
}

export function insertAuditRow(db: DatabaseSync, input: InsertAuditInput): void {
  db.prepare(
    `INSERT INTO audit_logs (id, user_id, username, action, target_type, target_id, detail, ip, user_agent, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
  ).run(
    randomUUID(),
    input.userId ?? null,
    input.username ?? null,
    input.action,
    input.targetType ?? null,
    input.targetId ?? null,
    input.detail ? input.detail.slice(0, 500) : null,
    input.ip ?? null,
    input.userAgent ? input.userAgent.slice(0, 255) : null,
    input.createdAt ?? Date.now(),
  );
}

export interface AuditListFilters {
  limit?: number;
  action?: string;
  search?: string;
}

export function listAuditRows(db: DatabaseSync, filters: AuditListFilters = {}): AuditDto[] {
  const where: string[] = [];
  const params: Array<string | number> = [];
  if (filters.action) {
    where.push("action LIKE ? ESCAPE '\\'");
    const escaped = filters.action.replace(/[\\%_]/g, (match) => `\\${match}`);
    params.push(`${escaped}%`);
  }
  if (filters.search) {
    where.push(
      "(instr(lower(COALESCE(username, '')), lower(?)) > 0 OR instr(lower(COALESCE(detail, '')), lower(?)) > 0 OR instr(lower(action), lower(?)) > 0)",
    );
    params.push(filters.search, filters.search, filters.search);
  }
  const clause = where.length > 0 ? `WHERE ${where.join(' AND ')}` : '';
  const limit = Math.min(Math.max(filters.limit ?? 100, 1), 500);
  params.push(limit);
  const rows = db
    .prepare(`SELECT * FROM audit_logs ${clause} ORDER BY created_at DESC, rowid DESC LIMIT ?`)
    .all(...params) as unknown as AuditRow[];
  return rows.map(toAuditDto);
}

export function listLoginActivity(db: DatabaseSync, limit = 20): AuditDto[] {
  const rows = db
    .prepare(
      `SELECT * FROM audit_logs
       WHERE action IN ('auth.login.success', 'auth.login.failed', 'auth.login.locked')
       ORDER BY created_at DESC, rowid DESC LIMIT ?`,
    )
    .all(Math.min(Math.max(limit, 1), 100)) as unknown as AuditRow[];
  return rows.map(toAuditDto);
}

export function countAuditActionsSince(db: DatabaseSync, action: string, since: number): number {
  const row = db
    .prepare('SELECT COUNT(*) AS count FROM audit_logs WHERE action = ? AND created_at >= ?')
    .get(action, since) as unknown as { count: number };
  return Number(row.count);
}

export function countAuditActions(db: DatabaseSync, action: string): number {
  const row = db.prepare('SELECT COUNT(*) AS count FROM audit_logs WHERE action = ?').get(action) as unknown as {
    count: number;
  };
  return Number(row.count);
}

export function countLoginFailuresSinceByIp(
  db: DatabaseSync,
  since: number,
  minCount: number,
): Array<{ ip: string | null; count: number }> {
  const rows = db
    .prepare(
      `SELECT ip, COUNT(*) AS count FROM audit_logs
       WHERE action = 'auth.login.failed' AND created_at >= ?
       GROUP BY ip HAVING COUNT(*) >= ? ORDER BY count DESC LIMIT 10`,
    )
    .all(since, minCount) as unknown as Array<{ ip: string | null; count: number }>;
  return rows.map((row) => ({ ip: row.ip, count: Number(row.count) }));
}

export interface UserStats {
  total: number;
  active: number;
  disabled: number;
  superAdmins: number;
  admins: number;
  users: number;
  pendingPasswordChange: number;
}

export function getUserStats(db: DatabaseSync): UserStats {
  const row = db
    .prepare(
      `SELECT
         COUNT(*) AS total,
         SUM(CASE WHEN is_active = 1 THEN 1 ELSE 0 END) AS active,
         SUM(CASE WHEN is_active = 0 THEN 1 ELSE 0 END) AS disabled,
         SUM(CASE WHEN role = 'SUPER_ADMIN' THEN 1 ELSE 0 END) AS super_admins,
         SUM(CASE WHEN role = 'ADMIN' THEN 1 ELSE 0 END) AS admins,
         SUM(CASE WHEN role = 'USER' THEN 1 ELSE 0 END) AS users,
         SUM(CASE WHEN must_change_password = 1 THEN 1 ELSE 0 END) AS pending_password_change
       FROM users`,
    )
    .get() as unknown as Record<string, number | null>;
  return {
    total: Number(row.total ?? 0),
    active: Number(row.active ?? 0),
    disabled: Number(row.disabled ?? 0),
    superAdmins: Number(row.super_admins ?? 0),
    admins: Number(row.admins ?? 0),
    users: Number(row.users ?? 0),
    pendingPasswordChange: Number(row.pending_password_change ?? 0),
  };
}
