/**
 * Vitest setup (runs before each test file's module graph).
 * Installs fake-indexeddb onto BOTH globalThis and window: in the jsdom
 * environment Dexie reads `indexedDB`/`IDBKeyRange` from the Node global,
 * while `fake-indexeddb/auto` alone would only define them on `window`.
 * This must run before any module imports Dexie.
 */
import {
  IDBCursor,
  IDBCursorWithValue,
  IDBDatabase,
  IDBFactory,
  IDBIndex,
  IDBKeyRange,
  IDBObjectStore,
  IDBOpenDBRequest,
  IDBRecord,
  IDBRequest,
  IDBTransaction,
  IDBVersionChangeEvent,
  indexedDB,
} from 'fake-indexeddb';

const g = globalThis as unknown as Record<string, unknown>;
const values: Record<string, unknown> = {
  indexedDB,
  IDBCursor,
  IDBCursorWithValue,
  IDBDatabase,
  IDBFactory,
  IDBIndex,
  IDBKeyRange,
  IDBObjectStore,
  IDBOpenDBRequest,
  IDBRecord,
  IDBRequest,
  IDBTransaction,
  IDBVersionChangeEvent,
};
for (const [key, value] of Object.entries(values)) {
  try { Object.defineProperty(g, key, { value, configurable: true, writable: true }); } catch { /* already defined */ }
}
if (typeof window !== 'undefined') {
  for (const [key, value] of Object.entries(values)) {
    try { Object.defineProperty(window, key, { value, configurable: true, writable: true }); } catch { /* noop */ }
  }
}
