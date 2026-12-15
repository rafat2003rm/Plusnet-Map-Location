import type { CapacitorConfig } from '@capacitor/cli';

/**
 * Capacitor configuration — Android-first packaging of the offline PWA.
 * The web bundle in `dist/` is served inside the app WebView; all data
 * stays in IndexedDB on the device. No server URL is configured on purpose:
 * there is intentionally no remote backend to point at.
 */
const config: CapacitorConfig = {
  appId: 'com.oneclick.locationfinder',
  appName: 'OneClick Location Finder',
  webDir: 'dist',
  android: {
    // GPS needs the native location permission; the Geolocation plugin
    // plugin requests it at runtime (see src/lib/geolocation.ts).
    allowMixedContent: false,
  },
  server: {
    // Default Capacitor scheme (https://localhost) — the app must not
    // depend on a remote serverOrigin.
    androidScheme: 'https',
  },
};

export default config;
