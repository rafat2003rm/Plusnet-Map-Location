/**
 * Browser download helper + export filename generation.
 *
 * Filenames carry a sortable local timestamp, e.g.
 * `location-notes-20261215-143005.csv`.
 */
import { formatSavedDate, formatSavedTime } from './format';

/** Trigger a browser download for a blob under the given filename. */
export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  try {
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    anchor.style.display = 'none';
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
  } finally {
    // Revoke on the next tick so the click has a chance to start the download.
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}

/** `location-notes-YYYYMMDD-HHMMSS.<ext>` for the current moment. */
export function buildExportFilename(extension: 'csv' | 'pdf', now: number = Date.now()): string {
  const date = formatSavedDate(now).replace(/-/g, '');
  const time = formatSavedTime(now).replace(/:/g, '');
  return `location-notes-${date}-${time}.${extension}`;
}
