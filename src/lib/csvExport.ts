/**
 * CSV export for saved-location notes.
 *
 * Format guarantees (Excel-friendly):
 * - UTF-8 with BOM (\uFEFF) so Excel opens Bangla/Unicode text correctly.
 * - CRLF line endings.
 * - RFC 4180-style escaping: fields containing commas, double quotes or
 *   line breaks are wrapped in quotes and inner quotes are doubled —
 *   multi-line notes therefore survive a round-trip intact.
 * - Spreadsheet formula-injection protection: user-controlled text fields
 *   that could be interpreted as a formula (=, +, -, @, tab, CR, even after
 *   leading whitespace) are prefixed with a single quote. Numeric fields
 *   (coordinates, serial, date/time) are never altered, so negative
 *   coordinates keep their minus sign.
 * - Coordinates at the app's standard display precision (6+ decimals).
 */
import type { SavedLocation } from '../types/location';
import { formatCoordinate, formatSavedDate, formatSavedTime } from './format';

export const CSV_HEADERS = ['SL', 'Location Name', 'Full Address', 'Latitude', 'Longitude', 'Notes', 'Saved Date', 'Saved Time', 'Owner'] as const;

/**
 * Prefix a user-controlled text value if a spreadsheet could interpret it as
 * a formula. Leading whitespace/control characters are considered too because
 * some spreadsheet apps trim or ignore them before evaluating the cell.
 */
export function neutralizeCsvFormula(value: string): string {
  if (/^[\s]*[=+\-@]/.test(value) || /^[\t\r]/.test(value)) {
    return `'${value}`;
  }
  return value;
}

/** Escape one CSV field per RFC 4180. */
export function escapeCsvField(value: string): string {
  if (/[",\r\n]/.test(value)) {
    return `"${value.replace(/"/g, '""')}"`;
  }
  return value;
}

/** Neutralise formula prefixes for free-text fields, then apply RFC 4180 escaping. */
export function escapeCsvText(value: string): string {
  return escapeCsvField(neutralizeCsvFormula(value));
}

function rowForRecord(record: SavedLocation, serial: number): string[] {
  return [
    String(serial),
    escapeCsvText(record.title),
    escapeCsvText(record.address),
    escapeCsvField(formatCoordinate(record.lat)),
    escapeCsvField(formatCoordinate(record.lng)),
    escapeCsvText(record.notes),
    escapeCsvField(formatSavedDate(record.createdAt)),
    escapeCsvField(formatSavedTime(record.createdAt)),
    escapeCsvText(record.ownerUsername ?? record.ownerDisplayName ?? record.userId ?? ''),
  ];
}

/**
 * Build the complete CSV document (with BOM) for the given records, in the
 * order provided. An empty list yields a header-only file.
 */
export function buildCsv(records: SavedLocation[]): string {
  const lines = [CSV_HEADERS.join(',')];
  records.forEach((record, index) => {
    lines.push(rowForRecord(record, index + 1).join(','));
  });
  return `\uFEFF${lines.join('\r\n')}\r\n`;
}

/** The CSV as a UTF-8 blob (BOM included by {@link buildCsv}). */
export function buildCsvBlob(records: SavedLocation[]): Blob {
  return new Blob([buildCsv(records)], { type: 'text/csv;charset=utf-8' });
}
