import { describe, expect, it } from 'vitest';
import type { SavedLocation } from '../types/location';
import {
  buildCsv,
  buildCsvBlob,
  CSV_HEADERS,
  escapeCsvField,
  escapeCsvText,
  neutralizeCsvFormula,
} from './csvExport';
import { buildExportFilename } from './download';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

function makeRecord(overrides: Partial<SavedLocation> = {}): SavedLocation {
  return {
    id: 'rec-1',
    title: 'Dhaka Office',
    lat: 23.810331,
    lng: 90.412531,
    address: 'Road 5, Dhanmondi, Dhaka, Bangladesh',
    notes: 'Meet at gate 2',
    createdAt: TS,
    updatedAt: TS,
    ...overrides,
  };
}

describe('escapeCsvField', () => {
  it('leaves plain fields untouched', () => {
    expect(escapeCsvField('plain text')).toBe('plain text');
  });

  it('quotes fields with commas, doubles quotes and keeps newlines', () => {
    expect(escapeCsvField('a,b')).toBe('"a,b"');
    expect(escapeCsvField('Say "hi"')).toBe('"Say ""hi"""');
    expect(escapeCsvField('line1\nline2')).toBe('"line1\nline2"');
  });
});

describe('buildCsv', () => {
  it('emits UTF-8 BOM, the exact header and CRLF rows with split date/time', () => {
    const csv = buildCsv([makeRecord()]);
    expect(csv.startsWith('\uFEFF')).toBe(true);
    const lines = csv.split('\r\n');
    expect(lines[0]).toBe(
      `\uFEFF${['SL', 'Location Name', 'Full Address', 'Latitude', 'Longitude', 'Notes', 'Saved Date', 'Saved Time', 'Owner'].join(',')}`,
    );
    expect(lines[1]).toBe(
      '1,Dhaka Office,"Road 5, Dhanmondi, Dhaka, Bangladesh",23.810331,90.412531,Meet at gate 2,2026-12-15,14:30:05,',
    );
    expect(csv.endsWith('\r\n')).toBe(true);
  });

  it('preserves Bangla text, embedded quotes and multi-line notes', () => {
    const csv = buildCsv([
      makeRecord({
        title: 'ঢাকা অফিস',
        address: 'ধানমন্ডি, ঢাকা',
        notes: 'সকাল ৯টায় মিটিং\nবলুন "আসসালামু আলাইকুম", তারপর চা',
      }),
    ]);
    expect(csv).toContain('ঢাকা অফিস');
    expect(csv).toContain('"ধানমন্ডি, ঢাকা"');
    expect(csv).toContain('"সকাল ৯টায় মিটিং\nবলুন ""আসসালামু আলাইকুম"", তারপর চা"');
  });

  it('numbers rows sequentially and keeps 6-decimal coordinates', () => {
    const csv = buildCsv([makeRecord(), makeRecord({ id: 'rec-2', lat: 22.3569, lng: 91.7832 })]);
    const rows = csv.trim().split('\r\n');
    expect(rows).toHaveLength(3);
    expect(rows[1].startsWith('1,')).toBe(true);
    expect(rows[2]).toContain('22.356900,91.783200');
  });

  it('exports a header-only file for an empty list', () => {
    expect(buildCsv([])).toBe(`\uFEFF${CSV_HEADERS.join(',')}\r\n`);
  });
});

describe('CSV formula-injection hardening', () => {
  it.each([
    ['=SUM(A1:A2)', "'=SUM(A1:A2)"],
    ['+1+1', "'+1+1"],
    ['-2+3', "'-2+3"],
    ['@SUM(1,2)', "'@SUM(1,2)"],
    ['   =HYPERLINK("http://evil.example","click")', '\'   =HYPERLINK("http://evil.example","click")'],
    ['\t=1+1', "'\t=1+1"],
    ['\r=cmd', "'\r=cmd"],
  ])('neutralizes %j in user text fields', (input, expected) => {
    expect(neutralizeCsvFormula(input)).toBe(expected);
  });

  it('leaves harmless text and ordinary leading punctuation alone', () => {
    expect(neutralizeCsvFormula('Dhaka Office')).toBe('Dhaka Office');
    expect(neutralizeCsvFormula('Road = 5, House #2')).toBe('Road = 5, House #2');
    expect(neutralizeCsvFormula('(gate 2)')).toBe('(gate 2)');
  });

  it('prefixes formula-like title, address and notes before RFC 4180 quoting', () => {
    const csv = buildCsv([
      makeRecord({
        title: '=1+1',
        address: '+cmd|calc',
        notes: '-2+3 "quoted"\n@SUM(A1:A2)',
      }),
    ]);
    const row = csv.split('\r\n')[1];
    // Title cell is prefixed and not otherwise altered.
    expect(row.startsWith("1,'=1+1,'+cmd|calc,")).toBe(true);
    // Notes with quotes/newlines are quoted as a whole, with the leading apostrophe inside.
    expect(row).toContain('"\'-2+3 ""quoted""\n@SUM(A1:A2)"');
  });

  it('never prefixes numeric coordinate fields, including negative coordinates', () => {
    const csv = buildCsv([makeRecord({ lat: -33.86882, lng: -70.669265 })]);
    const row = csv.split('\r\n')[1];
    expect(row).toContain(',-33.868820,-70.669265,');
    expect(row).not.toContain("'-33.868820");
  });

  it('escapes the apostrophe prefix via quoting when the field also has commas', () => {
    expect(escapeCsvText('=HYPERLINK("x","y"),z')).toBe(
      '"\'=HYPERLINK(""x"",""y""),z"',
    );
  });
});

describe('buildCsvBlob', () => {
  it('wraps the CSV in a UTF-8 text/csv blob byte-identical to buildCsv', async () => {
    const records = [makeRecord()];
    const blob = buildCsvBlob(records);
    expect(blob.type).toBe('text/csv;charset=utf-8');
    const bytes = new Uint8Array(await blob.arrayBuffer());
    // UTF-8 BOM bytes EF BB BF — Excel compatibility.
    expect([bytes[0], bytes[1], bytes[2]]).toEqual([0xef, 0xbb, 0xbf]);
    // ignoreBOM: keep the BOM as U+FEFF so we compare against buildCsv exactly.
    expect(new TextDecoder('utf-8', { ignoreBOM: true }).decode(bytes)).toBe(buildCsv(records));
  });
});

describe('buildExportFilename', () => {
  it('builds sortable timestamped filenames', () => {
    expect(buildExportFilename('csv', TS)).toBe('location-notes-20261215-143005.csv');
    expect(buildExportFilename('pdf', TS)).toBe('location-notes-20261215-143005.pdf');
  });
});
