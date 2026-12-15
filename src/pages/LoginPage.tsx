import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { ApiError, isApiError } from '../auth/api';
import { formatRetryAfter } from '../lib/passwordPolicy';
import { PasswordInput } from '../components/PasswordInput';
import { ThemeToggle } from '../components/ThemeToggle';
import {
  AlertIcon,
  LockIcon,
  MapIcon,
  PinIcon,
  ShieldIcon,
  SpinnerIcon,
  UsersIcon,
} from '../components/icons';

const inputClass =
  'mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 disabled:cursor-not-allowed disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500';

/**
 * Sign-in screen. Username/password + remember-session, show/hide password,
 * inline error notifications and a live countdown after too many failed
 * attempts. No default credentials are displayed or embedded here.
 */
export function LoginPage() {
  const { login, notice, clearNotice, bootError } = useAuth();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [remember, setRemember] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lockUntil, setLockUntil] = useState<number | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const [isSubmitting, setIsSubmitting] = useState(false);
  const usernameRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    usernameRef.current?.focus();
  }, []);

  useEffect(() => {
    if (!lockUntil) return undefined;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [lockUntil]);

  useEffect(() => {
    if (lockUntil && now >= lockUntil) {
      setLockUntil(null);
      setError(null);
    }
  }, [lockUntil, now]);

  const remainingSeconds = lockUntil ? Math.max(0, Math.ceil((lockUntil - now) / 1000)) : 0;
  const isLocked = remainingSeconds > 0;

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (isSubmitting || isLocked) return;
    clearNotice();
    const trimmedUsername = username.trim();
    if (!trimmedUsername || !password) {
      setError('Enter your username and password.');
      if (!trimmedUsername) usernameRef.current?.focus();
      else passwordRef.current?.focus();
      return;
    }
    setError(null);
    setIsSubmitting(true);
    try {
      await login({ username: trimmedUsername, password, remember });
      // App redirects once auth state flips to authenticated.
    } catch (caught) {
      if (caught instanceof ApiError || isApiError(caught)) {
        if (caught.status === 429) {
          const seconds = caught.retryAfterSeconds;
          if (seconds && seconds > 0) {
            setLockUntil(Date.now() + seconds * 1000);
            setNow(Date.now());
          }
          setError(caught.message);
        } else if (caught.status === 0) {
          setError(caught.message);
        } else if (caught.code === 'VALIDATION_ERROR' || caught.code === 'CSRF_FAILED') {
          setError(caught.message);
        } else {
          // Generic credential failure: keep the same message for unknown
          // users, wrong passwords and disabled accounts.
          setError(caught.message || 'Invalid username or password.');
        }
      } else {
        setError('Sign-in failed. Please try again.');
      }
      setPassword('');
      passwordRef.current?.focus();
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className="relative flex min-h-dvh flex-col bg-slate-100 text-slate-900 dark:bg-slate-950 dark:text-slate-100 lg:flex-row">
      <div className="absolute right-4 top-4 z-20">
        <ThemeToggle />
      </div>

      {/* Branding panel (desktop) */}
      <aside className="relative hidden overflow-hidden bg-gradient-to-br from-slate-900 via-blue-950 to-slate-950 p-10 text-white lg:flex lg:w-[44%] lg:flex-col lg:justify-between xl:p-14">
        <div
          aria-hidden
          className="pointer-events-none absolute inset-0 opacity-30"
          style={{
            backgroundImage:
              'radial-gradient(circle at 20% 20%, rgba(56,189,248,0.35), transparent 45%), radial-gradient(circle at 80% 75%, rgba(99,102,241,0.35), transparent 50%)',
          }}
        />
        <div className="relative flex items-center gap-3">
          <span className="flex h-12 w-12 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-500 to-cyan-400 text-white shadow-lg shadow-blue-500/30">
            <PinIcon className="h-7 w-7" />
          </span>
          <span className="leading-tight">
            <span className="block text-lg font-bold tracking-tight">OneClick</span>
            <span className="block text-xs font-medium text-blue-200/80">Location Manager</span>
          </span>
        </div>

        <div className="relative max-w-md">
          <h1 className="text-3xl font-bold leading-tight tracking-tight xl:text-4xl">
            Enterprise location notes, secured for every team.
          </h1>
          <p className="mt-4 text-sm leading-relaxed text-blue-100/80">
            Sign in to capture coordinates, organize location notes and export them as PDF or CSV.
            Every account sees only what it is authorized to access.
          </p>
          <ul className="mt-8 space-y-4 text-sm">
            <li className="flex items-start gap-3">
              <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-white/10 text-cyan-300">
                <LockIcon className="h-[18px] w-[18px]" />
              </span>
              <span>
                <span className="block font-semibold">Protected sessions</span>
                <span className="text-blue-100/70">HttpOnly cookies, idle expiry and CSRF protection.</span>
              </span>
            </li>
            <li className="flex items-start gap-3">
              <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-white/10 text-cyan-300">
                <ShieldIcon className="h-[18px] w-[18px]" />
              </span>
              <span>
                <span className="block font-semibold">Role-based access</span>
                <span className="text-blue-100/70">Super Admin, Admin and User permissions enforced by the API.</span>
              </span>
            </li>
            <li className="flex items-start gap-3">
              <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-white/10 text-cyan-300">
                <UsersIcon className="h-[18px] w-[18px]" />
              </span>
              <span>
                <span className="block font-semibold">Isolated workspaces</span>
                <span className="text-blue-100/70">Personal location notes stay private to each account.</span>
              </span>
            </li>
          </ul>
        </div>

        <p className="relative text-xs text-blue-200/50">Authorized personnel only. Activity is audited.</p>
      </aside>

      {/* Sign-in form */}
      <main className="flex flex-1 items-center justify-center px-4 py-10 sm:px-6 lg:px-10">
        <div className="w-full max-w-md">
          <div className="mb-6 flex items-center gap-3 lg:hidden">
            <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/30">
              <PinIcon className="h-6 w-6" />
            </span>
            <span className="leading-tight">
              <span className="block text-base font-bold tracking-tight text-slate-900 dark:text-white">
                OneClick Location Manager
              </span>
              <span className="block text-xs text-slate-500 dark:text-slate-400">
                Sign in to continue
              </span>
            </span>
          </div>

          <div className="rounded-3xl border border-slate-200/80 bg-white p-6 shadow-panel dark:border-slate-800 dark:bg-slate-900 sm:p-8">
            <div className="flex items-center gap-2">
              <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-50 text-blue-600 dark:bg-blue-950/60 dark:text-blue-300">
                <LockIcon className="h-[18px] w-[18px]" />
              </span>
              <div>
                <h2 className="text-lg font-bold tracking-tight text-slate-900 dark:text-white">Sign in</h2>
                <p className="text-xs text-slate-500 dark:text-slate-400">
                  Use the account provided by your administrator.
                </p>
              </div>
            </div>

            {notice && (
              <div
                role="status"
                className="mt-5 flex items-start gap-2.5 rounded-2xl border border-amber-200 bg-amber-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200"
              >
                <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
                <span className="flex-1">{notice}</span>
              </div>
            )}

            {bootError && (
              <div
                role="alert"
                className="mt-5 flex items-start gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200"
              >
                <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
                <span className="flex-1">{bootError}</span>
              </div>
            )}

            <form onSubmit={(event) => void handleSubmit(event)} noValidate className="mt-6 space-y-4">
              <div>
                <label
                  htmlFor="login-username"
                  className="block text-xs font-semibold text-slate-600 dark:text-slate-300"
                >
                  Username
                </label>
                <input
                  ref={usernameRef}
                  id="login-username"
                  name="username"
                  type="text"
                  value={username}
                  onChange={(event) => setUsername(event.target.value)}
                  autoComplete="username"
                  autoCapitalize="none"
                  autoCorrect="off"
                  spellCheck={false}
                  maxLength={64}
                  disabled={isSubmitting}
                  aria-invalid={error ? true : undefined}
                  placeholder="Your username"
                  className={inputClass}
                />
              </div>

              <PasswordInput
                id="login-password"
                label="Password"
                value={password}
                onChange={setPassword}
                autoComplete="current-password"
                placeholder="Your password"
                disabled={isSubmitting}
                error={Boolean(error)}
                inputRef={passwordRef}
              />

              <label className="flex cursor-pointer items-center gap-2.5 text-xs font-medium text-slate-600 dark:text-slate-300">
                <input
                  type="checkbox"
                  checked={remember}
                  onChange={(event) => setRemember(event.target.checked)}
                  disabled={isSubmitting}
                  className="h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500 dark:border-slate-600 dark:bg-slate-800"
                />
                Keep me signed in for 7 days on this device
              </label>

              {error && (
                <div
                  role="alert"
                  className="flex items-start gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200"
                >
                  <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>
                    {isLocked
                      ? `Too many failed attempts. Try again in ${formatRetryAfter(remainingSeconds)}.`
                      : error}
                  </span>
                </div>
              )}

              <button
                type="submit"
                disabled={isSubmitting || isLocked}
                aria-busy={isSubmitting}
                className="flex w-full items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-blue-600 to-cyan-600 px-4 py-3 text-sm font-semibold text-white shadow-md shadow-blue-600/30 transition hover:brightness-110 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60 dark:focus-visible:ring-offset-slate-900"
              >
                {isSubmitting ? (
                  <>
                    <SpinnerIcon className="h-5 w-5 animate-spin" />
                    Signing in…
                  </>
                ) : isLocked ? (
                  `Locked (${formatRetryAfter(remainingSeconds)})`
                ) : (
                  'Sign in'
                )}
              </button>
            </form>
          </div>

          <p className="mt-5 flex items-center justify-center gap-2 text-center text-[11px] text-slate-400 dark:text-slate-500">
            <MapIcon className="h-4 w-4" />
            Need an account or a password reset? Contact your administrator.
          </p>
        </div>
      </main>
    </div>
  );
}
