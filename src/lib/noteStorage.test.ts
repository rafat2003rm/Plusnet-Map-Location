// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SavedLocation } from '../types/location';
import {
  deleteSavedLocation,
  getNoteRepository,
  loadSavedLocations,
  localStorageNoteRepository,
  NoteStorageError,
  persistSavedLocation,
  setNoteRepositoryForTests,
} from './noteStorage';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

function makeRecord(overrides: Partial<SavedLocation> = {}): SavedLocation {
  return {
    id: 'rec-storage-1',
    title: 'Dhaka Office',
    lat: 23.810331,
    lng: 90.412531,
    address: 'Road 5, Dhaka',
    notes: 'Gate 2',
    createdAt: TS,
    updatedAt: TS,
    ...overrides,
  };
}

beforeEach(() => {
  window.localStorage.clear();
  setNoteRepositoryForTests(null);
});

afterEach(() => {
  vi.restoreAllMocks();
  setNoteRepositoryForTests(null);
  window.localStorage.clear();
});

describe('localStorage fallback repository', () => {
  it('puts, reloads (simulated restart) and deletes records', async () => {
    const record = makeRecord();
    await localStorageNoteRepository.put(record);
    // A fresh load from storage — as after a browser refresh/restart.
    const loaded = await localStorageNoteRepository.loadAll();
    expect(loaded).toEqual([record]);

    await localStorageNoteRepository.remove(record.id);
    expect(await localStorageNoteRepository.loadAll()).toEqual([]);
  });

  it('updates in place by id instead of duplicating', async () => {
    await localStorageNoteRepository.put(makeRecord());
    await localStorageNoteRepository.put(makeRecord({ title: 'Renamed', updatedAt: TS + 10 }));
    const loaded = await localStorageNoteRepository.loadAll();
    expect(loaded).toHaveLength(1);
    expect(loaded[0].title).toBe('Renamed');
  });

  it('ignores malformed persisted data instead of crashing', async () => {
    window.localStorage.setItem('ocl-saved-locations-v1', JSON.stringify([{ nope: true }, makeRecord()]));
    const loaded = await localStorageNoteRepository.loadAll();
    expect(loaded).toHaveLength(1);
    expect(loaded[0].id).toBe('rec-storage-1');
  });
});

describe('repository selection', () => {
  it('uses localStorage when IndexedDB is unavailable (jsdom)', () => {
    expect(typeof indexedDB).toBe('undefined');
    expect(getNoteRepository()).toBe(localStorageNoteRepository);
  });
});

describe('load/persist/delete helpers', () => {
  it('round-trips a record through the session repository', async () => {
    setNoteRepositoryForTests(localStorageNoteRepository);
    const record = makeRecord({ id: 'rec-session' });
    await persistSavedLocation(record);
    expect((await loadSavedLocations()).map((r) => r.id)).toEqual(['rec-session']);
    await deleteSavedLocation('rec-session');
    expect(await loadSavedLocations()).toEqual([]);
  });

  it('surfaces storage failures as typed NoteStorageError (quota etc.)', async () => {
    setNoteRepositoryForTests(localStorageNoteRepository);
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('QuotaExceededError');
    });
    await expect(persistSavedLocation(makeRecord())).rejects.toBeInstanceOf(NoteStorageError);
  });

  it('loadSavedLocations defaults work without an explicit repository', async () => {
    await localStorageNoteRepository.put(makeRecord());
    const loaded = await loadSavedLocations();
    expect(loaded.map((r) => r.id)).toEqual(['rec-storage-1']);
  });
});
