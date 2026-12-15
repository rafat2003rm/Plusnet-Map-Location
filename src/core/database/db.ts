/**
 * Local database (Dexie / IndexedDB) — the only persistence layer.
 *
 * The phone is the server: users, sessions, locations, audit entries and
 * settings all live in IndexedDB on the device. No network database exists.
 * Schema is versioned; migrations must never silently drop user data
 * (see ARCHITECTURE.md). Uninstall / "clear site data" can still erase the
 * database — that is why manual backup & restore exists.
 */
import Dexie, { type Table } from 'dexie';
import type { Role } from '../../../shared/auth';
import type { SavedLocation } from '../../types/location';

export const DB_NAME = 'oneclick-location-finder';
export const DB_VERSION = 1;

export interface StoredUser {
  id: string;
  username: string;
  /** Lower-cased username for case-insensitive uniqueness/lookup. */
  usernameLower: string;
  displayName: string;
  email: string | null;
  role: Role;
  assignedPermissions: string[];
  passwordHash: string;
  isActive: boolean;
  mustChangePassword: boolean;
  failedLoginCount: number;
  lockedUntil: number | null;
  createdAt: number;
  updatedAt: number;
  lastLoginAt: number | null;
  passwordChangedAt: number | null;
}

export type StoredLocation = SavedLocation & { userId: string };

export interface StoredSession {
  id: string;
  userId: string;
  remember: boolean;
  createdAt: number;
  expiresAt: number;
  idleExpiresAt: number;
  lastActivityAt: number;
}

export interface StoredAuditEntry {
  id: string;
  userId: string | null;
  username: string | null;
  action: string;
  targetType: string | null;
  targetId: string | null;
  detail: string | null;
  createdAt: number;
}

export interface StoredSetting {
  key: string;
  value: unknown;
  updatedAt: number;
}

export class LocationFinderDB extends Dexie {
  users!: Table<StoredUser, string>;
  locations!: Table<StoredLocation, string>;
  sessions!: Table<StoredSession, string>;
  audit!: Table<StoredAuditEntry, string>;
  settings!: Table<StoredSetting, string>;

  constructor(name: string = DB_NAME) {
    super(name);
    this.version(DB_VERSION).stores({
      users: 'id, usernameLower, role, isActive, createdAt',
      locations: 'id, userId, createdAt, updatedAt, favorite, category',
      sessions: 'id, userId, expiresAt',
      audit: 'id, userId, action, createdAt',
      settings: 'key',
    });
  }
}

let singleton: LocationFinderDB | null = null;

/** Process-wide database handle (created lazily on first use). */
export function getDb(): LocationFinderDB {
  if (!singleton) singleton = new LocationFinderDB();
  return singleton;
}

/** Test hook: swap in an isolated database (unique name per test). */
export function setDbForTests(db: LocationFinderDB | null): void {
  singleton = db;
}

/** Ask the browser to keep IndexedDB safe from eviction (best-effort). */
export async function requestPersistentStorage(): Promise<boolean> {
  try {
    if (typeof navigator === 'undefined' || !navigator.storage?.persist) return false;
    if (await navigator.storage.persisted()) return true;
    return await navigator.storage.persist();
  } catch {
    return false;
  }
}

export async function getSetting<T>(key: string): Promise<T | undefined> {
  const row = await getDb().settings.get(key);
  return row ? (row.value as T) : undefined;
}

export async function setSetting(key: string, value: unknown): Promise<void> {
  await getDb().settings.put({ key, value, updatedAt: Date.now() });
}
