/**
 * Pure domain logic for saved-location notes: creation, validation,
 * duplicate detection, searching and sorting.
 *
 * Records are only ever built from real coordinates supplied by the caller
 * (map click, marker drag, or GPS fix) — this module never fabricates a
 * location. Storage lives in `noteStorage.ts`; this file has no I/O so it
 * can be unit-tested exhaustively.
 */
import type { SavedLocation, SavedLocationSort, SelectionSource } from '../types/location';
import { coordinateKey } from './format';

export const MAX_TITLE_LENGTH = 120;
export const MAX_NOTES_LENGTH = 10_000;
export const MAX_ADDRESS_LENGTH = 500;

export interface CreateSavedLocationInput {
  title: string;
  lat: number;
  lng: number;
  /** Full resolved address, or '' when the geocoder found none. */
  address: string;
  notes: string;
  accuracyMeters?: number;
  source?: SelectionSource;
  favorite?: boolean;
  category?: string;
  tags?: string[];
}

export interface SaveLocationDraft {
  title: string;
  notes: string;
}

export class SavedLocationValidationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'SavedLocationValidationError';
  }
}

/** Generate a unique record ID (UUID when available, else a safe fallback). */
export function createRecordId(): string {
  const cryptoObject = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined;
  if (cryptoObject && typeof cryptoObject.randomUUID === 'function') {
    return cryptoObject.randomUUID();
  }
  const random =
    cryptoObject && typeof cryptoObject.getRandomValues === 'function'
      ? Array.from(cryptoObject.getRandomValues(new Uint8Array(8)))
          .map((byte) => byte.toString(16).padStart(2, '0'))
          .join('')
      : Math.random().toString(16).slice(2);
  return `loc-${Date.now().toString(36)}-${random}`;
}

function validateCoordinates(lat: number, lng: number): void {
  if (!Number.isFinite(lat) || lat < -90 || lat > 90) {
    throw new SavedLocationValidationError(`Latitude must be a number between -90 and 90, got ${lat}.`);
  }
  if (!Number.isFinite(lng) || lng < -180 || lng > 180) {
    throw new SavedLocationValidationError(`Longitude must be a number between -180 and 180, got ${lng}.`);
  }
}

export function normalizeTitle(title: string): string {
  return title.trim().replace(/\s+/g, ' ');
}

/** Validate + normalize the user-editable fields of a record. */
export function validateEditableFields(input: {
  title: string;
  address?: string;
  notes?: string;
}): { title: string; address: string; notes: string } {
  const title = normalizeTitle(input.title ?? '');
  if (!title) {
    throw new SavedLocationValidationError('Please give this location a title.');
  }
  if (title.length > MAX_TITLE_LENGTH) {
    throw new SavedLocationValidationError(`Title must be ${MAX_TITLE_LENGTH} characters or fewer.`);
  }
  const address = (input.address ?? '').trim();
  if (address.length > MAX_ADDRESS_LENGTH) {
    throw new SavedLocationValidationError(`Address must be ${MAX_ADDRESS_LENGTH} characters or fewer.`);
  }
  const notes = input.notes ?? '';
  if (notes.length > MAX_NOTES_LENGTH) {
    throw new SavedLocationValidationError(`Notes must be ${MAX_NOTES_LENGTH} characters or fewer.`);
  }
  return { title, address, notes };
}

/** Build a new saved-location record from a real picked point + user text. */
export function createSavedLocation(input: CreateSavedLocationInput, now: number = Date.now()): SavedLocation {
  validateCoordinates(input.lat, input.lng);
  const { title, address, notes } = validateEditableFields({
    title: input.title,
    address: input.address,
    notes: input.notes,
  });
  return {
    id: createRecordId(),
    title,
    lat: input.lat,
    lng: input.lng,
    address,
    notes,
    ...(typeof input.accuracyMeters === 'number' && Number.isFinite(input.accuracyMeters)
      ? { accuracyMeters: input.accuracyMeters }
      : {}),
    ...(input.source ? { source: input.source } : {}),
    favorite: input.favorite ?? false,
    category: input.category ?? '',
    tags: input.tags ?? [],
    createdAt: now,
    updatedAt: now,
  };
}

/** Return a copy of `record` with edited title/address/notes (id + coords kept). */
export function applyEditToSavedLocation(
  record: SavedLocation,
  patch: { title: string; address: string; notes: string },
  now: number = Date.now(),
): SavedLocation {
  const { title, address, notes } = validateEditableFields(patch);
  return { ...record, title, address, notes, updatedAt: now };
}

/**
 * Accidental-duplicate guard: a record is a duplicate when another record
 * (with a different ID) has the same coordinates (at display precision)
 * and the same title, ignoring case and extra whitespace. Saving the same
 * place under a genuinely different title stays allowed.
 */
export function findDuplicate(
  records: SavedLocation[],
  candidate: { title: string; lat: number; lng: number },
  excludeId?: string,
): SavedLocation | undefined {
  const key = coordinateKey(candidate.lat, candidate.lng);
  const normalizedTitle = normalizeTitle(candidate.title).toLowerCase();
  return records.find(
    (record) =>
      record.id !== excludeId &&
      coordinateKey(record.lat, record.lng) === key &&
      normalizeTitle(record.title).toLowerCase() === normalizedTitle,
  );
}

/** Search by title, address, notes (and a coordinate substring). Case-insensitive. */
export function filterSavedLocations(records: SavedLocation[], query: string): SavedLocation[] {
  const needle = query.trim().toLowerCase();
  if (!needle) return [...records];
  return records.filter((record) => {
    const haystacks = [
      record.title,
      record.address,
      record.notes,
      `${record.lat}, ${record.lng}`,
      coordinateKey(record.lat, record.lng),
    ];
    return haystacks.some((text) => text.toLowerCase().includes(needle));
  });
}

/** Sort by creation time without mutating the input array. */
export function sortSavedLocations(records: SavedLocation[], sort: SavedLocationSort): SavedLocation[] {
  const copy = [...records];
  copy.sort((a, b) => (sort === 'newest' ? b.createdAt - a.createdAt : a.createdAt - b.createdAt));
  return copy;
}

/** Type guard used when loading persisted records from storage. */
export function isSavedLocation(value: unknown): value is SavedLocation {
  if (typeof value !== 'object' || value === null) return false;
  const record = value as Partial<SavedLocation>;
  return (
    typeof record.id === 'string' &&
    record.id.length > 0 &&
    typeof record.title === 'string' &&
    typeof record.lat === 'number' &&
    Number.isFinite(record.lat) &&
    typeof record.lng === 'number' &&
    Number.isFinite(record.lng) &&
    typeof record.address === 'string' &&
    typeof record.notes === 'string' &&
    typeof record.createdAt === 'number' &&
    Number.isFinite(record.createdAt) &&
    typeof record.updatedAt === 'number' &&
    Number.isFinite(record.updatedAt)
  );
}
