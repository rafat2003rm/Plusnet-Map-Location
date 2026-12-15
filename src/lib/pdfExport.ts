/**
 * Professional PDF export of all saved-location notes.
 *
 * Design: landscape A4, a cover/header block on page 1, a structured table
 * (SL · Location Name · Full Address · Latitude · Longitude · Notes · Saved
 * Date & Time) with a repeating header row, automatic multi-page flow for
 * long notes, and a stamped footer with page numbers on every page.
 *
 * Unicode/Bangla: jsPDF's built-in fonts only cover Latin, so before
 * generating we try to embed a real Unicode TTF (Hind Siliguri — Bengali +
 * Latin) served from `public/fonts/`. If the font cannot be loaded we fall
 * back to Helvetica and report `fontEmbedded: false` so the UI can warn
 * that Bengali glyphs may not render — the export itself never fails.
 *
 * jsPDF + autotable are imported dynamically so they stay out of the main
 * bundle and only load when the user actually exports.
 */
import type { SavedLocation } from '../types/location';
import { formatCoordinate, formatSavedDateTime } from './format';

export const PDF_TABLE_HEADERS = [
  'SL',
  'Location Name',
  'Full Address',
  'Latitude',
  'Longitude',
  'Notes',
  'Saved Date & Time',
] as const;

export const PDF_FONT_REGULAR_URL = '/fonts/HindSiliguri-Regular.ttf';
export const PDF_FONT_BOLD_URL = '/fonts/HindSiliguri-Bold.ttf';
export const PDF_EMBEDDED_FONT_NAME = 'HindSiliguri';

export type PdfFontLoader = (url: string) => Promise<string | null>;

export interface PdfExportOptions {
  /** Injectable font loader (tests / alternative hosting). */
  loadFontBase64?: PdfFontLoader;
  regularFontUrl?: string;
  boldFontUrl?: string;
  /** Timestamp used for the "Generated" line; defaults to now. */
  now?: number;
}

export interface PdfExportResult {
  blob: Blob;
  /** True when the Unicode TTF was embedded (Bengali-safe). */
  fontEmbedded: boolean;
}

/** Convert an ArrayBuffer to base64 without blowing the call stack. */
export function arrayBufferToBase64(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  const chunkSize = 0x8000;
  let binary = '';
  for (let offset = 0; offset < bytes.length; offset += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(offset, offset + chunkSize));
  }
  return btoa(binary);
}

async function fetchFontBase64(url: string): Promise<string | null> {
  if (typeof fetch !== 'function') return null;
  try {
    const response = await fetch(url);
    if (!response.ok) return null;
    return arrayBufferToBase64(await response.arrayBuffer());
  } catch {
    return null;
  }
}

/** One table row per record, in the order provided. */
export function buildPdfRows(records: SavedLocation[]): string[][] {
  return records.map((record, index) => [
    String(index + 1),
    record.title,
    record.address,
    formatCoordinate(record.lat),
    formatCoordinate(record.lng),
    record.notes,
    formatSavedDateTime(record.createdAt),
  ]);
}

interface AutoTableColumnStyle {
  cellWidth?: number | 'auto';
  halign?: 'left' | 'center' | 'right';
}

interface AutoTableOptions {
  head: string[][];
  body: string[][];
  startY: number;
  margin: { top: number; right: number; bottom: number; left: number };
  styles: Record<string, unknown>;
  headStyles: Record<string, unknown>;
  alternateRowStyles: Record<string, unknown>;
  columnStyles: Record<number, AutoTableColumnStyle>;
  showHead: 'everyPage';
  rowPageBreak?: 'auto' | 'avoid';
}

interface PdfDocumentWithAutoTable {
  autoTable: (options: AutoTableOptions) => void;
  setFont: (name: string, style?: string) => void;
  setFontSize: (size: number) => void;
  setTextColor: (color: string) => void;
  text: (text: string, x: number, y: number, options?: { align?: string }) => void;
  setDrawColor: (color: string) => void;
  setLineWidth: (width: number) => void;
  line: (x1: number, y1: number, x2: number, y2: number) => void;
  addFileToVFS: (filename: string, content: string) => void;
  addFont: (vfsFilename: string, fontName: string, style: string) => void;
  setPage: (page: number) => void;
  getNumberOfPages: () => number;
  output: (type: 'blob') => Blob;
}

/**
 * Generate the complete PDF for `records` (exported in the given order —
 * App passes the currently displayed sort order).
 */
export async function generateLocationsPdf(
  records: SavedLocation[],
  options: PdfExportOptions = {},
): Promise<PdfExportResult> {
  const now = options.now ?? Date.now();
  const loadFont = options.loadFontBase64 ?? fetchFontBase64;
  const regularUrl = options.regularFontUrl ?? PDF_FONT_REGULAR_URL;
  const boldUrl = options.boldFontUrl ?? PDF_FONT_BOLD_URL;

  const [{ jsPDF }, autoTableModule] = await Promise.all([
    import('jspdf'),
    import('jspdf-autotable').catch(() => null),
  ]);

  const doc = new jsPDF({ orientation: 'landscape', unit: 'mm', format: 'a4' }) as unknown as PdfDocumentWithAutoTable;
  // Prefer the direct `autoTable(doc, options)` renderer: the plugin-style
  // `applyPlugin` needs `jsPDF.API`, which the jspdf ESM build may not
  // expose to autotable's CJS interop. Shapes covered:
  // - v3 CJS interop: `default.default` is the renderer function
  // - v5 ESM: `default` is the renderer function
  // - `autoTable` named export, then `applyPlugin` as a last resort.
  let autoTableRenderer: ((doc: unknown, options: AutoTableOptions) => void) | null = null;
  if (autoTableModule) {
    const mod = autoTableModule as unknown as {
      applyPlugin?: (doc: unknown) => void;
      autoTable?: (doc: unknown, options: AutoTableOptions) => void;
      default?:
        | { applyPlugin?: (doc: unknown) => void; default?: (doc: unknown, options: AutoTableOptions) => void }
        | ((doc: unknown, options: AutoTableOptions) => void);
    };
    const nestedDefault =
      typeof mod.default === 'object' && mod.default !== null ? mod.default.default : undefined;
    if (typeof nestedDefault === 'function') {
      autoTableRenderer = nestedDefault;
    } else if (typeof mod.default === 'function') {
      autoTableRenderer = mod.default;
    } else if (typeof mod.autoTable === 'function') {
      autoTableRenderer = mod.autoTable;
    } else {
      const applyPlugin =
        typeof mod.applyPlugin === 'function'
          ? mod.applyPlugin
          : typeof mod.default === 'object' && mod.default !== null && typeof mod.default.applyPlugin === 'function'
            ? mod.default.applyPlugin
            : null;
      if (applyPlugin) {
        try {
          applyPlugin(doc);
        } catch {
          autoTableRenderer = null;
        }
      }
    }
  }

  // ── Unicode font (best effort) ──────────────────────────────────────────
  let fontEmbedded = false;
  let fontName = 'helvetica';
  try {
    const [regularBase64, boldBase64] = await Promise.all([loadFont(regularUrl), loadFont(boldUrl)]);
    if (regularBase64) {
      doc.addFileToVFS('HindSiliguri-Regular.ttf', regularBase64);
      doc.addFont('HindSiliguri-Regular.ttf', PDF_EMBEDDED_FONT_NAME, 'normal');
      if (boldBase64) {
        doc.addFileToVFS('HindSiliguri-Bold.ttf', boldBase64);
        doc.addFont('HindSiliguri-Bold.ttf', PDF_EMBEDDED_FONT_NAME, 'bold');
      }
      fontName = PDF_EMBEDDED_FONT_NAME;
      fontEmbedded = true;
    }
  } catch {
    fontName = 'helvetica';
    fontEmbedded = false;
  }

  const pageWidth = 297; // A4 landscape, mm
  const pageHeight = 210;
  const margin = 14;
  const contentRight = pageWidth - margin;
  const generatedAt = formatSavedDateTime(now);

  // ── Cover / header block (page 1) ───────────────────────────────────────
  doc.setFont(fontName, 'bold');
  doc.setFontSize(20);
  doc.setTextColor('#1e3a8a');
  doc.text('OneClick Location Finder', margin, 20);
  doc.setFontSize(13);
  doc.setTextColor('#2563eb');
  doc.text('Saved Location Notes', margin, 27.5);
  doc.setFont(fontName, 'normal');
  doc.setFontSize(9.5);
  doc.setTextColor('#475569');
  doc.text(`Generated: ${generatedAt}   •   Total locations: ${records.length}`, margin, 34);
  doc.setDrawColor('#2563eb');
  doc.setLineWidth(0.6);
  doc.line(margin, 37.5, contentRight, 37.5);

  // ── Structured table ────────────────────────────────────────────────────
  const tableMargin = { top: 44, right: margin, bottom: 18, left: margin };
  if (typeof doc.autoTable !== 'function' && !autoTableRenderer) {
    throw new Error('PDF table engine (jspdf-autotable) failed to load. Please try again.');
  }
  const tableOptions: AutoTableOptions = {
    head: [[...PDF_TABLE_HEADERS]],
    body: buildPdfRows(records),
    startY: 41,
    margin: tableMargin,
    styles: {
      font: fontName,
      fontSize: 8.5,
      cellPadding: { top: 2.4, right: 2.2, bottom: 2.4, left: 2.2 },
      lineWidth: 0.25,
      lineColor: '#bfdbfe',
      textColor: '#1e293b',
      valign: 'top',
      overflow: 'linebreak',
    },
    headStyles: {
      font: fontName,
      fontStyle: 'bold',
      fontSize: 9.5,
      fillColor: '#1d4ed8',
      textColor: '#ffffff',
      halign: 'center',
      valign: 'middle',
      cellPadding: { top: 2.5, right: 2.2, bottom: 2.5, left: 2.2 },
    },
    alternateRowStyles: { fillColor: '#eff6ff' },
    columnStyles: {
      0: { cellWidth: 12, halign: 'center' },
      1: { cellWidth: 38 },
      2: { cellWidth: 52 },
      3: { cellWidth: 25, halign: 'center' },
      4: { cellWidth: 25, halign: 'center' },
      5: { cellWidth: 85 },
      6: { cellWidth: 32, halign: 'center' },
    },
    showHead: 'everyPage',
    // Keep each location's notes together on one page instead of splitting
    // a record mid-row (AutoTable still splits a single row if it is taller
    // than a whole page, so no notes can be lost).
    rowPageBreak: 'avoid',
  };
  if (typeof doc.autoTable === 'function') {
    doc.autoTable(tableOptions);
  } else if (autoTableRenderer) {
    autoTableRenderer(doc, tableOptions);
  }

  // ── Running header (pages 2+) + footer with page numbers (all pages) ──
  const totalPages = doc.getNumberOfPages();
  for (let page = 1; page <= totalPages; page += 1) {
    doc.setPage(page);
    if (page > 1) {
      doc.setFont(fontName, 'normal');
      doc.setFontSize(9);
      doc.setTextColor('#64748b');
      doc.text('OneClick Location Finder — Saved Location Notes', margin, 10);
      doc.text(generatedAt, contentRight, 10, { align: 'right' });
      doc.setDrawColor('#cbd5e1');
      doc.setLineWidth(0.3);
      doc.line(margin, 12.5, contentRight, 12.5);
    }
    const footerY = pageHeight - 9;
    doc.setDrawColor('#cbd5e1');
    doc.setLineWidth(0.3);
    doc.line(margin, footerY - 3.5, contentRight, footerY - 3.5);
    doc.setFont(fontName, 'normal');
    doc.setFontSize(8.5);
    doc.setTextColor('#64748b');
    doc.text(`OneClick Location Finder • ${records.length} saved location(s)`, margin, footerY);
    doc.text(`Page ${page} of ${totalPages}`, contentRight, footerY, { align: 'right' });
  }

  return { blob: doc.output('blob'), fontEmbedded };
}
