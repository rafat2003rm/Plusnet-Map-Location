/**
 * Backup & restore — fully local.
 *
 * A backup is a single JSON file containing user accounts (with password
 * hashes, never plaintext) and/or saved locations. It can optionally be
 * encrypted with a user-supplied password (AES-GCM-256, key derived with
 * PBKDF2-HMAC-SHA256, 210k iterations). Import always goes through a
 * validated preview first: duplicate IDs/usernames are detected and the
 * default merge mode skips them — restoring never silently replaces or
 * deletes existing data.
 */
import { PERMISSIONS, hasPermission, type PublicUser } from '../../../shared/auth';
import { logAudit } from '../../core/application/audit';
import { getDb, type StoredLocation, type StoredUser } from '../../core/database/db';
import { LocalError, forbidden, validationError } from '../../core/security/errors';
import { randomId } from '../../core/security/passwordCrypto';
import { isSavedLocation } from '../../lib/savedLocations';

export const BACKUP_APP = 'oneclick-location-finder';
export const BACKUP_VERSION = 1;

export interface BackupData {
  users: StoredUser[];
  locations: StoredLocation[];
}

export interface BackupFile {
  app: typeof BACKUP_APP;
  kind: 'backup' | 'backup-encrypted';
  version: number;
  exportedAt: number;
  encrypted: boolean;
  data?: BackupData;
  cipher?: { salt: string; iv: string; ciphertext: string };
}

export interface BackupPreview {
  exportedAt: number;
  encrypted: boolean;
  userCount: number;
  locationCount: number;
  duplicateUsernames: number;
  duplicateLocationIds: number;
  orphanLocations: number;
  warnings: string[];
}

function bytesToBase64(bytes: Uint8Array): string {
  let binary = '';
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) binary += String.fromCharCode(...bytes.subarray(i, i + chunk));
  return btoa(binary);
}
function base64ToBytes(value: string) {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
  return bytes;
}
function subtleCrypto(): SubtleCrypto | null {
  return typeof globalThis.crypto !== 'undefined' && globalThis.crypto.subtle ? globalThis.crypto.subtle : null;
}

async function deriveBackupKey(password: string, salt: Uint8Array): Promise<CryptoKey> {
  const subtle = subtleCrypto();
  if (!subtle) throw validationError('Encrypted backups need Web Crypto, which this browser does not provide. Use an unencrypted backup instead.');
  const material = await subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveKey']);
  const saltBuffer = salt.buffer.slice(salt.byteOffset, salt.byteOffset + salt.byteLength) as ArrayBuffer;
  return subtle.deriveKey({ name: 'PBKDF2', hash: 'SHA-256', salt: saltBuffer, iterations: 210_000 }, material, { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
}

async function encryptData(data: BackupData, password: string): Promise<NonNullable<BackupFile['cipher']>> {
  const subtle = subtleCrypto();
  if (!subtle) throw validationError('Encrypted backups need Web Crypto, which this browser does not provide. Use an unencrypted backup instead.');
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16));
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12));
  const key = await deriveBackupKey(password, salt);
  const plaintext = new TextEncoder().encode(JSON.stringify(data));
  const ciphertext = new Uint8Array(await subtle.encrypt({ name: 'AES-GCM', iv: iv.buffer as ArrayBuffer }, key, plaintext));
  return { salt: bytesToBase64(salt), iv: bytesToBase64(iv), ciphertext: bytesToBase64(ciphertext) };
}

async function decryptData(cipher: NonNullable<BackupFile['cipher']>, password: string): Promise<BackupData> {
  const subtle = subtleCrypto();
  if (!subtle) throw validationError('This encrypted backup needs Web Crypto, which this browser does not provide.');
  const key = await deriveBackupKey(password, base64ToBytes(cipher.salt));
  try {
    const iv = base64ToBytes(cipher.iv);
    const plain = await subtle.decrypt({ name: 'AES-GCM', iv: iv.buffer as ArrayBuffer }, key, base64ToBytes(cipher.ciphertext).buffer as ArrayBuffer);
    return JSON.parse(new TextDecoder().decode(plain)) as BackupData;
  } catch {
    throw validationError('Could not decrypt this backup. Check the password and try again.');
  }
}

/** Build a backup file object for the signed-in user. Scope/permissions enforced here. */
export async function buildBackup(
  user: PublicUser,
  opts: { scope: 'mine' | 'all'; includeUsers: boolean; password?: string },
): Promise<BackupFile> {
  const db = getDb();
  if (opts.scope === 'all' && !hasPermission(user, PERMISSIONS.LOCATIONS_VIEW_ALL)) throw forbidden();
  if (opts.includeUsers && opts.scope === 'all' && user.role !== 'SUPER_ADMIN') {
    throw forbidden('Only a Super Admin can back up every account (including password hashes).');
  }
  const locations = opts.scope === 'all'
    ? await db.locations.toArray()
    : await db.locations.where('userId').equals(user.id).toArray();
  let users: StoredUser[] = [];
  if (opts.includeUsers) {
    if (opts.scope === 'all') {
      users = await db.users.toArray();
    } else {
      const mine = await db.users.get(user.id);
      users = mine ? [mine] : [];
    }
  }
  const data: BackupData = { users, locations };
  const base: BackupFile = {
    app: BACKUP_APP,
    kind: opts.password ? 'backup-encrypted' : 'backup',
    version: BACKUP_VERSION,
    exportedAt: Date.now(),
    encrypted: Boolean(opts.password),
  };
  if (opts.password) {
    base.cipher = await encryptData(data, opts.password);
  } else {
    base.data = data;
  }
  await logAudit({ userId: user.id, username: user.username, action: 'backup.created', targetType: null, targetId: null, detail: `Created a backup (${locations.length} location(s), ${users.length} user(s)${opts.password ? ', encrypted' : ''}).` });
  return base;
}

function isStoredUser(value: unknown): value is StoredUser {
  if (typeof value !== 'object' || value === null) return false;
  const u = value as Partial<StoredUser>;
  return typeof u.id === 'string' && typeof u.username === 'string' && typeof u.passwordHash === 'string'
    && (u.role === 'SUPER_ADMIN' || u.role === 'ADMIN' || u.role === 'USER');
}

function validateBackupData(raw: unknown): BackupData {
  if (typeof raw !== 'object' || raw === null) throw validationError('This backup file is not valid.');
  const candidate = raw as { users?: unknown; locations?: unknown };
  const users = Array.isArray(candidate.users) ? candidate.users.filter(isStoredUser) : [];
  const locations = (Array.isArray(candidate.locations) ? candidate.locations : [])
    .filter((l): l is StoredLocation => isSavedLocation(l) && typeof (l as StoredLocation).userId === 'string');
  if (users.length === 0 && locations.length === 0) throw validationError('This backup file contains no valid users or locations.');
  return { users, locations };
}

/** Parse + validate a backup file (decrypting when a password is supplied). */
export async function parseBackup(content: string, password?: string): Promise<{ file: BackupFile; data: BackupData }> {
  let parsed: unknown;
  try {
    parsed = JSON.parse(content);
  } catch {
    throw validationError('This file is not a valid backup (expected JSON).');
  }
  const file = parsed as BackupFile;
  if (!file || file.app !== BACKUP_APP || typeof file.version !== 'number') {
    throw validationError('This file was not created by OneClick Location Finder backups.');
  }
  if (file.version > BACKUP_VERSION) throw validationError(`This backup uses a newer format (v${file.version}) than this app understands (v${BACKUP_VERSION}). Update the app first.`);
  if (file.encrypted) {
    if (!password) throw new LocalError('This backup is encrypted. Enter its password to continue.', { status: 400, code: 'BACKUP_PASSWORD_REQUIRED' });
    if (!file.cipher) throw validationError('This encrypted backup is damaged (missing cipher data).');
    return { file, data: validateBackupData(await decryptData(file.cipher, password)) };
  }
  if (!file.data) throw validationError('This backup file is damaged (no data).');
  return { file, data: validateBackupData(file.data) };
}

export async function previewBackup(data: BackupData, file: BackupFile): Promise<BackupPreview> {
  const db = getDb();
  let duplicateUsernames = 0;
  for (const u of data.users) {
    if (await db.users.where('usernameLower').equals(u.username.toLowerCase()).first()) duplicateUsernames += 1;
  }
  let duplicateLocationIds = 0;
  for (const l of data.locations) {
    if (await db.locations.get(l.id)) duplicateLocationIds += 1;
  }
  const knownOwners = new Set<string>([...data.users.map((u) => u.id), ...(await db.users.toArray()).map((u) => u.id)]);
  const orphanLocations = data.locations.filter((l) => !knownOwners.has(l.userId)).length;
  const warnings: string[] = [];
  if (!file.encrypted && data.users.length > 0) warnings.push('This is an UNENCRYPTED backup containing password hashes. Keep it secret, or create an encrypted backup.');
  if (orphanLocations > 0) warnings.push(`${orphanLocations} location(s) belong to accounts not in this backup; they will be assigned to your account on import.`);
  if (duplicateLocationIds > 0) warnings.push(`${duplicateLocationIds} location ID(s) already exist on this device.`);
  return {
    exportedAt: file.exportedAt, encrypted: file.encrypted,
    userCount: data.users.length, locationCount: data.locations.length,
    duplicateUsernames, duplicateLocationIds, orphanLocations, warnings,
  };
}

export interface ImportResult { usersImported: number; usersSkipped: number; locationsImported: number; locationsSkipped: number }

/**
 * Merge a validated backup into the local database.
 * mode 'skip-duplicates' (default): existing IDs/usernames are skipped —
 * nothing on the device is overwritten. mode 'regenerate-ids': duplicate
 * locations are imported under fresh IDs.
 */
export async function importBackup(
  user: PublicUser,
  data: BackupData,
  mode: 'skip-duplicates' | 'regenerate-ids' = 'skip-duplicates',
): Promise<ImportResult> {
  const db = getDb();
  const idRemap = new Map<string, string>();
  let usersImported = 0; let usersSkipped = 0; let locationsImported = 0; let locationsSkipped = 0;

  await db.transaction('rw', db.users, db.locations, async () => {
    const existingUsers = await db.users.toArray();
    const byUsername = new Map(existingUsers.map((u) => [u.usernameLower, u]));
    const byId = new Map(existingUsers.map((u) => [u.id, u]));
    for (const incoming of data.users) {
      const nameKey = incoming.username.toLowerCase();
      if (byUsername.has(nameKey)) {
        usersSkipped += 1;
        const existing = byUsername.get(nameKey)!;
        if (existing.id !== incoming.id) idRemap.set(incoming.id, existing.id);
        continue;
      }
      let row: StoredUser = { ...incoming, usernameLower: nameKey };
      if (byId.has(row.id)) { const newId = randomId(); idRemap.set(row.id, newId); row = { ...row, id: newId }; }
      await db.users.add(row);
      byUsername.set(nameKey, row); byId.set(row.id, row);
      usersImported += 1;
    }
    const knownOwnerIds = new Set(byId.keys());
    for (const loc of data.locations) {
      const ownerId = idRemap.get(loc.userId) ?? (knownOwnerIds.has(loc.userId) ? loc.userId : user.id);
      const existing = await db.locations.get(loc.id);
      if (existing) {
        if (mode === 'skip-duplicates') { locationsSkipped += 1; continue; }
        await db.locations.add({ ...loc, id: randomId(), userId: ownerId });
        locationsImported += 1;
        continue;
      }
      await db.locations.add({ ...loc, userId: ownerId });
      locationsImported += 1;
    }
  });

  await logAudit({ userId: user.id, username: user.username, action: 'backup.restored', targetType: null, targetId: null, detail: `Restored backup: ${usersImported} user(s) imported (${usersSkipped} skipped), ${locationsImported} location(s) imported (${locationsSkipped} skipped).` });
  return { usersImported, usersSkipped, locationsImported, locationsSkipped };
}
