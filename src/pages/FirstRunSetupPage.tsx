import { useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { PasswordInput } from '../components/PasswordInput';
import { ThemeToggle } from '../components/ThemeToggle';
import { AlertIcon, LockIcon, PinIcon, ShieldIcon, SpinnerIcon } from '../components/icons';
import { describeError } from '../auth/api';
import { getPasswordChecks } from '../lib/passwordPolicy';

const inputClass =
  'mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500';

/**
 * Secure first-run setup (production path): when the on-device database has
 * no accounts yet, the device owner creates the first Super Admin here.
 * There is deliberately NO default credential in production builds.
 */
export function FirstRunSetupPage() {
  const { createSuperAdmin } = useAuth();
  const [username, setUsername] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const checks = getPasswordChecks(password, username);
  const allChecksMet = checks.every((c) => c.met);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (isSubmitting) return;
    setError(null);
    if (!username.trim() || !displayName.trim()) {
      setError('Enter a username and display name for the Super Admin.');
      return;
    }
    if (!allChecksMet) {
      setError('Your password does not meet all the requirements listed below.');
      return;
    }
    if (password !== confirmPassword) {
      setError('The password and confirmation do not match.');
      return;
    }
    setIsSubmitting(true);
    try {
      await createSuperAdmin({ username: username.trim(), displayName: displayName.trim(), email: email.trim() || undefined, password });
      // Auth state flips to authenticated; App routes to the workspace.
    } catch (caught) {
      setError(describeError(caught, 'Setup could not be completed. Please try again.'));
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className="relative flex min-h-dvh items-center justify-center bg-slate-100 px-4 py-10 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      <div className="absolute right-4 top-4"><ThemeToggle /></div>
      <form onSubmit={(event) => void handleSubmit(event)} noValidate className="w-full max-w-md rounded-3xl border border-slate-200/80 bg-white p-6 shadow-panel dark:border-slate-800 dark:bg-slate-900 sm:p-8" aria-labelledby="setup-title">
        <div className="mb-1 flex items-center gap-3">
          <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/25"><PinIcon className="h-6 w-6" /></span>
          <div>
            <h1 id="setup-title" className="text-lg font-bold tracking-tight">Welcome — first-run setup</h1>
            <p className="text-xs text-slate-500 dark:text-slate-400">Create the Super Admin for this device. Everything stays on this phone.</p>
          </div>
        </div>

        <div className="my-4 flex items-start gap-2.5 rounded-2xl border border-blue-200 bg-blue-50 px-3.5 py-3 text-xs leading-relaxed text-blue-900 dark:border-blue-900/60 dark:bg-blue-950/40 dark:text-blue-200">
          <ShieldIcon className="mt-0.5 h-4 w-4 shrink-0" />
          <span>This app has no server and no cloud account. The Super Admin you create exists only on this device — remember the password, and make a backup after setup.</span>
        </div>

        <div className="space-y-4">
          <div>
            <label htmlFor="setup-username" className="text-xs font-semibold text-slate-600 dark:text-slate-300">Username</label>
            <input id="setup-username" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" placeholder="e.g. admin" disabled={isSubmitting} className={inputClass} />
          </div>
          <div>
            <label htmlFor="setup-display-name" className="text-xs font-semibold text-slate-600 dark:text-slate-300">Display name</label>
            <input id="setup-display-name" value={displayName} onChange={(e) => setDisplayName(e.target.value)} autoComplete="name" placeholder="Your name" disabled={isSubmitting} className={inputClass} />
          </div>
          <div>
            <label htmlFor="setup-email" className="text-xs font-semibold text-slate-600 dark:text-slate-300">Email (optional)</label>
            <input id="setup-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" disabled={isSubmitting} className={inputClass} />
          </div>
          <PasswordInput id="setup-password" label="Password" value={password} onChange={setPassword} autoComplete="new-password" disabled={isSubmitting} />
          <PasswordInput id="setup-confirm-password" label="Confirm password" value={confirmPassword} onChange={setConfirmPassword} autoComplete="new-password" disabled={isSubmitting} />
          <ul className="space-y-1 text-xs" aria-label="Password requirements">
            {checks.map((check) => (
              <li key={check.label} className={check.met ? 'font-medium text-emerald-600 dark:text-emerald-400' : 'text-slate-500 dark:text-slate-400'}>
                {check.met ? '✓' : '•'} {check.label}
              </li>
            ))}
          </ul>
          {error && (
            <p role="alert" className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 px-3 py-2.5 text-xs font-medium text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-300">
              <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" /> <span>{error}</span>
            </p>
          )}
          <button type="submit" disabled={isSubmitting} aria-busy={isSubmitting} className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-3 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60">
            {isSubmitting ? <SpinnerIcon className="h-5 w-5 animate-spin" /> : <LockIcon className="h-5 w-5" />}
            {isSubmitting ? 'Creating…' : 'Create Super Admin & continue'}
          </button>
        </div>
      </form>
    </div>
  );
}
