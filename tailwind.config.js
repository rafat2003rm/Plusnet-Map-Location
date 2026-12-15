/** @type {import('tailwindcss').Config} */
export default {
  // Class-based dark mode: toggled on <html> by useTheme (persisted).
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      fontFamily: {
        sans: [
          // Hind Siliguri first: Bengali + Latin coverage so Bangla notes
          // and addresses render beautifully anywhere in the UI.
          'Hind Siliguri',
          'Inter',
          'ui-sans-system',
          'system-ui',
          '-apple-system',
          'Segoe UI',
          'Roboto',
          'Helvetica',
          'Arial',
          'sans-serif',
        ],
        mono: [
          'ui-monospace',
          'SFMono-Regular',
          'Menlo',
          'Consolas',
          'Liberation Mono',
          'monospace',
        ],
      },
      boxShadow: {
        panel: '0 24px 60px -12px rgba(2, 6, 23, 0.35), 0 8px 24px -8px rgba(2, 6, 23, 0.25)',
        lift: '0 10px 30px -8px rgba(2, 6, 23, 0.35)',
      },
      keyframes: {
        'fade-up': {
          '0%': { opacity: '0', transform: 'translateY(10px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
        'fade-in': {
          '0%': { opacity: '0' },
          '100%': { opacity: '1' },
        },
        shimmer: {
          '0%': { backgroundPosition: '-400px 0' },
          '100%': { backgroundPosition: '400px 0' },
        },
        'map-loading': {
          '0%': { transform: 'translateX(-100%)' },
          '100%': { transform: 'translateX(250%)' },
        },
      },
      animation: {
        'fade-up': 'fade-up 0.35s ease-out both',
        'fade-in': 'fade-in 0.25s ease-out both',
        shimmer: 'shimmer 1.4s linear infinite',
        'map-loading': 'map-loading 1.2s ease-in-out infinite',
      },
    },
  },
  plugins: [],
};
