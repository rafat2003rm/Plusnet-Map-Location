import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import type { ActivityResponse } from '../../shared/admin';
import { ActivityList } from '../components/ActivityList';
import { AlertIcon, RefreshIcon, SearchIcon, SpinnerIcon } from '../components/icons';
import { describeError } from '../auth/api';
import { useAuth } from '../auth/AuthContext';
import { listActivity } from '../features/auth/adminService';
import { pluralize } from '../lib/adminFormat';

const ACTION_GROUPS = [
  { value: '', label: 'All activity' },
  { value: 'auth.login', label: 'Sign-ins (success & failed)' },
  { value: 'auth.logout', label: 'Sign-outs' },
  { value: 'auth.password', label: 'Password changes' },
  { value: 'admin.user', label: 'User management' },
  { value: 'admin.password_reset', label: 'Password resets' },
  { value: 'location', label: 'Location changes' },
  { value: 'locations.exported', label: 'Exports' },
  { value: 'system', label: 'System' },
] as const;

interface Filters {
  action: string;
  search: string;
  limit: number;
}

/**
 * Audit log viewer for accounts with `audit.view`: filterable by action
 * family and free-text search, newest entries first.
 */
export function ActivityPage() {
  const { user } = useAuth();
  const [filters, setFilters] = useState<Filters>({ action: '', search: '', limit: 100 });
  const [searchDraft, setSearchDraft] = useState('');
  const [entries, setEntries] = useState<ActivityResponse['entries']>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const seqRef = useRef(0);

  const load = useCallback(async (current: Filters, mode: 'initial' | 'refresh' = 'initial') => {
    const requestId = ++seqRef.current;
    if (mode === 'refresh') setIsRefreshing(true);
    else setIsLoading(true);
    setError(null);
    try {
      if (!user) throw new Error('You must be signed in to view activity.');
      const entries = await listActivity(user.id, {
        action: current.action || undefined,
        search: current.search || undefined,
        limit: current.limit,
      });
      if (seqRef.current !== requestId) return;
      setEntries(entries);
    } catch (caught) {
      if (seqRef.current !== requestId) return;
      setError(describeError(caught, 'The activity log could not be loaded.'));
    } finally {
      if (seqRef.current === requestId) {
        setIsLoading(false);
        setIsRefreshing(false);
      }
    }
  }, [user]);

  useEffect(() => {
    void load(filters);
  }, [filters, load]);

  const handleSearchSubmit = (event: FormEvent) => {
    event.preventDefault();
    setFilters((current) => ({ ...current, search: searchDraft.trim() }));
  };

  const clearFilters = () => {
    setSearchDraft('');
    setFilters({ action: '', search: '', limit: 100 });
  };

  const hasFilters = Boolean(filters.action || filters.search);

  return (
    <div className="space-y-5">
      <div className="rounded-2xl border border-slate-200/80 bg-white p-4 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-5">
        <div className="flex flex-col gap-3 lg:flex-row lg:items-end">
          <form onSubmit={handleSearchSubmit} className="flex-1" role="search">
            <label htmlFor="activity-search" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Search activity
            </label>
            <div className="relative mt-1">
              <SearchIcon className="pointer-events-none absolute left-3 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-slate-400" />
              <input
                id="activity-search"
                type="search"
                value={searchDraft}
                onChange={(event) => setSearchDraft(event.target.value)}
                placeholder="Username, action detail or IP address…"
                className="w-full rounded-xl border border-slate-300 bg-white py-2.5 pl-9 pr-3 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500"
              />
            </div>
          </form>

          <div className="grid gap-3 sm:grid-cols-2 lg:w-auto lg:grid-cols-2">
            <div>
              <label htmlFor="activity-action" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Event type
              </label>
              <select
                id="activity-action"
                value={filters.action}
                onChange={(event) => setFilters((current) => ({ ...current, action: event.target.value }))}
                className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white lg:w-56"
              >
                {ACTION_GROUPS.map((group) => (
                  <option key={group.value} value={group.value}>
                    {group.label}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label htmlFor="activity-limit" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Show
              </label>
              <select
                id="activity-limit"
                value={filters.limit}
                onChange={(event) =>
                  setFilters((current) => ({ ...current, limit: Number(event.target.value) || 100 }))
                }
                className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white lg:w-32"
              >
                <option value={50}>50 entries</option>
                <option value={100}>100 entries</option>
                <option value={200}>200 entries</option>
                <option value={500}>500 entries</option>
              </select>
            </div>
          </div>

          <div className="flex gap-2">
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
              {isRefreshing ? (
                <SpinnerIcon className="h-4 w-4 animate-spin" />
              ) : (
                <RefreshIcon className="h-4 w-4" />
              )}
              Refresh
            </button>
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

      {error && (
        <div
          role="alert"
          className="flex items-start gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-300"
        >
          <AlertIcon className="mt-0.5 h-4 w-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <div className="rounded-2xl border border-slate-200/80 bg-white p-4 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-5">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-bold text-slate-900 dark:text-white">Audit log</h2>
          {!isLoading && !error && (
            <span className="text-xs text-slate-500 dark:text-slate-400">
              Showing {pluralize(entries.length, 'entry', 'entries')} (newest first)
            </span>
          )}
        </div>
        {isLoading ? (
          <div className="flex flex-col items-center gap-3 py-12 text-sm font-medium text-slate-500 dark:text-slate-400" role="status">
            <SpinnerIcon className="h-7 w-7 animate-spin text-blue-500" />
            Loading activity…
          </div>
        ) : (
          <ActivityList
            entries={entries}
            emptyMessage={
              hasFilters
                ? 'No activity matches the current filters.'
                : 'No activity has been recorded yet.'
            }
          />
        )}
      </div>
    </div>
  );
}
