// @vitest-environment jsdom
import { act, renderHook, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SavedLocation } from '../types/location';
import {
  localStorageNoteRepository,
  setNoteRepositoryForTests,
  type NoteRepository,
} from '../lib/noteStorage';
import { useSavedLocations } from './useSavedLocations';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

function makeRecord(overrides: Partial<SavedLocation> = {}): SavedLocation {
  return {
    id: 'hook-rec-1',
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

/** In-memory repository so hook tests never depend on jsdom storage quirks. */
function memoryRepository(initial: SavedLocation[] = []): NoteRepository & { records: SavedLocation[] } {
  const records = [...initial];
  return {
    records,
    async loadAll() {
      return [...records].sort((a, b) => b.createdAt - a.createdAt);
    },
    async put(record) {
      const index = records.findIndex((item) => item.id === record.id);
      if (index >= 0) records[index] = record;
      else records.push(record);
    },
    async remove(id) {
      const index = records.findIndex((item) => item.id === id);
      if (index >= 0) records.splice(index, 1);
    },
  };
}

beforeEach(() => {
  window.localStorage.clear();
  setNoteRepositoryForTests(memoryRepository());
});

afterEach(() => {
  setNoteRepositoryForTests(null);
  window.localStorage.clear();
});

describe('useSavedLocations', () => {
  it('loads persisted records on mount', async () => {
    setNoteRepositoryForTests(memoryRepository([makeRecord()]));
    const { result } = renderHook(() => useSavedLocations({ notify: vi.fn() }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.records.map((r) => r.id)).toEqual(['hook-rec-1']);
    expect(result.current.loadError).toBeNull();
  });

  it('adds a validated record, persists it and toasts success', async () => {
    const notify = vi.fn();
    const repository = memoryRepository();
    setNoteRepositoryForTests(repository);
    const { result } = renderHook(() => useSavedLocations({ notify }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.addLocation>> | undefined;
    await act(async () => {
      outcome = await result.current.addLocation({
        title: 'Chattogram Depot',
        lat: 22.3569,
        lng: 91.7832,
        address: 'Port Road',
        notes: 'বাংলা নোট',
      });
    });

    expect(outcome?.ok).toBe(true);
    expect(result.current.records).toHaveLength(1);
    expect(repository.records[0].title).toBe('Chattogram Depot');
    expect(notify).toHaveBeenCalledWith(expect.stringContaining('Saved'), 'success');
  });

  it('rejects a duplicate (same title + coordinates) without persisting', async () => {
    const repository = memoryRepository([makeRecord()]);
    setNoteRepositoryForTests(repository);
    const { result } = renderHook(() => useSavedLocations({ notify: vi.fn() }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.addLocation>> | undefined;
    await act(async () => {
      outcome = await result.current.addLocation({
        title: 'dhaka office',
        lat: 23.810331,
        lng: 90.412531,
        address: 'Road 5, Dhaka',
        notes: 'duplicate attempt',
      });
    });
    expect(outcome?.ok).toBe(false);
    expect(outcome && !outcome.ok ? outcome.message : '').toMatch(/already saved/i);
    expect(repository.records).toHaveLength(1);
  });

  it('rejects invalid input without persisting', async () => {
    const repository = memoryRepository();
    setNoteRepositoryForTests(repository);
    const { result } = renderHook(() => useSavedLocations({ notify: vi.fn() }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    let outcome: Awaited<ReturnType<typeof result.current.addLocation>> | undefined;
    await act(async () => {
      outcome = await result.current.addLocation({
        title: '   ',
        lat: 23.8,
        lng: 90.4,
        address: '',
        notes: '',
      });
    });
    expect(outcome?.ok).toBe(false);
    expect(repository.records).toHaveLength(0);
  });

  it('edits and deletes records with persistence', async () => {
    const repository = memoryRepository([makeRecord()]);
    setNoteRepositoryForTests(repository);
    const notify = vi.fn();
    const { result } = renderHook(() => useSavedLocations({ notify }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let updated: Awaited<ReturnType<typeof result.current.updateLocation>> | undefined;
    await act(async () => {
      updated = await result.current.updateLocation('hook-rec-1', {
        title: 'HQ Dhaka',
        address: 'Road 7, Dhaka',
        notes: 'Edited notes',
      });
    });
    expect(updated?.ok).toBe(true);
    expect(result.current.records[0].title).toBe('HQ Dhaka');
    expect(repository.records[0].title).toBe('HQ Dhaka');

    let deleted = false;
    await act(async () => {
      deleted = await result.current.deleteLocation('hook-rec-1');
    });
    expect(deleted).toBe(true);
    expect(result.current.records).toHaveLength(0);
    expect(repository.records).toHaveLength(0);
  });

  it('surfaces storage failures and keeps the UI state consistent', async () => {
    const failing: NoteRepository = {
      async loadAll() {
        return [];
      },
      async put() {
        throw new Error('QuotaExceededError: storage full');
      },
      async remove() {
        throw new Error('storage full');
      },
    };
    setNoteRepositoryForTests(failing);
    const notify = vi.fn();
    const { result } = renderHook(() => useSavedLocations({ notify }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let outcome: Awaited<ReturnType<typeof result.current.addLocation>> | undefined;
    await act(async () => {
      outcome = await result.current.addLocation({
        title: 'Failing save',
        lat: 23.8,
        lng: 90.4,
        address: '',
        notes: '',
      });
    });
    expect(outcome?.ok).toBe(false);
    expect(result.current.records).toHaveLength(0);
    expect(notify).toHaveBeenCalledWith(expect.stringMatching(/storage full/i), 'error');
  });

  it('loads from the localStorage fallback repository end-to-end', async () => {
    setNoteRepositoryForTests(localStorageNoteRepository);
    await localStorageNoteRepository.put(makeRecord({ id: 'ls-rec' }));
    const { result } = renderHook(() => useSavedLocations({ notify: vi.fn() }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.records.map((r) => r.id)).toEqual(['ls-rec']);
  });
});
