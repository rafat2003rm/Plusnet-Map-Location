// Apply the saved theme before first paint to avoid a flash of the wrong
// theme. Mirrors the logic in src/hooks/useTheme.ts. Kept as an external file
// (instead of an inline script) so the strict Content-Security-Policy can stay
// `script-src 'self'` without unsafe-inline or hashes.
(function () {
  try {
    var stored = localStorage.getItem('ocl-theme');
    var prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
    if (stored === 'dark' || (!stored && prefersDark)) {
      document.documentElement.classList.add('dark');
    }
  } catch (e) {
    /* localStorage may be unavailable (private mode) — default to light */
  }
})();
