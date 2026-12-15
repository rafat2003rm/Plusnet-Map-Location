import { useState } from 'react';
import { formatCoordinate, formatDisplayDateTime } from '../lib/format';
import type { SavedLocation } from '../types/location';
import { CheckIcon, SpinnerIcon, XIcon } from './icons';

export interface EditLocationPatch {
  title: string;
  address: string;
  notes: string;
  favorite?: boolean;
  category?: string;
  tags?: string[];
}

interface EditLocationModalProps {
  record: SavedLocation;
  onClose: () => void;
  onSave: (id: string, patch: EditLocationPatch) => Promise<{ ok: boolean; message?: string }>;
  isSaving?: boolean;
}

/**
 * Edit dialog for a saved location: title, full address and notes are
 * editable; coordinates stay read-only (reopen the record on the map and
 * drag the pin to change the point, then save again).
 */
export function EditLocationModal({ record, onClose, onSave, isSaving = false }: EditLocationModalProps) {
  const [title, setTitle] = useState(record.title);
  const [address, setAddress] = useState(record.address);
  const [notes, setNotes] = useState(record.notes);
  const [favorite, setFavorite] = useState(record.favorite ?? false);
  const [category, setCategory] = useState(record.category ?? '');
  const [tagsText, setTagsText] = useState((record.tags ?? []).join(', '));
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!title.trim()) {
      setError('Please give this location a title.');
      return;
    }
    setError(null);
    const outcome = await onSave(record.id, {
      title: title.trim(),
      address: address.trim(),
      notes,
      favorite,
      category: category.trim(),
      tags: tagsText.split(',').map((t) => t.trim()).filter(Boolean),
    });
    if (outcome.ok) {
      onClose();
    } else {
      setError(outcome.message ?? 'Could not save the changes. Please try again.');
    }
  };

  const inputClass =
    'w-full rounded-xl border border-slate-300 bg-white px-3 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition placeholder:font-normal placeholder:text-slate-400 focus:border-blue-500 focus:outline-none focus:ring-2 focus:ring-blue-500/40 dark:border-slate-600 dark:bg-slate-800 dark:text-white dark:placeholder:text-slate-500';

  return (
    <div className="fixed inset-0 z-50 flex items-end justify-center p-0 sm:items-center sm:p-4" role="dialog" aria-modal="true" aria-labelledby="edit-location-title">
      <button
        type="button"
        aria-label="Close edit dialog"
        onClick={() => !isSaving && onClose()}
        className="absolute inset-0 cursor-default bg-slate-950/50 backdrop-blur-[2px]"
      />
      <form
        onSubmit={(event) => void handleSubmit(event)}
        className="animate-fade-up relative flex max-h-[92svh] w-full max-w-lg flex-col overflow-y-auto rounded-t-3xl border border-slate-200 bg-white shadow-panel dark:border-slate-700 dark:bg-slate-900 sm:rounded-3xl"
      >
        <div className="flex items-start justify-between gap-3 p-5 pb-0">
          <div>
            <h2 id="edit-location-title" className="text-base font-bold tracking-tight text-slate-900 dark:text-white">
              Edit saved location
            </h2>
            <p className="mt-0.5 font-mono text-xs text-slate-400 dark:text-slate-500">
              {formatCoordinate(record.lat)}, {formatCoordinate(record.lng)}
            </p>
            <p className="text-[11px] text-slate-400 dark:text-slate-500">
              Saved {formatDisplayDateTime(record.createdAt)}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            disabled={isSaving}
            aria-label="Close"
            className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-slate-200 text-slate-500 transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-50 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
          >
            <XIcon className="h-[18px] w-[18px]" />
          </button>
        </div>

        <div className="space-y-4 p-5">
          <div>
            <label htmlFor="edit-title" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Location name
            </label>
            <input
              id="edit-title"
              type="text"
              value={title}
              onChange={(event) => setTitle(event.target.value)}
              maxLength={120}
              className={`${inputClass} mt-1`}
            />
          </div>
          <div>
            <label htmlFor="edit-address" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Full address
            </label>
            <textarea
              id="edit-address"
              value={address}
              onChange={(event) => setAddress(event.target.value)}
              rows={2}
              maxLength={500}
              placeholder="No address was resolved for this point — you can type one here."
              className={`${inputClass} mt-1 resize-y`}
            />
          </div>
          <div>
            <label htmlFor="edit-notes" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
              Notes
            </label>
            <textarea
              id="edit-notes"
              value={notes}
              onChange={(event) => setNotes(event.target.value)}
              rows={5}
              maxLength={10_000}
              placeholder="Add visit notes, contact person, landmarks…"
              className={`${inputClass} mt-1 resize-y`}
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="edit-category" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Category (optional)
              </label>
              <input
                id="edit-category"
                type="text"
                value={category}
                onChange={(event) => setCategory(event.target.value)}
                maxLength={60}
                placeholder="Office, home, client…"
                className={`${inputClass} mt-1`}
              />
            </div>
            <div>
              <label htmlFor="edit-tags" className="block text-xs font-semibold text-slate-600 dark:text-slate-300">
                Tags (comma-separated)
              </label>
              <input
                id="edit-tags"
                type="text"
                value={tagsText}
                onChange={(event) => setTagsText(event.target.value)}
                placeholder="urgent, visited"
                className={`${inputClass} mt-1`}
              />
            </div>
          </div>
          <label className="flex items-center gap-2 text-sm font-medium text-slate-700 dark:text-slate-200">
            <input
              type="checkbox"
              checked={favorite}
              onChange={(event) => setFavorite(event.target.checked)}
              className="h-4 w-4 rounded border-slate-300 accent-blue-600"
            />
            Favourite location
          </label>

          {error && (
            <p className="text-xs font-medium leading-relaxed text-rose-600 dark:text-rose-400" role="alert">
              {error}
            </p>
          )}

          <div className="flex gap-2.5 pt-1">
            <button
              type="button"
              onClick={onClose}
              disabled={isSaving}
              className="inline-flex flex-1 items-center justify-center rounded-xl border border-slate-300 bg-white px-4 py-2.5 text-sm font-semibold text-slate-700 shadow-sm transition hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 disabled:opacity-60 dark:border-slate-600 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={isSaving || !title.trim()}
              aria-busy={isSaving}
              className="inline-flex flex-1 items-center justify-center gap-2 rounded-xl bg-blue-600 px-4 py-2.5 text-sm font-semibold text-white shadow-md shadow-blue-600/25 transition hover:bg-blue-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-60 dark:focus-visible:ring-offset-slate-900"
            >
              {isSaving ? <SpinnerIcon className="h-[18px] w-[18px] animate-spin" /> : <CheckIcon className="h-5 w-5" />}
              {isSaving ? 'Saving…' : 'Save changes'}
            </button>
          </div>
        </div>
      </form>
    </div>
  );
}
