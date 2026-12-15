/**
 * Reverse geocoding via the Google Maps Geocoding API
 * (`google.maps.Geocoder`), which is part of the Maps JavaScript API load.
 *
 * The callback form of `geocode()` is used deliberately: it reports the
 * exact `GeocoderStatus` (`OK`, `ZERO_RESULTS`, `OVER_QUERY_LIMIT`, …),
 * whereas the promise form resolves with results only and rejects on
 * non-OK statuses — which would hide actionable detail (quota, denied…).
 *
 * Only `OK` with at least one result yields an address. Every other
 * outcome is reported explicitly so callers can keep showing the (always
 * valid) coordinates while explaining the address situation.
 */

export type ReverseGeocodeOutcome =
  | { status: 'ok'; address: string }
  | { status: 'no-results' }
  | { status: 'error'; message: string };

/** Friendly messages for the non-OK Geocoder statuses. */
export function describeGeocoderStatus(status: google.maps.GeocoderStatusString): string {
  switch (status) {
    case 'ZERO_RESULTS':
      return 'No address found for this location (it may be in water or an unmapped area).';
    case 'OVER_QUERY_LIMIT':
      return 'Geocoding quota exceeded. Please wait a moment and try again.';
    case 'REQUEST_DENIED':
      return 'The Geocoding API request was denied. Check that the API key is valid, the Geocoding API is enabled, and the key’s HTTP-referrer restriction allows this site.';
    case 'INVALID_REQUEST':
      return 'The geocoding request was invalid. Try clicking the map again.';
    case 'UNKNOWN_ERROR':
      return 'The geocoding service returned an unknown error. Please try again.';
    default:
      return 'Could not resolve the address for this location.';
  }
}

/** Promise wrapper around the callback form of `Geocoder.geocode()`. */
function geocodeAsync(
  geocoder: google.maps.Geocoder,
  lat: number,
  lng: number,
): Promise<{ results: google.maps.GeocoderResult[] | null; status: google.maps.GeocoderStatusString }> {
  return new Promise((resolve, reject) => {
    try {
      geocoder.geocode({ location: { lat, lng } }, (results, status) => {
        resolve({ results, status });
      });
    } catch (error) {
      reject(error);
    }
  });
}

/**
 * Reverse-geocode a coordinate pair to a full street address.
 *
 * Never throws for expected API conditions — failures are returned as
 * `{ status: 'error' }` so the UI can degrade gracefully and still show
 * the coordinates.
 */
export async function reverseGeocode(
  geocoder: google.maps.Geocoder,
  lat: number,
  lng: number,
): Promise<ReverseGeocodeOutcome> {
  let response: { results: google.maps.GeocoderResult[] | null; status: google.maps.GeocoderStatusString };
  try {
    response = await geocodeAsync(geocoder, lat, lng);
  } catch {
    return { status: 'error', message: 'Could not resolve the address for this location.' };
  }

  const { results, status } = response;
  if (status === 'OK' && results && results.length > 0) {
    return { status: 'ok', address: results[0].formatted_address };
  }
  if (status === 'ZERO_RESULTS' || !results || results.length === 0) {
    // An OK status with zero results is treated the same as ZERO_RESULTS;
    // any other status (ERROR etc.) with no results is an error.
    if (status === 'OK' || status === 'ZERO_RESULTS') {
      return { status: 'no-results' };
    }
  }
  return { status: 'error', message: describeGeocoderStatus(status) };
}
