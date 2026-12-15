import { useState } from 'react';
import type { FormEvent } from 'react';
import { AlertIcon, KeyIcon, PinIcon, SpinnerIcon } from './icons';

interface SetupNoticeProps {
  mode: 'missing-key' | 'error';
  errorMessage: string | null;
  onSaveRuntimeKey: (key: string) => void;
}

/**
 * Shown instead of the map when no usable Google Maps API key is available.
 *
 * The app never fabricates coordinates: without a real key it explains
 * exactly how to configure one (env var or a session-only paste), which
 * APIs to enable, and how to restrict the key by HTTP referrer.
 */
export function SetupNotice({ mode, errorMessage, onSaveRuntimeKey }: SetupNoticeProps) {
  const [keyInput, setKeyInput] = useState('');
  const [showErrorDetail, setShowErrorDetail] = useState(false);

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    const key = keyInput.trim();
    if (key) onSaveRuntimeKey(key);
  };

  return (
    <div className="absolute inset-0 z-10 overflow-y-auto bg-slate-100 dark:bg-slate-950">
      {/* Decorative dotted backdrop — purely visual, carries no location data. */}
      <div
        aria-hidden
        className="pointer-events-none fixed inset-0 opacity-[0.5] dark:opacity-30"
        style={{
          backgroundImage:
            'radial-gradient(circle, rgba(100,116,139,0.35) 1px, transparent 1px)',
          backgroundSize: '26px 26px',
        }}
      />
      {/* Top padding clears the floating header; min-h keeps short cards
          centred while tall cards scroll from the top instead of clipping. */}
      <div className="relative flex min-h-full items-start justify-center px-4 pb-6 pt-24 sm:items-center sm:py-28">
      <section
        aria-labelledby="setup-title"
        className="animate-fade-up relative w-full max-w-xl rounded-3xl border border-slate-200 bg-white/95 p-5 shadow-panel backdrop-blur-xl dark:border-slate-700/70 dark:bg-slate-900/95 sm:p-8"
      >
        <div className="flex items-center gap-3">
          <span className="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/30">
            <PinIcon className="h-7 w-7" />
          </span>
          <div>
            <h1 id="setup-title" className="text-xl font-bold tracking-tight text-slate-900 dark:text-white">
              {mode === 'error' ? 'The map could not be loaded' : 'Add your Google Maps API key'}
            </h1>
            <p className="text-sm text-slate-500 dark:text-slate-400">
              OneClick Location Finder uses the real Google Maps JavaScript &amp; Geocoding APIs —
              bring your own key to get started.
            </p>
          </div>
        </div>

        {mode === 'error' && (
          <div
            role="alert"
            className="mt-5 flex gap-3 rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/50 dark:text-rose-200"
          >
            <AlertIcon className="mt-0.5 h-5 w-5 shrink-0" />
            <div>
              <p className="font-semibold">Google Maps failed to load.</p>
              <p className="mt-1 text-rose-700 dark:text-rose-300">
                Common causes: an invalid key, the Maps JavaScript API or Geocoding API not
                enabled, or this site’s origin not allowed by the key’s HTTP-referrer restriction.
              </p>
              {errorMessage && (
                <>
                  <button
                    type="button"
                    onClick={() => setShowErrorDetail((v) => !v)}
                    className="mt-2 font-semibold underline decoration-dotted underline-offset-2 hover:no-underline"
                    aria-expanded={showErrorDetail}
                  >
                    {showErrorDetail ? 'Hide error detail' : 'Show error detail'}
                  </button>
                  {showErrorDetail && (
                    <p className="mt-2 break-words rounded-lg bg-rose-100/70 px-3 py-2 font-mono text-xs dark:bg-rose-900/40">
                      {errorMessage}
                    </p>
                  )}
                </>
              )}
            </div>
          </div>
        )}

        <ol className="mt-6 space-y-3 text-sm text-slate-700 dark:text-slate-200">
          <li className="flex gap-3">
            <StepBadge n={1} />
            <span>
              In <strong>Google Cloud Console</strong>, create/select a project and enable only{' '}
              <strong>Maps JavaScript API</strong> and <strong>Geocoding API</strong> (billing must
              be enabled on the project).
            </span>
          </li>
          <li className="flex gap-3">
            <StepBadge n={2} />
            <span>
              Create an API key, then restrict it: <strong>Application restrictions → Websites
              (HTTP referrers)</strong> — add only your origins (e.g. <code className="rounded bg-slate-100 px-1 font-mono text-xs dark:bg-slate-800">localhost:5173/*</code>, your
              production domain). Set <strong>API restrictions</strong> to the two APIs above.
            </span>
          </li>
          <li className="flex gap-3">
            <StepBadge n={3} />
            <span>
              For local development, copy <code className="rounded bg-slate-100 px-1 font-mono text-xs dark:bg-slate-800">.env.example</code> to{' '}
              <code className="rounded bg-slate-100 px-1 font-mono text-xs dark:bg-slate-800">.env</code> and set{' '}
              <code className="rounded bg-slate-100 px-1 font-mono text-xs dark:bg-slate-800">VITE_GOOGLE_MAPS_API_KEY</code>, then
              restart <code className="rounded bg-slate-100 px-1 font-mono text-xs dark:bg-slate-800">npm run dev</code>. Or paste the key below for this
              browser session only.
            </span>
          </li>
        </ol>

        <form onSubmit={handleSubmit} className="mt-6">
          <label htmlFor="runtime-api-key" className="text-sm font-semibold text-slate-800 dark:text-slate-100">
            Google Maps API key (this session only)
          </label>
          <div className="mt-2 flex flex-col gap-2 sm:flex-row">
            <div className="relative flex-1">
              <KeyIcon className="pointer-events-none absolute left-3 top-1/2 h-5 w-5 -translate-y-1/2 text-slate-400" />
              <input
                id="runtime-api-key"
                type="password"
                autoComplete="off"
                spellCheck={false}
                value={keyInput}
                onChange={(event) => setKeyInput(event.target.value)}
                placeholder="AIza…"
                className="w-full rounded-xl border border-slate-300 bg-white py-2.5 pl-10 pr-3 font-mono text-sm text-slate-900 placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500"
              />
            </div>
            <button
              type="submit"
              disabled={!keyInput.trim()}
              className="inline-flex items-center justify-center gap-2 rounded-xl bg-blue-600 px-5 py-2.5 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 hover:shadow-lift focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:cursor-not-allowed disabled:opacity-50"
            >
              Load map with this key
            </button>
          </div>
          <p className="mt-2 text-xs leading-relaxed text-slate-500 dark:text-slate-400">
            Stored only in this tab’s <code className="font-mono">sessionStorage</code> — never sent
            anywhere except Google’s APIs. For deployed sites prefer the{' '}
            <code className="font-mono">.env</code> variable with a referrer-restricted key.
          </p>
        </form>

        {mode === 'error' && (
          <button
            type="button"
            onClick={() => window.location.reload()}
            className="mt-5 inline-flex items-center gap-2 text-sm font-semibold text-blue-600 hover:text-blue-500 dark:text-blue-400"
          >
            <SpinnerIcon className="h-4 w-4" /> Retry loading the map
          </button>
        )}
      </section>
      </div>
    </div>
  );
}

function StepBadge({ n }: { n: number }) {
  return (
    <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-blue-600 text-xs font-bold text-white">
      {n}
    </span>
  );
}
