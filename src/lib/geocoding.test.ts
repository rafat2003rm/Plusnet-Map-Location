import { describe, expect, it, vi } from 'vitest';
import { describeGeocoderStatus, reverseGeocode } from './geocoding';

type Callback = (
  results: Array<{ formatted_address: string }> | null,
  status: google.maps.GeocoderStatusString,
) => void;

/** Minimal Geocoder fake implementing the callback form used by the lib. */
function fakeGeocoder(
  respond: (request: google.maps.GeocoderRequest, callback: Callback) => void,
): google.maps.Geocoder {
  return {
    geocode: vi.fn((request: google.maps.GeocoderRequest, callback?: Callback) => {
      if (callback) respond(request, callback);
    }),
  } as unknown as google.maps.Geocoder;
}

describe('reverseGeocode', () => {
  it('returns the formatted address on OK and sends the exact location', async () => {
    const geocoder = fakeGeocoder((_request, callback) =>
      callback([{ formatted_address: '350 5th Ave, New York, NY 10118, USA' }], 'OK'),
    );
    await expect(reverseGeocode(geocoder, 40.7484, -73.9857)).resolves.toEqual({
      status: 'ok',
      address: '350 5th Ave, New York, NY 10118, USA',
    });
    expect(geocoder.geocode).toHaveBeenCalledWith(
      { location: { lat: 40.7484, lng: -73.9857 } },
      expect.any(Function),
    );
  });

  it('reports no-results for ZERO_RESULTS and for OK with no results', async () => {
    const zero = fakeGeocoder((_r, callback) => callback(null, 'ZERO_RESULTS'));
    await expect(reverseGeocode(zero, 0, 0)).resolves.toEqual({ status: 'no-results' });

    const emptyOk = fakeGeocoder((_r, callback) => callback([], 'OK'));
    await expect(reverseGeocode(emptyOk, 0, 0)).resolves.toEqual({ status: 'no-results' });
  });

  it('reports a friendly error (never throws) for API failures', async () => {
    const denied = fakeGeocoder((_r, callback) => callback(null, 'REQUEST_DENIED'));
    const outcome = await reverseGeocode(denied, 1, 2);
    expect(outcome.status).toBe('error');
    if (outcome.status === 'error') {
      expect(outcome.message).toMatch(/referrer|Geocoding API/i);
    }

    const throwing = fakeGeocoder(() => {
      throw new Error('network down');
    });
    await expect(reverseGeocode(throwing, 1, 2)).resolves.toMatchObject({ status: 'error' });
  });
});

describe('describeGeocoderStatus', () => {
  it('explains quota and denial problems actionably', () => {
    expect(describeGeocoderStatus('OVER_QUERY_LIMIT')).toMatch(/quota/i);
    expect(describeGeocoderStatus('REQUEST_DENIED')).toMatch(/referrer restriction/i);
    expect(describeGeocoderStatus('ZERO_RESULTS')).toMatch(/No address found/i);
  });
});
