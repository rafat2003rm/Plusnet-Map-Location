import { useState, type FormEvent } from 'react';
import type { AdminUser } from '../../shared/admin';
import { describeError } from '../auth/api';
import { useAuth } from '../auth/AuthContext';
import { resetLocalUserPassword } from '../features/auth/adminService';
import { generateStrongPassword } from '../lib/passwordPolicy';
import { Modal } from './Modal';
import { PasswordInput } from './PasswordInput';
import { AlertIcon, KeyIcon, RefreshIcon, SpinnerIcon, XIcon } from './icons';

interface ResetPasswordModalProps {
  target: AdminUser;
  onClose: () => void;
  onDone: (message: string) => void;
}

/**
 * Super Admin password reset: sets a temporary password, revokes all of the
 * user's sessions and forces a password change at next sign-in.
 */
export function ResetPasswordModal({ target, onClose, onDone }: ResetPasswordModalProps) {
  const { user: currentUser } = useAuth();
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (isSaving) return;
    setError(null);
    if (!password) {
      setError('Set a temporary password first.');
      return;
    }
    setIsSaving(true);
    try {
      if (!currentUser) throw new Error('You must be signed in to reset a password.');
      await resetLocalUserPassword(currentUser.id, target.id, password);
      onDone(
        `Password reset for @${target.username}. Their sessions were revoked and they must choose a new password at next sign-in.`,
      );
    } catch (caught) {
      setError(describeError(caught, 'The password could not be reset.'));
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <Modal titleId="reset-password-title" onClose={onClose} isBusy={isSaving} maxWidthClass="max-w-md">
      <form onSubmit={(event) => void handleSubmit(event)} noValidate>
        <div className="flex items-start justify-between gap-3 border-b border-slate-100 p-5 dark:border-slate-800">
          <div>
            <h2 id="reset-password-title" className="text-base font-bold tracking-tight text-slate-900 dark:text-white">
              Reset password
            </h2>
            <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
              For {target.displayName} <span className="font-semibold">@{target.username}</span>
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            disabled={isSaving}
            aria-label="Close"
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-slate-200 text-slate-500 transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-50 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
          >
            <XIcon className="h-[18px] w-[18px]" />
          </button>
        </div>

        <div className="space-y-4 p-5">
          <div className="flex items-start gap-2.5 rounded-2xl border border-amber-200 bg-amber-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200">
            <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
            <span>
              All active sessions for this user will be signed out immediately. They must replace
              this temporary password at their next sign-in.
            </span>
          </div>

          <div>
            <div className="flex items-center justify-between gap-2">
              <label htmlFor="reset-password-input" className="flex items-center gap-1.5 text-xs font-semibold text-slate-600 dark:text-slate-300">
                <KeyIcon className="h-4 w-4" />
                Temporary password
              </label>
              <button
                type="button"
                onClick={() => setPassword(generateStrongPassword())}
                disabled={isSaving}
                className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-[11px] font-semibold text-slate-600 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-300 dark:hover:bg-slate-800"
              >
                <RefreshIcon className="h-3.5 w-3.5" />
                Generate
              </button>
            </div>
            <div className="mt-1.5">
              <PasswordInput
                id="reset-password-input"
                value={password}
                onChange={(value) => {
                  setPassword(value);
                  if (error) setError(null);
                }}
                autoComplete="new-password"
                placeholder="Set or generate a temporary password"
                disabled={isSaving}
              />
            </div>
            <p className="mt-1.5 text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">
              At least 10 characters with a letter and a number. Copy it now — it cannot be viewed
              again after this dialog closes.
            </p>
          </div>

          {error && (
            <div
              role="alert"
              className="flex items-start gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200"
            >
              <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{error}</span>
            </div>
          )}
        </div>

        <div className="flex flex-col-reverse gap-2.5 border-t border-slate-100 p-5 dark:border-slate-800 sm:flex-row sm:justify-end">
          <button
            type="button"
            onClick={onClose}
            disabled={isSaving}
            className="inline-flex items-center justify-center rounded-xl border border-slate-300 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isSaving || !password}
            aria-busy={isSaving}
            className="inline-flex items-center justify-center gap-2 rounded-xl bg-amber-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-amber-600/25 transition hover:bg-amber-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60 dark:focus-visible:ring-offset-slate-900"
          >
            {isSaving && <SpinnerIcon className="h-[18px] w-[18px] animate-spin" />}
            {isSaving ? 'Resetting…' : 'Reset password'}
          </button>
        </div>
      </form>
    </Modal>
  );
}
