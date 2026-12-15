import { useEffect, useMemo, useRef, useState } from 'react';
import {
  buildGoogleMapsUrl,
  formatCoordinate,
  formatDisplayDateTime,
} from '../lib/format';
import { filterSavedLocations, sortSavedLocations } from '../lib/savedLocations';
import type { SavedLocation, SavedLocationSort } from '../types/location';
import {
  AlertIcon,
  BookmarkIcon,
  CrosshairIcon,
  DownloadIcon,
  ExternalLinkIcon,
  FileCsvIcon,
  FilePdfIcon,
  PencilIcon,
  PinIcon,
  SearchIcon,
  SpinnerIcon,
  TrashIcon,
  UserIcon,
  XIcon,
} from './icons';

interface SavedLocationsPanelProps {
  open: boolean;
  records: SavedLocation[];
  isLoading: boolean;
  loadError: string | null;
  sort: SavedLocationSort;
  onSortChange: (sort: SavedLocationSort) => void;
  onClose: () => void;
  /** Centre the map on the record and select it. */
  onReopen: (record: SavedLocation) => void;
  onEdit: (record: SavedLocation) => void;
  /** App opens the delete-confirmation dialog. */
  onDelete: (record: SavedLocation) => void;
  onDownloadPdf?: () => void;
  onDownloadCsv?: () => void;
  isExportingPdf?: boolean;
  isExportingCsv?: boolean;
  /** Which records are being listed (own records vs. explicitly authorized all-users scope). */
  scope?: 'mine' | 'all';
  /** When provided, shows a My locations / All users scope switch. */
  onScopeChange?: (scope: 'mine' | 'all') => void;
  /** Overrides the small helper line under the panel title. */
  subtitle?: string;
  /** Show the record owner's username (used in the all-users scope). */
  showOwner?: boolean;
  /** Per-record authorization: return false to hide edit/delete for records the user cannot manage. */
  canManageRecord?: (record: SavedLocation) => boolean;
  /** Disables PDF/CSV export for the current scope with an explanation. */
  exportBlockedMessage?: string | null;
}

/**
 * Saved-locations sidebar: search (title / address / notes), newest–oldest
 * sort, record count, PDF/CSV export, and per-record reopen / edit / delete.
 * Desktop: floating card on the left. Mobile: sheet over the map.
 */
export function SavedLocationsPanel({
  open,
  records,
  isLoading,
  loadError,
  sort,
  onSortChange,
  onClose,
  onReopen,
  onEdit,
  onDelete,
  onDownloadPdf,
  onDownloadCsv,
  isExportingPdf = false,
  isExportingCsv = false,
  scope = 'mine',
  onScopeChange,
  subtitle = 'Your location notes, stored in this browser.',
  showOwner = false,
  canManageRecord,
  exportBlockedMessage = null,
}: SavedLocationsPanelProps) {
  const [query, setQuery] = useState('');
  const searchRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (open) {
      // Focus search on open for keyboard users (desktop).
      const timer = window.setTimeout(() => searchRef.current?.focus({ preventScroll: true }), 60);
      return () => window.clearTimeout(timer);
    }
  }, [open]);

  const visible = useMemo(
    () => sortSavedLocations(filterSavedLocations(records, query), sort),
    [records, query, sort],
  );

  if (!open) return null;

  const hasRecords = records.length > 0;
  const noMatches = hasRecords && visible.length === 0;

  return (
    <>
      {/* Mobile backdrop (desktop card floats over the map without one). */}
      <button
        type="button"
        aria-label="Close saved locations"
        onClick={onClose}
        className="fixed inset-0 z-30 cursor-default bg-slate-950/40 sm:hidden"
      />
      <aside
        aria-label="Saved locations"
        className="animate-fade-up fixed inset-x-3 bottom-3 top-[5.5rem] z-30 flex flex-col overflow-hidden rounded-3xl border border-slate-200/80 bg-white/95 shadow-panel backdrop-blur-xl dark:border-slate-700/70 dark:bg-slate-900/95 sm:inset-x-auto sm:bottom-4 sm:left-4 sm:top-[4.75rem] sm:w-[372px]"
      >
        {/* ── Header ─────────────────────────────────────────────────── */}
        <div className="flex items-start justify-between gap-3 px-5 pb-3 pt-4">
          <div>
            <h2 className="flex items-center gap-2 text-base font-bold tracking-tight text-slate-900 dark:text-white">
              <BookmarkIcon className="h-5 w-5 text-blue-500" />
              Saved locations
              <span
                className="inline-flex min-w-6 items-center justify-center rounded-full bg-blue-600 px-2 py-0.5 text-[11px] font-bold text-white"
                aria-label={`${records.length} saved location${records.length === 1 ? '' : 's'}`}
              >
                {records.length}
              </span>
            </h2>
            <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">{subtitle}</p>
            {onScopeChange && (
              <div
                role="group"
                aria-label="Location scope"
                className="mt-2.5 inline-flex rounded-full border border-slate-200 bg-slate-50 p-0.5 dark:border-slate-700 dark:bg-slate-800"
              >
                <button
                  type="button"
                  onClick={() => onScopeChange('mine')}
                  aria-pressed={scope === 'mine'}
                  className={`rounded-full px-3 py-1 text-[11px] font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 ${
                    scope === 'mine'
                      ? 'bg-blue-600 text-white shadow-sm'
                      : 'text-slate-500 hover:text-slate-800 dark:text-slate-400 dark:hover:text-white'
                  }`}
                >
                  My locations
                </button>
                <button
                  type="button"
                  onClick={() => onScopeChange('all')}
                  aria-pressed={scope === 'all'}
                  className={`rounded-full px-3 py-1 text-[11px] font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 ${
                    scope === 'all'
                      ? 'bg-blue-600 text-white shadow-sm'
                      : 'text-slate-500 hover:text-slate-800 dark:text-slate-400 dark:hover:text-white'
                  }`}
                >
                  All users
                </button>
              </div>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close saved locations"
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-slate-200 text-slate-500 transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
          >
            <XIcon className="h-[18px] w-[18px]" />
          </button>
        </div>

        {/* ── Search + sort ──────────────────────────────────────────── */}
        <div className="space-y-2.5 px-5">
          <div className="relative">
            <SearchIcon className="pointer-events-none absolute left-3 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-slate-400" />
            <input
              ref={searchRef}
              type="search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search name, address or notes…"
              aria-label="Search saved locations by name, address or notes"
              className="w-full rounded-xl border border-slate-300 bg-white py-2.5 pl-9 pr-3 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500"
            />
          </div>
          <div className="flex items-center justify-between gap-2">
            <span id="saved-sort-label" className="text-xs font-semibold text-slate-500 dark:text-slate-400">
              Sort by
            </span>
            <div className="inline-flex rounded-full border border-slate-200 bg-slate-50 p-0.5 dark:border-slate-700 dark:bg-slate-800" role="group" aria-labelledby="saved-sort-label">
              {(['newest', 'oldest'] as SavedLocationSort[]).map((option) => (
                <button
                  key={option}
                  type="button"
                  onClick={() => onSortChange(option)}
                  aria-pressed={sort === option}
                  className={`rounded-full px-3 py-1 text-xs font-semibold capitalize transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 ${
                    sort === option
                      ? 'bg-blue-600 text-white shadow-sm'
                      : 'text-slate-500 hover:text-slate-800 dark:text-slate-400 dark:hover:text-white'
                  }`}
                >
                  {option} first
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* ── Export actions ─────────────────────────────────────────── */}
        {(onDownloadPdf || onDownloadCsv) && (
          <div className="px-5 pt-3.5">
            <div className="flex gap-2.5">
            {onDownloadPdf && (
              <button
                type="button"
                onClick={onDownloadPdf}
                disabled={!hasRecords || isExportingPdf || Boolean(exportBlockedMessage)}
                title={exportBlockedMessage ?? undefined}
                aria-busy={isExportingPdf}
                className="inline-flex flex-1 items-center justify-center gap-2 rounded-xl bg-rose-600 px-3 py-2.5 text-sm font-semibold text-white shadow-md shadow-rose-600/25 transition hover:bg-rose-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50 dark:focus-visible:ring-offset-slate-900"
              >
                {isExportingPdf ? <SpinnerIcon className="h-[18px] w-[18px] animate-spin" /> : <FilePdfIcon className="h-5 w-5" />}
                Download PDF
              </button>
            )}
            {onDownloadCsv && (
              <button
                type="button"
                onClick={onDownloadCsv}
                disabled={!hasRecords || isExportingCsv || Boolean(exportBlockedMessage)}
                title={exportBlockedMessage ?? undefined}
                aria-busy={isExportingCsv}
                className="inline-flex flex-1 items-center justify-center gap-2 rounded-xl bg-emerald-600 px-3 py-2.5 text-sm font-semibold text-white shadow-md shadow-emerald-600/25 transition hover:bg-emerald-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50 dark:focus-visible:ring-offset-slate-900"
              >
                {isExportingCsv ? <SpinnerIcon className="h-[18px] w-[18px] animate-spin" /> : <FileCsvIcon className="h-5 w-5" />}
                Download CSV
              </button>
            )}
            </div>
            {exportBlockedMessage && hasRecords && (
              <p className="mt-2 text-[11px] font-medium leading-relaxed text-amber-700 dark:text-amber-300">
                {exportBlockedMessage}
              </p>
            )}
          </div>
        )}

        {/* ── List / states ──────────────────────────────────────────── */}
        <div className="mt-3 min-h-0 flex-1 overflow-y-auto px-5 pb-5">
          {isLoading ? (
            <div className="flex flex-col items-center gap-3 py-10 text-sm font-medium text-slate-500 dark:text-slate-400" role="status">
              <SpinnerIcon className="h-8 w-8 animate-spin text-blue-500" />
              Loading your saved locations…
            </div>
          ) : loadError ? (
            <div className="flex gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 p-4 text-sm leading-relaxed text-rose-800 dark:border-rose-900/70 dark:bg-rose-950/60 dark:text-rose-200" role="alert">
              <AlertIcon className="mt-0.5 h-5 w-5 shrink-0 text-rose-500" />
              <span>{loadError}</span>
            </div>
          ) : !hasRecords ? (
            <div className="flex flex-col items-center gap-3 rounded-2xl border border-dashed border-slate-300 p-6 text-center dark:border-slate-600">
              <span className="flex h-12 w-12 items-center justify-center rounded-full bg-blue-50 text-blue-500 dark:bg-blue-950/60">
                <BookmarkIcon className="h-6 w-6" />
              </span>
              <p className="text-sm font-semibold text-slate-700 dark:text-slate-200">No saved locations yet</p>
              <p className="text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                Click anywhere on the map (or use Refresh My Location), add a name and notes in the
                panel, then press <strong className="font-semibold">Save Location</strong>.
              </p>
            </div>
          ) : noMatches ? (
            <div className="flex flex-col items-center gap-3 rounded-2xl border border-dashed border-slate-300 p-6 text-center dark:border-slate-600">
              <SearchIcon className="h-8 w-8 text-slate-300 dark:text-slate-600" aria-hidden />
              <p className="text-sm font-semibold text-slate-700 dark:text-slate-200">
                No locations match “{query.trim()}”
              </p>
              <p className="text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                Search covers location names, addresses and notes. Try a different word.
              </p>
              <button
                type="button"
                onClick={() => setQuery('')}
                className="rounded-full border border-slate-300 px-3.5 py-1.5 text-xs font-semibold text-slate-600 transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:text-slate-300 dark:hover:bg-slate-800"
              >
                Clear search
              </button>
            </div>
          ) : (
            <ul className="space-y-2.5">
              {visible.map((record) => {
                const manageable = canManageRecord ? canManageRecord(record) : true;
                return (
                <li
                  key={record.id}
                  className="rounded-2xl border border-slate-200/90 bg-white p-3.5 shadow-sm transition hover:border-blue-200 hover:shadow-lift dark:border-slate-700/70 dark:bg-slate-800/60 dark:hover:border-blue-900"
                >
                  <div className="flex items-start justify-between gap-2">
                    <h3 className="min-w-0 break-words text-sm font-bold leading-snug text-slate-900 dark:text-white">
                      {record.title}
                    </h3>
                    <span className="shrink-0 rounded-full bg-slate-100 px-2 py-0.5 text-[10px] font-semibold text-slate-500 dark:bg-slate-700/70 dark:text-slate-300">
                      {formatDisplayDateTime(record.createdAt)}
                    </span>
                  </div>
                  {showOwner && (record.ownerUsername || record.ownerDisplayName || record.userId) && (
                    <p className="mt-1.5 inline-flex max-w-full items-center gap-1 rounded-full bg-violet-50 px-2 py-0.5 text-[10px] font-semibold text-violet-700 ring-1 ring-violet-100 dark:bg-violet-950/50 dark:text-violet-300 dark:ring-violet-900">
                      <UserIcon className="h-3 w-3 shrink-0" />
                      <span className="truncate">
                        {record.ownerDisplayName
                          ? `${record.ownerDisplayName}${record.ownerUsername ? ` (@${record.ownerUsername})` : ''}`
                          : record.ownerUsername
                            ? `@${record.ownerUsername}`
                            : 'Another user'}
                      </span>
                    </p>
                  )}
                  <p className="mt-1 break-words text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                    {record.address || 'No address resolved for this point.'}
                  </p>
                  <p className="mt-1 font-mono text-[11px] font-medium text-slate-400 dark:text-slate-500">
                    {formatCoordinate(record.lat)}, {formatCoordinate(record.lng)}
                  </p>
                  {record.notes.trim() && (
                    <p className="mt-2 line-clamp-3 whitespace-pre-line break-words rounded-xl bg-slate-50 px-2.5 py-2 text-xs leading-relaxed text-slate-600 dark:bg-slate-900/60 dark:text-slate-300">
                      {record.notes}
                    </p>
                  )}
                  <div className="mt-3 flex items-center gap-1.5">
                    <button
                      type="button"
                      onClick={() => onReopen(record)}
                      aria-label={`Open ${record.title} on map`}
                      className="inline-flex flex-1 items-center justify-center gap-1.5 rounded-lg bg-blue-600 px-2.5 py-2 text-xs font-semibold text-white shadow-sm transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-1 dark:focus-visible:ring-offset-slate-900"
                      title="Show this location on the map"
                    >
                      <CrosshairIcon className="h-4 w-4" />
                      Open on map
                    </button>
                    {manageable ? (
                      <>
                        <button
                          type="button"
                          onClick={() => onEdit(record)}
                          aria-label={`Edit ${record.title}`}
                          title="Edit title, address and notes"
                          className="inline-flex h-8 w-8 items-center justify-center rounded-lg border border-slate-200 text-slate-500 transition hover:border-blue-200 hover:text-blue-600 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:text-slate-300 dark:hover:text-blue-400"
                        >
                          <PencilIcon className="h-4 w-4" />
                        </button>
                        <a
                          href={buildGoogleMapsUrl(record.lat, record.lng)}
                          target="_blank"
                          rel="noopener noreferrer"
                          aria-label={`Open ${record.title} in Google Maps`}
                          title="Open in Google Maps"
                          className="inline-flex h-8 w-8 items-center justify-center rounded-lg border border-slate-200 text-slate-500 transition hover:border-blue-200 hover:text-blue-600 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:text-slate-300 dark:hover:text-blue-400"
                        >
                          <ExternalLinkIcon className="h-4 w-4" />
                        </a>
                        <button
                          type="button"
                          onClick={() => onDelete(record)}
                          aria-label={`Delete ${record.title}`}
                          title="Delete this saved location"
                          className="inline-flex h-8 w-8 items-center justify-center rounded-lg border border-slate-200 text-slate-500 transition hover:border-rose-200 hover:text-rose-600 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 dark:border-slate-600 dark:text-slate-300 dark:hover:text-rose-400"
                        >
                          <TrashIcon className="h-4 w-4" />
                        </button>
                      </>
                    ) : (
                      <>
                        <a
                          href={buildGoogleMapsUrl(record.lat, record.lng)}
                          target="_blank"
                          rel="noopener noreferrer"
                          aria-label={`Open ${record.title} in Google Maps`}
                          title="Open in Google Maps"
                          className="inline-flex h-8 w-8 items-center justify-center rounded-lg border border-slate-200 text-slate-500 transition hover:border-blue-200 hover:text-blue-600 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:text-slate-300 dark:hover:text-blue-400"
                        >
                          <ExternalLinkIcon className="h-4 w-4" />
                        </a>
                        <span
                          className="inline-flex h-8 items-center rounded-lg border border-slate-200 px-2 text-[10px] font-semibold uppercase tracking-wide text-slate-400 dark:border-slate-600 dark:text-slate-500"
                          title="You can view this record, but only its owner or a Super Admin can edit or delete it."
                        >
                          View only
                        </span>
                      </>
                    )}
                  </div>
                  <p className="mt-2 flex items-center gap-1 text-[10px] text-slate-300 dark:text-slate-600">
                    <PinIcon className="h-3 w-3" />
                    <span className="truncate">ID {record.id}</span>
                  </p>
                </li>
                );
              })}
            </ul>
          )}
        </div>

        {hasRecords && !isLoading && (
          <div className="flex items-center gap-2 border-t border-slate-200/80 px-5 py-3 text-[11px] text-slate-400 dark:border-slate-700/60 dark:text-slate-500">
            <DownloadIcon className="h-3.5 w-3.5" />
            <span>
              Showing {visible.length} of {records.length} saved location{records.length === 1 ? '' : 's'} ·
              exports include every record.
            </span>
          </div>
        )}
      </aside>
    </>
  );
}
