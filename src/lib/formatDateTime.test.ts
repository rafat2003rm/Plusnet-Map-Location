import { describe, expect, it } from 'vitest';
import {
  formatDisplayDateTime,
  formatSavedDate,
  formatSavedDateTime,
  formatSavedTime,
} from './format';

const TS = new Date(2026, 11, 15, 14, 30, 5).getTime();

describe('saved date/time formatting', () => {
  it('formats local date, time and combined values', () => {
    expect(formatSavedDate(TS)).toBe('2026-12-15');
    expect(formatSavedTime(TS)).toBe('14:30:05');
    expect(formatSavedDateTime(TS)).toBe('2026-12-15 14:30:05');
  });

  it('zero-pads single-digit components', () => {
    const early = new Date(2026, 0, 3, 4, 5, 6).getTime();
    expect(formatSavedDateTime(early)).toBe('2026-01-03 04:05:06');
  });

  it('formats a friendly display date for the UI', () => {
    expect(formatDisplayDateTime(TS)).toMatch(/15 Dec 2026/);
    expect(formatDisplayDateTime(TS)).toMatch(/14:30/);
  });

  it('degrades gracefully for non-finite timestamps', () => {
    expect(formatSavedDate(Number.NaN)).toBe('—');
    expect(formatSavedTime(Number.POSITIVE_INFINITY)).toBe('—');
    expect(formatDisplayDateTime(Number.NaN)).toBe('—');
  });
});
