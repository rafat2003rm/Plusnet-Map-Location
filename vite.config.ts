import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  // The Google Maps API key is supplied through the VITE_GOOGLE_MAPS_API_KEY
  // environment variable (see .env.example). Never hard-code a key here.
  server: {
    host: true,
    port: 5173,
    proxy: {
      // API + auth cookies are served by the Node/Express server.
      '/api': {
        target: 'http://127.0.0.1:8787',
      },
    },
  },
  preview: {
    port: 4173,
  },
});
