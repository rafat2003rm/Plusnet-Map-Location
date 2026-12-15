import { useMemo, useState, type FormEvent } from 'react';
import {
  ADMIN_ASSIGNABLE_PERMISSIONS,
  DEFAULT_ADMIN_PERMISSIONS,
  PERMISSION_DEFINITIONS,
  ROLES,
  ROLE_LABELS,
  type Permission,
  type PublicUser,
  type Role,
} from '../../shared/auth';
import type { AdminUser } from '../../shared/admin';
import { apiFetch, describeError } from '../auth/api';
import { generateStrongPassword } from '../lib/passwordPolicy';
import { Modal } from './Modal';
import { PasswordInput } from './PasswordInput';
import { AlertIcon, KeyIcon, RefreshIcon, SpinnerIcon, XIcon } from './icons';

const inputClass =
  'w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 disabled:cursor-not-allowed disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500';

const ROLE_HINTS: Record<Role, string> = {
  USER: 'Can save, edit and delete only their own locations and notes, export their own data and change their password.',
  ADMIN:
    'Keeps own-data access plus only the admin permissions selected below. Admins can never manage users, change roles or manage other users’ locations.',
  SUPER_ADMIN:
    'Holds every permission, including user management, role and permission assignment, full cross-user location access and the audit log.',
};

interface UserFormModalProps {
  mode: 'create' | 'edit';
  /** Required when editing. */
  target?: AdminUser;
  currentUser: PublicUser;
  onClose: () => void;
  onSaved: (user: AdminUser) => void;
}

/**
 * Create/edit user dialog (Super Admin only). In create mode it sets a
 * temporary password and forces a password change at first sign-in. In edit
 * mode it can change username, display name, email, role and — for ADMIN
 * accounts — the assignable admin permissions.
 */
export function UserFormModal({ mode, target, currentUser, onClose, onSaved }: UserFormModalProps) {
  const isSelf = mode === 'edit' && target?.id === currentUser.id;
  const [username, setUsername] = useState(target?.username ?? '');
  const [displayName, setDisplayName] = useState(target?.displayName ?? '');
  const [email, setEmail] = useState(target?.email ?? '');
  const [role, setRole] = useState<Role>(target?.role ?? 'USER');
  const [permissions, setPermissions] = useState<Permission[]>(() =>
    target?.role === 'ADMIN' && target.assignedPermissions
      ? target.assignedPermissions.filter((permission) =>
          (ADMIN_ASSIGNABLE_PERMISSIONS as readonly string[]).includes(permission),
        )
      : [...DEFAULT_ADMIN_PERMISSIONS],
  );
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  const assignable = useMemo(
    () =>
      ADMIN_ASSIGNABLE_PERMISSIONS.map((key) =>
        PERMISSION_DEFINITIONS.find((definition) => definition.key === key),
      ).filter((definition): definition is (typeof PERMISSION_DEFINITIONS)[number] => Boolean(definition)),
    [],
  );

  const togglePermission = (permission: Permission) => {
    setPermissions((current) =>
      current.includes(permission)
        ? current.filter((item) => item !== permission)
        : [...current, permission],
    );
  };

  const handleRoleChange = (next: Role) => {
    setRole(next);
    if (next === 'ADMIN' && target?.role !== 'ADMIN' && permissions.length === 0) {
      setPermissions([...DEFAULT_ADMIN_PERMISSIONS]);
    }
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (isSaving) return;
    setError(null);

    if (!username.trim()) {
      setError('Enter a username.');
      return;
    }
    if (!displayName.trim()) {
      setError('Enter a display name.');
      return;
    }
    if (mode === 'create' && !password) {
      setError('Set a temporary password for the new user.');
      return;
    }

    setIsSaving(true);
    try {
      let saved: AdminUser;
      if (mode === 'create') {
        const data = await apiFetch<{ user: AdminUser }>('/api/admin/users', {
          method: 'POST',
          body: {
            username: username.trim(),
            displayName: displayName.trim(),
            email: email.trim(),
            role,
            password,
            ...(role === 'ADMIN' ? { permissions } : {}),
          },
        });
        saved = data.user;
      } else {
        if (!target) throw new Error('No user selected.');
        const data = await apiFetch<{ user: AdminUser }>(
          `/api/admin/users/${encodeURIComponent(target.id)}`,
          {
            method: 'PATCH',
            body: {
              username: username.trim(),
              displayName: displayName.trim(),
              email: email.trim(),
              role,
              permissions: role === 'ADMIN' ? permissions : [],
            },
          },
        );
        saved = data.user;
      }
      onSaved(saved);
    } catch (caught) {
      setError(
        describeError(
          caught,
          mode === 'create' ? 'The user could not be created.' : 'The changes could not be saved.',
        ),
      );
    } finally {
      setIsSaving(false);
    }
  };

  const title = mode === 'create' ? 'Create user' : `Edit user — @${target?.username ?? ''}`;
  const close = () => {
    if (!isSaving) onClose();
  };

  return (
    <Modal titleId="user-form-title" onClose={close} isBusy={isSaving} maxWidthClass="max-w-2xl">
      <form onSubmit={(event) => void handleSubmit(event)} noValidate>
        <div className="flex items-start justify-between gap-3 border-b border-slate-100 p-5 dark:border-slate-800 sm:p-6 sm:pb-4">
          <div>
            <h2 id="user-form-title" className="text-base font-bold tracking-tight text-slate-900 dark:text-white">
              {title}
            </h2>
            <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
              {mode === 'create'
                ? 'The new account must replace its temporary password at first sign-in.'
                : 'Changes to role and permissions take effect immediately.'}
            </p>
          </div>
          <button
            type="button"
            onClick={close}
            disabled={isSaving}
            aria-label="Close"
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-slate-200 text-slate-500 transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-50 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
          >
            <XIcon className="h-[18px] w-[18px]" />
          </button>
        </div>

        <div className="space-y-4 p-5 sm:p-6">
          {isSelf && (
            <div className="flex items-start gap-2.5 rounded-2xl border border-amber-200 bg-amber-50 px-3.5 py-3 text-xs font-medium leading-relaxed text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/40 dark:text-amber-200">
              <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
              <span>
                This is your own account. You cannot change your own role, deactivate yourself,
                reset your own password here or delete yourself.
              </span>
            </div>
          )}

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="user-form-username" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Username
              </label>
              <input
                id="user-form-username"
                type="text"
                value={username}
                onChange={(event) => setUsername(event.target.value)}
                autoComplete="off"
                autoCapitalize="none"
                spellCheck={false}
                maxLength={32}
                disabled={isSaving}
                placeholder="e.g. jane.doe"
                className={`${inputClass} mt-1`}
              />
              <p className="mt-1 text-[11px] text-slate-400 dark:text-slate-500">
                3–32 characters: letters, numbers, dots, underscores or hyphens.
              </p>
            </div>
            <div>
              <label htmlFor="user-form-display-name" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Display name
              </label>
              <input
                id="user-form-display-name"
                type="text"
                value={displayName}
                onChange={(event) => setDisplayName(event.target.value)}
                autoComplete="off"
                maxLength={80}
                disabled={isSaving}
                placeholder="Full name shown in the app"
                className={`${inputClass} mt-1`}
              />
            </div>
          </div>

          <div>
            <label htmlFor="user-form-email" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Email <span className="font-normal text-slate-400">(optional)</span>
            </label>
            <input
              id="user-form-email"
              type="email"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
              autoComplete="off"
              maxLength={254}
              disabled={isSaving}
              placeholder="name@example.com"
              className={`${inputClass} mt-1`}
            />
          </div>

          <div>
            <label htmlFor="user-form-role" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Role
            </label>
            <select
              id="user-form-role"
              value={role}
              onChange={(event) => handleRoleChange(event.target.value as Role)}
              disabled={isSaving || isSelf}
              className={`${inputClass} mt-1`}
            >
              {ROLES.map((option) => (
                <option key={option} value={option}>
                  {ROLE_LABELS[option]}
                </option>
              ))}
            </select>
            <p className="mt-1 text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">
              {ROLE_HINTS[role]}
            </p>
          </div>

          {role === 'ADMIN' && (
            <fieldset className="rounded-2xl border border-slate-200 bg-slate-50/70 p-4 dark:border-slate-700 dark:bg-slate-800/40">
              <legend className="px-1 text-xs font-bold text-slate-700 dark:text-slate-200">
                Admin permissions
              </legend>
              <p className="mb-3 text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">
                Admins always keep own-data access (own locations, own exports, own password). Grant
                only the cross-user and admin-view capabilities this person needs. User management,
                role assignment and managing other users’ locations stay Super Admin-only.
              </p>
              <div className="space-y-2">
                {assignable.map((definition) => {
                  const checked = permissions.includes(definition.key);
                  return (
                    <label
                      key={definition.key}
                      className={`flex cursor-pointer items-start gap-3 rounded-xl border px-3 py-2.5 transition ${
                        checked
                          ? 'border-blue-300 bg-blue-50/60 dark:border-blue-900 dark:bg-blue-950/30'
                          : 'border-slate-200 bg-white hover:border-slate-300 dark:border-slate-700 dark:bg-slate-900/60 dark:hover:border-slate-600'
                      }`}
                    >
                      <input
                        type="checkbox"
                        checked={checked}
                        disabled={isSaving}
                        onChange={() => togglePermission(definition.key)}
                        className="mt-0.5 h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500 dark:border-slate-600 dark:bg-slate-800"
                      />
                      <span className="min-w-0">
                        <span className="block text-xs font-bold text-slate-800 dark:text-slate-100">
                          {definition.label}
                        </span>
                        <span className="block text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">
                          {definition.description}
                        </span>
                      </span>
                    </label>
                  );
                })}
              </div>
            </fieldset>
          )}

          {mode === 'create' ? (
            <div className="rounded-2xl border border-slate-200 bg-slate-50/70 p-4 dark:border-slate-700 dark:bg-slate-800/40">
              <div className="flex items-center justify-between gap-2">
                <span className="flex items-center gap-1.5 text-xs font-bold text-slate-700 dark:text-slate-200">
                  <KeyIcon className="h-4 w-4" />
                  Temporary password
                </span>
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
              <div className="mt-2">
                <PasswordInput
                  id="user-form-password"
                  value={password}
                  onChange={setPassword}
                  autoComplete="new-password"
                  placeholder="Set or generate a temporary password"
                  disabled={isSaving}
                />
              </div>
              <p className="mt-1.5 text-[11px] leading-relaxed text-slate-500 dark:text-slate-400">
                At least 10 characters with a letter and a number. Copy it now and share it securely
                with the user — you will not be able to view it again. They must choose a new password
                when they first sign in.
              </p>
            </div>
          ) : (
            <p className="rounded-2xl border border-slate-200 bg-slate-50/70 px-3.5 py-3 text-[11px] leading-relaxed text-slate-500 dark:border-slate-700 dark:bg-slate-800/40 dark:text-slate-400">
              Passwords are never shown or edited here. To give this user a new temporary password,
              close this dialog and use <span className="font-semibold">Reset password</span>; that
              also signs them out everywhere.
            </p>
          )}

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

        <div className="flex flex-col-reverse gap-2.5 border-t border-slate-100 p-5 dark:border-slate-800 sm:flex-row sm:justify-end sm:p-6 sm:pt-4">
          <button
            type="button"
            onClick={close}
            disabled={isSaving}
            className="inline-flex items-center justify-center rounded-xl border border-slate-300 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isSaving}
            aria-busy={isSaving}
            className="inline-flex items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60 dark:focus-visible:ring-offset-slate-900"
          >
            {isSaving && <SpinnerIcon className="h-[18px] w-[18px] animate-spin" />}
            {isSaving ? 'Saving…' : mode === 'create' ? 'Create user' : 'Save changes'}
          </button>
        </div>
      </form>
    </Modal>
  );
}
