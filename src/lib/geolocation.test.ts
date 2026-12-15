import { describe, expect, it } from 'vitest';
import { CurrentLocationError, mapGeolocationError } from './geolocation';

function fakeError(code: number): GeolocationPositionError {
  return {
    code,
    message: `raw error ${code}`,
    PERMISSION_DENIED: 1,
    POSITION_UNAVAILABLE: 2,
    TIMEOUT: 3,
  } as GeolocationPositionError;
}

describe('mapGeolocationError', () => {
  it('maps permission denial to an actionable message', () => {
    const error = mapGeolocationError(fakeError(1));
    expect(error).toBeInstanceOf(CurrentLocationError);
    expect(error.kind).toBe('denied');
    expect(error.message).toMatch(/denied/i);
    expect(error.message).toMatch(/browser settings/i);
  });

  it('maps unavailable and timeout codes distinctly', () => {
    expect(mapGeolocationError(fakeError(2)).kind).toBe('unavailable');
    expect(mapGeolocationError(fakeError(3)).kind).toBe('timeout');
  });

  it('falls back gracefully for unknown/missing errors', () => {
    expect(mapGeolocationError(fakeError(99)).kind).toBe('unknown');
    expect(mapGeolocationError(null).kind).toBe('unknown');
    expect(mapGeolocationError(undefined).kind).toBe('unknown');
  });
});
