/**
 * Persistent storage for saved-location notes.
 *
 * Primary store: IndexedDB (database `ocl-location-notes`, object store
 * `savedLocations`) — durable across refreshes/restarts and far roomier
 * than localStorage. If IndexedDB is unavailable (very old browser,
 * private-mode quirks, quota errors), the repository transparently falls
 * back to a localStorage-backed store for the rest of the session so the
 * app keeps working instead of losing the user's notes.
 *
 * All functions return promises and surface failures as
 * {@link NoteStorageError} so the UI can toast a clear message.
 */
import type { SavedLocation } from '../types/location';
import { isSavedLocation } from './savedLocations';

export const NOTE_DB_NAME = 'ocl-location-notes';
export const NOTE_DB_VERSION = 1;
export const NOTE_STORE_NAME = 'savedLocations';
export const NOTE_LS_KEY = 'ocl-saved-locations-v1';

export class NoteStorageError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'NoteStorageError';
  }
}

export interface NoteRepository {
  loadAll(): Promise<SavedLocation[]>;
  put(record: SavedLocation): Promise<void>;
  remove(id: string): Promise<void>;
}

function storageFailure(error: unknown): NoteStorageError {
  if (error instanceof NoteStorageError) return error;
  const detail = error instanceof Error && error.message ? ` (${error.message})` : '';
  return new NoteStorageError(
    `Could not save your location notes in this browser${detail}. Your notes may not persist after a refresh — try freeing browser storage and saving again.`,
  );
}

// ── IndexedDB repository ────────────────────────────────────────────────────

function hasIndexedDb(): boolean {
  return typeof indexedDB !== 'undefined';
}

let dbPromise: Promise<IDBDatabase> | null = null;

function openDatabase(): Promise<IDBDatabase> {
  if (dbPromise) return dbPromise;
  dbPromise = new Promise<IDBDatabase>((resolve, reject) => {
    let request: IDBOpenDBRequest;
    try {
      request = indexedDB.open(NOTE_DB_NAME, NOTE_DB_VERSION);
    } catch (error) {
      reject(error);
      return;
    }
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(NOTE_STORE_NAME)) {
        db.createObjectStore(NOTE_STORE_NAME, { keyPath: 'id' });
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('IndexedDB open failed'));
    request.onblocked = () => reject(new Error('IndexedDB is blocked by another tab'));
  });
  // A failed open must not poison later attempts (e.g. transient quota).
  dbPromise.catch(() => {
    dbPromise = null;
  });
  return dbPromise;
}

function idbRequestToPromise<T>(request: IDBRequest<T>): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('IndexedDB request failed'));
  });
}

function idbTransactionDone(transaction: IDBTransaction): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    transaction.oncomplete = () => resolve();
    transaction.onerror = () => reject(transaction.error ?? new Error('IndexedDB transaction failed'));
    transaction.onabort = () => reject(transaction.error ?? new Error('IndexedDB transaction aborted'));
  });
}

export const indexedDbNoteRepository: NoteRepository = {
  async loadAll(): Promise<SavedLocation[]> {
    const db = await openDatabase();
    const tx = db.transaction(NOTE_STORE_NAME, 'readonly');
    const records = await idbRequestToPromise(tx.objectStore(NOTE_STORE_NAME).getAll() as IDBRequest<unknown[]>);
    return (Array.isArray(records) ? records.filter(isSavedLocation) : []).sort(
      (a, b) => b.createdAt - a.createdAt,
    );
  },
  async put(record: SavedLocation): Promise<void> {
    const db = await openDatabase();
    const tx = db.transaction(NOTE_STORE_NAME, 'readwrite');
    tx.objectStore(NOTE_STORE_NAME).put(record);
    await idbTransactionDone(tx);
  },
  async remove(id: string): Promise<void> {
    const db = await openDatabase();
    const tx = db.transaction(NOTE_STORE_NAME, 'readwrite');
    tx.objectStore(NOTE_STORE_NAME).delete(id);
    await idbTransactionDone(tx);
  },
};

// ── localStorage fallback repository ────────────────────────────────────────

function readLocalStorageRecords(): SavedLocation[] {
  try {
    const raw = window.localStorage.getItem(NOTE_LS_KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(isSavedLocation);
  } catch {
    return [];
  }
}

function writeLocalStorageRecords(records: SavedLocation[]): void {
  try {
    window.localStorage.setItem(NOTE_LS_KEY, JSON.stringify(records));
  } catch (error) {
    throw storageFailure(error);
  }
}

export const localStorageNoteRepository: NoteRepository = {
  async loadAll(): Promise<SavedLocation[]> {
    return readLocalStorageRecords().sort((a, b) => b.createdAt - a.createdAt);
  },
  async put(record: SavedLocation): Promise<void> {
    const records = readLocalStorageRecords().filter((item) => item.id !== record.id);
    records.push(record);
    writeLocalStorageRecords(records);
  },
  async remove(id: string): Promise<void> {
    writeLocalStorageRecords(readLocalStorageRecords().filter((item) => item.id !== id));
  },
};

// ── Repository selection with graceful fallback ─────────────────────────────

let activeRepository: NoteRepository | null = null;

/**
 * The repository for this session: IndexedDB when available. Once IndexedDB
 * fails for any operation, we stick to localStorage for the session so
 * reads/writes stay consistent instead of flipping stores mid-flight.
 */
export function getNoteRepository(): NoteRepository {
  if (activeRepository) return activeRepository;
  activeRepository = hasIndexedDb() ? indexedDbNoteRepository : localStorageNoteRepository;
  return activeRepository;
}

/** Test helper: pin (or reset, with null) the session repository. */
export function setNoteRepositoryForTests(repository: NoteRepository | null): void {
  activeRepository = repository;
}

function fallBackToLocalStorage(): void {
  activeRepository = localStorageNoteRepository;
  dbPromise = null;
}

/** Load all saved locations (IndexedDB first, localStorage fallback). */
export async function loadSavedLocations(
  repository: NoteRepository = getNoteRepository(),
): Promise<SavedLocation[]> {
  try {
    return await repository.loadAll();
  } catch (error) {
    if (repository === indexedDbNoteRepository) {
      fallBackToLocalStorage();
      return localStorageNoteRepository.loadAll();
    }
    throw storageFailure(error);
  }
}

/** Persist one record (insert or update by ID). */
export async function persistSavedLocation(
  record: SavedLocation,
  repository: NoteRepository = getNoteRepository(),
): Promise<void> {
  try {
    await repository.put(record);
  } catch (error) {
    if (repository === indexedDbNoteRepository) {
      fallBackToLocalStorage();
      try {
        await localStorageNoteRepository.put(record);
        return;
      } catch (fallbackError) {
        throw storageFailure(fallbackError);
      }
    }
    throw storageFailure(error);
  }
}

/** Delete one record by ID. */
export async function deleteSavedLocation(
  id: string,
  repository: NoteRepository = getNoteRepository(),
): Promise<void> {
  try {
    await repository.remove(id);
  } catch (error) {
    if (repository === indexedDbNoteRepository) {
      fallBackToLocalStorage();
      try {
        await localStorageNoteRepository.remove(id);
        return;
      } catch (fallbackError) {
        throw storageFailure(fallbackError);
      }
    }
    throw storageFailure(error);
  }
}
