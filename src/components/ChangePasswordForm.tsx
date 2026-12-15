import { useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { describeError, isApiError } from '../auth/api';
import { getPasswordChecks } from '../lib/passwordPolicy';
import { PasswordInput } from './PasswordInput';
import { AlertIcon, CheckIcon, SpinnerIcon } from './icons';

interface ChangePasswordFormProps {
  /** Forced mode is used when a temporary/admin-reset password must be replaced. */
  forced?: boolean;
  onSuccess?: () => void;
  onCancel?: () => void;
  submitLabel?: string;
}

/**
 * Password change form shared by the forced first-login screen and the
 * profile page. The server enforces the authoritative policy; the checklist
 * mirrors the main rules for instant feedback.
 */
export function ChangePasswordForm({
  forced = false,
  onSuccess,
  onCancel,
  submitLabel = 'Update password',
}: ChangePasswordFormProps) {
  const { user, changePassword } = useAuth();
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [currentError, setCurrentError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const checks = useMemo(() => {
    const base = getPasswordChecks(newPassword, user?.username ?? '');
    return [
      ...base,
      {
        label: 'Different from your current password',
        met: newPassword.length > 0 && newPassword !== currentPassword,
      },
    ];
  }, [newPassword, currentPassword, user?.username]);

  const allChecksMet = checks.every((check) => check.met);
  const confirmMatches = confirmPassword.length > 0 && confirmPassword === newPassword;

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (isSubmitting) return;
    setError(null);
    setCurrentError(null);

    if (!currentPassword) {
      setCurrentError(
        forced ? 'Enter the temporary password you signed in with.' : 'Enter your current password.',
      );
      return;
    }
    if (!newPassword) {
      setError('Enter a new password.');
      return;
    }
    if (!allChecksMet) {
      setError('Your new password does not meet all the requirements listed below.');
      return;
    }
    if (!confirmMatches) {
      setError('The new password and confirmation do not match.');
      return;
    }

    setIsSubmitting(true);
    try {
      await changePassword(currentPassword, newPassword);
      setCurrentPassword('');
      setNewPassword('');
      setConfirmPassword('');
      onSuccess?.();
    } catch (caught) {
      if (isApiError(caught) && caught.code === 'INVALID_CURRENT_PASSWORD') {
        setCurrentError(caught.message);
      } else if (isApiError(caught) && caught.code === 'UNAUTHENTICATED') {
        // The auth provider handles the redirect on 401.
      } else {
        setError(describeError(caught, 'Your password could not be changed. Please try again.'));
      }
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <form onSubmit={(event) => void handleSubmit(event)} noValidate className="space-y-4">
      {forced && (
        <div className="flex items-start gap-2.5 rounded-2xl border border-amber-200 bg-amber-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200">
          <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
          <span>
            You signed in with a temporary password. Choose a personal password to unlock the
            workspace — this is required before any other page can be used.
          </span>
        </div>
      )}

      <PasswordInput
        id="change-current-password"
        label={forced ? 'Temporary / current password' : 'Current password'}
        value={currentPassword}
        onChange={(value) => {
          setCurrentPassword(value);
          if (currentError) setCurrentError(null);
        }}
        autoComplete="current-password"
        placeholder={forced ? 'Password you just signed in with' : 'Your current password'}
        disabled={isSubmitting}
        error={Boolean(currentError)}
        hint={
          currentError ? (
            <span className="font-medium text-rose-600 dark:text-rose-400" role="alert">
              {currentError}
            </span>
          ) : undefined
        }
      />

      <PasswordInput
        id="change-new-password"
        label="New password"
        value={newPassword}
        onChange={(value) => {
          setNewPassword(value);
          if (error) setError(null);
        }}
        autoComplete="new-password"
        placeholder="Choose a strong password"
        disabled={isSubmitting}
        hint="At least 10 characters, including a letter and a number. Avoid common passwords."
      />

      <PasswordInput
        id="change-confirm-password"
        label="Confirm new password"
        value={confirmPassword}
        onChange={(value) => {
          setConfirmPassword(value);
          if (error) setError(null);
        }}
        autoComplete="new-password"
        placeholder="Re-enter the new password"
        disabled={isSubmitting}
        error={confirmPassword.length > 0 && !confirmMatches}
        hint={
          confirmPassword.length > 0 && !confirmMatches ? (
            <span className="font-medium text-rose-600 dark:text-rose-400">
              Passwords do not match yet.
            </span>
          ) : undefined
        }
      />

      <ul className="grid gap-1.5 rounded-2xl border border-slate-200 bg-slate-50/80 p-3.5 text-xs dark:border-slate-700/70 dark:bg-slate-800/50 sm:grid-cols-2">
        {checks.map((check) => (
          <li
            key={check.label}
            className={`flex items-start gap-2 ${
              check.met
                ? 'font-medium text-emerald-700 dark:text-emerald-300'
                : 'text-slate-500 dark:text-slate-400'
            }`}
          >
            <span
              className={`mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded-full border ${
                check.met
                  ? 'border-emerald-500 bg-emerald-500 text-white'
                  : 'border-slate-300 dark:border-slate-600'
              }`}
              aria-hidden
            >
              {check.met && <CheckIcon className="h-3 w-3" />}
            </span>
            <span>
              {check.label}
              <span className="sr-only">{check.met ? ' — met' : ' — not met yet'}</span>
            </span>
          </li>
        ))}
      </ul>

      {error && (
        <div
          role="alert"
          className="flex items-start gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200"
        >
          <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <div className="flex flex-col gap-2.5 pt-1 sm:flex-row-reverse">
        <button
          type="submit"
          disabled={isSubmitting}
          aria-busy={isSubmitting}
          className="inline-flex flex-1 items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60 dark:focus-visible:ring-offset-slate-900"
        >
          {isSubmitting && <SpinnerIcon className="h-[18px] w-[18px] animate-spin" />}
          {isSubmitting ? 'Saving…' : submitLabel}
        </button>
        {onCancel && (
          <button
            type="button"
            onClick={onCancel}
            disabled={isSubmitting}
            className="inline-flex items-center justify-center rounded-xl border border-slate-300 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
          >
            Cancel
          </button>
        )}
      </div>
    </form>
  );
}
