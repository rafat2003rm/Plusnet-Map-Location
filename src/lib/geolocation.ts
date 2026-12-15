/**
 * Browser Geolocation API wrapper.
 *
 * `getCurrentPosition()` is exposed as a promise and every failure mode is
 * mapped to a typed error with a user-facing message, so the UI can react
 * gracefully (permission denied, position unavailable, timeout, insecure
 * context, …) instead of crashing.
 */

export type GeolocationErrorKind =
  | 'unsupported'
  | 'denied'
  | 'unavailable'
  | 'timeout'
  | 'insecure-context'
  | 'unknown';

export class CurrentLocationError extends Error {
  readonly kind: GeolocationErrorKind;

  constructor(kind: GeolocationErrorKind, message: string) {
    super(message);
    this.name = 'CurrentLocationError';
    this.kind = kind;
  }
}

/** A successful device-position fix. */
export interface CurrentPosition {
  lat: number;
  lng: number;
  /** Accuracy radius in metres as reported by the device (may be wide on desktop). */
  accuracyMeters: number;
}

/** Map a raw GeolocationPositionError code to a typed, friendly error. */
export function mapGeolocationError(error: GeolocationPositionError | null | undefined): CurrentLocationError {
  if (!error) {
    return new CurrentLocationError(
      'unknown',
      'Could not determine your current location. Please try again.',
    );
  }
  switch (error.code) {
    case error.PERMISSION_DENIED:
      return new CurrentLocationError(
        'denied',
        'Location permission was denied. Allow location access for this site in your browser settings, then try again.',
      );
    case error.POSITION_UNAVAILABLE:
      return new CurrentLocationError(
        'unavailable',
        'Your current position is unavailable. Check that location services are turned on and try again.',
      );
    case error.TIMEOUT:
      return new CurrentLocationError(
        'timeout',
        'Timed out while determining your location. Move near a window or try again.',
      );
    default:
      return new CurrentLocationError(
        'unknown',
        'Could not determine your current location. Please try again.',
      );
  }
}

export interface GetCurrentPositionOptions {
  /** Maximum age (ms) of a cached fix we may reuse. Default 0 = always fresh. */
  maximumAge?: number;
  /** Give up after this many ms. Default 15 s. */
  timeout?: number;
  enableHighAccuracy?: boolean;
}

/**
 * Resolve the user's current position using the browser Geolocation API.
 *
 * The Geolocation API only works in secure contexts (HTTPS or localhost) —
 * outside one we fail fast with a clear message instead of a cryptic error.
 */
export function getCurrentPosition(options: GetCurrentPositionOptions = {}): Promise<CurrentPosition> {
  const { maximumAge = 0, timeout = 15_000, enableHighAccuracy = true } = options;

  if (typeof window !== 'undefined' && !window.isSecureContext) {
    return Promise.reject(
      new CurrentLocationError(
        'insecure-context',
        'Browser geolocation requires a secure context (HTTPS or http://localhost). Open this page over HTTPS or from localhost and try again.',
      ),
    );
  }

  if (!('geolocation' in navigator)) {
    return Promise.reject(
      new CurrentLocationError(
        'unsupported',
        'Your browser does not support geolocation, so "My Current Location" is unavailable. You can still click anywhere on the map.',
      ),
    );
  }

  return new Promise<CurrentPosition>((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      (position) => {
        resolve({
          lat: position.coords.latitude,
          lng: position.coords.longitude,
          accuracyMeters: position.coords.accuracy,
        });
      },
      (error) => reject(mapGeolocationError(error)),
      { enableHighAccuracy, maximumAge, timeout },
    );
  });
}
