import { useMemo, useState, type ChangeEvent } from 'react';
import { canExportAll, canViewAllLocations, type PublicUser } from '../../shared/auth';
import { AlertIcon, DownloadIcon, FileCsvIcon, FilePdfIcon, LockIcon, ShieldIcon, SpinnerIcon } from '../components/icons';
import { buildCsvBlob } from '../lib/csvExport';
import { buildExportFilename, downloadBlob } from '../lib/download';
import { generateLocationsPdf } from '../lib/pdfExport';
import { sortSavedLocations } from '../lib/savedLocations';
import { listLocations, recordExportAudit, type LocationScope } from '../features/locations/locationService';
import {
  buildBackup,
  importBackup,
  parseBackup,
  previewBackup,
  type BackupData,
  type BackupPreview,
} from '../features/backup/backupService';

interface ExportBackupPageProps { user: PublicUser }

const cardClass = 'rounded-2xl border border-slate-200/80 bg-white p-5 shadow-sm dark:border-slate-800 dark:bg-slate-900';
const btnPrimary = 'inline-flex items-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-sm transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60';
const btnSecondary = 'inline-flex items-center gap-2 rounded-xl border border-slate-200 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200';
const inputClass = 'mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white';

/**
 * Export & Backup centre: everything runs locally — PDF/CSV generation and
 * encrypted backup/restore never leave the device (except the file the user
 * explicitly downloads). Restore always shows a validated preview first and
 * merges by default, so existing data is never silently replaced.
 */
export function ExportBackupPage({ user }: ExportBackupPageProps) {
  const canViewAll = canViewAllLocations(user);
  const canExport = canExportAll(user);
  const isSuperAdmin = user.role === 'SUPER_ADMIN';

  const [scope, setScope] = useState<LocationScope>('mine');
  const effectiveScope: LocationScope = canViewAll ? scope : 'mine';
  const [isExporting, setIsExporting] = useState<'pdf' | 'csv' | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  // Backup creation
  const [backupPassword, setBackupPassword] = useState('');
  const [includeUsers, setIncludeUsers] = useState(false);
  const [isBackingUp, setIsBackingUp] = useState(false);

  // Restore
  const [restorePassword, setRestorePassword] = useState('');
  const [pendingData, setPendingData] = useState<BackupData | null>(null);
  const [pendingPreview, setPendingPreview] = useState<BackupPreview | null>(null);
  const [importMode, setImportMode] = useState<'skip-duplicates' | 'regenerate-ids'>('skip-duplicates');
  const [isImporting, setIsImporting] = useState(false);

  const clearNotices = () => { setMessage(null); setError(null); };

  const exportBlocked = effectiveScope === 'all' && !canExport
    ? 'Your account can view all users’ locations but cannot export other users’ data.'
    : null;

  const handleExport = async (format: 'pdf' | 'csv') => {
    clearNotices();
    if (exportBlocked) { setError(exportBlocked); return; }
    setIsExporting(format);
    try {
      const records = sortSavedLocations(await listLocations(user, effectiveScope), 'newest');
      if (records.length === 0) throw new Error('Save at least one location first, then export it.');
      await recordExportAudit(user, format, records.length, effectiveScope);
      if (format === 'csv') {
        downloadBlob(buildCsvBlob(records), buildExportFilename('csv'));
      } else {
        const { blob, fontEmbedded } = await generateLocationsPdf(records);
        downloadBlob(blob, buildExportFilename('pdf'));
        if (!fontEmbedded) setError('The Bengali font could not be embedded in this PDF, so Bengali text may not render correctly. The CSV export always preserves Bengali text.');
      }
      setMessage(`Downloaded ${records.length} saved location(s) as ${format.toUpperCase()}.`);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : 'The export failed.');
    } finally {
      setIsExporting(null);
    }
  };

  const handleCreateBackup = async () => {
    clearNotices();
    setIsBackingUp(true);
    try {
      const file = await buildBackup(user, {
        scope: effectiveScope,
        includeUsers: includeUsers && (effectiveScope === 'mine' || isSuperAdmin),
        password: backupPassword || undefined,
      });
      const stamp = new Date(file.exportedAt).toISOString().replace(/[:.]/g, '-').slice(0, 19);
      downloadBlob(new Blob([JSON.stringify(file, null, 2)], { type: 'application/json' }), `oneclick-backup-${stamp}.json`);
      setMessage('Backup file downloaded. Store it safely — anyone with this file (and its password, if encrypted) can restore your data.');
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : 'The backup could not be created.');
    } finally {
      setIsBackingUp(false);
    }
  };

  const handleRestoreFile = async (event: ChangeEvent<HTMLInputElement>) => {
    clearNotices();
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    try {
      const text = await file.text();
      const parsed = await parseBackup(text, restorePassword || undefined);
      setPendingData(parsed.data);
      setPendingPreview(await previewBackup(parsed.data, parsed.file));
    } catch (caught) {
      setPendingData(null); setPendingPreview(null);
      setError(caught instanceof Error ? caught.message : 'This backup file could not be read.');
    }
  };

  const handleImport = async () => {
    if (!pendingData) return;
    clearNotices();
    setIsImporting(true);
    try {
      const result = await importBackup(user, pendingData, importMode);
      setMessage(`Restore complete: ${result.locationsImported} location(s) imported (${result.locationsSkipped} skipped), ${result.usersImported} user(s) imported (${result.usersSkipped} skipped). Existing data was not overwritten.`);
      setPendingData(null); setPendingPreview(null); setRestorePassword('');
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : 'The restore failed.');
    } finally {
      setIsImporting(false);
    }
  };

  const scopeControl = canViewAll ? (
    <div className="flex gap-1.5" role="group" aria-label="Export scope">
      <button type="button" onClick={() => setScope('mine')} aria-pressed={effectiveScope === 'mine'} className={`rounded-full px-3 py-1.5 text-xs font-semibold ${effectiveScope === 'mine' ? 'bg-blue-600 text-white' : 'bg-slate-100 dark:bg-slate-800'}`}>My records</button>
      <button type="button" onClick={() => setScope('all')} aria-pressed={effectiveScope === 'all'} className={`rounded-full px-3 py-1.5 text-xs font-semibold ${effectiveScope === 'all' ? 'bg-blue-600 text-white' : 'bg-slate-100 dark:bg-slate-800'}`}>All users</button>
    </div>
  ) : null;

  const hint = useMemo(
    () => exportBlocked ?? 'Generated entirely on this device. Nothing is uploaded.',
    [exportBlocked],
  );

  return (
    <div className="space-y-6">
      {error && (
        <p role="alert" className="flex items-start gap-2 rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-700 dark:border-rose-900/60 dark:bg-rose-950/30 dark:text-rose-300"><AlertIcon className="mt-0.5 h-4 w-4 shrink-0" /> <span>{error}</span></p>
      )}
      {message && (
        <p role="status" className="rounded-2xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-xs font-medium text-emerald-800 dark:border-emerald-900/60 dark:bg-emerald-950/30 dark:text-emerald-200">{message}</p>
      )}

      <section className={cardClass} aria-labelledby="export-heading">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 id="export-heading" className="text-base font-bold">Export locations</h2>
            <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">{hint}</p>
          </div>
          {scopeControl}
        </div>
        <div className="mt-4 flex flex-wrap gap-3">
          <button type="button" onClick={() => void handleExport('pdf')} disabled={isExporting !== null} aria-busy={isExporting === 'pdf'} className={btnPrimary}>
            {isExporting === 'pdf' ? <SpinnerIcon className="h-4 w-4 animate-spin" /> : <FilePdfIcon className="h-5 w-5" />} PDF report
          </button>
          <button type="button" onClick={() => void handleExport('csv')} disabled={isExporting !== null} aria-busy={isExporting === 'csv'} className={btnSecondary}>
            {isExporting === 'csv' ? <SpinnerIcon className="h-4 w-4 animate-spin" /> : <FileCsvIcon className="h-5 w-5" />} CSV (Excel)
          </button>
        </div>
        <p className="mt-3 text-[11px] leading-relaxed text-slate-400">
          CSV columns: SL, Location Name, Full Address, Latitude, Longitude, Notes, Saved Date, Saved Time, Owner — UTF-8 with BOM for Bangla text in Excel.
        </p>
      </section>

      <section className={cardClass} aria-labelledby="backup-heading">
        <h2 id="backup-heading" className="text-base font-bold">Create a backup</h2>
        <p className="mt-0.5 text-xs leading-relaxed text-slate-500 dark:text-slate-400">
          Uninstalling the app or clearing its data deletes the local database. A backup file is the reliable way to move or protect your records. Include users only if you need to restore accounts on another device — unencrypted backups then contain password hashes, so prefer a password.
        </p>
        <div className="mt-4 grid gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="backup-password" className="text-xs font-semibold text-slate-600 dark:text-slate-300">Backup password (optional, recommended)</label>
            <input id="backup-password" type="password" value={backupPassword} onChange={(e) => setBackupPassword(e.target.value)} placeholder="Leave blank for an unencrypted backup" autoComplete="new-password" className={inputClass} />
          </div>
          <div className="flex items-end pb-1">
            <label className="flex items-center gap-2 text-sm font-medium">
              <input type="checkbox" checked={includeUsers} onChange={(e) => setIncludeUsers(e.target.checked)} className="h-4 w-4 accent-blue-600" />
              Include user accounts in backup
            </label>
          </div>
        </div>
        <button type="button" onClick={() => void handleCreateBackup()} disabled={isBackingUp} aria-busy={isBackingUp} className={`${btnPrimary} mt-4`}>
          {isBackingUp ? <SpinnerIcon className="h-4 w-4 animate-spin" /> : <LockIcon className="h-5 w-5" />} {isBackingUp ? 'Creating backup…' : 'Download backup file'}
        </button>
        {backupPassword && effectiveScope === 'mine' && <p className="mt-2 text-[11px] text-slate-400">You will need this password to restore. There is no recovery if it is lost.</p>}
      </section>

      <section className={cardClass} aria-labelledby="restore-heading">
        <h2 id="restore-heading" className="text-base font-bold">Restore from a backup</h2>
        <p className="mt-2 flex items-start gap-2 text-xs leading-relaxed text-slate-500 dark:text-slate-400">
          <ShieldIcon className="mt-0.5 h-4 w-4 shrink-0" />
          <span>The file is validated and previewed before anything is imported. Restoring merges records — it never deletes or overwrites what is already on this device.</span>
        </p>
        <div className="mt-4 grid gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="restore-password" className="text-xs font-semibold text-slate-600 dark:text-slate-300">Backup password (if encrypted)</label>
            <input id="restore-password" type="password" value={restorePassword} onChange={(e) => setRestorePassword(e.target.value)} autoComplete="current-password" className={inputClass} />
          </div>
          <div>
            <label htmlFor="restore-file" className="text-xs font-semibold text-slate-600 dark:text-slate-300">Backup file (.json)</label>
            <input id="restore-file" type="file" accept="application/json,.json" onChange={(event) => void handleRestoreFile(event)} className="mt-1 block w-full text-sm file:mr-3 file:rounded-lg file:border-0 file:bg-blue-600 file:px-3 file:py-2 file:text-xs file:font-semibold file:text-white hover:file:bg-blue-500" />
          </div>
        </div>

        {pendingPreview && pendingData && (
          <div className="mt-5 rounded-2xl border border-amber-200 bg-amber-50/70 p-4 dark:border-amber-900/60 dark:bg-amber-950/30" role="group" aria-label="Backup preview">
            <h3 className="text-sm font-bold">Backup preview — nothing imported yet</h3>
            <dl className="mt-2 grid gap-1 text-xs sm:grid-cols-2">
              <div>Exported: {new Date(pendingPreview.exportedAt).toLocaleString()}</div>
              <div>Encrypted: {pendingPreview.encrypted ? 'Yes' : 'No'}</div>
              <div>Locations: {pendingPreview.locationCount} ({pendingPreview.duplicateLocationIds} duplicate ID(s) on this device)</div>
              <div>Users: {pendingPreview.userCount} ({pendingPreview.duplicateUsernames} username(s) already exist)</div>
              <div>Orphan locations: {pendingPreview.orphanLocations}</div>
            </dl>
            {pendingPreview.warnings.map((w) => (
              <p key={w} className="mt-1.5 text-xs font-medium text-amber-700 dark:text-amber-300">⚠ {w}</p>
            ))}
            <div className="mt-4">
              <label htmlFor="import-mode" className="text-xs font-semibold">Duplicate handling</label>
              <select id="import-mode" value={importMode} onChange={(e) => setImportMode(e.target.value as 'skip-duplicates' | 'regenerate-ids')} className={`${inputClass} sm:max-w-sm`}>
                <option value="skip-duplicates">Skip duplicates (recommended — nothing overwritten)</option>
                <option value="regenerate-ids">Import duplicates as new records (fresh IDs)</option>
              </select>
            </div>
            <div className="mt-4 flex flex-wrap gap-3">
              <button type="button" onClick={() => void handleImport()} disabled={isImporting} aria-busy={isImporting} className={btnPrimary}>
                {isImporting ? <SpinnerIcon className="h-4 w-4 animate-spin" /> : <DownloadIcon className="h-4 w-4 rotate-180" />} Import backup
              </button>
              <button type="button" onClick={() => { setPendingData(null); setPendingPreview(null); }} className={btnSecondary}>Cancel</button>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
