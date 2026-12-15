import { describe, expect, it } from 'vitest';
import {
  buildCopyText,
  buildGoogleMapsUrl,
  coordinateKey,
  formatAccuracy,
  formatCoordinate,
  formatCoordinatePair,
  formatCoordinateWithHemisphere,
  resolveApiKey,
} from './format';

describe('formatCoordinate', () => {
  it('pads values to at least 6 decimal places', () => {
    expect(formatCoordinate(40.7411)).toBe('40.741100');
    expect(formatCoordinate(0)).toBe('0.000000');
    expect(formatCoordinate(-74.0059)).toBe('-74.005900');
  });

  it('keeps full precision for high-precision inputs', () => {
    expect(formatCoordinate(51.507351)).toBe('51.507351');
    expect(formatCoordinate(12.3456789)).toBe('12.345679');
  });

  it('always emits exactly 6 digits after the decimal point', () => {
    for (const value of [1, 1.2, 1.23, -179.999999, 89.9999]) {
      expect(formatCoordinate(value)).toMatch(/^-?\d+\.\d{6}$/);
    }
  });

  it('rejects non-finite values', () => {
    expect(() => formatCoordinate(Number.NaN)).toThrow(RangeError);
    expect(() => formatCoordinate(Number.POSITIVE_INFINITY)).toThrow(RangeError);
  });
});

describe('coordinate pair helpers', () => {
  it('builds the copy text as "lat, lng" with 6+ decimals', () => {
    expect(buildCopyText(40.7411, -74.0059)).toBe('40.741100, -74.005900');
    expect(formatCoordinatePair(51.5074, -0.1278)).toBe('51.507400, -0.127800');
  });

  it('builds a Google Maps search URL at full precision', () => {
    const url = buildGoogleMapsUrl(40.741061, -73.989699);
    expect(url).toBe('https://www.google.com/maps/search/?api=1&query=40.741061%2C-73.989699');
  });

  it('labels hemispheres correctly', () => {
    expect(formatCoordinateWithHemisphere(40.7411, -74.0059)).toBe('40.741100° N, 74.005900° W');
    expect(formatCoordinateWithHemisphere(-33.8688, 151.2093)).toBe('33.868800° S, 151.209300° E');
  });

  it('produces stable, de-duplicating coordinate keys', () => {
    expect(coordinateKey(40.74110001, -74.0059)).toBe(coordinateKey(40.7411, -74.0059));
    expect(coordinateKey(1, 2)).not.toBe(coordinateKey(1, 3));
  });
});

describe('formatAccuracy', () => {
  it('formats metres and kilometres', () => {
    expect(formatAccuracy(25.4)).toBe('±25 m');
    expect(formatAccuracy(1500)).toBe('±1.5 km');
    expect(formatAccuracy(Number.NaN)).toBe('±—');
  });
});

describe('resolveApiKey', () => {
  it('prefers the env key over a session-pasted key', () => {
    expect(resolveApiKey('env-key', 'session-key')).toBe('env-key');
  });

  it('falls back to the session key and trims whitespace', () => {
    expect(resolveApiKey('  ', '  session-key  ')).toBe('session-key');
    expect(resolveApiKey(undefined, 'session-key')).toBe('session-key');
  });

  it('returns null when no key is configured', () => {
    expect(resolveApiKey(undefined, null)).toBeNull();
    expect(resolveApiKey('', '')).toBeNull();
  });
});
