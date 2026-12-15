import { useEffect, useState } from 'react';
import type { PublicUser } from '../../shared/auth';
import { BookmarkIcon, DownloadIcon, MapIcon, PinIcon, StarIcon } from '../components/icons';
import { listLocations } from '../features/locations/locationService';
import { formatDisplayDateTime } from '../lib/format';
import type { SavedLocation } from '../types/location';

interface HomePageProps {
  user: PublicUser;
  navigate: (to: string) => void;
}

function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return 'Unknown';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/** Mobile home: at-a-glance counts (computed locally), recent saves, quick actions. */
export function HomePage({ user, navigate }: HomePageProps) {
  const [records, setRecords] = useState<SavedLocation[] | null>(null);
  const [storageLabel, setStorageLabel] = useState('Unknown');
  const [isOnline, setIsOnline] = useState(() => (typeof navigator === 'undefined' ? true : navigator.onLine));

  useEffect(() => {
    let cancelled = false;
    void listLocations(user, 'mine').then((rows) => { if (!cancelled) setRecords(rows); }).catch(() => { if (!cancelled) setRecords([]); });
    const estimate = (navigator as Navigator & { storage?: StorageManager }).storage?.estimate?.();
    estimate?.then((est) => { if (!cancelled && est.usage !== undefined) setStorageLabel(formatBytes(est.usage)); }).catch(() => undefined);
    const on = () => setIsOnline(true);
    const off = () => setIsOnline(false);
    window.addEventListener('online', on);
    window.addEventListener('offline', off);
    return () => {
      cancelled = true;
      window.removeEventListener('online', on);
      window.removeEventListener('offline', off);
    };
  }, [user]);

  const favorites = (records ?? []).filter((r) => r.favorite).length;
  const recent = [...(records ?? [])].sort((a, b) => b.createdAt - a.createdAt).slice(0, 3);

  const quickActions = [
    { href: '/', label: 'Open map & capture GPS', icon: MapIcon },
    { href: '/saved', label: 'Saved locations', icon: BookmarkIcon },
    { href: '/notes', label: 'Notes & history', icon: PinIcon },
    { href: '/export', label: 'Export & backup', icon: DownloadIcon },
  ];

  return (
    <div className="space-y-6">
      <section className="grid grid-cols-3 gap-3" aria-label="Summary">
        {[
          { label: 'Saved locations', value: records === null ? '…' : String(records.length) },
          { label: 'Favourites', value: records === null ? '…' : String(favorites) },
          { label: 'Device storage used', value: storageLabel },
        ].map((stat) => (
          <div key={stat.label} className="rounded-2xl border border-slate-200/80 bg-white p-4 text-center shadow-sm dark:border-slate-800 dark:bg-slate-900">
            <p className="truncate text-xl font-bold sm:text-2xl">{stat.value}</p>
            <p className="mt-1 text-[11px] font-medium text-slate-500 dark:text-slate-400">{stat.label}</p>
          </div>
        ))}
      </section>

      <p role="status" className={`rounded-2xl border px-4 py-3 text-xs font-medium ${isOnline ? 'border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-900/60 dark:bg-emerald-950/30 dark:text-emerald-200' : 'border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-900/60 dark:bg-amber-950/30 dark:text-amber-200'}`}>
        {isOnline
          ? 'Online — map tiles and address lookup are available when you open the Map. All records stay on this device.'
          : 'You are offline. Login, GPS capture, saving, notes, search, PDF/CSV and backup all keep working. Map tiles need a connection.'}
      </p>

      <section aria-labelledby="quick-actions-heading">
        <h2 id="quick-actions-heading" className="mb-3 text-sm font-bold">Quick actions</h2>
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          {quickActions.map((action) => {
            const Icon = action.icon;
            return (
              <button key={action.href} type="button" onClick={() => navigate(action.href)} className="flex flex-col items-start gap-2 rounded-2xl border border-slate-200/80 bg-white p-4 text-left shadow-sm transition hover:border-blue-300 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 dark:border-slate-800 dark:bg-slate-900">
                <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-50 text-blue-600 dark:bg-blue-950/60 dark:text-blue-300"><Icon className="h-5 w-5" /></span>
                <span className="text-xs font-semibold leading-snug sm:text-sm">{action.label}</span>
              </button>
            );
          })}
        </div>
      </section>

      <section aria-labelledby="recent-heading" className="rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900">
        <div className="flex items-center justify-between">
          <h2 id="recent-heading" className="text-sm font-bold">Recently saved</h2>
          <button type="button" onClick={() => navigate('/saved')} className="text-xs font-semibold text-blue-600 hover:underline">View all</button>
        </div>
        {records === null ? (
          <p className="mt-4 text-xs text-slate-500" role="status">Loading…</p>
        ) : recent.length === 0 ? (
          <p className="mt-4 text-xs leading-relaxed text-slate-500 dark:text-slate-400">Nothing saved yet. Open the Map and save your first location — it works offline with GPS.</p>
        ) : (
          <ul className="mt-4 space-y-3">
            {recent.map((record) => (
              <li key={record.id} className="flex items-start gap-3">
                <span className="mt-0.5 text-amber-500">{record.favorite ? <StarIcon className="h-4 w-4" /> : <PinIcon className="h-4 w-4 text-slate-300" />}</span>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-semibold">{record.title}</p>
                  <p className="truncate text-xs text-slate-500 dark:text-slate-400">{record.address || 'No address'} · {formatDisplayDateTime(record.createdAt)}</p>
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}
