import { useAuth } from '../auth/AuthContext';
import { ChangePasswordForm } from '../components/ChangePasswordForm';
import { ThemeToggle } from '../components/ThemeToggle';
import { LogOutIcon, PinIcon, ShieldIcon } from '../components/icons';

interface ChangePasswordPageProps {
  onDone: () => void;
}

/**
 * Full-screen gate shown while the signed-in account still uses a temporary
 * or administrator-reset password. No application data is rendered until the
 * password has been replaced (the API enforces the same rule).
 */
export function ChangePasswordPage({ onDone }: ChangePasswordPageProps) {
  const { user, logout } = useAuth();

  return (
    <div className="relative flex min-h-dvh flex-col items-center justify-center bg-slate-100 px-4 py-10 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      <div className="absolute right-4 top-4 z-10">
        <ThemeToggle />
      </div>
      <div className="w-full max-w-lg">
        <div className="mb-6 flex items-center justify-center gap-3">
          <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/30">
            <PinIcon className="h-6 w-6" />
          </span>
          <span className="leading-tight">
            <span className="block text-base font-bold tracking-tight">OneClick Location Manager</span>
            <span className="block text-xs text-slate-500 dark:text-slate-400">
              Secure your account to continue
            </span>
          </span>
        </div>

        <div className="rounded-3xl border border-slate-200/80 bg-white p-6 shadow-panel dark:border-slate-800 dark:bg-slate-900 sm:p-8">
          <div className="flex items-start gap-3">
            <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-amber-50 text-amber-600 dark:bg-amber-950/50 dark:text-amber-300">
              <ShieldIcon className="h-5 w-5" />
            </span>
            <div>
              <h1 className="text-lg font-bold tracking-tight text-slate-900 dark:text-white">
                Change your password
              </h1>
              <p className="mt-1 text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                Signed in as <span className="font-semibold text-slate-700 dark:text-slate-200">@{user?.username}</span>.
                Your account is using a temporary password set by an administrator, so it must be
                changed before you can use the map, admin pages or exports.
              </p>
            </div>
          </div>

          <div className="mt-6">
            <ChangePasswordForm forced onSuccess={onDone} submitLabel="Save password & continue" />
          </div>
        </div>

        <div className="mt-5 flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
          <span>Signed in as {user?.displayName ?? user?.username}</span>
          <button
            type="button"
            onClick={() => void logout()}
            className="inline-flex items-center gap-1.5 rounded-lg px-2 py-1 font-semibold text-slate-600 transition hover:text-rose-600 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 dark:text-slate-300 dark:hover:text-rose-400"
          >
            <LogOutIcon className="h-4 w-4" />
            Sign out
          </button>
        </div>
      </div>
    </div>
  );
}
