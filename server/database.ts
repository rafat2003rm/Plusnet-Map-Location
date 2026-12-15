import fs from 'node:fs';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import bcrypt from 'bcryptjs';
import type { AppConfig } from './config.js';

export interface AppDatabase {
  db: DatabaseSync;
  config: AppConfig;
  close(): void;
  transaction<T>(fn: () => T): T;
}

const SCHEMA_SQL = `
CREATE TABLE IF NOT EXISTS users (
  id TEXT PRIMARY KEY,
  username TEXT NOT NULL COLLATE NOCASE UNIQUE,
  display_name TEXT NOT NULL,
  email TEXT,
  role TEXT NOT NULL CHECK (role IN ('SUPER_ADMIN', 'ADMIN', 'USER')),
  permissions TEXT NOT NULL DEFAULT '[]',
  password_hash TEXT NOT NULL,
  is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0, 1)),
  must_change_password INTEGER NOT NULL DEFAULT 0 CHECK (must_change_password IN (0, 1)),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  last_login_at INTEGER,
  last_login_ip TEXT,
  password_changed_at INTEGER
);

CREATE TABLE IF NOT EXISTS sessions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  idle_expires_at INTEGER NOT NULL,
  remember INTEGER NOT NULL DEFAULT 0 CHECK (remember IN (0, 1)),
  ip TEXT,
  user_agent TEXT
);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_sessions_expiry ON sessions(expires_at);

CREATE TABLE IF NOT EXISTS locations (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  title_key TEXT NOT NULL,
  lat REAL NOT NULL CHECK (lat >= -90 AND lat <= 90),
  lng REAL NOT NULL CHECK (lng >= -180 AND lng <= 180),
  lat_key INTEGER NOT NULL,
  lng_key INTEGER NOT NULL,
  address TEXT NOT NULL DEFAULT '',
  notes TEXT NOT NULL DEFAULT '',
  accuracy_meters REAL,
  source TEXT,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_locations_user_created ON locations(user_id, created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS idx_locations_unique
  ON locations(user_id, title_key, lat_key, lng_key);

CREATE TABLE IF NOT EXISTS login_attempts (
  key TEXT PRIMARY KEY,
  attempts INTEGER NOT NULL,
  window_started_at INTEGER NOT NULL,
  locked_until INTEGER,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS audit_logs (
  id TEXT PRIMARY KEY,
  user_id TEXT REFERENCES users(id) ON DELETE SET NULL,
  username TEXT,
  action TEXT NOT NULL,
  target_type TEXT,
  target_id TEXT,
  detail TEXT,
  ip TEXT,
  user_agent TEXT,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_logs(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_action ON audit_logs(action, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_user ON audit_logs(user_id, created_at DESC);
`;

export function openDatabase(config: AppConfig): AppDatabase {
  const databasePath = config.databasePath;
  if (databasePath !== ':memory:') {
    fs.mkdirSync(path.dirname(databasePath), { recursive: true });
  }
  const db = new DatabaseSync(databasePath);
  db.exec('PRAGMA foreign_keys = ON;');
  db.exec('PRAGMA busy_timeout = 5000;');
  if (databasePath !== ':memory:') {
    db.exec('PRAGMA journal_mode = WAL;');
    db.exec('PRAGMA synchronous = NORMAL;');
  }
  db.exec(SCHEMA_SQL);

  const appDatabase: AppDatabase = {
    db,
    config,
    close() {
      try {
        db.close();
      } catch {
        /* already closed */
      }
    },
    transaction<T>(fn: () => T): T {
      db.exec('BEGIN IMMEDIATE');
      try {
        const result = fn();
        db.exec('COMMIT');
        return result;
      } catch (error) {
        try {
          db.exec('ROLLBACK');
        } catch {
          /* transaction may already be rolled back */
        }
        throw error;
      }
    },
  };
  return appDatabase;
}

export interface SeedResult {
  seeded: boolean;
  adminUsername?: string;
}

/**
 * Seed the first Super Admin only when the users table is empty. The seeded
 * account always has must_change_password = 1 so the development default
 * (admin / admin123) can never remain in active use.
 */
export async function seedDefaultAdmin(appDb: AppDatabase): Promise<SeedResult> {
  const { db, config } = appDb;
  const row = db.prepare('SELECT COUNT(*) AS count FROM users').get() as { count: number };
  if (Number(row.count) > 0) return { seeded: false };

  const passwordHash = await bcrypt.hash(config.defaultAdminPassword, config.bcryptRounds);
  const now = Date.now();
  const id = randomUUID();
  db.prepare(
    `INSERT INTO users (id, username, display_name, email, role, permissions, password_hash, is_active, must_change_password, created_at, updated_at, password_changed_at)
     VALUES (?, ?, ?, NULL, 'SUPER_ADMIN', '[]', ?, 1, 1, ?, ?, NULL)`,
  ).run(id, config.defaultAdminUsername, config.defaultAdminDisplayName, passwordHash, now, now);

  db.prepare(
    `INSERT INTO audit_logs (id, user_id, username, action, target_type, target_id, detail, ip, user_agent, created_at)
     VALUES (?, NULL, ?, 'system.admin_seeded', 'user', ?, ?, NULL, 'system', ?)`,
  ).run(
    randomUUID(),
    config.defaultAdminUsername,
    id,
    'Initial Super Admin created with a forced password change.',
    now,
  );

  return { seeded: true, adminUsername: config.defaultAdminUsername };
}

export async function initializeDatabase(config: AppConfig): Promise<AppDatabase & { seed: SeedResult }> {
  const appDb = openDatabase(config);
  const seed = await seedDefaultAdmin(appDb);

  // Production defence-in-depth: never leave the development default active.
  if (config.isProduction && !seed.seeded) {
    const weakRows = appDb.db
      .prepare("SELECT id, username, password_hash FROM users WHERE role = 'SUPER_ADMIN' AND is_active = 1")
      .all() as Array<{ id: string; username: string; password_hash: string }>;
    for (const row of weakRows) {
      const usesDevelopmentDefault = await bcrypt.compare('admin123', row.password_hash);
      if (usesDevelopmentDefault) {
        appDb.close();
        throw new Error(
          `Refusing to start: Super Admin "${row.username}" still uses the development default password. Reset it before running in production.`,
        );
      }
    }
  }

  return { ...appDb, seed };
}
