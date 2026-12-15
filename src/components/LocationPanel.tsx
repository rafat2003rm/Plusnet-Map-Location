import { useEffect, useRef, useState } from 'react';
import { copyTextToClipboard } from '../lib/clipboard';
import {
  buildCopyText,
  buildGoogleMapsUrl,
  formatAccuracy,
  formatCoordinate,
} from '../lib/format';
import type { SaveLocationDraft } from '../lib/savedLocations';
import type { LocationHistoryEntry, SelectedLocation, SelectionSource } from '../types/location';
import { RefreshIcon } from './icons';
import { SaveLocationForm, type SaveLocationOutcome } from './SaveLocationForm';
import {
  AlertIcon,
  CheckIcon,
  CopyIcon,
  CrosshairIcon,
  DragIcon,
  ExternalLinkIcon,
  MouseClickIcon,
  PinIcon,
  SpinnerIcon,
  TrashIcon,
} from './icons';

interface LocationPanelProps {
  selected: SelectedLocation | null;
  /** True while "My Current Location" is waiting on the Geolocation API. */
  isLocating: boolean;
  history: LocationHistoryEntry[];
  onLocate: () => void;
  onSelectHistory: (entry: LocationHistoryEntry) => void;
  onClearHistory: () => void;
  /** Transient toast callbacks owned by App (copy feedback, errors). */
  notify: (message: string, kind: 'success' | 'error') => void;
  /**
   * Optional: persist the selected point as a saved-location note.
   * When omitted, the save form is hidden (keeps the panel usable standalone).
   */
  onSaveLocation?: (draft: SaveLocationDraft) => Promise<SaveLocationOutcome>;
  /** True while a save is being persisted. */
  isSavingLocation?: boolean;
}

const SOURCE_LABELS: Record<SelectionSource, string> = {
  click: 'Map click',
  drag: 'Marker drag',
  geolocation: 'Your location',
  history: 'Recent location',
  saved: 'Saved location',
};

/**
 * Floating location information card.
 *
 * Desktop: pinned to the right edge, vertically centred.
 * Mobile: bottom sheet spanning the width.
 *
 * Shows latitude/longitude (6+ decimal places), the reverse-geocoded full
 * address with loading skeletons, GPS accuracy when available, and the
 * Copy / Open in Google Maps / My Current Location actions.
 */
export function LocationPanel({
  selected,
  isLocating,
  history,
  onLocate,
  onSelectHistory,
  onClearHistory,
  notify,
  onSaveLocation,
  isSavingLocation = false,
}: LocationPanelProps) {
  const [copied, setCopied] = useState(false);
  const copiedTimerRef = useRef<number | null>(null);

  useEffect(() => {
    // Reset the "Copied" affordance whenever a new point is picked.
    setCopied(false);
  }, [selected?.updatedAt]);

  useEffect(
    () => () => {
      if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
    },
    [],
  );

  const handleCopy = async () => {
    if (!selected) return;
    const ok = await copyTextToClipboard(buildCopyText(selected.lat, selected.lng));
    if (ok) {
      setCopied(true);
      notify(`Copied coordinates: ${buildCopyText(selected.lat, selected.lng)}`, 'success');
      if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
      copiedTimerRef.current = window.setTimeout(() => setCopied(false), 2000);
    } else {
      notify('Copy failed — your browser blocked clipboard access. Select the coordinates and copy manually.', 'error');
    }
  };

  const isResolvingAddress = selected?.addressStatus === 'loading';

  return (
    <aside
      aria-label="Selected location details"
      className="pointer-events-auto absolute inset-x-3 bottom-3 z-20 sm:inset-x-auto sm:bottom-auto sm:right-4 sm:top-1/2 sm:w-[360px] sm:-translate-y-1/2"
    >
      <div className="animate-fade-up max-h-[52svh] overflow-y-auto rounded-3xl border border-slate-200/80 bg-white/90 shadow-panel backdrop-blur-xl dark:border-slate-700/70 dark:bg-slate-900/90 sm:max-h-[calc(100svh-8rem)]">
        <div className="p-5">
          {/* ── Header row ─────────────────────────────────────────────── */}
          <div className="flex items-start justify-between gap-3">
            <div>
              <h2 className="text-base font-bold tracking-tight text-slate-900 dark:text-white">
                {selected ? 'Selected location' : 'Find coordinates'}
              </h2>
              <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400" aria-live="polite">
                {selected
                  ? `via ${SOURCE_LABELS[selected.source].toLowerCase()}`
                  : 'Click anywhere on the map to begin'}
              </p>
            </div>
            {selected && (
              <span className="inline-flex shrink-0 items-center gap-1.5 rounded-full bg-blue-50 px-2.5 py-1 text-[11px] font-semibold text-blue-700 ring-1 ring-blue-100 dark:bg-blue-950/60 dark:text-blue-300 dark:ring-blue-900">
                <PinIcon className="h-3.5 w-3.5" />
                {SOURCE_LABELS[selected.source]}
              </span>
            )}
          </div>

          {/* ── Live GPS: refresh my current location ──────────────────── */}
          <button
            type="button"
            onClick={onLocate}
            disabled={isLocating}
            className="mt-4 flex w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-blue-600 to-cyan-600 px-4 py-3 text-sm font-semibold text-white shadow-md shadow-blue-600/30 transition hover:shadow-lift hover:brightness-110 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 disabled:cursor-wait disabled:opacity-70 dark:focus-visible:ring-offset-slate-900"
            aria-busy={isLocating}
            aria-label="Refresh My Current Location"
            title="Detect my current location again with GPS"
          >
            {isLocating ? (
              <SpinnerIcon className="h-5 w-5 animate-spin" />
            ) : (
              <RefreshIcon className="h-5 w-5" />
            )}
            {isLocating ? 'Locating you…' : 'Refresh My Location'}
          </button>
          <p className="mt-1.5 flex items-center justify-center gap-1.5 text-[11px] text-slate-400 dark:text-slate-500">
            <CrosshairIcon className="h-3.5 w-3.5" />
            Live GPS — accurate to{' '}
            {typeof selected?.accuracyMeters === 'number' && Number.isFinite(selected.accuracyMeters)
              ? formatAccuracy(selected.accuracyMeters)
              : 'your device fix'}
          </p>

          {selected ? (
            <>
              {/* ── Coordinates ────────────────────────────────────────── */}
              <dl className="mt-5 grid grid-cols-2 gap-3">
                <CoordinateField label="Latitude" value={formatCoordinate(selected.lat)} />
                <CoordinateField label="Longitude" value={formatCoordinate(selected.lng)} />
              </dl>
              {typeof selected.accuracyMeters === 'number' && Number.isFinite(selected.accuracyMeters) && (
                <p className="mt-2 text-xs text-slate-500 dark:text-slate-400">
                  GPS accuracy: <span className="font-semibold text-slate-700 dark:text-slate-200">{formatAccuracy(selected.accuracyMeters)}</span>
                </p>
              )}

              {/* ── Address ────────────────────────────────────────────── */}
              <div className="mt-4 rounded-2xl border border-slate-200/80 bg-slate-50/80 p-3.5 dark:border-slate-700/60 dark:bg-slate-800/50">
                <dt className="text-[11px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">
                  Address
                </dt>
                <AddressBody
                  selected={selected}
                  isResolving={isResolvingAddress}
                />
              </div>

              {/* ── Actions ────────────────────────────────────────────── */}
              <div className="mt-4 flex gap-2.5">
                <button
                  type="button"
                  onClick={handleCopy}
                  className={`inline-flex flex-1 items-center justify-center gap-2 rounded-xl px-4 py-2.5 text-sm font-semibold text-white shadow-md transition focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 dark:focus-visible:ring-offset-slate-900 ${
                    copied
                      ? 'bg-emerald-600 shadow-emerald-600/25 hover:bg-emerald-500'
                      : 'bg-blue-600 shadow-blue-600/25 hover:bg-blue-500 hover:shadow-lift'
                  }`}
                >
                  {copied ? <CheckIcon className="h-5 w-5" /> : <CopyIcon className="h-5 w-5" />}
                  {copied ? 'Copied!' : 'Copy Coordinates'}
                </button>
                <a
                  href={buildGoogleMapsUrl(selected.lat, selected.lng)}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex flex-1 items-center justify-center gap-2 rounded-xl border border-slate-300 bg-white px-4 py-2.5 text-sm font-semibold text-slate-800 shadow-sm transition hover:border-slate-400 hover:bg-slate-50 hover:shadow-lift focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:hover:bg-slate-700"
                >
                  <ExternalLinkIcon className="h-5 w-5" />
                  Open in Google Maps
                </a>
              </div>
              <p className="mt-3 text-center text-[11px] text-slate-400 dark:text-slate-500">
                Tip: drag the blue pin to fine-tune the point — coordinates update instantly.
              </p>

              {/* ── Save this location with notes ─────────────────────── */}
              {onSaveLocation && (
                <SaveLocationForm
                  key={`${selected.updatedAt}-${selected.lat}-${selected.lng}`}
                  selected={selected}
                  onSave={onSaveLocation}
                  isSaving={isSavingLocation}
                />
              )}
            </>
          ) : (
            <EmptyState />
          )}

          {/* ── Recent locations ─────────────────────────────────────── */}
          {history.length > 0 && (
            <div className="mt-5 border-t border-slate-200/80 pt-4 dark:border-slate-700/60">
              <div className="flex items-center justify-between">
                <h3 className="text-xs font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">
                  Recent locations
                </h3>
                <button
                  type="button"
                  onClick={onClearHistory}
                  className="inline-flex items-center gap-1 text-xs font-semibold text-slate-400 transition hover:text-rose-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400 rounded"
                  aria-label="Clear recent locations"
                >
                  <TrashIcon className="h-3.5 w-3.5" /> Clear
                </button>
              </div>
              <ul className="mt-2.5 space-y-1.5">
                {history.map((entry) => (
                  <li key={`${entry.pickedAt}-${entry.lat}-${entry.lng}`}>
                    <button
                      type="button"
                      onClick={() => onSelectHistory(entry)}
                      className="flex w-full items-center gap-2.5 rounded-xl px-2.5 py-2 text-left transition hover:bg-slate-100 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:hover:bg-slate-800"
                      title="Show this location on the map"
                    >
                      <PinIcon className="h-4 w-4 shrink-0 text-blue-500" />
                      <span className="min-w-0">
                        <span className="block truncate font-mono text-xs font-medium text-slate-700 dark:text-slate-200">
                          {formatCoordinate(entry.lat)}, {formatCoordinate(entry.lng)}
                        </span>
                        {entry.address && (
                          <span className="block truncate text-[11px] text-slate-400 dark:text-slate-500">
                            {entry.address}
                          </span>
                        )}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      </div>
    </aside>
  );
}

function CoordinateField({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-2xl border border-slate-200/80 bg-slate-50/80 px-3.5 py-3 dark:border-slate-700/60 dark:bg-slate-800/50">
      <dt className="text-[11px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">
        {label}
      </dt>
      <dd className="mt-1 select-all font-mono text-[15px] font-semibold tracking-tight text-slate-900 dark:text-white">
        {value}
      </dd>
    </div>
  );
}

function AddressBody({ selected, isResolving }: { selected: SelectedLocation; isResolving: boolean }) {
  if (isResolving) {
    return (
      <dd className="mt-1.5" role="status" aria-label="Looking up address">
        <span className="flex items-center gap-2 text-sm text-slate-500 dark:text-slate-300">
          <SpinnerIcon className="h-4 w-4 animate-spin text-blue-500" />
          Looking up address…
        </span>
        <span aria-hidden className="mt-2.5 block space-y-2">
          <span className="block h-3 overflow-hidden rounded bg-slate-200 dark:bg-slate-700">
            <span className="block h-full w-2/3 animate-shimmer bg-gradient-to-r from-transparent via-white/60 to-transparent dark:via-slate-500/30" />
          </span>
          <span className="block h-3 overflow-hidden rounded bg-slate-200 dark:bg-slate-700">
            <span className="block h-full w-1/2 animate-shimmer bg-gradient-to-r from-transparent via-white/60 to-transparent dark:via-slate-500/30" />
          </span>
        </span>
      </dd>
    );
  }

  if (selected.addressStatus === 'resolved' && selected.address) {
    return (
      <dd className="mt-1 text-sm font-medium leading-relaxed text-slate-800 animate-fade-in dark:text-slate-100">
        {selected.address}
      </dd>
    );
  }

  if (selected.addressStatus === 'no-results') {
    return (
      <dd className="mt-1 flex gap-2 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
        <AlertIcon className="mt-0.5 h-4 w-4 shrink-0 text-amber-500" />
        <span>No address found for this point (water or unmapped area). The coordinates above are exact.</span>
      </dd>
    );
  }

  if (selected.addressStatus === 'unavailable') {
    return (
      <dd className="mt-1 flex gap-2 text-sm leading-relaxed text-slate-600 dark:text-slate-300">
        <AlertIcon className="mt-0.5 h-4 w-4 shrink-0 text-amber-500" />
        <span>Address lookup unavailable right now. The coordinates above are exact — try “Open in Google Maps”.</span>
      </dd>
    );
  }

  return <dd className="mt-1 text-sm text-slate-500 dark:text-slate-400">Address will appear here.</dd>;
}

function EmptyState() {
  return (
    <div className="mt-5 space-y-2.5">
      <div className="flex items-start gap-3 rounded-2xl border border-dashed border-slate-300/90 p-3.5 dark:border-slate-600/80">
        <MouseClickIcon className="mt-0.5 h-5 w-5 shrink-0 text-blue-500" />
        <p className="text-sm leading-relaxed text-slate-600 dark:text-slate-300">
          <span className="font-semibold text-slate-800 dark:text-slate-100">Click anywhere on the map</span>{' '}
          to instantly reveal its exact latitude, longitude and full address.
        </p>
      </div>
      <div className="flex items-start gap-3 rounded-2xl border border-dashed border-slate-300/90 p-3.5 dark:border-slate-600/80">
        <DragIcon className="mt-0.5 h-5 w-5 shrink-0 text-blue-500" />
        <p className="text-sm leading-relaxed text-slate-600 dark:text-slate-300">
          Or drag the pin after clicking to fine-tune — coordinates, address, copy and map links
          update as you move.
        </p>
      </div>
      <div className="grid grid-cols-2 gap-3" aria-hidden>
        <div className="rounded-2xl border border-slate-200/80 bg-slate-50/80 px-3.5 py-3 dark:border-slate-700/60 dark:bg-slate-800/50">
          <p className="text-[11px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">Latitude</p>
          <p className="mt-1 font-mono text-[15px] font-semibold text-slate-300 dark:text-slate-600">—</p>
        </div>
        <div className="rounded-2xl border border-slate-200/80 bg-slate-50/80 px-3.5 py-3 dark:border-slate-700/60 dark:bg-slate-800/50">
          <p className="text-[11px] font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">Longitude</p>
          <p className="mt-1 font-mono text-[15px] font-semibold text-slate-300 dark:text-slate-600">—</p>
        </div>
      </div>
    </div>
  );
}
