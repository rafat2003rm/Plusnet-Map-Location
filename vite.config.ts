import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Offline-first build: there is NO API server and no /api proxy anymore.
// The app shell is a static PWA (public/sw.js) that also runs inside the
// Capacitor Android WebView. Google Maps is lazy-loaded by the app itself.
// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  // The Google Maps API key comes from VITE_GOOGLE_MAPS_API_KEY (see
  // .env.example). Never hard-code a key here.
  server: {
    host: true,
    port: 5173,
  },
  preview: {
    port: 4173,
  },
  build: {
    target: 'es2022',
    // Budget guardrails for low-end devices (see ARCHITECTURE.md §Performance).
    chunkSizeWarningLimit: 600,
  },
});
