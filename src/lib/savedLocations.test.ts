import { describe, expect, it } from 'vitest';
import type { SavedLocation } from '../types/location';
import {
  applyEditToSavedLocation,
  createRecordId,
  createSavedLocation,
  filterSavedLocations,
  findDuplicate,
  isSavedLocation,
  sortSavedLocations,
} from './savedLocations';

const BASE_TIME = new Date(2026, 11, 15, 14, 30, 5).getTime();

function makeRecord(overrides: Partial<SavedLocation> = {}): SavedLocation {
  return {
    id: 'rec-1',
    title: 'Dhaka Office',
    lat: 23.810331,
    lng: 90.412531,
    address: 'Road 5, Dhanmondi, Dhaka, Bangladesh',
    notes: 'Meet reception at gate 2',
    createdAt: BASE_TIME,
    updatedAt: BASE_TIME,
    ...overrides,
  };
}

describe('createSavedLocation', () => {
  it('builds a validated record with a unique id and timestamps', () => {
    const record = createSavedLocation(
      {
        title: '  Dhaka   Office  ',
        lat: 23.810331,
        lng: 90.412531,
        address: 'Road 5, Dhaka',
        notes: 'Gate 2',
        accuracyMeters: 18,
        source: 'geolocation',
      },
      BASE_TIME,
    );
    expect(record.title).toBe('Dhaka Office');
    expect(record.id).toBeTruthy();
    expect(record.createdAt).toBe(BASE_TIME);
    expect(record.updatedAt).toBe(BASE_TIME);
    expect(record.accuracyMeters).toBe(18);
    expect(record.source).toBe('geolocation');
    expect(createRecordId()).not.toBe(createRecordId());
  });

  it('rejects empty titles and out-of-range / non-finite coordinates', () => {
    const base = { lat: 23.8, lng: 90.4, address: '', notes: '' };
    expect(() => createSavedLocation({ ...base, title: '   ' })).toThrow(/title/i);
    expect(() => createSavedLocation({ ...base, title: 'X', lat: 91 })).toThrow(/Latitude/);
    expect(() => createSavedLocation({ ...base, title: 'X', lng: -181 })).toThrow(/Longitude/);
    expect(() => createSavedLocation({ ...base, title: 'X', lat: Number.NaN })).toThrow(/Latitude/);
  });

  it('rejects over-long titles and notes', () => {
    const base = { lat: 23.8, lng: 90.4, address: '', notes: '' };
    expect(() => createSavedLocation({ ...base, title: 'x'.repeat(121) })).toThrow(/120/);
    expect(() => createSavedLocation({ ...base, title: 'X', notes: 'x'.repeat(10_001) })).toThrow(/10_000|10000/);
  });
});

describe('applyEditToSavedLocation', () => {
  it('edits title/address/notes while preserving id, coordinates and createdAt', () => {
    const original = makeRecord();
    const edited = applyEditToSavedLocation(
      original,
      { title: 'New Title', address: 'New Address', notes: 'ঢাকায় মিটিং' },
      BASE_TIME + 1000,
    );
    expect(edited.id).toBe(original.id);
    expect(edited.lat).toBe(original.lat);
    expect(edited.createdAt).toBe(original.createdAt);
    expect(edited.updatedAt).toBe(BASE_TIME + 1000);
    expect(edited.title).toBe('New Title');
    expect(edited.notes).toBe('ঢাকায় মিটিং');
  });
});

describe('findDuplicate', () => {
  const existing = makeRecord();

  it('flags the same title at the same coordinates (case/space-insensitive)', () => {
    expect(
      findDuplicate([existing], { title: '  dhaka   office ', lat: 23.810331, lng: 90.412531 }),
    ).toBe(existing);
  });

  it('allows the same place under a different title and different places alike', () => {
    expect(
      findDuplicate([existing], { title: 'Other Name', lat: 23.810331, lng: 90.412531 }),
    ).toBeUndefined();
    expect(
      findDuplicate([existing], { title: 'Dhaka Office', lat: 23.9, lng: 90.412531 }),
    ).toBeUndefined();
  });

  it('ignores the record itself when excluding by id', () => {
    expect(
      findDuplicate([existing], { title: 'Dhaka Office', lat: 23.810331, lng: 90.412531 }, existing.id),
    ).toBeUndefined();
  });
});

describe('filterSavedLocations', () => {
  const records = [
    makeRecord({ id: '1', title: 'Dhaka Office', address: 'Road 5, Dhaka', notes: 'Gate 2' }),
    makeRecord({
      id: '2',
      title: 'Chattogram Depot',
      address: 'Port Road, Chattogram',
      notes: 'বাংলা নোট: সকাল ৯টায় ডেলিভারি',
    }),
  ];

  it('returns everything for a blank query without mutating input', () => {
    const result = filterSavedLocations(records, '  ');
    expect(result.map((r) => r.id)).toEqual(['1', '2']);
    expect(result).not.toBe(records);
  });

  it('searches title, address and notes case-insensitively, including Bangla', () => {
    expect(filterSavedLocations(records, 'dhaka').map((r) => r.id)).toEqual(['1']);
    expect(filterSavedLocations(records, 'PORT ROAD').map((r) => r.id)).toEqual(['2']);
    expect(filterSavedLocations(records, 'বাংলা').map((r) => r.id)).toEqual(['2']);
    expect(filterSavedLocations(records, 'gate').map((r) => r.id)).toEqual(['1']);
    expect(filterSavedLocations(records, 'no-such-place')).toEqual([]);
  });
});

describe('sortSavedLocations', () => {
  it('sorts newest/oldest by createdAt without mutating the input', () => {
    const records = [
      makeRecord({ id: 'old', createdAt: 100, updatedAt: 100 }),
      makeRecord({ id: 'new', createdAt: 300, updatedAt: 300 }),
      makeRecord({ id: 'mid', createdAt: 200, updatedAt: 200 }),
    ];
    expect(sortSavedLocations(records, 'newest').map((r) => r.id)).toEqual(['new', 'mid', 'old']);
    expect(sortSavedLocations(records, 'oldest').map((r) => r.id)).toEqual(['old', 'mid', 'new']);
    expect(records.map((r) => r.id)).toEqual(['old', 'new', 'mid']);
  });
});

describe('isSavedLocation', () => {
  it('accepts well-formed records and rejects malformed persisted data', () => {
    expect(isSavedLocation(makeRecord())).toBe(true);
    expect(isSavedLocation({ ...makeRecord(), notes: undefined })).toBe(false);
    expect(isSavedLocation({ ...makeRecord(), lat: '23.8' })).toBe(false);
    expect(isSavedLocation(null)).toBe(false);
    expect(isSavedLocation('record')).toBe(false);
  });
});
