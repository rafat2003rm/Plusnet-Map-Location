import { useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { PERMISSION_DEFINITIONS, ROLE_LABELS, type Permission } from '../../shared/auth';
import { ChangePasswordForm } from '../components/ChangePasswordForm';
import { CheckIcon, ClockIcon, KeyIcon, LockIcon, ShieldIcon, UserIcon } from '../components/icons';
import { formatTimestamp, initialsFor } from '../lib/adminFormat';
import { roleBadgeClass } from '../components/navigation';

/**
 * Self-service account page: identity, effective permissions, active session
 * details and the voluntary password-change form.
 */
export function ProfilePage() {
  const { user, session, logout, lockNow } = useAuth();
  const [passwordChanged, setPasswordChanged] = useState(false);
  const [formVersion, setFormVersion] = useState(0);

  if (!user) return null;

  const granted = PERMISSION_DEFINITIONS.filter((definition) =>
    user.permissions.includes(definition.key as Permission),
  );

  return (
    <div className="grid gap-6 xl:grid-cols-3">
      <div className="space-y-6 xl:col-span-2">
        {/* Identity */}
        <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div className="flex min-w-0 items-center gap-4">
              <span className="flex h-14 w-14 shrink-0 items-center justify-center rounded-2xl bg-gradient-to-br from-slate-800 to-slate-600 text-base font-bold text-white dark:from-blue-500 dark:to-cyan-400">
                {initialsFor(user.displayName)}
              </span>
              <div className="min-w-0">
                <h2 className="truncate text-lg font-bold tracking-tight text-slate-900 dark:text-white">
                  {user.displayName}
                </h2>
                <p className="truncate text-sm text-slate-500 dark:text-slate-400">@{user.username}</p>
                <span
                  className={`mt-1.5 inline-flex rounded-full px-2.5 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${roleBadgeClass(user.role)}`}
                >
                  {ROLE_LABELS[user.role]}
                </span>
              </div>
            </div>
            <span className="inline-flex items-center gap-1.5 rounded-full bg-emerald-50 px-2.5 py-1 text-[11px] font-semibold text-emerald-700 ring-1 ring-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:ring-emerald-900">
              <span className="h-2 w-2 rounded-full bg-emerald-500" />
              Active account
            </span>
          </div>

          <dl className="mt-6 grid gap-4 sm:grid-cols-2">
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-4 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
                <UserIcon className="h-3.5 w-3.5" /> Username
              </dt>
              <dd className="mt-1 break-words text-sm font-semibold text-slate-800 dark:text-slate-100">
                {user.username}
              </dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-4 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
                Email
              </dt>
              <dd className="mt-1 break-words text-sm font-semibold text-slate-800 dark:text-slate-100">
                {user.email || 'Not provided'}
              </dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-4 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
                Account created
              </dt>
              <dd className="mt-1 text-sm font-semibold text-slate-800 dark:text-slate-100">
                {formatTimestamp(user.createdAt)}
              </dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-4 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
                Last sign-in
              </dt>
              <dd className="mt-1 text-sm font-semibold text-slate-800 dark:text-slate-100">
                {formatTimestamp(user.lastLoginAt)}
              </dd>
              {user.lastLoginIp && (
                <dd className="text-[11px] text-slate-500 dark:text-slate-400">IP {user.lastLoginIp}</dd>
              )}
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-4 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
                Password last changed
              </dt>
              <dd className="mt-1 text-sm font-semibold text-slate-800 dark:text-slate-100">
                {user.passwordChangedAt ? formatTimestamp(user.passwordChangedAt) : 'Not since account creation'}
              </dd>
            </div>
            <div className="rounded-2xl border border-slate-200/80 bg-slate-50/70 px-4 py-3 dark:border-slate-800 dark:bg-slate-800/40">
              <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">
                Account ID
              </dt>
              <dd className="mt-1 break-all font-mono text-xs font-medium text-slate-600 dark:text-slate-300">
                {user.id}
              </dd>
            </div>
          </dl>
        </section>

        {/* Password */}
        <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-6">
          <div className="flex items-start gap-3">
            <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-blue-50 text-blue-600 dark:bg-blue-950/60 dark:text-blue-300">
              <KeyIcon className="h-5 w-5" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-slate-900 dark:text-white">Change password</h2>
              <p className="mt-0.5 text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                Choose a strong password you do not use anywhere else. Changing it signs out all
                other sessions for your account.
              </p>
            </div>
          </div>

          {passwordChanged && (
            <div
              role="status"
              className="mt-4 flex items-start gap-2.5 rounded-2xl border border-emerald-200 bg-emerald-50 px-3.5 py-3 text-xs font-medium text-emerald-800 dark:border-emerald-900/60 dark:bg-emerald-950/40 dark:text-emerald-200"
            >
              <CheckIcon className="mt-0.5 h-4 w-4 shrink-0" />
              <span>Your password was updated and your other sessions were signed out.</span>
            </div>
          )}

          <div className="mt-5 max-w-xl">
            <ChangePasswordForm
              key={formVersion}
              onSuccess={() => {
                setPasswordChanged(true);
                setFormVersion((value) => value + 1);
              }}
              submitLabel="Change password"
            />
          </div>
        </section>
      </div>

      <div className="space-y-6">
        {/* Session */}
        <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-300">
              <ClockIcon className="h-[18px] w-[18px]" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-slate-900 dark:text-white">This session</h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">Enforced locally on this device (auto-locks when idle)</p>
            </div>
          </div>
          {session ? (
            <dl className="mt-4 space-y-3 text-xs">
              <div className="flex items-center justify-between gap-3">
                <dt className="text-slate-500 dark:text-slate-400">Session type</dt>
                <dd className="font-semibold text-slate-800 dark:text-slate-100">
                  {session.remember ? 'Remembered (7 days)' : 'Standard (8 hours max)'}
                </dd>
              </div>
              <div className="flex items-center justify-between gap-3">
                <dt className="text-slate-500 dark:text-slate-400">Expires</dt>
                <dd className="text-right font-semibold text-slate-800 dark:text-slate-100">
                  {formatTimestamp(session.expiresAt)}
                </dd>
              </div>
              <div className="flex items-center justify-between gap-3">
                <dt className="text-slate-500 dark:text-slate-400">Idle timeout</dt>
                <dd className="text-right font-semibold text-slate-800 dark:text-slate-100">
                  {formatTimestamp(session.idleExpiresAt)}
                </dd>
              </div>
            </dl>
          ) : (
            <p className="mt-4 text-xs text-slate-500 dark:text-slate-400">Session details unavailable.</p>
          )}
          <button
            type="button"
            onClick={() => void lockNow()}
            className="mt-5 inline-flex w-full items-center justify-center gap-2 rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-600 shadow-sm transition hover:border-amber-200 hover:bg-amber-50 hover:text-amber-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-amber-900/60 dark:hover:bg-amber-950/30 dark:hover:text-amber-300"
          >
            <LockIcon className="h-4 w-4" />
            Lock now (ends this session)
          </button>
          <button
            type="button"
            onClick={() => void logout()}
            className="mt-2.5 inline-flex w-full items-center justify-center gap-2 rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs font-semibold text-slate-600 shadow-sm transition hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-rose-900 dark:hover:bg-rose-950/40 dark:hover:text-rose-300"
          >
            <LockIcon className="h-4 w-4" />
            Sign out of this device
          </button>
          <p className="mt-3 text-[11px] leading-relaxed text-slate-400 dark:text-slate-500">
            Settings: theme persists on this device. Interface and notes support Bangla (বাংলা) and English text. Keep a backup — uninstalling the app removes its local database.
          </p>
        </section>

        {/* Permissions */}
        <section className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-violet-50 text-violet-600 dark:bg-violet-950/60 dark:text-violet-300">
              <ShieldIcon className="h-[18px] w-[18px]" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-slate-900 dark:text-white">Your permissions</h2>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                {user.role === 'SUPER_ADMIN'
                  ? 'Super Admins hold every permission.'
                  : `Granted by role: ${ROLE_LABELS[user.role]}`}
              </p>
            </div>
          </div>
          <ul className="mt-4 space-y-2">
            {granted.map((definition) => (
              <li
                key={definition.key}
                className="rounded-xl border border-slate-200/80 bg-slate-50/70 px-3 py-2.5 dark:border-slate-800 dark:bg-slate-800/40"
              >
                <p className="text-xs font-bold text-slate-800 dark:text-slate-100">{definition.label}</p>
                <p className="mt-0.5 text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">
                  {definition.description}
                </p>
              </li>
            ))}
          </ul>
        </section>
      </div>
    </div>
  );
}
