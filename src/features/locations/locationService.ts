/**
 * Local saved-location service. Permissions and data isolation are enforced
 * here (data-access layer), not just in the UI:
 *  - a USER only ever reads/writes their own records;
 *  - `locations.view_all` holders may read every record (owner labels added);
 *  - editing/deleting another user's record requires `locations.manage_all`
 *    (Super Admin). Non-owners without it get NOT_FOUND (no existence leak).
 */
import {
  canManageAllLocations,
  canViewAllLocations,
  type PublicUser,
} from '../../../shared/auth';
import { logAudit } from '../../core/application/audit';
import { getDb, type StoredLocation } from '../../core/database/db';
import { LocalError, forbidden, notFound } from '../../core/security/errors';
import {
  applyEditToSavedLocation,
  createSavedLocation,
  findDuplicate,
  type CreateSavedLocationInput,
} from '../../lib/savedLocations';
import type { SavedLocation } from '../../types/location';

export type LocationScope = 'mine' | 'all';

export interface LocationEditPatch {
  title: string;
  address: string;
  notes: string;
  favorite?: boolean;
  category?: string;
  tags?: string[];
}

function withOwnerLabels(record: StoredLocation, ownerById: Map<string, StoredLocation['ownerUsername']>): SavedLocation {
  const owner = ownerById.get(record.userId);
  return { ...record, ...(owner ? { ownerUsername: owner } : {}) };
}

async function ownerMap(): Promise<Map<string, string>> {
  const users = await getDb().users.toArray();
  return new Map(users.map((u) => [u.id, u.username]));
}

/** List records visible to `user` under `scope`, newest first. */
export async function listLocations(user: PublicUser, scope: LocationScope): Promise<SavedLocation[]> {
  if (scope === 'all' && !canViewAllLocations(user)) throw forbidden();
  const db = getDb();
  const rows = scope === 'all'
    ? await db.locations.toArray()
    : await db.locations.where('userId').equals(user.id).toArray();
  rows.sort((a, b) => b.createdAt - a.createdAt);
  if (scope !== 'all') return rows;
  const owners = await ownerMap();
  return rows.map((r) => withOwnerLabels(r, owners));
}

/** Create a record owned by `user`. Duplicate (same coords+title, same owner) is rejected. */
export async function createLocation(user: PublicUser, input: CreateSavedLocationInput): Promise<SavedLocation> {
  const mine = await getDb().locations.where('userId').equals(user.id).toArray();
  if (findDuplicate(mine, input)) {
    throw new LocalError('This exact location with the same title is already in your saved notes.', { status: 409, code: 'CONFLICT' });
  }
  const base = createSavedLocation(input);
  const record: StoredLocation = { ...base, userId: user.id, favorite: false, category: '', tags: [] };
  await getDb().locations.add(record);
  await logAudit({ userId: user.id, username: user.username, action: 'location.created', targetType: 'location', targetId: record.id, detail: `Saved “${record.title}”.` });
  return record;
}

async function loadManageable(user: PublicUser, id: string): Promise<StoredLocation> {
  const record = await getDb().locations.get(id);
  if (!record) throw notFound();
  if (record.userId === user.id || canManageAllLocations(user)) return record;
  throw notFound(); // do not leak existence to non-owners
}

export async function updateLocation(user: PublicUser, id: string, patch: LocationEditPatch): Promise<SavedLocation> {
  const record = await loadManageable(user, id);
  const edited = applyEditToSavedLocation(record, { title: patch.title, address: patch.address, notes: patch.notes });
  const next: StoredLocation = {
    ...edited,
    userId: record.userId,
    favorite: patch.favorite ?? record.favorite ?? false,
    category: (patch.category ?? record.category ?? '').trim().slice(0, 60),
    tags: (patch.tags ?? record.tags ?? []).map((t) => t.trim()).filter(Boolean).slice(0, 12),
  };
  await getDb().locations.put(next);
  await logAudit({ userId: user.id, username: user.username, action: 'location.updated', targetType: 'location', targetId: id, detail: `Updated “${next.title}”.` });
  return next;
}

export async function deleteLocation(user: PublicUser, id: string): Promise<void> {
  const record = await loadManageable(user, id);
  await getDb().locations.delete(id);
  await logAudit({ userId: user.id, username: user.username, action: 'location.deleted', targetType: 'location', targetId: id, detail: `Deleted “${record.title}”.` });
}

export async function setLocationFavorite(user: PublicUser, id: string, favorite: boolean): Promise<SavedLocation> {
  const record = await loadManageable(user, id);
  const next = { ...record, favorite, updatedAt: Date.now() };
  await getDb().locations.put(next);
  return next;
}

/** Record an export in the local audit log (mirrors the old server audit). */
export async function recordExportAudit(user: PublicUser, format: 'pdf' | 'csv', count: number, scope: LocationScope): Promise<void> {
  await logAudit({ userId: user.id, username: user.username, action: 'locations.exported', targetType: null, targetId: null, detail: `Exported ${count} record(s) as ${format.toUpperCase()} (scope: ${scope}).` });
}

export function canManageRecord(user: PublicUser, record: SavedLocation): boolean {
  return record.userId === user.id || canManageAllLocations(user);
}
