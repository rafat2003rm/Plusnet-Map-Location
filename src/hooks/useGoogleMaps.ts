import { useEffect, useState } from 'react';
import { Loader } from '@googlemaps/js-api-loader';
import { resolveApiKey } from '../lib/format';

export type GoogleMapsLoadStatus = 'loading' | 'ready' | 'error' | 'missing-key';

export interface UseGoogleMapsResult {
  status: GoogleMapsLoadStatus;
  /** The loaded `google` namespace (non-null only when status is 'ready'). */
  google: typeof google | null;
  /** Human-readable load failure detail (only when status is 'error'). */
  errorMessage: string | null;
}

/** Session-storage key for a key pasted into the in-app setup card. */
export const RUNTIME_KEY_STORAGE = 'ocl-runtime-google-maps-key';

/**
 * Module-level promise cache for the Maps script load. The Google loader
 * injects a <script> tag into the page, so loading must happen at most
 * once per page — even under React StrictMode's mount/unmount/remount
 * cycle in development, where a per-effect guard would strand the UI.
 */
let mapsLoadPromise: Promise<typeof google> | null = null;
let mapsLoadKey: string | null = null;

function loadGoogleMapsOnce(apiKey: string): Promise<typeof google> {
  if (mapsLoadPromise && mapsLoadKey === apiKey) return mapsLoadPromise;
  mapsLoadKey = apiKey;
  const loader = new Loader({
    apiKey,
    version: 'weekly',
    // Only the libraries this app needs: the map itself and reverse
    // geocoding for addresses. Keep the key's API restrictions in sync
    // (Maps JavaScript API + Geocoding API only) — see README.
    libraries: ['maps', 'marker', 'geocoding'],
  });
  mapsLoadPromise = loader.load();
  return mapsLoadPromise;
}

function readSessionKey(): string | null {
  try {
    return window.sessionStorage.getItem(RUNTIME_KEY_STORAGE);
  } catch {
    return null;
  }
}

/**
 * Loads the Google Maps JavaScript API (Maps + Geocoding libraries) once.
 *
 * Key resolution order: VITE_GOOGLE_MAPS_API_KEY env var, then a key the
 * user pasted into the setup card for this session. With no key at all the
 * hook reports 'missing-key' and the UI shows setup guidance instead of a
 * broken map — no dummy coordinates are ever fabricated.
 */
export function useGoogleMaps(): UseGoogleMapsResult {
  const [sessionKey] = useState<string | null>(readSessionKey);
  const apiKey = resolveApiKey(import.meta.env.VITE_GOOGLE_MAPS_API_KEY, sessionKey);

  const [status, setStatus] = useState<GoogleMapsLoadStatus>(apiKey ? 'loading' : 'missing-key');
  const [googleNs, setGoogleNs] = useState<typeof google | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  useEffect(() => {
    if (!apiKey) {
      setStatus('missing-key');
      return;
    }

    let cancelled = false;
    loadGoogleMapsOnce(apiKey)
      .then(() => {
        if (cancelled) return;
        setGoogleNs(window.google ?? null);
        setStatus('ready');
      })
      .catch((error: unknown) => {
        if (cancelled) return;
        const detail =
          error instanceof Error && error.message
            ? error.message
            : 'The Google Maps JavaScript API failed to load.';
        setErrorMessage(detail);
        setStatus('error');
      });

    return () => {
      cancelled = true;
    };
  }, [apiKey]);

  return { status, google: googleNs, errorMessage };
}

/** Persist a runtime (session-only) API key pasted into the setup card. */
export function saveRuntimeApiKey(key: string): void {
  try {
    window.sessionStorage.setItem(RUNTIME_KEY_STORAGE, key.trim());
  } catch {
    /* sessionStorage may be unavailable — the key simply won't persist */
  }
}
