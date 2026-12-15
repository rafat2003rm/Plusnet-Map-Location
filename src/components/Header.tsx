import type { ReactNode } from 'react';
import { formatAccuracy } from '../lib/format';
import type { GpsStatus } from '../types/location';
import {
  BookmarkIcon,
  FileCsvIcon,
  FilePdfIcon,
  MoonIcon,
  PinIcon,
  SpinnerIcon,
  SunIcon,
} from './icons';

interface HeaderProps {
  isDark: boolean;
  onToggleTheme: () => void;
  /** Small status pill: map loading / ready / setup needed. */
  mapStatus: 'loading' | 'ready' | 'setup';
  /** Live GPS status pill. */
  gpsStatus?: GpsStatus;
  /** Last GPS accuracy radius in metres (when gpsStatus is 'ready'). */
  gpsAccuracyMeters?: number;
  /** Total saved-location count, shown on the Saved button badge. */
  savedCount?: number;
  /** Saved-locations sidebar open state. */
  savedPanelOpen?: boolean;
  onToggleSavedPanel?: () => void;
  onDownloadPdf?: () => void;
  onDownloadCsv?: () => void;
  isExportingPdf?: boolean;
  isExportingCsv?: boolean;
  /** Optional account menu rendered at the far right (authenticated app). */
  accountSlot?: ReactNode;
}

const GPS_LABELS: Record<GpsStatus, string> = {
  idle: 'GPS idle',
  locating: 'GPS locating…',
  ready: 'GPS ready',
  error: 'GPS unavailable',
};

const pillClass =
  'hidden items-center gap-2 rounded-full border border-slate-200/70 bg-white/85 px-3 py-2 text-xs font-semibold text-slate-600 shadow-lift backdrop-blur-xl dark:border-slate-700/60 dark:bg-slate-900/85 dark:text-slate-300 md:flex';

const actionButtonClass =
  'relative inline-flex h-10 min-w-10 shrink-0 items-center justify-center gap-1.5 rounded-full border border-slate-200/70 bg-white/85 px-2.5 text-xs font-semibold text-slate-700 shadow-lift backdrop-blur-xl transition hover:bg-white focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:cursor-not-allowed disabled:opacity-50 dark:border-slate-700/60 dark:bg-slate-900/85 dark:text-slate-200 dark:hover:bg-slate-900 sm:px-3';

/**
 * Top app bar: brand on the left; map status, GPS status, saved-locations
 * toggle, PDF/CSV export and theme toggle on the right. New actions are
 * optional props so the bar degrades to the original layout standalone.
 */
export function Header({
  isDark,
  onToggleTheme,
  mapStatus,
  gpsStatus = 'idle',
  gpsAccuracyMeters,
  savedCount = 0,
  savedPanelOpen = false,
  onToggleSavedPanel,
  onDownloadPdf,
  onDownloadCsv,
  isExportingPdf = false,
  isExportingCsv = false,
  accountSlot,
}: HeaderProps) {
  return (
    <header className="pointer-events-none absolute inset-x-0 top-0 z-20 flex items-start justify-between gap-2 p-2.5 sm:gap-3 sm:p-4">
      <div className="pointer-events-auto flex min-w-0 shrink items-center gap-2.5 rounded-2xl border border-slate-200/70 bg-white/85 p-2 shadow-lift backdrop-blur-xl dark:border-slate-700/60 dark:bg-slate-900/85 sm:gap-3 sm:py-2 sm:pl-2.5 sm:pr-4">
        <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-blue-600 to-cyan-500 text-white shadow-md shadow-blue-600/30">
          <PinIcon className="h-6 w-6" />
        </span>
        <span className="hidden min-w-0 leading-tight sm:block">
          <span className="block whitespace-nowrap text-[15px] font-bold tracking-tight text-slate-900 dark:text-white sm:text-base">
            OneClick Location Finder
          </span>
          <span className="hidden text-xs font-medium text-slate-500 dark:text-slate-400 lg:block">
            GPS coordinates, saved notes &amp; PDF/CSV export
          </span>
        </span>
      </div>

      <div className="pointer-events-auto flex flex-nowrap items-center justify-end gap-1.5 sm:gap-2">
        {/* GPS status */}
        <span className={pillClass} role="status" aria-label={`GPS status: ${GPS_LABELS[gpsStatus]}`}>
          <span
            className={
              gpsStatus === 'ready'
                ? 'h-2 w-2 rounded-full bg-emerald-500'
                : gpsStatus === 'locating'
                  ? 'h-2 w-2 animate-pulse rounded-full bg-amber-500'
                  : gpsStatus === 'error'
                    ? 'h-2 w-2 rounded-full bg-rose-500'
                    : 'h-2 w-2 rounded-full bg-slate-400'
            }
          />
          {GPS_LABELS[gpsStatus]}
          {gpsStatus === 'ready' &&
            typeof gpsAccuracyMeters === 'number' &&
            Number.isFinite(gpsAccuracyMeters) && (
              <span className="font-medium text-slate-400 dark:text-slate-500">
                {formatAccuracy(gpsAccuracyMeters)}
              </span>
            )}
        </span>

        {/* Map status */}
        <span className={pillClass} role="status">
          <span
            className={
              mapStatus === 'ready'
                ? 'h-2 w-2 rounded-full bg-emerald-500'
                : mapStatus === 'loading'
                  ? 'h-2 w-2 animate-pulse rounded-full bg-amber-500'
                  : 'h-2 w-2 rounded-full bg-rose-500'
            }
          />
          {mapStatus === 'ready' ? 'Map ready' : mapStatus === 'loading' ? 'Loading map…' : 'Setup needed'}
        </span>

        {/* Saved locations toggle with count badge */}
        {onToggleSavedPanel && (
          <button
            type="button"
            onClick={onToggleSavedPanel}
            aria-pressed={savedPanelOpen}
            aria-label={`Saved locations (${savedCount}) — toggle panel`}
            title="Saved locations & notes"
            className={`${actionButtonClass} ${savedPanelOpen ? '!border-blue-600 !bg-blue-600 !text-white shadow-blue-600/30' : ''}`}
          >
            <BookmarkIcon className="h-[18px] w-[18px]" />
            <span className="hidden lg:inline">Saved</span>
            <span
              className={`inline-flex min-w-5 items-center justify-center rounded-full px-1.5 py-0.5 text-[10px] font-bold ${
                savedPanelOpen ? 'bg-white/25 text-white' : 'bg-blue-600 text-white'
              }`}
            >
              {savedCount}
            </span>
          </button>
        )}

        {/* PDF export */}
        {onDownloadPdf && (
          <button
            type="button"
            onClick={onDownloadPdf}
            disabled={savedCount === 0 || isExportingPdf}
            aria-busy={isExportingPdf}
            title={savedCount === 0 ? 'Save a location first, then export' : 'Download all saved locations as PDF'}
            aria-label="Download all saved locations as PDF"
            className={`${actionButtonClass} !border-rose-600/30 hover:!bg-rose-50 dark:hover:!bg-rose-950/40`}
          >
            {isExportingPdf ? <SpinnerIcon className="h-[18px] w-[18px] animate-spin" /> : <FilePdfIcon className="h-[18px] w-[18px]" />}
            <span className="hidden xl:inline">PDF</span>
          </button>
        )}

        {/* CSV export */}
        {onDownloadCsv && (
          <button
            type="button"
            onClick={onDownloadCsv}
            disabled={savedCount === 0 || isExportingCsv}
            aria-busy={isExportingCsv}
            title={savedCount === 0 ? 'Save a location first, then export' : 'Download all saved locations as CSV'}
            aria-label="Download all saved locations as CSV"
            className={`${actionButtonClass} !border-emerald-600/30 hover:!bg-emerald-50 dark:hover:!bg-emerald-950/40`}
          >
            {isExportingCsv ? <SpinnerIcon className="h-[18px] w-[18px] animate-spin" /> : <FileCsvIcon className="h-[18px] w-[18px]" />}
            <span className="hidden xl:inline">CSV</span>
          </button>
        )}

        {/* Theme toggle */}
        <button
          type="button"
          onClick={onToggleTheme}
          aria-label={isDark ? 'Switch to light theme' : 'Switch to dark theme'}
          aria-pressed={isDark}
          title={isDark ? 'Switch to light theme' : 'Switch to dark theme'}
          className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full border border-slate-200/70 bg-white/85 text-slate-700 shadow-lift backdrop-blur-xl transition hover:scale-105 hover:bg-white focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-700/60 dark:bg-slate-900/85 dark:text-amber-300 dark:hover:bg-slate-900"
        >
          {isDark ? <SunIcon className="h-5 w-5" /> : <MoonIcon className="h-5 w-5" />}
        </button>

        {/* Account menu */}
        {accountSlot}
      </div>
    </header>
  );
}
