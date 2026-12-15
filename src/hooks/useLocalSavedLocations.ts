import { useCallback, useEffect, useRef, useState } from 'react';
import type { PublicUser } from '../../shared/auth';
import {
  canManageRecord,
  createLocation,
  deleteLocation as deleteLocationRecord,
  listLocations,
  recordExportAudit,
  updateLocation as updateLocationRecord,
  type LocationEditPatch,
  type LocationScope,
} from '../features/locations/locationService';
import type { CreateSavedLocationInput } from '../lib/savedLocations';
import type { SavedLocation } from '../types/location';

export type { LocationScope };

export type LocalSaveResult =
  | { ok: true; record: SavedLocation }
  | { ok: false; message: string };

interface UseLocalSavedLocationsOptions {
  notify: (message: string, kind: 'success' | 'error') => void;
  scope: LocationScope;
  user: PublicUser;
}

/**
 * Local (IndexedDB) saved locations for the signed-in user. Replaces the
 * former API-backed hook: all reads/writes go through locationService,
 * which enforces ownership/permissions against the on-device database.
 */
export function useLocalSavedLocations({ notify, scope, user }: UseLocalSavedLocationsOptions) {
  const [records, setRecords] = useState<SavedLocation[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const recordsRef = useRef<SavedLocation[]>(records);
  recordsRef.current = records;
  const notifyRef = useRef(notify);
  notifyRef.current = notify;
  const userRef = useRef(user);
  userRef.current = user;

  const load = useCallback(async (targetScope: LocationScope) => {
    setIsLoading(true);
    setLoadError(null);
    try {
      const rows = await listLocations(userRef.current, targetScope);
      setRecords(rows);
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Your saved locations could not be loaded.';
      setLoadError(message);
      notifyRef.current(message, 'error');
    } finally {
      setIsLoading(false);
    }
  }, []);

  useEffect(() => {
    void load(scope);
  }, [scope, user.id, load]);

  const reload = useCallback(async () => { await load(scope); }, [load, scope]);

  const addLocation = useCallback(async (input: CreateSavedLocationInput): Promise<LocalSaveResult> => {
    try {
      const record = await createLocation(userRef.current, input);
      if (scope === 'mine') setRecords((current) => [record, ...current]);
      else await load(scope);
      notifyRef.current(`Saved “${record.title}” to your location notes.`, 'success');
      return { ok: true, record };
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Could not save this location.';
      notifyRef.current(message, 'error');
      return { ok: false, message };
    }
  }, [load, scope]);

  const updateLocation = useCallback(async (id: string, patch: LocationEditPatch): Promise<LocalSaveResult> => {
    try {
      const updated = await updateLocationRecord(userRef.current, id, patch);
      setRecords((current) => current.map((r) => (r.id === id ? updated : r)));
      notifyRef.current(`Updated “${updated.title}”.`, 'success');
      return { ok: true, record: updated };
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Could not save the changes.';
      notifyRef.current(message, 'error');
      return { ok: false, message };
    }
  }, []);

  const deleteLocation = useCallback(async (id: string): Promise<boolean> => {
    const existing = recordsRef.current.find((r) => r.id === id);
    try {
      await deleteLocationRecord(userRef.current, id);
      setRecords((current) => current.filter((r) => r.id !== id));
      notifyRef.current(existing ? `Deleted “${existing.title}”.` : 'Location deleted.', 'success');
      return true;
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Could not delete this location.';
      notifyRef.current(message, 'error');
      return false;
    }
  }, []);

  const recordExport = useCallback(async (format: 'pdf' | 'csv', count: number, exportScope: LocationScope): Promise<boolean> => {
    try {
      await recordExportAudit(userRef.current, format, count, exportScope);
      return true;
    } catch (error) {
      const message = error instanceof Error ? error.message : 'The export could not be recorded.';
      notifyRef.current(message, 'error');
      return false;
    }
  }, []);

  const canManage = useCallback((record: SavedLocation) => canManageRecord(userRef.current, record), []);

  return { records, isLoading, loadError, reload, addLocation, updateLocation, deleteLocation, recordExport, canManage };
}
