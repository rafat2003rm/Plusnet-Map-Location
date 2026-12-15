import { useEffect, useMemo, useState } from 'react';
import { canViewAllLocations, type PublicUser } from '../../shared/auth';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { EditLocationModal, type EditLocationPatch } from '../components/EditLocationModal';
import { BookmarkIcon, CopyIcon, CrosshairIcon, PencilIcon, SearchIcon, StarIcon, TrashIcon } from '../components/icons';
import { useLocalSavedLocations, type LocationScope } from '../hooks/useLocalSavedLocations';
import { copyTextToClipboard } from '../lib/clipboard';
import { buildCopyText, formatCoordinate, formatDisplayDateTime } from '../lib/format';
import {
  filterSavedLocations,
  sortSavedLocations,
} from '../lib/savedLocations';
import { setLocationFavorite } from '../features/locations/locationService';
import type { SavedLocation, SavedLocationSort } from '../types/location';

const PAGE_SIZE = 20;
const DATE_FILTERS = [
  { value: 'all', label: 'All time' },
  { value: 'today', label: 'Today' },
  { value: '7d', label: 'Last 7 days' },
  { value: '30d', label: 'Last 30 days' },
] as const;
type DateFilter = (typeof DATE_FILTERS)[number]['value'];

function inDateRange(createdAt: number, filter: DateFilter): boolean {
  if (filter === 'all') return true;
  const now = new Date();
  if (filter === 'today') {
    const start = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
    return createdAt >= start;
  }
  const days = filter === '7d' ? 7 : 30;
  return createdAt >= Date.now() - days * 86_400_000;
}

interface RecordsPageProps {
  user: PublicUser;
  navigate: (to: string) => void;
  /** 'saved' emphasises locations; 'notes' emphasises note text/history. */
  variant: 'saved' | 'notes';
}

/**
 * Saved Locations / Notes management page: search (title/address/notes/tags),
 * favourites-only, category, date-range filter, newest/oldest sort and
 * lightweight pagination ("load more") so large histories stay fast on
 * low-end devices. Reopen hands the point to the Map page via sessionStorage.
 */
export function RecordsPage({ user, navigate, variant }: RecordsPageProps) {
  const [feedback, setFeedback] = useState<string | null>(null);
  const canViewAll = canViewAllLocations(user);
  const [scope, setScope] = useState<LocationScope>('mine');
  const effectiveScope: LocationScope = canViewAll ? scope : 'mine';

  const { records, isLoading, loadError, reload, updateLocation, deleteLocation, canManage } =
    useLocalSavedLocations({ notify: (m) => setFeedback(m), scope: effectiveScope, user });

  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<SavedLocationSort>('newest');
  const [favoritesOnly, setFavoritesOnly] = useState(false);
  const [category, setCategory] = useState('');
  const [dateFilter, setDateFilter] = useState<DateFilter>('all');
  const [visibleCount, setVisibleCount] = useState(PAGE_SIZE);
  const [editing, setEditing] = useState<SavedLocation | null>(null);
  const [deleting, setDeleting] = useState<SavedLocation | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);
  const [isEditingSaving, setIsEditingSaving] = useState(false);

  useEffect(() => { setVisibleCount(PAGE_SIZE); }, [query, sort, favoritesOnly, category, dateFilter, effectiveScope]);

  const categories = useMemo(
    () => [...new Set(records.map((r) => (r.category ?? '').trim()).filter(Boolean))].sort(),
    [records],
  );

  const visible = useMemo(() => {
    let rows = sortSavedLocations(filterSavedLocations(records, query), sort);
    if (favoritesOnly) rows = rows.filter((r) => r.favorite);
    if (category) rows = rows.filter((r) => (r.category ?? '') === category);
    rows = rows.filter((r) => inDateRange(r.createdAt, dateFilter));
    if (variant === 'notes') {
      // Notes view: tagged search also matches tags/category.
      const needle = query.trim().toLowerCase();
      if (needle) {
        rows = rows.filter((r) =>
          [r.notes, ...(r.tags ?? []), r.category ?? ''].some((v) => v.toLowerCase().includes(needle)),
        );
      }
    }
    return rows;
  }, [records, query, sort, favoritesOnly, category, dateFilter, variant]);

  const shown = visible.slice(0, visibleCount);

  const reopen = (record: SavedLocation) => {
    try {
      window.sessionStorage.setItem('ocl-pending-focus', JSON.stringify({ lat: record.lat, lng: record.lng }));
    } catch { /* handover is best-effort */ }
    navigate('/');
  };

  const toggleFavorite = async (record: SavedLocation) => {
    try {
      await setLocationFavorite(user, record.id, !record.favorite);
      await reload();
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : 'Could not update this location.');
    }
  };

  const copyCoords = async (record: SavedLocation) => {
    const ok = await copyTextToClipboard(buildCopyText(record.lat, record.lng));
    setFeedback(ok ? `Copied ${formatCoordinate(record.lat)}, ${formatCoordinate(record.lng)}.` : 'Copying is not available in this browser.');
  };

  const handleEditSave = async (id: string, patch: EditLocationPatch) => {
    setIsEditingSaving(true);
    try {
      const result = await updateLocation(id, patch);
      return result.ok ? { ok: true } : { ok: false, message: result.message };
    } finally {
      setIsEditingSaving(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleting) return;
    setIsDeleting(true);
    try {
      if (await deleteLocation(deleting.id)) setDeleting(null);
    } finally {
      setIsDeleting(false);
    }
  };

  const selectClass =
    'rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white';

  return (
    <div className="space-y-5">
      <div className="rounded-2xl border border-slate-200/80 bg-white p-4 shadow-sm dark:border-slate-800 dark:bg-slate-900 sm:p-5">
        <div className="flex flex-col gap-3 lg:flex-row lg:items-end">
          <div className="relative flex-1" role="search">
            <SearchIcon className="pointer-events-none absolute left-3 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-slate-400" />
            <label htmlFor="records-search" className="sr-only">Search saved locations</label>
            <input
              id="records-search"
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder={variant === 'notes' ? 'Search notes, titles, tags…' : 'Search title, address or notes…'}
              className="w-full rounded-xl border border-slate-300 bg-white py-2.5 pl-9 pr-3 text-sm font-medium text-slate-900 shadow-sm placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white"
            />
          </div>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:w-auto">
            <select aria-label="Sort order" value={sort} onChange={(e) => setSort(e.target.value as SavedLocationSort)} className={selectClass}>
              <option value="newest">Newest first</option>
              <option value="oldest">Oldest first</option>
            </select>
            <select aria-label="Date range" value={dateFilter} onChange={(e) => setDateFilter(e.target.value as DateFilter)} className={selectClass}>
              {DATE_FILTERS.map((f) => <option key={f.value} value={f.value}>{f.label}</option>)}
            </select>
            <select aria-label="Category" value={category} onChange={(e) => setCategory(e.target.value)} className={selectClass}>
              <option value="">All categories</option>
              {categories.map((c) => <option key={c} value={c}>{c}</option>)}
            </select>
            <label className="flex items-center gap-2 rounded-xl border border-slate-300 px-3 py-2.5 text-sm font-medium dark:border-slate-600">
              <input type="checkbox" checked={favoritesOnly} onChange={(e) => setFavoritesOnly(e.target.checked)} className="h-4 w-4 accent-blue-600" />
              Favourites
            </label>
          </div>
        </div>
        <div className="mt-3 flex flex-wrap items-center gap-3 text-xs text-slate-500 dark:text-slate-400">
          <span>{visible.length} matching record{visible.length === 1 ? '' : 's'} · showing {shown.length}</span>
          {canViewAll && (
            <span className="flex gap-1.5">
              <button type="button" onClick={() => setScope('mine')} aria-pressed={effectiveScope === 'mine'} className={`rounded-full px-3 py-1 font-semibold ${effectiveScope === 'mine' ? 'bg-blue-600 text-white' : 'bg-slate-100 dark:bg-slate-800'}`}>Mine</button>
              <button type="button" onClick={() => setScope('all')} aria-pressed={effectiveScope === 'all'} className={`rounded-full px-3 py-1 font-semibold ${effectiveScope === 'all' ? 'bg-blue-600 text-white' : 'bg-slate-100 dark:bg-slate-800'}`}>All users</button>
            </span>
          )}
        </div>
      </div>

      {feedback && (
        <p role="status" className="rounded-2xl border border-blue-200 bg-blue-50 px-4 py-3 text-xs font-medium text-blue-800 dark:border-blue-900/60 dark:bg-blue-950/40 dark:text-blue-200">{feedback}</p>
      )}
      {loadError && (
        <p role="alert" className="rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-300">{loadError}</p>
      )}

      {isLoading ? (
        <p role="status" className="py-16 text-center text-sm font-medium text-slate-500">Loading your locations…</p>
      ) : shown.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-slate-300 px-6 py-16 text-center dark:border-slate-700">
          <BookmarkIcon className="mx-auto h-8 w-8 text-slate-300" />
          <p className="mt-3 text-sm font-semibold text-slate-700 dark:text-slate-200">
            {records.length === 0 ? 'No saved locations yet' : 'No locations match your filters'}
          </p>
          <p className="mx-auto mt-1 max-w-sm text-xs leading-relaxed text-slate-500 dark:text-slate-400">
            {records.length === 0 ? 'Open the Map, tap a point (or use GPS), and save it with a title and notes.' : 'Try a different search, date range or category.'}
          </p>
          {records.length === 0 && (
            <button type="button" onClick={() => navigate('/')} className="mt-4 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-sm hover:bg-blue-500">Open the map</button>
          )}
        </div>
      ) : (
        <>
          <ul className="grid gap-4 sm:grid-cols-2">
            {shown.map((record) => {
              const manageable = canManage(record);
              return (
                <li key={record.id} className="flex flex-col rounded-2xl border border-slate-200/80 bg-white p-4 shadow-sm dark:border-slate-800 dark:bg-slate-900">
                  <div className="flex items-start justify-between gap-3">
                    <div className="min-w-0">
                      <h3 className="truncate text-sm font-bold text-slate-900 dark:text-white">{record.title}</h3>
                      <p className="mt-0.5 font-mono text-xs text-slate-500 dark:text-slate-400">{formatCoordinate(record.lat)}, {formatCoordinate(record.lng)}</p>
                    </div>
                    <button type="button" onClick={() => void toggleFavorite(record)} disabled={!manageable} aria-pressed={Boolean(record.favorite)} aria-label={record.favorite ? 'Remove favourite' : 'Mark as favourite'} className={`shrink-0 rounded-full p-1.5 ${record.favorite ? 'text-amber-500' : 'text-slate-300 hover:text-amber-500'} disabled:opacity-40`}>
                      <StarIcon className="h-5 w-5" />
                    </button>
                  </div>
                  {record.address && <p className="mt-2 text-xs leading-relaxed text-slate-600 dark:text-slate-300">{record.address}</p>}
                  {variant === 'notes' ? (
                    <p className="mt-2 whitespace-pre-wrap text-sm leading-relaxed text-slate-800 dark:text-slate-100">{record.notes || <span className="italic text-slate-400">No notes yet.</span>}</p>
                  ) : (
                    record.notes && <p className="mt-2 whitespace-pre-wrap text-xs leading-relaxed text-slate-600 dark:text-slate-300">{record.notes}</p>
                  )}
                  <div className="mt-3 flex flex-wrap gap-1.5 text-[10px] font-semibold">
                    {record.category && <span className="rounded-full bg-violet-100 px-2 py-0.5 text-violet-700 dark:bg-violet-950/60 dark:text-violet-300">{record.category}</span>}
                    {(record.tags ?? []).map((tag) => (
                      <span key={tag} className="rounded-full bg-slate-100 px-2 py-0.5 text-slate-600 dark:bg-slate-800 dark:text-slate-300">#{tag}</span>
                    ))}
                    {effectiveScope === 'all' && record.ownerUsername && <span className="rounded-full bg-blue-100 px-2 py-0.5 text-blue-700 dark:bg-blue-950/60 dark:text-blue-300">@{record.ownerUsername}</span>}
                    <span className="rounded-full bg-slate-100 px-2 py-0.5 text-slate-500 dark:bg-slate-800 dark:text-slate-400">{formatDisplayDateTime(record.createdAt)}</span>
                  </div>
                  <div className="mt-4 flex flex-wrap gap-2 pt-1 [margin-top:auto]">
                    <button type="button" onClick={() => reopen(record)} className="inline-flex items-center gap-1.5 rounded-lg bg-blue-600 px-3 py-2 text-xs font-semibold text-white hover:bg-blue-500"><CrosshairIcon className="h-4 w-4" /> Open on map</button>
                    <button type="button" onClick={() => void copyCoords(record)} className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-2 text-xs font-semibold dark:border-slate-700"><CopyIcon className="h-4 w-4" /> Copy coords</button>
                    {manageable && (
                      <>
                        <button type="button" onClick={() => setEditing(record)} className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-2 text-xs font-semibold dark:border-slate-700"><PencilIcon className="h-4 w-4" /> Edit</button>
                        <button type="button" onClick={() => setDeleting(record)} className="inline-flex items-center gap-1.5 rounded-lg border border-rose-200 px-3 py-2 text-xs font-semibold text-rose-600 hover:bg-rose-50 dark:border-rose-900/60"><TrashIcon className="h-4 w-4" /> Delete</button>
                      </>
                    )}
                  </div>
                </li>
              );
            })}
          </ul>
          {visible.length > shown.length && (
            <button type="button" onClick={() => setVisibleCount((c) => c + PAGE_SIZE)} className="mx-auto block rounded-xl border border-slate-300 bg-white px-5 py-2.5 text-sm font-semibold shadow-sm dark:border-slate-700 dark:bg-slate-900">
              Load more ({visible.length - shown.length} remaining)
            </button>
          )}
        </>
      )}

      {editing && (
        <EditLocationModal
          key={`${editing.id}-${editing.updatedAt}`}
          record={editing}
          onClose={() => setEditing(null)}
          onSave={handleEditSave}
          isSaving={isEditingSaving}
        />
      )}
      <ConfirmDialog
        open={Boolean(deleting)}
        title="Delete this location?"
        message={deleting ? `“${deleting.title}” (${formatCoordinate(deleting.lat)}, ${formatCoordinate(deleting.lng)}) and its notes will be permanently removed from this device.` : ''}
        confirmLabel="Delete location"
        busyLabel="Deleting…"
        isBusy={isDeleting}
        onCancel={() => setDeleting(null)}
        onConfirm={() => void handleConfirmDelete()}
      />
    </div>
  );
}
