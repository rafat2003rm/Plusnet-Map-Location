import { describe, expect, it } from 'vitest';
import type { SavedLocation } from '../types/location';
import {
  arrayBufferToBase64,
  buildPdfRows,
  generateLocationsPdf,
  PDF_TABLE_HEADERS,
} from './pdfExport';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

function makeRecord(overrides: Partial<SavedLocation> = {}): SavedLocation {
  return {
    id: 'rec-pdf-1',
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

const noFontLoader = async () => null;

describe('buildPdfRows', () => {
  it('maps records to serial-numbered rows with 6-decimal coordinates', () => {
    const rows = buildPdfRows([makeRecord(), makeRecord({ id: 'rec-2', title: 'Second' })]);
    expect(rows[0]).toEqual([
      '1',
      'Dhaka Office',
      'Road 5, Dhanmondi, Dhaka, Bangladesh',
      '23.810331',
      '90.412531',
      'Meet at gate 2',
      '2026-12-15 14:30:05',
    ]);
    expect(rows[1][0]).toBe('2');
    expect(rows[1][1]).toBe('Second');
  });

  it('preserves Bangla text and long multi-line notes intact', () => {
    const longNotes = `বাংলা নোট\n${'visited the site and verified the landmark precisely. '.repeat(30)}`;
    const rows = buildPdfRows([makeRecord({ title: 'ঢাকা অফিস', notes: longNotes })]);
    expect(rows[0][1]).toBe('ঢাকা অফিস');
    expect(rows[0][5]).toBe(longNotes);
  });

  it('declares the expected 7-column structured header', () => {
    expect(PDF_TABLE_HEADERS).toEqual([
      'SL',
      'Location Name',
      'Full Address',
      'Latitude',
      'Longitude',
      'Notes',
      'Saved Date & Time',
    ]);
  });
});

describe('arrayBufferToBase64', () => {
  it('encodes small and multi-chunk buffers correctly', () => {
    const encoder = new TextEncoder();
    expect(arrayBufferToBase64(encoder.encode('hello').buffer)).toBe('aGVsbG8=');
    const big = new Uint8Array(100_000).fill(97);
    expect(arrayBufferToBase64(big.buffer).length).toBeGreaterThan(100_000);
  });
});

describe('generateLocationsPdf', () => {
  it('generates a real PDF blob (falls back gracefully without a Unicode font)', async () => {
    const { blob, fontEmbedded } = await generateLocationsPdf([makeRecord()], {
      loadFontBase64: noFontLoader,
      now: TS,
    });
    expect(fontEmbedded).toBe(false);
    expect(blob.type).toBe('application/pdf');
    const header = new TextDecoder().decode(new Uint8Array(await blob.arrayBuffer()).subarray(0, 5));
    expect(header).toBe('%PDF-');
    expect(blob.size).toBeGreaterThan(1000);
  }, 30_000);

  it('flows many records with long notes across multiple pages', async () => {
    const records = Array.from({ length: 25 }, (_, index) =>
      makeRecord({
        id: `rec-many-${index}`,
        title: `Location ${index + 1}`,
        notes: `Detailed visit notes for stop ${index + 1}. `.repeat(12),
        createdAt: TS + index * 1000,
        updatedAt: TS + index * 1000,
      }),
    );
    const { blob } = await generateLocationsPdf(records, {
      loadFontBase64: noFontLoader,
      now: TS,
    });
    expect(blob.type).toBe('application/pdf');
    // A multi-page document with 25 long-note rows is substantially larger
    // than a single-page stub.
    expect(blob.size).toBeGreaterThan(8000);
    const text = new TextDecoder().decode(await blob.arrayBuffer());
    expect(text).toContain('/Type /Page');
    expect(text).toContain('Page 1 of');
  }, 30_000);
});
