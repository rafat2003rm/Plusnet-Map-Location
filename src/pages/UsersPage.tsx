import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { PERMISSION_DEFINITIONS } from '../../shared/auth';
import type { AdminUser } from '../../shared/admin';
import { useAuth } from '../auth/AuthContext';
import { AlertIcon, KeyIcon, PencilIcon, PlusIcon, RefreshIcon, SearchIcon, ShieldIcon, SpinnerIcon, TrashIcon, UserIcon, UsersIcon, XIcon } from '../components/icons';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { ResetPasswordModal } from '../components/ResetPasswordModal';
import { UserFormModal } from '../components/UserFormModal';
import { describeError } from '../auth/api';
import {
  deleteLocalUser,
  listAdminUsers,
  setLocalUserActive,
} from '../features/auth/adminService';
import { formatRelativeTime, formatTimestamp, initialsFor, permissionLabel, pluralize, roleLabel } from '../lib/adminFormat';
import { roleBadgeClass } from '../components/navigation';

interface Filters {
  search: string;
  role: string;
  status: string;
}

interface Feedback {
  kind: 'success' | 'error';
  message: string;
}

const EMPTY_FILTERS: Filters = { search: '', role: '', status: '' };

const inputClass =
  'w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500';

function permissionsSummary(target: AdminUser): string[] {
  if (target.role === 'SUPER_ADMIN') return ['All permissions'];
  if (target.role === 'USER') return ['Own locations, exports & profile'];
  const labels = target.assignedPermissions.map((permission) => permissionLabel(permission));
  return labels.length > 0 ? labels : ['No extra admin permissions'];
}

/**
 * User directory. Accounts with `users.view` get a read-only, filterable list;
 * only Super Admins see and can use the create / edit / reset / (de)activate /
 * delete actions (the local admin service enforces the same rules).
 */
export function UsersPage() {
  const { user: currentUser, refreshSession } = useAuth();
  const isSuperAdmin = currentUser?.role === 'SUPER_ADMIN';

  const [filters, setFilters] = useState<Filters>(EMPTY_FILTERS);
  const [searchDraft, setSearchDraft] = useState('');
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<Feedback | null>(null);
  const [formState, setFormState] = useState<{ mode: 'create' | 'edit'; target?: AdminUser } | null>(null);
  const [resetTarget, setResetTarget] = useState<AdminUser | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<AdminUser | null>(null);
  const [statusTarget, setStatusTarget] = useState<AdminUser | null>(null);
  const [isBusy, setIsBusy] = useState(false);
  const seqRef = useRef(0);

  const load = useCallback(async (current: Filters, mode: 'initial' | 'refresh' = 'initial') => {
    const requestId = ++seqRef.current;
    if (mode === 'refresh') setIsRefreshing(true);
    else setIsLoading(true);
    setLoadError(null);
    try {
      if (!currentUser) throw new Error('You must be signed in to view users.');
      const rows = await listAdminUsers(currentUser.id, {
        search: current.search || undefined,
        role: current.role || undefined,
        status: current.status || undefined,
      });
      if (seqRef.current !== requestId) return;
      setUsers(rows);
    } catch (caught) {
      if (seqRef.current !== requestId) return;
      setLoadError(describeError(caught, 'The user list could not be loaded.'));
    } finally {
      if (seqRef.current === requestId) {
        setIsLoading(false);
        setIsRefreshing(false);
      }
    }
  }, [currentUser]);

  useEffect(() => {
    void load(filters);
  }, [filters, load]);

  useEffect(() => {
    if (!feedback) return undefined;
    const timer = window.setTimeout(() => setFeedback(null), 7000);
    return () => window.clearTimeout(timer);
  }, [feedback]);

  const hasFilters = Boolean(filters.search || filters.role || filters.status);

  const handleSearchSubmit = (event: FormEvent) => {
    event.preventDefault();
    setFilters((current) => ({ ...current, search: searchDraft.trim() }));
  };

  const clearFilters = () => {
    setSearchDraft('');
    setFilters(EMPTY_FILTERS);
  };

  const replaceUser = (updated: AdminUser) => {
    setUsers((current) => current.map((item) => (item.id === updated.id ? updated : item)));
  };

  const handleSaved = (saved: AdminUser, mode: 'create' | 'edit') => {
    setFormState(null);
    if (mode === 'create') {
      setFeedback({ kind: 'success', message: `Created @${saved.username}. They must choose a new password at first sign-in.` });
      setSearchDraft('');
      setFilters(EMPTY_FILTERS);
      void load(EMPTY_FILTERS, 'refresh');
    } else {
      replaceUser(saved);
      setFeedback({ kind: 'success', message: `Saved changes to @${saved.username}.` });
      if (saved.id === currentUser?.id) void refreshSession();
    }
  };

  const handleConfirmStatus = async () => {
    if (!statusTarget) return;
    const nextActive = !statusTarget.isActive;
    setIsBusy(true);
    try {
      if (!currentUser) throw new Error('You must be signed in to change account status.');
      const updated = await setLocalUserActive(currentUser.id, statusTarget.id, nextActive);
      replaceUser(updated);
      setFeedback({
        kind: 'success',
        message: nextActive
          ? `Activated @${updated.username}.`
          : `Deactivated @${updated.username} and revoked all of their sessions.`,
      });
      setStatusTarget(null);
    } catch (caught) {
      const message = describeError(caught, 'The account status could not be changed.');
      setFeedback({ kind: 'error', message });
      setStatusTarget(null);
    } finally {
      setIsBusy(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return;
    setIsBusy(true);
    try {
      if (!currentUser) throw new Error('You must be signed in to delete an account.');
      await deleteLocalUser(currentUser.id, deleteTarget.id);
      setUsers((current) => current.filter((item) => item.id !== deleteTarget.id));
      setFeedback({
        kind: 'success',
        message: `Deleted @${deleteTarget.username} and all of their saved locations.`,
      });
      setDeleteTarget(null);
    } catch (caught) {
      setFeedback({ kind: 'error', message: describeError(caught, 'The user could not be deleted.') });
      setDeleteTarget(null);
    } finally {
      setIsBusy(false);
    }
  };

  const sortedUsers = useMemo(() => users, [users]);

  const totalLabel = useMemo(() => pluralize(users.length, 'user'), [users.length]);

  return (
    <div className="space-y-5">
      {/* Toolbar */}
      <div className="rounded-2xl border border-slate-200/80 bg-white p-4 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-5">
        <div className="flex flex-col gap-3 xl:flex-row xl:items-end">
          <form onSubmit={handleSearchSubmit} className="flex-1" role="search">
            <label htmlFor="users-search" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Search users
            </label>
            <div className="relative mt-1">
              <SearchIcon className="pointer-events-none absolute left-3 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-slate-400" />
              <input
                id="users-search"
                type="search"
                value={searchDraft}
                onChange={(event) => setSearchDraft(event.target.value)}
                placeholder="Username, display name or email…"
                className="w-full rounded-xl border border-slate-300 bg-white py-2.5 pl-9 pr-3 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500"
              />
            </div>
          </form>

          <div className="grid gap-3 sm:grid-cols-2 xl:w-auto">
            <div>
              <label htmlFor="users-role-filter" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Role
              </label>
              <select
                id="users-role-filter"
                value={filters.role}
                onChange={(event) => setFilters((current) => ({ ...current, role: event.target.value }))}
                className={`${inputClass} mt-1 xl:w-44`}
              >
                <option value="">All roles</option>
                <option value="SUPER_ADMIN">Super Admin</option>
                <option value="ADMIN">Admin</option>
                <option value="USER">User</option>
              </select>
            </div>
            <div>
              <label htmlFor="users-status-filter" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Status
              </label>
              <select
                id="users-status-filter"
                value={filters.status}
                onChange={(event) => setFilters((current) => ({ ...current, status: event.target.value }))}
                className={`${inputClass} mt-1 xl:w-40`}
              >
                <option value="">All statuses</option>
                <option value="active">Active</option>
                <option value="disabled">Disabled</option>
              </select>
            </div>
          </div>

          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => setFilters((current) => ({ ...current, search: searchDraft.trim() }))}
              className="inline-flex items-center justify-center rounded-xl bg-blue-600 px-4 py-2.5 text-xs font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500"
            >
              Apply
            </button>
            <button
              type="button"
              onClick={() => void load(filters, 'refresh')}
              disabled={isRefreshing || isLoading}
              aria-busy={isRefreshing}
              className="inline-flex items-center justify-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-xs font-semibold text-slate-600 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300 dark:hover:bg-slate-800"
            >
              {isRefreshing ? <SpinnerIcon className="h-4 w-4 animate-spin" /> : <RefreshIcon className="h-4 w-4" />}
              Refresh
            </button>
            {isSuperAdmin && (
              <button
                type="button"
                onClick={() => setFormState({ mode: 'create' })}
                className="inline-flex items-center justify-center gap-1.5 rounded-xl bg-gradient-to-r from-blue-600 to-cyan-600 px-4 py-2.5 text-xs font-semibold text-white shadow-md shadow-blue-600/25 transition hover:brightness-110 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500"
              >
                <PlusIcon className="h-4 w-4" />
                Create user
              </button>
            )}
          </div>
        </div>

        {hasFilters && (
          <div className="mt-3 flex items-center gap-2 text-xs text-slate-500 dark:text-slate-400">
            <span>Filters active.</span>
            <button
              type="button"
              onClick={clearFilters}
              className="font-semibold text-blue-600 hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:text-blue-400"
            >
              Clear filters
            </button>
          </div>
        )}
      </div>

      {!isSuperAdmin && (
        <div className="flex items-start gap-2.5 rounded-2xl border border-blue-200 bg-blue-50/80 px-4 py-3 text-xs font-medium leading-relaxed text-blue-800 dark:border-blue-900/60 dark:bg-blue-950/30 dark:text-blue-200">
          <ShieldIcon className="mt-0.5 h-4 w-4 shrink-0" />
          <span>
            You have read-only access to the user directory. Creating, editing, resetting passwords,
            deactivating and deleting accounts is reserved for Super Admins.
          </span>
        </div>
      )}

      {feedback && (
        <div
          role={feedback.kind === 'error' ? 'alert' : 'status'}
          className={`flex items-start justify-between gap-3 rounded-2xl border px-4 py-3 text-xs font-medium leading-relaxed ${
            feedback.kind === 'error'
              ? 'border-rose-200 bg-rose-50 text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/40 dark:text-rose-200'
              : 'border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-900/60 dark:bg-emerald-950/40 dark:text-emerald-200'
          }`}
        >
          <span className="flex items-start gap-2.5">
            <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
            <span>{feedback.message}</span>
          </span>
          <button
            type="button"
            onClick={() => setFeedback(null)}
            aria-label="Dismiss notification"
            className="shrink-0 rounded-lg p-0.5 opacity-70 transition hover:opacity-100 focus:outline-none focus-visible:ring-2 focus-visible:ring-current"
          >
            <XIcon className="h-4 w-4" />
          </button>
        </div>
      )}

      {loadError && (
        <div
          role="alert"
          className="flex flex-col items-start gap-3 rounded-2xl border border-rose-200 bg-rose-50 p-5 text-xs text-rose-800 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-200 sm:flex-row sm:items-center sm:justify-between"
        >
          <span className="flex items-start gap-2.5 font-medium">
            <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
            {loadError}
          </span>
          <button
            type="button"
            onClick={() => void load(filters)}
            className="shrink-0 rounded-xl bg-rose-600 px-3.5 py-2 text-xs font-semibold text-white shadow-sm transition hover:bg-rose-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500"
          >
            Try again
          </button>
        </div>
      )}

      {/* User list */}
      <div className="rounded-2xl border border-slate-200/80 bg-white p-4 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-5">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-bold text-slate-900 dark:text-white">Accounts</h2>
          {!isLoading && !loadError && (
            <span className="text-xs text-slate-500 dark:text-slate-400">{totalLabel}</span>
          )}
        </div>

        {isLoading ? (
          <div className="flex flex-col items-center gap-3 py-12 text-sm font-medium text-slate-500 dark:text-slate-400" role="status">
            <SpinnerIcon className="h-7 w-7 animate-spin text-blue-500" />
            Loading users…
          </div>
        ) : sortedUsers.length === 0 ? (
          <div className="flex flex-col items-center gap-3 rounded-2xl border border-dashed border-slate-300 px-4 py-10 text-center dark:border-slate-700">
            <UsersIcon className="h-8 w-8 text-slate-300 dark:text-slate-600" />
            <p className="text-sm font-semibold text-slate-700 dark:text-slate-200">No users found</p>
            <p className="text-xs text-slate-500 dark:text-slate-400">
              {hasFilters ? 'No accounts match the current search and filters.' : 'No accounts exist yet.'}
            </p>
            {hasFilters && (
              <button
                type="button"
                onClick={clearFilters}
                className="rounded-full border border-slate-300 px-3.5 py-1.5 text-xs font-semibold text-slate-600 transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:text-slate-300 dark:hover:bg-slate-800"
              >
                Clear filters
              </button>
            )}
          </div>
        ) : (
          <ul className="space-y-3">
            {sortedUsers.map((target) => {
              const isSelf = target.id === currentUser?.id;
              const summary = permissionsSummary(target);
              return (
                <li
                  key={target.id}
                  className="rounded-2xl border border-slate-200/90 bg-white p-4 shadow-sm transition hover:border-blue-200 dark:border-slate-700/70 dark:bg-slate-800/50 dark:hover:border-blue-900"
                >
                  <div className="flex flex-col gap-4 lg:flex-row lg:items-start lg:justify-between">
                    <div className="flex min-w-0 items-start gap-3">
                      <span
                        className={`flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-xs font-bold text-white ${
                          target.isActive
                            ? 'bg-gradient-to-br from-slate-800 to-slate-600 dark:from-blue-500 dark:to-cyan-400'
                            : 'bg-slate-300 dark:bg-slate-700'
                        }`}
                        aria-hidden
                      >
                        {initialsFor(target.displayName)}
                      </span>
                      <div className="min-w-0 flex-1">
                        <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                          <h3 className="break-words text-sm font-bold text-slate-900 dark:text-white">
                            {target.displayName}
                          </h3>
                          {isSelf && (
                            <span className="rounded-full bg-blue-50 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide text-blue-700 ring-1 ring-blue-200 dark:bg-blue-950/60 dark:text-blue-300 dark:ring-blue-900">
                              You
                            </span>
                          )}
                        </div>
                        <p className="break-all text-xs text-slate-500 dark:text-slate-400">
                          @{target.username}
                          {target.email ? ` · ${target.email}` : ' · No email'}
                        </p>
                        <div className="mt-2 flex flex-wrap items-center gap-1.5">
                          <span
                            className={`inline-flex rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${roleBadgeClass(target.role)}`}
                          >
                            {roleLabel(target.role)}
                          </span>
                          <span
                            className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide ring-1 ${
                              target.isActive
                                ? 'bg-emerald-50 text-emerald-700 ring-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:ring-emerald-900'
                                : 'bg-slate-100 text-slate-500 ring-slate-200 dark:bg-slate-800 dark:text-slate-400 dark:ring-slate-700'
                            }`}
                          >
                            <span className={`h-1.5 w-1.5 rounded-full ${target.isActive ? 'bg-emerald-500' : 'bg-slate-400'}`} />
                            {target.isActive ? 'Active' : 'Disabled'}
                          </span>
                          {target.mustChangePassword && (
                            <span className="inline-flex rounded-full bg-amber-50 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide text-amber-700 ring-1 ring-amber-200 dark:bg-amber-950/50 dark:text-amber-300 dark:ring-amber-900">
                              Password change pending
                            </span>
                          )}
                        </div>
                      </div>
                    </div>

                    {isSuperAdmin && (
                      <div className="flex flex-wrap items-center gap-1.5 lg:justify-end">
                        <button
                          type="button"
                          onClick={() => setFormState({ mode: 'edit', target })}
                          aria-label={`Edit ${target.username}`}
                          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-[11px] font-semibold text-slate-600 shadow-sm transition hover:border-blue-200 hover:text-blue-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-blue-800 dark:hover:text-blue-300"
                        >
                          <PencilIcon className="h-3.5 w-3.5" />
                          Edit
                        </button>
                        <button
                          type="button"
                          onClick={() => setResetTarget(target)}
                          disabled={isSelf}
                          aria-label={`Reset password for ${target.username}`}
                          title={isSelf ? 'Use your profile page to change your own password.' : 'Set a new temporary password and revoke all sessions'}
                          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-[11px] font-semibold text-slate-600 shadow-sm transition hover:border-amber-200 hover:text-amber-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-500 disabled:cursor-not-allowed disabled:opacity-40 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-amber-800 dark:hover:text-amber-300"
                        >
                          <KeyIcon className="h-3.5 w-3.5" />
                          Reset password
                        </button>
                        {target.isActive ? (
                          <button
                            type="button"
                            onClick={() => setStatusTarget(target)}
                            disabled={isSelf}
                            aria-label={`Deactivate ${target.username}`}
                            title={isSelf ? 'You cannot deactivate your own account.' : 'Disable sign-in and revoke all sessions'}
                            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-[11px] font-semibold text-slate-600 shadow-sm transition hover:border-amber-200 hover:text-amber-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-500 disabled:cursor-not-allowed disabled:opacity-40 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-amber-800 dark:hover:text-amber-300"
                          >
                            <ShieldIcon className="h-3.5 w-3.5" />
                            Deactivate
                          </button>
                        ) : (
                          <button
                            type="button"
                            onClick={() => setStatusTarget(target)}
                            aria-label={`Activate ${target.username}`}
                            title="Restore sign-in access"
                            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-[11px] font-semibold text-slate-600 shadow-sm transition hover:border-emerald-200 hover:text-emerald-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-emerald-800 dark:hover:text-emerald-300"
                          >
                            <UserIcon className="h-3.5 w-3.5" />
                            Activate
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => setDeleteTarget(target)}
                          disabled={isSelf}
                          aria-label={`Delete ${target.username}`}
                          title={isSelf ? 'You cannot delete your own account.' : 'Permanently delete this account and its locations'}
                          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 py-1.5 text-[11px] font-semibold text-slate-600 shadow-sm transition hover:border-rose-200 hover:text-rose-700 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 disabled:cursor-not-allowed disabled:opacity-40 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-300 dark:hover:border-rose-800 dark:hover:text-rose-300"
                        >
                          <TrashIcon className="h-3.5 w-3.5" />
                          Delete
                        </button>
                      </div>
                    )}
                  </div>

                  <dl className="mt-4 grid gap-2.5 border-t border-slate-100 pt-3 text-xs dark:border-slate-700/60 sm:grid-cols-2 xl:grid-cols-4">
                    <div>
                      <dt className="text-[10px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Created</dt>
                      <dd className="mt-0.5 font-medium text-slate-700 dark:text-slate-200" title={formatTimestamp(target.createdAt)}>
                        {formatTimestamp(target.createdAt)}
                      </dd>
                    </div>
                    <div>
                      <dt className="text-[10px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Last sign-in</dt>
                      <dd className="mt-0.5 font-medium text-slate-700 dark:text-slate-200">
                        {target.lastLoginAt ? (
                          <>
                            <span title={formatTimestamp(target.lastLoginAt)}>{formatRelativeTime(target.lastLoginAt)}</span>
                            <span className="block text-[11px] font-normal text-slate-400 dark:text-slate-500">
                              {formatTimestamp(target.lastLoginAt)}
                              {target.lastLoginIp ? ` · IP ${target.lastLoginIp}` : ''}
                            </span>
                          </>
                        ) : (
                          <span className="text-slate-400 dark:text-slate-500">Never signed in</span>
                        )}
                      </dd>
                    </div>
                    <div>
                      <dt className="text-[10px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Saved locations</dt>
                      <dd className="mt-0.5 font-medium text-slate-700 dark:text-slate-200">
                        {pluralize(target.locationCount, 'location')}
                      </dd>
                    </div>
                    <div>
                      <dt className="text-[10px] font-semibold uppercase tracking-wide text-slate-400 dark:text-slate-500">Access</dt>
                      <dd className="mt-1 flex flex-wrap gap-1">
                        {summary.map((label) => (
                          <span
                            key={label}
                            className="inline-flex rounded-md bg-slate-100 px-1.5 py-0.5 text-[10px] font-semibold text-slate-600 dark:bg-slate-800 dark:text-slate-300"
                          >
                            {label}
                          </span>
                        ))}
                      </dd>
                    </div>
                  </dl>
                </li>
              );
            })}
          </ul>
        )}
      </div>

      {/* Accessible summary of permission definitions for Super Admins */}
      {isSuperAdmin && (
        <p className="text-[11px] leading-relaxed text-slate-400 dark:text-slate-500">
          Admins hold own-data access plus only the {PERMISSION_DEFINITIONS.filter((definition) => definition.assignableToAdmin).length}{' '}
          assignable permissions. User management, role assignment and managing other users’ locations
          are reserved for Super Admins.
        </p>
      )}

      {formState && currentUser && (
        <UserFormModal
          key={formState.mode === 'edit' ? `edit-${formState.target?.id}-${formState.target?.updatedAt}` : 'create'}
          mode={formState.mode}
          target={formState.target}
          currentUser={currentUser}
          onClose={() => setFormState(null)}
          onSaved={(saved) => handleSaved(saved, formState.mode)}
        />
      )}

      {resetTarget && (
        <ResetPasswordModal
          target={resetTarget}
          onClose={() => setResetTarget(null)}
          onDone={(message) => {
            setResetTarget(null);
            setFeedback({ kind: 'success', message });
            void load(filters, 'refresh');
          }}
        />
      )}

      <ConfirmDialog
        open={statusTarget !== null}
        title={statusTarget?.isActive ? 'Deactivate account?' : 'Activate account?'}
        message={
          statusTarget
            ? statusTarget.isActive
              ? `@${statusTarget.username} will be signed out immediately and will not be able to sign in until reactivated.`
              : `@${statusTarget.username} will be able to sign in again with their existing password.`
            : ''
        }
        confirmLabel={statusTarget?.isActive ? 'Deactivate' : 'Activate'}
        busyLabel={statusTarget?.isActive ? 'Deactivating…' : 'Activating…'}
        onConfirm={() => void handleConfirmStatus()}
        onCancel={() => !isBusy && setStatusTarget(null)}
        isBusy={isBusy}
      />

      <ConfirmDialog
        open={deleteTarget !== null}
        title="Delete user permanently?"
        message={
          deleteTarget
            ? `@${deleteTarget.username} (${deleteTarget.displayName}) and all of their saved locations and notes will be permanently deleted. This cannot be undone.`
            : ''
        }
        confirmLabel="Delete user"
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => !isBusy && setDeleteTarget(null)}
        isBusy={isBusy}
      />
    </div>
  );
}
