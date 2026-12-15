import { useCallback, useEffect, useRef, useState } from 'react';
import {
  deleteSavedLocation,
  loadSavedLocations,
  persistSavedLocation,
} from '../lib/noteStorage';
import {
  applyEditToSavedLocation,
  createSavedLocation,
  findDuplicate,
  SavedLocationValidationError,
  type CreateSavedLocationInput,
} from '../lib/savedLocations';
import type { SavedLocation } from '../types/location';

export type SaveResult =
  | { ok: true; record: SavedLocation }
  | { ok: false; message: string };

interface UseSavedLocationsOptions {
  notify: (message: string, kind: 'success' | 'error') => void;
}

/**
 * Owns the saved-location notes: loads them from IndexedDB (localStorage
 * fallback) on mount and exposes validated add / edit / delete operations.
 * Every mutation is validated and duplicate-guarded before it persists, and
 * storage failures surface as toasts instead of silently dropping data.
 */
export function useSavedLocations({ notify }: UseSavedLocationsOptions) {
  const [records, setRecords] = useState<SavedLocation[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const recordsRef = useRef<SavedLocation[]>(records);
  recordsRef.current = records;

  useEffect(() => {
    let cancelled = false;
    loadSavedLocations()
      .then((loaded) => {
        if (cancelled) return;
        setRecords(loaded);
        setIsLoading(false);
      })
      .catch((error: unknown) => {
        if (cancelled) return;
        const message =
          error instanceof Error && error.message
            ? error.message
            : 'Your saved locations could not be loaded from browser storage.';
        setLoadError(message);
        setIsLoading(false);
        notify(message, 'error');
      });
    return () => {
      cancelled = true;
    };
    // notify is stable (App memoises it); run once on mount.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const addLocation = useCallback(
    async (input: CreateSavedLocationInput): Promise<SaveResult> => {
      let record: SavedLocation;
      try {
        record = createSavedLocation(input);
      } catch (error) {
        return {
          ok: false,
          message:
            error instanceof SavedLocationValidationError
              ? error.message
              : 'Could not validate this location. Please check the title and notes.',
        };
      }
      const duplicate = findDuplicate(recordsRef.current, record);
      if (duplicate) {
        return {
          ok: false,
          message: `“${duplicate.title}” is already saved at these coordinates. Edit the existing record instead of saving a duplicate.`,
        };
      }
      try {
        await persistSavedLocation(record);
      } catch (error) {
        const message =
          error instanceof Error ? error.message : 'Could not persist this location.';
        notify(message, 'error');
        return { ok: false, message };
      }
      setRecords((current) => [record, ...current]);
      notify(`Saved “${record.title}” to your location notes.`, 'success');
      return { ok: true, record };
    },
    [notify],
  );

  const updateLocation = useCallback(
    async (
      id: string,
      patch: { title: string; address: string; notes: string },
    ): Promise<SaveResult> => {
      const existing = recordsRef.current.find((record) => record.id === id);
      if (!existing) {
        return { ok: false, message: 'This saved location no longer exists.' };
      }
      let updated: SavedLocation;
      try {
        updated = applyEditToSavedLocation(existing, patch);
      } catch (error) {
        return {
          ok: false,
          message:
            error instanceof SavedLocationValidationError
              ? error.message
              : 'Could not validate the edits. Please check the title and notes.',
        };
      }
      const duplicate = findDuplicate(recordsRef.current, updated, id);
      if (duplicate) {
        return {
          ok: false,
          message: `Another record called “${duplicate.title}” already exists at these coordinates.`,
        };
      }
      try {
        await persistSavedLocation(updated);
      } catch (error) {
        const message =
          error instanceof Error ? error.message : 'Could not persist the changes.';
        notify(message, 'error');
        return { ok: false, message };
      }
      setRecords((current) => current.map((record) => (record.id === id ? updated : record)));
      notify(`Updated “${updated.title}”.`, 'success');
      return { ok: true, record: updated };
    },
    [notify],
  );

  const deleteLocation = useCallback(
    async (id: string): Promise<boolean> => {
      const existing = recordsRef.current.find((record) => record.id === id);
      try {
        await deleteSavedLocation(id);
      } catch (error) {
        const message =
          error instanceof Error ? error.message : 'Could not delete this location.';
        notify(message, 'error');
        return false;
      }
      setRecords((current) => current.filter((record) => record.id !== id));
      notify(existing ? `Deleted “${existing.title}”.` : 'Location deleted.', 'success');
      return true;
    },
    [notify],
  );

  return { records, isLoading, loadError, addLocation, updateLocation, deleteLocation };
}
