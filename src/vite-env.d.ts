/// <reference types="vite/client" />

interface ImportMetaEnv {
  /**
   * Google Maps JavaScript API key, supplied via the
   * VITE_GOOGLE_MAPS_API_KEY environment variable (see .env.example).
   * The key must be restricted by HTTP referrer and limited to the
   * Maps JavaScript API + Geocoding API in Google Cloud Console.
   */
  readonly VITE_GOOGLE_MAPS_API_KEY?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
