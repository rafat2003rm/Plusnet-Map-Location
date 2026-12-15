/**
 * Pure formatting helpers for coordinates and external Google Maps links.
 *
 * Coordinate precision: values are always rendered with at least 6 decimal
 * places (see {@link formatCoordinate}), i.e. roughly 11 cm precision —
 * the standard for "exact" coordinates in location-finder tools.
 */

/** Minimum decimal places every displayed/copied coordinate carries. */
export const COORDINATE_DECIMALS = 6;

/**
 * Format a latitude/longitude with at least 6 decimal places.
 * e.g. 40.7411 -> "40.741100", -74.0059 -> "-74.005900".
 */
export function formatCoordinate(value: number): string {
  if (!Number.isFinite(value)) {
    throw new RangeError(`formatCoordinate: expected a finite number, got ${value}`);
  }
  return value.toFixed(COORDINATE_DECIMALS);
}

/** Format a latitude/longitude pair as "lat, lng" (6+ decimal places). */
export function formatCoordinatePair(lat: number, lng: number): string {
  return `${formatCoordinate(lat)}, ${formatCoordinate(lng)}`;
}

/**
 * Build the text copied to the clipboard by the "Copy Coordinates" button:
 * a single "lat, lng" pair at full display precision.
 */
export function buildCopyText(lat: number, lng: number): string {
  return formatCoordinatePair(lat, lng);
}

/**
 * Build a Google Maps search URL for a point. Uses the full-precision
 * coordinates so the opened location matches the clicked point exactly.
 */
export function buildGoogleMapsUrl(lat: number, lng: number): string {
  const query = encodeURIComponent(`${lat},${lng}`);
  return `https://www.google.com/maps/search/?api=1&query=${query}`;
}

/** Human-readable hemisphere label, e.g. "40.741100° N, 74.005900° W". */
export function formatCoordinateWithHemisphere(lat: number, lng: number): string {
  const latText = `${Math.abs(lat).toFixed(COORDINATE_DECIMALS)}° ${lat >= 0 ? 'N' : 'S'}`;
  const lngText = `${Math.abs(lng).toFixed(COORDINATE_DECIMALS)}° ${lng >= 0 ? 'E' : 'W'}`;
  return `${latText}, ${lngText}`;
}

/** Format a GPS accuracy radius, e.g. "±25 m" or "±1.2 km". */
export function formatAccuracy(meters: number): string {
  if (!Number.isFinite(meters) || meters < 0) return '±—';
  if (meters < 1000) return `±${Math.round(meters)} m`;
  return `±${(meters / 1000).toFixed(1)} km`;
}

/** Stable identity key for a point (used to de-duplicate history entries). */
export function coordinateKey(lat: number, lng: number): string {
  return `${formatCoordinate(lat)},${formatCoordinate(lng)}`;
}

function pad2(value: number): string {
  return String(value).padStart(2, '0');
}

/** Local calendar date for a timestamp, e.g. "2026-12-15". */
export function formatSavedDate(timestamp: number): string {
  if (!Number.isFinite(timestamp)) return '—';
  const date = new Date(timestamp);
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`;
}

/** Local clock time for a timestamp, e.g. "14:30:05". */
export function formatSavedTime(timestamp: number): string {
  if (!Number.isFinite(timestamp)) return '—';
  const date = new Date(timestamp);
  return `${pad2(date.getHours())}:${pad2(date.getMinutes())}:${pad2(date.getSeconds())}`;
}

/** Local date + time for a timestamp, e.g. "2026-12-15 14:30:05". */
export function formatSavedDateTime(timestamp: number): string {
  if (!Number.isFinite(timestamp)) return '—';
  return `${formatSavedDate(timestamp)} ${formatSavedTime(timestamp)}`;
}

/** Friendly local date-time for the UI, e.g. "15 Dec 2026, 14:30". */
export function formatDisplayDateTime(timestamp: number): string {
  if (!Number.isFinite(timestamp)) return '—';
  return new Intl.DateTimeFormat('en-GB', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(timestamp));
}

/**
 * Resolve the effective Google Maps API key:
 * 1. the build-time VITE_GOOGLE_MAPS_API_KEY environment variable, else
 * 2. a key pasted into the in-app setup card for this browser session.
 * Empty/whitespace values are treated as "no key".
 */
export function resolveApiKey(envKey: string | undefined, sessionKey: string | null): string | null {
  const fromEnv = envKey?.trim();
  if (fromEnv) return fromEnv;
  const fromSession = sessionKey?.trim();
  if (fromSession) return fromSession;
  return null;
}
