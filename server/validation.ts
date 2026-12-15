import {
  ADMIN_ASSIGNABLE_PERMISSIONS,
  EMAIL_MAX_LENGTH,
  PASSWORD_MAX_BYTES,
  PASSWORD_MIN_LENGTH,
  USERNAME_MAX_LENGTH,
  USERNAME_MIN_LENGTH,
  isRole,
  type Permission,
  type Role,
} from '../shared/auth.js';
import { badRequest } from './errors.js';

export const MAX_TITLE_LENGTH = 120;
export const MAX_ADDRESS_LENGTH = 500;
export const MAX_NOTES_LENGTH = 10_000;

const USERNAME_PATTERN = /^[A-Za-z0-9._-]+$/;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const SINGLE_LINE_CONTROL_PATTERN = /[\u0000-\u001F\u007F]/;
const MULTILINE_CONTROL_PATTERN = /[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/;
const WEAK_PASSWORDS = new Set([
  'admin123',
  'password',
  'password1',
  'password123',
  '12345678',
  '123456789',
  'qwerty123',
  'letmein123',
  'changeme',
]);

export type UnknownRecord = Record<string, unknown>;

export function asRecord(value: unknown, label = 'Request body'): UnknownRecord {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    throw badRequest(`${label} must be a JSON object.`);
  }
  return value as UnknownRecord;
}

function stringValue(value: unknown, label: string): string {
  if (typeof value !== 'string') throw badRequest(`${label} must be text.`);
  return value;
}

function assertNoControlCharacters(value: string, label: string, multiline: boolean): void {
  const pattern = multiline ? MULTILINE_CONTROL_PATTERN : SINGLE_LINE_CONTROL_PATTERN;
  if (pattern.test(value)) throw badRequest(`${label} contains unsupported control characters.`);
}

export function normalizeTitle(title: string): string {
  return title.trim().replace(/\s+/g, ' ');
}

export function normalizeTitleKey(title: string): string {
  return normalizeTitle(title).toLowerCase();
}

export function validateUsername(value: unknown): string {
  const username = stringValue(value, 'Username').trim();
  if (username.length < USERNAME_MIN_LENGTH || username.length > USERNAME_MAX_LENGTH) {
    throw badRequest(
      `Username must be between ${USERNAME_MIN_LENGTH} and ${USERNAME_MAX_LENGTH} characters.`,
    );
  }
  if (!USERNAME_PATTERN.test(username)) {
    throw badRequest('Username may contain only letters, numbers, dots, underscores and hyphens.');
  }
  return username;
}

export function validateLoginUsername(value: unknown): string {
  const username = stringValue(value, 'Username').trim();
  if (!username || username.length > USERNAME_MAX_LENGTH + 32) {
    throw badRequest('Enter your username and password.');
  }
  return username;
}

export function validateLoginPassword(value: unknown): string {
  const password = stringValue(value, 'Password');
  if (!password || password.length > 256) throw badRequest('Enter your username and password.');
  return password;
}

export function validateDisplayName(value: unknown): string {
  const displayName = stringValue(value, 'Display name').trim();
  if (!displayName || displayName.length > 80) {
    throw badRequest('Display name must be between 1 and 80 characters.');
  }
  assertNoControlCharacters(displayName, 'Display name', false);
  return displayName;
}

export function validateEmail(value: unknown): string | null {
  if (value === undefined || value === null || value === '') return null;
  const email = stringValue(value, 'Email').trim().toLowerCase();
  if (email.length > EMAIL_MAX_LENGTH || !EMAIL_PATTERN.test(email)) {
    throw badRequest('Enter a valid email address (or leave it empty).');
  }
  return email;
}

export function validateRole(value: unknown): Role {
  if (!isRole(value)) throw badRequest('Role must be SUPER_ADMIN, ADMIN or USER.');
  return value;
}

export function validatePermissions(value: unknown): Permission[] {
  if (value === undefined) return [];
  if (!Array.isArray(value) || value.length > 32) {
    throw badRequest('Permissions must be an array of permission names.');
  }
  const allowed = new Set<string>(ADMIN_ASSIGNABLE_PERMISSIONS);
  const result: Permission[] = [];
  for (const item of value) {
    if (typeof item !== 'string' || !allowed.has(item)) {
      throw badRequest(`Permission "${String(item)}" cannot be assigned to an ADMIN account.`);
    }
    if (!result.includes(item as Permission)) result.push(item as Permission);
  }
  return result;
}

export function assertPasswordPolicy(
  password: unknown,
  options: { username: string; currentPassword?: string },
): string {
  const value = stringValue(password, 'New password');
  if (value.length < PASSWORD_MIN_LENGTH) {
    throw badRequest(`Password must be at least ${PASSWORD_MIN_LENGTH} characters long.`);
  }
  if (Buffer.byteLength(value, 'utf8') > PASSWORD_MAX_BYTES) {
    throw badRequest(`Password must be at most ${PASSWORD_MAX_BYTES} bytes (UTF-8).`);
  }
  if (value !== value.trim()) {
    throw badRequest('Password must not begin or end with whitespace.');
  }
  if (!/\p{L}/u.test(value) || !/\p{N}/u.test(value)) {
    throw badRequest('Password must contain at least one letter and one number.');
  }
  const lowered = value.toLowerCase();
  if (WEAK_PASSWORDS.has(lowered)) {
    throw badRequest('Choose a stronger password — this one is commonly used.');
  }
  if (lowered === options.username.toLowerCase()) {
    throw badRequest('Password must not be the same as the username.');
  }
  if (options.currentPassword !== undefined && value === options.currentPassword) {
    throw badRequest('New password must be different from the current password.');
  }
  return value;
}

export function validateBoolean(value: unknown, label: string): boolean {
  if (typeof value !== 'boolean') throw badRequest(`${label} must be true or false.`);
  return value;
}

export function validateCoordinates(lat: unknown, lng: unknown): { lat: number; lng: number } {
  if (typeof lat !== 'number' || !Number.isFinite(lat) || lat < -90 || lat > 90) {
    throw badRequest('Latitude must be a finite number between -90 and 90.');
  }
  if (typeof lng !== 'number' || !Number.isFinite(lng) || lng < -180 || lng > 180) {
    throw badRequest('Longitude must be a finite number between -180 and 180.');
  }
  return { lat, lng };
}

export function validateAccuracy(value: unknown): number | undefined {
  if (value === undefined || value === null) return undefined;
  if (typeof value !== 'number' || !Number.isFinite(value) || value < 0 || value > 10_000_000) {
    throw badRequest('GPS accuracy must be a non-negative number of metres.');
  }
  return value;
}

const SELECTION_SOURCES = new Set(['click', 'drag', 'geolocation', 'history', 'saved']);

export function validateSource(value: unknown): string | undefined {
  if (value === undefined || value === null || value === '') return undefined;
  if (typeof value !== 'string' || !SELECTION_SOURCES.has(value)) {
    throw badRequest('Location source is invalid.');
  }
  return value;
}

export function validateTitle(value: unknown): string {
  const title = normalizeTitle(stringValue(value, 'Location name'));
  if (!title) throw badRequest('Please give this location a title.');
  if (title.length > MAX_TITLE_LENGTH) {
    throw badRequest(`Title must be ${MAX_TITLE_LENGTH} characters or fewer.`);
  }
  assertNoControlCharacters(title, 'Title', false);
  return title;
}

export function validateAddress(value: unknown): string {
  if (value === undefined || value === null) return '';
  const address = stringValue(value, 'Address').trim();
  if (address.length > MAX_ADDRESS_LENGTH) {
    throw badRequest(`Address must be ${MAX_ADDRESS_LENGTH} characters or fewer.`);
  }
  assertNoControlCharacters(address, 'Address', true);
  return address;
}

export function validateNotes(value: unknown): string {
  if (value === undefined || value === null) return '';
  const notes = stringValue(value, 'Notes');
  if (notes.length > MAX_NOTES_LENGTH) {
    throw badRequest(`Notes must be ${MAX_NOTES_LENGTH} characters or fewer.`);
  }
  assertNoControlCharacters(notes, 'Notes', true);
  return notes;
}

export interface LocationCreateInput {
  title: string;
  lat: number;
  lng: number;
  address: string;
  notes: string;
  accuracyMeters?: number;
  source?: string;
}

export function validateLocationCreate(body: unknown): LocationCreateInput {
  const record = asRecord(body);
  const { lat, lng } = validateCoordinates(record.lat, record.lng);
  return {
    title: validateTitle(record.title),
    lat,
    lng,
    address: validateAddress(record.address),
    notes: validateNotes(record.notes),
    accuracyMeters: validateAccuracy(record.accuracyMeters),
    source: validateSource(record.source),
  };
}

export interface LocationUpdateInput {
  title?: string;
  address?: string;
  notes?: string;
}

export function validateLocationUpdate(body: unknown): LocationUpdateInput {
  const record = asRecord(body);
  const patch: LocationUpdateInput = {};
  if (record.title !== undefined) patch.title = validateTitle(record.title);
  if (record.address !== undefined) patch.address = validateAddress(record.address);
  if (record.notes !== undefined) patch.notes = validateNotes(record.notes);
  if (Object.keys(patch).length === 0) {
    throw badRequest('Provide at least one of title, address or notes.');
  }
  return patch;
}

export function validateSearch(value: unknown): string {
  if (value === undefined || value === null) return '';
  if (typeof value !== 'string') throw badRequest('Search must be text.');
  return value.trim().slice(0, 200);
}

export function validateLimit(value: unknown, fallback: number, max: number): number {
  if (value === undefined || value === null || value === '') return fallback;
  const parsed = Number(value);
  if (!Number.isInteger(parsed) || parsed < 1 || parsed > max) {
    throw badRequest(`Limit must be an integer between 1 and ${max}.`);
  }
  return parsed;
}

export function validateScope(value: unknown): 'mine' | 'all' {
  if (value === undefined || value === null || value === '') return 'mine';
  if (value === 'mine' || value === 'all') return value;
  throw badRequest('Scope must be "mine" or "all".');
}

export function validateRoleFilter(value: unknown): Role | undefined {
  if (value === undefined || value === null || value === '') return undefined;
  return validateRole(value);
}

export function validateStatusFilter(value: unknown): 'active' | 'disabled' | undefined {
  if (value === undefined || value === null || value === '') return undefined;
  if (value === 'active' || value === 'disabled') return value;
  throw badRequest('Status must be "active" or "disabled".');
}

export function validateFormat(value: unknown): 'pdf' | 'csv' {
  if (value === 'pdf' || value === 'csv') return value;
  throw badRequest('Export format must be pdf or csv.');
}

export function validateExportCount(value: unknown): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0 || value > 100_000) {
    throw badRequest('Export count is invalid.');
  }
  return value;
}
