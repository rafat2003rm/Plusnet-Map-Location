import { PinIcon, ShieldIcon, SpinnerIcon } from '../components/icons';

/** Full-screen splash shown while the initial session check runs. */
export function BootScreen({ label = 'Checking your session…' }: { label?: string }) {
  return (
    <div
      className="flex min-h-dvh flex-col items-center justify-center gap-4 bg-slate-100 px-4 text-slate-900 dark:bg-slate-950 dark:text-slate-100"
      role="status"
      aria-live="polite"
    >
      <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-lg shadow-blue-600/30">
        <PinIcon className="h-8 w-8" />
      </span>
      <div className="flex items-center gap-2 text-sm font-medium text-slate-500 dark:text-slate-400">
        <SpinnerIcon className="h-4 w-4 animate-spin" />
        {label}
      </div>
    </div>
  );
}

interface StatePageProps {
  onNavigate: (to: string) => void;
  canViewDashboard?: boolean;
}

/** Shown inside the app shell when a signed-in user opens a page they lack permission for. */
export function AccessDeniedContent({ onNavigate, canViewDashboard = false }: StatePageProps) {
  return (
    <div
      role="alert"
      className="mx-auto flex max-w-lg flex-col items-center gap-4 rounded-3xl border border-amber-200 bg-amber-50/70 px-6 py-12 text-center dark:border-amber-900/60 dark:bg-amber-950/20"
    >
      <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-amber-100 text-amber-600 dark:bg-amber-950/60 dark:text-amber-300">
        <ShieldIcon className="h-7 w-7" />
      </span>
      <div>
        <h1 className="text-lg font-bold tracking-tight text-slate-900 dark:text-white">
          You do not have access to this page
        </h1>
        <p className="mt-1.5 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
          Your account does not hold the permission required to view this area. If you believe you
          need access, ask a Super Admin to review your role and permissions.
        </p>
      </div>
      <div className="flex flex-wrap items-center justify-center gap-2.5">
        <button
          type="button"
          onClick={() => onNavigate('/')}
          className="rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 dark:focus-visible:ring-offset-slate-900"
        >
          Go to the map
        </button>
        {canViewDashboard && (
          <button
            type="button"
            onClick={() => onNavigate('/dashboard')}
            className="rounded-xl border border-slate-300 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
          >
            Open dashboard
          </button>
        )}
      </div>
    </div>
  );
}

/** Shown inside the app shell for unknown client-side routes. */
export function NotFoundContent({ onNavigate }: StatePageProps) {
  return (
    <div className="mx-auto flex max-w-lg flex-col items-center gap-4 rounded-3xl border border-slate-200 bg-white px-6 py-12 text-center shadow-sm dark:border-slate-800 dark:bg-slate-900">
      <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-300">
        <PinIcon className="h-7 w-7" />
      </span>
      <div>
        <p className="text-xs font-bold uppercase tracking-[0.16em] text-slate-400">404</p>
        <h1 className="mt-1 text-lg font-bold tracking-tight text-slate-900 dark:text-white">
          Page not found
        </h1>
        <p className="mt-1.5 text-sm leading-relaxed text-slate-500 dark:text-slate-400">
          The page you were looking for does not exist or has moved. Use the navigation to return
          to the workspace.
        </p>
      </div>
      <button
        type="button"
        onClick={() => onNavigate('/')}
        className="rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 dark:focus-visible:ring-offset-slate-900"
      >
        Go to the map
      </button>
    </div>
  );
}
