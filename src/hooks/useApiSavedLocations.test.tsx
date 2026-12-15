// @vitest-environment jsdom
import { act, cleanup, renderHook, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { PublicUser } from '../../shared/auth';
import { setStoredCsrfToken } from '../auth/api';
import { useApiSavedLocations, type LocationScope } from './useApiSavedLocations';
import { clearCsrfState, installFetchMock } from '../test-utils/apiMock';
import { makeLocation, makeUser } from '../test-utils/fixtures';

const CSRF = 'test-csrf-token-1234567890';
const regularUser = makeUser({ id: 'user-1', username: 'jane', displayName: 'Jane Doe' });

beforeEach(() => {
  document.cookie = `ocl_csrf=${CSRF}; path=/`;
  setStoredCsrfToken(null);
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  clearCsrfState();
  setStoredCsrfToken(null);
});

describe('useApiSavedLocations', () => {
  it('loads scoped records and evaluates edit/delete rights per owner', async () => {
    const own = makeLocation({ id: 'loc-own', userId: 'user-1', title: 'My Office' });
    const other = makeLocation({
      id: 'loc-other',
      userId: 'user-2',
      title: 'Other Office',
      ownerUsername: 'bob',
      ownerDisplayName: 'Bob Smith',
    });
    const mock = installFetchMock(({ url, method }) => {
      if (url === '/api/locations?scope=mine' && method === 'GET') {
        return { status: 200, body: { locations: [own, other] } };
      }
      return undefined;
    });

    const notify = vi.fn();
    const { result } = renderHook(() =>
      useApiSavedLocations({ notify, scope: 'mine', user: regularUser }),
    );
    expect(result.current.isLoading).toBe(true);

    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.loadError).toBeNull();
    expect(result.current.records.map((record) => record.id)).toEqual(['loc-own', 'loc-other']);
    expect(mock.calls).toHaveLength(1);
    expect(result.current.canManage(result.current.records[0])).toBe(true);
    expect(result.current.canManage(result.current.records[1])).toBe(false);

    // A Super Admin may manage every record (locations.manage_all).
    const superAdmin = makeUser({ id: 'root-1', username: 'root', role: 'SUPER_ADMIN' });
    const { result: adminResult } = renderHook(() =>
      useApiSavedLocations({ notify, scope: 'mine', user: superAdmin }),
    );
    await waitFor(() => expect(adminResult.current.isLoading).toBe(false));
    expect(adminResult.current.canManage(other)).toBe(true);
  });

  it('creates, updates and deletes locations through the API and reports outcomes', async () => {
    const created = makeLocation({
      id: 'loc-new',
      title: 'New Place',
      lat: 23.7806,
      lng: 90.4074,
      address: 'Dhanmondi, Dhaka',
      notes: 'First note',
      source: 'click',
      accuracyMeters: 12,
    });
    const updated = { ...created, title: 'Renamed Place', notes: 'Edited note', updatedAt: created.updatedAt + 5000 };
    const mock = installFetchMock(({ url, method, body, headers }) => {
      if (method === 'GET' && url === '/api/locations?scope=mine') {
        return { status: 200, body: { locations: [] } };
      }
      if (method === 'POST' && url === '/api/locations') {
        return { status: 201, body: { location: created } };
      }
      if (method === 'PATCH' && url === '/api/locations/loc-new') {
        expect(body).toEqual({ title: 'Renamed Place', address: 'Dhanmondi, Dhaka', notes: 'Edited note' });
        expect(headers['x-csrf-token']).toBe(CSRF);
        return { status: 200, body: { location: updated } };
      }
      if (method === 'DELETE' && url === '/api/locations/loc-new') {
        expect(headers['x-csrf-token']).toBe(CSRF);
        return { status: 204 };
      }
      return undefined;
    });

    const notify = vi.fn();
    const { result } = renderHook(() =>
      useApiSavedLocations({ notify, scope: 'mine', user: regularUser }),
    );
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    await act(async () => {
      const outcome = await result.current.addLocation({
        title: 'New Place',
        lat: 23.7806,
        lng: 90.4074,
        address: 'Dhanmondi, Dhaka',
        notes: 'First note',
        accuracyMeters: 12,
        source: 'click',
      });
      expect(outcome.ok).toBe(true);
    });

    const postCall = mock.calls.find((call) => call.method === 'POST' && call.url === '/api/locations');
    expect(postCall?.headers['x-csrf-token']).toBe(CSRF);
    expect(postCall?.body).toEqual({
      title: 'New Place',
      lat: 23.7806,
      lng: 90.4074,
      address: 'Dhanmondi, Dhaka',
      notes: 'First note',
      accuracyMeters: 12,
      source: 'click',
    });
    expect(result.current.records.map((record) => record.id)).toEqual(['loc-new']);
    expect(notify).toHaveBeenLastCalledWith('Saved “New Place” to your location notes.', 'success');

    await act(async () => {
      const outcome = await result.current.updateLocation('loc-new', {
        title: 'Renamed Place',
        address: 'Dhanmondi, Dhaka',
        notes: 'Edited note',
      });
      expect(outcome.ok).toBe(true);
    });
    expect(result.current.records[0].title).toBe('Renamed Place');
    expect(result.current.records[0].notes).toBe('Edited note');
    expect(notify).toHaveBeenLastCalledWith('Updated “Renamed Place”.', 'success');

    let deleted = false;
    await act(async () => {
      deleted = await result.current.deleteLocation('loc-new');
    });
    expect(deleted).toBe(true);
    expect(result.current.records).toEqual([]);
    expect(notify).toHaveBeenLastCalledWith('Deleted “Renamed Place”.', 'success');
  });

  it('reloads with the all-users scope and surfaces load errors without crashing', async () => {
    const superAdmin = makeUser({ id: 'root-1', username: 'root', role: 'SUPER_ADMIN' });
    const allRecords = [
      makeLocation({ id: 'loc-a', userId: 'user-1', ownerUsername: 'jane' }),
      makeLocation({ id: 'loc-b', userId: 'user-2', ownerUsername: 'bob', ownerDisplayName: 'Bob Smith' }),
    ];
    let failAll = false;
    installFetchMock(({ url }) => {
      if (url === '/api/locations?scope=mine') return { status: 200, body: { locations: [allRecords[0]] } };
      if (url === '/api/locations?scope=all') {
        if (failAll) {
          return {
            status: 500,
            body: { error: { code: 'INTERNAL_ERROR', message: 'The scope could not be loaded.' } },
          };
        }
        return { status: 200, body: { locations: allRecords } };
      }
      return undefined;
    });

    const notify = vi.fn();
    const { result, rerender } = renderHook(
      ({ scope }: { scope: LocationScope }) =>
        useApiSavedLocations({ notify, scope, user: superAdmin as PublicUser }),
      { initialProps: { scope: 'mine' as LocationScope } },
    );
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.records).toHaveLength(1);

    rerender({ scope: 'all' });
    await waitFor(() => expect(result.current.records).toHaveLength(2));
    expect(result.current.records[1].ownerUsername).toBe('bob');
    expect(result.current.isLoading).toBe(false);

    failAll = true;
    rerender({ scope: 'mine' });
    await waitFor(() => expect(result.current.records).toHaveLength(1));
    rerender({ scope: 'all' });
    await waitFor(() => expect(result.current.loadError).toBe('The scope could not be loaded.'));
    expect(result.current.isLoading).toBe(false);
    expect(notify).toHaveBeenCalledWith('The scope could not be loaded.', 'error');
  });

  it('records export authorization calls and reports API failures', async () => {
    const mock = installFetchMock(({ url, method, body, headers }) => {
      if (method === 'GET' && url === '/api/locations?scope=mine') {
        return { status: 200, body: { locations: [] } };
      }
      if (method === 'POST' && url === '/api/locations/exports') {
        expect(headers['x-csrf-token']).toBe(CSRF);
        expect(body).toEqual({ format: 'csv', count: 3, scope: 'mine' });
        return { status: 204 };
      }
      if (method === 'POST' && url === '/api/locations') {
        return {
          status: 403,
          body: { error: { code: 'FORBIDDEN', message: 'You cannot add locations in this scope.' } },
        };
      }
      return undefined;
    });

    const notify = vi.fn();
    const { result } = renderHook(() =>
      useApiSavedLocations({ notify, scope: 'mine', user: regularUser }),
    );
    await waitFor(() => expect(result.current.isLoading).toBe(false));

    let exported = false;
    await act(async () => {
      exported = await result.current.recordExport('csv', 3, 'mine');
    });
    expect(exported).toBe(true);
    expect(notify).not.toHaveBeenCalled();

    await act(async () => {
      const outcome = await result.current.addLocation({
        title: 'Blocked',
        lat: 1,
        lng: 2,
        address: '',
        notes: '',
      });
      expect(outcome).toEqual({ ok: false, message: 'You cannot add locations in this scope.' });
    });
    expect(notify).toHaveBeenCalledWith('You cannot add locations in this scope.', 'error');
    expect(mock.calls.some((call) => call.url === '/api/locations/exports')).toBe(true);
  });
});
