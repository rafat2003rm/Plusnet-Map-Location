import { useCallback, useEffect, useRef, useState } from 'react';
import { canManageAllLocations, type PublicUser } from '../../shared/auth';
import { apiFetch, describeError, isApiError } from '../auth/api';
import type { CreateSavedLocationInput } from '../lib/savedLocations';
import type { SavedLocation, SelectionSource } from '../types/location';

export type LocationScope = 'mine' | 'all';

export type ApiSaveResult =
  | { ok: true; record: SavedLocation }
  | { ok: false; message: string };

interface UseApiSavedLocationsOptions {
  notify: (message: string, kind: 'success' | 'error') => void;
  /** 'all' lists every user's records (requires locations.view_all server-side). */
  scope: LocationScope;
  user: PublicUser;
}

interface LocationListResponse {
  locations: SavedLocation[];
}

interface LocationResponse {
  location: SavedLocation;
}

const VALID_SOURCES = new Set<SelectionSource>(['click', 'drag', 'geolocation', 'history', 'saved']);

function normalizeRecord(raw: SavedLocation): SavedLocation {
  const source = VALID_SOURCES.has(raw.source as SelectionSource)
    ? (raw.source as SelectionSource)
    : undefined;
  return {
    id: raw.id,
    ...(raw.userId ? { userId: raw.userId } : {}),
    ...(raw.ownerUsername ? { ownerUsername: raw.ownerUsername } : {}),
    ...(raw.ownerDisplayName ? { ownerDisplayName: raw.ownerDisplayName } : {}),
    title: raw.title,
    lat: raw.lat,
    lng: raw.lng,
    address: raw.address ?? '',
    notes: raw.notes ?? '',
    ...(typeof raw.accuracyMeters === 'number' && Number.isFinite(raw.accuracyMeters)
      ? { accuracyMeters: raw.accuracyMeters }
      : {}),
    ...(source ? { source } : {}),
    createdAt: raw.createdAt,
    updatedAt: raw.updatedAt,
  };
}

function isAbortError(error: unknown): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'name' in error &&
    (error as { name?: string }).name === 'AbortError'
  );
}

/**
 * Server-backed saved locations for the authenticated application.
 *
 * Every record lives in SQLite behind the ownership-checked API. The caller
 * selects the scope: `mine` only ever returns the signed-in user's records;
 * `all` is offered only to accounts holding `locations.view_all`.
 */
export function useApiSavedLocations({ notify, scope, user }: UseApiSavedLocationsOptions) {
  const [records, setRecords] = useState<SavedLocation[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [loadedScope, setLoadedScope] = useState<LocationScope | null>(null);
  const recordsRef = useRef<SavedLocation[]>(records);
  recordsRef.current = records;
  const requestSeqRef = useRef(0);
  const notifyRef = useRef(notify);
  notifyRef.current = notify;

  const load = useCallback(async (targetScope: LocationScope, signal?: AbortSignal) => {
    const requestId = ++requestSeqRef.current;
    setIsLoading(true);
    setLoadError(null);
    try {
      const data = await apiFetch<LocationListResponse>(
        `/api/locations?scope=${targetScope}`,
        { signal },
      );
      if (requestSeqRef.current !== requestId) return;
      setRecords((data.locations ?? []).map(normalizeRecord));
      setLoadedScope(targetScope);
      setIsLoading(false);
    } catch (error) {
      if (isAbortError(error) || requestSeqRef.current !== requestId) return;
      const message = describeError(error, 'Your saved locations could not be loaded.');
      setLoadError(message);
      setLoadedScope(targetScope);
      setIsLoading(false);
      if (!(isApiError(error) && error.status === 401)) {
        notifyRef.current(message, 'error');
      }
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void load(scope, controller.signal);
    return () => controller.abort();
  }, [scope, load]);

  // If the signed-in identity changes (e.g. username edited by an admin) the
  // ownership checks in the UI must follow; records reload on scope change and
  // this keeps owner labels fresh after a manual refresh.
  const reload = useCallback(async () => {
    await load(scope);
  }, [load, scope]);

  const addLocation = useCallback(
    async (input: CreateSavedLocationInput): Promise<ApiSaveResult> => {
      try {
        const data = await apiFetch<LocationResponse>('/api/locations', {
          method: 'POST',
          body: {
            title: input.title,
            lat: input.lat,
            lng: input.lng,
            address: input.address,
            notes: input.notes,
            ...(typeof input.accuracyMeters === 'number'
              ? { accuracyMeters: input.accuracyMeters }
              : {}),
            ...(input.source ? { source: input.source } : {}),
          },
        });
        const record = normalizeRecord(data.location);
        if (scope === 'mine') {
          setRecords((current) => [record, ...current]);
        } else {
          // In the all-users view refresh so ordering/owner metadata stay authoritative.
          await load(scope);
        }
        notifyRef.current(`Saved “${record.title}” to your location notes.`, 'success');
        return { ok: true, record };
      } catch (error) {
        const message = describeError(error, 'Could not save this location.');
        if (!(isApiError(error) && error.status === 401)) notifyRef.current(message, 'error');
        return { ok: false, message };
      }
    },
    [load, scope],
  );

  const updateLocation = useCallback(
    async (
      id: string,
      patch: { title: string; address: string; notes: string },
    ): Promise<ApiSaveResult> => {
      try {
        const data = await apiFetch<LocationResponse>(`/api/locations/${encodeURIComponent(id)}`, {
          method: 'PATCH',
          body: patch,
        });
        const updated = normalizeRecord(data.location);
        setRecords((current) =>
          current.map((record) => (record.id === id ? { ...record, ...updated } : record)),
        );
        notifyRef.current(`Updated “${updated.title}”.`, 'success');
        return { ok: true, record: updated };
      } catch (error) {
        const message = describeError(error, 'Could not save the changes.');
        if (!(isApiError(error) && error.status === 401)) notifyRef.current(message, 'error');
        return { ok: false, message };
      }
    },
    [],
  );

  const deleteLocation = useCallback(async (id: string): Promise<boolean> => {
    const existing = recordsRef.current.find((record) => record.id === id);
    try {
      await apiFetch<void>(`/api/locations/${encodeURIComponent(id)}`, { method: 'DELETE' });
      setRecords((current) => current.filter((record) => record.id !== id));
      notifyRef.current(
        existing ? `Deleted “${existing.title}”.` : 'Location deleted.',
        'success',
      );
      return true;
    } catch (error) {
      const message = describeError(error, 'Could not delete this location.');
      if (!(isApiError(error) && error.status === 401)) notifyRef.current(message, 'error');
      return false;
    }
  }, []);

  /** Record an export in the server audit log before the browser download starts. */
  const recordExport = useCallback(
    async (format: 'pdf' | 'csv', count: number, exportScope: LocationScope): Promise<boolean> => {
      try {
        await apiFetch<void>('/api/locations/exports', {
          method: 'POST',
          body: { format, count, scope: exportScope },
        });
        return true;
      } catch (error) {
        const message = describeError(error, 'The export could not be authorized.');
        if (!(isApiError(error) && error.status === 401)) notifyRef.current(message, 'error');
        return false;
      }
    },
    [],
  );

  const canManage = useCallback(
    (record: SavedLocation): boolean => {
      if (canManageAllLocations(user)) return true;
      return record.userId === user.id;
    },
    [user],
  );

  return {
    records,
    isLoading: isLoading || loadedScope !== scope,
    loadError,
    reload,
    addLocation,
    updateLocation,
    deleteLocation,
    recordExport,
    canManage,
  };
}
