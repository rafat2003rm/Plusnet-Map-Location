// @vitest-environment jsdom
import { act, cleanup, renderHook, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createFirstSuperAdmin } from '../features/auth/authService';
import { useLocalSavedLocations } from './useLocalSavedLocations';
import { installDomStubs, resetLocalDb } from '../test-utils/localTestDb';
import type { PublicUser } from '../../shared/auth';

let saUser: PublicUser;

beforeEach(async () => {
  installDomStubs();
  await resetLocalDb();
  const { user } = await createFirstSuperAdmin({
    username: 'root', displayName: 'Root', password: 'RootPass123',
  });
  saUser = user;
});

afterEach(() => cleanup());

describe('useLocalSavedLocations', () => {
  it('creates, lists, edits and deletes records in the local database', async () => {
    const notify = vi.fn();
    const { result } = renderHook(() => useLocalSavedLocations({ notify, scope: 'mine', user: saUser }));
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.records).toHaveLength(0);

    let createdId = '';
    await act(async () => {
      const outcome = await result.current.addLocation({
        title: 'Test Place', lat: 23.810331, lng: 90.412531, address: 'Dhaka', notes: 'hello',
      });
      expect(outcome.ok).toBe(true);
      if (outcome.ok) createdId = outcome.record.id;
    });
    await waitFor(() => expect(result.current.records).toHaveLength(1));
    expect(result.current.records[0]?.userId).toBe(saUser.id);
    expect(result.current.canManage(result.current.records[0]!)).toBe(true);

    await act(async () => {
      const outcome = await result.current.updateLocation(createdId, {
        title: 'Test Place 2', address: 'Dhaka', notes: 'updated', favorite: true,
      });
      expect(outcome.ok).toBe(true);
    });
    await waitFor(() => expect(result.current.records[0]?.title).toBe('Test Place 2'));
    expect(result.current.records[0]?.favorite).toBe(true);

    await act(async () => {
      expect(await result.current.deleteLocation(createdId)).toBe(true);
    });
    await waitFor(() => expect(result.current.records).toHaveLength(0));
  });
});
