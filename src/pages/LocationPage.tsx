import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  canExportAll as userCanExportAll,
  canViewAllLocations,
  type PublicUser,
} from '../../shared/auth';
import { AccountMenu } from '../components/AccountMenu';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { EditLocationModal, type EditLocationPatch } from '../components/EditLocationModal';
import { Header } from '../components/Header';
import { LocationPanel } from '../components/LocationPanel';
import { MapView } from '../components/MapView';
import { SavedLocationsPanel } from '../components/SavedLocationsPanel';
import { SetupNotice } from '../components/SetupNotice';
import { Toasts, type Toast } from '../components/Toasts';
import { PinIcon, SpinnerIcon } from '../components/icons';
import { useLocalSavedLocations, type LocationScope } from '../hooks/useLocalSavedLocations';
import { saveRuntimeApiKey, useGoogleMaps } from '../hooks/useGoogleMaps';
import { useTheme } from '../hooks/useTheme';
import { buildCsvBlob } from '../lib/csvExport';
import { buildExportFilename, downloadBlob } from '../lib/download';
import { coordinateKey, formatCoordinatePair } from '../lib/format';
import { CurrentLocationError, getCurrentPosition } from '../lib/geolocation';
import { reverseGeocode } from '../lib/geocoding';
import { generateLocationsPdf } from '../lib/pdfExport';
import { sortSavedLocations, type SaveLocationDraft } from '../lib/savedLocations';
import type {
  GpsStatus,
  LocationHistoryEntry,
  MapFocusRequest,
  SavedLocation,
  SavedLocationSort,
  SelectedLocation,
  SelectionSource,
} from '../types/location';

const HISTORY_LIMIT = 6;

/** Recent-point history is scoped per account so shared browsers never leak it across users. */
function historyStorageKey(userId: string): string {
  return `ocl-recent-locations:${userId}`;
}

function loadHistory(userId: string): LocationHistoryEntry[] {
  try {
    const raw = window.localStorage.getItem(historyStorageKey(userId));
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter(
      (entry): entry is LocationHistoryEntry =>
        typeof entry === 'object' &&
        entry !== null &&
        typeof (entry as LocationHistoryEntry).lat === 'number' &&
        typeof (entry as LocationHistoryEntry).lng === 'number' &&
        typeof (entry as LocationHistoryEntry).pickedAt === 'number',
    );
  } catch {
    return [];
  }
}

function persistHistory(userId: string, history: LocationHistoryEntry[]): void {
  try {
    window.localStorage.setItem(historyStorageKey(userId), JSON.stringify(history));
  } catch {
    /* persistence is best-effort */
  }
}

interface LocationPageProps {
  user: PublicUser;
  path: string;
  navigate: (to: string) => void;
  onLogout: () => void;
}

/**
 * Authenticated map workspace.
 *
 * Flow: the user clicks anywhere on the full-screen Google Map (or drags
 * the marker, or taps "My Current Location") → coordinates update
 * instantly → the Geocoding API reverse-geocodes the point into a full
 * address in the background → Copy Coordinates / Open in Google Maps act
 * on the exact same point. Saved notes are persisted per account through the
 * authenticated API.
 */
export function LocationPage({ user, path, navigate, onLogout }: LocationPageProps) {
  const { toggleTheme, isDark } = useTheme();
  const { status: mapsStatus, google: googleNs, errorMessage } = useGoogleMaps();

  const [selected, setSelected] = useState<SelectedLocation | null>(null);
  const [focusRequest, setFocusRequest] = useState<MapFocusRequest | null>(null);
  const [isLocating, setIsLocating] = useState(false);
  const [history, setHistory] = useState<LocationHistoryEntry[]>(() => loadHistory(user.id));
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator === 'undefined' ? true : navigator.onLine,
  );

  useEffect(() => {
    const on = () => setIsOnline(true);
    const off = () => setIsOnline(false);
    window.addEventListener('online', on);
    window.addEventListener('offline', off);
    return () => {
      window.removeEventListener('online', on);
      window.removeEventListener('offline', off);
    };
  }, []);

  const [gpsStatus, setGpsStatus] = useState<GpsStatus>('idle');
  const [gpsAccuracyMeters, setGpsAccuracyMeters] = useState<number | undefined>(undefined);
  const [isSavedPanelOpen, setIsSavedPanelOpen] = useState<boolean>(
    () => typeof window !== 'undefined' && window.innerWidth >= 1280,
  );
  const [savedSort, setSavedSort] = useState<SavedLocationSort>('newest');
  const [editingRecord, setEditingRecord] = useState<SavedLocation | null>(null);
  const [deletingRecord, setDeletingRecord] = useState<SavedLocation | null>(null);
  const [isSavingLocation, setIsSavingLocation] = useState(false);
  const [isEditingSaving, setIsEditingSaving] = useState(false);
  const [isDeleting, setIsDeleting] = useState(false);
  const [isExportingPdf, setIsExportingPdf] = useState(false);
  const [isExportingCsv, setIsExportingCsv] = useState(false);

  const canViewAll = canViewAllLocations(user);
  const canExportAll = userCanExportAll(user);
  const [scope, setScope] = useState<LocationScope>('mine');
  const effectiveScope: LocationScope = canViewAll ? scope : 'mine';

  // If an administrator revokes cross-user visibility while this page is open,
  // fall back to the user's own records (the server would reject scope=all).
  useEffect(() => {
    if (!canViewAll && scope !== 'mine') setScope('mine');
  }, [canViewAll, scope]);

  const geocoderRef = useRef<google.maps.Geocoder | null>(null);
  const requestSeqRef = useRef(0);
  const toastSeqRef = useRef(0);
  const focusSeqRef = useRef(0);
  const autoLocateAttemptedRef = useRef(false);
  const locateRef = useRef<((options?: { auto?: boolean }) => Promise<void>) | null>(null);

  // Create the Geocoder once the Maps API (incl. geocoding library) is ready.
  useEffect(() => {
    if (googleNs && !geocoderRef.current) {
      geocoderRef.current = new googleNs.maps.Geocoder();
    }
  }, [googleNs]);

  const dismissToast = useCallback((id: number) => {
    setToasts((current) => current.filter((toast) => toast.id !== id));
  }, []);

  const notify = useCallback(
    (message: string, kind: 'success' | 'error') => {
      const id = ++toastSeqRef.current;
      setToasts((current) => [...current.slice(-2), { id, kind, message }]);
      window.setTimeout(() => dismissToast(id), 6000);
    },
    [dismissToast],
  );

  const {
    records: savedRecords,
    isLoading: isSavedLoading,
    loadError: savedLoadError,
    addLocation,
    updateLocation,
    deleteLocation,
    recordExport,
    canManage,
  } = useLocalSavedLocations({ notify, scope: effectiveScope, user });

  /** Records in the sidebar's current sort order — also the export order. */
  const sortedSavedRecords = useMemo(
    () => sortSavedLocations(savedRecords, savedSort),
    [savedRecords, savedSort],
  );

  const upsertHistory = useCallback(
    (entry: LocationHistoryEntry) => {
      setHistory((current) => {
        const key = coordinateKey(entry.lat, entry.lng);
        const rest = current.filter((item) => coordinateKey(item.lat, item.lng) !== key);
        const next = [entry, ...rest].slice(0, HISTORY_LIMIT);
        persistHistory(user.id, next);
        return next;
      });
    },
    [user.id],
  );

  const selectLocation = useCallback(
    (lat: number, lng: number, source: SelectionSource, accuracyMeters?: number) => {
      const requestId = ++requestSeqRef.current;
      const pickedAt = Date.now();

      setSelected({
        lat,
        lng,
        address: null,
        addressStatus: 'loading',
        source,
        accuracyMeters,
        updatedAt: pickedAt,
      });

      const geocoder = geocoderRef.current;
      if (!geocoder) {
        setSelected((current) =>
          current && current.updatedAt === pickedAt
            ? { ...current, addressStatus: 'unavailable' }
            : current,
        );
        return;
      }

      void (async () => {
        const outcome = await reverseGeocode(geocoder, lat, lng);
        // Ignore stale responses: a newer click/drag superseded this one.
        if (requestSeqRef.current !== requestId) return;

        if (outcome.status === 'ok') {
          setSelected((current) =>
            current && current.updatedAt === pickedAt
              ? { ...current, address: outcome.address, addressStatus: 'resolved' }
              : current,
          );
          upsertHistory({ lat, lng, address: outcome.address, source, pickedAt });
        } else if (outcome.status === 'no-results') {
          setSelected((current) =>
            current && current.updatedAt === pickedAt
              ? { ...current, addressStatus: 'no-results' }
              : current,
          );
          upsertHistory({ lat, lng, address: null, source, pickedAt });
        } else {
          setSelected((current) =>
            current && current.updatedAt === pickedAt
              ? { ...current, addressStatus: 'unavailable' }
              : current,
          );
          upsertHistory({ lat, lng, address: null, source, pickedAt });
          notify(outcome.message, 'error');
        }
      })();
    },
    [notify, upsertHistory],
  );

  const handlePick = useCallback(
    (lat: number, lng: number, source: SelectionSource) => {
      selectLocation(lat, lng, source);
    },
    [selectLocation],
  );

  const handleLocate = useCallback(
    async (options: { auto?: boolean } = {}) => {
      if (isLocating) return;
      setIsLocating(true);
      setGpsStatus('locating');
      try {
        const position = await getCurrentPosition();
        setGpsStatus('ready');
        setGpsAccuracyMeters(position.accuracyMeters);
        setFocusRequest({
          lat: position.lat,
          lng: position.lng,
          nonce: ++focusSeqRef.current,
          zoom: 16,
        });
        selectLocation(position.lat, position.lng, 'geolocation', position.accuracyMeters);
        if (!options.auto) {
          notify(`Your location: ${formatCoordinatePair(position.lat, position.lng)}`, 'success');
        }
      } catch (error) {
        setGpsStatus('error');
        const message =
          error instanceof CurrentLocationError
            ? error.message
            : 'Could not determine your current location. Please try again.';
        notify(message, 'error');
      } finally {
        setIsLocating(false);
      }
    },
    [isLocating, notify, selectLocation],
  );
  locateRef.current = handleLocate;

  // Automatic one-time live-GPS detection once the map is ready.
  useEffect(() => {
    if (mapsStatus !== 'ready' || autoLocateAttemptedRef.current) return;
    autoLocateAttemptedRef.current = true;
    void locateRef.current?.({ auto: true });
  }, [mapsStatus]);

  // Reopen a record handed over from the Saved/Notes pages (sessionStorage).
  useEffect(() => {
    if (mapsStatus !== 'ready') return;
    let raw: string | null = null;
    try {
      raw = window.sessionStorage.getItem('ocl-pending-focus');
      if (raw) window.sessionStorage.removeItem('ocl-pending-focus');
    } catch {
      return;
    }
    if (!raw) return;
    try {
      const parsed = JSON.parse(raw) as { lat?: unknown; lng?: unknown };
      if (typeof parsed.lat === 'number' && typeof parsed.lng === 'number') {
        setFocusRequest({ lat: parsed.lat, lng: parsed.lng, nonce: ++focusSeqRef.current, zoom: 15 });
        selectLocation(parsed.lat, parsed.lng, 'saved');
      }
    } catch {
      /* malformed handover — ignore */
    }
  }, [mapsStatus, selectLocation]);

  const handleSelectHistory = useCallback(
    (entry: LocationHistoryEntry) => {
      setFocusRequest({
        lat: entry.lat,
        lng: entry.lng,
        nonce: ++focusSeqRef.current,
        zoom: 15,
      });
      selectLocation(entry.lat, entry.lng, 'history');
    },
    [selectLocation],
  );

  const handleClearHistory = useCallback(() => {
    setHistory([]);
    persistHistory(user.id, []);
  }, [user.id]);

  /** Save the currently selected point as a note belonging to the signed-in user. */
  const handleSaveLocation = useCallback(
    async (draft: SaveLocationDraft) => {
      if (!selected) {
        return { ok: false, message: 'Click the map or refresh your location first.' };
      }
      setIsSavingLocation(true);
      try {
        const result = await addLocation({
          title: draft.title,
          lat: selected.lat,
          lng: selected.lng,
          address: selected.addressStatus === 'resolved' && selected.address ? selected.address : '',
          notes: draft.notes,
          accuracyMeters: selected.accuracyMeters,
          source: selected.source,
        });
        return result.ok ? { ok: true } : { ok: false, message: result.message };
      } finally {
        setIsSavingLocation(false);
      }
    },
    [addLocation, selected],
  );

  const handleEditSave = useCallback(
    async (id: string, patch: EditLocationPatch) => {
      const target = savedRecords.find((record) => record.id === id);
      if (!target || !canManage(target)) {
        return { ok: false, message: 'You are not authorized to edit this location.' };
      }
      setIsEditingSaving(true);
      try {
        const result = await updateLocation(id, patch);
        return result.ok ? { ok: true } : { ok: false, message: result.message };
      } finally {
        setIsEditingSaving(false);
      }
    },
    [canManage, savedRecords, updateLocation],
  );

  const handleConfirmDelete = useCallback(async () => {
    if (!deletingRecord) return;
    if (!canManage(deletingRecord)) {
      notify('You are not authorized to delete this location.', 'error');
      setDeletingRecord(null);
      return;
    }
    setIsDeleting(true);
    try {
      const deleted = await deleteLocation(deletingRecord.id);
      if (deleted) setDeletingRecord(null);
    } finally {
      setIsDeleting(false);
    }
  }, [canManage, deleteLocation, deletingRecord, notify]);

  /** Reopen a saved record on the map (centres it and re-selects the point). */
  const handleReopenRecord = useCallback(
    (record: SavedLocation) => {
      if (mapsStatus !== 'ready') {
        notify(
          'The map is not available (Google Maps API key missing or failed to load). Configure the key to reopen saved locations on the map.',
          'error',
        );
        return;
      }
      setFocusRequest({
        lat: record.lat,
        lng: record.lng,
        nonce: ++focusSeqRef.current,
        zoom: 15,
      });
      selectLocation(record.lat, record.lng, 'saved', record.accuracyMeters);
      if (typeof window !== 'undefined' && window.innerWidth < 640) {
        setIsSavedPanelOpen(false);
      }
    },
    [mapsStatus, notify, selectLocation],
  );

  const exportBlockedMessage =
    effectiveScope === 'all' && !canExportAll
      ? 'Your account can view all users’ locations but cannot export other users’ data.'
      : null;

  const handleDownloadCsv = useCallback(async () => {
    if (exportBlockedMessage) {
      notify(exportBlockedMessage, 'error');
      return;
    }
    if (savedRecords.length === 0) {
      notify('Save at least one location first, then export it as CSV.', 'error');
      return;
    }
    setIsExportingCsv(true);
    try {
      const authorized = await recordExport('csv', sortedSavedRecords.length, effectiveScope);
      if (!authorized) return;
      downloadBlob(buildCsvBlob(sortedSavedRecords), buildExportFilename('csv'));
      notify(`Downloaded ${sortedSavedRecords.length} saved location(s) as CSV.`, 'success');
    } catch {
      notify('CSV generation failed. Please try again.', 'error');
    } finally {
      setIsExportingCsv(false);
    }
  }, [
    effectiveScope,
    exportBlockedMessage,
    notify,
    recordExport,
    savedRecords.length,
    sortedSavedRecords,
  ]);

  const handleDownloadPdf = useCallback(async () => {
    if (exportBlockedMessage) {
      notify(exportBlockedMessage, 'error');
      return;
    }
    if (savedRecords.length === 0) {
      notify('Save at least one location first, then export it as PDF.', 'error');
      return;
    }
    setIsExportingPdf(true);
    try {
      const authorized = await recordExport('pdf', sortedSavedRecords.length, effectiveScope);
      if (!authorized) return;
      const { blob, fontEmbedded } = await generateLocationsPdf(sortedSavedRecords);
      downloadBlob(blob, buildExportFilename('pdf'));
      notify(`Downloaded ${sortedSavedRecords.length} saved location(s) as PDF.`, 'success');
      const hasBengali = sortedSavedRecords.some((record) =>
        /[\u0980-\u09FF]/.test(`${record.title} ${record.address} ${record.notes}`),
      );
      if (hasBengali && !fontEmbedded) {
        notify(
          'The Bengali font could not be embedded in this PDF, so Bengali text may not render correctly. The CSV export always preserves Bengali text.',
          'error',
        );
      }
    } catch (error) {
      const detail = error instanceof Error && error.message ? ` (${error.message})` : '';
      notify(`PDF generation failed${detail}. Please try again.`, 'error');
    } finally {
      setIsExportingPdf(false);
    }
  }, [effectiveScope, exportBlockedMessage, notify, recordExport, savedRecords.length, sortedSavedRecords]);

  const handleSaveRuntimeKey = useCallback((key: string) => {
    saveRuntimeApiKey(key);
    // Reload so the (module-cached) loader picks up the session key.
    window.location.reload();
  }, []);

  const isResolvingAddress = selected?.addressStatus === 'loading';
  const showBusyBar = mapsStatus === 'ready' && (isLocating || isResolvingAddress);

  const panelSubtitle =
    effectiveScope === 'all'
      ? 'All users’ location notes — records you do not own are read-only.'
      : 'Your private location notes, stored only on this device.';

  return (
    <div className="relative h-dvh w-full overflow-hidden bg-slate-100 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      {/* ── Map / loading / setup states ─────────────────────────────── */}
      {mapsStatus === 'ready' && googleNs ? (
        <MapView
          googleNs={googleNs}
          selected={selected}
          focusRequest={focusRequest}
          isDark={isDark}
          onPick={handlePick}
        />
      ) : mapsStatus === 'loading' ? (
        <MapLoadingState />
      ) : (
        <SetupNotice
          mode={mapsStatus === 'error' ? 'error' : 'missing-key'}
          errorMessage={errorMessage}
          onSaveRuntimeKey={handleSaveRuntimeKey}
        />
      )}

      {!isOnline && (
        <div
          role="status"
          className="absolute left-1/2 top-16 z-40 -translate-x-1/2 rounded-full bg-slate-900/90 px-4 py-1.5 text-xs font-semibold text-white shadow-lift dark:bg-amber-500 dark:text-slate-950"
        >
          Offline — GPS, saving, notes &amp; exports still work. Map tiles need a connection.
        </div>
      )}

      {/* Thin busy bar while geolocating / reverse-geocoding. */}
      {showBusyBar && (
        <div
          className="absolute inset-x-0 top-0 z-30 h-1 overflow-hidden bg-blue-600/20"
          role="progressbar"
          aria-label={isLocating ? 'Locating you' : 'Looking up address'}
        >
          <div className="h-full w-2/5 animate-map-loading rounded-r-full bg-blue-600" />
        </div>
      )}

      <Header
        isDark={isDark}
        onToggleTheme={toggleTheme}
        mapStatus={mapsStatus === 'ready' ? 'ready' : mapsStatus === 'loading' ? 'loading' : 'setup'}
        gpsStatus={gpsStatus}
        gpsAccuracyMeters={gpsAccuracyMeters}
        savedCount={savedRecords.length}
        savedPanelOpen={isSavedPanelOpen}
        onToggleSavedPanel={() => setIsSavedPanelOpen((open) => !open)}
        onDownloadPdf={() => void handleDownloadPdf()}
        onDownloadCsv={() => void handleDownloadCsv()}
        isExportingPdf={isExportingPdf}
        isExportingCsv={isExportingCsv}
        accountSlot={
          <AccountMenu
            user={user}
            path={path}
            onNavigate={navigate}
            onLogout={onLogout}
            compact
          />
        }
      />

      {/* Desktop hint chip (mobile panel already explains the gesture). */}
      {mapsStatus === 'ready' && (
        <div className="pointer-events-none absolute bottom-4 left-4 z-10 hidden items-center gap-2 rounded-full border border-slate-200/70 bg-white/85 px-3.5 py-2 text-xs font-medium text-slate-600 shadow-lift backdrop-blur-xl dark:border-slate-700/60 dark:bg-slate-900/85 dark:text-slate-300 lg:flex">
          <PinIcon className="h-4 w-4 text-blue-500" />
          <span>
            <strong className="font-semibold">Click</strong> anywhere for coordinates · scroll to zoom ·
            drag the pin to adjust
          </span>
        </div>
      )}

      {mapsStatus === 'ready' && (
        <LocationPanel
          selected={selected}
          isLocating={isLocating}
          history={history}
          onLocate={() => void handleLocate()}
          onSelectHistory={handleSelectHistory}
          onClearHistory={handleClearHistory}
          notify={notify}
          onSaveLocation={handleSaveLocation}
          isSavingLocation={isSavingLocation}
        />
      )}

      {/* Saved-location notes sidebar — available even before a map key is
          configured, so notes and exports survive a setup detour. */}
      <SavedLocationsPanel
        open={isSavedPanelOpen}
        records={savedRecords}
        isLoading={isSavedLoading}
        loadError={savedLoadError}
        sort={savedSort}
        onSortChange={setSavedSort}
        onClose={() => setIsSavedPanelOpen(false)}
        onReopen={handleReopenRecord}
        onEdit={setEditingRecord}
        onDelete={setDeletingRecord}
        onDownloadPdf={() => void handleDownloadPdf()}
        onDownloadCsv={() => void handleDownloadCsv()}
        isExportingPdf={isExportingPdf}
        isExportingCsv={isExportingCsv}
        scope={effectiveScope}
        onScopeChange={canViewAll ? setScope : undefined}
        subtitle={panelSubtitle}
        showOwner={effectiveScope === 'all'}
        canManageRecord={canManage}
        exportBlockedMessage={exportBlockedMessage}
      />

      {editingRecord && (
        <EditLocationModal
          key={`${editingRecord.id}-${editingRecord.updatedAt}`}
          record={editingRecord}
          onClose={() => setEditingRecord(null)}
          onSave={handleEditSave}
          isSaving={isEditingSaving}
        />
      )}

      <ConfirmDialog
        open={deletingRecord !== null}
        title="Delete saved location?"
        message={
          deletingRecord
            ? `“${deletingRecord.title}” (${formatCoordinatePair(deletingRecord.lat, deletingRecord.lng)}) will be permanently deleted from ${
                canManage(deletingRecord) && deletingRecord.userId !== user.id
                  ? `${deletingRecord.ownerUsername ? `@${deletingRecord.ownerUsername}’s` : 'this user’s'} location notes`
                  : 'your location notes'
              }. This cannot be undone.`
            : ''
        }
        confirmLabel="Delete"
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => !isDeleting && setDeletingRecord(null)}
        isBusy={isDeleting}
      />

      <Toasts toasts={toasts} onDismiss={dismissToast} />
    </div>
  );
}

/** Full-screen loading placeholder shown while the Maps script downloads. */
function MapLoadingState() {
  return (
    <div className="absolute inset-0 flex flex-col items-center justify-center gap-4 bg-slate-100 dark:bg-slate-950" role="status" aria-label="Loading Google Maps">
      <div
        aria-hidden
        className="absolute inset-0 opacity-40 dark:opacity-25"
        style={{
          backgroundImage:
            'linear-gradient(rgba(100,116,139,0.18) 1px, transparent 1px), linear-gradient(90deg, rgba(100,116,139,0.18) 1px, transparent 1px)',
          backgroundSize: '56px 56px',
        }}
      />
      <SpinnerIcon className="relative h-10 w-10 animate-spin text-blue-600 dark:text-blue-400" />
      <p className="relative text-sm font-semibold text-slate-600 dark:text-slate-300">
        Loading Google Maps…
      </p>
    </div>
  );
}
