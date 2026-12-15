/**
 * Test-time local database harness.
 * Installs fake-indexeddb (no real IndexedDB in jsdom/Node test envs) and
 * points the app at a fresh, uniquely-named Dexie database per test so
 * tests are fully isolated and run entirely on-device code paths.
 */
import 'fake-indexeddb/auto';
import { LocationFinderDB, setDbForTests } from '../core/database/db';
import { SESSION_STORAGE_KEY } from '../features/auth/authService';

const g = globalThis as unknown as Record<string, unknown>;
// Node-env service tests have no window/localStorage: provide a minimal shim.
if (typeof g.window === 'undefined') g.window = g;
if (typeof g.localStorage === 'undefined') {
  const store = new Map<string, string>();
  g.localStorage = {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => { store.set(k, String(v)); },
    removeItem: (k: string) => { store.delete(k); },
    clear: () => { store.clear(); },
    key: (i: number) => [...store.keys()][i] ?? null,
    get length() { return store.size; },
  };
}

let counter = 0;

/** Swap in a brand-new empty local database and clear the session pointer. */
export async function resetLocalDb(): Promise<LocationFinderDB> {
  counter += 1;
  const db = new LocationFinderDB(`ocl-test-${Date.now()}-${counter}`);
  setDbForTests(db);
  try { g.window && (g.window as Window).localStorage?.removeItem(SESSION_STORAGE_KEY); } catch { /* noop */ }
  try { (g.localStorage as Storage).removeItem(SESSION_STORAGE_KEY); } catch { /* noop */ }
  await db.open();
  return db;
}

/** jsdom gaps used by the app (theme hook, router scroll). Safe to call in Node too. */
export function installDomStubs(): void {
  const win = g.window as unknown as Record<string, unknown> | undefined;
  if (!win) return;
  if (typeof win.scrollTo !== 'function') win.scrollTo = () => undefined;
  if (typeof win.matchMedia !== 'function') {
    win.matchMedia = (query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: () => undefined,
      removeListener: () => undefined,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
      dispatchEvent: () => false,
    });
  }
}
